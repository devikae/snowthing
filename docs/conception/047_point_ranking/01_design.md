# 047 주간 포인트 랭킹과 하루 첫 로그인 포인트 (IKA-232)

- 상태: 구현. 두 기능 모두 플래그가 꺼진 채 배포한다. 켜는 것은 저장소 주인이 정한다.
- 결정일: 2026-12-15
- 관련 ADR: `ADR-4701-weekly-ranking-sorted-set.md`, `ADR-4702-daily-login-points.md`
- 앞선 설계: `docs/conception/040_msa_transition/01_point_sqs.md`(포인트 서비스, outbox, SQS, 하루 상한)

## 1. 무엇을 만드나

두 가지를 만든다.

1. 주간 포인트 랭킹. 이번 주에 포인트를 많이 받은 회원 순서다. 나중에 Powders 화면에 보일 예정이지만 이번에는 공개하지 않는다. 관리자 API로만 읽는다.
2. 하루 첫 로그인 10포인트. 로그인한 회원이 그날 처음 사이트를 쓰면 10포인트를 준다. 이 포인트도 랭킹에 들어간다.

둘 다 기본 꺼짐이다.

| 플래그 | 앱 | 기본값 | 켜면 |
|---|---|---|---|
| `SNOWTHING_POINT_RANKING_ENABLED` | point-service | false | 적립 뒤 레디스에 반영하고, 10분마다 다시 만들고, 조회를 레디스로 답한다 |
| `SNOWTHING_POINT_ATTENDANCE_ENABLED` | 백엔드 | false | 로그인한 회원의 그날 첫 요청에서 point_outbox에 DAILY_LOGIN을 쓴다 |

## 2. 주간 랭킹

### 2.1 주와 점수

- 한 주는 월요일 0시(KST)부터 다음 월요일 0시 직전까지다.
- 적립이 어느 주에 들어가는지는 `occurred_at`(백엔드에서 사건이 일어난 시각)으로 정한다. 처리 시각이 아니다. 일요일 밤 댓글이 월요일에 처리되어도 지난 주 점수다.
- 점수는 그 주에 받은 양수 적립의 합이다. 하루 상한에 걸려 0점으로 남은 내역은 세지 않는다.
- 점수가 같으면 그 점수에 먼저 닿은 회원이 위다. "닿은 시각"은 그 주 마지막 적립의 `occurred_at`이다.
- 점수와 닿은 시각까지 같으면 같은 등수다(1, 2, 2, 4). 목록 안에서는 회원 번호 오름차순으로 놓는다.

### 2.2 레디스 키

| 키 | 값 | 수명 |
|---|---|---|
| `point:ranking:weekly:{월요일}` | 정렬 집합. 멤버는 회원 번호, 점수는 아래 식 | 15일 |
| `point:ranking:weekly:{월요일}:built` | "1". 이 주를 DB에서 한 번 이상 만들었다는 표시 | 15일 |

점수 식: `포인트 x 1,000,000 + (999,999 - 주 시작부터 닿은 시각까지 초)`.

- 한 주는 604,800초라 뒤쪽 여섯 자리에 들어간다. 같은 포인트면 먼저 닿은 쪽 점수가 크다.
- 포인트 상한은 90억이다. 점수가 2^53(약 9.0 x 10^15) 안에 있어야 double로 정확하다.
- Lua 5.1은 숫자를 14자리로 줄여 문자열로 바꾼다. 스크립트는 `string.format('%.0f')`로 써서 자리를 잃지 않는다.
- 회원 1만 명인 한 주 키는 약 1.2MB다(`MEMORY USAGE`, Redis 7.0.15). 두 주가 살아 있어도 운영 레디스 상한 100MB의 3% 아래다.

### 2.3 쓰기: 적립 뒤 반영

1. `PointLedger`가 적립 트랜잭션 안에서 `PointAccruedEvent(회원, 점수, occurredAt)`을 발행한다. ACCRUED일 때만 발행한다. DUPLICATE와 상한 초과는 발행하지 않는다.
2. `RankingAccrualListener`가 `AFTER_COMMIT`에서 받아 Lua 스크립트 하나로 더한다. 스크립트는 기존 점수를 읽고, 포인트를 더하고, 닿은 시각을 둘 중 늦은 쪽으로 두고, ZADD와 EXPIRE를 한 번에 한다.
3. 레디스 오류는 잡아서 로그만 남긴다. 적립은 이미 커밋됐다. 놓친 몫은 재구성이 고친다.

롤백된 적립은 커밋 뒤 단계에 오지 않아 레디스에 들어가지 않는다.

### 2.4 재구성

