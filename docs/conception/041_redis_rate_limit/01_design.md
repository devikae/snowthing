# Redis 도입과 속도 제한 저장소 이전 설계 (IKA-133)

- 작성: 2026-12-08, 기준 커밋 origin/main db9f74e6
- 대상: `com.ikae.snowthing.global.security.SharedRequestLimiter`와 저장소 구현, `compose.prod.yml`, `docker-compose.yml`, 백엔드 CI
- 관련: [ADR-101 라이브챗 기술결정](../001_live_chat/ADR-101%20라이브챗%20기술결정.md), [MSA 전환 계획](../040_msa_transition/00_plan.md)

## 1. 왜 지금 Redis인가

ADR-101은 라이브톡에 Redis Pub/Sub을 쓰지 않았다. 이유는 2GB 서버에 Redis를 함께 띄우면 OOM이 난다는 것이었다. 2026-12 MSA 전환에서 본 서버를 t3.medium(4GB)으로 올리고 Pinpoint를 걷어 내면서 그 조건이 바뀌었다.

지금 속도 제한 13곳(로그인 시도, 글쓰기 연타, 비회원 비밀번호, 비회원 추천, 메일 인증, 프로필 변경, 봇 호출, AI 회원 등)은 모두 `request_budget_window` 표에 창을 둔다. 요청 하나마다 트랜잭션을 새로 열고, 키마다 `INSERT ... ON DUPLICATE KEY`, `SELECT ... FOR UPDATE`, `UPDATE`를 하고, DB 시각을 두 번 읽는다. 거절하는 요청도 행을 잠근다. 대입 공격처럼 막아야 할 요청이 몰릴수록 운영 DB에 쓰기와 잠금이 늘어나는 구조다. 만료된 행은 한 시간마다 지우는 정리 작업도 따로 돈다.

토큰 전환(T1)에서 리프레시 토큰을 Redis에 둘 수 있다. 그 전에 잃어도 되는 데이터인 속도 제한으로 Redis의 배포, 비밀번호, 메모리 상한, 장애 대응을 먼저 운영해 본다.

## 2. 무엇을 어디에 두는가

| 데이터 | 저장소 | 이유 |
|---|---|---|
| 속도 제한 창 | Redis (플래그, 기본 MySQL) | 잃어도 된다(최악은 창 하나가 처음부터 다시 센다). TTL로 저절로 사라진다. 요청마다 쓰기가 일어나 DB에서 떼어 낼 가치가 크다 |
| 리프레시 토큰 (나중, T1) | Redis 후보 | 만료가 있는 키-값이다. 무상태 JWT와 비교해 T1에서 정한다(`00_plan.md` 4단계) |
| 추천 수, 댓글 수, 포인트 잔액 | MySQL | 정합성이 필요한 원본 데이터다. 다른 표와 같은 트랜잭션으로 바뀐다 |
| 아웃박스(검색 색인, 포인트 적립) | MySQL | 원본 변경과 같은 트랜잭션에 넣어야 한다. 그것이 아웃박스 패턴의 핵심이다 |
| 서비스 간 이벤트 | SQS | 최소 한 번 전달, DLQ, 재시도를 관리형으로 쓴다. Redis Streams로 옮길 이유가 없다 |
| 세션 | 서버 메모리(Tomcat) 그대로 | 이번 범위 밖. Spring Session 자동 설정은 계속 끈다 |
| 라이브톡 Pub/Sub | 지금은 없음 | 서버를 여러 대로 늘릴 때만 필요하다. 한 대에서는 SimpleBroker로 충분하다 |

## 3. 저장소 구조

```mermaid
flowchart LR
    C[LoginAttemptLimiter 외 12곳] --> S[SharedRequestLimiter]
    S -->|store=mysql| M[MysqlRequestBudgetStore<br/>request_budget_window]
    S -->|store=redis| R[RedisRequestBudgetStore<br/>INCR 뒤 판단]
    R -. 실패 .-> S
    S -. 실패한 호출만, 30초 동안 .-> M
```

- 호출하는 쪽은 그대로 `SharedRequestLimiter`의 `acquire`, `reset`, `refund`를 쓴다. `Limit`, `Decision` 레코드도 그대로다.
- `RequestBudgetStore` 인터페이스 뒤에 MySQL 구현(기존 코드를 옮김)과 Redis 구현을 둔다.
- 플래그: `SNOWTHING_RATE_LIMIT_STORE=mysql|redis` (`snowthing.rate-limit.store`), 기본 mysql. 다른 값이면 기동 때 실패한다.

