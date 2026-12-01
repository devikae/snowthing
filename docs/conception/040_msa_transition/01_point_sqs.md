# 포인트 서비스와 SQS 연동 설계

- 작성: 2026-11-30, 기준 커밋 origin/msa-integration 04416fd
- 티켓: IKA-125 (계획서의 P1). 결정은 2026-12-01 P2에서 아래 제안대로 확정했다.
- 이 문서는 `00_plan.md`의 1단계(포인트 서비스)와 2단계(SQS 연결)를 상세화하고, 계획서 "결정이 필요한 항목"의 2~5번에 답할 근거를 모은다.
- 코드와 마이그레이션 파일은 이 문서에서 만들지 않는다. DDL은 구현 티켓(P4, P6)이 참고할 스케치다.

## 배경

- 댓글을 쓰면 포인트를 쌓는 기능을 별도 서버(point-service)로 만들고, 백엔드와 SQS로 잇는다. 목적은 학습과 설명이다. 서비스 분리, 메시지 큐, 아웃박스, 멱등 처리를 실제 운영 서비스에 한 번 붙여 본다.
- 백엔드에는 이미 아웃박스가 두 개 있다. 검색 색인용 `search_outbox`(`database/production/028_migration_search_outbox.sql`)와 쪽지 메일용 `dm_mail_outbox`(`053_migration_dm_mail_notification.sql`)다. 이번 `point_outbox`는 같은 패턴의 세 번째 사용이다.
- 쪽지 메일(`docs/conception/032_dm_email_notification/`)은 최대 한 번 전달을 택했다. 받는 쪽(SES)에 멱등 키가 없어 재발송이 곧 중복 메일이기 때문이다(ADR-3201). 포인트는 받는 쪽이 우리 서비스라서 중복을 받는 쪽에서 막을 수 있다. 그래서 이번에는 최소 한 번 전달을 택한다. 두 설계의 차이가 이 작업에서 설명할 핵심이다.

## 목표

- 댓글 저장이 커밋되면 포인트 적립 요청도 반드시 남고, 롤백되면 요청도 없다.
- 포인트 서비스, SQS, 릴레이 중 어느 것이 죽어도 댓글 작성은 평소와 같이 성공한다.
- 같은 이벤트가 몇 번 전달되어도 잔액은 한 번만 오른다.
- 처리할 수 없는 메시지는 큐를 막지 않고 DLQ로 빠진다.
- 플래그를 끈 채 배포하면 기존 동작과 기존 테스트가 그대로다.

## 범위

| 포함 | 제외 |
|---|---|
| point-service 구조, 포인트 스키마, 적립 트랜잭션 | 코드 구현, 마이그레이션 파일 작성 (P4, P6) |
| 조회 API(내부 API와 백엔드 프록시), 서비스 간 단기 토큰 | 사용자 토큰 전환 (T1) |
| point_outbox(메인 DB 071), 릴레이 워커, 소비자, DLQ, 메시지 형식 | AWS 리소스 생성 (P10), 배포 파일 (P8) |
| 포인트 DB 생성 방식과 DDL 적용 경로 비교 | 포인트 사용처(상점, 랭킹 등) |
| 포인트 정책 결정 항목, 로컬 SQS 테스트 방식, SQS 요금 | 프론트 표시 화면 (P13) |

## 전체 흐름

```mermaid
sequenceDiagram
  participant U as 브라우저
  participant BE as backend
  participant DB as 메인 DB (snowthing)
  participant R as 릴레이 워커 (backend 안)
  participant Q as SQS snowthing-point-events
  participant PS as point-service
  participant PDB as 포인트 DB (snowthing_point)

  U->>BE: 댓글 작성
  BE->>DB: BEGIN, comment INSERT, search_outbox INSERT, point_outbox INSERT, COMMIT
  BE-->>U: 201
  R->>DB: 선점 TX (PENDING 행을 PROCESSING으로)
  R->>Q: SendMessageBatch (트랜잭션 밖)
  R->>DB: 결과 TX (claim_token이 맞을 때만 SENT)
  PS->>Q: ReceiveMessage (롱 폴링 20초)
  PS->>PDB: BEGIN, point_history INSERT, 잔액 증가, COMMIT
  PS->>Q: DeleteMessage (커밋 뒤에만)
  Note over Q: 5번 받고도 삭제되지 않으면 DLQ로 이동
```

## 1. point-service 구조

### 위치와 구성

- 같은 저장소의 `point-service/` 폴더에 별도 Gradle 프로젝트와 Dockerfile을 둔다(계획서 1단계). 저장소를 나누면 CI와 규칙 문서를 다시 만들어야 한다.
- Spring Boot 버전과 AWS SDK BOM은 백엔드와 맞춘다. 백엔드는 Spring Boot 4.1.3, `software.amazon.awssdk:bom:2.46.7`이다(`backend/build.gradle`). point-service는 `sqs` 모듈만 쓰고, DB 접속은 백엔드처럼 AWS Advanced JDBC Wrapper의 IAM 인증을 쓴다.
- 백엔드에도 `software.amazon.awssdk:sqs` 하나만 추가한다(릴레이용). 새 라이브러리는 이것뿐이다.
- 백엔드 코드를 공유 모듈로 빼지 않는다. 메시지 형식은 이 문서와 양쪽 계약 테스트로 맞춘다. 공유 모듈을 만들면 두 앱의 빌드가 묶여 "따로 배포"라는 분리의 의미가 약해진다.

```text
point-service/
  build.gradle, Dockerfile
  database/                       DDL (결정 4에서 경로 확정)
  src/main/java/.../point/
    account/   PointAccount, PointHistory, PointLedger(적립 트랜잭션)
    consume/   PointEventConsumer(롱 폴링 루프), PointEventMessage(메시지 형식)
    api/       InternalPointController(GET /internal/points/{memberId})
    security/  ServiceTokenVerifier(단기 토큰 검증)
```

### 패키지별 책임

| 구성 | 책임 | 트랜잭션 |
|---|---|---|
| PointEventConsumer | SQS 롱 폴링, 메시지 해석, 적립 호출, 커밋 뒤 삭제 | 없음 (적립 호출만 트랜잭션) |
| PointLedger | 내역 INSERT로 중복 판정, 하루 상한 판정, 잔액 증가 | 메시지 한 건당 한 트랜잭션 |
| InternalPointController | 잔액 조회 | 읽기 전용 |
| ServiceTokenVerifier | 백엔드가 보낸 단기 토큰 검증 | 없음 |

## 2. 포인트 스키마

`snowthing_point` 스키마에 둔다. 메인 스키마의 테이블을 참조하지 않으므로 외래 키가 없다. `member_id`는 메인 DB `member.member_id` 값을 그대로 쓰지만 DB 차원의 제약은 걸 수 없다(스키마와 계정이 다르다).

### point_account

```sql
CREATE TABLE IF NOT EXISTS point_account (
    member_id BIGINT NOT NULL PRIMARY KEY COMMENT '메인 DB member.member_id',
    balance BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT chk_point_account_balance CHECK (balance >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='회원별 포인트 잔액';
```

- 잔액은 내역의 합으로 언제든 다시 계산할 수 있는 캐시다. 그래도 조회마다 합계를 내지 않으려고 따로 둔다.
- `balance >= 0` 제약은 회수(결정 P-3)를 넣을 때 잔액이 음수가 되는 경우를 DB가 막게 하려는 것이다. 회수를 넣지 않으면 걸릴 일이 없다.

### point_history

```sql
CREATE TABLE IF NOT EXISTS point_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL COMMENT '메시지 eventId. 중복 적립 방지의 근거',
    member_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL COMMENT 'COMMENT_CREATED 등',
    amount INT NOT NULL COMMENT '실제 반영한 점수. 하루 상한에 걸리면 0',
    source_type VARCHAR(20) NOT NULL COMMENT 'COMMENT',
    source_id BIGINT NOT NULL COMMENT 'comment_id',
    accrual_date DATE NOT NULL COMMENT 'occurredAt의 KST 날짜. 하루 상한 기준',
    occurred_at DATETIME(6) NOT NULL COMMENT '백엔드에서 사건이 일어난 시각',
    created_at DATETIME(6) NOT NULL COMMENT '포인트 서비스가 처리한 시각',
    CONSTRAINT uk_point_history_event UNIQUE (event_id),
    INDEX idx_point_history_member (member_id, history_id),
    INDEX idx_point_history_member_date (member_id, accrual_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='포인트 적립 내역';
```

- `event_id UNIQUE`가 중복 방지의 근거다. 같은 메시지가 두 번 와도 두 번째 INSERT가 이 제약에 막힌다.
- 하루 상한에 걸린 이벤트도 `amount = 0`으로 남긴다. 남기지 않으면 같은 메시지가 다음 날 다시 왔을 때 새 날짜 기준으로 적립될 수 있다.
- `accrual_date`는 처리 시각이 아니라 `occurredAt` 기준이다. 포인트 서비스가 밤새 꺼져 있다가 다음 날 몰아서 처리해도 댓글을 쓴 날의 상한으로 계산한다.
- 댓글 본문은 저장하지 않는다. ID만 둔다.

