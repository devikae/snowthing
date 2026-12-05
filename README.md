# 🏔️ Snowthing (눈팅)

> **전국 스키장 정보와 라이딩 경험을 나누고, 함께 탈 유저를 찾는 윈터스포츠 전용 커뮤니티 플랫폼**

---

##  1. 프로젝트 개요 (Overview)

* **서비스명**: Snowthing (눈팅), https://snowthing.org
* **목적**: 기존 노후화된 윈터스포츠 커뮤니티의 불편함(http 접속, 보안 취약, 이미지 첨부 오류 등)을 극복하고, 흩어져 있던 웹캠, 현장 제보, 카풀, 중고 거래를 한곳에 모은 스노보더/스키어 커뮤니티를 제공합니다.
* **핵심 타겟**:
  1. **숙련 이용자 (시즌 보더)**: 실시간 설질/현장 정보 공유, 카풀과 동행 파트너 탐색
  2. **초보 이용자 (입문 보더)**: 부담 없는 익명 작성과 Q&A, 슬로프 정보 탐색

---

## 2. 주요 기능 (Features)

| 영역 | 기능 | 설계 문서 |
| :--- | :--- | :--- |
| 게시판 | 공지, 자유, 익명(비회원 작성), 질문, 리조트 맛집, 동호회 모집, 시즌방, 1:1 문의. 댓글과 대댓글, 추천과 비추천, 스크랩, 신고, 이전글과 다음글 | `docs/conception/sprint01~06`, `011`, `021`, `025`, `026` |
| 라이브톡 | WebSocket(STOMP) 실시간 채팅. 리조트 태그, 비회원 자동 닉네임, AI 봇 멘션, 관리자 IP 차단 | `001_live_chat`, `009_mcp_bot` |
| 슬로프캠 | 국내 리조트 웹캠을 한 화면에서 재생 | `003_resort_cam` |
| 슬로프맵 | 국내와 일본 리조트의 공식 슬로프 제원, 코스 맵, 같은 경사 지표로 찾는 비슷한 슬로프, 슬로프끼리 비교 | `033_slope_compare` |
| 현장 정보 | 오늘의 설질 제보, 리조트 날씨와 개장 D-DAY, 슬로프 운영 현황 | `007_resort_report`, `019_resort_weather_dday`, `030_slope_status` |
| 카풀과 동행 | 카풀 모집과 참여, 유류비와 통행료 비용 계산, 후기 | `004_carpool`, `023_carpool_cost_mode`, `027_carpool_review` |
| 중고장터 | 판매글, 거래 상태(판매 중, 예약 중, 판매 완료), 판매자 연락 | `002_used_market` |
| 소통 | 쪽지, 알림(웹 푸시, 이메일) | `022_direct_message`, `022_notification`, `029_web_push`, `032_dm_email_notification` |
| 회원 | 이메일 가입과 인증, 소셜 로그인(카카오, 네이버, 구글), 프로필, 탈퇴 | `005`, `008_social_login`, `012_profile_settings`, `025_member_withdrawal` |
| 놀이 | 스키장 캐릭터 테스트(결과 카드, 모임 관계 지도, 동호회 링크), 시즌 기록, 라이더 도구 | `024_character_test`, `028_season_log`, `013_rider_tools` |
| 검색과 AI | 게시글 검색, AI 근거 검색과 답변 초안, AI 검수 | `016_search_visibility`, `017_ai_answer_assist`, `031_ai_moderation` |
| 운영 | 관리자 대시보드, 신고 처리, 개장일 관리, 디스코드 알림 | `017_admin_dashboard`, `020_discord_notification`, `032_season_opening_admin` |

---

## 3. 기술 스택 (Tech Stack)

### Frontend
* **Core**: Next.js 16 (App Router), React 19, TypeScript 6
* **데이터**: 서버 컴포넌트에서 공개 데이터를 먼저 받고(SEO), 로그인 데이터는 Fetch API(`credentials: 'include'`)와 CSRF 헤더로 요청
* **실시간**: STOMP.js (라이브톡)
* **에디터**: Toast UI Editor
* **스타일**: Vanilla CSS, CSS Modules

### Backend
* **Core**: Java 21, Spring Boot 4.1, Spring Data JPA, QueryDSL 5.1
* **보안과 인증**: Spring Security (세션 + Remember-Me, CSRF Double Submit Cookie), BCrypt, OAuth2 소셜 로그인
* **실시간**: Spring WebSocket (STOMP)
* **캐시**: Caffeine (도배 방지, 조회 제한 같은 서버 내 캐시)
* **이미지**: Thumbnailator, WebP 읽기 (썸네일 생성)
* **빌드와 테스트**: Gradle, JUnit 5, Mockito, MockMvc, Spotless

### Database
* **RDBMS**: MySQL 8.0 (로컬, 테스트, 운영 모두 같은 버전)
* **스키마 관리**: `database/production/NNN_*.sql` 마이그레이션 파일. 운영은 JPA `ddl-auto: validate`로 엔티티와 스키마가 맞는지만 검사
* **Redis**: 의존성은 있지만 아직 쓰지 않음. 도입은 보류

