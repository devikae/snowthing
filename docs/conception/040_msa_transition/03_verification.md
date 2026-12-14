# 포인트 릴레이와 소비자 검증 기록 (P7)

- 측정일: 2026-12-04 (KST)
- 티켓: IKA-131. 설계는 `01_point_sqs.md` 6장(릴레이), 7장(소비자), 8장(메시지 형식), 9장(최소 한 번), 10장(플래그), 12장(검증 실험)이다.
- 환경: 로컬 Windows, Docker MySQL 8.0(`snowthing-mysql`), ElasticMQ 1.7.1(`docker-compose.yml` msa 프로필의 `snowthing-elasticmq`). 운영 DB, 실제 SQS, AWS 자원은 쓰지 않았다.
- 세는 기준: 백엔드 point_outbox 상태, 큐의 메시지 수(ApproximateNumberOfMessages, NotVisible), 포인트 DB의 point_history 행 수와 잔액, 소비자 로그의 결과 줄.
- 측정하지 않은 값은 빈칸이나 "미측정"으로 둔다.

## 1. 자동 테스트

| 묶음 | 위치 | 건수 | 확인한 것 |
|---|---|---|---|
| 릴레이 | `backend/.../domain/point/PointRelayIntegrationTest` | 10 | 아래 표 |
| 메시지 해석 | `point-service/.../consumer/PointEventParserTest` | 15 | 설계 8장 형식, 모르는 필드 무시, 처리 불가 12가지의 이유 코드 |
| 소비자 | `point-service/.../consumer/PointEventConsumerIntegrationTest` | 7 | 아래 표 |

릴레이 (실제 MySQL, 정상 전송은 ElasticMQ, 실패 주입은 가짜 SQS 서버 `FakeSqsServer`)

| 케이스 | 큐가 받은 수 | 최종 DB 상태 |
|---|---|---|
| 기본 설정(릴레이 꺼짐) | 0 | PENDING, attempts 0 (행을 건드리지 않음) |
| 정상 전송 3건 (ElasticMQ) | 3 | SENT 3, sqs_message_id가 큐의 MessageId와 같음. 본문 필드는 version, eventId, type, memberId, commentId, occurredAt 여섯 개뿐이고 occurredAt은 `+09:00` |
| 연결 거부 | 0 | PENDING, attempts 1, due_at이 2.5초에서 5초 뒤(백오프 첫 단계), claim_token 지움 |
| 받은 뒤 응답 유실(시간 초과) | 첫 시도 1 이상, 재시도 1 | 첫 시도 뒤 PENDING(ApiCallTimeoutException), 다시 보내 SENT, attempts 2. 같은 eventId가 큐에 두 번 이상 들어감 |
| 500 | 0 | SDK 기본 재시도로 HTTP 요청 2회 이상, 그 뒤 PENDING(SQS_InternalError) |
| 배치 일부 실패 | 1 | 성공 SENT, SenderFault=false는 PENDING(ENTRY_InternalError), SenderFault=true는 FAILED(ENTRY_InvalidMessageContents). FAILED는 다시 잡지 않음 |
| lease 만료 | 1 | 다시 보내 SENT, attempts 2. 옛 claim_token으로 기록하면 영향 행 0 |
| due_at 전 | 0 | HTTP 요청 0 |
| 워커 두 개, 행 20개, 배치 5 | 20 | SENT 20, 큐에 들어간 eventId 중복 0 |
| 백오프 | - | 1회 2.5~5초, 3회 10~20초, 30회 150~300초(상한 5분) |

소비자 (실제 MySQL 시험 스키마, ElasticMQ에 테스트마다 가시성 제한 1초, maxReceiveCount 5인 큐와 DLQ를 새로 만듦)