- 기동 때 한 번, 그 뒤 10분마다 이번 주를 `point_history` 집계로 다시 만든다.
- 임시 키(`{키}:rebuild:{UUID}`)에 1,000명씩 넣고 EXPIRE를 건 뒤 RENAME으로 바꿔 끼운다. 읽는 쪽은 반쯤 만든 집합을 보지 않는다. 실패하면 임시 키를 지운다.
- 월요일 0시부터 한 시간 동안은 지난 주도 함께 다시 만든다. 지난 주의 마지막 정기 재구성은 일요일 23시 50분쯤이라, 그 뒤에 반영을 놓친 적립이 지난 주 키에 영영 빠지는 것을 막는다.
- 새 주는 미리 만들지 않는다. `:built` 표시가 없는 주는 조회가 DB로 간다.

#### 재구성과 겹치는 적립(경합 구간)

재구성은 "DB 읽기"와 "RENAME" 사이에 틈이 있다. 그 틈에 커밋된 적립은 이렇게 된다.

| 적립 커밋 시점 | 커밋 뒤 반영이 들어간 키 | 결과 |
|---|---|---|
| DB 읽기 전 | 원래 키 | 집계에도 들어 있어 맞다 |
| DB 읽기 후, RENAME 전 | 원래 키 | RENAME이 덮어써 빠진다. 다음 재구성(최대 10분 뒤)에서 돌아온다 |
| RENAME 후 | 새 키 | 맞다 |
| 커밋은 DB 읽기 전, 반영은 RENAME 후 | 새 키 | 집계와 반영에 모두 들어가 두 번 더해진다. 다음 재구성에서 고쳐진다 |

마지막 줄은 커밋과 커밋 뒤 반영 사이(보통 1ms 안)에 재구성 전체(측정 0.69초)가 끝나야 생겨 거의 없다. 두 경우 모두 틀린 값은 최대 한 재구성 간격 동안만 남는다.

이 틈을 없애려면 재구성 동안 들어온 적립을 따로 모아 RENAME 뒤 다시 더하거나, DB 읽기와 RENAME을 한 잠금 안에 둬야 한다. 둘 다 코드와 장애 경로가 크게 늘어 이번에는 하지 않는다. 랭킹은 관리자 조회와 주간 순위 표시용이라 10분 낡음을 받아들인다.

### 2.5 읽기

`GET /internal/rankings/weekly?limit=20&memberId=&weekStart=` (point-service, 백엔드 전용)

- 플래그가 켜져 있고, 레디스 문이 열려 있고, 그 주 `:built`가 있으면 레디스로 답한다(`source: redis`).
- 그 밖에는 DB 집계로 답한다(`source: database`). 플래그가 꺼져 있어도 조회는 DB로 답한다. 랭킹을 숨기는 것은 백엔드 관리자 API의 권한이 한다.
- 레디스 오류가 나면 그 요청은 DB로 답하고, 30초 동안 레디스를 부르지 않는다(`RedisGate`). 경고 로그는 1분에 한 번이다.
- limit은 1~100으로 맞춘다. `weekStart`가 월요일이 아니면 400.
- `memberId`가 있으면 그 회원의 등수와 점수를 `member`에 넣는다. 그 주 적립이 없으면 등수는 null, 점수 0이다.

DB 집계는 `point_history`를 주 범위로 걸러 회원별로 묶는다. `occurred_at` 인덱스가 없어 표 전체를 읽는다. 21만 행에서 한 번에 약 0.7초다(ADR-4701). 대체 경로라 인덱스는 이번에 더하지 않았다(ADR-4701 재검토 조건).

### 2.6 서비스 사이 토큰

랭킹 조회 토큰은 잔액 조회 토큰과 같은 HS256 JWT이고 다음만 다르다.

| 항목 | 잔액 조회 | 랭킹 조회 |
|---|---|---|
| sub | 회원 번호 | `rankings` |
| scopes | `points:read` | `rankings:read` |
| 경로 | `/internal/points/{memberId}` | `/internal/rankings/**` |

- `ServiceTokenVerifier`는 서명, iss, aud, 시각 검사를 공통으로 하고, 필요한 범위와 sub만 경로에 따라 다르게 본다. 잔액 경로의 기존 동작과 테스트는 그대로다.
- 인터셉터는 요청 주소 문자열이 아니라 스프링이 고른 경로 패턴으로 나눈다. `/internal/rankings/../points/1` 같은 주소로 랭킹 토큰을 잔액 경로에 들이밀 수 없다.
- 두 앱 테스트에 같은 고정 토큰 문자열이 있다(`PointServiceTokenIssuerTest`, `ServiceTokenVerifierTest.Rankings`). 한쪽 형식만 바뀌면 한쪽 테스트가 깨진다.

### 2.7 관리자 API(백엔드)

`GET /api/v1/admin/points/rankings/weekly?limit=20&publicId=&weekStart=`