---

## 4. 인프라와 배포 (Infrastructure)

```mermaid
flowchart LR
    Dev[GitHub main] -->|Actions OIDC| CI[테스트, 스키마 검증, 이미지 빌드]
    CI --> ECR[(Amazon ECR)]
    CI -->|SSM 명령| EC2[EC2: Docker Compose]
    ECR --> EC2
    EC2 --> FE[frontend: Next.js]
    EC2 --> BE[backend: Spring Boot]
    EC2 --> BOT[mcp-bot]
    BE --> RDS[(RDS MySQL 8)]
    BE --> S3[(S3 이미지)]
    S3 --> CF[CloudFront]
    BE --> SES[SES 이메일]
```

* **배포**: `main`에 합쳐지면 GitHub Actions가 테스트와 마이그레이션 스키마 검증을 거쳐 Docker 이미지를 ECR에 올리고, SSM으로 EC2에 배포합니다. 이미지는 commit SHA 태그와 digest로 고정합니다.
* **마이그레이션 순서**: 운영 DB 마이그레이션(`scripts/run-production-migrations.sh`)을 먼저 적용하고 앱을 교체합니다. 적용한 파일은 체크섬을 기록하므로 고치지 않고 새 번호 파일을 만듭니다.
* **이미지 저장**: 게시글과 프로필 이미지는 S3에 두고 CloudFront로 내려줍니다.
* **운영 환경 변수**: 새 변수는 서버 env 파일과 `compose.prod.yml` 양쪽에 넣어야 컨테이너에 전달됩니다.

---

## 5. 세션 기반 인증 & 주요 아키텍처 설계 고민과 해결 (Architecture & Auth Flow)

Snowthing은 사용자 경험(UX) 최우선과 데이터 무결성 및 보안성을 수호하기 위해 다음과 같은 핵심 아키텍처 설계를 선택하였습니다.

```mermaid
sequenceDiagram
    autonumber
    actor User as 👤 사용자 (Browser)
    participant Client as 💻 Next.js (Port 3000)
    participant Server as ⚙️ Spring Boot (Port 8080)
    participant Session as 🧠 Tomcat Session Manager

    Note over User, Server: 1. 비회원 접속 & 회원가입/로그인 시도
    User->>Client: 폼 입력 (이메일, 비밀번호, N:M 체크박스)
    Client->>Server: POST /api/auth/login (with credentials: 'include')
    
    Note over Server: 2. 비밀번호 정밀 정규식 & BCrypt 해시 검증
    Server->>Server: passwordEncoder.matches(raw, encoded)
    
    Note over Server, Session: 3. 세션 고정 방어 (Session Fixation Defense)
    Server->>Session: request.changeSessionId() 호출! (세션 식별자 교체)
    Session-->>Server: 신규 32자리 JSESSIONID 발급 (기존 스키장/성향 검색 필터 세션 데이터 유지)
    
    Server-->>Client: 신규 세션 쿠키 발급 (JSESSIONID, HttpOnly, SameSite=Lax)
    Client-->>User: 로그인 성공 (메인 프로필 대시보드 전환)

    Note over User, Server: 4. 인증된 API 요청 (프로필 조회/수정)
    User->>Client: 프로필 수정 클릭 (PUT /api/members/me)
    Client->>Server: PUT /api/members/me (Cookie: JSESSIONID=A1B2...)
    Server->>Session: JSESSIONID 세션 검증 & SecurityContext 복원
    Server-->>Client: 200 OK (수정된 프로필 & N:M 태그 칩 반환)

    Note over User, Server: 5. 세션 로그아웃 (3단계 소멸 프로세스)
    User->>Client: 로그아웃 버튼 클릭
    Client->>Server: POST /api/auth/logout
    Server->>Server: 1) ThreadLocal.clearContext() 청소
    Server->>Session: 2) session.invalidate() 톰캣 세션 파기
    Server-->>Client: 3) JSESSIONID 쿠키 만료 응답 (Max-Age=0)
```

---

### 아키텍처 고민 및 기술적 의사결정

#### 1. 공통 엔티티와 JPA Auditing (`@EnableJpaAuditing`) 도입

`createdAt`, `updatedAt` 컬럼은 회원가입, 게시글, 댓글 등 시스템 전체 도메인에서 공통으로 사용됩니다. 기존에는 애플리케이션 레벨에서 직접 `set`을 호출하거나 DB 레벨의 `sysdate`를 이용하려 했으나 여러 트레이드오프가 존재했습니다.

1. **애플리케이션 수동 주입 방식**: 엔티티마다 시간 생성 코드가 중복되고, 개발자의 실수로 `null`이 들어갈 위험이 있습니다.
2. **DB 레벨 `sysdate` 주입 방식**: JPA 1차 캐시 메모리에 올라간 엔티티 객체는 두 필드를 `null`로 가지고 있어, 회원가입 직후 응답 DTO를 반환할 때 시간이 `null`로 출력되는 **1차 캐시 메모리 ↔ DB 간 데이터 불일치**가 발생합니다.

