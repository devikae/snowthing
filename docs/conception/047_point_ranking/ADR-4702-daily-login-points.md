# ADR-4702 하루 첫 로그인 포인트는 프로세스 안에서 먼저 거르고 outbox로 보낸다

- 상태: Accepted (운영 플래그 `SNOWTHING_POINT_ATTENDANCE_ENABLED`는 꺼진 채 배포, 켜는 것은 저장소 주인 확인 뒤)
- 결정일: 2026-12-15
- 대상: 백엔드 `DailyLoginPointInterceptor`, `DailyLoginPointRecorder`, `PointOutboxWriter.dailyLogin`, `point_outbox`. point-service `PointLedger.accrueDailyLogin`, `LoginAccrual`, `PointEventParser`
- 운영 전제: EC2 한 대의 백엔드 컨테이너, 커넥션 풀 20. 같은 호스트의 Redis 8.8.5 컨테이너. RDS MySQL(8.4 계열, point-service-ci.yml 주석 기준). 적립은 point_outbox → 릴레이 → SQS → point-service 소비자 경로를 탄다(설계 040 01_point_sqs.md).
- 실험 환경: 클라우드 작업 컨테이너(Intel Xeon 2.1GHz 4 vCPU, 메모리 15GB), 같은 머신의 MySQL 8.0.46(기본 설정)과 Redis 7.0.15, Java 21. 네트워크 왕복이 거의 없어 운영보다 DB와 레디스 쪽이 유리한 조건이다.
- 설계: `01_design.md` 3장, 측정 원본: `evidence/daily-login-points.md`
- 측정 코드: `DailyLoginPointAlternativesBenchmarkTest` (`flock /tmp/snowthing-bench.lock ./gradlew test -PincludeBenchmark --tests '*DailyLoginPointAlternativesBenchmarkTest'`, 백엔드)

## 문제

로그인한 회원이 그날 처음 사이트를 쓰면 10포인트를 준다. "그날 처음"을 알려면 요청마다 "오늘 이미 줬나"를 판단해야 한다.

로그인한 회원의 요청은 사이트에서 가장 흔한 요청이다. 이 판단이 요청마다 DB나 레디스를 부르면 모든 화면이 그만큼 느려지고, 판단이 실패하면 화면이 깨질 수 있다. 포인트 하나 때문에 그렇게 되면 안 된다. 서버가 여러 대여도 하루 한 번이어야 한다.

## 불변식

- 한 회원은 KST 날짜 하루에 출석 포인트를 한 번만 받는다. 서버가 여러 대여도, 같은 요청이 동시에 와도 같다.
- 출석 적립은 요청을 실패시키지 않는다. 요청 스레드가 DB를 기다리지 않는다.
- 쓰기가 실패하면 그날 안의 다음 요청에서 다시 시도한다.
- 관리자 API 토큰, 봇 위임 토큰, 정지와 탈퇴 회원, 비로그인 요청은 세지 않는다.
- 출석 포인트는 댓글 하루 상한(100점)에 들어가지 않는다. 댓글로 100점을 받은 날에도 출석 10점은 따로 받는다.
- 출석 포인트는 주간 랭킹에 들어간다.

## 실패 재현

### 요청마다 INSERT하면 모든 요청이 DB를 기다리고 교착이 난다

회원 1,000명이 50번씩 요청하는 5만 건을 스레드 32개로 보냈다. 요청마다 `INSERT ... ON DUPLICATE KEY UPDATE`를 하면 요청 하나에 p50 6.7ms, p99 32.5ms가 더해졌다. 5만 번의 문장 중 4만 9천 번은 이미 있는 행이라 아무것도 하지 않고 끝난다.

첫 실행에서는 같은 유일 키를 동시에 쓰던 문장 하나가 교착(`Deadlock found when trying to get lock`)으로 실패해 요청 스레드로 예외가 올라왔다. 이 방식에서는 그 요청이 500이 된다. 다시 돌린 두 번은 교착이 없었다. 드물지만 부하가 몰릴 때 사용자 요청이 실패할 수 있다는 뜻이다.

## 후보 비교

회원 1,000명 x 하루 50번 = 요청 5만 건. 요청은 서버 2대에 무작위로 나뉜다. 서버는 판단 상태(캐시, 작업 스레드)를 따로 갖는 객체 두 개로 흉내 냈다. 요청 스레드 32개, MySQL 풀 20개. 쓰기는 세 방식 모두 실제 `PointOutboxWriter`다. 방식마다 한 번 데우고 세 번 재서 처리량이 가운데인 회차다.