- ROLE_ADMIN 세션 또는 READ 범위 관리자 API 토큰만 읽는다. 관리자 검색 근거 조회와 같은 방식이다. API 토큰 허용 경로는 이 주소 하나다.
- 응답: `available`, `source`, `weekStart`, `weekEnd`, `entries[{rank, publicId, nickname, points}]`, `member`.
- 닉네임과 publicId는 회원 표를 한 번(`findAllById`) 읽어 붙인다. 탈퇴했거나 표에 없는 회원은 "탈퇴한 회원"이고 publicId는 null이다. 등수는 그대로 둔다.
- AI 회원도 그대로 들어간다.
- 포인트 서비스가 답하지 않으면(주소나 비밀값 없음, 연결 실패, 시간 초과, 401, 5xx, 이상한 본문) 200으로 `available: false`다. 재시도는 없다.
- 응답은 캐시하지 않는다(`Cache-Control: no-store`).

#### memberId를 응답에 넣지 않는 이유

관리자 회원 API는 모두 publicId로 회원을 가리킨다. 내부 번호는 브라우저와 API 토큰 사용자에게 보이지 않는 값으로 두어 왔다. 랭킹도 같은 값을 쓰면 관리자 화면에서 회원 상세로 바로 이을 수 있다. 나중에 Powders 화면에 공개할 때도 응답 모양을 바꾸지 않아도 된다. 한 회원의 등수를 물을 때도 `publicId`로 묻는다.

## 3. 하루 첫 로그인 10포인트

### 3.1 무엇을 "로그인"으로 세나

로그인 동작이 아니라 "로그인한 상태로 그날 처음 보낸 API 요청"을 센다. 세션, remember-me 쿠키, 앱 액세스 토큰은 며칠씩 이어져, 로그인 동작만 세면 매일 쓰는 회원이 몇 주 동안 한 번도 받지 못한다.

세는 요청:

- 주체 클래스가 정확히 `CustomUserDetails`인 요청. 웹 세션, remember-me, 앱 액세스 토큰 모두 이 클래스다.
- 회원 상태가 ACTIVE인 경우(`isEnabled`).

세지 않는 요청:

- 관리자 API 토큰(`ApiTokenUserDetails`), 봇 위임 토큰(`BotDelegatedUserDetails`). 둘 다 하위 클래스라 정확한 클래스 비교에서 빠진다. 사람이 사이트를 쓴 것이 아니다.
- 정지, 탈퇴 회원. 비로그인 요청.

AI 회원은 따로 빼지 않는다. AI 회원은 비밀번호와 소셜 계정 없이 만들어지고 이메일이 `@snowthing.invalid`라 비밀번호 재설정 메일도 받을 수 없다. 로그인할 길이 없다. AI 회원의 글과 댓글은 서버 안에서 `CustomUserDetails`를 직접 만들어 서비스를 부르고 보안 컨텍스트를 거치지 않아 이 경로에 오지 않는다.

### 3.2 고리(hook): `/api/**` HandlerInterceptor

`DailyLoginPointInterceptor`를 `/api/**`에 건다. 보안 필터가 인증을 끝낸 뒤, 컨트롤러 직전에 돈다.

다른 자리와 비교:

| 자리 | 문제 |
|---|---|
| 로그인 성공 처리기 | 세션, remember-me, 앱 토큰이 이어지는 동안 오지 않는다. 매일 쓰는 회원을 놓친다 |
| 인증 필터 세 곳(세션, remember-me, 액세스 토큰) | 같은 일을 세 군데에 넣어야 하고, 필터 순서에 따라 아직 주체가 없을 수 있다 |
| 보안 체인 뒤 서블릿 필터 | 정적 파일, 웹소켓 연결까지 지난다. 인터셉터와 하는 일이 같고 범위만 넓다 |
| 인터셉터(채택) | 인증 방식과 상관없이 최종 주체를 본다. 컨트롤러로 가는 API 요청만 지난다 |

인터셉터는 무엇이 와도 요청을 통과시킨다. 안에서 난 예외는 잡아서 디버그 로그만 남긴다.

### 3.3 중복 거르기와 쓰기

1. 프로세스 안 Caffeine 캐시(최대 10만 명, 25시간)에 `회원 → 마지막으로 쓴 KST 날짜`를 둔다. `asMap().put`이 돌려준 이전 값이 오늘이면 바로 돌아간다. 같은 회원의 동시 요청 중 하나만 null이나 어제를 받는다.
2. 그날 처음 보는 회원이면 쓰기를 작업 스레드 하나(큐 1만 건)에 넘기고 바로 돌아온다. 요청 스레드는 DB를 기다리지 않는다.
3. 작업 스레드가 `point_outbox`에 한 행을 쓴다. 트랜잭션 없이 문장 하나로 자동 커밋한다.
4. 큐가 차서 거절되거나 쓰기가 실패하면 캐시에서 그 회원을 지운다. 다음 요청에서 다시 시도한다. 예외는 요청으로 올리지 않는다. 경고 로그는 1분에 한 번이다.
5. 종료 때 남은 쓰기를 최대 5초 기다린다. 못 쓴 회원은 다음 기동 뒤 첫 요청에서 다시 쓴다.

