# Snowthing (눈팅)

> 전국 스키장 정보와 라이딩 경험을 나누고, 함께 탈 사람을 찾는 윈터스포츠 커뮤니티

**운영 중인 서비스: https://snowthing.org**

기존 스노보드 커뮤니티는 오래되어 https 접속조차 되지 않는 곳이 많고, 웹캠, 현장 제보, 카풀, 중고 거래가 카페와 오픈채팅에 흩어져 있습니다. 눈팅은 이것을 한곳에 모았습니다.

- 처음 보는 분은 [화면](#화면), [전체 구조](#전체-구조), [핵심 의사결정](#핵심-의사결정) 순서로 보면 됩니다.
- 설계 과정과 실험 기록은 [docs/conception](docs/conception)에 기능별로 있습니다.

---

## 화면

| 메인: 게시판과 라이브톡 | 슬로프캠과 주간 날씨 |
| :---: | :---: |
| ![메인 화면](docs/assets/readme/main.png) | ![슬로프캠](docs/assets/readme/resort-cam.png) |
| 게시판 목록 옆에서 실시간 채팅(STOMP)이 같이 돈다 | 리조트 13곳의 웹캠과 정상, 베이스 날씨를 한 화면에서 본다 |

| 슬로프맵 | 슬로프 비교 |
| :---: | :---: |
| ![슬로프맵](docs/assets/readme/slope-resort.png) | ![슬로프 비교](docs/assets/readme/slopes-compare.png) |
| 등고선 위에 코스를 그리고 난이도별로 걸러 본다 | 국내와 일본 슬로프를 같은 경사 지표로 나란히 비교한다 |

| 스키장 캐릭터 테스트 | 라이더 도구 |
| :---: | :---: |
| ![캐릭터 테스트](docs/assets/readme/character-test.png) | ![라이더 도구](docs/assets/readme/tools.png) |
| 가입 없이 15문항, 결과 카드와 모임 관계 지도 | 데크와 스키 사이즈 계산기, 시즌 기록 |

---

## 주요 기능

| 영역 | 기능 | 설계 문서 |
| :--- | :--- | :--- |
| 게시판 | 공지, 자유, 익명(비회원 작성), 질문, 정보, 맛집, 동호회, 시즌방, 1:1 문의. 댓글과 대댓글, 추천, 스크랩, 신고 | `sprint01~06`, `011`, `021`, `025`, `026` |
| 라이브톡 | WebSocket(STOMP) 실시간 채팅, 리조트 태그, AI 봇 멘션, 관리자 차단 | `001_live_chat`, `009_mcp_bot` |
| 슬로프캠 | 국내 리조트 웹캠, 주간 날씨, 개장 D-DAY | `003_resort_cam`, `019`, `042` |
| 슬로프맵 | 국내와 일본 리조트의 코스 맵, 공식 제원, 3D 지형, 슬로프 비교 | `033_slope_compare`, `043_slope_terrain` |
| 현장 정보 | 오늘의 설질 제보, 슬로프 운영 현황 | `007_resort_report`, `030_slope_status` |
| 카풀과 동행 | 카풀 모집과 참여, 유류비와 통행료 계산, 후기 | `004_carpool`, `023`, `027` |
| 중고장터 | 판매글, 거래 상태, 판매자 연락 | `002_used_market` |
| 소통 | 쪽지, 알림(웹 푸시, 앱 푸시, 이메일) | `022`, `029_web_push`, `032`, `044_app_push` |
| 회원 | 이메일 가입과 인증, 소셜 로그인(카카오, 네이버, 구글, 애플), 프로필, 탈퇴 | `005`, `008_social_login`, `012`, `025` |
| 포인트 | 댓글 작성 시 적립, 내 포인트 조회 (별도 서비스) | `040_msa_transition` |
| 놀이와 도구 | 캐릭터 테스트, 시즌 기록, 사이즈 계산기, 브랜드 카탈로그 | `024_character_test`, `028`, `013`, `037_ski_size` |
| 검색과 AI | 게시글 검색, AI 근거 검색과 답변 초안, AI 검수 | `016`, `017_ai_answer_assist`, `031` |
| 운영 | 관리자 대시보드, 신고 처리, 스팸 필터, 디스코드 알림 | `017_admin_dashboard`, `020`, `035`, `037_board_admin` |

설계 문서 경로는 모두 `docs/conception/` 아래입니다.

---

## 전체 구조

서버는 EC2 한 대입니다. 그 안에서 Docker Compose로 컨테이너 다섯 개를 띄우고, 상태가 있는 것(DB, 큐, 파일, 메일)은 AWS 관리형 서비스에 둡니다.

```mermaid
flowchart LR
    U[브라우저] --> CFL[Cloudflare<br/>DNS, 프록시, HTTPS]
    CFL --> NG[호스트 Nginx]

    subgraph EC2["EC2 t3.medium 4GB (Docker Compose)"]
        NG -->|화면| FE[frontend<br/>Next.js]
        NG -->|/api, WebSocket| BE[backend<br/>Spring Boot]
        BE --> RD[(Redis<br/>속도 제한, 리프레시 토큰)]
        BE -->|봇 멘션| BOT[mcp-bot]
        BE -->|내 포인트 조회<br/>1초 제한| PS[point-service<br/>Spring Boot]
    end

    BE --> DB1[(RDS MySQL<br/>snowthing 스키마)]
    PS --> DB2[(같은 RDS<br/>snowthing_point 스키마)]
    BE -->|아웃박스 릴레이| Q[[SQS 포인트 큐]]
    Q -->|롱 폴링| PS
    Q -.->|5회 실패| DLQ[[DLQ]]

    BE -->|업로드| S3[(비공개 S3)]
    U -->|이미지 조회| CF[CloudFront]
    CF --> S3
    BE --> SES[SES 메일]
```

| 구성 | 왜 이렇게 했나 |
| :--- | :--- |
| EC2 한 대 + Compose | 지금 트래픽에서 가장 싸고 단순하다. 컨테이너마다 메모리 한도를 둬서 한 프로세스가 커져도 다른 것이 커널 OOM에 걸리지 않게 했다 |
| Cloudflare + 호스트 Nginx | HTTPS와 프록시를 앞단에 두고, 컨테이너 포트는 `127.0.0.1`에만 연다 |
| point-service 분리 | 포인트는 댓글이 생겼다는 사실만 알면 되는 부가 기능이라 경계가 가장 단순했다. 포인트가 느리거나 죽어도 댓글 작성은 영향이 없다 |
| 같은 RDS, 다른 스키마와 계정 | 인스턴스를 늘리지 않고 권한으로 경계를 만들었다. 포인트 계정은 메인 스키마를 읽지 못한다 |
| SQS (Kafka, RabbitMQ 대신) | 서버가 한 대라 브로커를 상주시킬 여유가 없었다. 필요한 것은 보관, 재전달, DLQ뿐이었다 |
| Redis | 요청마다 쓰기가 일어나는 속도 제한을 DB에서 떼어 냈다. Redis가 실패하면 그 호출만 MySQL로 넘어간다 |
| 비공개 S3 + CloudFront | 버킷은 공개하지 않고 CloudFront(OAC)로만 읽는다. 서버는 IAM 역할로 업로드하고 장기 키를 두지 않는다 |

---

## 기술이 쓰인 자리

| 기술 | 어디에 | 왜 |
| :--- | :--- | :--- |
| Java 21, Spring Boot 4.1 | backend, point-service | |
| Spring Data JPA, QueryDSL | 도메인 저장소, 검색과 목록의 동적 조건 | |
| MySQL 8 윈도우 함수 | 루트 댓글마다 대댓글 5개만 미리 보기 (`ROW_NUMBER() OVER (PARTITION BY parent_id)`) | 대댓글이 몰린 글에서도 초기 응답 크기를 묶는다 |
| 원자적 UPDATE (`count = count + 1`) | 추천 수, 댓글 수 같은 역정규화 카운터 | 읽고 더해서 저장하면 동시 요청에서 값이 사라진다 |
| Transactional Outbox | 쪽지 메일, 포인트 적립, 검색 색인 | DB 커밋과 외부 호출은 한 트랜잭션으로 묶을 수 없다 |
| SQS + DLQ | backend에서 point-service로 가는 적립 이벤트 | 받는 쪽이 죽어 있어도 메시지가 남는다 |
| `event_id` 유니크 제약 | point-service 적립 | 큐는 최소 한 번 전달이라 같은 메시지가 두 번 올 수 있다 |
| Redis `INCR` | 처리량 제한 13곳 | 먼저 올리고 돌려받은 값으로 판단한다. 명령 하나라 동시 요청도 서로 다른 번호를 받는다 |
| Redis + Lua | 선착순 당첨 | 확인과 쓰기 사이에 다른 요청이 끼어들지 못하게 한 번에 실행한다 |
| ES256 JWT + Redis 리프레시 토큰 | 로그인, point-service의 사용자 확인 | 공개키만으로 다른 서비스가 사용자를 확인한다 |
| Spring Security | CSRF(Double Submit Cookie), OAuth2 소셜 로그인, BCrypt | |
| WebSocket (STOMP, SimpleBroker) | 라이브톡 | 서버 한 대에서는 외부 브로커 없이 충분하다 |
| Caffeine | 서버 안 캐시 (조회 제한 등) | |
| Next.js 16 (App Router), React 19 | frontend | 공개 화면은 서버 컴포넌트로 먼저 그려 검색에 노출한다 |
| three.js | 슬로프 3D 지형 | |
| S3, CloudFront, Thumbnailator | 게시글과 프로필 이미지, 썸네일 | |
| GitHub Actions (OIDC), ECR, SSM | 배포 | 서버에 접속 키를 두지 않고, 이미지 digest로 실행본을 고정한다 |
| Parameter Store | 운영 비밀값 | |

---

## 핵심 의사결정

각 항목은 후보를 같은 조건에서 재 보고 정했습니다. 수치는 모두 링크한 문서의 실험 결과입니다.

### 1. 댓글 조회: 초기 응답 크기를 묶는다

- **문제**: 댓글을 한 번에 다 가져오면 댓글이 많은 글에서 응답과 메모리가 같이 커진다.
- **선택**: 루트 댓글 20개 + 루트마다 대댓글 5개 미리 보기 + 대댓글 전용 페이징 API. 커서 페이지네이션.
- **결과**: 대댓글이 한 곳에 몰린 글(댓글 1,000개)에서 초기 응답 205.84KB → 5.55KB, 읽은 행 1,000 → 25.
- **대가**: API가 하나 늘고, 윈도우 함수 쿼리에 `Using temporary`가 남는다.
- 문서: [ADR-001](docs/conception/sprint03/ADR-001-댓글아키텍처.md), [ADR-002](docs/conception/sprint04/ADR-002-댓글아키텍처.md), [댓글 도메인 설계](docs/design-notes/comment-domain.md)

### 2. 추천 동시성: 원자적 UPDATE

- **문제**: 카운터를 읽고 더해서 저장하면 동시 요청 100건에 카운터가 1만 남았다(Lost Update, 3회 재현).
- **선택**: `count = count + 1`을 DB 한 문장으로 처리. 토글 API는 PUT, DELETE로 바꿔 재전송해도 결과가 같게 했다.
- **결과**: 100건 동시 요청에서 카운터와 추천 행이 100/100으로 일치, 재시도 0. 낙관적 락은 같은 조건에서 재시도가 약 4,950회였다.
- 문서: [ADR-003](docs/conception/sprint05/ADR-003%20추천%20동시성.md)

### 3. 쪽지 메일: Outbox로 외부 호출을 트랜잭션에서 격리한다

- **문제**: 쪽지 트랜잭션 안에서 SES를 부르면 SES 지연이 쪽지 응답과 DB 커넥션 점유로 번진다. 커밋 뒤 메모리에서 부르면 그 사이 서버가 꺼질 때 발송 요청이 사라진다.
- **선택**: 쪽지와 같은 트랜잭션에 발송 요청 행을 쓰고, 워커가 `SKIP LOCKED`로 선점해 보낸다. 수락 여부를 모르는 발송은 자동으로 다시 보내지 않는다.
- **결과**: SES 응답이 1초 걸릴 때 쪽지 API p95 1,965ms → 30ms.
- **대가**: 알림이 늦어질 수 있다(워커 하나, 60건 동시 적재 시 p95 57.9초).
- 문서: [ADR-3201](docs/conception/032_dm_email_notification/ADR-3201-dm-mail-outbox.md)

### 4. 포인트 서비스 분리: Outbox + SQS + 멱등 소비

- **문제**: 서비스를 나누면 댓글 커밋과 포인트 커밋이 따로 일어난다. 그 사이에 서버가 죽으면 적립이 사라지거나 두 번 쌓인다.
- **선택**: 댓글과 같은 트랜잭션에 아웃박스 행을 쓰고 릴레이가 SQS로 보낸다. 받는 쪽은 `event_id` 유니크 제약으로 한 번만 적립한다. 읽기(잔액)는 멱등이라 큐 없이 API로 부른다.
- **결과**: 소비자를 내린 채 댓글 30개를 쓰고 다시 띄우자 30건이 모두 한 번씩 적립됐다. 같은 메시지를 두 번 보내도 잔액은 한 번만 올랐다. 포인트 서비스가 응답하지 않을 때 조회는 1초에 끊기고 `available: false`로 답한다.
- **대가**: 최종 일관성(작성부터 적립까지 0.1~1초). 솔직히 지금 규모에서 성능 때문에 나눈 것은 아니고, 나누면서 생기는 문제를 실제로 풀어 보는 것이 목적이었다.
- 문서: [계획](docs/conception/040_msa_transition/00_plan.md), [설계](docs/conception/040_msa_transition/01_point_sqs.md), [검증](docs/conception/040_msa_transition/03_verification.md), [운영 반영 기록](docs/conception/040_msa_transition/06_rollout_record.md)

### 5. 세션에서 토큰 인증으로

- **문제**: 세션과 회원별 세션 목록이 백엔드 한 대의 메모리에 있어서, 다른 서비스는 사용자를 확인할 수 없고 서버를 늘리면 강제 로그아웃이 다른 서버의 세션을 끊지 못한다.
- **선택**: 액세스 토큰은 ES256 JWT 15분, 리프레시 토큰은 무작위 값으로 Redis에 두고 쓸 때마다 회전한다. 은퇴한 토큰이 다시 오면 그 회원의 토큰을 모두 지운다. 둘 다 httpOnly 쿠키로 보내고 CSRF 검사는 그대로 둔다.
- **결과**: point-service가 공개키만으로 사용자를 확인한다. 비밀키는 backend에만 있다.
- **대가**: 전환 기간 동안 세션과 토큰이 함께 돈다.
- 문서: [토큰 전환 설계](docs/conception/040_msa_transition/02_token.md), [초기 세션 설계 기록](docs/design-notes/auth-session.md)

### 6. 속도 제한 저장소를 Redis로

- **문제**: 속도 제한 13곳이 요청마다 DB 트랜잭션을 열고 행을 잠갔다. 막아야 할 요청이 몰릴수록 운영 DB에 쓰기와 잠금이 늘어나는 구조였다.
- **선택**: 상한마다 `INCR`로 먼저 올리고, 돌려받은 값이 상한을 넘으면 거절하고 되돌린다. 처음에는 Lua 스크립트로 확인과 쓰기를 묶었지만, 순서를 바꾸니 스크립트가 필요 없었다. 플래그로 저장소를 고르고, Redis가 실패한 호출만 MySQL로 넘긴다.
- **대가**: 서버 메모리 160MB. 2GB 서버에서는 못 올렸고, 서버를 4GB로 올리고 APM을 걷어 낸 뒤에 넣었다.
- 문서: [Redis 도입 설계](docs/conception/041_redis_rate_limit/01_design.md)

### 7. 선착순 당첨: Redis Lua

- **문제**: 신청이 몰릴 때 정원 초과와 중복 당첨을 막아야 하고, 그 몰림이 같은 DB 커넥션 풀을 쓰는 다른 화면을 느리게 하면 안 된다.
- **선택**: 확인, 순번, 당첨 기록 스트림 추가를 Lua 스크립트 하나로 실행한다. 여섯 방식을 같은 조건(신청 4,000건, 정원 100)으로 비교했다.
- **결과**: 처리량 36,693건/초, 신청이 도는 동안 다른 조회 p99 9.1ms. MySQL 비관 락은 5,238건/초에 다른 조회 p99 334ms였다. 명령을 나눠 보낸 Redis는 연타에서 6명이 중복 당첨됐다.
- **대가**: Redis가 죽으면 그동안 신청을 받지 못한다(503). 운영에서는 플래그로 켠다.
- 문서: [ADR-4601](docs/conception/046_redis_first_come/ADR-4601-first-come-redis-lua.md), [ADR-4602](docs/conception/046_redis_first_come/ADR-4602-win-record-redis-stream.md), [ADR-4603](docs/conception/046_redis_first_come/ADR-4603-global-cache-redis.md), [ADR-4604](docs/conception/046_redis_first_come/ADR-4604-weather-refresh-lock.md)

### 그 밖의 결정

- [ADR-101 라이브톡](docs/conception/001_live_chat/ADR-101%20라이브챗%20기술결정.md): STOMP SimpleBroker, 대화 본문 미저장
- [ADR-201 중고장터](docs/conception/002_used_market/ADR-201%20post-extension.md): 게시글 테이블 확장
- [ADR-301 슬로프캠](docs/conception/003_resort_cam/ADR-301-external-stream.md): 영상 주소는 DB 메타데이터로 두고 서버가 재송출하지 않는다
- [ADR-1901 날씨](docs/conception/019_resort_weather_dday/ADR-1901-weather-collection-and-cache.md): 수집과 캐시
- [게시판 도메인 설계](docs/design-notes/post-domain.md): 익명 글 권한, Soft Delete, 목록과 상세 응답 분리, 페이지네이션

---

## 배포

```mermaid
flowchart LR
    M[main 머지] --> CI[GitHub Actions<br/>포맷 검사, 테스트<br/>마이그레이션과 엔티티 대조]
    CI -->|OIDC| ECR[(ECR<br/>commit SHA 태그)]
    ECR --> DG[digest 조회]
    DG -->|SSM Run Command| EC2[EC2<br/>마이그레이션 적용 후<br/>digest 이미지로 교체]
    EC2 --> ST[성공한 이미지를<br/>release 태그로 승격]
```

- **서비스별 배포**: backend, frontend, point-service가 각자 워크플로를 가진다.
- **실행본 고정**: 서버는 소스를 받아 빌드하지 않는다. Actions가 한 번 빌드한 이미지를 digest로 지정해 실행하므로, 되돌릴 때도 같은 바이너리로 돌아간다.
- **마이그레이션 먼저**: 운영 DB 마이그레이션(`scripts/run-production-migrations.sh`)을 적용한 뒤 앱을 교체한다. 적용한 파일은 체크섬을 기록하므로 고치지 않고 새 번호 파일을 만든다. 운영은 `ddl-auto: validate`로 엔티티와 스키마가 맞는지만 검사한다.
- **기능 플래그**: 새 기능(포인트 적재와 릴레이, 토큰 인증, Redis 저장소, 선착순)은 꺼진 채 배포하고 환경 변수로 켠다. 문제가 생기면 재배포 없이 끈다.
- **운영 환경 변수**: 새 변수는 Parameter Store(또는 서버 env 파일)와 `compose.prod.yml` 양쪽에 넣어야 컨테이너에 전달된다.
- 문서: [배포와 복구 절차](docs/conception/sprint06/02-구조-비용-설정-운영절차.md), [비밀값 관리](docs/conception/036_secrets_parameter_store)

---

## 프로젝트 구조

```
snowthing/
├── backend/                     # Spring Boot 백엔드
│   └── src/main/java/com/ikae/snowthing/
│       ├── domain/              # 도메인별 패키지 (post, comment, chat, carpool, market,
│       │                        #  resortcam, slope, point, firstcome, notification, admin 등)
│       └── global/              # 보안, 웹소켓, 예외, 공통 설정
├── point-service/               # 포인트 서비스 (SQS 소비자, 조회 API)
├── frontend/                    # Next.js 프론트엔드
│   └── app/                     # 화면 (posts, carpool, market, resort-cam, slopes,
│                                #  character-test, messages, notifications, admin 등)
├── database/
│   ├── production/              # 운영 마이그레이션 SQL (번호 순서대로 적용)
│   └── ddl.sql                  # 마이그레이션을 모두 적용한 전체 스키마
├── docs/
│   ├── conception/              # 기능별 설계 문서와 ADR (NNN_기능/)
│   ├── design-notes/            # 도메인 설계 기록 (게시판, 댓글, 초기 인증)
│   ├── specs/                   # 화면만 바뀌는 스펙
│   ├── project/work.md          # 작업 기록
│   └── study/                   # 학습 문서
├── scripts/                     # 운영 마이그레이션, 배포, 데이터 생성, 점검 스크립트
├── compose.prod.yml             # 운영 Compose (backend, frontend, mcp-bot, point-service, redis)
└── docker-compose.yml           # 로컬 MySQL, Redis, msa 프로필(ElasticMQ, point-service)
```

---

## 실행과 테스트

### 로컬 DB
```bash
docker compose up -d             # 로컬 MySQL 8.0 + ElasticMQ(검색 색인 큐, 127.0.0.1:9324)
```

### 포인트 서비스 (로컬)
`.env`에 `SNOWTHING_POINT_DB_PASSWORD`를 넣습니다. 새 볼륨이면 MySQL 첫 기동 때 포인트 스키마와 계정이 만들어지고, 이미 있는 볼륨이면 아래 스크립트를 한 번 실행합니다(여러 번 실행해도 안전).
```bash
SNOWTHING_POINT_DB_PASSWORD=로컬비밀번호 scripts/local-point-db.sh   # snowthing_point(+_test), 계정, 마이그레이션
docker compose --profile msa up -d --build   # MySQL + ElasticMQ(127.0.0.1:9324) + point-service(127.0.0.1:8081)
docker compose --profile msa stop point-service
cd point-service && ./gradlew spotlessCheck test   # SNOWTHING_POINT_TEST_DB_URL, _USERNAME, _PASSWORD 필요
```

### Backend (Spring Boot)
테스트는 실제 MySQL을 씁니다. `SNOWTHING_TEST_DB_URL`, `SNOWTHING_TEST_DB_USERNAME`, `SNOWTHING_TEST_DB_PASSWORD`를 함께 지정하거나 `application-test.yml` 기본값(로컬 `snowthing_test`)을 씁니다.
```bash
cd backend
./gradlew spotlessCheck test     # 포맷 검사와 전체 테스트
./gradlew schemaValidate         # 마이그레이션 스키마와 JPA 엔티티 대조
./gradlew bootRun                # 8080 포트 백엔드 서버 기동
```

### Frontend (Next.js)
```bash
cd frontend
npm ci --legacy-peer-deps
npm run lint                     # 코드 스타일 검증
npm run build                    # 프로덕션 빌드
npm run dev                      # 3000 포트 개발 서버 (NEXT_PUBLIC_API_BASE_URL로 백엔드 주소 지정)
```