### point_daily_accrual (하루 상한을 둘 때만)

```sql
CREATE TABLE IF NOT EXISTS point_daily_accrual (
    member_id BIGINT NOT NULL,
    accrual_date DATE NOT NULL,
    earned INT NOT NULL DEFAULT 0,
    PRIMARY KEY (member_id, accrual_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='회원별 하루 적립 합계';
```

계획서의 테이블은 두 개다. 하루 상한(결정 P-2)을 넣으면 이 표를 하나 더 둔다. 이유는 아래 "동시성"에 적었다. 상한을 넣지 않으면 만들지 않는다.

## 3. 적립 트랜잭션

메시지 한 건을 한 트랜잭션으로 처리한다. JPA 엔티티를 읽어 고친 뒤 저장하는 방식(더티 체킹)이 아니라 SQL 한 문장씩으로 처리한다.

```text
[적립 TX] PointLedger.accrue(message)
 1. INSERT INTO point_history (event_id, member_id, reason, amount, source_type, source_id,
                               accrual_date, occurred_at, created_at)
    VALUES (?, ?, 'COMMENT_CREATED', ?, 'COMMENT', ?, ?, ?, ?)
    ON DUPLICATE KEY UPDATE event_id = event_id
    → 영향 행 0이면 이미 처리한 이벤트다. 아무것도 하지 않고 성공으로 끝낸다.

 2. (하루 상한이 있을 때)
    INSERT INTO point_daily_accrual (member_id, accrual_date, earned) VALUES (?, ?, 0)
    ON DUPLICATE KEY UPDATE earned = earned
    UPDATE point_daily_accrual SET earned = earned + :amount
     WHERE member_id = ? AND accrual_date = ? AND earned + :amount <= :cap
    → 영향 행 0이면 상한에 걸렸다. point_history.amount를 0으로 고치고 끝낸다.

 3. INSERT INTO point_account (member_id, balance, created_at, updated_at)
    VALUES (?, :amount, ?, ?) AS new
    ON DUPLICATE KEY UPDATE balance = point_account.balance + new.balance, updated_at = new.updated_at
 COMMIT
```

- 1번이 중복 판정이다. 계획서대로 내역을 먼저 넣는다. 중복이면 잔액과 상한 표를 건드리지 않고 바로 끝나므로, 중복 메시지가 잠금을 오래 잡지 않는다.
- 중복을 예외(`DataIntegrityViolationException`)로 받지 않고 영향 행 수로 받는다. 스프링 트랜잭션 안에서 예외가 나면 트랜잭션이 롤백 전용으로 표시되어 같은 트랜잭션에서 다른 일을 계속할 수 없다. `ON DUPLICATE KEY UPDATE event_id = event_id`는 값이 바뀌지 않아 영향 행이 0이다. 이 판정은 JDBC URL의 `useAffectedRows=true`에 기대므로 point-service도 백엔드(`application.yml` prod 프로필)와 같이 이 옵션을 켠다.
- `INSERT IGNORE`는 쓰지 않는다. 중복 키 말고도 값 잘림 같은 다른 오류까지 경고로 바꿔 삼키기 때문이다.
- 3번은 계정 행이 없으면 만들고 있으면 더한다. `balance = balance + ?` 한 문장이라 읽고 더하고 쓰는 사이에 다른 트랜잭션이 끼어들 틈이 없다. `AS new` 별칭은 MySQL 8.0.19부터 쓸 수 있고, 예전 `VALUES()` 함수는 8.0.20부터 사용 중단 예정이다. 운영 RDS는 MySQL 8.4.9다(2026-12-01 백엔드 기동 로그로 확인). 이 문법을 그대로 쓸 수 있다.
- 하루 상한은 "조건부 UPDATE의 영향 행 수"로 판정한다. 남은 한도를 SELECT로 읽고 비교하지 않는다.

### 동시성

| 상황 | 일어나는 일 | 결과 |
|---|---|---|
| 같은 회원의 서로 다른 이벤트 두 개가 동시에 처리됨 | 3번에서 같은 계정 행의 배타 잠금을 차례로 얻는다 | 둘 다 반영. 잃어버린 갱신 없음 |
| 같은 이벤트가 두 소비자 스레드에 동시에 전달됨 (표준 큐는 드물게 이렇게 한다) | 먼저 INSERT한 쪽이 유니크 인덱스 레코드 잠금을 쥐고, 뒤쪽 INSERT는 그 잠금을 기다린다. 앞쪽이 커밋하면 뒤쪽은 중복으로 영향 행 0 | 한 번만 반영 |
| 위에서 앞쪽이 롤백됨 | 뒤쪽 INSERT가 성공한다 | 한 번 반영 |
| 같은 회원, 같은 날, 상한 직전에 이벤트 두 개 | 2번 조건부 UPDATE가 같은 행 잠금을 차례로 얻고, 뒤쪽은 앞쪽이 올린 값을 보고 조건을 다시 평가한다 | 상한을 넘지 않음 |

- 하루 상한을 "오늘 내역 합계를 SELECT로 세고 비교"하는 방식으로 하면 두 트랜잭션이 같은 합계를 읽고 둘 다 통과할 수 있다. 막으려면 계정 행을 `FOR UPDATE`로 먼저 잠그고 합계를 읽어야 하는데, REPEATABLE READ에서는 일반 SELECT가 스냅샷을 읽으므로 스냅샷이 언제 만들어지는지까지 따져야 한다. 조건부 UPDATE는 InnoDB가 UPDATE 때 최신 커밋 값을 읽고(현재 읽기) 조건을 평가하므로 이런 계산이 필요 없다. 그래서 상한 표를 따로 둔다.
- 잠금 순서는 모든 트랜잭션에서 history, daily, account 순으로 같다. 서로 반대 순서로 잡는 경로가 없으므로 교착 가능성이 낮다. 그래도 교착이나 잠금 대기 초과가 나면 트랜잭션은 롤백되고 메시지를 삭제하지 않는다. 가시성 제한 시간이 지나면 다시 오고, 1번에서 처음부터 다시 판정한다.
- 이 방식은 추천 카운터의 원자적 증가와 쓰기 멱등성(`docs/conception/022_write_idempotency/01_design.md`, UNIQUE 잠금으로 두 번째 저장을 막음)에서 쓴 방식과 같다.
- P4 완료 조건(같은 이벤트 두 번에 1회만 적립, 동시 100건에 잔액 정확)은 위 표의 첫째, 둘째 줄을 테스트로 확인하는 것이다.

## 4. 조회 API

### 구조

```mermaid
sequenceDiagram
  participant U as 브라우저
  participant BE as backend
  participant PS as point-service
  U->>BE: GET /api/v1/members/me/points (세션 쿠키)
  BE->>BE: 로그인 회원 확인, 단기 토큰 발급 (sub = memberId, 60초)
  BE->>PS: GET /internal/points/{memberId}, Authorization: Bearer 토큰
  PS->>PS: 서명, iss, aud, exp, sub == 경로 memberId 확인
  PS-->>BE: { memberId, balance }
  BE-->>U: { balance, available: true }
  Note over BE,PS: 연결 0.5초, 응답 1초 안에 못 받으면 { balance: null, available: false }
```

- 브라우저는 point-service를 직접 부르지 않는다. 사용자 인증(세션)을 point-service에 들일 필요가 없고, point-service는 외부에 포트를 열지 않는다(`compose.prod.yml`에서 127.0.0.1에만 바인딩, 백엔드는 컴포즈 네트워크로 접근).
- 포트를 닫아도 같은 컴포즈 네트워크의 다른 컨테이너(mcp-bot 등)는 point-service에 닿을 수 있다. 그래서 네트워크 위치만 믿지 않고 토큰을 검증한다.

### point-service 내부 API

| 항목 | 값 |
|---|---|
| 경로 | `GET /internal/points/{memberId}` |
| 인증 | `Authorization: Bearer <단기 토큰>` |
| 성공 | 200 `{ "memberId": 123, "balance": 40 }`. 계정 행이 없으면 balance 0 |
| 토큰 없음, 위조, 만료, sub 불일치 | 401. 본문에 이유를 적지 않는다 |

내역 조회(`/internal/points/{memberId}/history`)는 화면 요구가 생기면 같은 방식으로 추가한다. 이번 범위에서는 잔액만 연다.

### 서비스 간 단기 토큰

`BotDelegationTokenService`(`backend/src/main/java/com/ikae/snowthing/global/security/BotDelegationTokenService.java`)가 선례다. 백엔드가 MCP 봇을 부를 때 HS256으로 서명한 60초짜리 토큰을 만들고, `iss`, `aud`, `iat`, `exp`, `jti`, `scopes`를 검증하며 시계 오차 5초를 허용한다. 서명 비교는 `MessageDigest.isEqual`로 시간 차 공격을 피한다. 같은 구조를 쓰되 다음을 바꾼다.