| 케이스 | 결과 |
|---|---|
| 기본 설정(소비자 꺼짐) | 소비자 빈이 자동 시작하지 않음 |
| 정상 메시지 1건 | 잔액 10, 내역 1, 큐 빔 |
| 같은 eventId 두 번 | 잔액 10, 내역 1, ACCRUED 1, DUPLICATE 1, 둘 다 지움 |
| 적립 커밋 뒤 지우기 전에 죽음 | 테스트가 직접 받아서 `PointLedger`로 커밋만 하고 지우지 않음. 소비자가 가시성 제한 뒤 다시 받아 DUPLICATE로 끝내고 지움. 잔액 10, 내역 1 |
| version 99 1건 + 정상 5건 | 정상 5건 적립(잔액 50), 처리 불가 5회 받은 뒤 DLQ 1건, 주 큐 빔 |
| 적립 중 예외(DB 장애 흉내) | FAILED 5회, DLQ 1건, 잔액 0 |
| 롱 폴링(20초) 중 종료 | 14ms 만에 멈춤 |

종료 처리는 처음에 스레드 인터럽트로 롱 폴링을 깨우려 했는데, 위 테스트에서 15.0초를 기다렸다(동기 HTTP 클라이언트의 소켓 읽기는 인터럽트로 깨지지 않는다). 그래서 받기 중이면 SQS 클라이언트를 닫아 연결을 끊는 방식으로 바꿨고, 같은 테스트가 14ms로 끝났다.

전체 실행 결과는 PR 본문의 "검증"에 적는다.

## 2. 공통 실험 조건

자동 테스트와 별개로 프로세스를 띄워 확인했다.

| 항목 | 값 |
|---|---|
| 백엔드 | 이 브랜치의 bootJar, local 프로필, 포트 18131. 메인 DB는 실험 전용 스키마 `snowthing_ika131_exp`(local 프로필의 ddl-auto update로 표를 만들고 `backend/src/test/resources/test-schema.sql`을 더 적용) |
| 백엔드 플래그 | `SNOWTHING_POINT_ENQUEUE_ENABLED=true`, `SNOWTHING_POINT_RELAY_ENABLED=true`, `SNOWTHING_POINT_SQS_ENDPOINT=http://localhost:9324` |
| point-service | 이 브랜치의 bootJar, 포트 18132, `SNOWTHING_POINT_CONSUMER_ENABLED=true`. 포인트 DB는 실험 전용 스키마 `snowthing_point_ika131_exp`(001 마이그레이션 적용, snowpoint 계정에 DML만) |
| 실험 큐 | `ika131-exp-events`(가시성 제한 3초, maxReceiveCount 5), DLQ `ika131-exp-events-dlq`. 설계 12장대로 실험 시간을 줄이려고 가시성 제한만 3초로 줄였다 |
| 회원 | 실험 회원 10명(member_id 3~12), 비밀번호 로그인 |
| 댓글 작성 | 실제 API(`POST /api/v1/posts/{publicId}/comments`)를 로그인 세션과 CSRF 토큰으로 부름. 회원마다 3초에 한 번 제한(ContentWriteRateLimiter)이 있어 회원을 돌아가며 한 개씩 쓰고 라운드 사이에 3.2초 쉼 |

큐 생성 명령(ElasticMQ의 쿼리 API)

```bash
curl -s "http://localhost:9324/?Action=CreateQueue&QueueName=ika131-exp-events-dlq"
curl -s "http://localhost:9324/" --data-urlencode "Action=CreateQueue" \
  --data-urlencode "QueueName=ika131-exp-events" \
  --data-urlencode "Attribute.1.Name=VisibilityTimeout" --data-urlencode "Attribute.1.Value=3" \
  --data-urlencode "Attribute.2.Name=RedrivePolicy" \
  --data-urlencode 'Attribute.2.Value={"maxReceiveCount":"5","deadLetterTargetArn":"arn:aws:sqs:ap-northeast-2:000000000000:ika131-exp-events-dlq"}'
```

큐 상태 확인은 `GetQueueAttributes`의 ApproximateNumberOfMessages(visible)와 ApproximateNumberOfMessagesNotVisible(notVisible)이다.

## 3. 실험 1. 소비자를 내린 채 작성

### 1-a. 소비자를 한 번도 띄우지 않은 상태

