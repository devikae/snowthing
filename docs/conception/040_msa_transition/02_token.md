# 세션에서 토큰 인증으로 전환 설계 (T1 초안)

- 작성: 2026-11-30, 기준 커밋 origin/msa-integration (origin/main a543f70과 인증 코드 동일)
- 상위 계획: `00_plan.md` 4단계. 이 문서는 T1 산출물이고, T2에서 "결정이 필요한 항목"에 답을 적어 확정한다.
- 코드는 바꾸지 않았다. 줄 번호는 기준 커밋 기준이다.

## 한눈에 보기

- 조사 항목은 백엔드 36개, 프론트 10개, 배포와 설정 4개, 테스트 3묶음으로 모두 53개다. 그중 43개는 토큰 전환 때 코드를 바꿔야 하고, 10개는 확인만 하거나 그대로 둔다(아래 "세션 사용처 전수 목록").
- 가장 큰 일은 SecurityConfig가 아니라 **세션에 들어 있는 회원 엔티티 스냅샷**이다. 컨트롤러 37개 파일이 `@AuthenticationPrincipal CustomUserDetails`를 받고, 그 안의 `Member` 엔티티를 114번 꺼내 쓴다. 토큰으로 바꾸면 요청마다 이 객체를 다시 만들어야 한다.
- 이미 있는 로그인 유지 쿠키(`SnowthingRememberMeServices` + `persistent_logins`)가 사실상 리프레시 토큰이다. 회전, 동시 요청 유예, 탈취 감지, 해시 저장을 다 갖췄다. 다만 멘토님 요구사항(리프레시 토큰에 DB를 쓰지 않음)에 따라 이 표를 리프레시 저장소로 옮기지 않는다. 규칙(회전, 유예, 탈취 감지)은 결정 3에서 Redis를 고를 때만 그대로 옮길 수 있다.
- 놀란 점 셋
  1. `BotDelegationAuthenticationFilter`는 `snt_`로 시작하지 않는 모든 `Bearer` 헤더를 봇 위임 토큰으로 본다. 사용자 토큰을 Authorization 헤더로 보내면 이 필터가 먼저 가로채 401을 낸다.
  2. 소셜 가입 대기 중인 제공자 프로필(이메일 포함)이 세션 속성에 들어 있다. 세션을 끄면 둘 곳이 없다.
  3. 프론트 서버 컴포넌트가 쿠키 이름(`JSESSIONID`, `SESSION`, `SNOWTHING_REMEMBER_ME`)으로 로그인 여부를 짐작해 404를 낼지 정한다. 쿠키 이름이 바뀌면 문의글과 숨긴 글이 로그인한 사람에게도 404가 된다.
- 제안 요약: 토큰은 httpOnly 쿠키로 보내고 지금의 CSRF 설정을 그대로 둔다. 요청마다 회원 행을 읽어 정지와 권한 변경을 바로 반영한다. 리프레시 토큰은 DB에 두지 않는다(멘토님 요구사항). 완전 무상태 JWT 리프레시와 Redis 두 안 중에서 사용자가 T2에서 고른다(결정 3). 서명은 ES256으로 한다(`00_plan.md` 결정 9, 결정 5).

```mermaid
flowchart LR
  B[브라우저] -->|ACCESS 쿠키 + X-XSRF-TOKEN| F[토큰 필터]
  F -->|ES256 서명, 만료 검사| F
  F -->|public_id로 회원 1행 조회| M[(member)]
  M -->|정지, 권한, auth_revoked_at 확인| C[컨트롤러]
  B -->|만료 401이면 REFRESH 쿠키| R[POST /auth/refresh]
  R -->|A: 서명, 만료, auth_revoked_at만 확인| M
  R -.->|B: 회전, 재사용 감지| P[(Redis)]
  R -->|새 ACCESS, REFRESH 쿠키| B
```

## 지금 인증이 도는 방식

| 단계 | 지금 | 근거 |
|---|---|---|
| 로그인 | `AuthController.login`이 인증 뒤 세션을 만들고 id를 바꾼 다음 SecurityContext를 세션에 저장한다. 세션 타임아웃 60분, 로그인 시각을 세션 속성에 남기고, 회원별 세션 목록에 등록, 로그인 유지 쿠키(30일)를 내려준다 | `domain/auth/controller/AuthController.java:55-99` |
| 요청 인증 | `HttpSessionSecurityContextRepository`가 JSESSIONID로 세션을 찾아 SecurityContext를 복원한다. 세션이 없고 로그인 유지 쿠키가 있으면 자동 로그인으로 새 세션을 만든다 | `global/config/SecurityConfig.java:126-129, 183-202` |
| 쓰기 요청 | `CookieCsrfTokenRepository.withHttpOnlyFalse()`가 `XSRF-TOKEN` 쿠키를 내리고, 프론트가 `/api/v1/csrf`로 받은 값을 `X-XSRF-TOKEN` 헤더로 보낸다 | `SecurityConfig.java:120-124, 167-180`, `frontend/app/lib/csrfFetch.ts` |
| 강제 로그아웃 | `MemberSessionRegistry.invalidateAll`이 회원의 세션을 모두 무효화하고 채팅 연결을 끊고 로그인 유지 토큰을 지운다 | `global/security/MemberSessionRegistry.java:59-80` |
| 채팅 | 핸드셰이크가 HTTP 세션 id를 연결 속성에 담고, Principal은 핸드셰이크 요청의 인증을 그대로 쓴다. 로그아웃한 세션 id는 Caffeine 폐기 목록에 넣어 SEND마다 검사한다 | `global/config/websocket/*` |
| 소셜 로그인 | Spring의 `oauth2Login`을 쓰지 않고 직접 만든 컨트롤러다. state, 연결할 회원 id, 가입 대기 프로필을 세션 속성에 둔다 | `domain/auth/controller/OAuth2AuthController.java` |
| 세션 저장소 | 톰캣 메모리. `spring-session-data-redis` 의존성은 있지만 `SessionAutoConfiguration`을 꺼 두었다 | `backend/build.gradle:57-60`, `application.yml:22-26` |

이미 있는 토큰 방식 두 가지는 세션과 무관하다.

- `ApiTokenAuthenticationFilter`: `Bearer snt_...` 형식의 개인 API 토큰. 허용 경로 네 개만 받고, 이 요청만 CSRF를 건너뛴다. DB에서 해시를 찾는 불투명 토큰이다.
- `BotDelegationTokenService`: 백엔드가 MCP 봇에게 주는 60초짜리 HS256 JWT. 라이브러리 없이 직접 서명과 검증을 짰다(`iss`, `aud`, `exp`, 최대 수명, 범위 검사 포함). `build.gradle`에는 JWT 라이브러리가 없다.

## 세션 사용처 전수 목록

조사 방법: `HttpSession`, `getSession`, `SessionAttribute`, `SecurityContextRepository`, `sessionManagement`, `RememberMe`, `JSESSIONID`, `csrf`, `XSRF`, `changeSessionId`, `invalidate(`, `credentials: "include"`, `cookies()`, `401`을 백엔드 main과 test, 프론트 `app/`, 배포 스크립트, compose, 워크플로에서 전부 찾고, 걸린 파일을 하나씩 읽었다. 캐시 무효화처럼 이름만 겹친 것(`CarpoolService`, `PostService` 등)은 뺐다. 저장소에는 호스트 Nginx 본 설정과 Cloudflare, CloudFront 설정 파일이 없어 그 부분은 확인하지 못했다.

PR 열의 T3~T7은 `00_plan.md`의 티켓이다. "대체 방법"은 아래 결정 항목의 제안안을 전제로 쓴다.