| 항목 | 봇 토큰 | 포인트 토큰 |
|---|---|---|
| iss / aud | snowthing-backend / snowthing-mcp | snowthing-backend / snowthing-point |
| sub | 회원 publicId | 회원 memberId (point-service는 내부 ID만 안다) |
| scope | snowthing:read | points:read |
| 비밀값 | `SNOWTHING_BOT_DELEGATION_SECRET` | 새 값 `SNOWTHING_POINT_SERVICE_TOKEN_SECRET` (32바이트 이상) |
| 수명 | 60초 | 60초, 요청마다 새로 발급 |

- `sub`와 경로의 memberId가 같아야 통과한다. 토큰 하나가 새어도 그 회원의 잔액만, 60초 동안만 읽을 수 있다.
- 비밀값은 봇과 나눠 쓰지 않는다. 같은 비밀값이면 봇용 토큰을 포인트 서비스에 들이밀 때 `aud` 검사 하나만 남는다. 비밀값을 나누면 하나가 새어도 다른 쪽은 안전하다.
- 발급 코드(백엔드)와 검증 코드(point-service)는 각 앱에 둔다. 공유 모듈로 빼지 않는 이유는 1장과 같다. 형식은 계약 테스트(백엔드가 만든 토큰을 point-service 검증기가 통과시키는지)로 맞춘다.

### 백엔드 프록시와 장애 시 응답

- 경로: `GET /api/v1/members/me/points` (`MemberController`의 `/api/v1/members` 아래). 로그인 필요.
- point-service 호출은 `BotConfig`처럼 `RestClient`에 JDK `HttpClient`를 붙여 연결 제한 0.5초, 응답 제한 1초로 둔다. 재시도하지 않는다. 조회는 다음 화면 진입 때 다시 부르면 된다.
- 실패(연결 거부, 시간 초과, 5xx, 401)하면 200 `{ "balance": null, "available": false }`를 돌려준다. 0을 내려 주면 "포인트가 0점"과 "지금 모름"을 구분할 수 없다. 프론트(P13)는 `available: false`면 "잠시 후 다시 확인" 같은 문구를 보이고 화면은 그대로 둔다.
- 포인트 서비스가 죽어 있을 때 요청마다 1초씩 기다리는 것이 부담이면 실패를 30초 기억하는 간단한 차단기를 둘 수 있다. 조회는 내 정보 화면에서만 부르므로 처음에는 두지 않는다.
- 적립은 비동기라 댓글을 쓴 직후에는 잔액이 아직 오르지 않았을 수 있다. 보통 수 초 안에 반영된다. 프론트 문구에서 즉시 반영을 약속하지 않는다.

## 5. point_outbox (메인 DB 071)

### 넣는 위치

`CommentCommandService.createComment`(`backend/src/main/java/com/ikae/snowthing/domain/comment/service/CommentCommandService.java`)의 끝부분, 보류되지 않은 경로에서 `searchOutbox.commentChanged(saved, false)` 바로 옆에 넣는다.

```java
// 지금 코드
if (matched.isPresent()) {           // 금칙어 보류: 여기서 return
    contentFilter.recordCommentHold(saved, matched.get());
    return response;
}
searchOutbox.commentChanged(saved, false);
// 여기에 pointOutbox.commentCreated(saved) 를 넣는다
eventPublisher.publishEvent(CommentCreatedEvent.from(saved));
postRepository.increaseCommentCount(post.getId());
```

- `PointOutboxWriter.commentCreated`는 `SearchOutboxWriter`, `DmMailOutboxWriter`처럼 `@Transactional(propagation = Propagation.MANDATORY)`로 둔다. 트랜잭션 밖에서 부르면 바로 실패하고, 댓글이 롤백되면 적립 요청도 함께 사라진다. INSERT가 실패하면 댓글도 롤백된다.
- `CommentCreatedEvent`의 `@TransactionalEventListener(AFTER_COMMIT)`(알림이 쓰는 방식, `NotificationEventListener`)에 붙이지 않는다. 커밋 뒤 리스너가 돌기 전에 서버가 꺼지면 이벤트가 사라진다. 아웃박스를 쓰는 이유가 바로 이 틈이다.
- 적재 전 거르는 조건: 적재 플래그가 꺼짐, `saved.getMember() == null`(비회원 댓글), 그리고 결정 P-4, P-6에 따른 제외 대상. 이 판단은 메모리(설정 캐시, 회원 객체)만 보고 DB를 더 조회하지 않는다.

같은 아웃박스를 쓰는 경로는 아래가 전부다. 나머지 댓글 쓰기 경로는 결정에 따라 붙이거나 붙이지 않는다.

| 경로 | 파일 | 지금 하는 일 | 포인트 |
|---|---|---|---|
| 새 댓글, 보류 아님 | `CommentCommandService.createComment` | 색인, 알림 이벤트, 댓글 수 | 적재 |
| 새 댓글, 금칙어 보류 | 같은 메서드의 `matched.isPresent()` 분기 | 보류 기록만 | 적재 안 함 |
| 관리자가 보류 공개 | `FilterHoldAdminService.release` | 색인, 댓글 수. 알림 이벤트는 없음 | 결정 P-7 |
| 작성자가 고쳐서 보류 해제 | `CommentService.applyFilterAfterEdit`의 `releaseFilterHold` | 보류 해제, 댓글 수 | 결정 P-7 |
| 작성자 삭제 | `CommentService.deleteComment` | 소프트 삭제, 색인 삭제 | 결정 P-3 |
| 관리자 블라인드, 삭제 | `AdminCommentService.setBlinded`, `delete` | 숨김 또는 소프트 삭제, 색인 삭제 | 결정 P-3 |
| 신고 임시조치, 삭제, 복구 | `ContentModerationService`의 `hold`, `delete`, `restore` | 숨김, 삭제, 복구 | 결정 P-3 |
| AI 회원 댓글 | `AiMemberActionService.writeComment`가 `CommentService.createComment` 호출 | 사람과 같은 경로 | 결정 P-6 |

### 이벤트 ID

eventId는 무작위 UUID가 아니라 사건에서 정해지는 이름 기반 UUID로 만든다. `UUID.nameUUIDFromBytes("COMMENT_CREATED:" + commentId)`처럼 같은 댓글의 같은 사건은 항상 같은 ID가 된다.

- 보류된 댓글을 공개했다가, 작성자가 다시 금칙어를 넣어 보류되고, 다시 공개되는 경우가 있다(`applyFilterAfterEdit`). 무작위 UUID면 공개될 때마다 새 이벤트가 생겨 두 번 적립된다. 이름 기반이면 같은 ID라 point_outbox의 UNIQUE와 point_history의 UNIQUE가 모두 막는다.
- 아웃박스 행을 보관 기간 뒤에 지워도, 포인트 쪽 `point_history.event_id`가 남아 있어 같은 사건이 다시 적립되지 않는다.
- 대가: eventId가 "전송 시도"가 아니라 "사건"을 가리킨다. 같은 사건을 일부러 다시 보내 재처리하는 용도로는 쓸 수 없다. 포인트에서는 그런 재처리가 필요 없으므로 문제가 없다.

### DDL 스케치

```sql
CREATE TABLE IF NOT EXISTS point_outbox (
    outbox_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL COMMENT '메시지 eventId. 사건에서 정해지는 이름 기반 UUID',
    event_type VARCHAR(30) NOT NULL COMMENT 'COMMENT_CREATED',
    member_id BIGINT NOT NULL,
    comment_id BIGINT NOT NULL,
    occurred_at DATETIME(6) NOT NULL,
    payload_version INT NOT NULL COMMENT '메시지 형식 버전',
    status VARCHAR(20) NOT NULL COMMENT 'PENDING, PROCESSING, SENT, FAILED',
    attempts INT NOT NULL DEFAULT 0,
    due_at DATETIME(6) NOT NULL COMMENT '이 시각부터 선점 대상',
    lease_until DATETIME(6) NULL,
    claim_token CHAR(36) NULL,
    sqs_message_id VARCHAR(100) NULL COMMENT 'SendMessage 응답의 MessageId',
    last_error_code VARCHAR(100) NULL COMMENT '예외 종류 같은 짧은 코드. 본문을 넣지 않는다',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_point_outbox_event UNIQUE (event_id),
    INDEX idx_point_outbox_due (status, due_at, outbox_id),
    CONSTRAINT chk_point_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='포인트 이벤트 outbox';
```