- 절차: point-service를 띄우지 않고 백엔드만 띄운다. 회원 10명이 댓글 30개를 쓴다. 큐와 DB를 확인하고 point-service를 띄운다.
- 첫 시도에서 회원마다 3개를 연달아 쓰려다 쓰기 제한(429)에 20개가 막혔다. 10개는 201. 이어서 회원을 돌아가며 두 라운드를 더 써서 20개를 추가했다. 합계 201 응답 30개.

| 시점 | point_outbox | 큐 | point_history | 잔액 합 |
|---|---|---|---|---|
| 작성 전 (03:14:12) | 0 | visible 0, notVisible 0 | 0 | 0 |
| 작성 뒤, 소비자 없음 (03:14:41) | SENT 30, attempts 합 30 | visible 30, notVisible 0 | 0 | 0 |
| 소비자 기동 뒤 (03:15:03) | SENT 30 | visible 0, notVisible 0 | 30 | 300 (회원 10명 모두 30) |

릴레이 로그(백엔드). 댓글 30개가 10번의 SendMessageBatch로 나갔다.

```text
03:14:14.565 point relay sent: count=2
03:14:14.606 point relay sent: count=1
03:14:15.679 point relay sent: count=4
03:14:16.757 point relay sent: count=3
03:14:34.091 point relay sent: count=6
03:14:34.153 point relay sent: count=1
03:14:34.190 point relay sent: count=1
03:14:35.264 point relay sent: count=2
03:14:38.359 point relay sent: count=9
03:14:38.412 point relay sent: count=1
```

소비자 로그(point-service). 03:14:50.094에 프로세스를 시작했고 쌓인 30개를 0.5초 안에 처리했다.

```text
03:14:56.060 point consumer started: waitTimeSeconds=20, maxMessages=10
03:14:56.594 point consumer batch: received=10, deleted=10, totals: accrued=10 duplicate=0 capped=0 unprocessable=0 failed=0 deleteFailures=0
03:14:56.860 point consumer batch: received=10, deleted=10, totals: accrued=20 duplicate=0 capped=0 unprocessable=0 failed=0 deleteFailures=0
03:14:57.058 point consumer batch: received=10, deleted=10, totals: accrued=30 duplicate=0 capped=0 unprocessable=0 failed=0 deleteFailures=0
```

```text
+---------+-------------+----------+---------+---------+
| history | balance_sum | accounts | min_bal | max_bal |
+---------+-------------+----------+---------+---------+
|      30 |         300 |       10 |      30 |      30 |
+---------+-------------+----------+---------+---------+
```

### 1-b. 돌던 소비자를 강제 종료한 뒤 작성

- 절차: 실험 2, 3을 마친 뒤 point-service 프로세스를 `taskkill /F`로 강제 종료했다(종료 처리 없이 죽는 경우). 회원 10명이 댓글 1개씩 쓴 뒤 다시 띄웠다.

| 시점 | point_outbox | 큐 | point_history | 잔액 합 |
|---|---|---|---|---|
| 강제 종료 직전 | SENT 30 (+ 실험 2, 3은 큐에 직접 넣음) | visible 0 | 36 | 360 |
| 작성 뒤, 소비자 없음 | SENT 40 | visible 10, notVisible 0 | 36 | 360 |
| 재기동 뒤 | SENT 40 | visible 0, notVisible 0 | 46 | 460 |

```text
03:16:29.631 point consumer started: waitTimeSeconds=20, maxMessages=10
03:16:30.250 point consumer batch: received=10, deleted=10, totals: accrued=10 duplicate=0 capped=0 unprocessable=0 failed=0 deleteFailures=0
```

결과: 기대대로다. 소비자가 없는 동안 댓글 작성은 모두 성공했고 메시지는 큐에 쌓였다. 소비자가 돌아오면 쌓인 메시지가 모두 한 번씩 적립됐다.

## 4. 실험 2. 같은 메시지 두 번

### 2-a. 같은 eventId 메시지를 큐에 직접 두 번 넣기

- 절차: 소비자가 도는 상태에서 같은 본문(eventId `a6710020-f8a6-4bd8-a30c-964b88919e20`, memberId 3)을 `SendMessage`로 두 번 넣었다. 큐 입장에서는 MessageId가 다른 두 메시지다.