### 3.1 Redis 표현

| 항목 | MySQL | Redis |
|---|---|---|
| 키 | `budget_key` 열 | `rate-limit:` + 같은 키 (예: `rate-limit:snowthing:limits:login:pair:...`) |
| 쓴 횟수 | `used_count` | 문자열 값(정수) |
| 창의 끝 | `expires_at_millis` (DB 시각) | 키의 만료(PTTL, Redis 서버 시계) |
| 만료된 창 정리 | 한 시간마다 배치 DELETE | Redis가 지운다 |

접두사 `rate-limit:`는 나중에 같은 Redis에 들어올 리프레시 토큰 같은 키와 섞이지 않게 하고, `SCAN MATCH rate-limit:*`로 개수를 셀 수 있게 한다.

### 3.2 acquire: 먼저 올리고 판단한다

2026-12-24에 Lua 스크립트를 `INCR`로 바꿨다. 처음에는 "읽고, 확인하고, 올린다"를 스크립트로 묶었다. 순서를 바꿔 먼저 올리면 묶을 것이 없다. `INCR`은 명령 하나라 원자적이고 올린 뒤의 값을 돌려준다. 동시에 온 요청은 서로 다른 번호를 받고, 상한 이하의 번호를 받은 요청만 통과한다.

1. 상한마다 `INCR 키`, `PEXPIRE 키 창길이 NX`, `PTTL 키`를 답을 기다리지 않고 이어 보낸다. 상한이 네 개여도 왕복은 한 번이다. Spring의 `executePipelined`는 부를 때마다 전용 연결을 새로 맺어(8장 측정) 쓰지 않고, 공유 연결의 Lettuce 비동기 명령을 바로 쓴다.
2. 돌려받은 값이 모두 상한 이하면 허용한다. sliding 창이 있으면 그때 `PEXPIRE 키 창길이`를 한 번 더 보낸다.
3. 하나라도 넘었으면 거절하고, 올린 키를 모두 `DECR`로 되돌린다. 다시 시도까지의 초는 넘은 키들의 `max(1, ceil(PTTL/1000))` 중 최댓값이다. 거절한 키는 키 순서로 처음 넘은 것, 다만 `:global:` 키가 있으면 그것이다(MySQL 구현과 같은 규칙).

`INCR`만으로 안 되는 부분과 처리

| 문제 | 처리 |
|---|---|
| `INCR` 직후 끊기면 만료 없는 키가 남아 그 사용자가 계속 막힌다 | 값이 1일 때만 만료를 걸지 않고 매번 `PEXPIRE NX`를 보낸다. 만료가 있으면 아무 일도 하지 않고, 없으면 다음 요청이 고친다 |
| 한 창은 통과하고 다른 창이 넘는다 | 올린 창을 모두 되돌린다. 거절된 요청은 횟수를 쓰지 않는다 |
| 거절된 요청이 sliding 창을 늘려 잠금이 끝나지 않는다 | 만료 연장은 허용이 정해진 뒤에만 보낸다 |
| 되돌리기 전에 창이 끝나 새 창의 횟수를 깎는다 | 남은 시간이 500ms(명령 시간 제한 200ms보다 길게) 이하면 되돌리지 않는다. 곧 사라질 창이다 |

Lua와 달라진 점

- 거절된 요청이 올리고 되돌리는 짧은 사이에는 값이 실제보다 크다. 상한 직전의 다른 요청이 그 순간 거절될 수 있다. 여러 사용자가 함께 쓰는 `:global:` 키에서만 의미가 있다. 상한을 넘겨 통과시키는 쪽으로는 틀리지 않는다.
- 되돌리기가 실패하면 그 횟수는 창이 끝날 때까지 남는다. 이것도 막는 쪽으로 틀린다.
- 앱이 500ms 넘게 멈춘 사이 창이 바뀌면 새 창에서 하나를 덜 셀 수 있다.
- sliding 창이 있는 허용(로그인)과 거절은 왕복이 두 번이다. 나머지는 한 번이다.
- 만료 없이 남은 키는 1부터 다시 세지 않고, 값은 두고 만료만 건다.