- **해결 방안**: `BaseTimeEntity` 공통 추상 엔티티를 작성하고 JPA 영속성 라이프사이클 이벤트를 감시하는 `AuditingEntityListener`를 적용했습니다.  
  SQL 패킷이 DB로 넘어가기 바로 전 **자바 메모리 객체의 두 필드에 현재 시각을 먼저 채워 넣도록 처리**하여 코드 중복과 1차 캐시 데이터 불일치를 동시에 해결했습니다.

---

#### 2. 단일 세션 제한 ➔ 다중 디바이스 지원 및 30일 Remember-Me 슬라이딩 세션

초기에는 온라인 게임이나 은행 앱처럼 계정 도용 방지를 위해 하나의 세션만 허용하는 단일 세션을 구상했으나, 본 커뮤니티의 특성에 맞춰 **유저의 이탈률을 낮추고 장시간 체류하도록 만드는 것**이 서비스의 핵심 목표였습니다.

- **정책 비교 및 선택**:
  1. **단일 세션 + 짧은 만료시간 (초기안)**: 모바일/웹 동시 접속이 불가능하여 유저 경험(UX)이 저하되고 재로그인 스트레스가 증가함.
  2. **무제한 세션 (대안)**: 로그인 유저가 늘어날수록 서버 메모리(RAM)에 세션 객체가 누적되어 **OutOfMemory(OOM)로 인한 서버 다운** 위험 발생.
  3. **[선택] 다중 세션 지원 + 슬라이딩 세션 + Remember-Me (30일)**:
     - **기본 세션 1시간**: 활동 중인 유저는 세션 만료시간이 지속적으로 연장(Sliding Session)되어 끊김 없는 연속적인 경험 제공.
     - **Remember-Me (30일)**: 로그인 시 체크박스를 선택한 유저에게 30일 장기 세션을 부여하여 이용 편리성 확보.
     - **메모리 보호**: 30일 동안 활동이 전혀 없는 만료된 세션은 서블릿 컨테이너가 메모리에서 즉시 파기(Garbage Collection)하도록 구성하여 메모리 고갈 방지.

---

#### 3. 세션 고정 공격(Session Fixation Attack) 방어 메커니즘

로그인 성공 시 단순 기본 세션 발급만 수행하면, 로그인 전 해커가 유저 브라우저에 미리 심어둔 비회원 세션 ID가 로그인 시 유저의 권한 세션으로 그대로 승격되어 **공격자가 유저의 로그인 권한을 훔쳐내는 세션 탈취(Session Hijacking)** 위협에 무방비로 노출됩니다.

- **해결 방안**: 로그인 성공 직후 Spring Security의 `request.changeSessionId()`를 명시적으로 호출합니다.  
  기존 세션에 보관되어 있던 속성 데이터(장바구니 등)는 메모리 상에서 100% 보존하면서, 클라이언트 브라우저로 내려주는 **세션 식별자 키(`JSESSIONID`)만을 32자리 새 난수로 즉시 재발급**하여 공격자의 이전 세션 ID를 물리적으로 완전히 무효화시켰습니다.

---

## 6. 게시판(Post) 도메인 설계 & 기술적 의사결정 (Board Architecture & Decisions)

게시판은 Snowthing에서 가장 자주 읽히는 도메인이다. 그래서 단순 CRUD로만 만들지 않고, 목록 조회 비용, 익명 글 권한, 삭제 정책, 이미지 첨부 상태까지 같이 맞춰서 설계했다.

### 1) 게시글 도메인 구조

게시글의 중심 엔티티는 `Post`다. `Post` 하나가 제목, 본문, 작성 IP, 조회수, 댓글 수, 추천/비추천 수, 삭제 여부, 상태값을 가진다.

주변 엔티티는 역할을 나눠서 붙였다.

- `PostCategory`: 자유게시판, 익명 게시판, 장비 Q&A, 리조트 맛집 같은 게시판 종류를 담당한다.
- `PostImage`: 게시글 첨부 이미지를 1:N으로 저장한다. 이미지는 여러 장이 가능하고 `sortOrder`로 표시 순서를 가진다.
- `PostReaction`: 추천/비추천 이력을 저장한다. 로그인 사용자의 추천/비추천과 비로그인 사용자의 익명 추천/비추천을 둘 다 처리하기 위해 회원 ID 또는 `anonymous_voter_id` 쿠키 값을 기준으로 구분한다.
- `Comment`: 게시글 하위 댓글/대댓글을 담당한다.
- `Member`: 로그인 회원이 작성한 게시글의 작성자 정보다.

외부 API에서는 DB PK인 `post_id`를 그대로 노출하지 않고 `publicId`를 사용한다. 내부 PK는 조인과 인덱스에 쓰고, 외부 식별자는 URL과 API 응답에 쓰는 식으로 책임을 나눴다. 이렇게 해두면 사용자가 URL 숫자를 바꿔가며 내부 데이터 개수를 추측하는 문제도 줄일 수 있다.