| 방식 | 요청 처리량(건/초) | 추가 지연 p50 / p95 / p99(ms) | 최대(ms) | outbox INSERT 시도 | outbox 행 | SQS 메시지 | 레디스 호출 | 요청 오류 |
|---|---:|---:|---:|---:|---:|---:|---:|---|
| 요청마다 outbox INSERT | 3,848 | 6.7 / 21.7 / 32.5 | 78.4 | 50,000 | 1,000 | 1,000 | 0 | 첫 실행 1건(교착), 다시 돌린 두 번 0건 |
| 프로세스 안 캐시 후 outbox (채택) | 2,225,932 | 0.00 / 0.00 / 0.00 | 12.5 | 2,000 | 1,000 | 1,000 | 0 | 0 |
| 레디스 SET NX 후 outbox | 58,170 | 0.46 / 0.86 / 2.7 | 32.5 | 1,000 | 1,000 | 1,000 | 50,000 | 0 |

추가 지연은 요청 스레드가 이 기능에서 쓴 시간이다. 0.00은 0.01ms 아래라는 뜻이다(캐시 조회 한 번). SQS 메시지 수는 릴레이가 outbox 행마다 한 번 보내므로 행 수와 같다. eventId가 회원과 날짜로 정해져 세 방식 모두 행과 메시지가 1,000개다.

각 방식의 성격:

- 요청마다 INSERT: 가장 단순하고 서버가 몇 대든 유일 키 하나로 정확하다. 하지만 모든 로그인 요청에 DB 문장 하나와 커넥션 하나가 더해진다. 풀 20개를 요청 처리와 나눠 쓰므로 다른 화면도 그만큼 기다린다. 드물게 교착으로 요청이 실패한다.
- 프로세스 안 캐시 후 outbox: 오늘 이미 쓴 회원은 캐시 조회 한 번으로 끝난다. 그날 처음인 회원만 작업 스레드에 넘기고, 요청 스레드는 기다리지 않는다. 서버마다 캐시가 따로라 서버 수만큼 INSERT를 시도한다(서버 2대에서 2,000번). 남는 시도는 유일 키에서 아무것도 하지 않는다.
- 레디스 SET NX 후 outbox: 서버 사이에서도 한 번만 넘겨 INSERT가 1,000번으로 가장 적다. 하지만 모든 로그인 요청이 레디스를 한 번씩 부른다(5만 번, p99 2.7ms). 레디스가 느리거나 죽으면 요청마다 시간 제한만큼 기다리거나, 장애 때 어떻게 할지(다 쓴다, 다 건너뛴다) 따로 정해야 한다.

## 결정

하루 첫 로그인 포인트는 프로세스 안 캐시로 먼저 거르고, 작업 스레드가 point_outbox에 쓴다.

- 고리는 `/api/**`에 건 `HandlerInterceptor`다. 보안 필터 뒤라 세션, remember-me, 앱 액세스 토큰 어느 쪽으로 들어와도 최종 주체를 본다. 주체 클래스가 정확히 `CustomUserDetails`이고 ACTIVE인 회원만 센다. 로그인 성공 처리기는 로그인이 며칠씩 이어지는 동안 오지 않아 쓰지 않는다(`01_design.md` 3.2).
- 캐시는 Caffeine, 최대 10만 명, 25시간이다. 작업 스레드는 하나, 큐는 1만 건이다. 큐가 차거나 쓰기가 실패하면 캐시를 지워 다음 요청에서 다시 쓴다.
- eventId는 `UUID.nameUUIDFromBytes("DAILY_LOGIN:{memberId}:{KST 날짜}")`다. 처음 제안된 `attendance:{memberId}:{날짜}` 문자열은 `event_id` CHAR(36)에 들어가지 않아 같은 내용을 이름 기반 UUID로 바꿨다. 서버가 몇 대든 같은 행으로 합쳐진다.
- point-service에 새 사유 `DAILY_LOGIN`(10점)을 둔다. eventId 유일 키가 하루 한 번을 지킨다. 댓글 하루 상한 표(`point_daily_accrual`)를 건드리지 않아 상한에 들어가지 않는다. 적립되면 랭킹 이벤트를 발행한다.
- point_outbox 행은 `comment_id = 0`으로 쓰고 메시지에는 commentId를 넣지 않는다. 마이그레이션은 하지 않는다.
- AI 회원은 따로 빼지 않는다. 비밀번호와 소셜 계정이 없고 이메일이 `@snowthing.invalid`라 로그인할 길이 없다. AI 회원의 활동은 보안 컨텍스트를 거치지 않아 이 고리에 오지 않는다.

## 선택안의 단점

