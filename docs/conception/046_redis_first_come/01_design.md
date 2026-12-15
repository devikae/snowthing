# 046 레디스 선착순, 당첨 스트림, 글로벌 캐시 (IKA-231)

12-09 멘토링에서 나온 레디스 활용 세 가지를 눈팅 백엔드에 넣는다. 셋 다 기능 플래그 기본 꺼짐(캐시는 local)이라, 머지만으로는 운영 동작이 바뀌지 않는다.

- 결정 기록: [ADR-4601 선착순](ADR-4601-first-come-redis-lua.md), [ADR-4602 당첨 기록 스트림](ADR-4602-win-record-redis-stream.md), [ADR-4603 글로벌 캐시](ADR-4603-global-cache-redis.md), [ADR-4604 날씨 새로 받기 잠금](ADR-4604-weather-refresh-lock.md). 각 ADR에 대안 비교와 같은 조건의 측정이 있다.
- 운영 정책(상품, 정원, 여는 시각, 자격, 지급): [02_operation_policy.md](02_operation_policy.md)
- 측정 원본: `evidence/`

```mermaid
flowchart LR
  App[앱/웹] -->|POST entries| API[FirstComeService]
  API -->|이벤트 정보| GC[(글로벌 캐시)]
  API -->|Lua 1회| R[(Redis\nentrants 해시\n+ wins 스트림)]
  R -->|XREADGROUP\nfirst-come-recorder| C[FirstComeWinConsumer]
  C -->|insert| DB[(MySQL\nfirst_come_winner)]
  C -->|XACK, XDEL| R
  C -->|여러 번 실패| D[(wins:dead 스트림)]
```

## 1. 선착순

- 이벤트: `first_come_event`(정원 1~10000, 시작 이상 마감 미만, KST). 만든 뒤 바꾸지 않는다. 신청 중에 정원이 바뀌면 레디스가 센 수와 어긋나서다.
- 신청: Lua 스크립트 하나가 `HGET`(이미 당첨) → `HLEN`(정원) → `HSET`(순번 = 당첨 수 + 1) → `XADD`(당첨 스트림)를 한 번에 한다. 스크립트는 다른 명령과 섞이지 않아 잠금 없이 정원을 넘지 않고, 같은 회원이 두 번 당첨되지 않는다. 당첨과 스트림 추가가 같은 스크립트라 "당첨은 됐는데 기록할 사건이 없는" 경우가 없다.
- 당첨 시각은 레디스 `TIME`으로 적는다. 서버가 여러 대여도 같은 시계다.
- 당첨 해시는 마감 하루 뒤 만료(`PEXPIREAT`). 그 뒤 내 결과와 남은 자리는 MySQL 기록으로 답한다.
- 자격: 이벤트의 `joined_before`(비우면 만든 시각) 전에 가입한 회원만 신청한다. 늦게 가입했으면 403(`FIRST_COME_006`). 공지 뒤 만든 계정을 막는다.
- 시작, 마감 검사는 자바에서 한다. 이벤트 정보는 글로벌 캐시(10분)에서 읽어 신청이 몰려도 MySQL은 이벤트당 한 번만 읽는다.
- 레디스 실패: 신청은 503(`FIRST_COME_004`). MySQL로 넘기지 않는다. 두 저장소가 따로 세면 정원을 넘을 수 있어서다. 읽기(남은 자리, 내 결과)는 MySQL 기록으로 답한다.
- API
  - `POST /api/v1/admin/first-come-events` 만들기(관리자, 조치 기록 `FIRST_COME_EVENT_CREATE`)
  - `GET /api/v1/admin/first-come-events/{id}/winners` 기록된 당첨 목록(관리자)
  - `GET /api/v1/first-come-events/{id}` 남은 자리, 상태 UPCOMING/OPEN/SOLD_OUT/CLOSED(공개)
  - `POST /api/v1/first-come-events/{id}/entries` 신청(회원). 결과 WON/ALREADY_WON/SOLD_OUT과 순번을 200으로 준다. 시작 전 409(`FIRST_COME_002`), 마감 뒤 409(`FIRST_COME_003`)
  - `GET /api/v1/first-come-events/{id}/me` 내 당첨 여부(회원)
- 보상(포인트 지급)은 넣지 않았다. 포인트 아웃박스가 댓글 전용(`comment_id NOT NULL`, 포인트 서비스가 `COMMENT_CREATED`만 읽음)이라 따로 설계가 필요하다. 설계안은 02 운영 정책 6장. 후속 티켓.

## 2. 레디스 스트림: 당첨 기록

- 어디에 썼나: 선착순 당첨 기록. 신청 요청은 MySQL에 쓰지 않고, 당첨만 스트림에 쌓아 소비자가 MySQL에 적는다. 몰리는 순간 DB 연결이 묶이지 않는다.
- 서비스 사이 사건은 그대로 SQS다(041 설계 결정). 스트림은 백엔드 안에서만 쓴다.
- 소비자 그룹 `first-come-recorder`, 서버마다 소비자 이름이 다르다(호스트 + 임의값). 한 항목은 한 서버만 받는다.
- 1초마다 한 회차:
  1. `XPENDING IDLE 30s`로 오래 ACK되지 않은 항목(읽고 죽은 서버, DB 실패)을 찾아 `XCLAIM`으로 가져온다. 전달 5번 이상이면 격리 스트림 `first-come:wins:dead`로 옮긴다.
  2. `XREADGROUP >`로 새 항목을 최대 50개 읽는다. 막고 기다리지 않는다(레디스 시간 초과 200ms).
  3. 적고 나면 `XACK`, `XDEL`. `XACKDEL`(8.2+)은 로컬, 테스트 레디스 버전 차이로 쓰지 않았다.