### 2) 회원과 게시글의 연관관계

회원과 게시글은 `Member 1 : N Post` 관계다. 한 명의 회원은 여러 글을 쓸 수 있고, 하나의 회원 글은 한 명의 작성자를 가진다.

코드에서는 `Post.member`를 `@ManyToOne(fetch = FetchType.LAZY)`로 둔다. 게시글 목록을 볼 때마다 회원 엔티티 전체가 항상 필요한 것은 아니기 때문에 기본은 LAZY로 둔 것이다. 필요한 화면에서는 fetch join이나 DTO projection으로 필요한 작성자 정보만 가져온다.

다만 `member_id`는 nullable이다. 이유는 익명 게시판 때문이다.

- 로그인 회원 글: `member_id`가 있다.
- 로그인 회원이 익명으로 쓴 글: `member_id`를 남길 수 있고, 화면에서는 익명으로 마스킹한다.
- 비로그인 익명 글: `member_id`가 없다. 대신 작성 IP와 익명 비밀번호 해시로 수정/삭제 권한을 검증한다.

이 구조의 대가는 권한 검증이 조금 복잡해진다는 점이다. 그래서 수정/삭제 시 단순히 `member_id`만 보는 것이 아니라, 회원 글인지 익명 글인지 먼저 나눈 뒤 각각 다른 검증 로직을 탄다.

### 3) 게시글 상태와 유형

게시글 상태는 `PostStatus`로 관리한다.

- `NORMAL`: 정상 글이다. 목록과 상세 조회 대상이다.
- `DELETED`: 작성자 또는 관리자에 의해 삭제된 글이다. 현재는 Soft Delete 결과 상태로 사용한다.
- `BLOCKED`: 관리자가 부적절한 글을 차단한 상태다.
- `HIDDEN`: 비공개나 숨김 처리가 필요한 상태를 위해 분리해둔 값이다.
- `DRAFT`: 임시 저장을 고려한 상태값이다.
- `TEMPORARY_HOLD`: 신고 임시조치로 잠시 가려 둔 상태다. 관리자가 신고 처리 화면에서 되돌리거나 숨긴다.

게시글 유형은 상태가 아니라 카테고리다. `PostCategory.code`로 구분한다.

- `NOTICE`: 공지사항
- `FREE`: 자유게시판
- `ANONYMOUS`: 익명 게시판
- `QNA`: 질문게시판
- `FOOD`: 리조트 맛집
- `CREW`: 동호회 모집
- `SEASON_ROOM`: 시즌방 모집
- `INQUIRY`: 1:1 문의 (작성자와 관리자만 본다)
- `MARKET`, `CARPOOL`: 중고장터와 카풀. 게시글 테이블을 같이 쓰지만 목록과 상세는 전용 화면과 API를 쓴다.

상태와 유형을 섞지 않은 이유는 역할이 다르기 때문이다. `NORMAL`, `DELETED`는 글의 현재 처리 상태이고, `FREE`, `ANONYMOUS`는 글이 속한 게시판이다. 이 둘을 같은 enum으로 합치면 “익명 게시판에 있는 삭제된 글” 같은 상태를 표현하기가 지저분해진다.

### 4) 목록/상세 응답을 분리한 이유

목록 응답과 상세 응답은 일부러 나눴다.

목록에서는 사용자가 글을 고르는 데 필요한 정보만 있으면 된다. 그래서 `PostListResponse`에는 `publicId`, `categoryName`, `title`, `writerNickname`, `thumbnailImageUrl`, `hasImage`, `viewCount`, `commentCount`, `likeCount`, `status`, `createdAt` 같은 목록용 필드만 둔다.

상세에서는 본문과 이미지 전체가 필요하다. 그래서 `PostDetailResponse`에는 `content`, `images`, `writer`, `isAnonymous` 같은 상세 화면용 필드를 포함한다.

이렇게 나눈 이유는 간단하다. 목록 20개를 보여주는데 본문 전체와 이미지 배열까지 같이 가져오면, 사용자가 클릭하지도 않은 글의 데이터를 매번 읽고 내려주게 된다. 게시글 수가 늘수록 DB I/O와 응답 크기가 같이 커진다.

그래서 목록은 가볍게, 상세는 필요한 만큼만 가져오게 했다. 최근 이미지 뱃지도 같은 흐름이다. 목록에서 이미지가 있는지 표시하려고 매번 `post_image`를 조인하지 않고, `Post.hasImage`에 첨부 여부를 역정규화해둔다. 대신 작성/수정 시 `Post.replaceImages()`에서 이미지 목록과 `hasImage`를 같이 맞춰 데이터가 틀어지지 않게 했다.

### 5) 페이지네이션과 정렬 기준

현재 게시글 목록은 웹 화면 기준으로 offset pagination을 지원한다. `page`, `size`를 받아서 원하는 페이지를 조회하는 방식이다.

정렬 기준은 `createdAt DESC`, `id DESC`다.