### 백엔드: 보안 설정

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B1 | `global/config/SecurityConfig.java:197-202` | `SessionCreationPolicy.IF_REQUIRED`, 세션 고정 방어 `changeSessionId()` | T3~T6 동안은 그대로 둔다. T7에서 `STATELESS`로 바꾸고 세션 고정 설정을 지운다. 토큰은 로그인마다 새로 발급하므로 고정 공격 대상이 없다 | T7 |
| B2 | `SecurityConfig.java:126-129, 193-196` | `HttpSessionSecurityContextRepository` 빈. 로그인 컨트롤러 두 곳이 이 빈으로 저장한다 | 토큰 필터가 요청마다 SecurityContext를 채운다. T7에서 `RequestAttributeSecurityContextRepository`로 바꾸고 빈 주입처를 지운다 | T3, T7 |
| B3 | `SecurityConfig.java:203-239` | 로그아웃: 세션 목록에서 빼고, 채팅 연결 끊고, 채팅 폐기 목록에 넣고, 세션 무효화, `JSESSIONID` 삭제, 로그인 유지 쿠키 삭제(rememberMe 로그아웃 처리기) | 리프레시 토큰 묶음(family) 삭제, ACCESS와 REFRESH 쿠키 삭제, 그 family로 붙은 채팅 연결 끊기. 세션 처리는 T7까지 함께 둔다 | T4, T6, T7 |
| B4 | `SecurityConfig.java:183-192` | `rememberMe` 설정과 `RememberMeSessionRegistrationFilter` 등록 | 리프레시 엔드포인트가 대신한다. T7에서 설정과 필터를 지운다 | T4, T7 |
| B5 | `SecurityConfig.java:120-124, 167-180` | CSRF: `CookieCsrfTokenRepository.withHttpOnlyFalse()`, Secure는 설정값, `/ws-chat/**`과 API 토큰 요청만 제외 | 쿠키 전달을 고르면 그대로 둔다. 이 저장소는 세션이 아니라 쿠키에 토큰을 두는 이중 제출 방식이라 세션을 꺼도 동작한다. 헤더 전달을 고르면 사용자 토큰 요청도 제외 목록에 넣는다 | T3 |
| B6 | `SecurityConfig.java:107-118` | CORS `allowCredentials(true)`, 출처 목록 고정 | 쿠키 전달이면 그대로. 헤더 전달이면 credentials가 리프레시 요청에만 필요하다 | 변경 없음 |
| B7 | `SecurityConfig.java:240-251` | 인증 실패는 모두 `LOGIN_REQUIRED`(401) 한 가지 | 만료(`TOKEN_EXPIRED`)와 무효(`LOGIN_REQUIRED`)를 코드로 나눈다. 프론트는 만료일 때만 재발급을 시도한다 | T3 |
| B8 | `SecurityConfig.java:161-165`, `global/security/BotDelegationAuthenticationFilter.java` | 봇 위임 필터가 `snt_`가 아닌 모든 `Bearer` 헤더를 위임 토큰으로 검증하고 실패하면 401로 끝낸다 | 쿠키 전달이면 충돌 없음. 헤더 전달이면 사용자 토큰과 위임 토큰을 구분할 표시(`aud` 또는 접두사)를 먼저 넣어야 한다 | T3 |
| B9 | `application.yml:230-237`, 운영 프로필 `360-364` | `server.servlet.session.timeout: 60m`, 세션 쿠키 HttpOnly, SameSite=Lax, 운영 Secure | T3에서 토큰 쿠키 설정(이름, 경로, 수명, SameSite, Secure)을 새로 둔다. T7에서 세션 설정을 지운다 | T3, T7 |
| B10 | `application.yml:22-26`, `build.gradle:57-60` | `RedisAutoConfiguration`, `SessionAutoConfiguration` 제외. `spring-session-data-redis`, `spring-boot-starter-data-redis` 의존성 | T7에서 `spring-session-data-redis`를 지운다. Redis 의존성은 리프레시 저장소 결정에 따라 남기거나 지운다 | T7 |
| B11 | `application.yml:38-40`, `SnowthingRememberMeServices.java:98-107` | 로그인 유지 키가 비면 이메일 인증 비밀값에 접두사를 붙여 쓴다 | 토큰 서명 키는 새 비밀값으로 따로 둔다. 다른 용도의 비밀값을 재사용하면 한쪽이 새면 둘 다 위험하다. 운영 환경변수는 `prod.env`와 `compose.prod.yml` environment 목록, `scripts/lib/prod-secrets.sh`에 함께 넣는다 | T3 |

### 백엔드: 로그인, 자동 로그인, 강제 로그아웃

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B12 | `domain/auth/controller/AuthController.java:55-99` | 세션 생성, `changeSessionId`, 컨텍스트 저장, 타임아웃 60분(42행 상수), 로그인 시각 기록, 세션 목록 등록, 등록 뒤 정지 재확인, 로그인 유지 쿠키 발급 | T3에서 세션 처리 뒤에 ACCESS 쿠키를 함께 발급한다. T4에서 로그인 유지 쿠키 자리에 REFRESH 쿠키를 발급한다. T7에서 세션 부분을 지운다. 등록 뒤 정지 재확인은 요청마다 회원을 읽으면 필요 없어진다 | T3, T4, T7 |
| B13 | `global/security/SnowthingRememberMeServices.java` 전체 | 30일 로그인 유지. series(기기)와 token, 자동 로그인마다 회전(156-166행), 바로 전 token 60초 유예(58-59, 190-195행), 유예 밖의 옛 token이면 탈취로 보고 회원 전체 무효화(167-173행), 관리자는 로그인 유지 금지(117-122, 176-180행), 매일 04:40 만료 행 삭제(222-233행) | 리프레시 토큰 서비스로 옮긴다. 규칙은 그대로 가져간다. series가 family id, token이 리프레시 토큰 원문이다. T7에서 클래스를 지운다 | T4, T7 |
| B14 | `global/security/RememberMeTokenRepository.java`, `database/production/056_migration_persistent_logins.sql` | `persistent_logins` 표. series PK, 회원 공개 ID, token 해시, 이전 해시, 마지막 사용 시각. 조건부 UPDATE로 동시 회전을 한 요청만 성공시킨다(66-78행) | 리프레시 저장소로 쓰지 않는다(DB 금지). T7에서 로그인 유지와 함께 지우고, 표는 몇 주 뒤 별도 마이그레이션으로 삭제한다. 결정 항목 3 참고 | T4, T7 |
| B15 | `global/security/RememberMeSessionRegistrationFilter.java:44-59` | 자동 로그인으로 만든 새 세션을 회원별 목록에 올리고, 등록 뒤 정지를 다시 확인 | 필요 없어진다. T7에서 삭제 | T7 |
| B16 | `global/security/MemberSessionRegistry.java` 전체 | `HttpSessionListener`. 회원별 세션 집합을 JVM 메모리에 두고 `invalidateAll`로 세션 무효화, 채팅 끊기, 로그인 유지 토큰 삭제 | `MemberAuthRevoker`(가칭) 하나로 바꾼다: 회원의 `auth_revoked_at`을 지금 시각으로 올리고, 리프레시 family를 모두 지우고, 채팅 연결을 회원 기준으로 끊는다. T4부터 T7까지는 세션 무효화도 함께 부른다 | T4, T7 |
| B17 | `domain/member/controller/MemberController.java:104-112` | 비밀번호 변경 뒤 `invalidateAll` | B16의 대체 수단 호출. 현재 기기까지 끊기는 동작은 지금과 같다 | T4 |
| B18 | `MemberController.java:115-124` | 탈퇴 뒤 `invalidateAll`, 채팅 최근 기록에서 제거 | 같음. 탈퇴 회원은 요청마다 회원을 읽을 때 상태로도 막힌다 | T4 |
| B19 | `domain/email/controller/EmailVerificationController.java:71-77` | 비밀번호 재설정 뒤 `invalidateAll` | 같음 | T4 |
| B20 | `domain/member/service/AdminMemberService.java:75-86` | 관리자 정지: `invalidateAll` + `chatConnectionRegistry.disconnectMember` | 같음. 정지는 요청마다 읽는 회원 상태로 다음 요청부터 막힌다 | T4 |
| B21 | `AdminMemberService.java:114-135` | 관리자 지정과 해제 뒤 세션을 끊어 세션에 남은 권한을 없앤다(세션의 권한은 로그인 때 고정) | 권한을 토큰 클레임에서 읽지 않고 요청마다 읽은 회원 행에서 읽으면 다음 요청부터 바뀐다. 토큰도 함께 무효화해 관리자 해제가 확실히 끝나게 한다 | T3, T4 |
| B22 | `domain/auth/service/AuthService.java:33-45` | `ensureStillActive`: 세션 등록과 정지 사이의 경쟁을 막는 재확인 | 요청마다 회원 상태를 읽으면 경쟁 구간이 없다. T7에서 호출처와 함께 정리 | T7 |
| B23 | `global/security/CustomUserDetails.java:17-45` | `Member` JPA 엔티티를 통째로 들고 세션에 직렬화된다. 로그인 때의 스냅샷이라 닉네임, 권한, 상태가 갱신되지 않는다 | 토큰 필터가 `sub`(공개 ID)로 회원을 읽어 `CustomUserDetails`를 새로 만든다. `BotDelegationAuthenticationFilter`가 이미 같은 방식이다 | T3 |
| B24 | `@AuthenticationPrincipal CustomUserDetails`를 받는 37개 파일, `.getMember()` 114회(`getId` 45회 등), `getUsername()`(이메일) 40회 | 컨트롤러와 서비스가 세션 스냅샷의 엔티티를 직접 쓴다 | B23을 택하면 코드 변경이 없다. 클레임만으로 주체를 만들면 114곳을 고쳐야 하고 이메일을 토큰에 넣어야 한다 | 변경 없음(B23 전제) |
| B25 | `domain/post/service/InquiryAccess.java:40-44` 외 10곳 | `isSessionUser`: 봇 위임과 API 토큰이 아닌 주체를 "세션 사용자"로 본다 | 토큰 필터가 만든 주체는 일반 `CustomUserDetails`여야 한다. 이름은 T7에서 `isMemberUser` 등으로 바꿀 수 있다 | T3 |
| B26 | `domain/admin/log/AdminActionLogger.java:45`, `domain/market/service/MarketListingService.java:468-469` | SecurityContext에서 주체와 권한을 읽는다 | 필터가 컨텍스트를 채우므로 변경 없음. 회귀 테스트 대상 | 변경 없음 |
| B27 | `global/security/CsrfController.java` | `GET /api/v1/csrf`로 CSRF 토큰 값 반환 | 쿠키 전달이면 그대로 | 변경 없음 |