- 메시지 본문(JSON)은 저장하지 않고 컬럼에서 만든다. `search_outbox`, `dm_mail_outbox`처럼 ID만 둔다.
- `member` 외래 키는 걸지 않는다. 회원 탈퇴는 회원 행을 지우지 않고 관련 행을 지우는 방식(`MemberWithdrawalRepository`)이라 외래 키가 없어도 정합성이 깨지지 않는다. 탈퇴 시 대기 중인 point_outbox 행을 지울지는 "범위 밖"에 적었다.
- 적재는 `INSERT ... ON DUPLICATE KEY UPDATE event_id = event_id`로 해서 같은 사건을 두 번 적재해도 한 행만 남긴다(`dm_mail_outbox.insertIfAbsent`와 같은 의도).
- 상태는 쪽지 메일보다 적다. `UNKNOWN`이 없다. 이유는 6장.
- 백엔드 테스트는 `ddl-auto: create-drop`으로 엔티티에서 표를 만들고(`backend/src/test/resources/application.yml`), 운영은 `ddl-auto: validate`다. 그래서 P6은 `PointOutboxEvent` 엔티티를 071과 같은 모양으로 함께 만든다. `SearchOutboxEvent`, `DmMailOutboxEvent`가 같은 이유로 엔티티를 갖고 있다.
- 번호 071은 계획서에서 배정했다. 다른 작업이 main에 먼저 071을 쓰면 통합 브랜치 쪽 번호를 옮긴다. 러너는 같은 번호 두 개를 보면 하나도 적용하지 않고 멈춘다(`scripts/run-production-migrations.sh`의 번호 중복 검사).

## 6. 릴레이 워커

백엔드 안의 폴링 워커다. 쪽지 메일 워커(`DmMailProcessor`, `DmMailScheduler`)의 세 구간 구조를 그대로 쓰고, 결과를 모를 때의 정책만 반대로 한다.

```text
[폴링] 1초 간격, 릴레이 플래그가 꺼져 있으면 DB를 건드리지 않고 끝
 a. lease가 지난 PROCESSING 행 → PENDING (다시 보낸다)
 b. 아래 2~4를 처리할 행이 없을 때까지, 한 주기 최대 20번 반복

[2. 선점 TX, 밀리초]
   SELECT ... FROM point_outbox WHERE status = 'PENDING' AND due_at <= now
    ORDER BY due_at, outbox_id LIMIT 10 FOR UPDATE SKIP LOCKED
   고른 행 → PROCESSING, claim_token, lease_until = now + 30초, attempts + 1
   COMMIT

[3. 트랜잭션 없음]
   SendMessageBatch 한 번 (최대 10건, 메시지마다 Id = outbox_id)

[4. 결과 TX]
   성공한 항목: status = 'SENT', sqs_message_id
   실패한 항목: 재시도 가능하면 PENDING, due_at = now + 백오프
              재시도 불가(형식 오류 등 발신자 잘못)면 FAILED
   모두 WHERE outbox_id IN (...) AND status = 'PROCESSING' AND claim_token = ?
   바뀐 행 수가 다르면 늦은 워커로 보고 경고만 남긴다
```

```mermaid
flowchart TD
  P["PENDING 대기"] -->|선점| I["PROCESSING 전송 중"]
  I -->|SQS 성공 응답| S["SENT 전송 완료"]
  I -->|실패, 시간 초과, lease 만료| P
  I -->|발신자 잘못으로 거절| F["FAILED 운영자 확인"]
```

- SQS 호출 동안 DB 커넥션과 행 잠금을 쥐지 않는다. 쪽지 메일과 같은 이유다(`docs/conception/032_dm_email_notification/01_design.md` "트랜잭션과 워커 흐름").
- 시간 초과와 lease 만료를 다시 보낸다. 쪽지 메일은 같은 상황을 UNKNOWN으로 두고 자동 재발송하지 않았다(ADR-3201). SQS는 받았는데 응답만 잃은 경우가 있어 같은 메시지가 두 번 들어갈 수 있지만, 같은 eventId라 소비자가 한 번만 적립한다. 누락보다 중복이 싸다.
- SDK 재시도는 기본값을 쓴다. 쪽지 메일은 SDK가 몰래 재시도하면 앱이 모르는 중복 메일이 생겨 재시도를 0회로 껐다. 여기서는 중복이 무해하므로 끌 이유가 없다. 시도당 2초, 전체 5초 제한은 둔다. lease 30초는 전체 제한보다 충분히 길다.
- 재시도 횟수에 상한을 두지 않는다. SQS가 오래 죽어 있으면 행은 PENDING으로 남고 백오프 상한(5분)마다 다시 시도한다. 상한을 두고 FAILED로 넘기면 SQS가 살아난 뒤 사람이 손으로 되살려야 한다. 대신 "가장 오래된 PENDING 행의 나이"를 로그와 관리자 지표로 본다.
- 백오프는 쪽지 메일의 equal jitter 방식(`DmMailProcessor.backoff`)을 그대로 쓴다. 기본 5초, 상한 5분.
- SENT 행은 7일 뒤 지운다(`DmMailScheduler.purge` 방식). FAILED는 남긴다.
- 표준 큐를 쓴다. 적립은 순서가 바뀌어도 합이 같아 FIFO 큐가 필요 없다. FIFO의 중복 제거(5분 창)에 기대지 않고 소비자 쪽 유니크 제약으로 막으므로 표준 큐로 충분하다.

## 7. 소비자 (point-service)

```text
루프 (전용 스레드 1개, 앱 종료 시 멈춤)
  ReceiveMessage(WaitTimeSeconds = 20, MaxNumberOfMessages = 10)
  메시지마다
    1. JSON 해석, version 확인, 필수 값 확인
       → 실패하면 로그만 남기고 삭제하지 않는다 (가시성 제한 뒤 다시 오고, 5번째 뒤 DLQ)
    2. PointLedger.accrue(message)  // 3장의 트랜잭션. 중복이면 바로 성공
       → 예외면 삭제하지 않는다
    3. 커밋이 끝난 뒤 DeleteMessage (모아서 DeleteMessageBatch)
       → 삭제가 실패하면 다시 오지만 1번 판정에서 중복으로 끝난다
```

```mermaid
sequenceDiagram
  participant Q as SQS
  participant C as 소비자
  participant DB as 포인트 DB
  C->>Q: ReceiveMessage (최대 20초 대기)
  Q-->>C: 메시지 (이 순간부터 가시성 제한 30초 동안 다른 소비자에게 안 보임)
  C->>DB: 적립 TX COMMIT
  C->>Q: DeleteMessage
  Note over C,Q: 커밋 전에 죽으면 30초 뒤 다시 보이고, 받은 횟수가 늘어난다
  Note over Q: 받은 횟수가 5를 넘으면 SQS가 DLQ로 옮긴다
```

- 롱 폴링: 큐가 비어 있으면 SQS가 최대 20초 기다렸다가 빈 응답을 준다. 짧은 폴링보다 빈 요청이 적어 요금과 CPU를 아낀다. 최대 대기 시간은 20초다(AWS 문서, 아래 "SQS 요금"의 출처).
- 삭제는 반드시 커밋 뒤다. 삭제를 먼저 하고 적립 중에 죽으면 메시지가 사라진다. 커밋 뒤 삭제 전에 죽으면 같은 메시지가 다시 오지만 유니크 제약이 막는다.
- 가시성 제한 시간은 큐 설정 30초로 둔다. 적립 트랜잭션은 밀리초 단위라 충분하다. 처리 중에 가시성이 끝나 다른 스레드가 같은 메시지를 받는 일은 거의 없고, 생겨도 3장의 "같은 이벤트 동시 전달" 줄로 처리된다.
- 처리 불가 메시지를 바로 지우지 않고 DLQ로 보내는 이유: 지우면 원인을 볼 수 없다. DLQ에 남겨 경보를 받고, 고친 뒤 SQS의 재전송(redrive) 기능으로 원래 큐에 되돌린다.
- 소비자 스레드는 하나로 시작한다. 처리량이 부족하면 늘린다. 운영 메모리가 빠듯해(계획서 3단계) 스레드와 커넥션 풀을 작게 둔다.
- 종료 처리: 앱 종료 신호를 받으면 새 ReceiveMessage를 하지 않고 지금 처리 중인 메시지까지만 끝낸다. 못 끝낸 메시지는 삭제되지 않았으므로 가시성 제한 뒤 다시 온다.

### 큐 설정 (P10에서 만든다)

| 항목 | 주 큐 `snowthing-point-events` | DLQ `snowthing-point-events-dlq` |
|---|---|---|
| 종류 | 표준 | 표준 |
| 가시성 제한 시간 | 30초 | 기본값 |
| 메시지 보관 기간 | 14일 (최대값) | 14일 |
| 받기 대기 시간 | 20초 | 기본값 |
| 재전송 정책 | maxReceiveCount 5, 대상 DLQ | 없음 |
| 경보 | 가장 오래된 메시지 나이 | 메시지 수 1 이상 |

- 보관 기간을 기본값(4일)보다 길게 잡는 이유: 포인트 서비스가 긴 연휴 동안 죽어 있으면 4일이 지난 메시지는 SQS가 조용히 지운다. 백엔드 쪽 아웃박스는 이미 SENT라 다시 보내지 않으므로 그대로 누락이다.
- DLQ의 보관 기간은 원래 메시지가 처음 큐에 들어온 시각부터 센다. 주 큐에서 오래 머문 메시지는 DLQ에서 일찍 사라질 수 있으므로 둘 다 최대로 둔다.

## 8. 메시지 형식

```json
{
  "version": 1,
  "eventId": "6f1c1b7e-3a4d-3c2b-9e8f-0a1b2c3d4e5f",
  "type": "COMMENT_CREATED",
  "memberId": 123,
  "commentId": 456,
  "occurredAt": "2026-11-30T23:10:00+09:00"
}
```