`createdAt`만 쓰지 않고 `id`를 같이 둔 이유는 같은 시각에 여러 글이 들어올 수 있기 때문이다. 정렬 기준이 하나뿐이면 같은 `createdAt` 값을 가진 글들의 순서가 DB 실행 계획에 따라 흔들릴 수 있다. 그래서 최신 작성일을 먼저 보고, 같은 시간이면 더 나중에 저장된 `id`를 한 번 더 기준으로 둔다.

offset 방식은 웹 페이지 번호 UI와 잘 맞지만, 페이지가 너무 깊어지면 DB가 앞쪽 데이터를 많이 건너뛰어야 한다. 그래서 `MAX_OFFSET_PAGE` 제한을 둔다.

모바일 무한스크롤이나 깊은 페이지 탐색은 cursor pagination이 더 맞다. 현재는 `cursor` 파라미터가 있으면 cursor 기반 조회로 분리되어 있고, 다음 커서를 응답에 내려주는 구조를 준비해뒀다.

### 6) 수정 권한 검증 방식

게시글 수정은 작성자 본인만 가능하게 잡았다. 관리자는 타인의 글을 수정하지 않는다. 관리자가 본문을 직접 바꾸면 원 작성자의 의도와 책임 소재가 섞이기 때문이다. 관리자는 삭제나 차단 같은 운영 조치만 하는 쪽이 더 명확하다.

검증 흐름은 글 유형에 따라 나뉜다.

- 회원 글: 로그인한 사용자의 `publicId`와 게시글 작성자의 `publicId`가 같아야 한다.
- 로그인 회원이 작성한 익명 글: 화면에는 익명으로 보이지만 서버에는 작성자 회원 정보가 있으므로, 같은 회원이면 비밀번호 없이 수정할 수 있다.
- 비로그인 익명 글: 작성 당시 입력한 `anonymousPassword`를 BCrypt로 비교한다.

이 검증은 프론트에서 버튼을 숨기는 것만으로 끝내지 않는다. 프론트 가드는 UX용이고, 실제 보안은 `PostService.validateEditPermission()`에서 한 번 더 막는다. URL을 직접 입력하거나 API를 직접 호출해도 서버에서 403으로 막혀야 하기 때문이다.

### 7) Hard Delete와 Soft Delete 비교

Hard Delete는 DB row를 실제로 삭제하는 방식이다.

```sql
DELETE FROM post WHERE post_id = ?
```

장점은 테이블에 데이터가 남지 않아 구조가 단순하다는 점이다. 하지만 한 번 지우면 복구가 어렵고, 댓글/추천/이미지 같은 연관 데이터도 같이 어떻게 처리할지 결정해야 한다. 신고나 분쟁이 생겼을 때 “무슨 글이 있었는지” 확인하기도 어렵다.

Soft Delete는 row를 지우지 않고 삭제 표시만 남기는 방식이다.

```sql
UPDATE post
SET is_deleted = true,
    status = 'DELETED',
    deleted_at = NOW()
WHERE post_id = ?
```

장점은 이력이 남는다는 점이다. 대신 모든 조회에서 삭제된 글을 제외해야 하고, unique 제약이나 인덱스 설계도 삭제 데이터를 고려해야 한다.

### 8) 현재 삭제 방식을 선택한 이유

현재는 Soft Delete를 선택했다. 이유는 게시판 서비스에서 삭제가 단순한 저장공간 정리 문제가 아니기 때문이다.

첫 번째 이유는 운영 이력이다. 사용자가 문제 있는 글을 올린 뒤 바로 삭제해버리면, 관리자 입장에서는 어떤 일이 있었는지 확인하기 어렵다. Soft Delete는 글을 일반 사용자에게는 숨기면서도 서버에는 이력을 남길 수 있다.

두 번째 이유는 댓글과 추천 같은 주변 데이터 때문이다. 게시글을 Hard Delete하면 댓글, 이미지, 추천 데이터도 같이 삭제할지 남길지 결정해야 한다. 지금 단계에서는 실제 row를 제거하기보다 `isDeleted`, `status`, `deletedAt`으로 상태를 바꾸는 쪽이 더 안전하다.

세 번째 이유는 UX다. 목록에서 방금 보이던 글이 삭제되었을 때 완전히 사라지는 것보다, 필요하면 “삭제된 게시글입니다”처럼 상태를 표현하는 쪽이 흐름을 설명하기 쉽다.

현재 구현은 `@SQLDelete`와 `@SQLRestriction("is_deleted = false")`를 사용한다. 그래서 삭제 호출은 update로 바뀌고, 기본 조회에서는 삭제된 글이 빠진다.

### 9) 실행 쿼리 확인 결과

상세 조회는 `PostRepository.findWithMemberAndCategoryByPublicId()`를 사용한다.

```java
@Query("SELECT p FROM Post p LEFT JOIN FETCH p.member JOIN FETCH p.category WHERE p.publicId = :publicId")
Optional<Post> findWithMemberAndCategoryByPublicId(@Param("publicId") String publicId);
```