### 3.4 eventId와 서버 여러 대

eventId는 `UUID.nameUUIDFromBytes("DAILY_LOGIN:{memberId}:{yyyy-MM-dd}")`다. 날짜는 요청을 받은 KST 날짜다.

- 처음 제안은 `attendance:{memberId}:{yyyy-MM-dd}` 문자열 자체였다. `point_outbox.event_id`와 `point_history.event_id`가 CHAR(36)이고 기존 댓글 적립도 이름 기반 UUID라, 같은 내용을 UUID로 만들었다.
- 캐시는 서버마다 따로다. 서버가 둘이면 한 회원이 하루에 두 번 쓰려 할 수 있다. 같은 eventId라 `point_outbox`의 유일 키에서 한 행으로 합쳐진다. 측정에서 서버 2대, 회원 1,000명이면 INSERT 시도 2,000번, 행 1,000개였다.
- point-service는 eventId가 회원 번호와 `occurredAt`의 KST 날짜로 계산한 값과 다르면 `INVALID_EVENT_ID`로 거른다. 다른 날짜의 eventId로 같은 날 두 번 받는 길을 막는다.
- 계약 값: 회원 132, 2026-12-15 → `f2b1744a-21ad-3b7b-b6c0-aac926e7b185`. 두 앱 테스트에 같이 있다.

### 3.5 outbox 행과 메시지

- `point_outbox`: `event_type = 'DAILY_LOGIN'`, `comment_id = 0`. 컬럼이 NOT NULL이라 마이그레이션 없이 0을 넣는다. FK는 없다.
- 메시지 본문에는 commentId를 넣지 않는다: `{"version":1,"eventId":"...","type":"DAILY_LOGIN","memberId":1,"occurredAt":"2026-12-15T09:00:00.123456+09:00"}`.
- 릴레이, 재시도, 정리 규칙은 댓글 적립과 같다.

### 3.6 point-service 적립 규칙

- 새 사유 `DAILY_LOGIN`, 10점. `point_history`에 `reason = 'DAILY_LOGIN'`, `source_type = 'LOGIN'`, `source_id = yyyyMMdd`, `accrual_date = 로그인 날짜`로 쓴다.
- 하루 한 번은 eventId 유일 키가 지킨다. 같은 회원, 같은 날짜면 eventId가 같다.
- 댓글 하루 상한(100점)에 넣지 않는다. `point_daily_accrual`을 건드리지 않는다. 댓글로 100점을 받은 날에도 로그인 10점은 따로 받는다(하루 최대 110점). 로그인을 먼저 했어도 댓글은 100점까지 받는다.
- 적립되면 `PointAccruedEvent`를 발행해 랭킹에 들어간다.

## 4. 배포 순서

1. point-service를 먼저 배포한다. 옛 소비자는 DAILY_LOGIN을 모르는 형식으로 보고 지우지 않아 5번 받은 뒤 DLQ로 보낸다.
2. 랭킹을 켤 때는 point-service에 `SNOWTHING_POINT_RANKING_ENABLED=true`. 레디스 주소와 비밀번호는 백엔드와 같은 값을 compose가 넘긴다. 기동 때 이번 주가 만들어진다.
3. 출석을 켤 때는 백엔드에 `SNOWTHING_POINT_ATTENDANCE_ENABLED=true`. 적재(`SNOWTHING_POINT_ENQUEUE_ENABLED`)와 릴레이가 켜져 있어야 실제로 적립된다.
4. 관리자 API로 확인한다: `GET /api/v1/admin/points/rankings/weekly`. `source`가 redis인지, `available`이 true인지 본다.

끄는 것은 각 플래그를 false로 돌리면 된다. 출석을 끄면 그 뒤로는 쓰지 않는다. 이미 쓴 행은 그대로 적립된다.

## 5. 운영에서 볼 것

- point-service 로그 `point ranking rebuilt`: 10분마다 회원 수와 걸린 시간. 걸린 시간이 늘면 `point_history` 크기와 인덱스를 본다.
- `point ranking update skipped`, `point ranking read fell back to database`: 레디스 문제.
- 백엔드 로그 `daily login point not enqueued`: 큐가 찼거나 DB 쓰기 실패. 다음 요청에서 다시 시도한다.
- point-service 메모리: 레디스 클라이언트(Lettuce)가 새로 들어갔다. 12-29 운영 최고 사용량이 310MB라 컨테이너 상한을 384MB에서 512MB로 올렸다. 켠 뒤 사용량은 아직 재지 않았다(ADR-4701 알려진 한계).