### 백엔드: 재인증과 소셜 로그인

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B28 | `global/security/RecentAuthentication.java` | 세션 속성 `SNOWTHING_AUTHENTICATED_AT`에 로그인 시각 기록과 확인 | 액세스 토큰의 `auth_time` 클레임. 리프레시로 재발급해도 `auth_time`은 처음 로그인 시각을 이어받는다 | T3(발급), T6(사용) |
| B29 | `domain/auth/service/SocialLinkReauthService.java:38-57` | 소셜 전용 회원이 계정을 연결할 때 최근 10분 로그인인지 세션으로 확인 | `HttpSession` 인자를 `Instant authTime`으로 바꾼다 | T6 |
| B30 | `OAuth2AuthController.java:91-118` | 로그인 시작: state, returnUrl, 만료(10분)를 세션 속성 `SNOWTHING_OAUTH2_AUTH_STATE`에 최대 5개 보관 | 서명한 단기 쿠키(`OAUTH_STATE`, HttpOnly, Secure, SameSite=Lax, Path=`/api/v1/auth/oauth2`, 10분)에 대기 목록을 담는다. 결정 항목 10 | T6 |
| B31 | `OAuth2AuthController.java:127-155` | 계정 연결 시작: 세션 인증에서 회원 id를 꺼내 state와 함께 세션에 둔다 | 같은 state 쿠키에 `linkMemberId`를 담는다. 서명이 있어 바꿔치기할 수 없다 | T6 |
| B32 | `OAuth2AuthController.java:157-200, 292-324` | 콜백: 세션의 state 목록에서 상수 시간 비교로 찾아 한 번만 소비 | 쿠키의 목록에서 찾고, 남은 목록으로 쿠키를 다시 쓴다 | T6 |
| B33 | `OAuth2AuthController.java:202-240` | 연결 콜백: 지금 세션의 회원과 `linkMemberId`가 같은지 확인. 제공자에서 돌아오는 최상위 GET이라 세션 쿠키가 SameSite=Lax로 실린다 | ACCESS 쿠키도 SameSite=Lax여야 이 확인이 된다. Strict로 하면 연결이 항상 실패한다. 콜백 시점에 ACCESS가 만료됐으면 REFRESH로 재발급할 수 없으므로(경로가 다름) 15분 안에 끝나지 않은 연결은 실패로 안내한다 | T6 |
| B34 | `OAuth2AuthController.java:181-189, 253-284` | 신규 소셜 가입 대기: 제공자 프로필(이메일 포함)을 세션 속성 `SNOWTHING_OAUTH2_PENDING_SIGNUP`에 10분 보관, `/signup/pending`과 `/signup`이 읽는다 | 결정 항목 10. 제안은 암호화 쿠키(AES-GCM)이고 대안은 임시 표 | T6 |
| B35 | `OAuth2AuthController.java:362-388` | 소셜 로그인 성공: 세션 생성, id 변경, 컨텍스트 저장, 60분, 로그인 시각, 목록 등록, 재확인, 로그인 유지 쿠키 | B12와 같은 토큰 발급 함수를 부른다 | T3, T4, T7 |

### 백엔드: 채팅

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B36 | `global/config/websocket/ChatHandshakeInterceptor.java:20-46`, `WebSocketConfig.java:44-55`, `ChatConnectionRegistry.java:25, 46-52, 67-83, 119-126`, `ChatSessionRevocationRegistry.java`, `domain/chat/controller/ChatController.java:51-69`, `domain/chat/bot/BotMentionService.java:110` | `HttpSessionHandshakeInterceptor`를 상속해 HTTP 세션 id를 연결 속성에 담는다. 로그아웃하면 그 id로 연결을 찾아 끊고, Caffeine 폐기 목록(31일)에 넣어 SEND마다 확인한다. Principal은 핸드셰이크 요청의 인증 그대로이고, 봇 위임 토큰도 이 Principal로 발급한다 | 핸드셰이크 요청에도 토큰 필터가 돌아 Principal이 생긴다(쿠키 전달 전제). 연결 속성에 HTTP 세션 id 대신 토큰의 `sid`(리프레시 family id)를 담는다. 로그아웃은 family 기준으로, 강제 로그아웃은 이미 있는 `disconnectMember`로 끊는다. 폐기 목록 키도 `sid`로 바꾼다. 결정 항목 9 | T6 |