`member`는 비로그인 익명 글에서 없을 수 있으므로 `LEFT JOIN FETCH`를 쓴다. `category`는 게시글에 반드시 있어야 하므로 `JOIN FETCH`를 쓴다.

이 쿼리로 상세 조회 시 게시글, 작성자, 카테고리를 한 번에 가져온다. 그렇지 않으면 서비스나 DTO 변환 과정에서 `post.getMember()`, `post.getCategory()`를 접근할 때 추가 select가 발생할 수 있다.

목록 조회도 작성자와 카테고리를 같이 보여줘야 하므로 fetch join을 적용한다.

```java
@Query("SELECT p FROM Post p LEFT JOIN FETCH p.member JOIN FETCH p.category WHERE p.category.code = :categoryCode")
Page<Post> findByCategoryCodeWithMemberAndCategory(@Param("categoryCode") String categoryCode, Pageable pageable);
```

이미지는 목록 조회에서 조인하지 않는다. 목록에는 전체 이미지 배열이 필요하지 않고, 이미지 존재 여부만 필요하다. 그래서 `hasImage`를 사용한다. 이 선택은 읽기 성능을 얻는 대신, 작성/수정 시 `hasImage`를 반드시 같이 갱신해야 한다는 대가가 있다. 그 부분은 `Post.replaceImages()`로 묶어서 처리한다.

### 10) 주요 예외 응답

게시글 도메인에서 주로 내려가는 예외는 다음과 같다.

- `POST_NOT_FOUND (404)`: 존재하지 않는 글, 삭제된 글, 일반 사용자가 볼 수 없는 글에 접근한 경우
- `POST_CATEGORY_NOT_FOUND (404)`: 요청한 `categoryCode`에 해당하는 게시판이 없는 경우
- `ACCESS_DENIED (403)`: 작성자가 아닌 사용자가 수정/삭제를 시도한 경우
- `INVALID_ANON_PASSWORD (403)`: 익명 글 수정/삭제 비밀번호가 틀린 경우
- `INVALID_CREDENTIALS (401)`: 로그인이 필요한 일반 게시글 작성에서 인증 정보가 없는 경우
- `INVALID_INPUT (400)`: 익명 글 작성/추천, 비추천 등에서 필요한 값이 빠진 경우
- `INVALID_PAGE_SIZE (400)`: 허용 범위를 벗어난 `size` 요청
- `INVALID_PAGE_LIMIT (400)`: offset page 제한을 넘긴 요청

### 11) CSRF

게시글 생성, 수정, 삭제 같은 CUD 요청은 CSRF 공격 표적이 되기 쉽다.
Spring Security의 `CookieCsrfTokenRepository.withHttpOnlyFalse()`를 적용했다.
이 방식은 Double Submit Cookie 패턴으로 동작한다. 백엔드가 `XSRF-TOKEN` 쿠키를 발급하면, 프론트엔드가 자원 변경 요청(POST, PUT, DELETE)을 보낼 때 쿠키 값을 읽어 `X-XSRF-TOKEN` HTTP 헤더에 담아서 보낸다. 서버의 `CsrfFilter`는 쿠키의 토큰 값과 헤더의 토큰 값이 일치하는지 비교하여 검증한다.
외부 해킹 사이트는 동일 출처 정책(SOP) 제약으로 인해 사용자의 `XSRF-TOKEN` 쿠키를 자바스크립트로 읽을 수 없어 `X-XSRF-TOKEN` 헤더를 생성하지 못하므로 위조된 요청은 403 Forbidden으로 차단된다.

---

## 7. 댓글(Comment) 도메인 설계 & 기술적 의사결정

댓글은 게시글 상세 화면에서 가장 자주 읽히는 데이터다. 그래서 단순히 `post_id`로 전체 댓글을 가져오는 방식 대신, 루트 댓글과 대댓글을 나누고 초기 응답 크기를 제한하는 구조로 설계했다.

자세한 후보 비교와 실행계획은 [ADR-001 댓글 아키텍처](docs/conception/sprint03/ADR-001-댓글아키텍처.md), [댓글 API 명세](docs/conception/sprint03/comment_api_spec.md), [기술부채 해결 기록](docs/conception/sprint03/기술부채%20해결_4.md)에 정리했다.

### 1) 댓글 도메인 구조

댓글 엔티티는 `Comment` 하나로 둔다. 별도의 대댓글 `Reply` 엔티티를 만들지 않고, 하나의 `comment` 테이블에서 `parent_id`로 루트 댓글과 대댓글을 표현한다.

- 루트 댓글: `parent_id = null`
- 대댓글: `parent_id = 루트 댓글 ID`
- 대댓글의 대댓글: 서버에서 최상위 루트 댓글 ID로 평탄화

무한 계층을 허용하지 않은 이유는 화면과 쿼리 비용 때문이다. 댓글 깊이가 3단계 이상으로 늘어나면 모바일 화면에서 들여쓰기와 접힘 처리가 복잡해지고, DB 조회도 재귀 구조나 별도 계층 테이블을 고민해야 한다.