```text
<MessageId>ea28f701-1621-411e-9dcd-849e0246f45f
<MessageId>60cede62-bde1-4179-baef-6b82b53a8e79
```

| 항목 | 결과 |
|---|---|
| 회원 3 잔액 | 30 → 40 (한 번만 증가) |
| 이 eventId의 point_history 행 | 1 |
| 소비자 로그 | ACCRUED 1, DUPLICATE 1 |
| 큐 | visible 0, notVisible 0 (둘 다 지움) |

```text
03:15:11.165 point accrual processed: eventId=a6710020-f8a6-4bd8-a30c-964b88919e20, memberId=3, outcome=ACCRUED, receiveCount=1, lagMs=526
03:15:11.417 point accrual processed: eventId=a6710020-f8a6-4bd8-a30c-964b88919e20, memberId=3, outcome=DUPLICATE, receiveCount=1, lagMs=778
```

### 2-b. 적립 커밋 직후, 지우기 전에 소비자가 죽는 경우

프로세스 단위로는 하지 않았다. 커밋과 DeleteMessage 사이는 밀리초 단위라 강제 종료 시점을 맞출 수 없고, 맞추려면 실험용 중단점을 운영 코드에 넣어야 한다. 대신 자동 테스트 `PointEventConsumerIntegrationTest.redeliveryAfterCommitBeforeDelete`에서 같은 상태를 만들었다. 실제 ElasticMQ 큐에서 메시지를 받아 실제 `PointLedger`로 적립을 커밋하고 지우지 않은 채 두면(죽은 소비자와 같은 상태), 가시성 제한(1초) 뒤 소비자가 다시 받아(receiveCount 2) DUPLICATE로 끝내고 지운다. 잔액 10, 내역 1, ACCRUED 0, DUPLICATE 1.

릴레이 쪽 중복(SQS가 받았는데 응답을 잃음)도 자동 테스트로 확인했다(1장 "받은 뒤 응답 유실"). 이 경우 같은 eventId가 큐에 두 번 들어가고, 소비자 쪽은 2-a와 같은 상황이 된다.

## 5. 실험 3. 처리 불가 메시지

- 절차: 소비자가 도는 상태에서 version 99 메시지 하나(eventId `56c70391-6c51-46a5-84eb-4a05d8a3b747`)를 먼저 넣고, 바로 뒤에 회원 4~8의 정상 메시지 다섯 개를 넣었다. DLQ에 1건이 보일 때까지 0.25초 간격으로 확인했다.

| 항목 | 결과 |
|---|---|
| 정상 메시지 | 5건 모두 ACCRUED, 회원 4~8 잔액 각각 30 → 40, 잔액 합 310 → 360 |
| 처리 불가 메시지 받은 횟수 | 5 (receiveCount 1~5, 가시성 제한 3초 간격) |
| DLQ 메시지 수 | 1 |
| 주 큐 | visible 0, notVisible 0 |
| 넣은 뒤 DLQ에 보이기까지 | 15.9초 (5회 × 가시성 제한 3초 + 여섯 번째 받기 시도) |
| 다른 메시지를 막았는가 | 아니다. 정상 다섯 개는 처리 불가 메시지를 처음 받은 뒤 1.6초 안에 모두 적립됐다 |

```text
03:15:34.943 point consumer unprocessable message, leaving it for DLQ: messageId=381f92ef-..., eventId=56c70391-..., reason=UNSUPPORTED_VERSION, receiveCount=1, bodyLength=165
03:15:35.918 point consumer batch: received=1, deleted=1, totals: accrued=34 duplicate=1 capped=0 unprocessable=1 failed=0 deleteFailures=0
03:15:36.224 point consumer batch: received=1, deleted=1, totals: accrued=35 duplicate=1 capped=0 unprocessable=1 failed=0 deleteFailures=0
03:15:36.529 point consumer batch: received=1, deleted=1, totals: accrued=36 duplicate=1 capped=0 unprocessable=1 failed=0 deleteFailures=0
03:15:37.972 point consumer unprocessable message, ... receiveCount=2
03:15:40.991 point consumer unprocessable message, ... receiveCount=3
03:15:44.011 point consumer unprocessable message, ... receiveCount=4
03:15:47.031 point consumer unprocessable message, ... receiveCount=5
```