### 프론트

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| F1 | `frontend/app/lib/csrfFetch.ts` (54개 파일, 111회 호출) | 쓰기 요청에 `X-XSRF-TOKEN`, `credentials: "include"`, CSRF 거절(403 `AUTH_002`)이면 토큰을 새로 받아 한 번 재시도 | 같은 자리에 "401 `TOKEN_EXPIRED`이면 재발급 한 번, 성공하면 원 요청 한 번 재시도"를 넣는다. 동시에 여러 요청이 만료되면 재발급은 하나만 보낸다(single-flight) | T5 |
| F2 | `frontend/app/lib/http.ts:110-115` `getJson`, 그리고 직접 `fetch(..., { credentials: "include" })`를 부르는 52개 파일 86곳 | 읽기 요청이 공통 함수를 거치지 않고 흩어져 있다 | 읽기도 F1과 같은 공통 함수(가칭 `apiFetch`)를 지나게 바꾼다. 안 바꾸면 그 화면은 15분마다 로그아웃된 것처럼 보인다. 가장 손이 많이 가는 항목 | T5 |
| F3 | 401 분기 약 25곳(`admin/AdminGate.tsx:67`, `messages/page.tsx:28`, `profile/page.tsx:65`, `posts/[publicId]/PostDetailClient.tsx:465`, `market/*`, `carpool/new/page.tsx:563`, `components/NotificationBell.tsx:48` 등) | 401이면 로그인 화면으로 보내거나 안내 문구 | 공통 함수가 재발급을 마친 뒤에도 401이면 지금처럼 동작한다. 화면 코드는 그대로 둘 수 있다 | T5 |
| F4 | `frontend/app/lib/viewer.ts:16-33` | `/members/me` 결과를 60초 공유. 401, 403은 비로그인으로 기억 | 공통 함수를 쓰게 바꾼다. 로그인, 로그아웃, 재발급 실패 때 캐시를 비운다 | T5 |
| F5 | `frontend/app/lib/sessionCookie.server.ts`, 호출처 `posts/[publicId]/page.tsx:43`, `market/[publicId]/page.tsx:56`, `carpool/[publicId]/page.tsx:47` | 서버 컴포넌트가 쿠키 이름 `JSESSIONID`, `SESSION`, `SNOWTHING_REMEMBER_ME`가 있으면 404로 끊지 않고 브라우저 조회에 넘긴다 | 새 쿠키 이름(ACCESS, REFRESH)을 목록에 더한다. REFRESH 쿠키 Path를 `/api/v1/auth`로 좁히면 Next 서버에는 안 오므로 ACCESS만 보이고, ACCESS가 만료되면 404가 난다. 그래서 로그인 여부를 알리는 값 없는 표시 쿠키(`SNOWTHING_LOGGED_IN`, Path=/)를 따로 두는 안을 제안한다 | T5 |
| F6 | `frontend/app/lib/publicApi.ts:1-33` | 서버 컴포넌트는 방문자 쿠키를 백엔드로 넘기지 않는다(공개 데이터만) | 변경 없음. 토큰을 서버 컴포넌트로 넘기지 않는 원칙을 유지한다 | 변경 없음 |
| F7 | `frontend/app/components/LiveChatSection.tsx:195, 206-321` | STOMP `brokerURL`로 `wss://.../ws-chat` 직접 연결, 핸드셰이크에 쿠키가 실린다. 끊기면 지수 백오프로 재연결 | 쿠키 전달이면 거의 그대로. 재연결 직전에 ACCESS가 만료됐을 수 있으므로 재연결 전 재발급을 한 번 시도한다(비회원으로 붙는 것을 막는다) | T6 |
| F8 | `frontend/app/components/SiteChrome.tsx:219` | 로그아웃 `POST /api/v1/auth/logout` | 그대로 부르고, 응답 뒤 viewer 캐시와 표시 쿠키를 비운다 | T5 |
| F9 | `frontend/app/login/page.tsx:117`, `signup/social/page.tsx:22, 33`, `components/SocialAccountsSection.tsx:74` | 소셜 로그인 시작(최상위 이동), 가입 대기 조회와 완료, 계정 연결 시작 | 주소는 그대로. 가입 대기 조회는 B34의 저장 방식에 맞춘다 | T6 |
| F10 | `frontend/app/lib/api.ts:1` `API_BASE_URL` | 빌드 인자 `NEXT_PUBLIC_API_BASE_URL`(운영은 저장소 변수, `deploy-frontend.yml:89-112`) | 운영 값이 화면과 같은 출처(`https://snowthing.org`)라는 전제에서 SameSite=Lax 쿠키가 동작한다. 저장소 변수 값은 확인하지 못했다. 소셜 콜백 주소가 `https://snowthing.org/api/...`(`application.yml:349-353`)라서 같은 출처일 가능성이 높다 | 확인만 |

### 배포와 설정

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| I1 | `scripts/deploy-ecr-service.sh:360-366` `configure_nginx_websocket_proxy` | Nginx `/ws-chat` 블록을 넣는다. 쿠키는 기본으로 통과 | 쿠키 전달이면 변경 없음. 토큰을 쿼리로 보내면 Nginx 접근 로그에 토큰이 남는다(결정 항목 9) | 변경 없음 |
| I2 | 호스트 Nginx 본 설정, Cloudflare, CloudFront | 저장소에 없음. ADR-101 기준 Cloudflare가 앞에 있고 Nginx가 `/api`를 8080으로 넘긴다 | 확인할 것: Cloudflare 캐시 규칙이 `/api/*`를 캐시하지 않는지, `Set-Cookie`가 있는 응답을 캐시하지 않는지. Spring Security 기본 `Cache-Control: no-cache, no-store`는 그대로 남는다 | T3 전 확인 |
| I3 | `compose.prod.yml` backend environment, `scripts/lib/prod-secrets.sh` | 운영 비밀값 목록 | 토큰 서명 키(`SNOWTHING_AUTH_TOKEN_SECRET` 가칭)를 둘 다에 넣는다. `prod.env`만 바꾸면 컨테이너에 전달되지 않는다 | T3 |
| I4 | `application.yml:84-90`, `compose.prod.yml:63-67` | 봇 위임 비밀값과 TTL | 변경 없음. 사용자 토큰 키와 섞지 않는다 | 변경 없음 |

### 테스트

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| X1 | `MockHttpSession`, `getSession`, `JSESSIONID`, 로그인 유지 쿠키를 쓰는 20개 파일(`RememberMeIntegrationTest`, `AuthControllerTest`, `OAuth2AuthControllerTest`, `SocialLinkReauthServiceTest`, `WebSocketChatIntegrationTest`, `ChatLoadTest`, `MemberSessionRegistryTest`, `AdminMemberIntegrationTest`, `MemberWithdrawalIntegrationTest`, `SecurityAuthFailureTest`, 관리자와 검열 통합 테스트 등) | 실제 로그인으로 세션을 받아 다음 요청에 싣는다 | T3에서 로그인 응답의 ACCESS 쿠키를 싣는 테스트 도우미를 만들고, T7에서 세션 기반 테스트를 옮긴다 | T3, T7 |
| X2 | `csrf()`를 쓰는 45개 파일 | MockMvc CSRF 후처리기 | 쿠키 전달이면 그대로 | 변경 없음 |
| X3 | `user()`, `@WithMockUser`, `authentication()`을 쓰는 47개 파일 | SecurityContext를 직접 넣는다 | 필터를 거치지 않으므로 그대로 동작한다. 대신 토큰 필터 자체는 이 방식으로 검증되지 않으니 T3 보안 테스트를 따로 둔다 | 변경 없음 |

### 세지 않은 것

- MCP 봇: 봇 컨테이너는 사용자 세션을 보지 않는다. 백엔드가 채팅 Principal로 위임 토큰을 발급하고(`BotMentionService.java:110`), 봇은 그 토큰으로 읽기 API를 부른다. 채팅 Principal이 토큰에서 오게 되는 B36만 영향이 있다.
- 비회원 기능(캐릭터 테스트 `X-Character-Token`, 조회수 `viewed_posts` 쿠키, 방금 쓴 글 쿠키, 비회원 채팅 IP 닉네임): 세션과 무관하다.

## 결정이 필요한 항목

| 번호 | 항목 | 제안 |
|---|---|---|
| 1 | 토큰 전달 | httpOnly 쿠키, 지금 CSRF 유지 |
| 2 | 요청마다 주체를 만드는 방법 | 회원 행을 PK 조회로 매 요청 읽기 |
| 3 | 리프레시 토큰 저장 | DB 제외. 완전 무상태 JWT 또는 Redis 중 사용자 결정 |
| 4 | 강제 로그아웃과 정지 | `member.auth_revoked_at` + 상태 확인 + family 삭제 |
| 5 | 서명 방식과 구현 | ES256, `kid` 포함, 라이브러리 사용 (계획서 결정 9) |
| 6 | 만료 시간 | 액세스 15분, 리프레시 30일 슬라이딩, 관리자 리프레시 없음 |
| 7 | 회전과 재사용 감지 | 지금 로그인 유지 규칙 그대로(60초 유예) |
| 8 | 재인증 | `auth_time` 클레임 |
| 9 | 채팅 핸드셰이크 인증 | 핸드셰이크 쿠키 + Origin 검사 |
| 10 | 소셜 로그인 콜백 | state는 서명 쿠키, 가입 대기 프로필은 암호화 쿠키 |
| 11 | 토큰을 쓰는 이유 | 아래 별도 절 |

### 1. 토큰 전달: 쿠키 또는 Authorization 헤더

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. httpOnly 쿠키 (ACCESS Path=/, REFRESH Path=`/api/v1/auth/refresh`, Secure, SameSite=Lax) | 자바스크립트가 토큰을 읽을 수 없어 XSS로 토큰이 새지 않는다. 프론트의 `credentials: "include"` 요청이 그대로 동작한다. WebSocket 핸드셰이크에 자동으로 실린다. 봇 위임 필터와 충돌하지 않는다(B8) | 쿠키는 브라우저가 자동으로 실으므로 CSRF 방어를 유지해야 한다. 지금의 `CookieCsrfTokenRepository` 설정을 그대로 쓰면 된다. 다른 도메인의 클라이언트(앱, 외부 서비스)가 쓰기 불편하다 |
| B. Authorization 헤더 (액세스는 자바스크립트 메모리, 리프레시만 httpOnly 쿠키) | 브라우저가 자동으로 싣지 않아 CSRF가 사라진다(리프레시 엔드포인트만 예외로 막으면 된다). 앱이나 다른 서비스가 같은 방식으로 쓴다 | XSS가 나면 메모리의 토큰을 읽어 갈 수 있다. 새로고침마다 리프레시로 액세스를 다시 받아야 한다. 프론트 86곳 이상의 요청에 헤더를 붙여야 한다. 브라우저 WebSocket API는 헤더를 못 붙여 채팅 인증을 다시 설계해야 한다. 봇 위임 필터의 Bearer 처리 순서를 바꿔야 한다 |
| C. localStorage + 헤더 | 구현이 가장 쉽다 | XSS 한 번에 장기 토큰까지 털린다. 고려하지 않는다 |