현재의 프로젝트에서는 댓글과 대댓글 2단계면 대화 흐름을 표현하기에 충분하다고 판단했다.

### 2) 게시글과 댓글의 관계

게시글과 댓글은 `Post 1 : N Comment` 관계. 댓글은 반드시 하나의 게시글에 속하고, 게시글은 여러 댓글을 가질 수 있다.

```text
Post
 └─ Comment(parent_id = null)
     └─ Comment(parent_id = root_comment_id)
```

`post.comment_count`는 매번 댓글 테이블을 `COUNT(*)` 하지 않기 위한 역정규화 필드.

댓글 생성과 삭제 시 같은 트랜잭션에서 증감시켜 목록 화면에서 댓글 수를 빠르게 보여준다.

이 선택은 읽기 성능을 얻는 대신, 댓글 저장/삭제 실패와 카운트 갱신 실패의 경계를 반드시 같은 트랜잭션 안에 묶어야 하는 트레이드오프가 있다.

### 3) 댓글 상태와 유형

댓글 상태는 크게 정상 댓글과 Soft Delete 댓글로 나뉜다.

- 정상 댓글: 목록과 상세 화면에 그대로 노출된다.
- 삭제된 댓글: DB row는 남기고 `is_deleted = true`, `deleted_at`을 기록한다.

작성 유형은 세 가지다.

- 로그인 일반 댓글: 회원 ID를 남기고 닉네임 표시
- 로그인 익명 댓글: 회원 ID는 서버에 남기되 화면에서는 익명 표시
- 비로그인 익명 댓글: 작성 IP와 익명 비밀번호 해시로 삭제 권한을 검증한다.

삭제된 루트 댓글은 활성 대댓글 유무에 따라 다르게 처리한다.

```text
삭제된 루트댓글 + 활성 대댓글 없음 -> 목록에서 숨김
삭제된 루트댓글 + 활성 대댓글 있음 -> 루트 댓글은 "삭제된 댓글입니다."로 표시하고 활성 대댓글은 그대로 표시
```

### 4) 댓글 조회 페이지네이션 방식

댓글 조회는 cursor pagination을 사용한다.

```http
GET /api/v1/posts/{publicId}/comments?cursor={commentId}&size=20
GET /api/v1/comments/{commentId}/replies?cursor={commentId}&size=20
```

게시글 댓글 목록은 루트 댓글 20개를 먼저 조회하고, 각 루트 댓글의 대댓글은 5개까지만 같이 보여준다. 대댓글이 5개를 넘으면 사용자가 더보기를 눌렀을 때 대댓글 전용 API로 20개씩 추가 조회한다.

정렬 기준은 루트 댓글과 대댓글 모두 같다.

```sql
ORDER BY created_at ASC, comment_id ASC
```


### 5) 조회 아키텍처 후보 비교

댓글 조회 구조는 같은 데이터셋과 같은 정책으로 후보 1, 2, 3을 Spike 실험한 뒤 결정했다.

| 후보 | 방식 | 장점 | 단점 및 트레이드오프 | 판단 |
| :--- | :--- | :--- | :--- | :--- |
| 후보 1 | 전체 댓글을 한 번에 조회하고 메모리에서 트리 조립 | 쿼리 1회로 끝나 구현이 단순함 | 댓글 수가 늘수록 응답 크기와 메모리 사용량이 같이 증가함 | 기각 |
| 후보 2 | 루트 댓글 20개 조회 후 해당 루트의 대댓글 전체를 Batch 조회 | 루트 댓글 수를 제한하고 N+1을 피할 수 있음 | 특정 루트에 대댓글이 몰리면 초기 응답이 다시 커짐 | 기각 |
| 후보 3 | 루트 댓글 20개 + 루트별 대댓글 5개 프리뷰 + 대댓글 분리 API | 초기 응답 크기를 제한하고 핫스팟 댓글에도 대응 가능 | 대댓글 전용 API와 부모별 Top-N 쿼리가 필요함 | 채택 |

실측 결과도 후보 3이 가장 안정적이었다.

| 시나리오 | 후보 1 | 후보 2 | 후보 3 |
| :--- | :---: | :---: | :---: |
| 분산 데이터(Post 998) 응답 크기 | 210.44 KB | 39.87 KB | 22.03 KB |
| 핫스팟 데이터(Post 999) 응답 크기 | 205.84 KB | 103.70 KB | 5.55 KB |
| 핫스팟 데이터 읽은 행 수 | 1,000행 | 520행 | 25행 |

후보 3은 API가 하나 늘어나지만 댓글 조회 시 대댓글 500개를 한 번에 읽어오는 상황을 피할 수 있었다.

커뮤니티 서비스에서는 댓글이 많은 글도 빠르게 보여줘야 한다고 생각해서, 초기 응답 크기를 제한하는 방식을 생각했다.

### 6) 선택한 방식의 기술부채

해당 방식을 선택하면서 다음 기술부채가 남았다.