DLQ에서 꺼내 본 본문은 넣은 그대로다(`"version":99`, memberId 4, commentId 990002). 원인을 고친 뒤 재전송(redrive)할 수 있는 상태로 남는다.

## 6. 댓글 작성부터 적립까지 (로컬 compose)

- 절차: `docker compose --profile msa`의 ElasticMQ와 point-service 컨테이너(이 브랜치로 다시 빌드한 이미지, 기본 큐 `snowthing-point-events`, 가시성 제한 30초)를 띄우고, 백엔드는 호스트에서 같은 큐로 보내게 했다. 실험 회원 한 명(member_id 913100001, 로컬 포인트 DB의 다른 계정과 겹치지 않게 큰 번호)이 실제 API로 댓글 10개를 3.3초 간격으로 썼다.
- 컨테이너는 이 PC의 MySQL과 볼륨이 이미 있어서 mysql 서비스는 건드리지 않고 두 서비스만 올렸다.

```bash
docker compose -p snowthing --profile msa up -d --no-deps elasticmq
SNOWTHING_POINT_DB_PASSWORD=... docker compose -p snowthing --profile msa up -d --no-deps point-service
```

지연은 같은 MySQL 서버의 두 스키마를 eventId로 이어 계산했다. 시작점은 point_outbox.occurred_at(댓글 트랜잭션 안에서 찍는 시각, 커밋 직전), 끝점은 point_history.created_at(적립 트랜잭션 안의 시각)이다. relay_ms는 같은 시작점에서 SENT 기록(updated_at)까지다.

```text
+------------+--------+----------+----------+------------+--------+
| comment_id | status | attempts | relay_ms | accrual_ms | amount |
+------------+--------+----------+----------+------------+--------+
|         41 | SENT   |        1 |     6499 |       6511 |     10 |
|         42 | SENT   |        1 |     3187 |       3247 |     10 |
|         43 | SENT   |        1 |      965 |        965 |     10 |
|         44 | SENT   |        1 |      798 |        800 |     10 |
|         45 | SENT   |        1 |      626 |        627 |     10 |
|         46 | SENT   |        1 |      463 |        465 |     10 |
|         47 | SENT   |        1 |      292 |        294 |     10 |
|         48 | SENT   |        1 |      147 |        148 |     10 |
|         49 | SENT   |        1 |     1020 |       1021 |     10 |
|         50 | SENT   |        1 |      879 |        881 |     10 |
+------------+--------+----------+----------+------------+--------+
```

| 항목 | 결과 |
|---|---|
| 댓글 201 응답 | 10 |
| point_account 잔액 (member 913100001) | 0 → 100 |
| point_history | 10행, 모두 10점 |
| 작성부터 적립까지 (10건) | 최소 148ms, 평균 1,496ms, 최대 6,511ms |
| 앞의 두 건을 뺀 8건 | 148ms ~ 1,021ms, 평균 650ms |

- 앞의 두 건(6.5초, 3.2초)은 백엔드를 띄운 직후라 릴레이 첫 폴링이 기동 10초 뒤(`initial-delay-ms` 기본값 10000)에 시작했기 때문이다. 릴레이에서 큐까지가 거의 전부이고(relay_ms와 accrual_ms 차이가 0~60ms), 큐에서 적립까지는 롱 폴링 덕분에 수 ms다.
- 평상시 지연은 릴레이 폴링 간격(1초, fixedDelay)에 묶인다. 0초에서 1초 사이에 고르게 퍼진다. 줄이려면 폴링 간격을 줄이면 되지만 DB 조회가 그만큼 는다. 포인트는 늦게 들어와도 문제가 없어 지금 값을 유지한다.

## 7. 한계와 다음에 볼 것