제안: A. 이 서비스는 브라우저 한 종류만 클라이언트이고 화면과 API가 같은 출처다. CSRF 방어는 이미 돌고 있으므로 A가 바꾸는 양과 새 위험이 가장 작다. SameSite는 Strict가 아니라 Lax여야 한다. 소셜 계정 연결 콜백(B33)이 제공자에서 돌아오는 최상위 GET이라 Strict면 쿠키가 실리지 않는다. Lax는 다른 사이트에서 오는 POST에 쿠키를 싣지 않으므로 CSRF 토큰과 함께 두 겹이 된다.

### 2. 요청마다 주체를 만드는 방법

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. 토큰의 `sub`(공개 ID)로 회원을 매 요청 읽는다 | 컨트롤러 37개 파일과 `getMember()` 114곳을 고치지 않는다. 정지, 탈퇴, 권한 변경, 닉네임이 다음 요청부터 반영된다. 강제 로그아웃 확인(`auth_revoked_at`)을 같은 행에서 한다. 이메일을 토큰에 넣지 않는다 | 인증된 요청마다 유니크 인덱스 조회 한 번이 는다. 지금은 세션 스냅샷이라 0번이다. 메인 백엔드는 "완전 무상태"라고 말할 수 없다 |
| B. 클레임만으로 주체를 만든다(DB 조회 없음) | 요청당 DB 조회가 없다. 다른 서비스도 같은 토큰으로 주체를 만든다 | 114곳을 엔티티 대신 id로 바꾸는 큰 리팩터링. 정지와 권한 변경이 액세스 만료(15분)까지 반영되지 않는다. 막으려면 결정 3의 저장소를 매 요청 조회해야 해 결국 조회가 생긴다 |

제안: A. 이미 봇 위임 필터가 같은 방식이다. 조회 비용은 T3 배포 뒤 Pinpoint로 요청당 시간을 비교해 기록한다. 회원 조회를 요청 범위 캐시로 한 번만 하게 해 같은 요청 안의 서비스 계층 조회와 겹치지 않게 한다.

### 3. 리프레시 토큰 저장

멘토님 요구사항은 "리프레시랑 액세스 토큰, 데이터베이스 쓰지 말게"다. 그래서 첫 초안의 제안(`persistent_logins`를 리프레시 저장소로 확장)은 버린다. 남는 선택지는 둘이고, 결정은 사용자가 T2에서 한다.

| 선택지 | 기능 | 비용과 메모리 | 위험 |
|---|---|---|---|
| A. 완전 무상태 JWT 리프레시 (저장 없음) | 리프레시도 ES256 서명 토큰이다. 재발급 때 서명, 만료, 회원 상태, `auth_revoked_at`만 본다. 회전(새 리프레시 발급)은 되지만 옛 리프레시를 무효로 만들 수 없다. 재사용 감지 불가. 기기 하나만 로그아웃 불가(그 브라우저 쿠키 삭제뿐) | 0 | 리프레시가 털리면 만료까지 쓸 수 있다. 막는 수단은 회원 전체 무효화(`auth_revoked_at` 갱신)뿐이다 |
| B-1. Redis on ElastiCache | 리프레시 family와 토큰 해시를 TTL과 함께 둔다. 회전, 60초 유예, 재사용 감지, 기기별 로그아웃, 회원 전체 무효화. 지금 로그인 유지 규칙을 그대로 옮긴다 | 가장 작은 노드 `cache.t4g.micro`(0.5GiB)가 시간당 약 0.016달러, 한 달 약 11.7달러다. 이 값은 지역 표시가 없는 공개 집계 페이지 기준이고(2026-11-30 조회, instances.vantage.sh, upstash.com 요금 글) 서울 리전 요금은 AWS 요금 페이지에서 확인하지 못했다. ADR-101은 "월 15달러 이상"으로 적었다. 복제본을 두면 두 배다 | 새 인프라, 보안 그룹, 비밀번호 관리. 노드 하나는 장애 시 모두 다시 로그인 |
| B-2. Redis를 같은 EC2에 | B-1과 같다 | 비용 0. maxmemory 64MB 정도면 토큰 저장에 충분하다. ADR-101은 2GB 서버의 OOM 위험으로 이 안을 버렸는데, 메인 EC2를 4GB로 올리고 Pinpoint를 걷어 내기로 해서(`00_plan.md` 결정 6) 그 우려는 줄었다. 그래도 컨테이너가 하나 는다 | 재시작 때 영속화 설정이 없으면 모두 다시 로그인. 메모리 제한을 꼭 건다 |

각 안의 대가

- 강제 로그아웃(비밀번호 변경, 재설정, "모든 기기 로그아웃"): A는 `member.auth_revoked_at`보다 먼저 발급된 액세스와 리프레시를 모두 거절한다. 결정 2-A로 액세스 검증 때 회원 행을 이미 읽으므로 조회가 늘지 않는다. 이 값은 회원 상태 한 열이지 리프레시 저장소가 아니다. B는 같은 처리에 family 삭제가 더해진다.
- 관리자 정지와 탈퇴: 두 안 모두 매 요청 회원 상태 확인으로 다음 요청부터 막힌다. 재발급도 회원 상태를 보고 거절한다.
- 기기 하나만 로그아웃, 리프레시 탈취 감지: A는 불가, B는 가능. A를 고르면 리프레시 수명을 짧게(예: 14일, 절대 상한 없이 슬라이딩하지 않음) 두고, 로그아웃 화면에 "모든 기기 로그아웃"을 둔다.
- 비용과 메모리: A는 0. B-1은 월 요금, B-2는 메모리와 컨테이너 하나.
- 장애: A는 저장소가 없어 저장소 장애도 없다. B는 Redis가 사라지면 모두 다시 로그인한다.
- 설명: A는 "서버가 토큰을 기억하지 않는다"가 그대로 성립한다. B는 멘토님이 피하라고 한 "세션용 Redis"와 무엇이 다른지(세션 전체가 아니라 리프레시 family만, 요청마다가 아니라 재발급 때만) 설명해야 한다.

제안 없이 사용자 결정으로 둔다. 판단 기준: 기기별 로그아웃과 탈취 감지가 이 서비스에 꼭 필요한가(필요하면 B), 운영할 것을 늘리지 않는 것이 더 중요한가(그러면 A).

- B를 고르면 Redis 의존성은 그대로 쓰고 `RedisAutoConfiguration` 제외만 푼다. ADR-101의 Redis 전환(채팅 브로커)과 같은 노드를 나눠 쓸 수 있다.

### 4. 강제 로그아웃과 정지

지금 `invalidateAll`을 부르는 곳은 비밀번호 변경, 비밀번호 재설정, 탈퇴, 관리자 정지, 관리자 지정과 해제, 로그인 직후 정지 재확인(이메일 로그인, 소셜 로그인, 자동 로그인 세 곳), 로그인 유지 쿠키 탈취 감지의 아홉 곳이다(B12, B13, B15, B17~B21, B35). 각 선택지에서 어떻게 되는지 정리한다.

| 상황 | 3-A 무상태 JWT | 3-B Redis (B-1, B-2) |
|---|---|---|
| 관리자 정지, 탈퇴 | 매 요청 회원 상태 확인으로 다음 요청부터 막힘(결정 2-A 전제). 재발급도 회원 상태로 거절. 2-B면 최대 15분 | 같음 + family 삭제 |
| 비밀번호 변경, 재설정 | `auth_revoked_at` 갱신. 이보다 앞선 `iat`의 액세스와 리프레시 모두 거절 | 같음 + family 삭제 |
| 권한 해제 | 매 요청 회원 권한을 읽어 바로 반영 | 같음 |
| 기기 하나만 로그아웃 | 브라우저 쿠키만 지운다. 털린 토큰은 만료까지 유효 | 그 family 삭제. 액세스는 최대 15분 유효 |
| 리프레시 탈취 감지 | 불가 | 옛 token이 오면 회원 전체 무효화 |

