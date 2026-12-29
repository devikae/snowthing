# 측정 원본: 주간 포인트 랭킹 대안 비교 (ADR-4701)

- 측정일: 2026-12-15
- 측정 코드: `point-service/src/test/java/com/ikae/snowthing/point/ranking/WeeklyRankingAlternativesBenchmarkTest.java`
- 실행: `flock /tmp/snowthing-bench.lock ./gradlew test -PincludeBenchmark --tests '*WeeklyRankingAlternativesBenchmarkTest'` (point-service), `SNOWTHING_POINT_BENCH_DB_URL`은 `point_history`만 있는 별도 스키마
- 환경: 클라우드 작업 컨테이너(Intel Xeon 2.1GHz 4 vCPU, 메모리 15GB), 같은 머신의 MySQL 8.0.46(기본 설정), Redis 7.0.15, Java 21
- 출력 파일: `point-service/build/benchmark/weekly-ranking.md`를 그대로 옮겼다.

회원 10,000명, 측정 주 적립 내역 210,000행(표 전체 210,000행), 스레드 32개, MySQL 풀 5개. 회차 3번 중 처리량 가운데 값.

| 방식 | 상위 20 처리량(건/초) | 상위 20 p50(ms) | 상위 20 p99(ms) | 내 순위 처리량(건/초) | 내 순위 p50(ms) | 내 순위 p99(ms) | 적립 1건 추가 비용 p50(ms) | 추가 비용 p99(ms) | 준비/재계산(초) | 낡음 | 정확성 |
|---|---:|---:|---:|---:|---:|---:|---:|---:|---:|---|---|
| 레디스 정렬 집합(채택) | 32,002 | 0.87 | 4.1 | 30,429 | 1.1 | 2.8 | 0.52 | 3.5 | 0.69 | 커밋 직후 반영. Redis 실패 시 다음 재구성(최대 10분)까지 | 일치 |
| 읽을 때마다 MySQL GROUP BY | 7.4 | 4,022 | 15,305 | 7.1 | 4,110 | 12,680 | 0 (없음) | 0 (없음) | - | 없음 | 일치 |
| MySQL 주간 합계 표 | 10,597 | 0.56 | 26.5 | 1,779 | 5.1 | 117 | 1.7 | 57.2 | 0.54 | 없음(적립과 같은 트랜잭션) | 일치 |
| 주기적 스냅숏(10분, 메모리) | 4,582,909 | 0.00 | 0.00 | 6,336,903 | 0.00 | 0.00 | 0 (없음) | 0 (없음) | 0.34 | 최대 10분(재계산 주기). 서버마다 다를 수 있음 | 일치 |

읽기 작업 수: GROUP BY는 회차마다 200건, 나머지는 20000건. 적립 추가 비용은 20000건이고 측정 주 다음 주에 쓴다. 준비/재계산은 레디스는 DB 집계 + 임시 키 쓰기 + RENAME, 합계 표는 INSERT ... SELECT, 스냅숏은 DB 집계 + 정렬 시간이다.

## 덧붙임

- GROUP BY 한 번의 비용은 풀 5개 / 초당 7.4건으로 약 0.68초다. p50 4초는 대부분 커넥션을 기다린 시간이다.
- 첫 실행은 합계 표 쿼리에 `java.sql.Timestamp`를 넘겨 JVM 시간대만큼 주 범위가 밀려 정확성 검사에서 멈췄다. `LocalDateTime`으로 고쳐 다시 돌린 결과가 위 표다.
- 회원 1만 명인 한 주 정렬 집합의 크기는 `MEMORY USAGE`로 1,237,424바이트였다(별도 측정, Redis 7.0.15).