Redis 8.8의 `INCREX`는 상한(`UBOUND`)과 만료(`PX`, `ENX`)를 한 명령으로 받는다. 상한이 하나인 곳은 더 줄일 수 있지만 여러 창을 되돌리는 일은 그대로 남고, 클라이언트 지원을 확인해야 해서 쓰지 않았다.

### 3.3 reset, refund

- reset: `DEL`. 다음 요청은 0부터 센다.
- refund: 같은 방식으로 먼저 `DECR`하고 돌려받은 값을 본다. 0보다 작으면 없는 키나 0인 키를 깎은 것이라 `INCR`로 되돌리고, 만료가 없으면 1초를 건다. `DECR`는 만료를 바꾸지 않으므로 창의 끝은 그대로다.

### 3.4 시계를 무엇으로 재나

MySQL 구현은 앱 서버 시계가 아니라 DB 시각(`CURRENT_TIMESTAMP(6)`)을 쓴다. 서버가 여러 대일 때 시계가 어긋나도 같은 기준을 보게 하려는 것이다. Redis 구현도 같은 이유로 앱 시계를 쓰지 않고 키 만료(PEXPIRE, `SET PX`)에 맡긴다. 만료는 Redis 서버가 잰다. `TIME` 명령으로 시각을 읽어 값에 적는 방식도 있지만, 그러면 만료된 키를 지우는 일을 다시 따로 해야 한다. TTL을 쓰면 창의 끝과 정리가 한 번에 해결된다.

## 4. Redis 설정

| 설정 | 값 | 이유 |
|---|---|---|
| 이미지 | `redis:8.8.5-alpine@sha256:32fb98...` | 공식 이미지, 버전과 digest 고정. 8.12가 최신이지만 나온 지 2주가 안 됐다. 8.8은 패치가 5번 나온 줄이다. alpine이라 작다(압축 약 30MB). 7.4보다 8.x를 고른 것은 8.x가 지금 패치가 계속 나오는 줄이고, 우리가 쓰는 명령(INCR, DECR, PEXPIRE NX, PTTL, DEL)은 7.0부터 같기 때문이다 |
| 비밀번호 | `--requirepass` (`SNOWTHING_REDIS_PASSWORD`) | 컴포즈 네트워크 안이라도 다른 컨테이너가 뚫리면 붙을 수 있다. 명령줄에는 변수 이름만 두고 값은 환경 변수로 넘긴다. 비어 있으면 인증 없는 Redis를 띄우지 않고 메시지를 남긴 뒤 잠든다(unhealthy로 보인다. 바로 끝내면 restart 정책으로 재시작을 되풀이한다) |
| 포트 | 운영은 호스트 포트 없음(`expose`만), 로컬은 `127.0.0.1:6379` | 운영 백엔드는 컴포즈 네트워크의 `redis:6379`로 붙는다 |
| 저장 | `--appendonly yes --appendfsync everysec`, `--save ""` | 재시작해도 창이 남는다. 잃어도 최대 1초 몫이다. RDB 주기 저장은 꺼서 fork를 줄인다(AOF 재작성 때만 fork) |
| 메모리 | `--maxmemory 100mb`, 컨테이너 `mem_limit: 160m` | 키 하나가 100바이트 안팎이라 100MB면 수십만 키다. 지금 하루 요청 1만 ~ 1만 5천 건, 키는 IP와 계정 수만큼이다. 60MB 여유는 연결 버퍼와 AOF 재작성 fork의 쓰기 시 복사 몫이다 |
| 꽉 찼을 때 | `--maxmemory-policy noeviction` | 아래 4.1 |
| 권한 | `user: 999:1000`, `read_only: true`, `/data` 볼륨, `cap_drop: ALL`, `no-new-privileges` | 이미지 진입 스크립트는 root로 시작해 redis 사용자로 바꾸는데 그러려면 커널 권한이 필요하다. 처음부터 redis 사용자로 띄우면 권한을 모두 뺄 수 있다. 쓰기는 AOF 볼륨만 |
| 헬스체크 | `REDISCLI_AUTH=... redis-cli ping` | 비밀번호를 명령줄(`-a`)에 두지 않는다 |
| 재시작 | `unless-stopped`, `init: true`, 로그 50MB x 5 | 다른 서비스와 같다 |