필요한 스키마: `member.auth_revoked_at DATETIME(6) NULL` 한 열. 토큰의 `iat`가 이 값보다 앞서면 거절한다. 매 요청 읽는 회원 행에 있으므로 조회가 늘지 않는다. 마이그레이션 번호는 T 티켓이 main으로 갈 때 비어 있는 다음 번호를 쓴다(071은 `point_outbox`에 배정됨).

기기 하나 로그아웃 뒤 남는 15분: 액세스 토큰에 `sid`(family id)를 넣고 매 요청 family 존재를 확인하면 없앨 수 있지만, 요청마다 조회가 하나 더 는다. 로그아웃한 브라우저에서는 쿠키가 지워지므로 남는 위험은 "로그아웃 전에 이미 토큰을 훔친 경우"뿐이다. 제안은 받아들이고 문서에 남기는 것이다. 공용 PC 같은 걱정이 크면 "모든 기기 로그아웃" 버튼을 두어 `auth_revoked_at`을 올리게 한다.

### 5. 서명 방식과 구현

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. HS256 대칭키 | 키 하나, 구현과 운영이 단순하다. 봇 위임 토큰과 같은 방식이라 설명이 이어진다 | 검증하는 쪽도 같은 키로 서명할 수 있다. 검증 서비스가 늘면 키를 나눠 가져야 하고 한 곳만 털려도 위조가 된다 |
| B. RS256 또는 ES256 비대칭키 | 다른 서비스는 공개키만 가진다. 털려도 위조가 안 된다. JWKS로 키 교체를 알릴 수 있다 | 개인키 보관과 교체 절차가 필요하다. ES256이 토큰과 연산 모두 가볍다 |

구현 방법

| 선택지 | 장점 | 단점 |
|---|---|---|
| a. `spring-boot-starter-oauth2-resource-server`(Nimbus) 도입 | `alg` 고정, `exp`, `nbf`, `iss`, `aud` 검증과 키 교체가 검증된 코드로 된다. `alg: none`, 알고리즘 혼동 공격을 기본으로 막는다 | 새 의존성. 쿠키에서 토큰을 꺼내는 `BearerTokenResolver`를 직접 둬야 한다 |
| b. `BotDelegationTokenService`처럼 직접 구현 | 의존성 없음. 이미 운영에서 돈다 | 사용자 인증 전체를 직접 짠 암호 코드에 맡긴다. 검토 부담이 크다 |

제안: B(ES256) + a. 첫 초안은 HS256으로 시작하자고 했지만, 계획서(`00_plan.md` 결정 9)에서 ES256으로 바꿨다. 포인트 서비스가 사용자 토큰을 공개키로 직접 검증하는 단계까지 가야 토큰 전환과 MSA가 이어지기 때문이다(결정 11). 비밀키는 백엔드에만 두고(Parameter Store), 포인트 서비스에는 공개키만 준다. 헤더에 `kid`를 넣어 키 교체 길을 열어 둔다. Nimbus는 ES256 서명과 검증을 지원하므로 구현 방법 a는 그대로다. 대가: 개인키 생성, 보관, 교체 절차가 생긴다. 클레임은 `iss`, `aud`, `sub`(공개 ID), `iat`, `exp`, `jti`, `sid`, `auth_time`만 둔다. 이메일, 권한, 닉네임은 넣지 않는다(결정 2-A라 필요 없고, Payload는 암호화가 아니다).

### 6. 만료 시간

| 토큰 | 제안 | 근거 |
|---|---|---|
| 액세스 | 15분 | 짧을수록 탈취 피해가 작지만 재발급 요청이 는다. 지금 세션 유휴 만료(60분)보다 짧게 둔다 |
| 리프레시 | 마지막 사용부터 30일(슬라이딩), 절대 상한 90일 | 지금 로그인 유지 30일 슬라이딩과 같게 해 사용자가 느끼는 차이를 없앤다. 지금은 절대 상한이 없어 한 번 털리면 계속 쓸 수 있으므로 상한을 새로 둔다 |
| 관리자 | 리프레시 발급 안 함, 액세스 15분. 대신 관리자 화면에서 활동이 있으면 액세스만 재발급하는 짧은 리프레시(유휴 60분, 절대 8시간) | 지금 관리자는 로그인 유지를 쓰지 않고 세션 60분이다(B13). 같은 정책을 유지한다 |

선택지로는 액세스 5분(더 안전, 재발급 3배), 30분(재발급 적음, 위험 두 배)이 있다. 결정 2-A로 정지와 권한은 매 요청 반영되므로 액세스 수명이 길어져도 위험은 "털린 토큰을 쓰는 시간"만 늘어난다.

### 7. 회전과 재사용 감지

결정 3에 따라 다르다.

- 3-A 무상태: 재발급할 때 새 리프레시를 내려 주지만(회전), 옛 리프레시를 서버가 기억하지 않아 무효로 만들 수 없다. 재사용 감지와 60초 유예는 해당이 없다. 동시 재발급 경합도 없다(둘 다 성공). 대신 리프레시 수명을 짧게 두고 `auth_revoked_at`으로 회원 전체 무효화만 한다.
- 3-B Redis: 아래처럼 지금 로그인 유지 규칙을 그대로 옮긴다. 조건부 UPDATE 대신 Redis의 원자 연산(비교 후 교체 스크립트)으로 한 요청만 회전시킨다.

3-B일 때의 규칙

- 리프레시를 쓸 때마다 새 토큰으로 바꾸고 해시만 저장한다.
- 조건부 UPDATE(`WHERE token_hash = ?`)로 동시에 들어온 재발급 중 하나만 바꾼다.
- 바로 전 토큰은 바꾼 뒤 60초 동안 받아 준다. 프론트가 탭 여러 개에서 동시에 재발급해도 로그아웃되지 않게 하려는 것이다. T5의 single-flight는 한 탭 안에서만 겹침을 줄이므로 유예는 계속 필요하다.
- 유예 밖의 옛 토큰이 오면 탈취로 보고 그 회원의 family를 모두 지우고 `auth_revoked_at`을 올린다. 지금 코드가 회원 전체 무효화를 하는 것과 같다.

선택지로는 유예 없이 엄격한 재사용 감지(정상 사용자가 자주 로그아웃됨)와 회전 없이 고정 리프레시(탈취 감지 불가)가 있다. 지금 운영에서 문제가 없었던 방식을 유지하는 것을 제안한다.

### 8. 재인증

- 지금: 세션 속성의 로그인 시각으로 "최근 10분 안 로그인"을 확인한다(소셜 전용 회원의 계정 연결).
- 제안: 액세스 토큰의 `auth_time` 클레임. 비밀번호나 소셜 로그인으로 새로 인증할 때만 정해지고, 리프레시로 재발급할 때는 처음 값을 이어받는다(3-A는 리프레시 토큰의 클레임에서, 3-B는 Redis의 family 값에서). 그래서 30일 동안 자동으로 이어진 로그인은 "최근 로그인"이 아니다. 지금과 같다.
- 대안: 재인증 전용 짧은 토큰(재인증 API가 5분짜리 토큰을 발급). 범위가 더 좁지만 엔드포인트가 하나 는다. 지금 재인증이 필요한 기능이 하나뿐이라 클레임으로 충분하다.

### 9. 채팅 핸드셰이크 인증

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. 핸드셰이크 HTTP 요청의 쿠키 | 프론트 변경이 거의 없다. 지금 구조(Principal이 핸드셰이크 요청에서 옴)를 그대로 쓴다 | 쿠키 인증이라 다른 사이트의 WebSocket 연결(CSWSH)을 막아야 한다. 지금 `setAllowedOriginPatterns`가 Origin을 검사하고 있어 유지하면 된다 |
| B. 쿼리 문자열 `?token=` | 헤더 전달 방식과 어울린다 | Nginx 접근 로그, Cloudflare 로그, 브라우저 기록에 토큰이 남는다 |
| C. 첫 STOMP CONNECT 프레임 헤더 | 로그에 남지 않는다. 헤더 전달 방식의 표준 해법 | 인증을 `ChannelInterceptor`에서 새로 짜야 한다. 비회원도 연결하는 구조라 "인증 실패"와 "비회원"을 구분하는 규칙이 필요하다 |