- 서버마다 캐시가 따로라 서버 수만큼 INSERT를 시도한다. 서버가 열 대면 회원마다 하루 최대 열 번이다. 지금은 한 대다.
- 재시작하면 캐시가 비어 그날 이미 받은 회원도 한 번씩 INSERT를 다시 시도한다. 유일 키에서 아무것도 하지 않는다.
- 캐시가 10만 명을 넘으면 오래된 회원부터 밀려나 그 회원은 그날 INSERT를 한 번 더 시도한다. 결과는 같다.
- 작업 스레드에 넘긴 뒤 쓰기 전에 프로세스가 죽으면(종료 대기 5초를 넘기거나 강제 종료) 그 회원은 다음 기동 뒤 첫 요청까지 받지 못한다. 그날 다시 오지 않으면 그날 몫은 없다.
- 출석 행의 `comment_id = 0`은 컬럼 이름과 맞지 않는 값이다. 운영자가 outbox를 볼 때 `event_type`을 함께 봐야 한다.
- 출석 포인트는 하루 상한 밖이라 하루 최대가 100점에서 110점이 된다.

## 검증 결과

- 백엔드 `DailyLoginPointRecorderTest` 6개: 꺼짐, KST 날짜마다 한 번(자정 넘김 포함), 쓰기 실패 뒤 다음 요청에서 다시, 큐 거절 뒤 다음 요청에서 다시, 같은 회원 64개 동시 요청에서 쓰기 한 번, eventId 계약 값.
- 백엔드 `DailyLoginPointIntegrationTest` 2개: 실제 요청 다섯 번에 행 하나(eventId, `comment_id = 0`, KST 날짜), 메시지 본문에 commentId 없음. 관리자 API 토큰, 정지 회원, 비로그인은 세지 않고, 같은 관리자가 세션으로 오면 센다.
- point-service `DailyLoginAccrualTest` 7개: 하루 한 번, KST 날짜 경계, 댓글로 100점을 받은 날에도 10점(잔액 110, 상한 표 100 그대로), 로그인 먼저인 날도 댓글 100점, 다른 날짜의 eventId 거절, 계약 UUID, 같은 메시지 20개 동시 처리에서 적립 1번.
- point-service `PointEventParserTest`(DAILY_LOGIN 3개 추가), `PointEventConsumerRoutingTest` 1개: 종류에 따라 적립을 나누고, 같은 날 두 번째 출석은 DUPLICATE다.
- 위 비교표: 세 방식 모두 회원당 행이 정확히 하나였다.

## 재검토 조건

- 백엔드를 여러 대로 늘린다: INSERT 시도가 대수만큼 는다. 대수가 많아지면 레디스 SET NX로 바꾸는 것을 다시 본다.
- 출석 포인트를 하루 상한 안에 넣기로 한다: point-service의 상한 판정에 출석을 넣고 이 ADR을 고친다.
- 출석에 연속 출석, 주간 보너스 같은 규칙이 붙는다: 날짜별 기록이 필요해 별도 표를 다시 본다.
- 로그인 없이 쓰는 앱 화면이 늘어 "출석"의 뜻이 달라진다: 세는 요청을 다시 정한다.

## 재현 자료

- 측정 원본: `evidence/daily-login-points.md`
- 측정 코드: `backend/src/test/java/com/ikae/snowthing/domain/point/attendance/DailyLoginPointAlternativesBenchmarkTest.java`
- 측정은 다른 테스트가 point_outbox를 지우지 않게 `database/production/071_migration_point_outbox.sql`만 적용한 별도 스키마를 `SNOWTHING_TEST_DB_URL`로 가리켜 돌렸다.
- 측정 회원 번호는 800,000,001부터, 레디스 접두사는 `bench:ika232:attendance:`다. 끝나면 모두 지운다.
- 세 번 돌렸다. 첫 실행은 교착 오류 1건으로 측정이 멈춰 표를 남기지 못했다. 오류를 세어 기록하도록 바꾼 뒤 두 번 돌려 둘 다 오류 0건이었다. 표는 마지막 실행이다.

## 알려진 한계

- 같은 머신의 MySQL과 레디스로 쟀다. 운영은 RDS와 레디스 컨테이너까지 왕복이 있어 요청마다 INSERT와 SET NX의 추가 지연이 이 표보다 클 것으로 본다(재지 않음).
- 서버 2대는 한 JVM 안의 객체 둘로 흉내 냈다. 실제 두 프로세스의 캐시와 스레드 경쟁은 재지 않았다.
- 요청마다 INSERT의 교착은 드물게만 났다. 얼마나 자주 나는지는 재지 않았다.
- 캐시가 쓰는 메모리(최대 10만 명)는 재지 않았다.