| 필드 | 뜻 | 비고 |
|---|---|---|
| version | 형식 버전 | 소비자가 모르는 버전이면 처리하지 않고 DLQ로 보낸다 |
| eventId | 사건 ID (이름 기반 UUID) | point_history.event_id |
| type | 사건 종류 | 지금은 COMMENT_CREATED만. 회수를 넣으면 COMMENT_REMOVED 추가 |
| memberId | 메인 DB member_id | 브라우저에 나가지 않는 내부 ID |
| commentId | 메인 DB comment_id | 적립 근거 추적용 |
| occurredAt | 사건 시각, KST 오프셋 포함 | 하루 상한의 날짜 기준 |

- 댓글 본문, 닉네임, 이메일, IP는 넣지 않는다. 큐와 DLQ는 사람이 콘솔에서 열어 볼 수 있는 곳이라 개인정보를 두지 않는다.
- 필드를 추가할 때는 소비자가 모르는 필드를 무시하게 한다. 의미가 바뀌는 변경만 version을 올린다. 버전을 올릴 때는 소비자를 먼저 배포한다.
- 크기는 300바이트 안팎이다. SQS는 64KB 단위로 요금을 매기므로 메시지 하나가 요청 하나다.

## 9. 전달 보장: 최소 한 번

| 구간 | 실패 | 결과 | 막는 장치 |
|---|---|---|---|
| 댓글 TX | 커밋 전 실패 | 댓글도 적립 요청도 없음 | 같은 트랜잭션 (MANDATORY) |
| 커밋 뒤, 릴레이 전 | 백엔드 재시작 | 행이 PENDING으로 남아 재기동 뒤 전송 | 아웃박스 |
| 릴레이 | SQS가 받았는데 응답 유실 | 다음 시도에서 한 번 더 전송, 큐에 두 개 | 소비자 쪽 event_id UNIQUE |
| 릴레이 | 전송 뒤 SENT 기록 전 종료 | lease 만료 뒤 다시 전송 | 같음 |
| 소비자 | 적립 커밋 뒤 삭제 전 종료 | 가시성 제한 뒤 다시 받음 | 같음 |
| 소비자 | 적립 중 예외 | 롤백, 다시 받음, 5번째 뒤 DLQ | 재전송 정책 |

쪽지 메일과 비교하면 다음과 같다.

| | 쪽지 메일 (032) | 포인트 (이번) |
|---|---|---|
| 받는 쪽 | SES (남의 서비스) | point-service (우리 서비스) |
| 받는 쪽 멱등 처리 | 불가. 멱등 키가 없음 | 가능. event_id UNIQUE |
| 결과를 모를 때 | UNKNOWN, 자동 재발송 없음 | 다시 보냄 |
| 보장 | 최대 한 번 (누락 감수, 중복 방지) | 최소 한 번 + 멱등 소비 = 결과적으로 한 번 |
| SDK 재시도 | 0회 | 기본값 |

"정확히 한 번 전달"을 만든 것이 아니다. 전달은 여러 번 일어날 수 있고, 받는 쪽이 같은 사건을 한 번만 반영하게 만든 것이다.

## 10. 플래그

쪽지 메일처럼 적재와 릴레이를 따로 켠다(`DmMailProperties`의 `enqueueEnabled`, `sendEnabled`).

| 플래그 | 환경변수 | 기본 | 꺼져 있을 때 |
|---|---|---|---|
| 적재 | `SNOWTHING_POINT_ENQUEUE_ENABLED` | false | `PointOutboxWriter`가 아무것도 쓰지 않는다. 댓글 경로는 지금과 똑같다 |
| 릴레이 | `SNOWTHING_POINT_RELAY_ENABLED` | false | 워커가 DB를 건드리지 않는다. 적재된 행은 PENDING으로 쌓인다 |
| 큐 주소 | `SNOWTHING_POINT_QUEUE_URL` | 빈 값 | 릴레이가 켜져 있어도 빈 값이면 전송하지 않고 시작 로그에 경고 |
| SQS endpoint | `SNOWTHING_POINT_SQS_ENDPOINT` | 빈 값 | 빈 값이면 실제 SQS. 로컬과 테스트에서 에뮬레이터 주소를 넣는다 |

- 켜는 순서는 계획서 3단계 그대로다. 적재만 켜서 행이 쌓이는지 보고, 릴레이를 켜서 적립까지 본다.
- 적재를 먼저 오래 켜 두면 행이 쌓인다. 릴레이를 켜는 순간 쌓인 만큼 한꺼번에 보내지만, 포인트는 늦게 들어와도 문제가 없어 쪽지 메일처럼 기한 지난 행을 버리지 않는다.
- 새 환경변수는 `prod.env`뿐 아니라 `compose.prod.yml`의 environment 목록에도 넣는다(P8).
- 관리자 화면 스위치(쪽지 메일의 IKA-109, `DmMailSwitches`)는 처음에는 만들지 않는다. 결정 항목 O-3.

## 11. 장애 시나리오

| 장애 | 댓글 작성 | 적립 | 복구 | 알아채는 방법 |
|---|---|---|---|---|
| point-service 다운 | 정상 | 멈춤. 메시지는 큐에 쌓임 | 재기동하면 쌓인 것부터 처리 | 큐의 가장 오래된 메시지 나이 경보 |
| point-service 다운 (조회) | 정상 | 해당 없음 | 자동 | 조회 응답 `available: false` |
| 포인트 DB 다운 | 정상 | 적립 TX 실패, 메시지 반복 수신, 5번 뒤 DLQ | DB 복구 뒤 DLQ 재전송 | DLQ 메시지 수 경보 |
| SQS 장애 또는 권한 오류 | 정상 | 멈춤. point_outbox에 PENDING 쌓임 | SQS 복구 뒤 릴레이가 자동 재전송 | 가장 오래된 PENDING 나이 (로그, 관리자 지표) |
| 백엔드 재시작 | 재시작 동안 불가 (기존과 같음) | PENDING 행은 재기동 뒤 전송 | 자동 | 없음 |
| 릴레이가 보내고 기록 전 종료 | 정상 | 중복 전송, 한 번만 적립 | 자동 | 중복 처리 로그 |
| 소비자가 적립 뒤 삭제 전 종료 | 해당 없음 | 중복 수신, 한 번만 적립 | 자동 | 중복 처리 로그 |
| 형식이 깨진 메시지 | 해당 없음 | 그 메시지만 DLQ, 나머지는 정상 | 원인 수정 뒤 재전송 또는 폐기 | DLQ 경보 |
| point_outbox INSERT 실패 | 댓글도 롤백, 오류 응답 | 해당 없음 | 원인 수정 | 오류 로그 |
| 큐 보관 기간(14일) 초과 | 정상 | 그 메시지 누락 | 아웃박스 SENT 기록과 point_history 대조로 찾아 재적재 | 경보가 14일 동안 울렸어야 함 |

- 마지막 두 줄이 이 설계가 남기는 위험이다. 적재 INSERT 실패는 댓글 작성까지 막는다. 아웃박스를 같은 트랜잭션에 넣는 대가이고, 검색과 쪽지 메일 아웃박스도 같은 대가를 치르고 있다. 표가 단순해 실패할 일이 드물다.
- 2GB 서버의 메모리 부족으로 point-service가 반복해서 죽는 경우는 "point-service 다운"과 같다. 댓글에는 영향이 없다. 메모리는 P9 측정 뒤 결정 6에서 다룬다.

## 12. 검증 실험 (P7)

자동 테스트와 별개로 프로세스 단위 실험 세 개를 하고, 결과는 `docs/conception/040_msa_transition/` 아래 검증 기록 파일에 쪽지 메일의 `02_verification.md`처럼 이벤트 수, 큐 메시지 수, DB 최종 상태로 적는다. 측정하지 않은 값은 빈칸으로 둔다.

공통 조건: 로컬 MySQL에 `snowthing`과 `snowthing_point`, 로컬 SQS(결정 5)에 주 큐와 DLQ(maxReceiveCount 5), 백엔드 하나, point-service 하나. 실험 시간을 줄이려고 가시성 제한을 짧게(예: 3초) 둔다.

| 실험 | 절차 | 기대 결과 | 기록할 것 |
|---|---|---|---|
| 1. 소비자를 내린 채 작성 | point-service를 내린다. 회원 10명이 댓글 30개를 쓴다. 큐 메시지 수를 확인하고 point-service를 띄운다 | 내려가 있는 동안 point_outbox SENT 30, 큐 30. 재기동 뒤 point_history 30, 잔액 합 = 30 × 점수 | 시점별 outbox 상태, 큐 메시지 수, 내역 수, 잔액 |
| 2. 같은 메시지 두 번 | (a) 같은 eventId 메시지를 큐에 직접 두 번 넣는다. (b) 소비자를 적립 커밋 직후, 삭제 전에 강제 종료하고 다시 띄운다 | 두 경우 모두 point_history 1행, 잔액 1회 증가, 중복 처리 로그 1건 | 받은 횟수, 내역 수, 잔액, 로그 |
| 3. 처리 불가 메시지 | version 99 메시지 하나와 정상 메시지 다섯 개를 섞어 넣는다 | 정상 다섯 개는 적립. 처리 불가 메시지는 5번 받은 뒤 DLQ에 1개. 주 큐는 비고 다른 메시지를 막지 않음 | 받은 횟수(ApproximateReceiveCount), DLQ 메시지 수, 걸린 시간 |