제안: A(결정 1-A와 짝). 추가로 정할 것

- 연결 중 액세스가 만료되면: 연결은 유지한다. 대신 지금처럼 메시지마다 회원 상태를 DB에서 다시 읽고(`ChatController.java:71` 주석), 강제 로그아웃은 `disconnectMember`로 끊는다. 연결이 15분을 넘겨도 정지와 비밀번호 변경은 바로 반영된다.
- 로그아웃한 기기의 연결: 연결 속성에 `sid`를 담고, 로그아웃 때 `sid`로 찾아 끊는다. 지금의 HTTP 세션 id 자리를 `sid`가 대신한다.
- 재연결: 프론트가 재연결 전 재발급을 한 번 시도한다(F7). 안 하면 만료된 쿠키로 붙어 비회원으로 연결된다.

### 10. 소셜 로그인 콜백

세션에 두는 값이 세 가지다: state 대기 목록(최대 5개), 계정 연결의 `linkMemberId`, 신규 가입 대기 프로필.

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. 서명한 단기 쿠키 (state 목록과 linkMemberId) + 암호화 쿠키 (가입 대기 프로필, AES-GCM) | 서버 상태 없음. 서버가 여러 대여도 동작. 표 추가 없음 | 암호화 키가 하나 더 는다. 쿠키 크기(4KB) 안에 맞춰야 한다. 프로필은 제공자 id, 이메일, 닉네임 정도라 충분하다 |
| B. 임시 표(`oauth_pending`)에 두고 쿠키에는 무작위 id만 | 개인정보가 브라우저로 나가지 않는다. 크기 제한 없음 | 마이그레이션과 정리 스케줄러가 는다 |
| C. 로그인 전 OAuth 흐름만 세션 유지 | 코드 변경 최소 | T7 "세션 생성 끔"과 맞지 않는다. 서버 여러 대에서 같은 서버로 돌아온다는 보장이 없다 |
| D. Spring Security `oauth2Login`으로 교체 | 표준 구현 | 지금 세 공급자(구글, 네이버, 카카오) 맞춤 처리와 계정 연결 흐름을 다시 짜야 한다. 범위가 너무 크다 |

제안: A. state 쿠키는 Path=`/api/v1/auth/oauth2`, HttpOnly, Secure, SameSite=Lax, 10분. 제공자에서 돌아오는 최상위 GET에 실려야 하므로 Lax다. 콜백이 성공하면 B12와 같은 함수로 ACCESS, REFRESH 쿠키를 내리고 프론트로 302 이동한다. 토큰을 URL 파라미터로 넘기지 않는다(주소창, 기록, Referer에 남는다). 프로필에 개인정보가 들어가는 것이 부담이면 B를 고른다.

## 토큰을 쓰는 이유 다시 보기

`00_plan.md`의 설계에서 포인트 서비스는 사용자 토큰을 보지 않는다. 브라우저는 백엔드 `GET /api/v1/members/me/points`를 부르고, 백엔드가 봇 위임과 같은 단기 서비스 토큰으로 포인트 서비스를 부른다. 그러면 "서비스가 늘어도 각 서비스가 서명만 검증하면 된다"는 흔한 설명은 이 구조에 맞지 않는다. 사용자 토큰을 검증하는 서비스는 여전히 하나다.

### 정직하게 댈 수 있는 이유

| 이유 | 맞는가 | 반론 |
|---|---|---|
| 인증 상태를 JVM 메모리에서 뺀다. 지금은 세션, 회원별 세션 목록, 채팅 폐기 목록이 모두 서버 한 대의 메모리에 있어 백엔드를 두 대로 늘리면 강제 로그아웃이 다른 서버의 세션을 못 끊는다 | 맞다. 결정 2-A를 고르면 회원 상태(`auth_revoked_at` 포함)는 메인 DB 회원 행에, 리프레시는 토큰 자체(3-A) 또는 Redis(3-B)에 있어 서버를 늘려도 그대로 동작한다 | 같은 문제를 Spring Session Redis로도 푼다. 의존성이 이미 있고 바꿀 코드가 훨씬 적다. 다만 ElastiCache 비용이나 같은 서버 메모리 문제가 그대로 온다 |
| 배포하면 세션이 사라진다 | 일부만 맞다. 지금은 로그인 유지 쿠키가 다시 로그인시켜 사용자는 거의 못 느낀다 | 이미 해결된 문제라 전환 이유로 약하다 |
| 서비스 간 신원 전달 | 지금 설계로는 약하다 | 아래 "포인트 서비스가 사용자 토큰을 직접 받는 안"을 고르면 강해진다 |
| 앱이나 외부 클라이언트 | 지금 계획 없음 | 이유로 쓰지 않는다 |
| 학습과 면접 | 맞다 | 이것만으로는 설계 근거가 아니다. 대가(회수 불가, 프론트 재발급 처리)를 설명할 수 있어야 한다 |

### 포인트 서비스가 사용자 토큰을 직접 받는 안

- 흐름: Nginx가 `/api/v1/points/**`를 포인트 서비스로 넘긴다. 브라우저 ACCESS 쿠키가 같은 출처라 그대로 실린다. 포인트 서비스는 공개키로 서명을 검증하고 `sub`로 자기 스키마의 잔액을 읽는다.
- 필요한 것: 서명을 ES256으로(결정 5-B). 포인트 서비스에 JWKS 또는 공개키 배포. 포인트 서비스에도 CSRF 검사(쓰기 API가 생기면).
- 한계: 포인트 서비스는 메인 DB의 회원 행을 읽을 수 없어 정지와 `auth_revoked_at`을 모른다. 읽기 전용 잔액 조회라면 최대 15분 늦게 막혀도 피해가 작다. 쓰기 API를 열면 이 한계가 문제가 된다.
- 장점: 백엔드가 포인트 조회를 중계하지 않아 백엔드 장애가 포인트 조회로 번지지 않는다. "서비스마다 서명만 검증"이 실제로 성립한다.
- 단점: 포인트 쪽 인증 코드와 키 배포가 생긴다. P5 설계(내부 API + 단기 토큰)를 바꿔야 한다.

### 제안

- 포인트 조회는 P5대로 백엔드 중계로 시작한다. 1단계와 2단계 일정을 흔들지 않기 위해서다.
- 토큰 전환의 이유는 "서버 메모리에 묶인 인증 상태를 없애 서버를 늘리고 서비스를 나눌 수 있게 한다"로 설명한다. Spring Session Redis라는 더 싼 대안이 있다는 것과, 그 대신 Redis 비용이나 메모리를 내야 한다는 것을 함께 말한다.
- 서명은 처음부터 ES256으로 한다(결정 5). 백엔드 중계(P5)는 그대로 두고, 토큰 전환(T6) 뒤 별도 PR로 포인트 서비스가 공개키로 사용자 토큰을 직접 검증하는 `GET /points/me`를 붙인다. 그때가 "서비스마다 서명 검증"을 말할 수 있는 시점이다.
- 이 판단은 T2에서 확정한다. 직접 받는 안을 고르면 P5 티켓 범위가 바뀐다.

## PR별 계획 (T3~T7)

모두 main 대상이고 P11 뒤에 시작한다. 각 PR은 따로 되돌릴 수 있어야 한다.

### T3 토큰 발급과 검증 (세션과 병행)

- 바꿀 파일
  - 새로: `global/security/AccessTokenService`(발급, 검증), `AccessTokenAuthenticationFilter`(ACCESS 쿠키를 읽어 회원을 조회하고 컨텍스트를 채움), 토큰 설정 프로퍼티
  - `SecurityConfig`: 필터를 봇 위임 필터 뒤에 추가. 세션 인증보다 앞서되, 토큰이 없으면 세션으로 넘긴다
  - `AuthController.login`, `OAuth2AuthController.establishAuthenticatedSession`: 세션 처리 뒤 ACCESS 쿠키 발급(`auth_time` 포함)
  - `ErrorCode`: `TOKEN_EXPIRED`
  - `application.yml`, `compose.prod.yml`, `scripts/lib/prod-secrets.sh`: 서명 키, 쿠키 설정, 기능 플래그(`snowthing.auth.token.enabled`, 기본 꺼짐)
  - 마이그레이션: `member.auth_revoked_at` 추가(필터가 처음부터 확인하도록 T3에 둔다)
  - `build.gradle`: 결정 5-a를 고르면 `spring-boot-starter-oauth2-resource-server`