4GB 서버 메모리 몫은 백엔드 2GB + point-service 384MB + mcp-bot 256MB + redis 160MB = 약 2.8GB를 제한으로 묶고, 나머지 약 1.2GB를 frontend, 호스트 nginx, OS, 페이지 캐시에 남긴다.

### 4.1 eviction 정책: noeviction

| 정책 | 꽉 찼을 때 | 속도 제한에서 | 리프레시 토큰을 둘 때 |
|---|---|---|---|
| noeviction | 쓰기 명령이 OOM 오류 | 오류를 실패로 보고 그 호출은 MySQL로 간다. 제한은 계속 걸린다 | 새 로그인이 실패로 드러난다. 조용히 사라지지 않는다 |
| volatile-lru, volatile-ttl | TTL 있는 키 중 일부를 지운다 | 공격자의 창이 지워지면 다시 0부터 시도할 수 있다 | 다른 사용자의 토큰이 지워져 아무 이유 없이 로그아웃된다 |
| allkeys-lru | 아무 키나 지운다 | 위와 같다 | 위와 같다 |

속도 제한 키는 모두 TTL이 있어 volatile-* 정책도 동작은 한다. 하지만 메모리가 찼다는 것은 상한을 잘못 잡았거나 키가 비정상적으로 늘었다는 신호다. 그때 조용히 지우면 문제가 안 보이고, 나중에 리프레시 토큰이 들어오면 사용자 로그아웃이라는 더 나쁜 결과가 된다. noeviction은 실패를 드러내고, 속도 제한은 MySQL 전환이 있어 서비스가 멈추지 않는다.

## 5. 장애 때 동작

| 상황 | 동작 |
|---|---|
| 플래그 mysql | Redis를 부르지 않는다. 지금과 같다 |
| Redis가 처음부터 없음 | 앱은 뜬다(Lettuce는 처음 쓸 때 연결한다). 첫 호출이 연결 시간 제한(200ms) 뒤 실패하고 MySQL로 간다 |
| Redis가 도중에 죽음 | 명령 시간 제한(200ms) 뒤 실패, MySQL로 간다 |
| 실패 뒤 30초 | Redis를 부르지 않고 바로 MySQL. 죽은 Redis가 모든 요청에 200ms를 더하지 않게 한다 |
| 30초 뒤 | 다음 호출이 Redis를 다시 시도한다. 성공하면 INFO 로그 `redis recovered` |
| 로그 | WARN은 1분에 한 번, 그 사이 실패 수를 함께 적는다. 키(이메일 해시, IP)와 비밀번호는 남기지 않는다 |
| MySQL도 실패 | 기존과 같다. `Decision(false, 60)`로 막는다. 서버 메모리로 제한 없이 넘기지 않는다 |
| Redis 메모리 가득(noeviction) | `INCR`이 OOM 오류, 실패로 보고 MySQL로 간다 |

시간 제한 200ms의 근거: 같은 서버의 컨테이너라 보통 1ms 안에 답한다(로컬 측정은 8장). 앱의 GC 정지 같은 드문 지연에서 MySQL로 한 번 넘어가는 것은 괜찮다. 길게 잡으면 Redis가 멈췄을 때 그 시간만큼 요청이 붙잡힌다.

알고 있는 한계

- 저장소가 바뀌는 순간 창이 두 곳으로 나뉜다. Redis에서 4번 실패한 뒤 Redis가 죽으면 MySQL에서 다시 5번을 셀 수 있다. 최악은 상한의 두 배이고, 전환은 장애 때만 일어나므로 받아들인다.
- 응답이 늦게 와서 시간 초과로 본 명령이 실제로는 Redis에서 실행됐을 수 있다. 그때는 같은 시도를 두 저장소에 센다. 막는 쪽으로 틀리므로 받아들인다.
- reset과 refund도 실패하면 MySQL로 간다. Redis에 남은 창은 그대로라 Redis가 돌아오면 그 창을 계속 쓴다. 로그인 성공 뒤 초기화가 늦어지는 정도이고 창이 끝나면 사라진다.

### 5.1 헬스체크와 세션

