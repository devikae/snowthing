# 세션에서 토큰 인증으로 전환 설계 (확정)

- 작성: 2026-11-30 (T1 초안), 확정: 2026-12-09 (T2, 사용자 결정)
- 조사 기준 커밋: origin/msa-integration (origin/main a543f70과 인증 코드 동일). 줄 번호는 그 커밋 기준이다.
- 상위 계획: `00_plan.md` 4단계. 운영 반영 기록은 `06_rollout_record.md`, Redis 설계는 `../041_redis_rate_limit/01_design.md`.
- 이 문서는 코드를 바꾸지 않는다. 구현은 T3(IKA-134)부터 PR 다섯 개로 한다.

## 한눈에 보기

- 결정은 모두 확정됐다(아래 "확정된 결정"). 요약하면 액세스 토큰은 ES256 JWT 15분이고 서버에 저장하지 않는다. 리프레시 토큰은 무작위 불투명 값이고 Redis에 둔다. 마지막 사용부터 30일 동안 유지되고(슬라이딩), 절대 상한은 없다. 재발급할 때마다 회전하고, 은퇴한 토큰이 다시 오면 그 회원의 토큰을 모두 지운다. 두 토큰 모두 httpOnly 쿠키로 보내고 CSRF는 지금 그대로 둔다.
- 조사 항목은 백엔드 36개, 프론트 10개, 배포와 설정 4개, 테스트 3묶음으로 모두 53개다. 그중 43개는 토큰 전환 때 코드를 바꿔야 하고, 10개는 확인만 하거나 그대로 둔다(아래 "세션 사용처 전수 목록").
- 가장 큰 일은 SecurityConfig가 아니라 **세션에 들어 있는 회원 엔티티 스냅샷**이다. 컨트롤러 37개 파일이 `@AuthenticationPrincipal CustomUserDetails`를 받고, 그 안의 `Member` 엔티티를 114번 꺼내 쓴다. 요청마다 회원 행을 읽어 같은 `CustomUserDetails`를 만들기로 해서 컨트롤러는 바꾸지 않는다.
- 이미 있는 로그인 유지 쿠키(`SnowthingRememberMeServices` + `persistent_logins`)가 사실상 리프레시 토큰이다. 회전, 60초 유예, 탈취 감지 규칙을 그대로 Redis로 옮긴다. `persistent_logins` 표는 리프레시 저장소로 쓰지 않는다(멘토님 요구사항: 토큰에 DB를 쓰지 않음).
- Redis는 2026-12-08 속도 제한용으로 이미 운영에 들어왔다(#229, `06_rollout_record.md` 8장). 리프레시 토큰은 같은 Redis에 `auth:` 접두사로 들어간다. 새 인프라는 없다.
- 조사에서 나온 함정 셋
  1. `BotDelegationAuthenticationFilter`는 `snt_`로 시작하지 않는 모든 `Bearer` 헤더를 봇 위임 토큰으로 본다. 사용자 토큰을 Authorization 헤더로 보내면 이 필터가 먼저 가로채 401을 낸다. 쿠키 전달로 정해 피한다.
  2. 소셜 가입 대기 중인 제공자 프로필(이메일 포함)이 세션 속성에 들어 있다. Redis에 10분 두기로 정했다.
  3. 프론트 서버 컴포넌트가 쿠키 이름(`JSESSIONID`, `SESSION`, `SNOWTHING_REMEMBER_ME`)으로 로그인 여부를 짐작해 404를 낼지 정한다. 새 쿠키 이름을 이 목록에 넣지 않으면 문의글과 숨긴 글이 로그인한 사람에게도 404가 된다.

```mermaid
flowchart LR
  B[브라우저] -->|ACCESS 쿠키 + X-XSRF-TOKEN| F[토큰 필터]
  F -->|ES256 서명, kid, 만료 검사| F
  F -->|sub로 회원 1행 조회| M[(member)]
  M -->|정지, 탈퇴, 권한| C[컨트롤러]
  B -->|만료 401이면 REFRESH 쿠키| R[POST /api/v1/auth/refresh]
  R -->|회전, 60초 유예, 재사용 감지| P[(Redis auth:*)]
  R -->|새 ACCESS, REFRESH 쿠키| B
  B -.->|T6: ACCESS 쿠키| PS[point-service]
  PS -.->|공개키로 서명만 검증| PS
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

PR 열의 T3~T7은 `00_plan.md`의 티켓이다. "대체 방법"은 아래 "확정된 결정"을 전제로 쓴다.

### 백엔드: 보안 설정

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B1 | `global/config/SecurityConfig.java:197-202` | `SessionCreationPolicy.IF_REQUIRED`, 세션 고정 방어 `changeSessionId()` | T3~T6 동안은 그대로 둔다. T7에서 `STATELESS`로 바꾸고 세션 고정 설정을 지운다. 토큰은 로그인마다 새로 발급하므로 고정 공격 대상이 없다 | T7 |
| B2 | `SecurityConfig.java:126-129, 193-196` | `HttpSessionSecurityContextRepository` 빈. 로그인 컨트롤러 두 곳이 이 빈으로 저장한다 | 토큰 필터가 요청마다 SecurityContext를 채운다. T7에서 `RequestAttributeSecurityContextRepository`로 바꾸고 빈 주입처를 지운다 | T3, T7 |
| B3 | `SecurityConfig.java:203-239` | 로그아웃: 세션 목록에서 빼고, 채팅 연결 끊고, 채팅 폐기 목록에 넣고, 세션 무효화, `JSESSIONID` 삭제, 로그인 유지 쿠키 삭제(rememberMe 로그아웃 처리기) | 리프레시 토큰 묶음(family) 삭제, ACCESS와 REFRESH 쿠키 삭제, 그 family로 붙은 채팅 연결 끊기. 세션 처리는 T7까지 함께 둔다 | T4, T6, T7 |
| B4 | `SecurityConfig.java:183-192` | `rememberMe` 설정과 `RememberMeSessionRegistrationFilter` 등록 | 리프레시 엔드포인트가 대신한다. T7에서 설정과 필터를 지운다 | T4, T7 |
| B5 | `SecurityConfig.java:120-124, 167-180` | CSRF: `CookieCsrfTokenRepository.withHttpOnlyFalse()`, Secure는 설정값, `/ws-chat/**`과 API 토큰 요청만 제외 | 그대로 둔다(쿠키 전달로 확정). 이 저장소는 세션이 아니라 쿠키에 토큰을 두는 이중 제출 방식이라 세션을 꺼도 동작한다. `/api/v1/auth/refresh`도 CSRF 검사 대상이다 | T3 |
| B6 | `SecurityConfig.java:107-118` | CORS `allowCredentials(true)`, 출처 목록 고정 | 그대로 | 변경 없음 |
| B7 | `SecurityConfig.java:240-251` | 인증 실패는 모두 `LOGIN_REQUIRED`(401) 한 가지 | 만료(`TOKEN_EXPIRED`)와 무효(`LOGIN_REQUIRED`)를 코드로 나눈다. 프론트는 만료일 때만 재발급을 시도한다 | T3 |
| B8 | `SecurityConfig.java:161-165`, `global/security/BotDelegationAuthenticationFilter.java` | 봇 위임 필터가 `snt_`가 아닌 모든 `Bearer` 헤더를 위임 토큰으로 검증하고 실패하면 401로 끝낸다 | 쿠키 전달로 확정해 충돌 없음. 나중에 헤더 전달을 더하려면 사용자 토큰과 위임 토큰을 구분할 표시(`aud` 또는 접두사)를 먼저 넣어야 한다 | 변경 없음 |
| B9 | `application.yml:230-237`, 운영 프로필 `360-364` | `server.servlet.session.timeout: 60m`, 세션 쿠키 HttpOnly, SameSite=Lax, 운영 Secure | T3에서 토큰 쿠키 설정(이름, 경로, 수명, SameSite, Secure)을 새로 둔다. T7에서 세션 설정을 지운다 | T3, T7 |
| B10 | `application.yml:22-26`, `build.gradle:57-60` | `RedisAutoConfiguration`, `SessionAutoConfiguration` 제외. `spring-session-data-redis`, `spring-boot-starter-data-redis` 의존성 | #229에서 제외 목록을 Boot 4 이름으로 고치고 Redis 연결을 켰다(속도 제한). 리프레시 토큰도 이 연결을 쓴다. T7에서 `spring-session-data-redis`만 지운다 | T7 |
| B11 | `application.yml:38-40`, `SnowthingRememberMeServices.java:98-107` | 로그인 유지 키가 비면 이메일 인증 비밀값에 접두사를 붙여 쓴다 | 토큰 서명용 ES256 개인키와 OAuth state 서명용 비밀값을 각각 새로 둔다. 다른 용도의 비밀값을 재사용하면 한쪽이 새면 둘 다 위험하다. 운영 환경변수는 `prod.env`와 `compose.prod.yml` environment 목록, `scripts/lib/prod-secrets.sh`에 함께 넣는다 | T3 |

### 백엔드: 로그인, 자동 로그인, 강제 로그아웃

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B12 | `domain/auth/controller/AuthController.java:55-99` | 세션 생성, `changeSessionId`, 컨텍스트 저장, 타임아웃 60분(42행 상수), 로그인 시각 기록, 세션 목록 등록, 등록 뒤 정지 재확인, 로그인 유지 쿠키 발급 | T3에서 세션 처리 뒤에 ACCESS 쿠키를 함께 발급한다. T4에서 로그인 유지 쿠키 자리에 REFRESH 쿠키를 발급한다. T7에서 세션 부분을 지운다. 등록 뒤 정지 재확인은 요청마다 회원을 읽으면 필요 없어진다 | T3, T4, T7 |
| B13 | `global/security/SnowthingRememberMeServices.java` 전체 | 30일 로그인 유지. series(기기)와 token, 자동 로그인마다 회전(156-166행), 바로 전 token 60초 유예(58-59, 190-195행), 유예 밖의 옛 token이면 탈취로 보고 회원 전체 무효화(167-173행), 관리자는 로그인 유지 금지(117-122, 176-180행), 매일 04:40 만료 행 삭제(222-233행) | 리프레시 토큰 서비스로 옮긴다. 규칙은 그대로 가져가고 저장소만 Redis다. series가 family id, token이 리프레시 secret이다. 관리자는 로그인 유지 금지 대신 유휴 60분, 절대 8시간 리프레시를 받는다. 만료 행 삭제 배치는 Redis TTL이 대신한다. T7에서 클래스를 지운다 | T4, T7 |
| B14 | `global/security/RememberMeTokenRepository.java`, `database/production/056_migration_persistent_logins.sql` | `persistent_logins` 표. series PK, 회원 공개 ID, token 해시, 이전 해시, 마지막 사용 시각. 조건부 UPDATE로 동시 회전을 한 요청만 성공시킨다(66-78행) | 리프레시 저장소로 쓰지 않는다(DB 금지). T7에서 로그인 유지와 함께 지우고, 표는 몇 주 뒤 별도 마이그레이션으로 삭제한다. 확정 결정 3 | T4, T7 |
| B15 | `global/security/RememberMeSessionRegistrationFilter.java:44-59` | 자동 로그인으로 만든 새 세션을 회원별 목록에 올리고, 등록 뒤 정지를 다시 확인 | 필요 없어진다. T7에서 삭제 | T7 |
| B16 | `global/security/MemberSessionRegistry.java` 전체 | `HttpSessionListener`. 회원별 세션 집합을 JVM 메모리에 두고 `invalidateAll`로 세션 무효화, 채팅 끊기, 로그인 유지 토큰 삭제 | `MemberAuthRevoker`(가칭) 하나로 바꾼다: Redis에서 회원의 리프레시 family를 모두 지우고, 채팅 연결을 회원 기준으로 끊는다(확정 결정 4). T4부터 T7까지는 세션 무효화도 함께 부른다 | T4, T7 |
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
| B30 | `OAuth2AuthController.java:91-118` | 로그인 시작: state, returnUrl, 만료(10분)를 세션 속성 `SNOWTHING_OAUTH2_AUTH_STATE`에 최대 5개 보관 | 서명한 단기 쿠키(`OAUTH_STATE`, HttpOnly, Secure, SameSite=Lax, Path=`/api/v1/auth/oauth2`, 10분)에 대기 목록을 담는다. 확정 결정 10 | T6 |
| B31 | `OAuth2AuthController.java:127-155` | 계정 연결 시작: 세션 인증에서 회원 id를 꺼내 state와 함께 세션에 둔다 | 같은 state 쿠키에 `linkMemberId`를 담는다. 서명이 있어 바꿔치기할 수 없다 | T6 |
| B32 | `OAuth2AuthController.java:157-200, 292-324` | 콜백: 세션의 state 목록에서 상수 시간 비교로 찾아 한 번만 소비 | 쿠키의 목록에서 찾고, 남은 목록으로 쿠키를 다시 쓴다 | T6 |
| B33 | `OAuth2AuthController.java:202-240` | 연결 콜백: 지금 세션의 회원과 `linkMemberId`가 같은지 확인. 제공자에서 돌아오는 최상위 GET이라 세션 쿠키가 SameSite=Lax로 실린다 | ACCESS 쿠키도 SameSite=Lax여야 이 확인이 된다. Strict로 하면 연결이 항상 실패한다. 콜백 시점에 ACCESS가 만료됐으면 REFRESH로 재발급할 수 없으므로(경로가 다름) 15분 안에 끝나지 않은 연결은 실패로 안내한다 | T6 |
| B34 | `OAuth2AuthController.java:181-189, 253-284` | 신규 소셜 가입 대기: 제공자 프로필(이메일 포함)을 세션 속성 `SNOWTHING_OAUTH2_PENDING_SIGNUP`에 10분 보관, `/signup/pending`과 `/signup`이 읽는다 | Redis `auth:oauth-pending:{무작위 id}`에 10분, 쿠키에는 무작위 id만. 확정 결정 10 | T6 |
| B35 | `OAuth2AuthController.java:362-388` | 소셜 로그인 성공: 세션 생성, id 변경, 컨텍스트 저장, 60분, 로그인 시각, 목록 등록, 재확인, 로그인 유지 쿠키 | B12와 같은 토큰 발급 함수를 부른다 | T3, T4, T7 |

### 백엔드: 채팅

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| B36 | `global/config/websocket/ChatHandshakeInterceptor.java:20-46`, `WebSocketConfig.java:44-55`, `ChatConnectionRegistry.java:25, 46-52, 67-83, 119-126`, `ChatSessionRevocationRegistry.java`, `domain/chat/controller/ChatController.java:51-69`, `domain/chat/bot/BotMentionService.java:110` | `HttpSessionHandshakeInterceptor`를 상속해 HTTP 세션 id를 연결 속성에 담는다. 로그아웃하면 그 id로 연결을 찾아 끊고, Caffeine 폐기 목록(31일)에 넣어 SEND마다 확인한다. Principal은 핸드셰이크 요청의 인증 그대로이고, 봇 위임 토큰도 이 Principal로 발급한다 | 핸드셰이크 요청에도 토큰 필터가 돌아 Principal이 생긴다(쿠키 전달 전제). 연결 속성에 HTTP 세션 id 대신 토큰의 `sid`(리프레시 family id)를 담는다. 로그아웃은 family 기준으로, 강제 로그아웃은 이미 있는 `disconnectMember`로 끊는다. 폐기 목록 키도 `sid`로 바꾼다. 확정 결정 9 | T6 |

### 프론트

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| F1 | `frontend/app/lib/csrfFetch.ts` (54개 파일, 111회 호출) | 쓰기 요청에 `X-XSRF-TOKEN`, `credentials: "include"`, CSRF 거절(403 `AUTH_002`)이면 토큰을 새로 받아 한 번 재시도 | 같은 자리에 "401 `TOKEN_EXPIRED`이면 재발급 한 번, 성공하면 원 요청 한 번 재시도"를 넣는다. 동시에 여러 요청이 만료되면 재발급은 하나만 보낸다(single-flight) | T5 |
| F2 | `frontend/app/lib/http.ts:110-115` `getJson`, 그리고 직접 `fetch(..., { credentials: "include" })`를 부르는 52개 파일 86곳 | 읽기 요청이 공통 함수를 거치지 않고 흩어져 있다 | 읽기도 F1과 같은 공통 함수(가칭 `apiFetch`)를 지나게 바꾼다. 안 바꾸면 그 화면은 15분마다 로그아웃된 것처럼 보인다. 가장 손이 많이 가는 항목 | T5 |
| F3 | 401 분기 약 25곳(`admin/AdminGate.tsx:67`, `messages/page.tsx:28`, `profile/page.tsx:65`, `posts/[publicId]/PostDetailClient.tsx:465`, `market/*`, `carpool/new/page.tsx:563`, `components/NotificationBell.tsx:48` 등) | 401이면 로그인 화면으로 보내거나 안내 문구 | 공통 함수가 재발급을 마친 뒤에도 401이면 지금처럼 동작한다. 화면 코드는 그대로 둘 수 있다 | T5 |
| F4 | `frontend/app/lib/viewer.ts:16-33` | `/members/me` 결과를 60초 공유. 401, 403은 비로그인으로 기억 | 공통 함수를 쓰게 바꾼다. 로그인, 로그아웃, 재발급 실패 때 캐시를 비운다 | T5 |
| F5 | `frontend/app/lib/sessionCookie.server.ts`, 호출처 `posts/[publicId]/page.tsx:43`, `market/[publicId]/page.tsx:56`, `carpool/[publicId]/page.tsx:47` | 서버 컴포넌트가 쿠키 이름 `JSESSIONID`, `SESSION`, `SNOWTHING_REMEMBER_ME`가 있으면 404로 끊지 않고 브라우저 조회에 넘긴다 | `SNOWTHING_ACCESS`를 목록에 더한다. REFRESH 쿠키는 Path가 재발급 주소뿐이라 Next 서버에 오지 않는다. 대신 ACCESS 쿠키의 Max-Age를 리프레시와 같게 두어 JWT가 만료돼도 쿠키는 남게 한다(확정 결정 1). 초안의 표시 쿠키 안은 필요 없다 | T5 |
| F6 | `frontend/app/lib/publicApi.ts:1-33` | 서버 컴포넌트는 방문자 쿠키를 백엔드로 넘기지 않는다(공개 데이터만) | 변경 없음. 토큰을 서버 컴포넌트로 넘기지 않는 원칙을 유지한다 | 변경 없음 |
| F7 | `frontend/app/components/LiveChatSection.tsx:195, 206-321` | STOMP `brokerURL`로 `wss://.../ws-chat` 직접 연결, 핸드셰이크에 쿠키가 실린다. 끊기면 지수 백오프로 재연결 | 쿠키 전달이면 거의 그대로. 재연결 직전에 ACCESS가 만료됐을 수 있으므로 재연결 전 재발급을 한 번 시도한다(비회원으로 붙는 것을 막는다) | T6 |
| F8 | `frontend/app/components/SiteChrome.tsx:219` | 로그아웃 `POST /api/v1/auth/logout` | 그대로 부르고, 응답 뒤 viewer 캐시와 표시 쿠키를 비운다 | T5 |
| F9 | `frontend/app/login/page.tsx:117`, `signup/social/page.tsx:22, 33`, `components/SocialAccountsSection.tsx:74` | 소셜 로그인 시작(최상위 이동), 가입 대기 조회와 완료, 계정 연결 시작 | 주소는 그대로. 가입 대기 조회는 B34의 저장 방식에 맞춘다 | T6 |
| F10 | `frontend/app/lib/api.ts:1` `API_BASE_URL` | 빌드 인자 `NEXT_PUBLIC_API_BASE_URL`(운영은 저장소 변수, `deploy-frontend.yml:89-112`) | 운영 값이 화면과 같은 출처(`https://snowthing.org`)라는 전제에서 SameSite=Lax 쿠키가 동작한다. 저장소 변수 값은 확인하지 못했다. 소셜 콜백 주소가 `https://snowthing.org/api/...`(`application.yml:349-353`)라서 같은 출처일 가능성이 높다 | 확인만 |

### 배포와 설정

| 번호 | 파일 | 지금 하는 일 | 토큰 전환 시 대체 방법 | PR |
|---|---|---|---|---|
| I1 | `scripts/deploy-ecr-service.sh:360-366` `configure_nginx_websocket_proxy` | Nginx `/ws-chat` 블록을 넣는다. 쿠키는 기본으로 통과 | 쿠키 전달이면 변경 없음. 토큰을 쿼리로 보내지 않는다. 보내면 Nginx 접근 로그에 토큰이 남는다(확정 결정 9) | 변경 없음 |
| I2 | 호스트 Nginx 본 설정, Cloudflare, CloudFront | 저장소에 없음. ADR-101 기준 Cloudflare가 앞에 있고 Nginx가 `/api`를 8080으로 넘긴다 | 확인할 것: Cloudflare 캐시 규칙이 `/api/*`를 캐시하지 않는지, `Set-Cookie`가 있는 응답을 캐시하지 않는지. Spring Security 기본 `Cache-Control: no-cache, no-store`는 그대로 남는다 | T3 전 확인 |
| I3 | `compose.prod.yml` backend environment, `scripts/lib/prod-secrets.sh` | 운영 비밀값 목록 | 서명 개인키와 `kid`(`SNOWTHING_AUTH_TOKEN_PRIVATE_KEY`, `SNOWTHING_AUTH_TOKEN_KID` 가칭), OAuth state 비밀값을 둘 다에 넣는다. `prod.env`만 바꾸면 컨테이너에 전달되지 않는다 | T3 |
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

## 확정된 결정 (2026-12-09, 사용자 결정)

T1 초안의 "결정이 필요한 항목"은 아래로 대체한다. 초안에서 사용자 결정으로 남겼던 리프레시 저장(결정 3)은 Redis로 정했다. 버린 안과 그 이유는 다음 절 "검토한 대안"에 있다.

| 번호 | 항목 | 확정 |
|---|---|---|
| 1 | 토큰 전달 | httpOnly, Secure, SameSite=Lax 쿠키. REFRESH 쿠키 Path는 `/api/v1/auth/refresh`만. CSRF는 지금 그대로 |
| 2 | 요청마다 주체 | ACCESS의 `sub`(회원 공개 ID)로 회원 행을 읽어 지금의 `CustomUserDetails`를 만든다. 컨트롤러 변경 없음. 정지는 다음 요청부터 적용 |
| 3 | 리프레시 토큰 저장 | Redis. 무작위 불투명 값, 서버에는 해시만 |
| 4 | 강제 로그아웃 | 정지, 탈퇴, 비밀번호 변경과 재설정, 관리자 권한 변경, 탈취 감지 때 Redis에서 그 회원의 리프레시 토큰을 모두 지우고 채팅 연결을 끊는다 |
| 5 | 서명 | ES256. 개인키는 백엔드만, point-service는 공개키만. 헤더에 `kid`, 키 교체 중에는 옛 키와 새 키를 모두 받는다 |
| 6 | 만료 | 액세스 15분. 리프레시 30일 슬라이딩(쓸 때마다 연장), 절대 상한 없음. 관리자는 유휴 60분, 절대 8시간 |
| 7 | 회전과 재사용 감지 | 재발급마다 회전. 은퇴한 토큰이 다시 오면 그 회원의 토큰을 모두 지운다. 바로 전 토큰 60초 유예는 지금 그대로 |
| 8 | 재인증 | 액세스 토큰의 `auth_time` 클레임 (`RecentAuthentication` 대체) |
| 9 | 채팅 | 핸드셰이크에서 ACCESS 쿠키 검증. 강제 로그아웃은 채팅 연결도 끊는다 |
| 10 | 소셜 로그인 | 가입 대기 프로필은 Redis 10분. OAuth state는 서명한 단기 쿠키 |
| 11 | Redis 장애 | 재발급이 실패하고, 액세스가 끝나면 다시 로그인한다. 리프레시 토큰을 DB로 대신 처리하지 않는다 |
| 12 | 전환 방법 | T3부터 세션과 함께 토큰을 발급한다. 이미 세션으로 로그인한 사용자는 다음 요청에서 토큰을 받는다(강제 로그아웃 없음). 로그인 유지 쿠키는 T7까지 둔다 |
| 13 | 일정 | T3(IKA-134)부터 T7까지 PR 다섯 개. point-service의 공개키 직접 검증은 T6 |
| 14 | JWT 라이브러리 | `spring-security-oauth2-jose`(Nimbus). 이유는 아래 14 |

### 1. 토큰 전달: httpOnly 쿠키

| 쿠키 | 값 | Path | 수명(Max-Age) | 속성 |
|---|---|---|---|---|
| `SNOWTHING_ACCESS` | ES256 JWT | `/` | 리프레시와 같게(일반 30일, 관리자 8시간). JWT 자체의 `exp`는 15분 | HttpOnly, Secure(운영), SameSite=Lax |
| `SNOWTHING_REFRESH` | 불투명 값 `{familyId}.{secret}` | `/api/v1/auth/refresh` | 일반 30일, 관리자 8시간 | HttpOnly, Secure(운영), SameSite=Lax |

- 자바스크립트가 토큰을 읽을 수 없어 XSS로 토큰이 새지 않는다. 프론트의 `credentials: "include"` 요청과 WebSocket 핸드셰이크에 그대로 실린다. Authorization 헤더를 쓰지 않으므로 봇 위임 필터(B8)와 point-service의 내부 서비스 토큰(`ServiceTokenInterceptor`, 역시 `Bearer`)과도 충돌하지 않는다.
- 쿠키는 브라우저가 자동으로 실으므로 CSRF 방어가 계속 필요하다. 지금의 `CookieCsrfTokenRepository.withHttpOnlyFalse()`는 세션이 아니라 쿠키에 CSRF 토큰을 두는 방식이라 세션을 꺼도 동작한다. `/api/v1/auth/refresh`도 POST이므로 CSRF 검사를 받는다.
- SameSite는 Strict가 아니라 Lax다. 소셜 계정 연결 콜백(B33)이 제공자에서 돌아오는 최상위 GET이라 Strict면 쿠키가 실리지 않는다. Lax는 다른 사이트에서 오는 POST에 쿠키를 싣지 않으므로 CSRF 토큰과 함께 두 겹이 된다.
- ACCESS 쿠키의 Max-Age를 JWT 만료(15분)보다 길게 두는 이유
  - 로그아웃: REFRESH 쿠키는 Path가 재발급 주소뿐이라 `/api/v1/auth/logout`에 실리지 않는다. 로그아웃은 ACCESS의 `sid`(family id)로 Redis family를 지운다. 이때 ACCESS는 만료됐어도 서명만 맞으면 `sid`를 읽는다(만료 검사만 건너뛰고, 서명, `iss`, `aud`는 검사).
  - 프론트 서버 컴포넌트(F5): 만료된 ACCESS 쿠키라도 남아 있으면 "로그인했을 수 있음"으로 보고 404 대신 브라우저 조회로 넘긴다. T1 초안의 표시 쿠키(`SNOWTHING_LOGGED_IN`)는 필요 없어진다.
  - 보호 API는 만료된 ACCESS를 받으면 401 `TOKEN_EXPIRED`를 낸다. 쿠키가 오래 남아도 인증 수명은 JWT `exp`가 정한다.

### 2. 요청마다 주체 만들기

- `AccessTokenAuthenticationFilter`(가칭)가 ACCESS 쿠키를 검증하고 `sub`(회원 공개 ID)로 회원 행을 읽어 지금과 같은 `CustomUserDetails`를 만든다. `BotDelegationAuthenticationFilter`가 이미 같은 방식이다.
- 컨트롤러 37개 파일, `getMember()` 114곳은 바꾸지 않는다. 클레임만으로 주체를 만드는 안은 이 114곳을 id 기반으로 고치는 큰 리팩터링이 되고, 정지와 권한 변경이 액세스 만료(최대 15분)까지 늦게 반영된다.
- 정지, 탈퇴는 회원 상태로 다음 요청부터 막힌다. 권한은 토큰이 아니라 회원 행에서 읽으므로 관리자 해제도 다음 요청부터 반영된다.
- 대가: 인증된 요청마다 유니크 인덱스 조회 한 번이 는다(지금은 세션 스냅샷이라 0번). 하루 요청 1만 ~ 1만 5천 건 규모에서는 문제 되지 않는다고 보고, T3 배포 뒤 요청 시간을 이전과 비교해 기록한다(Pinpoint는 걷어 냈으므로 nginx 접근 로그의 응답 시간으로 본다). 같은 요청 안에서 회원을 두 번 읽지 않게 필터가 읽은 엔티티를 그대로 주체에 넣는다.
- 클레임: `iss`, `aud`, `sub`(공개 ID), `iat`, `exp`, `jti`, `sid`(리프레시 family id), `auth_time`만 둔다. 이메일, 권한, 닉네임은 넣지 않는다. Payload는 암호화가 아니고, 요청마다 회원을 읽으므로 필요 없다.

### 3. 리프레시 토큰: 불투명 값, Redis

- 값: `{familyId}.{secret}`. familyId는 기기(로그인) 하나를 뜻하는 무작위 id이고, secret은 32바이트 무작위 값이다. JWT가 아니라서 서명 키와 무관하고, 서버가 Redis를 보지 않고는 아무 의미가 없다.
- Redis 키(접두사 `auth:`로 속도 제한 키 `rate-limit:`와 나눈다)

| 키 | 형태 | 내용 | TTL |
|---|---|---|---|
| `auth:rt:fam:{familyId}` | 해시 | 회원 공개 ID, 현재 secret의 SHA-256, 바로 전 secret의 SHA-256, 회전 시각, `auth_time`, 관리자 여부, 처음 발급 시각 | 일반 30일, 관리자 min(60분, 처음 발급 + 8시간 - 지금). 회전마다 다시 건다 |
| `auth:rt:member:{memberPublicId}` | 집합 | 그 회원의 familyId 목록 | 가장 긴 family TTL에 맞춰 연장 |

- secret 원문은 저장하지 않는다. Redis가 새도 쿠키를 만들어 낼 수 없다. 해시 비교는 상수 시간으로 한다.
- 메모리: family 하나가 수백 바이트라 회원 수천 명이 여러 기기로 로그인해도 수 MB다. 운영 Redis 상한 100MB(`041` 4장) 안에 충분히 들어간다.
- 운영 Redis는 AOF(`everysec`)를 켜 두어 재시작해도 토큰이 남는다. 잃어도 최대 1초 몫이다. eviction 정책은 `noeviction`이라 메모리가 차도 다른 사용자의 토큰이 조용히 지워지지 않는다(`041` 4.1에서 리프레시 토큰을 염두에 두고 고른 정책이다).
- 멘토님이 피하라고 한 "세션용 Redis"와 다른 점: 세션 전체가 아니라 리프레시 family만 둔다. 요청마다가 아니라 재발급 때(15분에 한 번 정도)만 Redis를 본다.

### 4. 강제 로그아웃과 정지

지금 `invalidateAll`을 부르는 곳은 비밀번호 변경, 비밀번호 재설정, 탈퇴, 관리자 정지, 관리자 지정과 해제, 로그인 직후 정지 재확인(이메일 로그인, 소셜 로그인, 자동 로그인 세 곳), 로그인 유지 쿠키 탈취 감지의 아홉 곳이다(B12, B13, B15, B17~B21, B35). 이 자리를 `MemberAuthRevoker`(가칭) 하나로 바꾼다.

- 하는 일: `auth:rt:member:{id}`의 family를 모두 지우고 집합도 지운다. `ChatConnectionRegistry.disconnectMember`로 채팅 연결을 끊는다. T7까지는 세션 무효화도 함께 부른다.
- 남는 액세스: 이미 발급된 ACCESS는 최대 15분 살아 있다. 정지, 탈퇴, 권한 변경은 요청마다 회원 행을 읽으므로 바로 막힌다. 남는 것은 "비밀번호를 바꾼 뒤 다른 기기의 액세스가 최대 15분 더 쓰인다" 하나이고, 받아들인다. 줄여야 하면 `member`에 `auth_revoked_at` 열을 두고 그보다 앞선 `iat`를 거절하는 방법이 있다(매 요청 읽는 행이라 조회가 늘지 않는다). 이번 범위에는 넣지 않는다.
- 비밀번호 변경과 재설정은 Redis 삭제가 실패하면 비밀번호 변경도 하지 않고 503으로 돌려보낸다. 다른 기기를 끊는 것이 이 기능의 목적이기 때문이다. 정지와 탈퇴는 Redis 삭제가 실패해도 진행한다. 재발급이 회원 상태를 보고 거절하므로 남은 family는 쓸 수 없고 TTL로 사라진다.
- 기기 하나 로그아웃: 그 family만 지우고 두 쿠키를 지운다. 그 family로 붙은 채팅 연결도 끊는다.

### 5. 서명: ES256과 kid

- 백엔드만 개인키를 가지고 서명한다. point-service는 공개키만 가진다. 공개키가 새도 토큰을 위조할 수 없다.
- 헤더에 `kid`를 넣는다. 검증하는 쪽은 `kid`로 공개키를 고르고, 모르는 `kid`나 `ES256`이 아닌 `alg`는 거절한다.
- 키 교체 순서
  1. 새 키 쌍을 만들고 새 공개키를 검증 목록에 더한다. 백엔드는 `SNOWTHING_TOKEN_VERIFICATION_JWKS`, point-service는 `SNOWTHING_POINT_USER_TOKEN_JWKS`(IKA-138)에 옛 공개키와 새 공개키를 둘 다 넣고 두 서비스를 다시 띄운다. 이때부터 옛 키와 새 키를 모두 받는다.
  2. 두 서비스가 새 공개키를 받는지 확인한 뒤에만 백엔드 서명 키(`SNOWTHING_TOKEN_SIGNING_JWK`)를 새 `kid`로 바꾼다. 순서를 거꾸로 하면 point-service가 새 토큰을 모두 401로 거절한다.
  3. 액세스 수명(15분)에 여유를 더한 뒤 두 서비스의 검증 목록에서 옛 공개키를 뺀다.
  - point-service 목록에는 공개 부분(`kty`, `crv`, `x`, `y`, `kid`, `alg`, `use`)만 둔다. 개인 부분(`d`)이 들어가면 point-service가 기동을 거부한다.
  - 리프레시 토큰은 불투명 값이라 키 교체와 무관하다. 교체 중에도 아무도 로그아웃되지 않는다.
- 비밀값: 개인키는 운영 `prod.env`와 `compose.prod.yml` environment 목록, `scripts/lib/prod-secrets.sh`에 함께 넣는다(`prod.env`만 바꾸면 컨테이너에 전달되지 않는다). 봇 위임 비밀값, 이메일 인증 비밀값과 섞지 않는다. 공개키는 비밀이 아니므로 point-service 설정에 PEM으로 둔다. 검증 서비스가 늘면 백엔드가 JWKS 주소를 여는 방법으로 바꾼다.

### 6. 만료 시간

| 토큰 | 값 | 근거 |
|---|---|---|
| 액세스 | 15분 | 짧을수록 탈취 피해가 작고 재발급 요청이 는다. 지금 세션 유휴 만료(60분)보다 짧다. 정지와 권한은 요청마다 읽으므로 이 값은 "털린 액세스를 쓸 수 있는 시간"만 정한다 |
| 리프레시 (일반) | 마지막 사용부터 30일, 쓸 때마다 다시 30일. 절대 상한 없음 | 지금 로그인 유지 30일 슬라이딩과 같아 사용자가 차이를 못 느낀다. 원티드처럼 계속 쓰는 사람은 로그인이 끊기지 않는다. 털린 토큰이 계속 쓰이는 위험은 회전과 재사용 감지(7)로 막는다 |
| 리프레시 (관리자) | 유휴 60분, 절대 8시간 | 지금 관리자는 로그인 유지를 쓰지 않고 세션 60분이다(B13). 관리자 권한은 피해가 커서 하루 근무 시간 안에서 끝나게 둔다 |

- 관리자 여부는 family를 만들 때 정한다. 일반 회원이 관리자로 지정되면 강제 로그아웃(4)으로 family가 지워지므로, 다음 로그인부터 관리자 정책이 적용된다.

### 7. 회전과 재사용 감지

지금 `SnowthingRememberMeServices`의 규칙을 그대로 옮긴다. series가 familyId, token이 secret이다.

- 재발급(`POST /api/v1/auth/refresh`)마다 새 secret을 만들고 해시를 바꾼다. 바로 전 해시와 회전 시각을 남긴다. 새 ACCESS, 새 REFRESH 쿠키를 내린다.
- 동시 요청: Redis Lua 스크립트 하나로 "현재 해시와 같으면 교체"를 한다. 스크립트가 도는 동안 다른 명령이 끼지 않아 동시에 들어온 재발급 중 하나만 회전한다(지금은 `WHERE token_hash = ?` 조건부 UPDATE). 시각은 앱 시계가 아니라 Redis `TIME`으로 잰다(`041` 3.4와 같은 이유).
- 60초 유예: 바로 전 secret이 회전 뒤 60초 안에 오면 정상으로 본다. 새 ACCESS만 내리고 회전은 다시 하지 않는다. 탭 여러 개가 동시에 재발급해도 로그아웃되지 않게 하려는 것이다. 다른 탭이 받은 새 REFRESH 쿠키는 브라우저가 공유하므로 다음 재발급은 새 값으로 간다.
- 재사용 감지: 바로 전보다 더 오래된 secret이거나, 바로 전 secret이 60초를 넘겨 오면 탈취로 본다. 그 회원의 family를 모두 지우고 채팅 연결을 끊는다(4와 같은 처리). 응답은 401이고 쿠키를 지운다. 정상 사용자도 다시 로그인해야 하지만, 공격자와 정상 사용자 중 누가 먼저 회전했는지 서버는 알 수 없으므로 둘 다 끊는 것이 맞다.
- 재발급 때 회원 상태도 본다. 정지, 탈퇴 회원이면 그 family를 지우고 거절한다.
- `auth_time`은 family에 저장한 처음 로그인 시각을 이어받는다.

### 8. 재인증: auth_time

- 비밀번호 로그인이나 소셜 로그인으로 새로 인증할 때만 `auth_time`을 정한다. 재발급할 때는 family의 값을 이어받는다. 그래서 30일 동안 자동으로 이어진 로그인은 "최근 로그인"이 아니다. 지금과 같다.
- `RecentAuthentication`과 `SocialLinkReauthService`는 세션 속성 대신 주체의 `auth_time`을 본다(최근 10분).
- 재인증 전용 단기 토큰은 두지 않는다. 지금 재인증이 필요한 기능이 하나(소셜 전용 회원의 계정 연결)뿐이다.

### 9. 채팅(WebSocket)

- 핸드셰이크 HTTP 요청에도 토큰 필터가 돈다. ACCESS 쿠키가 유효하면 회원 Principal, 없거나 만료면 지금처럼 비회원으로 붙는다.
- 다른 사이트의 WebSocket 연결(CSWSH)은 지금의 `setAllowedOriginPatterns` Origin 검사로 막는다.
- 연결 속성에 HTTP 세션 id 대신 `sid`(family id)를 담는다. 로그아웃은 `sid`로, 강제 로그아웃은 `disconnectMember`로 끊는다. Caffeine 폐기 목록의 키도 `sid`로 바꾼다.
- 연결 중 액세스가 만료돼도 연결은 유지한다. 지금처럼 메시지마다 회원 상태를 DB에서 다시 읽고(`ChatController.java:71` 주석), 강제 로그아웃은 연결을 끊으므로 15분을 넘긴 연결에도 정지와 비밀번호 변경이 바로 반영된다.
- 프론트는 재연결 전에 재발급을 한 번 시도한다(F7). 안 하면 만료된 쿠키로 붙어 비회원으로 연결된다.
- 토큰을 쿼리 문자열(`?token=`)로 보내지 않는다. Nginx 접근 로그와 브라우저 기록에 남는다.

### 10. 소셜 로그인

| 세션에 있던 값 | 옮길 곳 |
|---|---|
| state 대기 목록(최대 5개), returnUrl, 계정 연결의 `linkMemberId` | 서명한 단기 쿠키 `SNOWTHING_OAUTH_STATE`. HMAC-SHA256, 전용 비밀값. HttpOnly, Secure, SameSite=Lax, Path=`/api/v1/auth/oauth2`, 10분. 서명이 있어 `linkMemberId`를 바꿔치기할 수 없다 |
| 신규 가입 대기 프로필(제공자 id, 이메일, 닉네임) | Redis `auth:oauth-pending:{무작위 id}`, TTL 10분. 쿠키에는 무작위 id만 둔다. 가입 완료 때 `GETDEL`로 한 번만 꺼낸다 |

- 프로필에 이메일이 있어 브라우저 쪽 쿠키(암호화 쿠키)에 두는 T1 초안의 안 대신 Redis를 고른 이유: Redis가 이미 있어 표나 정리 스케줄러를 새로 만들지 않아도 되고, 개인정보가 브라우저로 나가지 않으며, 암호화 키가 하나 늘지 않는다.
- state 쿠키를 Redis에 두지 않는 이유: state는 제공자로 이동하기 직전에 만들고 돌아오면 바로 버리는 값이라 서버가 기억할 필요가 없다. 서명만으로 위조를 막을 수 있다.
- 콜백이 성공하면 로그인과 같은 함수로 ACCESS, REFRESH 쿠키를 내리고 프론트로 302 이동한다. 토큰을 URL 파라미터로 넘기지 않는다.
- Redis 장애 중에는 신규 소셜 가입이 "잠시 후 다시 시도" 안내로 실패한다. 기존 회원의 소셜 로그인은 Redis 없이 ACCESS만 받는다(11).

### 11. Redis 장애

- 속도 제한은 Redis가 실패하면 MySQL로 넘어간다(`041` 5장). 리프레시 토큰은 넘어가지 않는다. 멘토님 요구사항(토큰에 DB 금지)이고, 장애 때만 쓰는 저장소는 평소에 검증되지 않아 장애 때 더 위험하다.
- 재발급: 실패한다(503). 프론트는 지금 ACCESS로 버티다가 만료되면 로그인 화면으로 간다.
- 로그인: 비밀번호와 소셜 로그인은 성공하고 ACCESS만 내린다. REFRESH는 발급하지 못하고 WARN을 남긴다. 그래서 장애 동안 새로 로그인한 사람은 15분마다 다시 로그인한다. 로그인 자체를 막는 것보다 덜 나쁘다고 판단했다.
- 로그아웃: 쿠키는 지운다. Redis family 삭제가 실패하면 그 family는 TTL까지 남지만, 쿠키가 지워진 브라우저에서는 쓸 수 없다.
- 강제 로그아웃: 4의 규칙대로 비밀번호 변경은 막고, 정지와 탈퇴는 진행한다.
- 시간 제한은 속도 제한과 같은 200ms다. 같은 서버의 컨테이너라 보통 1ms 안에 답한다.

### 12. 전환 방법: 세션과 함께 발급

- T3부터 로그인하면 세션과 ACCESS 쿠키를 함께 받는다. 토큰 필터는 ACCESS가 있으면 그것으로, 없으면 지금처럼 세션으로 인증한다.
- 이미 세션이나 로그인 유지 쿠키로 로그인한 사용자: 세션으로 인증된 요청에 ACCESS 쿠키가 없으면 그 응답에 ACCESS를 발급한다(T4부터는 REFRESH family도 만든다). 아무도 강제로 로그아웃되지 않는다. 이때 `auth_time`은 세션에 기록된 로그인 시각을 쓰고, 로그인 유지 쿠키로 자동 로그인한 세션은 로그인 시각이 없으므로 "최근 로그인 아님"으로 둔다.
- 로그인 유지 쿠키(`SnowthingRememberMeServices`)는 T7까지 계속 발급하고 읽는다. T3~T6 중 어느 PR을 되돌려도 사용자는 세션과 로그인 유지 쿠키로 로그인된 채 남는다.
- 기능 플래그 `snowthing.auth.token.enabled`(기본 꺼짐)를 T3에 둔다. 끄면 토큰을 발급하지도 읽지도 않는다.

### 13. 일정 (T3~T7)

| 티켓 | 내용 | 비고 |
|---|---|---|
| T3 (IKA-134) | ACCESS 발급과 검증, 세션과 병행, 세션 사용자에게 ACCESS 발급 | 플래그 기본 꺼짐 |
| T4 | 리프레시(Redis), 회전과 재사용 감지, 로그아웃, `MemberAuthRevoker` | |
| T5 | 프론트 공통 요청 함수, 재발급 후 재시도 | 86곳 교체 |
| T6 | 채팅과 소셜 로그인 전환, point-service 공개키 직접 검증 | |
| T7 | 세션과 로그인 유지 제거 | 며칠 운영 확인 뒤 머지 |

### 14. JWT 라이브러리: spring-security-oauth2-jose

지금 `build.gradle`에는 JWT 라이브러리가 없다. 봇 위임 토큰(`BotDelegationTokenService`)은 HS256을 직접 짰다. 사용자 인증 전체를 직접 짠 암호 코드에 맡기지 않기로 하고 Nimbus를 쓴다. 들여오는 방법이 셋이다.

| 선택지 | 장점 | 단점 |
|---|---|---|
| A. `spring-boot-starter-oauth2-resource-server` | `oauth2ResourceServer()` 설정 한 줄로 검증 필터까지 생긴다 | 기본 필터(`BearerTokenAuthenticationFilter`)가 Authorization 헤더를 읽어 봇 위임 필터, API 토큰 필터와 순서를 맞춰야 한다. 결과 주체가 `JwtAuthenticationToken`이라 `CustomUserDetails`로 바꾸는 변환기가 또 필요하다. 발급(서명)은 해 주지 않는다 |
| B. `spring-security-oauth2-jose`만 (Nimbus를 함께 가져옴) | `NimbusJwtEncoder`(발급)와 `NimbusJwtDecoder`(검증)를 우리 필터 안에서 부른다. `exp`, `nbf`의 시계 오차 허용, `iss`, `aud` 검증기, `kid`로 키 고르기(JWK 집합)가 들어 있다. 버전을 Spring Boot가 관리해 보안 패치가 Boot 업그레이드와 함께 온다 | 쿠키에서 토큰을 꺼내 회원을 읽는 필터는 직접 쓴다(어차피 2번 결정 때문에 써야 한다) |
| C. `nimbus-jose-jwt`만 | 의존성이 가장 작다. Nimbus API를 직접 다룬다 | `exp`, `iss`, `aud` 검증과 시계 오차, `kid` 선택을 직접 짜야 한다. 빠뜨리기 쉬운 부분이 바로 이것들이다 |

선택: B. 우리 구조는 "쿠키에서 꺼내 검증하고 회원을 읽어 `CustomUserDetails`를 만든다"라서 리소스 서버 필터(A)가 해 주는 일이 거의 없고, 오히려 Bearer 헤더 함정을 다시 연다. C는 의존성 하나를 아끼는 대신 검증 규칙을 손으로 짜야 해서 "왜 라이브러리를 쓰는가"의 이유가 사라진다. point-service도 같은 모듈의 `NimbusJwtDecoder`를 공개키로 만들어 쓴다. point-service도 내부 API에 `Bearer` 서비스 토큰을 쓰므로 사용자 토큰은 쿠키에서만 읽는다.

## 검토한 대안 (채택하지 않음)

T1 초안과 2026-12-04 수정본에 있던 안이다. 이 문서의 확정 내용이 이들을 대체한다.

| 안 | 내용 | 채택하지 않은 이유 |
|---|---|---|
| DB `persistent_logins` 확장 | 지금 로그인 유지 표를 리프레시 저장소로 넓힌다(T1 첫 초안) | 멘토님 요구사항("리프레시랑 액세스 토큰, 데이터베이스 쓰지 말게")에 어긋난다. 표는 T7 뒤 별도 마이그레이션으로 지운다 |
| 완전 무상태 JWT 리프레시 + `auth_revoked_at` | 리프레시도 서명 토큰으로 두고 저장하지 않는다. 회원 행의 `auth_revoked_at`으로 전체 무효화만 한다 | 옛 리프레시를 무효로 만들 수 없어 회전이 의미가 없고, 재사용 감지가 불가능하다. 기기 하나만 로그아웃할 수 없다. 털린 리프레시는 만료까지 쓰인다. 그래서 리프레시 수명을 14일로 줄이고 슬라이딩을 하지 않는 안이 함께 붙어 있었는데, 그러면 2주마다 모두 다시 로그인한다. Redis가 이미 운영에 있어 이 안의 장점(저장소 0개)이 작아졌다 |
| HS256 | 대칭키 하나로 서명과 검증 | point-service가 사용자 토큰을 직접 검증하려면 같은 비밀값을 나눠 가져야 한다. 그러면 point-service도 토큰을 위조할 수 있고, 한 곳만 털려도 모든 서비스가 위험하다 |
| 리프레시 14일, 절대 상한 90일 | 초안의 수명안 | 14일은 무상태 안과 짝이었다. 90일 상한은 회전과 재사용 감지가 있으면 얻는 것이 적고, 계속 쓰는 사용자를 석 달마다 로그아웃시킨다 |
| Authorization 헤더 + 메모리 보관 | 액세스를 자바스크립트 메모리에 두고 헤더로 보낸다 | 봇 위임 필터가 `Bearer` 헤더를 먼저 가로챈다. 프론트 86곳 이상에 헤더를 붙여야 하고, 브라우저 WebSocket API는 헤더를 못 붙인다. XSS가 나면 메모리의 토큰을 읽어 간다 |
| localStorage | 토큰을 localStorage에 둔다 | XSS 한 번에 장기 토큰까지 털린다 |
| 가입 대기 프로필 암호화 쿠키(AES-GCM) | 서버 상태 없이 쿠키에 둔다 | Redis가 생겨 이점이 줄었다. 이메일이 브라우저로 나가고 키가 하나 는다 |
| Spring Session Redis | 세션 저장소만 Redis로 옮긴다 | 바꿀 코드는 가장 적지만 멘토님이 "세션을 위해 Redis를 세우는 것보다 토큰"을 선호했다. point-service가 사용자를 직접 확인하는 길도 열리지 않는다 |

## 구현 때 주의할 함정 (조사 결과)

| 함정 | 어디 | 대응 |
|---|---|---|
| `Bearer` 헤더를 봇 위임 필터가 가져간다 | `BotDelegationAuthenticationFilter`, point-service `ServiceTokenInterceptor` | 사용자 토큰은 쿠키로만 받는다. 헤더 전달로 바꾸려면 먼저 `aud`나 접두사로 토큰 종류를 나눠야 한다 |
| Next.js 서버 컴포넌트가 쿠키 이름으로 로그인을 짐작한다 | `frontend/app/lib/sessionCookie.server.ts`(F5) | T5에서 `SNOWTHING_ACCESS`를 목록에 더한다. ACCESS 쿠키 Max-Age를 리프레시와 같게 두어 JWT가 만료돼도 쿠키는 남게 한다. T7에서 옛 이름을 뺀다 |
| 공통 함수를 거치지 않는 직접 `fetch` 86곳 | 52개 파일(F2) | T5에서 모두 공통 요청 함수로 바꾼다. 하나라도 빠지면 그 화면은 15분마다 로그아웃된 것처럼 보인다. `rg 'fetch\('`로 남은 곳이 없는지 PR에서 확인한다 |
| JWT 라이브러리가 없다 | `backend/build.gradle` | 14의 B. `spring-security-oauth2-jose` |
| REFRESH 쿠키가 로그아웃 주소에 실리지 않는다 | Path=`/api/v1/auth/refresh` | 로그아웃은 ACCESS의 `sid`로 처리(1). 만료된 ACCESS도 서명이 맞으면 `sid`를 읽는다 |
| 관리자 지정 직후 일반 수명 family가 남는다 | 6 | 관리자 지정, 해제 때 강제 로그아웃(4)으로 family를 지운다 |
| 차가운 JVM의 첫 Redis 연결이 200ms를 넘는다 | `06_rollout_record.md` 8장 | 속도 제한은 MySQL로 넘어가 티가 안 났지만 재발급은 실패로 보인다. T4에서 기동 때 연결을 미리 맺는다 |

## 토큰을 쓰는 이유

| 이유 | 맞는가 | 반론 |
|---|---|---|
| 인증 상태를 JVM 메모리에서 뺀다. 지금은 세션, 회원별 세션 목록, 채팅 폐기 목록이 모두 서버 한 대의 메모리에 있어 백엔드를 두 대로 늘리면 강제 로그아웃이 다른 서버의 세션을 못 끊는다 | 맞다. 회원 상태는 메인 DB 회원 행에, 리프레시는 Redis에 있어 서버를 늘려도 그대로 동작한다 | 같은 문제를 Spring Session Redis로도 푼다. 의존성이 이미 있고 바꿀 코드가 훨씬 적다 |
| 서비스 간 신원 전달 | T6부터 맞다 | point-service가 공개키로 사용자 토큰을 직접 검증하면 "서비스마다 서명만 검증"이 실제로 성립한다. 그 전까지는 백엔드 중계(P5)라 사용자 토큰을 검증하는 서비스가 하나뿐이다 |
| 배포하면 세션이 사라진다 | 일부만 맞다 | 지금은 로그인 유지 쿠키가 다시 로그인시켜 사용자는 거의 못 느낀다. 전환 이유로 약하다 |
| 앱이나 외부 클라이언트 | 지금 계획 없음 | 이유로 쓰지 않는다 |
| 학습과 면접 | 맞다 | 이것만으로는 설계 근거가 아니다. 대가(액세스 회수 불가, 프론트 재발급 처리, Redis 의존)를 설명할 수 있어야 한다 |

### point-service 공개키 직접 검증 (T6)

- 흐름: Nginx가 `/api/v1/points/**`를 point-service로 넘긴다. 같은 출처라 ACCESS 쿠키가 그대로 실린다. point-service는 공개키로 서명, `kid`, `iss`, `aud`, `exp`를 검증하고 `sub`로 자기 스키마의 잔액을 읽는다.
- 한계: point-service는 메인 DB 회원 행을 읽을 수 없어 정지를 모른다. 읽기 전용 잔액 조회라 최대 15분 늦게 막혀도 피해가 작다. 쓰기 API(차감)를 열면 이 한계를 다시 다룬다(그때는 백엔드가 차감을 요청하는 `00_plan.md` "다음 단계" 구조라 사용자 토큰을 직접 받지 않는다).
- 지금의 백엔드 중계(`GET /api/v1/members/me/points` → 내부 API, 단기 서비스 토큰)는 직접 경로가 운영에서 확인될 때까지 둔다.
- 쓰기 API가 생기면 point-service에도 CSRF 검사가 필요하다. 지금은 조회만이라 필요 없다.

## PR별 계획 (T3~T7)

모두 main 대상이다. 각 PR은 따로 되돌릴 수 있어야 한다.

### T3 (IKA-134) 액세스 토큰 발급과 검증 (세션과 병행)

- 바꿀 파일
  - 새로: `AccessTokenService`(ES256 발급, 검증, `kid`), `AccessTokenAuthenticationFilter`(ACCESS 쿠키를 읽어 회원을 조회하고 컨텍스트를 채움), 토큰 설정 프로퍼티(키 목록, 서명 `kid`, 쿠키 이름, 수명)
  - `SecurityConfig`: 필터를 봇 위임 필터 뒤에 추가. 토큰이 없으면 세션으로 넘긴다
  - `AuthController.login`, `OAuth2AuthController.establishAuthenticatedSession`: 세션 처리 뒤 ACCESS 쿠키 발급(`auth_time` 포함)
  - 세션 사용자 이전: 세션으로 인증된 요청에 ACCESS가 없으면 발급(12)
  - `ErrorCode`: `TOKEN_EXPIRED`
  - `application.yml`, `compose.prod.yml`, `scripts/lib/prod-secrets.sh`: 서명 개인키와 `kid`, 기능 플래그(`snowthing.auth.token.enabled`, 기본 꺼짐)
  - `build.gradle`: `spring-security-oauth2-jose`
- 마이그레이션 없음.
- 되돌리기: 플래그를 끄면 쿠키를 발급하지도 읽지도 않는다. 세션은 그대로라 로그인이 깨지지 않는다.
- 보안 테스트: 토큰 없음(공개 API 200, 보호 API 401), 만료(401 `TOKEN_EXPIRED`), 서명 위조, `alg: none`, `HS256`으로 바꾼 토큰(알고리즘 혼동), 다른 키로 서명, 모르는 `kid`, 옛 `kid`와 새 `kid` 동시 허용, `aud`와 `iss` 불일치, 정지된 회원, 탈퇴 회원, 관리자 해제 직후 관리자 API 403, 토큰 쿠키가 있어도 CSRF 없는 POST는 403, 봇 위임 토큰과 API 토큰 경로 회귀, 세션 로그인 회귀, 세션 사용자에게 ACCESS가 한 번만 발급되는지.

### T4 재발급과 로그아웃

- 바꿀 파일
  - 새로: `RefreshTokenService`(로그인 유지 규칙 이식, Redis Lua 회전 스크립트), `POST /api/v1/auth/refresh`, `MemberAuthRevoker`
  - Redis: 이미 있는 연결 설정을 쓴다. 키 접두사 `auth:`. 기동 때 연결을 미리 맺는다
  - `MemberSessionRegistry.invalidateAll` 호출처 9곳: 세션 무효화와 함께 `MemberAuthRevoker` 호출
  - 로그아웃 처리기: `sid`로 family 삭제, 두 토큰 쿠키 삭제
  - 로그인 두 곳: REFRESH 쿠키 발급. 로그인 유지 쿠키도 T7까지 함께 발급
- 되돌리기: 재발급 엔드포인트만 꺼도 액세스 만료 뒤 세션과 로그인 유지 쿠키로 계속 로그인된다.
- 보안 테스트: 리프레시 없음, 모르는 family, 위조 secret, 회전 뒤 새 토큰 동작, 60초 안 바로 전 토큰 허용(회전 없음), 60초 밖 바로 전 토큰이면 회원 전체 삭제, 두 단계 전 토큰이면 회원 전체 삭제, 동시 재발급 두 건 중 하나만 회전, 로그아웃한 family 재발급 거절, 비밀번호 변경 뒤 다른 기기 재발급 거절, 비밀번호 변경 중 Redis 장애면 503, 정지 회원 재발급 거절, 관리자 유휴 60분과 절대 8시간, 일반 회원 30일 슬라이딩 연장, Redis 장애 때 로그인은 ACCESS만 발급, Redis에 secret 원문이 없음.
- 구현 메모 (IKA-136, 2026-12-11)
  - 엔드포인트: `POST /api/v1/auth/refresh`. 성공 204와 새 쿠키, 다시 로그인이 필요하면 401 `AUTH_020`과 두 쿠키 삭제, Redis에 닿지 못하면 503 `AUTH_023`. 플래그가 꺼져 있으면 404.
  - 회전은 Lua 스크립트 하나(`RefreshTokenStore.ROTATE`)가 결과 넷(rotated, grace, reused, invalid)을 정한다. 관리자 TTL은 min(유휴 60분, 처음 발급 + 8시간 - 지금)으로 회전마다 다시 건다.
  - 유예(grace)는 새 액세스만 내리고 리프레시 쿠키는 내리지 않는다.
  - 현재도 바로 전도 아닌 secret은 위조와 오래된 토큰을 구분할 수 없어 둘 다 재사용으로 본다. 지금 로그인 유지 쿠키와 같은 규칙이다.
  - `MemberAuthRevoker`는 `MemberSessionRegistry.invalidateAll` 안에서 부른다. 호출처 9곳을 하나씩 고치지 않고 한 곳에서 묶었다. 비밀번호 변경과 재설정은 서비스 트랜잭션 안에서 `revokeAllOrThrow`를 먼저 불러, Redis가 실패하면 503과 함께 비밀번호 변경도 되돌린다.
  - 채팅 연결 끊기는 아직 세션 id 기준이라 `invalidateAll`의 세션 처리가 맡는다. 회원 기준 끊기는 채팅이 토큰으로 붙는 T6에서 옮긴다.
  - 기동 때 Redis 연결 미리 맺기: `RedisConnectionWarmup`. 토큰이나 Redis 속도 제한이 켜져 있을 때만 PING 한 번, 실패해도 기동은 막지 않는다.

### T5 프론트 전환

- 바꿀 파일: `app/lib/csrfFetch.ts`와 `app/lib/http.ts`를 합친 공통 요청 함수(401 `TOKEN_EXPIRED`면 single-flight 재발급 후 한 번 재시도), 직접 `fetch`하는 52개 파일 86곳을 공통 함수로 교체, `app/lib/viewer.ts`, `app/lib/sessionCookie.server.ts`(`SNOWTHING_ACCESS` 추가), `components/SiteChrome.tsx` 로그아웃
- 되돌리기: 프론트만 되돌리면 재발급을 안 할 뿐, 백엔드 세션이 살아 있어 로그인은 유지된다.
- 검증: `npm run lint`, `npm run build`, 액세스 수명을 1분으로 줄인 로컬에서 글쓰기, 쪽지, 관리자 화면이 끊기지 않는지 직접 확인, 탭 두 개 동시 재발급, 숨긴 글과 문의글이 만료된 ACCESS로도 404가 나지 않는지.
- 구현 메모 (IKA-137, 2026-12-11)
  - 공통 함수는 `app/lib/csrfFetch.ts`의 `apiFetch`다. 요청(CSRF, 재발급, 재시도)은 이 파일, 응답 해석(`readApiError`, `getJson`)은 `http.ts`에 그대로 두었다. 두 파일을 하나로 합치면 import 54곳이 함께 바뀌어 이름만 맞추는 변경이 커진다. `csrfFetch`는 `apiFetch`의 다른 이름으로 남겼다.
  - 재발급은 401이면서 코드가 `AUTH_022`일 때만 한다. 토큰이 없거나 위조인 401(`AUTH_020`)은 재발급하지 않는다. 재발급이 실패하면 원래 401을 돌려줘 화면의 기존 처리가 돈다. 재시도는 한 번뿐이다.
  - 바꾼 곳: 브라우저에서 우리 API를 부르는 직접 `fetch` 51개 파일 80곳. 남긴 곳은 서버에서만 도는 코드(`server-only`, 서버 컴포넌트, sitemap, OG 이미지, 스트림 프록시)와 우리 API가 아닌 정적 파일(카탈로그 CDN, 슬로프 맵 JSON)이다.
  - 알려진 한계: 공개 API(글 목록 등)는 액세스가 만료돼도 401이 아니라 비회원 응답(200)을 준다. 같은 화면의 내 정보 조회가 401을 받아 재발급하므로 다음 요청부터는 회원 응답이지만, 그 화면의 첫 공개 조회는 비회원으로 그려질 수 있다. 세션이 있는 동안(T7 전)은 세션이 가려 드러나지 않는다. T7 전에 다시 본다.

### T6 채팅, 소셜 로그인, point-service 직접 검증

- 바꿀 파일: `ChatHandshakeInterceptor`(세션 id 대신 `sid`), `ChatConnectionRegistry`, `ChatSessionRevocationRegistry`, `ChatController`, `components/LiveChatSection.tsx`(재연결 전 재발급), `OAuth2AuthController`(state 서명 쿠키, 가입 대기 Redis), `SocialLinkReauthService`와 `RecentAuthentication`(`auth_time`), point-service 사용자 토큰 검증과 `/api/v1/points/me`, Nginx 경로
- 되돌리기: 채팅, 소셜, point-service를 서로 다른 커밋으로 나눠 하나씩 되돌릴 수 있게 한다. 세션이 살아 있어 되돌려도 로그인은 유지된다.
- 보안 테스트: 토큰 없이 핸드셰이크(비회원 연결, 회원 기능 거절), 만료 토큰 핸드셰이크, 위조 토큰, 다른 Origin 핸드셰이크 거절, 로그아웃 뒤 SEND 거절, 강제 로그아웃 뒤 연결 끊김, state 위조, state 재사용, 다른 공급자 콜백, 만료 state, state 쿠키 변조, 연결 시작 회원과 콜백 회원 불일치, 가입 대기 id 위조와 만료, 가입 대기 두 번 사용, 최근 로그인 10분 경계, point-service가 위조 토큰과 다른 키 토큰과 만료 토큰을 거절, point-service가 `Bearer` 사용자 토큰을 받지 않음.

- 구현 메모 (IKA-138, 2026-12-11)
  - 커밋 셋으로 나눴다(소셜, 채팅, point-service). 하나씩 되돌릴 수 있다.
  - 소셜: state 목록은 HMAC-SHA256 서명 쿠키 `SNOWTHING_OAUTH_STATE`(Path `/api/v1/auth/oauth2`, 10분). 키 `snowthing.auth.oauth-state.key`가 비면 이메일 인증 비밀값에서 용도 문자열로 파생해 새 환경 변수가 필요 없다. 서버가 기억하지 않으므로 콜백이 쓴 state를 뺀 쿠키를 다시 내려 재사용을 막는다. 쓰기 전 쿠키를 재생하는 경우는 막지 못하지만 제공자의 인가 코드가 한 번만 쓰여 로그인으로 이어지지 않는다.
  - 소셜 가입 대기: Redis `auth:oauth-pending:{id}` 10분, 쿠키 `SNOWTHING_OAUTH_PENDING`에는 id만. 가입 완료는 `GETDEL`로 한 번만 꺼내고, 닉네임 중복 같은 검증 실패면 남은 시간만큼 되돌려 놓는다(다시 처음부터 하지 않게). Redis 장애면 신규 소셜 가입만 503 `AUTH_023`.
  - 재인증은 이미 `auth_time`을 보고 있었다(T3). 10분 경계 테스트만 더했다.
  - 채팅: 핸드셰이크 요청에도 토큰 필터가 돌아 Principal이 정해진다. 유효한 액세스 토큰이 지금 회원의 것이면 연결 속성 `tokenSid`에 sid를 담는다. 로그아웃은 sid로 그 연결을 끊고 폐기 목록에 sid를 넣어, 끊기 전에 도착한 SEND도 거절한다. `MemberAuthRevoker`가 회원 기준으로도 끊는다. 세션 연결은 T7까지 세션 id 그대로다.
  - 프론트 채팅은 다시 붙기 전에 재발급을 한 번 시도한다(첫 연결은 하지 않음).
  - point-service: 잔액 표가 회원 내부 id 기준이라 액세스 토큰에 `mid`(회원 내부 id) 클레임을 더했다. 2장의 "클레임 8개"에 하나가 는다. 대안은 point-service에 공개 ID 열을 더하고 기존 행을 채우는 것(포인트 DB 마이그레이션과 운영 데이터 보정)이었다. 내부 id는 비밀이 아니고 토큰은 HttpOnly 쿠키라 본인만 본다. 배포 전에 받은 토큰에는 `mid`가 없어 최대 15분 동안 이 경로가 401이고, 재발급하면 붙는다.
  - point-service는 `SNOWTHING_ACCESS` 쿠키만 읽고 Authorization 헤더는 읽지 않는다. 만료된 진짜 토큰이면 401 `AUTH_022`, 그 밖은 `AUTH_020`이라 T5 공통 요청 함수의 재발급 규칙이 그대로 맞는다.
  - Nginx 설정은 저장소에 없다(서버에만 있음). `/api/v1/points/` 경로를 point-service(127.0.0.1:8081)로 넘기는 location은 운영 반영 때 따로 넣는다.

### T7 세션 제거

- 바꿀 파일: `SecurityConfig`(`STATELESS`, 세션 고정과 rememberMe 제거, `RequestAttributeSecurityContextRepository`), `SnowthingRememberMeServices`, `RememberMeSessionRegistrationFilter`, `MemberSessionRegistry` 삭제, `AuthController`와 `OAuth2AuthController`의 세션 코드, `AuthService.ensureStillActive` 정리, `application.yml` 세션 설정, `build.gradle`의 `spring-session-data-redis`, 세션 기반 테스트 20개 파일, 프론트 `sessionCookie.server.ts`의 옛 쿠키 이름
- 남길 것: 로그아웃 때 `JSESSIONID`와 `SNOWTHING_REMEMBER_ME` 쿠키 삭제는 한동안 남겨 옛 쿠키를 청소한다. `persistent_logins` 표 삭제는 몇 주 뒤 별도 마이그레이션으로 한다.
- 되돌리기: 이 PR을 되돌리면 세션 코드가 돌아오고 토큰도 계속 동작한다. 다만 T7 배포 뒤 로그인한 사용자는 세션과 로그인 유지 쿠키가 없어 되돌린 직후에도 토큰으로만 로그인된다. 머지 전 며칠 동안 토큰 경로만으로 문제가 없는지 운영 로그로 확인한다.
- 보안 테스트: 응답에 `JSESSIONID`가 생기지 않음, 세션 쿠키만으로는 인증 안 됨, T3~T6 보안 테스트 전체 재실행.
- 구현 메모 (IKA-139, 2026-12-11)
  - 토큰 플래그는 기본 켜짐이고 끌 수 없다. 꺼져 있으면 아무도 로그인할 수 없으므로 `TokenAuthConfig`가 기동을 막는다. compose 기본값도 true로 바꿨다. 되돌릴 때는 플래그가 아니라 이 PR을 되돌린다.
  - 강제 로그아웃 호출처는 `MemberAuthRevoker.revokeAll`을 바로 부른다. 비밀번호 변경과 재설정은 T4부터 서비스 트랜잭션 안의 `revokeAllOrThrow`가 맡아 컨트롤러 호출을 지웠다.
  - 로그인 직후 정지 재확인(`ensureStillActive`)은 남겼다. 순서는 토큰 발급 뒤 재확인이고, 실패하면 방금 만든 family를 지우고 두 쿠키를 지운 뒤 그대로 403이다. 정지 처리가 토큰을 지운 뒤 발급이 끝나는 순서를 잡기 위해서다.
  - T5에서 찾은 한계(만료 토큰으로 공개 API를 부르면 비회원 200)를 응답 헤더 `X-Snowthing-Token-Expired: 1`로 풀었다. 필터가 서명은 맞고 만료만 된 토큰을 보면 응답 코드와 상관없이 붙인다. `apiFetch`는 이 헤더를 보면 같은 single-flight 재발급을 한다. 조회(GET 등)는 재발급 뒤 한 번 다시 보내고, 쓰기는 이미 처리됐을 수 있어 다시 보내지 않고 재발급만 해 둔다. CORS 노출 헤더에도 넣었다.
  - 채팅 연결은 HTTP 세션 id를 더 이상 담지 않는다. 로그아웃은 sid, 강제 로그아웃은 회원 기준으로 끊는다. 핸드셰이크 인터셉터는 세션 속성을 옮기던 `HttpSessionHandshakeInterceptor` 대신 `HandshakeInterceptor`를 직접 구현한다.
  - `RecentAuthentication`은 토큰의 `auth_time`만 본다.
  - 리뷰 반영: 만료 토큰으로 온 쓰기(인증 주소 `/api/v1/auth/**` 제외)는 필터가 401 `AUTH_022`로 끊는다. 공개 쓰기(비회원 신고, 캐릭터 테스트 결과 등)가 비회원으로 성공해 계정과 이어지지 않는 일을 막는다. 만료 표시 응답은 `Cache-Control: no-store`로 고정하고(컨트롤러의 `public, max-age`를 막음) 프론트 재시도는 `cache: "no-store"`로 보낸다
  - 배포 순간 로그아웃 범위: 토큰 플래그를 켠 2026-12-10 23:22 KST 뒤로 한 번도 접속하지 않아 토큰 family가 없는 로그인 유지 쿠키(30일) 사용자는 T7 배포 순간 로그아웃되고 한 번 다시 로그인해야 한다. 그 뒤 접속한 사용자는 세션 요청에서 토큰을 받아(T3 전환) 영향이 없다. 로그인 유지 쿠키는 마지막 접속부터 30일이라 2027-01-09 23:22 KST 뒤에 배포하면 이런 사용자가 0명이다
  - 받아들인 한계: 정지 뒤 15분 안에 해제하면 정지 전에 받은 액세스가 남은 시간 동안 다시 통한다. 리프레시는 정지 때 지웠으므로 그 뒤에는 다시 로그인해야 한다. 세션 시절에는 정지가 세션을 영구히 끊었다. 줄여야 하면 4장의 `auth_revoked_at` 안을 쓴다.

## 구현 전에 확인할 것

- 저장소 변수 `NEXT_PUBLIC_API_BASE_URL`이 화면과 같은 출처인지(F10). 다르면 SameSite=Lax 쿠키 전제가 깨진다.
- Cloudflare 캐시 규칙이 `/api/*`와 `Set-Cookie` 응답을 캐시하지 않는지(I2). 재발급 응답이 캐시되면 다른 사람에게 토큰 쿠키가 갈 수 있다.

## 변경 이력

- 2026-11-30: 첫 작성(T1)
- 2026-12-04: 멘토링 반영(PR #216 수정)
  - 결정 3: 리프레시 토큰을 DB(`persistent_logins` 확장)에 두는 제안을 버렸다. 완전 무상태 JWT와 Redis 두 안의 대가를 정리하고 결정은 사용자에게 남겼다
  - 결정 5: HS256에서 ES256으로. 계획서 결정 9와 맞춤
- 2026-12-09: 결정 확정(T2, 사용자 결정). main 병합(MSA 운영 반영, Redis #229 반영 뒤)
  - 리프레시는 Redis의 불투명 값, 30일 슬라이딩, 절대 상한 없음. 관리자 유휴 60분, 절대 8시간. 회전과 재사용 감지, 60초 유예 유지
  - 무상태 JWT 리프레시와 `auth_revoked_at`, HS256, 14일 리프레시와 90일 상한, 가입 대기 암호화 쿠키는 "검토한 대안"으로 옮겼다
  - 강제 로그아웃은 Redis의 회원 토큰 삭제와 채팅 연결 끊기. 비밀번호 변경은 Redis 삭제가 실패하면 진행하지 않는다
  - ACCESS 쿠키 Max-Age를 리프레시와 같게 두어 로그아웃(`sid`)과 프론트 서버 컴포넌트의 로그인 짐작(F5)을 해결. 표시 쿠키 안은 뺐다
  - JWT 라이브러리는 `spring-security-oauth2-jose`
  - 세션 사용자는 다음 요청에서 토큰을 받는다(강제 로그아웃 없음). T3는 IKA-134, point-service 직접 검증은 T6
- 2026-12-11: T4(IKA-136) 구현 메모 추가
- 2026-12-11: T5(IKA-137) 구현 메모 추가
- 2026-12-11: T6(IKA-138) 구현 메모 추가, 액세스 토큰에 `mid` 클레임 추가
- 2026-12-11: T7(IKA-139) 구현 메모 추가, 토큰 플래그 끄기 금지, 만료 표시 헤더