- ElasticMQ는 SQS 일부만 구현한다. 가시성 제한, 받은 횟수, 재전송 정책(DLQ)은 위 실험대로 동작했지만 실제 SQS에서도 같은지는 P10 큐를 만든 뒤 확인한다. 특히 maxReceiveCount를 넘은 메시지가 DLQ로 가는 시점(여섯 번째 받기 시도)은 AWS 문서와 맞는지 다시 본다.
- AWS SDK 2.46.7은 SQS를 JSON 프로토콜로 부른다. ElasticMQ 1.7.1이 SendMessageBatch, ReceiveMessage(롱 폴링), DeleteMessageBatch, GetQueueAttributes, CreateQueue를 모두 받았다(설계 D-5에서 P7 시작 때 확인하기로 한 항목).
- 실험 2-b는 프로세스 단위가 아니라 자동 테스트다(4장).
- 운영 SQS 권한 오류(AccessDenied)는 연결 실패와 같은 재시도 경로를 탄다(호출 전체 예외는 모두 PENDING). 실제 IAM에서의 응답은 P10 이후 확인한다.
- 소비자 지표(`point.consumer.messages`, outcome 태그)는 Micrometer에 쌓지만 actuator로 내보내지 않는다. 지금은 배치마다 남기는 로그 한 줄(`totals:`)이 근거다.

## 8. 전체 흐름 로컬 확인 (IKA-131 + IKA-132)

- 측정일: 2026-12-04 04:04 ~ 04:09 (KST)
- 코드: msa-integration에 #221(IKA-132 조회)과 #222(IKA-131 릴레이, 소비자)를 함께 올린 상태. #222를 #221 위로 다시 올린 `ika-131-point-relay-rebased`와 같은 트리다.
- 스크립트: `scripts/local-msa-e2e.sh` (`seed`, `run`, `cleanup`). 실행할 때마다 회원 하나로 아래 시나리오를 돈다.
- 목적: 댓글 작성, 아웃박스 적재, 릴레이, ElasticMQ, 소비자, 하루 상한, 내 포인트 조회까지 실제 HTTP와 실제 프로세스로 한 번에 지나가는지 본다. 6장은 적립까지였고, 여기서는 조회 API와 point-service 장애 때의 조회 응답을 더했다.

### 환경

| 항목 | 값 |
|---|---|
| MySQL | 기존 `snowthing-mysql` 컨테이너. 볼륨과 컨테이너는 다시 만들지 않았다 |
| ElasticMQ, point-service | `docker compose -p snowthing --profile msa up -d --no-deps --build elasticmq point-service`. point-service는 이 트리로 다시 빌드한 이미지, 소비자 켜짐, 포인트 DB `snowthing_point`, 큐 `snowthing-point-events`(가시성 제한 30초, maxReceiveCount 5), 조회 비밀값 설정 |
| 백엔드 | 이 트리의 bootJar를 호스트에서 실행. local 프로필, 포트 18140(18080은 다른 프로세스가 쓰고 있었다). 메인 DB는 실험 스키마 `snowthing_ika131_exp` |
| 백엔드 플래그 | `SNOWTHING_POINT_ENQUEUE_ENABLED=true`, `SNOWTHING_POINT_RELAY_ENABLED=true`, 큐 주소와 `SNOWTHING_POINT_SQS_ENDPOINT=http://localhost:9324`, `SNOWTHING_POINT_SERVICE_BASE_URL=http://localhost:8081`, point-service와 같은 `SNOWTHING_POINT_SERVICE_TOKEN_SECRET`(실행 때만 만든 임의값, 어디에도 저장하지 않음) |
| 회원 | 실행마다 새 회원 한 명(member_id 913200001, 913200002, 913200003). `seed`가 BCrypt 해시를 백엔드와 같은 라이브러리로 만들어 넣는다. 그날 받은 점수가 0인 상태에서 시작 |
| 대상 글 | 작성자가 없는 자유게시판 시드 글 하나(다른 회원에게 알림이 가지 않게) |