- 같은 항목이 두 번 와도 `UNIQUE(이벤트, 회원)`이 한 번만 남긴다. 다른 회원이 같은 순번이면(있으면 안 되는 일) 격리한다. 읽을 수 없는 항목도 바로 격리한다.
- 스트림을 `MAXLEN`으로 자르지 않는다. ACK 전 항목까지 잘릴 수 있다. 적은 항목은 `XDEL`로 지우니 길이는 밀린 양만큼만 남는다.
- 레디스는 `noeviction`, AOF everysec이다. 레디스가 통째로 날아가면 아직 적지 않은 당첨(최대 1초 남짓)은 잃는다. 당첨 해시도 같이 잃으므로 그 이벤트는 다시 열어야 한다. 운영에서 쓰기 전에 받아들일지 정한다.

## 3. 글로벌 캐시

- `GlobalCache`(get, put, evict, getOrLoad). `snowthing.cache.store`(`SNOWTHING_CACHE_STORE`) local | redis, 기본 local.
- redis: 값을 JSON으로 `cache:{키}`에 TTL과 함께 둔다. 레디스가 실패하면 30초 동안 서버 메모리로 넘어가고 1분에 한 번만 WARN을 남긴다. 돌아오면 서버 메모리를 비운다(장애 동안 쌓인 값과 섞이지 않게). 지우기는 장애 대기 중에도 레디스를 시도한다.
- JSON을 못 읽는 값(모양이 바뀐 옛 값)은 없는 것으로 보고 다시 만든다. 값 모양을 바꿀 때는 키의 `v1`을 올린다.
- 옮긴 것
  - 주간 날씨(`weekly-weather:v1`): 서버 필드에 두던 스냅샷. 이제 여러 서버가 한 번 받은 예보를 같이 쓴다.
  - 리조트 날씨 스냅샷: 운영 빈이 `GlobalWeatherSnapshotStore`로 바뀌었다. 메모리 구현은 테스트용으로 남았다. 새로 받기는 서버 사이에서도 한 번만 한다(4장).
  - 리조트 캠 목록(`resort-cams:v1:active`, 10분): 캠 페이지마다 두 표를 읽던 것을 캐시 한 번으로. 고치는 API가 없어 지우지 않고 TTL로 맞춘다(배포 뒤 최대 10분 옛 목록).
  - 선착순 이벤트 정보(10분). 이벤트는 바뀌지 않는다.
- 그대로 둔 것: `SystemConfigService`(5분 Caffeine). 관리자 설정 변경과 지우기 시점을 함께 봐야 해서 따로 한다.
- 트랜잭션 안에서 바꾼 값의 캐시를 지울 때는 커밋 뒤에 지운다(이번 변경에는 해당 코드가 없다).

## 4. 날씨 새로 받기 잠금 (ADR-4604)

- 처음에는 범위 밖으로 두었다가 이번에 넣었다. 캐시만 레디스로 옮기면 값은 같이 쓰지만, 빈 키나 미리 갱신 때 서버마다 외부를 한 번씩 부른다.
- `global/lock/DistributedLock`. 결과는 잡음(ACQUIRED), 다른 서버가 쥠(HELD_ELSEWHERE), 레디스 장애(UNAVAILABLE) 셋이다. `snowthing.cache.store=redis`일 때만 레디스 잠금이고, local이면 늘 잡았다고 답한다(서버 안 조정만 남음). local에서는 다른 서버가 받은 값을 볼 수 없어 기다려도 소용이 없기 때문이다.
- 레디스 잠금: `SET lock:{캐시 키} 토큰 NX PX 10000`으로 잡고, Lua 스크립트가 값이 내 토큰일 때만 지운다. 받기가 끝나면 성공, 실패와 관계없이 바로 푼다.
- 리조트 기온(`lock:resort-weather:v1:{리조트}`): 서버 안 조정(`LocalWeatherRefreshCoordinator`) 안에서 잡는다. 같은 키 요청은 서버 안에서 하나로 묶이니 잠금은 서버마다 한 번만 시도한다. 요청 수집은 다른 서버가 쥐고 있으면 100ms마다 다시 시도하며 최대 7초 기다리고, 미리 갱신은 건너뛴다.
- 주간 예보(`lock:weekly-weather:v1`): 서버 안 잠금(`loadLock`)을 잡은 뒤 같은 방식으로 잡는다.
- 잠금을 잡은 뒤에는 저장소를 다시 읽는다. 그새 다른 서버가 받아 두었으면 외부를 부르지 않는다.
- 레디스 장애: 잠금 없이 받는다(두 번 받는 것은 괜찮고 못 받는 것은 안 된다). 30초 동안 레디스에 묻지 않고 WARN은 1분에 한 번.

## 5. 켜는 순서 (운영, 사용자 확인 뒤)

1. 마이그레이션 081 적용(새 표 2개).
2. `SNOWTHING_CACHE_STORE=redis`로 캐시만 먼저 켜고 레디스 메모리(100MB 상한)와 WARN을 본다. 날씨 새로 받기 잠금도 이때 같이 켜진다(로그 `distributed lock: redis`).
3. `SNOWTHING_FIRST_COME_ENABLED=true`. 관리자 API로 작은 정원 이벤트를 만들어 신청, 기록, 격리 스트림 길이를 본다.
