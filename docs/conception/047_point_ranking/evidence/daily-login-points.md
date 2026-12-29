# 측정 원본: 하루 첫 로그인 적재 대안 비교 (ADR-4702)

- 측정일: 2026-12-15
- 측정 코드: `backend/src/test/java/com/ikae/snowthing/domain/point/attendance/DailyLoginPointAlternativesBenchmarkTest.java`
- 실행: `flock /tmp/snowthing-bench.lock ./gradlew test -PincludeBenchmark --tests '*DailyLoginPointAlternativesBenchmarkTest'` (백엔드), `SNOWTHING_TEST_DB_URL`은 `point_outbox`만 있는 별도 스키마
- 환경: 클라우드 작업 컨테이너(Intel Xeon 2.1GHz 4 vCPU, 메모리 15GB), 같은 머신의 MySQL 8.0.46(기본 설정), Redis 7.0.15, Java 21
- 출력 파일: `backend/build/benchmark/daily-login-points.md`를 그대로 옮겼다.

회원 1,000명 x 하루 50번 = 요청 50,000건, 서버 2대(요청은 무작위로 나뉨), 요청 스레드 32개, MySQL 풀 20개. 회차 3번 중 처리량 가운데 값.

| 방식 | 요청 처리량(건/초) | 추가 지연 p50(ms) | p95(ms) | p99(ms) | 최대(ms) | outbox INSERT 시도 | outbox 행 | SQS 메시지 | 레디스 호출 | 쓰기 마무리(초) | 요청 오류(4회 합) | 회원당 행 1개 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|
| 요청마다 outbox INSERT | 3,848 | 6.7 | 21.7 | 32.5 | 78.4 | 50,000 | 1,000 | 1,000 | 0 | 0.00 | 0 | 예 |
| 프로세스 안 캐시 후 outbox(채택) | 2,225,932 | 0.00 | 0.00 | 0.00 | 12.5 | 2,000 | 1,000 | 1,000 | 0 | 0.84 | 0 | 예 |
| 레디스 SET NX 후 outbox | 58,170 | 0.46 | 0.86 | 2.7 | 32.5 | 1,000 | 1,000 | 1,000 | 50,000 | 0.00 | 0 | 예 |

추가 지연은 요청 스레드가 이 기능에서 쓴 시간이다(컨트롤러 시간은 빼고 잼). SQS 메시지 수는 릴레이가 outbox 행마다 한 번 보내므로 행 수와 같다. INSERT 시도가 행 수보다 많은 만큼은 유일 키에서 아무것도 하지 않고 끝난 문장이다. 요청 오류는 데우기를 포함한 4회 동안 요청 스레드로 올라온 예외(교착 등) 수의 합이다. 채택안은 쓰기가 실패해도 요청으로 올리지 않고 다음 요청에서 다시 쓴다.

## 덧붙임

- 세 번 돌렸다. 첫 실행에서 "요청마다 outbox INSERT"가 교착 1건을 냈다(`CannotAcquireLockException: Deadlock found when trying to get lock`). 그때는 오류가 있으면 멈추게 짜 두어 표가 남지 않았다. 오류를 세어 기록하도록 바꾼 뒤 두 번 더 돌렸고 둘 다 0건이었다. 위 표는 마지막 실행이다.
- 두 번째 실행의 표(오류는 가운데 회차만 셈): 요청마다 INSERT 3,923건/초, p50 6.5ms, p99 32.5ms. 프로세스 안 캐시 1,579,341건/초, 최대 15.0ms. 레디스 SET NX 56,908건/초, p50 0.46ms, p99 2.7ms. INSERT 시도와 행 수는 마지막 실행과 같았다.