1. 부모별 Top-5 조회를 위한 MySQL 8.0 `ROW_NUMBER() OVER (PARTITION BY parent_id)`.
2. 게시글 댓글 조회 API 외에 대댓글 전용 페이징 API의 별도 관리.
3. `ORDER BY created_at ASC, comment_id ASC` 정렬을 안정적으로 처리하기 위한 복합 인덱스.
4. MySQL 실행계획에서 윈도우 함수 처리로 `Using temporary`, `Using filesort`가 일부 남을 수 있다.


### 7) 기술부채 개선 내용

부모별 Top-5 프리뷰는 MySQL 8.0 윈도우 함수로 구현했다.

```sql
ROW_NUMBER() OVER (
    PARTITION BY c.parent_id
    ORDER BY c.created_at ASC, c.comment_id ASC
) AS rn
```

대댓글 전용 API는 `GET /api/v1/comments/{commentId}/replies`로 분리했고, `size + 1`개를 조회해 `hasNext`를 판단한다.

읽기 성능을 위해 복합 인덱스도 보강했다.

```text
(post_id, parent_id, created_at, comment_id)
(parent_id, is_deleted, created_at, comment_id)
```

두 번째 인덱스에서 `is_deleted`는 `parent_id` 다음에 둔다. 특정 루트의 대댓글 범위를 먼저 좁힌 뒤, 활성 댓글만 필터링하고, 그 안에서 생성 시각과 PK 순서로 읽기 위한 구조다.

```sql
WHERE parent_id = ?
  AND is_deleted = false
ORDER BY created_at ASC, comment_id ASC
```

### 8) 개선 후 결과

| post_id | 데이터셋 | 전체 댓글 | 루트 댓글 | 대댓글 |
| :---: | :--- | :---: | :---: | :---: |
| 998 | 분산 데이터 | 1,000개 | 100개 | 900개 |
| 999 | 핫스팟 데이터 | 1,000개 | 500개 | 500개 |

실행계획에서는 복합 인덱스가 사용되는 것을 확인했는데, `ROW_NUMBER()` 기반 Top-5 쿼리와 삭제 루트 노출 정책이 포함된 쿼리에서는 `Using temporary`, `Using filesort`가 남는다.

목적은 DB 내부 정렬 비용을 완전히 없애는 것이 아니라, 초기 응답 크기와 서버 메모리 사용량을 제한하는 것.


### 9) 테스트 및 검증 결과
개선 후의 테스트 결과

```bash
./gradlew.bat test --tests "*CommentReadTest*"
```

| 항목 | 결과 |
| :--- | :--- |
| 테스트 수 | 10 |
| 실패 | 0 |
| 에러 | 0 |
| 스킵 | 0 |

댓글 테스트는 배포 때마다 GitHub Actions의 백엔드 테스트 단계에서 함께 실행된다.

---

## 8. 프로젝트 구조 (Project Structure)

```
snowthing/
├── backend/                     # Spring Boot 백엔드
│   └── src/main/java/com/ikae/snowthing/
│       ├── domain/              # 도메인별 패키지 (post, comment, chat, carpool, market,
│       │                        #  resortcam, slope, charactertest, notification, admin 등)
│       └── global/              # 보안, 웹소켓, 예외, 공통 설정
├── frontend/                    # Next.js 프론트엔드
│   └── app/                     # 화면 (posts, carpool, market, resort-cam, slopes,
│                                #  character-test, messages, notifications, admin 등)
├── database/
│   ├── production/              # 운영 마이그레이션 SQL (번호 순서대로 적용)
│   └── ddl.sql                  # 마이그레이션을 모두 적용한 전체 스키마
├── docs/
│   ├── conception/              # 기능별 설계 문서 (NNN_기능/)
│   ├── specs/                   # 화면만 바뀌는 스펙
│   ├── project/work.md          # 작업 기록
│   └── study/                   # 학습 문서
├── scripts/                     # 운영 마이그레이션, 배포, 데이터 생성, 점검 스크립트
│   └── slope-data/              # 슬로프 제원과 코스 맵 생성기 (README 참고)
├── compose.prod.yml             # 운영 Docker Compose (backend, frontend, mcp-bot)
└── docker-compose.yml           # 로컬 MySQL, msa 프로필(ElasticMQ, point-service)
```

---

## 9. 실행 및 테스트 (Build & Run)

### 로컬 DB
```bash
docker compose up -d             # 로컬 MySQL 8.0
```

### 포인트 서비스 (MSA 전환, 로컬)
`.env`에 `SNOWTHING_POINT_DB_PASSWORD`를 넣습니다. 새 볼륨이면 MySQL 첫 기동 때 포인트 스키마와 계정이 만들어지고, 이미 있는 볼륨이면 아래 스크립트를 한 번 실행합니다(여러 번 실행해도 안전).
```bash
SNOWTHING_POINT_DB_PASSWORD=로컬비밀번호 scripts/local-point-db.sh   # snowthing_point(+_test), 계정, 마이그레이션
docker compose --profile msa up -d --build   # MySQL + ElasticMQ(127.0.0.1:9324) + point-service(127.0.0.1:8081)
docker compose --profile msa stop elasticmq point-service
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