- 백엔드에는 actuator가 없다. 배포 헬스체크는 `GET /api/v1/master/resorts`이고 Redis를 보지 않는다. 그래서 Redis가 없어도 백엔드 배포와 재시작은 막히지 않는다. 나중에 actuator를 넣으면 `management.health.redis.enabled=false`로 두거나 Redis를 liveness, readiness 그룹에서 빼야 한다. Redis는 없어도 되는 의존성이기 때문이다.
- Spring Boot 4에서 세션 자동 설정은 `spring-boot-session`, `spring-boot-session-data-redis` 모듈에 있고 지금 의존성에는 없다. `spring-session-data-redis`(라이브러리)만 있어 세션은 Tomcat 메모리에 남는다. `application.yml`의 제외 목록을 Boot 4 이름으로 바꿨다. 예전 이름(`org.springframework.boot.autoconfigure.data.redis.*`, `...session.SessionAutoConfiguration`)은 Boot 4에 없는 클래스라 아무것도 막지 않고 있었다. 즉 Redis 자동 설정은 Boot 4 업그레이드 뒤부터 이미 켜져 있었고(쓰는 곳이 없어 연결하지 않았다), 이번에 그것을 설정으로 드러낸 것이다.
- `RedisUnavailableIntegrationTest`가 `SessionRepository` 빈과 `springSessionRepositoryFilter`가 없는 것을 확인한다.
- Redis 리포지터리는 쓰지 않아 `spring.data.redis.repositories.enabled=false`로 끈다.

## 6. 운영 반영 순서

이 PR을 main에 머지하면 백엔드와 프론트가 배포된다(`compose.prod.yml`과 배포 스크립트가 두 워크플로 경로에 있다). 플래그 기본값이 mysql이라 동작은 바뀌지 않는다.

1. Parameter Store(또는 prod.env)에 `SNOWTHING_REDIS_PASSWORD`를 넣는다. 32자 이상 임의 문자열. `SNOWTHING_SSM_REQUIRED_NAMES`에 넣을지는 아래 3단계를 본 뒤 정한다.
2. PR 머지. 백엔드 배포 스크립트가 백엔드를 바꾸기 전에 `up -d --no-build redis`로 Redis를 띄운다(공식 이미지 pull 한 번). 실패해도 백엔드 배포는 계속한다. 비밀번호를 1단계 전에 머지하면 redis 컨테이너는 unhealthy로 잠들어 있고, 비밀번호를 넣은 뒤 `scripts/compose-prod.sh up -d redis`로 다시 맞추면 된다.
3. 확인: `docker ps`에서 `snowthing-redis`가 healthy, `docker stats`에서 메모리 수 MB, 백엔드 로그 `rate limit store: mysql`.
4. 플래그 전환: `SNOWTHING_RATE_LIMIT_STORE=redis`를 넣고 `scripts/compose-prod.sh up -d backend`. 로그 `rate limit store: redis`.
5. 관찰(하루 이상)
   - 로그인 5번 틀리면 429가 나는지(실제 계정 대신 테스트 계정)
   - `redis-cli INFO memory`의 `used_memory_human`, `maxmemory_human`
   - `redis-cli --scan --pattern 'rate-limit:*' | wc -l` 키 수
   - `redis-cli --latency` 또는 `INFO commandstats`의 `cmdstat_incr` 평균 usec
   - 백엔드 로그에 `redis ... failed, using mysql`가 없는지
   - `request_budget_window` 행 수가 더 늘지 않는지(정리 작업이 기존 행을 지운다)
6. `request_budget_window` 표와 정리 작업은 지우지 않는다. Redis 장애 때 돌아올 자리다.

redis-cli는 컨테이너 안에서 비밀번호를 명령줄에 두지 않고 쓴다.

```bash
sudo docker exec snowthing-redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli INFO memory' | grep -E 'used_memory_human|maxmemory_human|maxmemory_policy'
sudo docker exec snowthing-redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli --scan --pattern "rate-limit:*" | wc -l'
sudo docker exec snowthing-redis sh -c 'REDISCLI_AUTH="$REDIS_PASSWORD" redis-cli INFO commandstats' | grep -E 'cmdstat_(incr|decr|pexpire|del)'
```

## 7. 되돌리기

| 단계 | 방법 | 영향 |
|---|---|---|
| 플래그만 | `SNOWTHING_RATE_LIMIT_STORE=mysql` 후 `compose-prod.sh up -d backend` | 다음 요청부터 MySQL 창. Redis에 남은 창은 무시되고 TTL로 사라진다. 진행 중인 창은 처음부터 다시 센다 |
| Redis 컨테이너 | `compose-prod.sh stop redis` | 플래그가 redis여도 MySQL로 간다(5장). 다만 실패 경로라 WARN이 1분에 한 번 남는다. 플래그를 먼저 되돌린다 |
| 코드 전체 | 이전 release 태그로 백엔드 되돌리기 | 플래그와 Redis 연결 설정이 없는 코드라 Redis를 쓰지 않는다. redis 컨테이너는 남아도 무해하다 |