자동 테스트로 확인할 것 (P4, P6, P7)

- 적재: 플래그 꺼짐이면 0행, 켜짐이면 1행. 비회원 댓글 0행. 보류 댓글 0행. 댓글 저장 뒤 예외면 둘 다 0. 같은 사건 두 번 적재해도 1행.
- 릴레이: 성공이면 SENT. 연결 거부, 시간 초과면 PENDING으로 돌아가고 due_at 백오프. 일부만 실패한 배치는 항목별로 기록. lease 만료 행은 다시 전송. 두 워커가 같은 행을 잡지 않음(SKIP LOCKED와 claim_token).
- 적립: 같은 이벤트 두 번에 1회만 적립. 다른 이벤트 100건 동시 처리에 잔액 정확. 상한 직전 동시 이벤트에서 상한을 넘지 않음.
- 조회: 토큰 없음, 만료, 위조, 다른 회원 sub면 401. point-service가 꺼져 있으면 백엔드가 1초 안에 `available: false`.
- 기존 테스트: 플래그 기본값(꺼짐)으로 백엔드 테스트 전부 통과.

## 13. SQS 요금

확인 날짜: 2026-11-30. 출처는 AWS 요금 페이지(https://aws.amazon.com/sqs/pricing/)와 같은 내용을 담은 AWS Price List API의 서울 리전 파일(https://pricing.us-east-1.amazonaws.com/offers/v1.0/aws/AWSQueueService/current/ap-northeast-2/index.json, publicationDate 2026-11-25)이다. 요금 페이지는 표를 스크립트로 그려 본문에서 금액을 읽지 못했고, 금액은 Price List API 파일에서 읽었다.

| 항목 | 값 (서울, ap-northeast-2) |
|---|---|
| 무료 | 매월 요청 100만 건. 모든 리전 합산(GovCloud 제외) |
| 표준 큐 | 월 1천억 건까지 100만 건당 0.40달러, 그 다음 1천억 건까지 0.35달러, 그 위 0.32달러 |
| FIFO 큐 | 100만 건당 0.50달러부터 |
| 요청을 세는 단위 | API 호출 한 번. 본문 64KB마다 1건 (1MiB면 16건) |
| 데이터 전송 | 같은 리전 안이면 SQS 송수신에 전송 요금 없음 |

롱 폴링의 빈 응답도 ReceiveMessage 호출이므로 요청으로 센다. 그래서 메시지가 없어도 소비자 스레드 하나가 요청을 만든다.

| 요청 출처 | 계산 | 월 요청 수 (30일) |
|---|---|---|
| 소비자 대기 (스레드 1개, 20초 롱 폴링) | 86,400초 ÷ 20초 × 30일 | 약 129,600 |
| 댓글 한 개당 | SendMessage 1 + ReceiveMessage 최대 1 + DeleteMessage 1 | 최대 3 |
| 예: 월 댓글 1만 개 | 129,600 + 30,000 | 약 159,600 |

- 월 댓글이 25만 개를 넘지 않으면 무료 100만 건 안이다(129,600 + 3 × 250,000 = 879,600). 배치 전송과 배치 삭제를 쓰면 댓글당 요청은 더 줄어든다.
- 무료 100만 건은 계정 전체 합산이다. 이 계정이 다른 곳에서 SQS를 쓰는지는 확인하지 않았다. P10에서 Billing 콘솔로 확인한다.
- CloudWatch 경보(DLQ 메시지 수, 가장 오래된 메시지 나이) 요금은 SQS 요금과 별도이고 이번에 확인하지 않았다. P10에서 확인한다.
- 지금 서비스 댓글 수는 확인하지 않았다. 위 표는 공식에 넣어 볼 예시다.

## 결정 항목

요약 표의 "계획서"는 `00_plan.md` "결정이 필요한 항목"의 번호다. 각 항목의 선택지와 장단점은 표 아래에 있다.

2026-12-01 P2에서 아래 표의 제안을 모두 그대로 확정했다.

| 번호 | 결정할 것 | 확정 | 계획서 |
|---|---|---|---|
| P-1 | 댓글 한 개당 점수 | 10점, 답글도 같음 | 2 |
| P-2 | 하루 상한 | 하루 100점(댓글 10개), KST 날짜, occurredAt 기준 | 2 |
| P-3 | 삭제나 숨김 때 회수 | 처음에는 회수하지 않음 | 2 |
| P-4 | 익명 댓글 | 회원이 쓴 익명 댓글은 적립 | 2 |
| P-5 | 비회원 댓글 | 적재하지 않음 | 2 |
| P-6 | AI 회원 | 사람과 똑같이 적립 | 2 |
| P-7 | 보류 해제 때 적립 | 공개되는 순간 적립, 같은 댓글은 한 번만 | 2 |
| D-3 | 포인트 DB 위치 | 같은 RDS, 스키마와 계정 분리 | 3 |
| D-4 | 포인트 DDL 적용 경로 | `point-service/database/` + 같은 러너를 스키마별로 한 번 더 | 4 |
| D-5 | 로컬 SQS 테스트 방식 | 실험과 통합 테스트는 ElasticMQ, 릴레이 실패 주입만 작은 가짜 서버 | 5 |
| O-1 | 조회 실패 응답 | `{ balance: null, available: false }` | 없음 |
| O-2 | 서비스 토큰 비밀값 | 새 비밀값 | 없음 |
| O-3 | 플래그 위치 | 환경변수만 | 없음 |

### P-1 댓글 한 개당 점수

| 선택지 | 장점 | 단점 |
|---|---|---|
| 1점 | 가장 단순 | 나중에 다른 활동을 더 작게 주고 싶을 때 소수가 필요 |
| 10점 | 다른 활동(글, 추천 받기 등)을 1점 단위로 차등 줄 여지 | 숫자가 커 보일 뿐 의미는 같음 |
| 글자 수에 따라 | 성의 있는 댓글을 우대 | 길게 늘여 쓰기 유도, 메시지에 길이를 실어야 함 |

제안: 10점. 답글도 댓글과 같게 준다. 점수는 point-service 설정값으로 두어 바꿔도 메시지 형식이 바뀌지 않게 한다.

### P-2 하루 상한

| 선택지 | 장점 | 단점 |
|---|---|---|
| 없음 | 표 두 개로 끝. 구현이 가장 단순 | 도배하면 무한히 쌓임. 회수가 없으면 쓰고 지우기 반복으로도 쌓임 |
| 하루 점수 상한 (조건부 UPDATE, `point_daily_accrual`) | 도배 보상을 막음. 동시성 판단이 명확 | 표 하나 추가 |
| 하루 상한을 내역 합계로 계산 | 표 추가 없음 | 동시 처리에서 상한을 넘지 않으려면 잠금과 스냅샷을 따로 따져야 함 (3장) |

제안: 하루 100점(댓글 10개). 날짜는 KST, `occurredAt` 기준. 상한에 걸린 이벤트도 내역에 0점으로 남긴다. 계획서 제안("하루 상한으로 도배 방지")과 같다.

### P-3 삭제나 관리자 숨김 때 회수

| 선택지 | 장점 | 단점 |
|---|---|---|
| 회수하지 않음 | 이벤트 종류가 하나. 댓글 쓰기 경로 한 곳만 건드림 | 쓰고 지우기로 포인트를 모을 수 있음 (상한이 하루 한도로 묶음) |
| 삭제와 관리자 삭제만 회수 | 가장 흔한 악용을 막음 | `CommentService.deleteComment`, `AdminCommentService.delete`, `ContentModerationService.delete`에 적재 추가. 회수 이벤트가 적립보다 먼저 도착하는 순서 문제를 처리해야 함 |
| 숨김(블라인드, 임시조치)도 회수하고 복구 때 되돌림 | 가장 정확 | 숨김, 복구, 만료 복구(`releaseExpiredHolds`)까지 경로가 많고 상태가 왔다 갔다 함 |

제안: 처음에는 회수하지 않는다. 하루 상한이 악용의 최대치를 하루 100점으로 묶는다. 회수가 필요해지면 `COMMENT_REMOVED` 이벤트를 추가하고, 표준 큐는 순서를 보장하지 않으므로 "적립 내역이 아직 없는 회수"는 내역만 남기고 나중에 온 적립을 0점으로 처리하는 규칙을 그때 설계한다. 스키마는 `source_type`, `source_id`를 이미 갖고 있어 추가만 하면 된다.

### P-4 익명 댓글

로그인 회원이 익명으로 쓰면 `Comment.member`가 채워진다(`CommentService.createComment`의 익명 분기). 비회원 익명은 member가 없다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| 적립 | 회원 활동을 똑같이 보상. 분기 없음 | 포인트 내역에 회원과 익명 댓글의 연결이 남음 |
| 적립하지 않음 | 익명 도배에 보상이 없음 | 같은 회원의 활동인데 차별. 적재 조건 분기 추가 |

제안: 적립한다. 회원과 익명 댓글의 연결은 메인 DB `comment.member_id`에 이미 있으므로 새로 생기는 노출이 아니다. 포인트 잔액과 내역은 본인만 본다. 도배는 하루 상한이 막는다.

### P-5 비회원 댓글

| 선택지 | 장점 | 단점 |
|---|---|---|
| 적재하지 않음 | 받을 계정이 없으므로 자연스러움 | 없음 |
| memberId 없이 적재하고 소비자가 버림 | 이벤트 기록이 남음 | 큐 요청과 저장 공간 낭비 |

제안: 적재하지 않는다. `saved.getMember() == null`이면 `PointOutboxWriter`가 바로 끝낸다. 계획서와 같다.

### P-6 AI 회원

`AiMemberActionService.writeComment`는 `CommentService.createComment`를 그대로 부르므로 아무것도 하지 않으면 적립된다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| 똑같이 적립 | 댓글 경로에 분기가 없음. AI 회원이 어디서도 사람과 다르게 보이지 않음 | 포인트 통계에 AI 몫이 섞임 |
| 적재 단계에서 제외 (`AiMemberRoster.memberIds()`) | 통계가 사람 기준 | 댓글 경로가 AI 명단에 의존. 나중에 포인트 랭킹 같은 공개 화면이 생기면 AI 회원만 포인트가 0이라 드러남 |

제안: 똑같이 적립한다. AI 회원은 사용자에게 사람과 구분되지 않아야 한다는 운영 원칙과도 맞다. 통계가 필요하면 조회 쪽에서 명단으로 거른다.

### P-7 보류 해제 때 적립

금칙어로 보류된 댓글은 적재하지 않는다. 공개되는 경로는 두 개다. 관리자가 공개(`FilterHoldAdminService.release`)하거나, 작성자가 고쳐서 금칙어가 빠지면 공개된다(`CommentService.applyFilterAfterEdit`). 두 경로 모두 지금은 검색 색인과 댓글 수만 갱신하고 `CommentCreatedEvent`는 내지 않는다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| 적립하지 않음 | 쓰기 경로 한 곳만 건드림 | 오탐으로 보류됐다 공개된 사람만 손해 |
| 공개 순간 적립 (두 경로에 적재 추가) | 공개된 댓글은 모두 같은 대우 | 공개, 재보류, 재공개 때 중복 위험. 이름 기반 eventId로 막음 |

제안: 공개 순간 적립한다. 두 공개 경로에 같은 `pointOutbox.commentCreated(comment)`를 넣는다. eventId가 댓글에서 정해지므로 몇 번 공개되어도 한 번만 적립된다. occurredAt은 공개 시각으로 둔다(그날의 상한에 들어감).

### D-3 포인트 DB 위치 (계획서 결정 3)

| 선택지 | 장점 | 단점 |
|---|---|---|
| 같은 RDS, 같은 스키마에 `point_` 표 | 추가 작업 없음 | 서비스별 DB라고 말할 수 없음. 백엔드 계정이 포인트 표를 바로 고칠 수 있음 |
| 같은 RDS, 다른 스키마 `snowthing_point`와 전용 계정 | 인스턴스 요금 추가 없음. 권한으로 경계를 만듦. 백엔드 계정은 포인트 스키마를, 포인트 계정은 메인 스키마를 볼 수 없음 | 인스턴스 장애와 부하는 함께 받음. 스키마 간 JOIN이 기술적으로는 가능해 규칙으로 막아야 함 (권한으로 막힘) |
| 별도 RDS 인스턴스 | 장애와 부하까지 분리 | 인스턴스 하나만큼 요금 추가(금액은 이번에 확인하지 않음), 백업, 파라미터, 보안 그룹, IAM 설정이 두 벌 |

제안: 같은 RDS, 스키마와 계정 분리. 계획서 제안과 같다. P10에서 직접 할 일은 다음과 같다.

- `CREATE DATABASE snowthing_point` (문자셋 utf8mb4, 메인과 같은 정렬)
- 앱 계정: 백엔드처럼 IAM 인증 사용자(`AWSAuthenticationPlugin`)로 만들고 `snowthing_point.*`에 SELECT, INSERT, UPDATE, DELETE만 준다. EC2 역할에 이 사용자에 대한 `rds-db:connect` 권한을 추가한다.
- 마이그레이션 계정: D-4 결과에 따라 기존 마이그레이션 계정에 `snowthing_point.*` DDL 권한을 주거나 포인트 전용 마이그레이션 계정을 만든다.
- 백엔드 앱 계정에는 `snowthing_point` 권한을 주지 않는다.

### D-4 포인트 DDL 적용 경로 (계획서 결정 4)

`scripts/run-production-migrations.sh`는 첫 인자로 디렉터리를 받고(`MIGRATION_DIRECTORY="${1:-database/production}"`), DB 이름과 계정은 환경변수(`SNOWTHING_MIGRATION_DB_NAME`, `SNOWTHING_MIGRATION_DB_USERNAME`)로 받는다. 적용 기록 표 `schema_migration`은 접속한 스키마 안에 만든다. 운영에서는 `deploy-backend.yml`이 `scripts/run-production-migrations.sh database/production`으로 부른다. 즉 스크립트를 고치지 않고 디렉터리와 DB 이름만 바꿔 한 번 더 부를 수 있다. `CREATE DATABASE`, `CREATE USER`, `GRANT`는 이 계정 권한 밖일 가능성이 커서 D-3의 P10 작업으로 뺐다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. `point-service/database/`에 `001_migration_*.sql`로 따로 번호를 매기고, point-service 배포 워크플로가 같은 러너를 `SNOWTHING_MIGRATION_DB_NAME=snowthing_point`로 한 번 더 부름 | 스크립트 수정 없음. 체크섬 검사, 번호 중복 검사, 잠금 대기 10초 제한, 오류 원문 숨김을 그대로 씀. 앱 계정은 DML만 가짐(최소 권한). 메인과 같은 리뷰 방식 | 포인트 배포 워크플로에 마이그레이션 단계 추가(P8). 마이그레이션 계정에 두 번째 스키마 권한 필요. 번호 체계가 둘 |
| B. point-service 기동 시 적용 (Flyway 같은 도구) | 앱과 스키마가 같이 움직임. 로컬과 테스트가 편함 | 앱 계정에 CREATE, ALTER 권한 필요(최소 권한 위반). 저장소에 마이그레이션 방식이 둘. 새 라이브러리 도입. 기동 중 잠금 대기로 헬스체크 실패 가능 |
| C. 기동 시 `spring.sql.init`으로 `CREATE TABLE IF NOT EXISTS` 실행 | 의존성 추가 없음 | 버전과 체크섬 기록이 없음. ALTER를 다룰 수 없어 두 번째 변경부터 막힘. B와 같은 권한 문제 |
| D. P10에서 손으로 한 번 적용 | 가장 빠름 | 기록이 없고, 다음 변경 때 어디까지 적용됐는지 모름 |

제안: A. 메인 DB와 같은 규칙(번호, 체크섬, 두 번 실행해도 안전)을 그대로 쓰고, point-service 앱 계정은 DDL 권한을 갖지 않는다. 운영 적용 순서는 계획서 3단계의 "켜는 순서" 1번(포인트 스키마와 계정 확인) 바로 뒤에 둔다. 로컬과 CI는 같은 파일을 러너로 두 번 적용해 다시 실행해도 오류가 없는지 확인한다(`verify-production-migration-rerun.sh`와 같은 검사). point-service 테스트의 표는 백엔드처럼 엔티티에서 만들되, 운영 `ddl-auto: validate`로 DDL과 엔티티가 어긋나면 기동이 실패하게 한다.

### D-5 로컬 SQS 테스트 방식 (계획서 결정 5)

쪽지 메일은 가짜 SES를 직접 만들었다(`backend/src/test/java/com/ikae/snowthing/testsupport/FakeSesServer.java`, JDK 내장 `HttpServer`). 그때 시험하려던 것은 공급자의 실패 방식(수락 후 응답 없음, 수락 전 끊김, 429, 500)이었다. 에뮬레이터는 이런 실패를 마음대로 일으킬 수 없어서 직접 만든 서버가 맞았다.

이번에 시험할 것은 성격이 다르다. 실험 2와 3은 "가시성 제한이 끝나면 다시 보인다", "다섯 번 받으면 DLQ로 간다" 같은 큐 자체의 동작에 기대는데, 직접 만든 가짜 서버에서 이를 확인하면 우리가 SQS를 이렇게 이해했다는 가정을 우리 코드로 다시 확인하는 셈이 된다. 또 AWS SDK v2의 SQS 클라이언트는 요청을 AWS JSON 프로토콜로 보내므로, 가짜 서버는 SendMessageBatch, ReceiveMessage(롱 폴링), DeleteMessageBatch, 가시성 제한, 받은 횟수, 재전송 정책을 그 프로토콜로 구현해야 한다. 가짜 SES보다 훨씬 크다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| 직접 만든 가짜 SQS 서버 | 의존성 없음. 실패 주입(응답 지연, 수락 후 응답 유실)이 자유로움. 가짜 SES와 같은 방식 | 큐 동작을 직접 구현해야 하고, 실험이 SQS가 아니라 우리 구현을 검증함. JSON 프로토콜 구현량이 큼 |
| ElasticMQ (Docker `softwaremill/elasticmq-native`, 또는 JVM 안에 내장) | SQS 호환 서버. 가시성 제한, DLQ(`max-receive-count`)를 지원. Apache-2.0, 계정이나 토큰 불필요 | SQS 인터페이스의 일부만 구현한다고 스스로 밝힘. 실제 SQS와 다른 점이 있을 수 있음. JVM 내장은 Scala 의존성이 테스트 클래스패스에 들어옴 |
| LocalStack | AWS 여러 서비스를 함께 흉내 | 2026년 3월부터 단일 이미지로 바뀌어 무료 등급도 계정과 인증 토큰이 필요함. 토큰 없이 쓰려면 예전 버전에 고정해야 하고 보안 수정이 없음. CI에 비밀값이 하나 더 생김 |
| 실제 SQS의 개발용 큐 | 실제 동작 그대로 | 테스트가 AWS 자격 증명과 네트워크에 의존. 비용. 밤샘 작업 금지 사항(AWS 리소스 생성)과 충돌 |

제안: 둘을 나눠 쓴다.

- 검증 실험 세 개와 소비자 통합 테스트는 ElasticMQ로 한다. 로컬은 Docker 컨테이너, CI는 GitHub Actions의 서비스 컨테이너(지금 MySQL을 띄우는 방식, `.github/workflows/gradle.yml`)로 띄운다. endpoint는 `SNOWTHING_POINT_SQS_ENDPOINT`로 바꾼다.
- 릴레이의 실패 주입(SendMessageBatch가 받은 뒤 응답하지 않음, 일부 항목만 실패)은 가짜 SES처럼 작은 가짜 서버로 한다. SendMessageBatch 하나만 흉내 내면 되므로 작다.
- 적립 로직 자체(P4)는 큐 없이 `PointLedger`를 직접 불러 시험한다.

계획서 제안("가짜 SES 때와 같은 방식의 가짜 서버")과 다르다. 바꾼 이유는 위와 같다. 큐의 재전송과 DLQ는 직접 만든 서버로 증명할 수 없고, 실패 주입이 필요한 곳은 전송 한 군데뿐이다. ElasticMQ가 SDK 2.46.7의 JSON 프로토콜 요청을 받는지는 P7 시작 때 이미지 버전을 고정하고 먼저 확인한다. 받지 못하면 직접 만든 가짜 서버로 돌아가고, 그 경우 실험 기록에 "큐 동작은 가짜 서버의 구현"이라는 한계를 적는다.

출처(확인 2026-11-30): ElasticMQ 저장소 README(https://github.com/softwaremill/elasticmq), LocalStack 공지(https://blog.localstack.cloud/the-road-ahead-for-localstack/, https://blog.localstack.cloud/localstack-single-image-next-steps/).

### O-1 조회 실패 응답

| 선택지 | 장점 | 단점 |
|---|---|---|
| 200 `{ balance: null, available: false }` | 화면이 깨지지 않고 "모름"과 "0점"을 구분 | 응답 필드 하나 추가 |
| 200 `{ balance: 0 }` | 가장 단순 | 장애 때 0점으로 보여 오해 |
| 503 | HTTP 의미가 정확 | 프론트 공통 오류 처리에 걸려 화면 전체 오류가 날 수 있음 |

제안: 첫째. P5 완료 조건의 "기본값 응답"을 이 형태로 정한다.

### O-2 서비스 토큰 비밀값

| 선택지 | 장점 | 단점 |
|---|---|---|
| 봇 위임 비밀값 재사용 | Parameter Store 항목 추가 없음 | 하나가 새면 둘 다 위험. aud 검사 하나에 기댐 |
| 새 비밀값 `SNOWTHING_POINT_SERVICE_TOKEN_SECRET` | 피해 범위 분리 | P10에서 항목 하나 추가, 두 컨테이너에 같은 값 주입 |

제안: 새 비밀값.

### O-3 플래그 위치

| 선택지 | 장점 | 단점 |
|---|---|---|
| 환경변수만 | 구현이 작음. 기존 API 계약을 바꾸지 않음 | 바꾸려면 재배포나 재시작 |
| 환경변수 + 관리자 화면 스위치 (`DmMailSwitches` 방식) | 재시작 없이 끄고 켬 | 관리자 API와 화면, system_config 키 추가 |

제안: 환경변수만. 포인트는 늦게 쌓여도 문제가 없어 급히 끌 일이 적다. 필요해지면 쪽지 메일 방식으로 추가한다.

## 영향 범위

| 대상 | 영향 | 대응 |
|---|---|---|
| 댓글 작성 경로 (`CommentCommandService.createComment`) | 같은 트랜잭션에 INSERT 한 문장 추가. 플래그가 꺼져 있으면 아무것도 안 함 | MANDATORY로 트랜잭션 밖 호출을 막음 |
| 보류 공개 경로 (`FilterHoldAdminService.release`, `CommentService.applyFilterAfterEdit`) | P-7을 택하면 같은 INSERT 추가 | 이름 기반 eventId로 중복 방지 |
| 삭제, 숨김 경로 (`CommentService.deleteComment`, `AdminCommentService`, `ContentModerationService`) | P-3 제안대로면 변경 없음 | 없음 |
| AI 회원 (`AiMemberActionService`) | P-6 제안대로면 변경 없음. 같은 경로로 적재됨 | 없음 |
| 트랜잭션 | 댓글 트랜잭션의 쓰기 한 건 증가. SQS 호출은 트랜잭션 밖 | 커넥션 점유 시간 변화는 INSERT 한 문장 수준 |
| DB 커넥션 풀 | 릴레이 워커가 1초마다 짧은 트랜잭션 두 개 | 쪽지 메일 워커와 같은 수준. 풀 20개(prod)에서 여유 |
| 기존 아웃박스 | `search_outbox`, `dm_mail_outbox`와 표와 워커가 따로라 서로 영향 없음 | 없음 |
| 기존 테스트 | 플래그 기본값이 꺼짐이라 동작 변화 없음. `point_outbox` 엔티티가 생겨 테스트 DB에 표가 하나 늘어남 | P6 완료 조건: 꺼진 상태로 기존 테스트 전부 통과 |
| 회원 탈퇴 (`MemberWithdrawalRepository`) | 탈퇴 회원의 대기 행이 남을 수 있음 | 범위 밖 참고 |
| 메모리 | point-service 컨테이너 추가, 백엔드에 SQS 클라이언트 추가 | P9 측정 뒤 결정 6 |
| 배포 | 071은 새 표라 이전 이미지에 영향 없음. 운영 적용은 P11 | 두 번 실행해도 안전하게 `IF NOT EXISTS` |
| API | 새 엔드포인트 하나(`GET /api/v1/members/me/points`). 기존 계약 변경 없음 | 없음 |

## 범위 밖과 후속

- 회원 탈퇴 때 포인트: point-service는 회원 ID만 갖고 있어 개인정보는 없다. 탈퇴 때 대기 중인 point_outbox 행을 `dm_mail_outbox`처럼 지울지, 포인트 계정을 지울지는 포인트 사용처가 생길 때 정한다.
- 포인트 사용(차감), 랭킹, 내역 화면.
- 회수 이벤트(P-3을 바꿀 때).
- 메시지 처리량이 늘 때 소비자 스레드 증설, 배치 크기 조정.

## 참고

- `docs/conception/040_msa_transition/00_plan.md`
- `docs/conception/032_dm_email_notification/01_design.md`, `02_verification.md`, `ADR-3201-dm-mail-outbox.md`
- `docs/conception/022_write_idempotency/01_design.md`
- `database/production/028_migration_search_outbox.sql`, `053_migration_dm_mail_notification.sql`
- `backend/src/main/java/com/ikae/snowthing/domain/search/service/SearchOutboxWriter.java`
- `backend/src/main/java/com/ikae/snowthing/domain/dmmail/service/DmMailProcessor.java`, `DmMailScheduler.java`, `DmMailOutboxWriter.java`
- `backend/src/main/java/com/ikae/snowthing/global/security/BotDelegationTokenService.java`
- `scripts/run-production-migrations.sh`
- AWS SQS 요금 https://aws.amazon.com/sqs/pricing/ (확인 2026-11-30)
- AWS SQS 짧은 폴링과 롱 폴링 https://docs.aws.amazon.com/AWSSimpleQueueService/latest/SQSDeveloperGuide/sqs-short-and-long-polling.html (확인 2026-11-30)

## 변경 이력

- 2026-11-30: 첫 작성 (IKA-125)