백엔드는 기동 뒤 15초 넘게 기다렸다가 시작했다. 릴레이 첫 폴링이 기동 10초 뒤라 6장의 앞 두 건처럼 기동 직후 지연이 섞이지 않게 했다.

### 시나리오

1. 로그인하고 `GET /api/v1/members/me/points`로 시작 잔액을 본다(`available: true`, 0).
2. 회원 댓글 19개를 3.2초 간격으로 쓴다(회원 쓰기 제한 3초). 1번째 일반, 2번째는 1번째의 대댓글, 3번째는 회원 익명, 나머지 일반. 상한 안쪽 10개는 쓸 때마다 조회 API를 100ms 간격으로 불러 잔액이 10점 오르는 시점을 잰다.
3. 로그인하지 않은 세션으로 비회원 익명 댓글 1개를 쓴다. 합계 20개.
4. 조회 잔액, 아웃박스, 포인트 내역, 하루 합계를 확인한다.
5. point-service를 `docker pause`(프로세스는 있고 응답 없음)로 만든 채 조회 3번, `docker stop`(연결 거부)으로 만든 채 조회 5번. 멈춘 동안 회원 댓글 1개를 더 쓴다.
6. `docker start` 뒤 조회가 돌아오는 시간과, 멈춘 동안 쓴 댓글의 처리 여부를 본다.

기대값: 하루 상한 100점(결정 P-2)이라 회원 댓글 19개 중 10개만 10점, 9개는 0점(CAPPED)으로 내역에 남는다. 잔액 100. 익명 댓글도 회원이면 적립(P-4), 비회원 댓글은 적재하지 않음(P-5).

### 결과 (세 번 실행, 모두 PASS)

| 항목 | 1회 | 2회 | 3회 |
|---|---|---|---|
| 댓글 201 응답 (회원 19 + 비회원 1 + 정지 중 1) | 21 | 21 | 21 |
| 조회 잔액 (작성 뒤) | 100, available true | 100, available true | 100, available true |
| point_outbox (회원) | SENT 19 | SENT 19 | SENT 19 |
| point_outbox (비회원 댓글) | 0 | 0 | 0 |
| point_history | 10점 10, 0점 9 | 10점 10, 0점 9 | 10점 10, 0점 9 |
| point_daily_accrual | 100 | 100 | 100 |
| 대댓글, 회원 익명 댓글 | 둘 다 10점 | 둘 다 10점 | 둘 다 10점 |

작성부터 적립까지 지연(ms). DB는 6장과 같은 방법으로 point_outbox.occurred_at(댓글 트랜잭션 안)부터 point_history.created_at(적립 트랜잭션 안)까지 eventId로 이어 계산했다. 조회 API는 댓글 요청을 보내기 직전(CSRF 토큰 받기 포함)부터 조회 응답의 잔액이 10점 오른 것을 본 순간까지이고, 100ms 간격으로 확인했으므로 최대 100ms 정도 크게 나온다.

| 구간 | 건수 | 최소 | 중앙값 | p90 | 최대 | 평균 |
|---|---|---|---|---|---|---|
| DB: 사건 시각부터 적립까지 | 57 (19 x 3) | 46 | 580 | 951 | 1,043 | 547 |
| 조회 API: 댓글 요청부터 잔액 반영까지 | 30 (상한 안쪽 10 x 3) | 460 | 1,123 | 1,472 | 1,561 | 1,048 |

- 지연은 0초에서 1초 사이에 고르게 퍼졌다. 릴레이 폴링 간격(1초, fixedDelay) 때문이다. 같은 행의 SENT 기록 시각과 적립 시각의 차이는 최대 18ms, 평균 1.5ms였다. 큐에서 적립까지는 롱 폴링 덕분에 거의 0이고, 지연은 거의 전부 릴레이가 행을 집어 가기까지 기다리는 시간이다. 6장 결과(앞 두 건을 뺀 8건 평균 650ms)와 같은 모양이다.
- 상한에 걸린 9건도 지연은 같다. 상한 판정은 조건부 UPDATE 한 번이라 처리 시간에 차이가 없다.

point-service 장애 때 조회