## 8. 검증

로컬 측정(Windows, Docker Desktop, 같은 PC의 MySQL 8.0과 Redis 8.8.5 컨테이너, 2026-12-08). Redis 값은 Lua 스크립트로 잰 것이다.

| 항목 | MySQL | Redis |
|---|---|---|
| acquire 한 번(로그인과 같은 상한 4개, 연속 2,000번) | p50 8.45ms, p90 9.23ms, p99 11.82ms | p50 0.36ms, p90 0.49ms, p99 0.69ms |
| 로그인 429 응답 전체(curl) | 약 9ms (Redis를 내려 MySQL로 넘어간 상태) | 약 4ms |
| Redis 서버 안 스크립트 실행(`cmdstat_evalsha`) | | 평균 23us |
| 운영 설정 그대로 띄운 redis 컨테이너 메모리 | | 5.4MiB / 160MiB |

Redis를 멈춘 첫 요청은 시간 제한 때문에 약 0.3초 걸렸고, 이후 30초 동안은 MySQL로 바로 갔다(429 약 9ms). 30초 뒤 첫 요청이 다시 Redis를 시도해 약 0.22초 걸렸고 이때 WARN은 1분 안이라 남지 않았다. Redis를 다시 켜고 30초 뒤 `redis recovered`가 남고 Redis로 돌아왔다.

Lua와 `INCR` 비교(IKA-235, 2026-12-24, Linux 4코어, 같은 서버의 Redis 7.0.15, 상한 4개를 연속 2,000번씩 세 번, 가운데 값). 위 표와 환경이 달라 절대값은 서로 비교하지 않는다.

| 상황 | Lua p50 / p99 | INCR p50 / p99 | INCR 왕복 |
|---|---|---|---|
| 고정 창 4개, 허용 | 0.090ms / 0.215ms | 0.093ms / 0.201ms | 1번 |
| 로그인처럼 sliding 창 포함, 허용 | 0.096ms / 0.233ms | 0.172ms / 0.334ms | 2번 |
| 거절(되돌리기 포함) | 0.087ms / 0.192ms | 0.171ms / 0.333ms | 2번 |

`executePipelined`로 보낸 첫 구현은 호출마다 연결을 새로 맺어 p50이 0.50 ~ 1.1ms였다. 바꾼 이유는 속도가 아니라 스크립트를 없애 단순하게 하는 것이다.

테스트는 다음을 본다.

| 테스트 | 무엇을 |
|---|---|
| `SharedRequestLimiterIntegrationTest` (MySQL, Redis 각각) | 동시 20건에서 상한 5만 허용, 거절이 일 창을 쓰지 않음, 동시 200건에서 상한 10 초과 없음, 전역 거절 키와 남은 초, 여러 상한 전부 아니면 전무, 창 만료 뒤 새 창, sliding 연장과 거절 때 연장 안 함, 동시 거절 200건 뒤 횟수 그대로, refund와 만료 유지, reset. Redis만: 만료 없는 키 복구, 없는 창 refund |
| `LoginAttemptLimitRedisIntegrationTest`, `ContentWriteRateLimitRedisIntegrationTest` | 기존 HTTP 통합 테스트 26건을 Redis 저장소로 그대로 |
| `SharedRequestLimiterFallbackTest` | 플래그 mysql이면 Redis 미호출, 실패 시 MySQL, 30초 동안 Redis 건너뜀, 그 뒤 재시도와 복구, reset과 refund 전환, 잘못된 플래그 값 거부 |
| `RedisUnavailableIntegrationTest` | 없는 Redis 주소로 앱 기동, redis 플래그에서 MySQL로 제한 유지, 두 번째부터 200ms 대기 없음, 세션 저장소 빈 없음 |
| `scripts/compose-prod-env.test.cjs` | redis는 버전과 digest 고정, 호스트 포트 없음, 비밀번호, AOF, 메모리, 헬스체크, 읽기 전용, `:?` 없음, 백엔드 배포가 먼저 redis를 띄움 |