- 되돌리기: 플래그를 끄면 쿠키를 발급하지도 읽지도 않는다. 세션은 그대로라 로그인이 깨지지 않는다. 마이그레이션은 열 추가만이라 이전 코드와 호환된다.
- 보안 테스트: 토큰 없음(공개 API 200, 보호 API 401), 만료(401 `TOKEN_EXPIRED`), 서명 위조, `alg: none`, 다른 키로 서명, `aud`와 `iss` 불일치, 정지된 회원(403 또는 401), 탈퇴 회원, `auth_revoked_at` 이후 발급분만 통과, 관리자 해제 직후 관리자 API 403, 토큰 쿠키가 있어도 CSRF 없는 POST는 403, 봇 위임 토큰과 API 토큰 경로 회귀, 세션 로그인 회귀.

### T4 재발급과 로그아웃

- 바꿀 파일
  - 새로: `RefreshTokenService`(로그인 유지 규칙 이식), `POST /api/v1/auth/refresh`
  - 리프레시 저장: 결정 3에 따름. 3-A면 저장소 없이 리프레시 서명 검증과 `auth_revoked_at` 확인만, 3-B면 Redis 저장소(`RedisAutoConfiguration` 제외 해제)와 compose 서비스 또는 ElastiCache 연결. 어느 쪽이든 `persistent_logins`는 쓰지 않는다
  - `MemberSessionRegistry.invalidateAll` 호출처 9곳: 세션 무효화와 함께 `auth_revoked_at` 갱신, family 삭제
  - 로그아웃 처리기: family 삭제, 토큰 쿠키 삭제
  - 로그인 두 곳: REFRESH 쿠키 발급. 로그인 유지 쿠키도 T7까지 함께 발급해 되돌리기 쉽게 한다
- 되돌리기: 재발급 엔드포인트만 꺼도 액세스 만료 뒤 세션과 로그인 유지 쿠키로 계속 로그인된다.
- 보안 테스트: 리프레시 없음, 만료된 리프레시, 위조 리프레시, 회전 뒤 새 토큰 동작, 60초 안 옛 토큰 허용, 60초 밖 옛 토큰이면 회원 전체 무효화, 동시 재발급 두 건 중 하나만 회전, 로그아웃한 family 재발급 거절, 비밀번호 변경 뒤 다른 기기 액세스와 리프레시 거절, 정지 회원 재발급 거절, 관리자 리프레시 정책, 절대 상한 초과.

### T5 프론트 전환

- 바꿀 파일: `app/lib/csrfFetch.ts`와 `app/lib/http.ts`를 합친 공통 요청 함수(401 `TOKEN_EXPIRED`면 single-flight 재발급 후 한 번 재시도), 직접 `fetch`하는 52개 파일 86곳을 공통 함수로 교체, `app/lib/viewer.ts`, `app/lib/sessionCookie.server.ts`(표시 쿠키), `components/SiteChrome.tsx` 로그아웃
- 되돌리기: 프론트만 되돌리면 재발급을 안 할 뿐, 백엔드 세션이 살아 있어 로그인은 유지된다.
- 검증: `npm run lint`, `npm run build`, 액세스 수명을 1분으로 줄인 로컬에서 글쓰기, 쪽지, 관리자 화면이 끊기지 않는지 직접 확인, 탭 두 개 동시 재발급.

### T6 채팅과 소셜 로그인 전환

- 바꿀 파일: `ChatHandshakeInterceptor`(세션 id 대신 `sid`), `ChatConnectionRegistry`, `ChatSessionRevocationRegistry`, `ChatController`, `components/LiveChatSection.tsx`(재연결 전 재발급), `OAuth2AuthController`(state 쿠키, 가입 대기 저장), `SocialLinkReauthService`와 `RecentAuthentication`(`auth_time`), 필요하면 암호화 키 설정
- 되돌리기: 채팅과 소셜은 서로 다른 커밋으로 나눠 하나씩 되돌릴 수 있게 한다. 세션이 살아 있어 되돌려도 로그인은 유지된다.
- 보안 테스트: 토큰 없이 핸드셰이크(비회원 연결, 회원 기능 거절), 만료 토큰 핸드셰이크, 위조 토큰, 다른 Origin 핸드셰이크 거절, 로그아웃 뒤 SEND 거절, 정지 뒤 연결 끊김, state 위조, state 재사용, 다른 공급자 콜백, 만료 state, state 쿠키 변조, 연결 시작 회원과 콜백 회원 불일치, 가입 대기 쿠키 변조와 만료, 최근 로그인 10분 경계.

### T7 세션 제거

- 바꿀 파일: `SecurityConfig`(`STATELESS`, 세션 고정과 rememberMe 제거, `RequestAttributeSecurityContextRepository`), `SnowthingRememberMeServices`, `RememberMeSessionRegistrationFilter`, `MemberSessionRegistry` 삭제, `AuthController`와 `OAuth2AuthController`의 세션 코드, `AuthService.ensureStillActive` 정리, `application.yml` 세션 설정, `build.gradle`의 `spring-session-data-redis`, 세션 기반 테스트 20개 파일, 프론트 `sessionCookie.server.ts`의 옛 쿠키 이름
- 남길 것: 로그아웃 때 `JSESSIONID`와 `SNOWTHING_REMEMBER_ME` 쿠키 삭제는 한동안 남겨 옛 쿠키를 청소한다. `persistent_logins`는 리프레시 저장소로 쓰지 않으므로 표 삭제는 몇 주 뒤 별도 마이그레이션으로 한다.
- 되돌리기: 이 PR을 되돌리면 세션 코드가 돌아오고 토큰도 계속 동작한다. 다만 T7 배포 뒤 로그인한 사용자는 세션과 로그인 유지 쿠키가 없어 되돌린 직후에도 토큰으로만 로그인된다. 머지 전 며칠 동안 토큰 경로만으로 문제가 없는지 운영 로그로 확인한다.
- 보안 테스트: 응답에 `JSESSIONID`가 생기지 않음, 세션 쿠키만으로는 인증 안 됨, T3~T6 보안 테스트 전체 재실행.

## T2 전에 직접 확인할 것

- 리프레시 저장 방식(3-A 무상태 JWT 또는 3-B Redis). DB는 멘토님 요구사항으로 제외됐다(2026-12 멘토링)
- 저장소 변수 `NEXT_PUBLIC_API_BASE_URL`이 화면과 같은 출처인지(F10)
- Cloudflare 캐시 규칙이 `/api/*`와 `Set-Cookie` 응답을 캐시하지 않는지(I2)
- 서울 리전 ElastiCache 요금(AWS 요금 페이지에서 지역을 Asia Pacific (Seoul)로 두고 확인)

## 변경 이력

- 2026-11-30: 첫 작성(T1)
- 2026-12-04: 멘토링 반영(PR #216 수정)
  - 결정 3: 리프레시 토큰을 DB(`persistent_logins` 확장)에 두는 제안을 버렸다. 멘토님 요구사항("리프레시랑 액세스 토큰, 데이터베이스 쓰지 말게"). 완전 무상태 JWT와 Redis(ElastiCache 또는 같은 EC2) 두 안의 대가(강제 로그아웃, 정지, 탈퇴, 기기별 로그아웃, 탈취 감지, 비용, 메모리, 장애)를 정리하고 결정은 사용자에게 남겼다. 메인 EC2 4GB 상향으로 같은 EC2 Redis의 메모리 우려가 줄었다는 점을 반영
  - 결정 5: HS256에서 ES256으로. 계획서 결정 9와 맞춤. 포인트 서비스는 공개키만 가진다
  - 결정 4, 7, 8과 B14, T4, T7, "토큰을 쓰는 이유", "T2 전에 직접 확인할 것"을 위 두 결정에 맞춰 고쳤다