| 상태 | 조회 횟수 | 응답 | 걸린 시간 |
|---|---|---|---|
| 일시정지(응답 없음) | 3 x 3회 | 200 `{"balance":null,"available":false}` | 1,010 ~ 1,013ms (응답 제한 1초) |
| 정지(연결 거부) | 5 x 3회 | 200 `{"balance":null,"available":false}` | 3 ~ 5ms |
| 재기동 뒤 조회 복구 | 3회 | `{"balance":100,"available":true}` | `docker start`부터 3.68 ~ 3.72초 (point-service 기동 약 2.8초 포함) |

- 응답 없음은 설계 4장대로 응답 제한 1초에서 끊고, 연결 거부는 바로 끊는다. 두 경우 모두 화면이 깨지지 않는 200 응답이다.
- 정지 중에 쓴 댓글은 세 번 모두 201이었고 아웃박스는 바로 SENT(큐는 살아 있으므로)가 됐다. 재기동 뒤 처리됐고(하루 상한이 차 있어 CAPPED, 0점) 잔액은 100으로 그대로였다.

### 새로 본 것: 정지 직후에 들어온 메시지는 가시성 제한만큼 늦는다

정지 중에 쓴 댓글의 적립 지연이 세 번 모두 30.1 ~ 30.9초였다. point-service는 재기동 후 3초 안에 떠 있었는데도 그렇다. 소비자 로그에 `receiveCount=2`로 찍혔다.

```text
04:05:15.456 point consumer stopped: alive=false, totals: accrued=10 duplicate=0 capped=9 ...
04:05:17     (정지 중 댓글 작성, 릴레이가 큐로 보냄)
04:05:23.693 point consumer started: waitTimeSeconds=20, maxMessages=10
04:05:47.135 point accrual processed: eventId=eb45337c-..., memberId=913200001, outcome=CAPPED, receiveCount=2, lagMs=30104
```

- 원인: 종료 처리는 받기 중이면 SQS 클라이언트를 닫아 연결을 끊는다(1장). 그런데 ElasticMQ 쪽에서는 끊기기 전에 받은 롱 폴링 요청(최대 20초)이 아직 살아 있다고 보고, 그 사이에 들어온 메시지를 그 요청에 내주었다. 메시지는 받은 것으로 처리되어 가시성 제한(30초) 동안 보이지 않다가 다시 나타났고, 새 소비자가 두 번째로 받아 처리했다.
- 영향: 유실은 없다. 받은 뒤 지우지 않았으므로 최소 한 번 전달 규칙(설계 9장)대로 다시 온다. 대가는 배포나 재기동 직후 최대 가시성 제한(30초)만큼의 지연이고, receiveCount가 1 늘어 DLQ까지 남은 횟수가 하나 준다. 포인트는 늦게 들어와도 되는 값이라 지금은 받아들인다.
- 확인하지 못한 것: 실제 SQS가 끊긴 롱 폴링 요청에 메시지를 내주는지는 ElasticMQ와 다를 수 있다. P10 큐를 만든 뒤 같은 절차(소비자 정지, 메시지 한 건, 재기동)로 receiveCount를 본다. 문제가 되면 종료 때 받기 대기 시간을 짧게 하는 방법이 있지만 지금 바꾸지는 않는다.

### 정리

- 실행 뒤 `cleanup`으로 실험 회원 세 명과 그 댓글 63개(정지 중 댓글 포함), 아웃박스, 포인트 내역, 하루 합계, 계정을 지웠다. 대상 글의 댓글 수도 되돌렸다. 큐는 visible 0, notVisible 0.
- 백엔드 프로세스와 point-service, ElasticMQ 컨테이너는 멈춰 두었다. MySQL은 그대로 두었다.

### 이 장에서 확인하지 않은 것

- 실제 SQS, 운영 IAM, 운영 포인트 DB. 모두 P10 이후다.
- 프론트 화면(P13). 조회 API 응답까지만 봤다.
- 자정을 넘기는 경우의 하루 상한 날짜 경계. 세 번 모두 같은 날(KST) 안에서 돌렸다.
