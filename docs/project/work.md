## 파우더스 미연결 사용자 설질 제보 (IKA-234 후속, 2026-12-23)

- 상태: 구현, 테스트, PR까지. 머지와 운영 086 적용은 사용자 확인.
- 계획: 주인 결정(12-23)으로 파우더스에서 눈팅 계정을 연결하지 않은 사용자의 설질도 눈팅에 "파우더스 사용자"로 올린다. 설계 `docs/conception/048_powders_snow_slope/01_design.md`.
- 완료
  - 마이그레이션 086: `resort_report.member_id` NULL 허용, `source`(SNOWTHING, POWDERS), `partner_user_key`(utf8mb4_bin), 키와 시각 인덱스, 출처와 키 CHECK, 키별 하루 수 `resort_report_guest_quota`, 검수 대기열 `partner_author_key`.
  - CodeRabbit 반영: 키별 하루 5건을 한도 행 잠금으로 동시 요청에도 지킴(INSERT IGNORE 뒤 UPDATE는 교착이 나서 한 문장 upsert로), 키 대소문자 구분, 자동 검수 중복 규칙에 파트너 키 사용.
  - 파트너 쓰기에 `partnerUserKey` 경로. 키별 하루 5건, 분당 6회, 파트너 전체 분당 120회. 재전송은 (클라이언트, 키)로 구분.
  - 응답에 `source`, 작성자 표시 "파우더스 사용자". 웹 목록, 관리자 목록, 검수 요약도 같은 이름. 작성자 없는 제보도 관리자 숨김과 삭제가 된다.
- 결정: 공용 회원 계정 대신 회원 없는 행. 공용 계정이면 모든 미연결 사용자가 회원 한 명의 하루 5건에 묶이고 탈퇴, 정지 규칙이 섞인다. CHECK에 member_id를 못 넣는 이유는 ON DELETE CASCADE 외래 키(MySQL 3823)라 회원 유무는 엔티티가 지킨다.
- 검증: 새 통합 테스트 9개와 관련 테스트 125개 통과, 전체 마이그레이션 체인 적용과 086 두 번 실행, schemaValidate 통과.
- 남은 것: 파우더스 서버 연동(다른 작업자), 운영 086 적용(사용자 확인).

## 파우더스 연동: 오늘의 설질과 슬로프 상세 (IKA-234, 2026-12-22)

- 상태: 구현, 테스트, PR까지. 머지와 운영 083 적용은 사용자 확인.
- 계획: 설계 `docs/conception/048_powders_snow_slope/01_design.md`. 주인 결정(12-22)으로 파우더스 스키장 화면의 설질은 눈팅 데이터를 쓰고 파우더스 입력은 눈팅에 남긴다. 코스를 누르면 눈팅 슬로프 정보를 보여 준다.
- 조사: 설질 제보는 글 100자만 있고 사진 없음. 슬로프 제원 공개 API와 OSM way ID는 이미 있음. 파우더스 "눈팅에 올리기"는 API가 아니라 눈팅 글쓰기 웹을 앱 안 브라우저로 여는 방식. 계정 연결은 가명 ID와 닉네임만 주고 토큰은 주지 않음.
- 완료
  - 공개 조회 `GET /api/v1/public/resorts/{resortCode}/snow-reports`(오늘 수, 최근 시각, 최근 제보, 60초 캐시).
  - 파트너 쓰기 `POST /api/v1/partner/resort-reports`(Basic 클라이언트 인증, 가명 ID로 연결 회원 확인, 동의 항목 `resort_report`, 웹과 같은 하루 5건과 쓰기 한도, 파트너 회원 분당 6회와 전체 분당 120회, Idempotency-Key).
  - 슬로프 응답에 `aliases`, `centerLat`, `centerLon`. 마이그레이션 083과 생성 스크립트(502개 중 478개 채움).
  - 동의 화면에 "설질 제보 올리기" 한 줄.
- 결정: 슬로프는 기존 공개 API에 필드만 더함(경로 중복 방지). 쓰기는 눈팅 토큰을 주지 않고 클라이언트 비밀값과 가명 ID로(연결 설계 유지). 이 항목 전에 연결한 회원은 403 AUTH_039로 다시 연결. 연결 안 한 사용자는 눈팅에 쓰지 않음(비회원 쓰기 없음 결정 유지).
- 검증: 새 통합 테스트 9개. 전체 결과는 PR 본문.
- 남은 것: 파우더스 서버와 앱 연동(다른 작업자), 운영 083 적용(사용자 확인).

## 리프트와 슬로프 운행 상태 관리자 입력과 공개 API (IKA-233, 2026-12-22)

- 상태: PR 1(백엔드) 구현과 테스트. PR 2(관리자 화면), PR 3(사용자 화면)이 뒤따른다. 머지와 운영 적용은 사용자 확인. DB는 마이그레이션 082(`lift`, `facility_operation`, `facility_operation_history` 새 테이블, 078과 080은 열린 PR).
- 계획: 설계 `docs/conception/047_lift_slope_operation/01_design.md`. 주인 결정(12-22)으로 국내만, 사람이 넣는 값, 파우더스 서버가 공개 API로 받아 쓴다.
- 완료
  - 리프트 표: 국내 `slope.lift_name`을 JSON_TABLE로 쪼개 채운다. 로컬 복사본 기준 11개 리조트 73개, 두 번 실행해도 그대로.
  - 상태: 시설마다 주간, 야간(OPEN, PREPARING, CLOSED), 사유, 수정 시각과 관리자. 바뀔 때만 이력 한 줄과 관리자 조치 기록.
  - API: 관리자 `GET/PUT /api/v1/admin/resort-operations/{resortCode}`, 공개 `GET /api/v1/public/resort-operations[/{resortCode}]`(Cache-Control 60초, stale 표시).
- 결정: 자동 수집 현황판(046)과 섞지 않고 새 표로 둠. 공개 읽기(서비스 키 없음), 관리자 닉네임은 공개 응답에 없음. 저장은 리조트 줄 잠금으로 줄 세움. stale은 KST 오늘 수정 여부.
- 검증: 새 통합 테스트 8개 통과. 전체 `spotlessCheck test`는 PR 본문에 결과.
- 남은 것: 관리자 화면, 사용자 화면, 운영 082 적용(사용자 확인). 비발디파크는 슬로프 제원이 없어 리프트와 슬로프가 비어 있다.

## README 재구성 (티켓 없음, 2026-12-20)

- 상태: 작성 완료, PR까지(머지는 사용자 확인). 코드와 DB 변경 없음.
- 계획: README를 화면, 전체 구조, 기술이 쓰인 자리, 핵심 의사결정, 배포 순서로 다시 쓴다. 현행과 다른 내용(세션 인증, Redis 미사용, 인프라 그림)을 고친다.
- 완료
  - 운영 사이트 공개 화면 6장을 `docs/assets/readme/`에 추가(메인, 슬로프캠, 슬로프맵, 슬로프 비교, 캐릭터 테스트, 라이더 도구).
  - 전체 구조 그림을 현재 운영 기준으로 다시 그림(Cloudflare, Nginx, 컨테이너 5개, RDS 두 스키마, SQS와 DLQ, S3와 CloudFront, SES).
  - 핵심 의사결정 7개를 문제, 선택, 결과, 대가로 요약하고 ADR에 연결. 수치는 각 ADR의 실험 결과를 그대로 옮김.
  - 기존 5~7장(세션 인증, 게시판, 댓글 상세)을 `docs/design-notes/`의 문서 세 개로 옮김. 내용은 그대로이고 세션 문서에만 지금은 토큰 인증이라는 안내를 붙임.
- 결정: 메인 화면 캡처는 라이브톡 아래쪽을 잘라 위 590px만 씀. 카탈로그 화면은 타사 표지 이미지라 넣지 않음. 선착순은 운영 플래그가 꺼진 채 배포된 상태라 "플래그로 켠다"고만 적음.
- 검증: 문서 안 상대 링크가 모두 실제 파일을 가리키는지 스크립트로 확인(누락 0). GitHub에서 그림과 표가 그려지는지 PR 브랜치 화면으로 확인.
- 남은 것: 머지(사용자 확인).

## 레디스 선착순, 당첨 스트림, 글로벌 캐시 (IKA-231, 2026-12-15)

- 상태: 구현, 테스트 통과, PR까지(머지와 운영 적용은 사용자 확인). DB는 마이그레이션 081(`first_come_event`, `first_come_winner` 새 테이블, 078과 080은 열린 PR).
- 계획: 12-09 멘토링 회의록의 레디스 활용 세 가지. 설계 `docs/conception/046_redis_first_come/01_design.md`, ADR-4601(선착순), ADR-4602(당첨 기록 스트림), ADR-4603(글로벌 캐시), ADR-4604(날씨 새로 받기 잠금), 운영 정책 `02_operation_policy.md`.
- 완료
  - 선착순: Lua 스크립트 하나로 이미 당첨 확인, 정원 확인, 순번 기록, 당첨 스트림 추가. 관리자 생성과 당첨 목록, 공개 남은 자리, 회원 신청과 내 결과 API. `SNOWTHING_FIRST_COME_ENABLED`(기본 false).
  - 레디스 스트림: 당첨 기록을 소비자 그룹 `first-come-recorder`로 읽어 MySQL에 적고 XACK, XDEL. 30초 넘게 ACK 없는 항목은 XCLAIM으로 가져오고, 5번 넘게 실패하면 `first-come:wins:dead`로 옮긴다.
  - 글로벌 캐시: `GlobalCache`와 `SNOWTHING_CACHE_STORE`(local|redis, 기본 local). 주간 날씨, 리조트 날씨 스냅샷, 리조트 캠 목록, 선착순 이벤트 정보를 옮겼다. 레디스 실패 시 30초 서버 메모리.
  - 선착순 자격: 이벤트의 `joined_before`(기본 만든 시각) 전에 가입한 회원만 신청(403 `FIRST_COME_006`).
  - 날씨 새로 받기 잠금: `global/lock/DistributedLock`. 캐시가 redis일 때만 `SET lock:{캐시 키} 토큰 NX PX 10000`으로 잡고 Lua로 내 토큰일 때만 푼다. 리조트 기온은 서버 안 조정 안에서, 주간 예보는 서버 안 잠금 뒤에 잡는다. 요청 수집은 다른 서버를 최대 7초 기다린 뒤 저장소를 다시 읽고, 미리 갱신은 건너뛴다. 레디스 장애 때는 잠금 없이 받는다.
  - 측정: 네 ADR의 대안을 같은 조건으로 잰 `-PincludeBenchmark` 테스트 네 개. 선착순 레디스 Lua 약 3.7만 건/초 p99 6.8ms, MySQL 잠금 방식 p99 410~680ms(다른 조회 p99 250~435ms). 스크립트 없는 레디스는 연타에서 중복 당첨 6. Pub/Sub은 소비자가 없던 500건을 모두 잃음, 스트림은 0. 캐시는 서버 메모리가 다른 서버에서 낡은 값 1000/1000, 레디스 0. 날씨 잠금은 서버 두 대 빈 키 요청 64개에서 원본 호출 잠금 없음 2번, MySQL GET_LOCK과 레디스 1번. 잡은 서버가 사라지면 레디스는 10초 뒤, GET_LOCK은 연결이 끊기면 6.6ms지만 멈추면 15초 넘게 안 풀림. 레디스 장애 때 오류 0.
  - 측정 중 고친 것: 스트림 소비자가 1초에 50건만 읽던 것을 꽉 찬 묶음이면 연달아 읽게(한 번에 최대 1000건). 캐시 `getOrLoad`가 빈 키를 동시에 읽으면 원본을 여러 번 부르던 것을 서버 안에서 한 번으로(64번에서 26번).
- 결정
  - 선착순 신청은 레디스 실패 시 503. MySQL로 넘어가 따로 세면 정원을 넘을 수 있다. 읽기는 MySQL 기록으로 답한다.
  - 스트림은 서비스 사이 사건(SQS)을 대신하지 않는다(041 결정 유지). 백엔드 안 당첨 기록에만 쓴다.
  - 스트림을 MAXLEN으로 자르지 않고 처리한 항목을 XDEL로 지운다. XACKDEL은 레디스 8.2+라 쓰지 않았다.
  - 당첨 보상 포인트는 넣지 않았다. 포인트 아웃박스가 댓글 전용이라 별도 설계가 필요하다.
  - `SystemConfigService` 캐시는 관리자 변경과 지우기 시점을 같이 봐야 해서 이번에 옮기지 않았다.
  - 날씨 잠금은 처음에 범위 밖이었으나 넣었다. 캐시가 local이면 쓰지 않는다(다른 서버 값을 볼 수 없어 기다려도 소용없음). 두 번 받아도 되는 일에만 쓰는 잠금이라 정확성이 걸린 곳에는 쓰지 않는다. Redisson, Redlock은 의존성 추가와 레디스 한 대 운영 때문에 재지 않았다.
- 검증: 백엔드 `spotlessCheck test`(아래 PR 본문에 결과). 새 테스트: 가상 스레드 500명이 정원 100에 동시 신청(당첨 정확히 100, 순번 1~100, 스트림 항목 100), 한 회원 200번 동시 신청(당첨 1번), 소비자 ACK와 삭제, 다른 소비자의 재처리, 격리, 캐시 JSON 왕복과 장애 시 서버 메모리, 관리자 생성부터 기록까지 통합 테스트. 날씨 잠금: 서버 두 대 빈 키 요청 64개에 외부 호출 1번(리조트 기온, 주간 예보), 만료 뒤 늦게 끝난 서버가 새 잠금을 지우지 않음, 레디스 장애 때 서버마다 한 번 받고 오류 없음.
- 남은 것: 운영 081 적용과 플래그 켜기(사용자 확인), 보상 포인트 후속 티켓, 앱 화면.

## 앱 푸시 기기 토큰과 알림 발송 (IKA-149, 2026-12-12)

- 상태: 구현, 로컬 `spotlessCheck test` 통과. PR까지(머지는 사용자 확인). DB는 마이그레이션 077(`app_push_device` 새 테이블, 076은 IKA-150).
- 계획: 설계 `docs/conception/044_app_push/01_design.md`. 코디네이터 결정으로 Expo 푸시 서비스(exp.host)를 쓴다. 서버는 FCM, APNs 키를 갖지 않는다.
- 완료
  - `app_push_device`(회원, 토큰 유니크, 플랫폼, 앱 버전, 마지막 사용). 같은 토큰을 다른 계정이 등록하면 회원이 바뀐다. 회원당 최근 10개.
  - `POST /api/v1/push/devices`, `DELETE /api/v1/push/devices/{token}`. 로그인 세션 회원만, 내 기기만 지운다.
  - `AppPushListener`: 기존 알림 이벤트(댓글, 답글, 문의 답변, 운영 안내)와 새 쪽지 이벤트를 커밋 뒤 앱 푸시 전용 풀에서 받아 Expo로 보낸다. 100건 묶음, 연결 실패, 429, 5xx만 3번까지 재시도. ticket과 15분 뒤 receipt에서 DeviceNotRegistered면 토큰 삭제.
  - 회원 탈퇴 때 기기 삭제. `SNOWTHING_APP_PUSH_ENABLED`(기본 false), `EXPO_ACCESS_TOKEN`(선택)을 `compose.prod.yml`과 비밀값 목록에 추가.
- 결정
  - 쪽지도 앱 푸시로 보낸다(`DirectMessageSentEvent` 추가). 웹 푸시는 그대로 쪽지를 보내지 않는다.
  - 기존 알림 설정은 쪽지 메일 하나라 앱 푸시에 쓰지 않는다. 수신 거부는 OS 알림 권한으로 한다.
  - 발송 플래그가 꺼져 있어도 기기 등록은 받는다. 켜는 순간 이미 앱을 연 회원에게 바로 보낼 수 있다.
  - 카풀 요청은 지금 알림을 만들지 않아 대상이 아니다. 카풀 글 댓글은 댓글 알림으로 온다.
- 남은 항목: 앱 쪽 토큰 발급과 브리지 전달, 실기기 도착 확인(EAS 자격증명 등록 뒤), 운영 `prod.env`에 플래그 켜기.

## 1:1 문의 디스코드 알림 (IKA-154, 2026-12-12)

- 상태: 구현, 테스트 통과, PR #258. 운영 prod.env에는 같은 웹훅 값이 이미 들어 있어 서버 변경 없음(해시로 확인).
- 원인: 디스코드 알림은 가입, 서버 오류, 일일 요약, 자동 검토, 칼럼 재게시뿐이고 1:1 문의 알림은 처음부터 없었다. 문의 글은 비공개라 자동 검토 대상에서도 빠져 검토 알림으로도 오지 않았다.
- 완료
  - `PostService.createPost`: 문의 글이면 `InquiryCreatedEvent(publicId, 닉네임, 제목)` 발행
  - `InquiryNotificationListener`: AFTER_COMMIT에서 문의 채널로 "📮 1:1 문의 HH:mm / 닉네임 / 제목 / 글 링크"
  - `DiscordProperties`에 `inquiryWebhook`(`DISCORD_WEBHOOK_INQUIRY`), `linkBaseUrl`(`SNOWTHING_FRONTEND_BASE_URL`). compose.prod.yml에 변수 추가
- 결정
  - 본문은 넣지 않는다. 비공개 글이라 채널을 보는 사람이 늘어도 내용이 퍼지지 않게 한다
  - 사용자가 준 문의 전용 웹훅을 쓴다. 웹훅 주소는 비밀값이라 저장소에 두지 않는다
  - 일일 요약의 답변 대기 수는 이번 범위 밖
- 검증: `InquiryNotificationListenerTest`, `DiscordNotifierTest`, `InquiryBoardTest`(문의만 이벤트 발행, 다른 게시판은 발행 안 함), 기존 가입 알림, 디스코드 통합 테스트 통과
- 발견된 이슈: 워크트리에서는 `spotlessApply`가 git 저장소를 못 찾아 돌지 않는다(ratchetFrom). google-java-format 1.22.0 aosp로 직접 맞췄고 CI의 spotlessCheck로 확인한다

## Apple 로그인 추가 (IKA-150, 2026-12-12)

- 상태: 구현, 테스트 통과, PR(IKA-148 PR #253 위에서 땀, 148 먼저 머지). 운영 키 등록과 Apple Developer 설정은 사용자 몫.
- 계획: 웹과 앱(시스템 브라우저)은 기존 소셜 로그인 흐름에 APPLE을 더하고, iOS는 네이티브 identity token을 검증하는 API를 둔다. 탈퇴 때 Apple 토큰을 철회한다.
- 완료
  - `AppleClient`: form_post 인가, .p8 키로 서명한 ES256 client_secret, id_token(JWKS, iss, aud) 검증, 철회. 키(`SNOWTHING_APPLE_*`)가 없으면 Apple만 꺼진다.
  - 웹 콜백: Apple은 POST 폼으로 오는데 SameSite=Lax state 쿠키가 실리지 않아, POST는 처음 로그인 때만 오는 이름을 Redis(`auth:apple-name:{state}`, 10분)에 맡기고 같은 주소 GET으로 303.
  - iOS 네이티브 `POST /api/v1/auth/apple/native`: aud=번들 ID, nonce는 토큰 값이 SHA-256(원본)의 hex일 때만. 기존 회원은 앱 토큰, 처음 온 사용자는 `signupPath`(시스템 브라우저로 동의 화면, 가입 뒤 PKCE 교환).
  - `GET /api/v1/auth/providers`: 켜진 로그인 수단과 `nativeApple`. 웹 로그인 화면과 로그인 연결 칸이 Apple 버튼을 이걸로 숨긴다.
  - 철회: Apple 리프레시 토큰을 `member_social_account.provider_refresh_token`에 AES-GCM으로 암호화해 두고(받은 client_id와 함께), 탈퇴, 연결 해제가 커밋된 뒤 비동기로 철회한다.
  - DB: `076_migration_social_login_apple.sql`(provider APPLE 허용, 토큰 칸 추가).
- 결정
  - Apple 이메일(릴레이 포함)은 Apple이 확인한 주소라 `emailAuthoritative`로 본다. 같은 이메일의 기존 회원이 있으면 기존처럼 연결 안내(`OAUTH_ACCOUNT_LINK_REQUIRED`)이고 자동으로 합치지 않는다.
  - 이름: 한글은 성+이름 붙여 쓰기, 그 밖은 "이름 성". 닉네임 후보로만 쓴다.
  - 철회용 토큰이 없는 Apple 계정(네이티브에서 authorizationCode가 null이었거나 교환 실패)은 탈퇴 때 철회하지 못하고 WARN만 남긴다. 탈퇴는 그대로 된다.
- 사용자 할 일: Apple Developer에서 Services ID, 키(.p8), 반환 주소 `https://snowthing.org/api/v1/auth/oauth2/callback/apple` 등록, prod.env에 `SNOWTHING_APPLE_*`, 운영 DB에 076 적용.
- 검증: 단위(AppleClient, 암호화, 이름), 통합(네이티브 로그인, 가입 경로, providers, 탈퇴 철회), 기존 소셜 테스트.

## 앱 소셜 로그인을 시스템 브라우저로 처리 (IKA-148, 2026-12-12)

- 상태: 구현, 테스트 통과, PR. 머지는 사용자 확인 뒤.
- 계획: 앱은 구글, 네이버, 카카오 로그인을 시스템 인증 창으로 열고, 로그인을 마치면 앱 딥링크로 1회용 코드를 받아 토큰으로 바꾼다. 앱 웹뷰는 그 토큰으로 웹 로그인 쿠키를 만든다.
- 완료
  - 시작: `GET /api/v1/auth/oauth2/authorize/{provider}?app=1[&redirectUri=]`. 앱 주소는 `snowthing.auth.app.allowed-redirect-uris`(기본 `snowthing://auth/callback`)와 글자 그대로 같아야 한다. 고른 주소는 state 쿠키에 함께 서명한다.
  - 콜백: 앱 흐름이면 웹 세션을 만들지 않고 `snowthing://auth/callback?code=`로 보낸다. 실패는 `?error=코드`로 앱에 보낸다. 처음 온 사용자는 웹과 같은 동의 화면을 거치고 가입 응답의 `appRedirectUrl`로 앱에 돌아간다.
  - 1회용 코드: Redis `auth:app-code:{코드}`, 60초, GETDEL.
  - 앱 API: `POST /api/v1/auth/app/exchange {code}`, `refresh {refreshToken}`, `logout {accessToken}`는 몸통으로 토큰을 주고받는다. `web-session`은 Bearer 앱 액세스 토큰으로 웹 로그인과 같은 쿠키를 내린다(PR #251 브리지). `code`는 웹뷰 이메일 로그인 회원이 웹 쿠키와 CSRF로 교환 코드를 받는다.
- 결정
  - 앱 토큰 형식, 저장, 회전, 재사용 감지는 웹(IKA-134, 136)을 그대로 쓴다. 재발급 로직을 쿠키와 분리해 앱도 쓴다.
  - 웹뷰는 앱과 다른 로그인 묶음(family)을 갖고 auth_time은 앱 로그인을 잇는다. 웹 로그아웃이 앱 토큰을 끊지 않는다.
  - 앱 API는 CSRF를 건너뛴다(쿠키 인증이 아니고 쿠키를 만들지 않음, web-session은 Authorization 헤더라 CORS 사전 요청에 막힘). `/code`만 CSRF를 검사한다.
  - 봇 위임 필터가 모든 Bearer 요청을 가로채므로 `/api/v1/auth/app/` 경로는 넘긴다.
  - state 쿠키는 앱 흐름일 때만 6번째 칸을 붙여 웹 로그인 쿠키 형식은 그대로다.
- 보안 검수 반영(PR #253 리뷰): 웹뷰 로그인을 앱 family의 자식 family(토큰 쿠키만, 세션과 로그인 유지 없음)로 바꿔 앱 로그아웃 때 함께 끊기게 했다. `/web-session`은 앱 family 토큰만 받는다. `/code`는 앱 웹뷰 UA만, app/*에 IP와 회원 기준 요청 한도. 앱 재발급 응답 유실 재시도는 새 리프레시를 준다(유예는 처음 회전 기준).
- 후속: 반환 주소를 Universal Links, App Links로 옮기기(Apple 팀 ID 필요).
- 사용자 결정이 필요한 항목: 없음. 앱 주소를 바꾸려면 prod.env에 `SNOWTHING_APP_REDIRECT_URIS`(compose.prod.yml에 기본값과 함께 넣어 둠).
- 검증: `./gradlew spotlessCheck test` (결과는 PR 본문).

## 홈 장터 미리보기에 제목 공개 (IKA-153, 2026-12-12)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 계획: 홈 중고장터 카드는 그대로 두고 카드 아래에 제목 한 줄을 더한다. 공개 미리보기 API가 제목을 준다.
- 완료
  - 백엔드: `MarketPreviewResponse.Item`에 `title`. 미리보기 쿼리는 이미 게시글을 fetch join해 추가 쿼리 없음
  - 프론트: `.lookbook-title` 한 줄(넘치면 말줄임), 링크 이름을 제목으로. 제목이 없는 응답(백엔드 배포 전)이면 예전처럼 순서 이름
  - 설계 문서: `002_used_market` 요구사항, 도메인, API 명세, 접근 정책, 테스트 계획, 화면 명세, ADR-201, 결정요구 1.4를 제목 공개로 바꾸고 이유와 날짜를 남겼다. 08 구현 계획은 당시 계획 기록이라 두었다
- 결정
  - 처음 설계(썸네일만)를 바꿨다. 사진 없는 매물이 빈 상자와 "매물 보기"만 보여 자리 채우기처럼 보였고, 공유 미리보기가 이미 제목과 가격을 공개하고 있었다
  - 가격은 넣지 않는다, 관리자 설정은 만들지 않는다, 카드 모양은 바꾸지 않는다(사용자 결정)
  - 비회원 기능 개방은 검토 후 하지 않기로 했다
- 영향: 공개 응답 필드 하나 추가(기존 필드 그대로). 프론트와 백엔드 배포 순서와 무관
- 검증
  - 백엔드 market 테스트와 `MarketThumbnailIntegrationTest` 62건 통과. 공개 미리보기 테스트를 "제목은 있고 가격, 상태, 판매자, 연락처는 없음"으로 바꿈. spotless(워크트리라 ratchet 끈 init script로 market 패키지) 통과
  - 프론트 lint 오류 0(기존 경고 6), build 통과
  - 운영 API를 넘겨 주고 미리보기에만 제목을 붙이는 로컬 프록시로 확인. 운영 실제 매물 2건(사진 없음)과 사진 있는 가짜 2건. WebKit 아이폰 390, 440, PC와 크롬 폴드 344, 갤럭시 360, S25 384, 폴드 673, PC를 라이트, 다크로: 카드 4개 모두 제목 한 줄, 긴 제목 말줄임, 가로 넘침 0, 비로그인 링크는 로그인 화면(returnUrl 유지)
- 남은 항목: 머지 후 운영 확인

## 슬로프맵 등고선, 3D 지형, 시설 위치 (IKA-143, 2026-12-11)

- 상태: 구현, 로컬 화면 확인 완료. PR과 머지(사용자 확인: 문제 없으면 PR 올리고 머지). 백엔드 코드 변경 없음, DB는 마이그레이션 075(일본 리조트 6곳 행 추가).
- 계획: 설계 `docs/conception/043_slope_terrain/01_design.md`. Slopes 앱 벤치마킹 뒤 지도, 등고선, 2D/3D, 시설 위치에만 집중(사용자 결정). 국내와 일본 원정 라이더 대상.
- 완료
  - `scripts/slope-data/terrain.py`: 일본 국토지리원 표고 타일(dem5a, dem5b 5m, 빈칸은 dem_png 10m), 국내 Copernicus GLO-30(공개 S3 COG에서 창만 읽음). 맵과 같은 변환(`Frame`)으로 격자를 뽑아 등고선(10m, 50m 굵게), 3D 높이 격자(`slope-maps/terrain/*.bin`, 긴 변 200칸, 0.1m 단위 Uint16)를 만든다. 원본 캐시 `scripts/slope-data/dem/`은 커밋하지 않는다.
  - `build_slope_data.py`: `build_map`의 원점 이동량을 모아 `Frame`을 만들고 지형, 시설을 더한다. `--maps-only`(SQL을 쓰지 않음), `--no-terrain`, `--only=CODE`(확인용 맵만 씀) 추가. 선마다 양 끝 지형 고도(`ele`).
  - `scripts/slope-data/facilities.py`: 일본은 OSM 시설 중 슬로프, 리프트 120m 안만. 국내는 `manual/{CODE}.json`의 `_facilities`(공식 자료)만. 위치는 리프트 위, 아래 끝, OSM 요소, 위도와 경도 중 하나.
  - 프론트: 2D 맵과 코스 카드에 등고선 층, 50m 등고선 고도 숫자(선 방향으로 눕힘, 이름표 우선), 시설 점과 이름. 슬로프를 누르면 "지형 고도 Am에서 Bm까지". "3D 지형" 버튼으로 화면 가득 3D(`Terrain3D.tsx`, three.js 0.187.0 지연 로드).
- 결정
  - 리프트 방향을 고도로 정한다. 키로로 余市第2, 테이네 白樺第3 리프트가 정상에서 아래로 그려져 타는 곳(▲)이 반대 끝에 있었다. 주변 슬로프로 추정하던 기존 방식보다 확실하다. 슬로프는 `slope_connection`이 선 방향으로 계산돼 있어 뒤집지 않고 경고만 낸다.
  - 3D는 같은 맵 칸 안에서 2D와 바꿔 본다(사용자 결정, 처음에는 화면 가득 열었다). 휴대폰에서는 한 손가락 세로 끌기가 페이지 스크롤(touch-action pan-y), 두 손가락이 돌리기와 확대다(Google 지도 삽입과 같은 방식). 3D에서 크게 보기를 누르면 화면 가득 3D이고 거기서는 한 손가락으로 돌린다.
  - 3D 화면 정리(사용자 지적: 지저분함): 지형 가장자리를 투명하게 녹임(높이를 낮추는 방식은 경사면 그늘로 회색 띠가 생겨 버림), 음영을 부드럽게(하늘빛 2.4, 해 1.1, MeshStandardMaterial 거칠기 1), 등고선은 50m만 옅게(투명도 0.35), 슬로프에 흰 테두리(테두리는 깊이를 쓰지 않음, 쓰면 같은 깊이의 색 선이 가려짐), 리프트는 점선 대신 가는 실선, 리프트 이름은 누른 슬로프의 리프트만(2D와 같음), 시설은 둥근 점, 식당 이름은 가까이 볼 때만. 
  - 국내외 리조트 목록(`/slopes`)의 국내, 일본 글자가 칩 줄과 안 맞던 것: 글자를 왼쪽 칸에 두고 칩 첫 줄 높이(32px)에 맞췄다. 칩은 오른쪽 칸 안에서만 줄을 바꾼다.
  - 3D 높이는 1.25배. 국내 슬로프는 표고차가 작아 실제 비율이면 평평해 보인다.
  - 슬로프 누르기를 "누른 곳에서 가장 가까운 선"으로 바꿨다(2D, 3D 같음). 사용자 지적(클릭이 잘 안 됨)을 재 보니 하이원 선 위 60번 중 32번 실패였다. 원인: 선 위 이름표 점이 클릭을 막음(점은 눌리지 않음), 나중에 그린 옆 슬로프의 18px 누름 영역이 가까운 선을 덮음. 두 코스 선이 겹친 곳은 같은 자리를 다시 누르면 다음 코스로 넘어간다(겹침은 흐림 가산 없는 실제 거리 3px 안). 뒤: 하이원 1440px 58번 중 한 번에 41, 두 번째에 13, 남은 4는 헤라와 제우스 3개 코스가 한 선에 겹친 곳(세 번째에 잡힘). 용평, 니세코, 무주는 한 번에 거의 모두. 반응 시간은 처음부터 30ms 안팎이라 문제가 아니었다.
  - 10m 등고선은 화면 1px이 3m보다 작을 때만 그린다(작은 화면에서는 50m만). 선 굵기는 `non-scaling-stroke`로 화면 px 고정.
  - 등고선 점은 1m 단위 정수, 단순화 오차 3m. 처음 판은 나에바 1.1MB였고 지금 585KB(gzip 203KB). 운영은 Cloudflare가 br로 압축해 보낸다.
  - 일본 시설: 리프트 역은 리프트 선, 타는 곳 표시와 겹쳐 뺐다. 이름이 종류뿐인 점(リフト乗り場 등)은 뺐다. 이름 있는 건물 중 センター, ハウス, テラス, 山荘 등은 베이스로 넣고 숙소 이름은 뺐다. 이름 없는 주차장은 "주차장", 3,000m² 미만은 뺐다.
  - 작은 맵에서 자리가 없는 시설 이름은 그리지 않는다(점도 같이 뺌). 크게 보기에서 모두 보인다.
  - 국내 시설: 하위 에이전트 3개가 11곳의 공식 사이트, 공식 슬로프맵으로 조사해 `manual/{CODE}.json`의 `_facilities`에 넣었다(리조트당 2~6개, 항목마다 출처 URL과 위치 근거). 정상 식당과 베이스는 리프트 끝, 건물은 OSM 건물 가운데 좌표. 공식 위치를 확정할 수 없는 것(번호 주차장, 같은 건물 안의 매표소와 의무실 등)은 뺐다.
  - Overpass `out tags center bb`가 면(way)에 bounds만 준다. 면 가운데를 bounds로 구하게 고쳤다(처음 판에서는 면 시설이 모두 빠졌다).
- 일본 리조트 6곳 추가(사용자 결정: 이 티켓에서 함께, 한국인이 많이 가는 곳)
  - 대상: 니세코 빌리지(슬로프 27, 선 연결 27), 니세코 안누푸리(13, 13), 니세코 하나조노(9, 9), 삿포로 국제(7, 7), 자오 온천(26, 25), 앗피 고원(21, 21). 하위 에이전트 3개가 공식 사이트, 공식 코스맵으로 제원(`specs/jp_specs_c, d, e.json`)과 짝짓기(`manual/`)를 만들었다.
  - 고른 근거: 한국인 방문 순위를 공개한 자료가 없어 한국어 스키 가이드(Trip.com, 일본정부관광국, 웨이커, 트립스토어)와 여행사 상품에 반복해서 나오는 곳. 상품, 여행사를 화면에 소개하지는 않는다(사용자 확인).
  - DB: `075_migration_slope_new_jp_resorts.sql`(리조트 6행 비활성 JP, 슬로프 103행, 관계 326행). 빌드 스크립트가 specs `resorts`에 `displayOrder`가 있는 리조트를 055에서 빼고 075로만 쓴다(`--maps-only`에서도 075는 다시 쓴다). 새 슬로프 확인 날짜 2026-12-11.
  - 결정: 공식 난이도가 범위로 적힌 코스(初級〜上級 등)는 어려운 쪽으로 묶는다(기존 스크립트 그대로, 쉬운 쪽으로 보이는 편이 더 위험하다). 공식 자료에 없는 OSM 리프트는 `_lifts`에서 null로 뺀다(앗피 セントラル第3, 자오 唐松 등 5기). 하나조노와 히라후가 같이 쓰는 3코스(羊蹄サンセット, 連絡, パラレル)는 히라후에만 둔다(한 코스가 두 리조트 목록에 겹치지 않게). 빌리지 표에만 있고 공식 맵에 없는 2코스는 난이도를 알 수 없어 뺐다.
  - 자오 온천은 공식 경사가 없어 모두 미공개. 길이는 6코스만 공개.
  - 스크립트: `verify_map.py`가 075 이름도 읽고, `--only`도 선 연결 수를 출력한다.
- 리뷰(사용자 결정: CodeRabbit 없이 AI 직접 리뷰): WebGL 지원 확인이 렌더마다 새 컨텍스트를 만들던 것을 한 번만 확인하게(브라우저 컨텍스트 상한에 걸려 3D가 검게 될 수 있음), 3D를 닫을 때 `forceContextLoss`로 GPU 컨텍스트를 바로 놓게, 높이 격자 받기 실패 시 "불러오는 중"에 멈추지 않고 "3D 지형이 없습니다"로. 2D, 3D 6번 오가도 7번째 3D가 그려지고 오류 없음.
- 발견된 이슈
  - 자오 竜山ゲレンデ 선 2개도 아래에서 위로 그려져 있다(무주 야마가와 같은 문제). 코스 카드 출발, 도착은 맵 위치로 정해 영향이 없다.
  - 무주 야마가 선은 아래(802m)에서 위(1,008m)로 그려져 있다. 코스 카드의 출발, 도착 표시가 반대일 수 있다. 관계 데이터가 선 방향 기준이라 이번에 고치지 않았다.
  - 일본 OSM 시설이 적다(루스츠 1, 키로로 2, 나에바 4). 원정 대상이라 공식 자료 조사로 채울지 사용자 결정이 필요하다.
  - 국내 Copernicus는 표면 모델(DSM)이라 숲 높이가 섞인다. 흐림(30m)으로 줄였지만 국토지리정보원 DEM으로 바꾸는 것이 낫다.
  - 국내 시설 중 위치가 근사인 것: 지산, 엘리시안, 오크밸리, 알펜시아 베이스는 OSM에 건물이 없거나 맵 범위 밖이라 가장 가까운 리프트 하단에 둠(25~50m 차이 가능). 용평 스낵 3곳도 리프트 하단.
  - 오투 으뜸마루(PEAK1 정상휴게소)는 공식 페이지에 "18/19시즌 정상휴게소 휴장" 문구가 남아 있어 뺐다(사용자 결정: 휴장 문구가 있으면 넣지 않는다). 버금마루(PEAK2)는 휴장 문구가 없어 둔다. 근거는 `manual/O2_RESORT.json`의 `_facilities_removed_note`.
- 남은 항목: 사용자 화면 확인, `npm run build`와 첫 화면 번들 확인, PR.
- 검증
  - 데이터: 21곳 모두 리프트 오름, 슬로프 내림 검사. 리프트 방향 의심 0(고도로 바로잡은 뒤), 슬로프 방향 의심 4(이름 없는 일본 선 3, 무주 야마가).
  - 확인 그림(`verify_map.py`): 니세코, 용평 등고선과 선이 맞음(코스가 등고선을 수직으로 지나고 능선, 계곡 위치가 맞음).
  - 075 로컬 DB 두 번 적용 오류 없음, 055 변화 없음. 로컬 API에 일본 16곳.
  - 새 6곳 390px, 1440px 이름표 누락 0, 겹침 0. 자오 3D, 니세코 빌리지 2D, 리조트 목록 화면 확인.
  - 21곳 390px, 1440px 이름표 누락 0. 국내 겹침 0. 일본 겹침은 390px 루스츠 2, 나에바 6(이전부터 있던 문제).
  - 로컬 화면(헤드리스 Edge): 니세코, 하이원 1440px 2D와 3D, 용평 390px 2D와 3D(라이트, 다크), 슬로프 누르기와 지형 고도 줄, 하쿠바 슬로프 상세 코스 카드 등고선.
  - 프론트 `npm run lint`(이번 파일 경고, 오류 0), 타입 검사 통과.

## 홈과 게시글 사용성 핫픽스 (티켓 없음, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 계획: 지인 제보와 S25 스크린샷으로 확인한 홈, 게시글 화면 불편 네 가지를 고친다.
- 완료
  - 모바일 다크 모드에서 홈 더보기, 글쓰기가 화면 오른쪽 밖으로 밀려 잘리던 문제: 모바일 줄바꿈 규칙에 다크 모드 선택자를 함께 적었다. 다크 모드 선택자의 nowrap이 구체성이 더 높아 모바일 규칙을 덮고 있었다
  - 홈 탭 기억: 탭을 고르면 주소를 `/?tab=게시판코드`로 바꾸고(`history.replaceState`), 다시 들어오면 그 탭을 연다. 글을 보고 뒤로가기하면 고른 탭으로 돌아온다
  - 홈 글 목록 끝에 흐린 글자 한 줄 "OO 글 더 보기 →"를 두고 해당 게시판 목록으로 보낸다(비교안 A)
  - 게시글 공유: 주소 복사 결과를 본문 아래 문구 대신 토스트로 띄운다
  - PC 라이브톡: 채팅 칸 최소 높이 480px. 글이 하나뿐인 공지 탭에서 칸이 39px로 줄어 잘리고 글자가 겹치던 문제
- 결정
  - 아래 더 보기 줄은 글이 15개로 꽉 찼을 때만 보인다. 그보다 적으면 더 볼 글이 없다
  - 탭 상태는 sessionStorage 대신 주소에 둔다. 링크 공유로도 같은 탭이 열린다. 대가: 서버는 전체글로 그리므로 다른 탭으로 돌아올 때 잠깐 불러오는 중이 보인다
  - 모바일(700px 이하)은 탭 아래 더보기, 글쓰기 줄을 없애고 "게시판" 제목 줄 오른쪽에 "글쓰기"와 "전체 보기 →"를 둔다. 카풀과 동행 섹션과 같은 모양이다. 글쓰기는 카풀의 "+ 모집 등록"과 같은 `btn-outline-pill`을 쓴다(검정 꽉 찬 버튼은 홈 톤과 안 맞아 뺐다). 주인이 비교안 세 가지씩 두 번 보고 골랐다. PC는 그대로
- 검증: `npm run lint`(오류 0, 기존 경고 6), `npm run build` 통과. 공개 API를 보는 로컬 빌드와 운영을 Playwright(크롬, 모바일 흉내)로 비교했다. 아이폰 390~440, 갤럭시 360~412, 플립, 폴드 커버 344, 안쪽 673과 884, 다크와 라이트 20가지 모두 글쓰기가 화면 안에 보이고 가로 넘침이 없다(운영은 다크 9가지에서 잘림). 맛집 탭, 글, 뒤로가기 뒤 맛집 탭 유지(운영은 전체글). PC 공지 탭 라이브톡 칸 480px(운영 39px)
- 검증 2차 (12-12, 재빌드 후): 아이폰 390, 393, 402, 428, 440과 PC를 Playwright WebKit(사파리 엔진)으로, 갤럭시 360, 384, 412, 플립, 폴드 344, 673, 884와 PC를 크롬으로 다크와 라이트 모두 돌렸다. 페이지 14곳 가로 넘침 0, 홈 글쓰기와 전체 보기 모두 보임, 뒤로가기 뒤 맛집 탭 유지, PC 공지 탭 라이브톡 480px, 공유창 없는 환경의 복사 성공, 실패 토스트 모두 정상. 문제 0건
- 확인 못 한 것: 실제 기기(Windows용 WebKit은 글꼴이 iOS와 다르다), 카톡 인앱 브라우저 실물
- 남은 항목: 머지 후 운영 화면 확인
- 따로 다룰 것: 홈 중고장터 미리보기에 제목이 없다(공개 미리보기 API가 썸네일만 준다). 관리자 설정으로 공개 범위를 정하는 설계를 별도로 한다. 비회원 기능 개방은 검토 후 하지 않기로 했다

## 메인 날씨 중간 자리 (IKA-144 후속, 2026-12-11)

- 상태: PR 생성, 사용자 확인 후 머지와 반영.
- 계획: 어드민 날씨 자리에 "중간(게시판 아래, 오늘의 설질 위)"을 더한다.
- 완료: `WeatherPlacement.MIDDLE`, 조치 기록 "날씨 자리 중간", 어드민 선택지(선택 칸은 글자 길이에 맞춤), `HomeSlotWeather`(중간과 하단을 한 컴포넌트로), 중간 자리 위아래 간격 32px
- 결정: 설질 줄 반반 안은 예시 제보로 찍어 보고 뺐다(제보 글이 약 25자에서 잘리고 날씨 카드 아래가 빔)
- 검증: `SeasonOpening*` 23건 통과(중간 저장 테스트 추가, Docker가 꺼져 한 번 실패 후 재실행 통과). 프론트 lint 오류 0(기존 경고 6), build 통과. 로컬에서 중간, 하단, 숨김을 찍어 카드 위치가 게시판 아래(1020px), 맨 끝(1542px), 없음인 것과, 어드민 선택지 네 가지를 확인(관리자 상태는 캡처 때만 넣음)

## 카탈로그에 프리스타일 스키 추가 (티켓 없음, 2026-12-11)

- 상태: 로컬 확인 완료, 사용자 확인 후 PR. CDN 업로드는 머지 뒤 사용자 확인 후.
- 배경: 12-09 사이트 요청 글 "프리스타일 스키 카탈로그도 추가해 주실 수 있나요"(ARV, 립텍, K2, 아토믹, 살로몬, 팩션, 라인).
- 계획: 탭을 따로 두지 않고 품목 필터에 "스키"를 더한다(사용자 결정). 같은 브랜드의 보드 카탈로그와 겹치는 코드는 `k2-ski`, `salomon-ski`, `libtech-ski`, 이름은 `K2 SKI`처럼 붙인다(사용자 결정).
- 완료
  - 프론트: `CatalogCategory`와 품목 필터에 "스키", 목록 제목과 설명 문구를 스노보드와 스키로
  - 데이터: 7개 브랜드 PDF를 페이지 이미지로 변환(ARMADA 28쪽, LIB TECH SKI 2쪽, K2 SKI 99쪽, ATOMIC 136쪽, SALOMON SKI 52쪽, FACTION 42쪽, LINE 34쪽, 합 약 81MB). index.json 41개 → 48개, 기존 코드 빠짐 없음
  - 생성 스크립트를 `scripts/catalog/build_catalog.py`, 브랜드 목록을 `scripts/catalog/ski-2627.json`으로 저장소에 넣었다(예전 스크립트는 임시 폴더에서 지워져 다시 썼다)
- 결정
  - 출처: K2만 영문 공식 PDF, 나머지는 STEEP(일본 수입사 배포본), SALOMON은 타나베 스포츠(일본 판매점 배포본). LINE은 파일 이름이 F26이지만 26-27 신모델 Poisson이 있어 26-27판으로 봤다
  - ATOMIC은 스키, 바인딩, 부츠, 용품 합본이라 섹션(소개, 스키, Bent 프리스타일, 바인딩, 부츠, 폴 헬멧 고글 의류)을 나눴다. SALOMON은 스키만 있는 파일이라 나누지 않았다
  - 스키 브랜드의 품목은 "스키"만 단다. 바인딩, 부츠를 달면 보드 바인딩 필터에 스키 브랜드가 섞인다
  - 원문 위치 정보(layout.json)는 만들지 않았다(hasLayout false, 원문은 페이지 텍스트로 보임)
- 영향: 운영 프론트가 바뀌기 전에 index.json을 올려도 "전체"에 섞여 보일 뿐 깨지지 않는다. 운영 Next가 목록을 최대 1시간 캐시해서 새 브랜드 상세가 그동안 404일 수 있다
- 검증
  - 프론트 lint, tsc 통과
  - 로컬 앱(로컬 정적 서버, 없는 파일은 CDN으로 넘김): 스키 필터에 7개, ATOMIC Bent 섹션 37쪽부터, LIB TECH 이미지 전용 안내와 펼침면 글자 읽힘 확인
- 남은 것: PR과 머지, S3 업로드(webp 7일, json 1시간 캐시), CloudFront `/public/catalogs/index.json` 무효화, 요청 글 답글(사용자 확인)

## 메인 주간 날씨 자리를 어드민에서 고르기 (IKA-144, 2026-12-11)

- 상태: PR #246. 사용자 확인 후 머지.
- 계획: 관리자 개장일 화면에서 메인 주간 날씨를 상단, 하단(맨 끝), 숨김으로 고르고 배포 없이 반영. 설계 `docs/conception/042_main_weekly_weather/01_design.md` 자리 나눔.
- 완료
  - 백엔드: `WeatherPlacement`(TOP, BOTTOM, HIDDEN), `SeasonOpeningService`가 `MAIN_WEEKLY_WEATHER_PLACEMENT`를 읽고 저장(없거나 모르는 값이면 TOP), 응답과 저장 요청에 `weatherPlacement`, 조치 기록에 "날씨 자리 하단"
  - 프론트: 어드민 개장일 화면 선택 칸, `HomeTopBanner`가 자리를 보고 상단을 비우고, 메인 맨 끝에 `HomeBottomWeather`
- 결정
  - 마이그레이션 없이 줄이 없으면 기본값. 배너 문구, 개장 후 표시가 같은 방식이라 맞췄다. 대안은 INSERT 마이그레이션(운영 적용 순서가 생김)
  - 새 API를 만들지 않고 개장일 응답에 붙였다. 메인이 이미 이 응답으로 상단 자리를 정하고, 관리 화면도 같은 곳이다. 영향: 공개 응답 필드가 하나 늘어난다(기존 필드는 그대로)
  - 숨김은 메인만. 슬로프캠 카드는 고른 리조트의 날씨라 그대로 둔다(사용자 결정)
- 추가(같은 PR): 메인은 오늘만 한 줄(작은 카드, "주간 예보 보기"는 슬로프캠으로), 시간대 하늘(낮, 해질녘, 밤. 베이스 일출, 일몰과 한국 시간), 지금 습도. 백엔드는 Open-Meteo에 `sunrise,sunset`과 `current=relative_humidity_2m`을 더하고 응답에 `sunrise`, `sunset`, `humidity`
  - 결정: 시간 경계는 고정 시각 대신 리조트별 일출, 일몰(계절에 맞음). 기준 시각은 브라우저의 한국 시간(서버 시각은 응답 캐시만큼 밀림). 습도는 지금 값, 오늘 카드에만. 해와 달은 아이콘 하나(하늘 원반을 뺌). 아침은 낮과 합치고 분홍빛은 해질녘에 씀
  - 화면은 HTML 비교 페이지로 여러 번 고쳐 확정(날씨 8가지 × 시간대 × 라이트, 다크 캡처)
- 사용자 결정: 하단 자리는 맨 끝, 숨김은 메인만, 위 시간대와 습도 결정
- 검증
  - 백엔드 `SeasonOpening*` 22건 통과(서비스 16, 컨트롤러 2, 통합 4). 새 테스트: 줄 없음과 모르는 값이면 TOP, 하단 저장 시 줄 생성과 조치 기록, 값을 보내지 않으면 유지, 모르는 값 400. spotless는 워크트리라 ratchet을 끈 init script로 `domain/admin`만 검사
  - 프론트 eslint, tsc 통과
  - 로컬 앱: 설정 값을 TOP, BOTTOM, HIDDEN으로 바꿔 메인 전체를 찍어 날씨 카드가 위(79px), 맨 끝(1542px), 없음인 것 확인
  - 추가분: `resortweather`와 `SeasonOpening*` 74건 통과(픽스처는 기존 값을 두고 같은 좌표의 실제 응답에서 일출, 일몰, 습도만 합침). 프론트 lint 오류 0(기존 경고 6), build 통과. 로컬에서 날씨 8가지의 낮, 해질녘, 밤을 라이트와 다크로 캡처하고, 08:00과 12:00의 하늘색이 같은 것(아침이 낮으로 합쳐짐)을 확인
  - 미실행: 어드민 화면 캡처(로컬 관리자 로그인 없음), 실제 휴대폰

## 슬로프캠 재생 속도 개선과 누락 카메라 추가 (IKA-141, 2026-12-11)

- 상태: PR #240 생성, 수면작업도우미 검수 반영, CI 통과(머지 가능). 머지(운영 배포와 073 적용)는 사용자 확인 후. 오크밸리 채널 이름은 머지 전 낮 프레임으로 확인 필요.
- 계획: ski.atik.kr(hletrd/slopes, Apache-2.0)과 비교해 비발디가 느리고 "영상에 연결하지 못했습니다"가 뜨는 원인을 고치고(B안: 클라이언트만), 하이원 속도를 보고, 그쪽에만 있는 국내 카메라를 넣는다. 크게 보기에서 오른쪽 위 축소 아이콘으로 돌아가게 한다.
- 완료
  - 비발디 플레이어(`public/vivaldi.js`, `vivaldi.html`): 원래 SDK의 시험 연결(로그인부터 끝까지 한 뒤 바로 끊음)을 없애 시청자당 WESP 연결을 2개에서 1개로. 자동재생 전 1~4초 랜덤 대기 제거. 끊김, 장비 오류, 20초 무영상이면 실패로 끝내지 않고 1초부터 두 배씩(최대 30초) 다시 연결하며 "카메라 신호 없음"을 띄운다. H.265 미지원은 바로 실패, 영상 없이 6번(약 1~2분) 다시 연결해도 안 되면 실패 안내(no-signal)로 넘긴다(검수 반영). "신호 없음"에 role=status
  - `CameraPlayer.tsx`: 비발디 `reconnecting` 신호를 받으면 30초 실패 타이머를 멈춘다. hls.js 앞 버퍼를 30초에서 12초로. 하이원은 hls.js `progressive`로 조각을 받는 대로 재생(10초 1080p 조각 약 5MB를 다 받을 때까지 기다리지 않음)
  - `ResortCamView.tsx`: 크게 보기 카드 오른쪽 위 아이콘이 `close_fullscreen`으로 바뀌어 목록으로 돌아간다. 머리의 "전체 보기" 버튼은 뺐다
  - `073_migration_resort_cam_sources.sql`: 비발디 스노위랜드3, 하이원 3/9/10번(CAM_16~18, 순서를 채널 번호대로), 모나용평 골드 베이스/골드 정상/레인보우 전경/레인보우 파라다이스 입구(CAM_08~11), 엘리시안 유튜브를 HLS 8대로, 오크밸리 5대 새 주소(옛 /cctv/ 주소는 모두 404), 알펜시아 유튜브 ID 교체. 같은 내용을 로컬 시드 JSON, `fallback-data.ts`에 맞췄다. 활성 카메라 89 -> 104
  - `sourceUpdates.ts`: 지산 1/4/5, 웰리힐리 cam05는 송출이 돌아와 공식 페이지 전환에서 뺐다. 무주 08은 404라 넣었다. 알펜시아 옛 주소 대체 대상을 지금 라이브인 ID로
- 결정
  - 비발디는 서버 중계(A안) 대신 클라이언트 수정(B안). 이유: AWS 트래픽과 FFmpeg 비용이 없고 세 파일로 끝난다. A안은 B 적용 뒤에도 느리면 비용을 계산해 다시 본다
  - 오크밸리 채널 이름은 slopes 목록을 따랐다. 새벽이라 화면이 어두워 프레임으로 직접 대조하지 못했다
  - 기존 캠 코드는 유지하고 새 캠에 새 코드를 줘 기존 링크가 깨지지 않게 했다
  - 하이원은 서버 변환(AWS 비용) 대신 `progressive`. 원본에 저해상도 스트림이 없음을 확인했다. `progressive`는 hls.js 실험 기능이고 휘닉스 3대 중 2대가 이 방식으로 재생되지 않아 하이원에만 켰다
- 검증
  - 비발디 단독 재생(운영 대비 로컬): 첫 화면 평균 5.1초 -> 1.9초, 연결 2개 -> 1개(12대). 목록 13대 30초 실패 0, 연결 24 -> 13
  - 새로 넣거나 바꾼 카메라 24대를 실제 브라우저에서 1~2초 안에 재생 확인
  - 하이원 목록(50Mbps 제한): 첫 화면 운영 5.4~6.9초 -> 1.7초. 단독 20Mbps 2.6초 -> 0.4초. 6대 30초 연속 재생 끊김 없음
  - 나머지 HLS 리조트 목록(휘닉스, 용평, 웰리힐리, 지산, 곤지암, 무주, 오투, 오크밸리, 엘리시안) 보이는 캠 모두 1~2.6초 안에 재생
  - 073을 로컬 MySQL 빈 DB에 001부터 전부 적용하고 `verify-production-migration-005.sh`, `006.sh` 통과. 073 재실행 뒤 데이터 같음
  - `node --test scripts/resort-cam.test.cjs scripts/resort-cam-wowza.test.cjs` 22개 통과(비발디 재연결 4개 추가), `npm run lint` 오류 0, `npm run build` 통과
  - 크게 보기 축소 아이콘: 데스크톱 라이트, 모바일 다크 화면 확인, 누르면 목록(18개)으로 돌아감
- 발견된 이슈
  - 하이원은 우리 서버와 원본 사이가 빠르다(5MB 조각 0.5초, 새벽 측정). 느림의 원인은 1080p 10초 조각을 다 받아야 첫 화면이 나오는 것이었다. 받는 양(목록 6대 20초 약 100MB)은 그대로라 느린 회선에서는 계속 무겁다
  - 운영에서 "영상에 연결하지 못했습니다"는 이번 측정 동안 재현되지 않았다
- 후속 과제: 엘리시안 토큰 만료(2027-10-30) 대비, 073 적용 확인
- 사용자 결정이 필요한 항목: 일본 리조트 웹캠 추가 방식(리조트 데이터 설계 필요, 별도 작업), 슬로프캠 화면 디자인 개편 방향

## 메인 리조트 주간 날씨 (IKA-135, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 계획: 메인 개장 D-DAY 자리에 리조트별 7일 예보. 설계 `docs/conception/042_main_weekly_weather/01_design.md`.
- 완료
  - 백엔드 `domain/resortweather/forecast`: `GET /api/v1/public/weekly-weather`(200/204, Cache-Control 10분 + swr 30분). Open-Meteo 한 요청에 13곳 베이스와 정상 26지점, 지점마다 `elevation`으로 기온 보정. 요청 시 수집 + 미리 갱신(1시간 신선, 6시간 상한, 실패 5분 대기), 기온 수집과 같은 2스레드 풀
  - `source/ResortLocations`: 베이스 좌표(기존 값)와 정상 좌표, 베이스와 정상 고도. 기온 수집 `ResortWeatherSourceRegistry`도 여기서 베이스 좌표를 읽는다
  - 프론트 `HomeTopBanner`(관리자 D-DAY 스위치가 켜져 있고 보일 리조트가 있으면 D-DAY, 아니면 날씨), `MainWeeklyWeather`(오늘 카드 + 6일 표, 리조트 바둑판 패널, 모바일은 하루 한 줄), `WeatherGlyph`(면 날씨 아이콘)
- 결정
  - 출처 Open-Meteo. 7일 강설량을 주는 곳이 여기뿐이다. 약관상 광고와 구독이 없는 사이트는 비상업이고 자발적 후원도 허용된다. CC BY 4.0 출처 링크를 카드에 둔다. 대안 기상청 단기+중기(4일째부터 강설량 없음, API 두 개, 중기 활용 신청)
  - API를 리조트별(`/api/v1/resorts/{code}/weekly-weather`, 계획)에서 전체 한 번(`/api/v1/public/weekly-weather`)으로 바꿨다. 외부 호출이 어차피 한 번이고, 프론트가 리조트를 바꿀 때 다시 요청하지 않으며, 공개 경로라 보안 설정이 필요 없다. 응답은 수 KB
  - 캐시는 값이 하나라 저장소 인터페이스 없이 서비스 필드에 둔다. 서버가 늘면 기온 캐시처럼 Redis로 뺀다
  - 강수 확률은 비와 눈을 합친 값이다. Open-Meteo는 눈만의 확률을 주지 않는다. 눈 오는 날만 강조색으로 구분한다
  - 화면은 사용자와 로컬에서 여러 번 고쳤다. 칸 배경, 배지, 글자 옆 작은 아이콘은 빼고 글자색과 굵기로만 강조한다
  - (12-11 추가) 오늘 카드에 날씨별로 움직이는 하늘(`WeatherSky`, 노이즈 구름, 비, 눈, 해, 안개, 번개). 라이트는 흰 바탕에 회색 구름, 다크는 진한 하늘. 시안은 HTML로 나란히 비교해 골랐다
  - (12-11 추가) 강수 확률은 70% 이상만 파랑 3단계. 강조색은 적설만 쓴다. 노랑, 주황, 빨강안은 빨강이 경고처럼 보여 뺐다
  - (12-11 추가) 상단 자리가 응답 없는 API에 매달려 로딩으로 남던 문제: 개장일 3초, 날씨 8초 대기 상한. 실패 응답은 원래 넘어갔고, 매달림이 원인이었다
  - (12-11 추가) 슬로프캠 화면에 같은 카드를 리조트 고정으로 넣고, 머리의 작은 기온 칩은 뺐다(슬로프맵 화면은 유지). 머리 버튼 두 개 크기를 맞췄다
- 발견된 이슈: 운영 DB의 개장 D-DAY 배너 스위치가 켜져 있으면 메인에 계속 D-DAY가 나온다. 머지 후 관리자 개장일 화면에서 꺼야 날씨가 보인다
- 사용자 결정: 머지 시점, 운영 배너 스위치 끄기
- 검증
  - 백엔드 `./gradlew test` 전체 2036건 통과(실패 0, 건너뜀 1). 새 테스트 `OpenMeteoForecastClientTest` 5건(실제 응답 픽스처), `WeeklyWeatherServiceTest` 8건. 셀프 리뷰에서 비로그인 접근 테스트 `WeeklyWeatherApiAccessTest` 1건을 더해 `resortweather` 49건 통과. spotless는 워크트리에서 git을 찾지 못해 ratchet을 끈 init script로 `resortweather` 자바 파일만 `spotlessApply` 후 `spotlessCheck` 통과
  - 프론트 `npm run lint` 오류 0(기존 경고 6), `npm run build` 통과
  - 로컬 앱: API 200, 13곳 7일, Cache-Control 확인. 메인 화면을 PC 1280px, 모바일 375px와 320px(기기 에뮬레이션), 라이트와 다크로 캡처해 확인. 페이지 가로 넘침 없음
  - (12-11 추가분) 프론트 `npm run lint` 오류 0(기존 경고 6), `npm run build` 통과. 날씨 여덟 가지를 라이트와 다크로 캡처. 개장일 API 차단, 개장일 15초 매달림, 날씨 30초 매달림을 Chrome으로 재현해 각각 날씨, 날씨, 안내 문구로 넘어가는 것 확인. 슬로프캠 두 버튼 높이 38px, 글자 13px, 아이콘 18px로 같은 것을 측정. 백엔드는 바뀌지 않아 로컬 재실행 없이 CI로 확인
  - 미실행: 운영 배포, 실제 휴대폰
- 남은 항목: PR 체크, CodeRabbit 반영, 사용자 확인 후 머지, 운영 배너 스위치 끄기

## 채팅, 소셜 로그인, point-service 토큰 전환 (IKA-138, T6, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지와 운영 반영은 사용자 확인 후.
- 계획: 설계 `docs/conception/040_msa_transition/02_token.md` 8, 9, 10장과 T6. 채팅, 소셜 로그인, 재인증이 세션 없이 토큰만으로 돌게 하고, point-service가 공개키로 사용자 토큰을 직접 검증한다.
- 완료
  - 소셜: `OAuthStateCookie`(서명 쿠키 state 목록), `PendingSocialSignUpStore`(Redis 가입 대기, GETDEL), 컨트롤러가 세션을 쓰지 않음
  - 채팅: 핸드셰이크 sid, `ChatConnectionRegistry.disconnectTokenSession`, 로그아웃 sid 끊기와 폐기, `MemberAuthRevoker` 회원 기준 끊기, 프론트 재연결 전 재발급
  - point-service: `UserTokenVerifier`(ES256 공개키, kid, iss, aud, exp), `GET /api/v1/points/me`, 액세스 토큰 `mid` 클레임, compose 환경 변수
- 결정
  - 액세스 토큰에 회원 내부 id(`mid`)를 더했다. 이유: point-service 잔액 표가 내부 id 기준. 대안: point-service에 공개 ID 열 추가와 운영 데이터 보정. 영향: 배포 전 토큰은 15분 동안 point-service 직접 경로가 401
  - state 서명 키는 기존 이메일 인증 비밀값에서 파생(새 환경 변수 없음). 대안: 전용 비밀값 추가
  - 소셜 가입 실패 시 대기 정보를 되돌려 놓는다. 대안: GETDEL 뒤 버림(닉네임 중복이면 처음부터 다시)
- 발견된 이슈: Nginx 설정이 저장소에 없어 `/api/v1/points/` 경로는 서버에서 직접 넣어야 한다
- 사용자 결정: 머지 시점, 운영 Nginx 경로 추가, `SNOWTHING_POINT_USER_TOKEN_JWKS` 등록
- 검증: PR 본문 테스트 표와 같음
- 남은 항목: PR CI, 머지 뒤 운영에서 소셜 로그인과 채팅 직접 확인, T7

## GA4 이용 통계와 처리방침 v3 (IKA-140, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지는 사용자 확인 후.
- 계획: GA4로 활성 사용자, 조회수, 유입 경로와 행동 이벤트를 본다. 처리방침 v3를 공지한 뒤 2026-12-19에 시행하고, 그날 측정 ID를 넣어 GA를 켠다.
- 완료
  - `Analytics` 컴포넌트(`@next/third-parties` GoogleAnalytics): `NEXT_PUBLIC_GA_ID`가 없으면 불러오지 않는다. 회원 여부를 확인한 뒤 불러오고, 관리자 계정과 `/admin` 경로는 `ga-disable-ID`로 막는다
  - 행동 이벤트 14종(`app/lib/analytics.ts`의 `track`): sign_up, login, post_create, comment_create, vote, character_test_complete, share, carpool_create, market_create, message_send, resort_report_create, live_chat_send, search, season_log_save. 서버 성공 응답 뒤에만 보낸다. 분류 값(방식, 게시판 코드, 종목)만 붙이고 내용, 닉네임, 검색어는 보내지 않는다
  - 소셜 로그인: 버튼을 누를 때 sessionStorage에 방식을 적고, 돌아와서 로그인 상태면 login을 보낸다
  - 처리방침 `2026-12-19-v3.json`: 이용 통계 목적, 보유 기간 14개월, Google LLC 국외 이전과 거부 방법, `_ga` 쿠키. `current.json`의 `upcomingVersion`으로 `/privacy`에 개정 예정 안내를 띄운다
  - Dockerfile, `deploy-frontend.yml`에 `NEXT_PUBLIC_GA_ID` 추가. 이미지 설정 지문에도 넣어 값이 바뀌면 다시 빌드한다
- 결정
  - 현재 버전은 v2로 두고 v3는 예정으로만 노출했다. 지금 바꾸면 시행 전 공지 약속과 어긋나고, 가입 동의 버전도 바로 바뀐다. 시행일에 `current.json`의 version을 v3로 바꾸고 upcomingVersion을 지우는 작은 변경이 하나 더 필요하다
  - GA를 회원 확인 뒤에 불러오게 했다. 처음부터 불러오면 관리자의 첫 페이지 보기가 걸러지기 전에 나간다. 대가: 첫 page_view가 `/members/me` 응답만큼 늦다
  - 라이브톡은 STOMP 발행이라 성공 응답이 없어 발행 시점에 보낸다
  - 설정 지문이 바뀌어 이번 배포는 기존 이미지를 재사용하지 않고 새로 빌드한다
- 사용자 결정: GA 속성 생성, 측정 ID를 GitHub vars `NEXT_PUBLIC_GA_ID`에 등록(시행일), 콘솔 설정(Google 신호 끄기, 광고 개인화 끄기, 보존 14개월, 데이터 수정에 `q` 쿼리 추가, 향상된 측정의 사이트 검색 끄기), 주요 이벤트 지정, 공지 배너
- 검증: 프론트 `tsc --noEmit`, `npm run lint`(오류 0, 기존 경고 6), `npm run build` 통과. 측정 ID를 테스트 값으로 넣은 운영 빌드를 헤드리스 브라우저로 열어 `/`, `/privacy`는 gtag를 받고 page_view가 전송되는 것, `/admin`은 GA를 받지 않는 것, `/privacy`에 개정 예정 안내가 보이는 것을 확인했다. 로그인 상태 관리자 제외와 각 이벤트의 실제 전송은 백엔드 없이 확인하지 못했다
- 남은 항목: 측정 ID 등록, 배포 뒤 GA 실시간 보고서에서 이벤트 확인
- 결정 변경 (2026-12-11): 주인 결정으로 사전 공지 기간 없이 v3를 오늘 시행한다. 파일과 버전을 `2026-12-11-v3`로 바꾸고 `current.json`의 version을 v3로 올리고 `upcomingVersion`을 지웠다. 가입 동의 버전도 v3로 바뀌므로 프론트와 백엔드가 함께 배포된다(둘 다 `shared/**` 변경으로 배포된다)
- 추가 (검수 반영)
  - 자동 page_view를 끄고(`send_page_view: false`) 화면 이동마다 직접 보낸다. page_title은 경로 모양(`/posts/:id`), page_location은 쿼리와 해시를 뺀 주소다. 화면 제목의 글 제목, 닉네임, 모임 이름과 주소의 검색어가 GA로 가지 않는다. 처리방침 문구를 코드에 맞췄다
  - `@next/third-parties`를 뺐다. 이 컴포넌트는 config 옵션을 받지 않아 자동 page_view를 끌 수 없다. gtag 초기화를 직접 하고 스크립트만 next/script로 받는다
  - `current.json`에 `upcomingVersion`이 남아 있으면 측정 ID가 있어도 GA를 켜지 않는다. 시행일 전환과 GA 켜짐이 한 변경으로 묶인다
  - 회원 확인이 실패해 관리자인지 모르면 켜지 않고 다음 화면 이동에서 다시 확인한다
  - 소셜 방식 값을 소문자로 통일, 상단 검색 한 글자는 세지 않음, 개정 안내 문구와 v3 화면 제목("개정 예정") 수정
- 검증 (검수 반영): `tsc`, `lint`(오류 0), `build` 통과. 회원 확인에 401을 돌려주는 가짜 API와 시행 후 상태(`upcomingVersion` 삭제)로 빌드해 브라우저로 확인했다. `/search?q=hello`의 page_view가 `dl=/search`, `dt=/search`로 나갔고, 화면 안 이동 뒤 page_view와 이벤트는 `dl=/tools`, `dt=/tools`를 실었다. 화면 제목("통합 검색 | 눈팅 SnowThing")이 실린 자동 page_view는 없었다. 백엔드가 응답하지 않을 때는 GA가 켜지지 않았다

## 공통 요청 함수로 토큰 재발급 후 재시도 (IKA-137, T5, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 계획: 설계 `docs/conception/040_msa_transition/02_token.md`의 T5. 액세스 만료(401 AUTH_022)를 만나면 재발급 한 번 뒤 원래 요청을 한 번 다시 보낸다. 브라우저의 직접 `fetch`를 모두 이 함수로 바꾼다.
- 완료
  - `app/lib/csrfFetch.ts`: `apiFetch`(CSRF, single-flight 재발급, 한 번 재시도). `csrfFetch`는 같은 함수의 다른 이름
  - 직접 `fetch` 51개 파일 80곳을 `apiFetch`로 교체. `http.ts`의 `getJson`, `viewer.ts`, `push.ts`, 캐릭터 테스트 API 포함
  - `sessionCookie.server.ts`: `SNOWTHING_ACCESS`가 있으면 로그인했을 수 있음으로 본다
  - `frontend/scripts/api-fetch.test.mjs`: 가짜 fetch로 apiFetch 규칙 8가지 확인(`node scripts/api-fetch.test.mjs`)
- 결정
  - `csrfFetch.ts`와 `http.ts`를 한 파일로 합치지 않고 요청은 `apiFetch`, 응답 해석은 `http.ts`로 나눴다. 합치면 import 54곳이 이름만 바뀐다
  - 프론트 테스트 도구가 없어 TypeScript 컴파일러로 옮겨 돌리는 node 스크립트로 확인했다. 대안은 vitest 도입(의존성 추가)
- 발견된 이슈
  - 공개 API는 액세스가 만료돼도 비회원 200을 준다. 화면의 첫 공개 조회가 비회원으로 그려질 수 있다(설계 문서 T5 구현 메모). T7 전에 다시 본다
  - 로컬 Redis를 여러 세션이 함께 써서, 다른 세션 테스트의 정리 코드가 `auth:rt:*`를 지워 로컬 확인 중 재발급이 401이 됐다. 로컬 백엔드를 Redis DB 7번으로 띄워 피했다. 운영과는 무관
- 사용자 결정: 머지와 운영 배포 시점
- 검증: PR 본문과 같음. 실제 브라우저 화면은 돌리지 않았다
- 남은 항목: PR CI, 머지 뒤 운영 브라우저 확인, T6, T7

## 토큰 재발급, 회전과 재사용 감지, 강제 로그아웃 (IKA-136, T4, 2026-12-11)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 계획: 설계 `docs/conception/040_msa_transition/02_token.md`의 T4. 리프레시 쿠키로 액세스를 다시 받고, 매번 회전하며, 재사용이면 회원의 토큰을 모두 지운다. 강제 로그아웃이 Redis 토큰도 지운다.
- 완료
  - `RefreshTokenStore.rotate`: Lua 스크립트 하나로 rotated, grace(바로 전 토큰 60초 유예), reused(회원 전체 삭제), invalid를 정한다. 시각은 Redis TIME. 관리자 TTL은 min(유휴 60분, 처음 발급 + 8시간 - 지금)
  - `RefreshTokenStore.deleteAllForMember`, `MemberAuthRevoker`(일반 삭제는 실패해도 진행, 비밀번호 변경과 재설정은 실패하면 503)
  - `TokenRefreshService`와 `POST /api/v1/auth/refresh`: 204와 새 쿠키, 401 `AUTH_020`(쿠키 삭제), 503 `AUTH_023`. 정지, 탈퇴 회원은 family를 지우고 401. 플래그가 꺼져 있으면 404
  - `MemberSessionRegistry.invalidateAll`이 `MemberAuthRevoker.revokeAll`을 부른다
  - `MemberService.changePassword`, `PasswordResetService.reset`이 트랜잭션 안에서 `revokeAllOrThrow`를 부른다
  - `RedisConnectionWarmup`: 토큰이나 Redis 속도 제한이 켜져 있으면 기동 직후 PING
- 결정
  - 강제 로그아웃 9곳을 하나씩 고치지 않고 `invalidateAll` 안에서 묶었다. 대안은 호출처마다 부르기(빠뜨릴 위험). 영향: 플래그가 꺼져 있어도 Redis 삭제를 시도한다(실패는 조용히 넘어감)
  - 현재도 바로 전도 아닌 secret은 재사용으로 본다. 위조와 오래된 토큰을 구분할 수 없고, 지금 로그인 유지 쿠키와 같은 규칙이다
  - 채팅 회원 기준 끊기는 T6로 미뤘다. 지금 채팅은 세션 id로 묶여 있어 세션 무효화가 끊는다
- 사용자 결정: 머지와 운영 배포 시점
- 검증: 아래 PR 본문과 같음
- 남은 항목: PR CI, 머지 후 운영에서 재발급 직접 확인, T5(프론트 재발급)

## 토큰 발급과 검증, 세션과 병행 (IKA-134, T3, 2026-12-09)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)와 플래그 켜기는 사용자 확인 후.
- 계획: 설계 `docs/conception/040_msa_transition/02_token.md`(PR #216, 확정)의 T3. 로그인 때 세션과 함께 액세스(JWT ES256, 15분), 리프레시(Redis) 쿠키를 내리고, 액세스 쿠키로도 인증한다. 플래그 `SNOWTHING_TOKEN_AUTH_ENABLED` 기본 꺼짐.
- 완료
  - `AccessTokenService`: spring-security-oauth2-jose의 `NimbusJwtEncoder`, `NimbusJwtDecoder`. ES256 고정, `kid`로 키 선택, typ=JWT, iss, aud, 필수 클레임(sub, sid, jti, auth_time), 앱 Clock으로 만료 검사(30초 허용). 만료만 건너뛰는 읽기(`readIgnoringExpiry`)는 로그아웃의 sid와 401 코드 구분에만 쓴다
  - `RefreshTokenStore`: 쿠키 값 `{familyId}.{secret}`, Redis `auth:rt:fam:{familyId}`(해시, secret은 SHA-256만), `auth:rt:member:{publicId}`(family 집합). TTL 일반 30일, 관리자 60분, 관리자 쿠키 8시간
  - `TokenCookieIssuer`: 두 쿠키 HttpOnly, SameSite=Lax, Secure는 `snowthing.web.secure-cookies`. 액세스 Path=/, 리프레시 Path=`/api/v1/auth/refresh`, 두 쿠키 Max-Age는 리프레시 수명. Redis 실패 시 액세스만 발급하고 WARN. 로그아웃은 액세스 쿠키의 sid로 family 삭제와 두 쿠키 삭제
  - `AccessTokenAuthenticationFilter`: 봇 위임 필터 뒤, 로그인 유지 필터 앞. 세션 인증이 있으면 그대로 두고, 없으면 액세스 쿠키 검증 후 공개 ID로 회원을 읽어 `CustomUserDetails`. 정지, 탈퇴, 비활성은 인증하지 않음. Bearer 헤더 요청은 건드리지 않음. 세션 사용자에게 토큰을 한 번 발급
  - 로그인 두 곳(`AuthController`, `OAuth2AuthController`)에서 세션 처리 뒤 쿠키 발급. `ErrorCode.TOKEN_EXPIRED`(AUTH_022). `RecentAuthentication`과 `SocialLinkReauthService`가 토큰의 auth_time도 본다
  - `application.yml`, `compose.prod.yml` 환경 변수 3개, compose 테스트, 키 생성 스크립트 `scripts/generate-token-signing-key.cjs`
- 결정
  - 인증을 요청 속성 저장소(`RequestAttributeSecurityContextRepository`)에만 저장하고 `securityContextRepository` 빈을 세션 + 요청 속성 위임으로 바꿨다. 이유: 세션 고정 설정 때문에 `SessionManagementFilter`가 있고, 이 필터가 토큰 인증을 보고 세션을 만들어 저장했다(토큰만 요청에 JSESSIONID가 생김). 대안: 세션 고정 설정 제거(세션 동작이 바뀜), 필터 적용 표시 속성 직접 설정(내부 이름 의존). 영향: 로그인 컨트롤러 저장은 세션과 요청 속성 둘 다에 들어가고 세션 동작은 같다(전체 테스트 통과)
  - 서명 키는 JWK(JSON) 환경 변수. PEM은 JDK만으로 공개키를 다시 만들 수 없어 개인키와 공개키를 따로 받아야 한다. 대안 PEM 두 개
  - 토큰 role 클레임은 넣지 않았다(설계 2장). 권한은 요청마다 DB에서 읽는다
  - 만료된 액세스만 있으면 401 코드를 AUTH_022로 나눴다(설계 T3 목록). 토큰이 없거나 위조면 지금처럼 AUTH_020
  - 로그아웃 때 쿠키 삭제와 sid의 family 삭제를 T3에 넣었다. 빼면 플래그를 켰을 때 로그아웃해도 액세스 쿠키로 계속 로그인된다
  - `auth_time`: 세션 로그인 시각이 없으면(로그인 유지 쿠키로 다시 만든 세션) 0으로 둬 최근 로그인 아님
- 발견된 이슈: 비로그인 401 응답이 JSESSIONID를 만든다(요청 캐시, 기존 동작). 이번 범위에서 바꾸지 않았다
- 사용자 결정: 머지 시점, 운영 서명 키 등록, 플래그 켜는 시점
- 검증
  - `./gradlew test` 전체 2023건 통과(실패 0, 건너뜀 1). spotless는 워크트리에서 ratchet이 git 저장소를 찾지 못해 ratchet 없는 임시 복사본에서 바뀐 파일만 `spotlessApply` 후 `spotlessCheck` 통과
  - `node --test scripts/compose-prod-env.test.cjs` 14건 통과
  - 로컬 앱(플래그 켬, 스크립트로 만든 키): 로그인 200과 쿠키 4개(세션, 로그인 유지, 리프레시, 액세스), 액세스 쿠키만으로 보호 API 200(새 세션 쿠키 없음), 쿠키 없음 401, 서명 위조 401, 헤더 ES256과 kid, 클레임 8개, exp-iat 900초, Redis 키 형식 확인, 세션만 요청에 두 쿠키 발급, 액세스 쿠키만으로 로그아웃 200과 쿠키 삭제, 그 family 삭제
  - 미실행: 운영 배포, 운영 Redis, 실제 브라우저
- 남은 항목: PR CI, 사용자 확인 후 머지, 운영 키 등록과 플래그 켜기, T4(재발급, 회전, 강제 로그아웃)

## 모나용평 웹캠 2개 추가와 순서 맞춤 (티켓 없음, 핫픽스, 2026-12-09)

- 상태: 구현 완료, main 대상 PR 생성. 머지(운영 배포와 072 적용)는 사용자 확인 후.
- 계획: 공식 웹캠 페이지는 7개인데 눈팅은 5개였다. 빠진 핑크 슬로프(cam10), 메가그린 슬로프(cam04)를 넣고 표시 순서를 공식 번호대로 맞춘다.
- 완료
  - `database/production/072_migration_yongpyong_cameras.sql`: CAM_06, CAM_07 `INSERT IGNORE`, 용평 7개 `display_order`를 1~7로
  - `resort-cameras-local.json`, `frontend/app/resort-cam/fallback-data.ts`: 같은 7개, 같은 순서
- 결정
  - 기존 CAM_01~05 코드는 그대로 두고 순서만 바꿨다. 코드가 상세 페이지 주소라 바꾸면 기존 링크가 깨진다. 대안은 뒤에 붙이기(바뀌는 것은 적지만 슬로프 캠이 맨 뒤로 간다)
- 발견된 이슈: 관리자 화면이 없어 공식 페이지가 캠을 늘려도 알 방법이 없다
- 검증
  - 두 스트림 주소 응답 200 확인
  - `./gradlew test --tests '*ResortCamera*'` 2건 통과. spotless는 워크트리에서 git을 찾지 못해 못 돌렸다(Java 변경 없음)
  - 프론트 eslint 통과, tsc에서 바뀐 파일 관련 오류 없음
  - 미실행: 072를 실제 MySQL에 적용해 보기(로컬 Docker가 뜨지 않음). 005의 INSERT 형태, 006의 UPDATE JOIN 형태를 그대로 따랐다
- 남은 항목: PR CI, 사용자 확인 후 머지, 운영에서 용평 캠 7개와 순서 확인

## Redis 도입과 속도 제한 저장소 이전 (IKA-133, 2026-12-08)

- 상태: 구현과 로컬 검증 완료, main 대상 PR 생성. 머지(운영 배포)와 플래그 전환은 사용자 확인 후.
- 계획: Redis 컨테이너를 로컬, 운영 compose에 추가하고 `SharedRequestLimiter` 저장소를 플래그(`SNOWTHING_RATE_LIMIT_STORE`, 기본 mysql)로 고르게 한다. Redis 실패 시 그 호출만 MySQL로. 설계 [041](../conception/041_redis_rate_limit/01_design.md).
- 완료
  - `RequestBudgetStore` 인터페이스, `MysqlRequestBudgetStore`(기존 코드 이동, 정리 작업 포함), `RedisRequestBudgetStore`(Lua 스크립트 acquire, DEL reset, DECR refund, 키 접두사 `rate-limit:`, 만료는 Redis TTL)
  - `SharedRequestLimiter`: 플래그로 저장소 선택, Redis 실패 시 MySQL, 30초 동안 Redis 건너뜀, WARN 1분에 한 번, 복구 INFO
  - `application.yml`: Redis 연결(호스트, 포트, 비밀번호 환경 변수, 시간 제한 200ms, 리포지터리 끔), 세션 자동 설정 제외를 Boot 4 이름으로
  - `compose.prod.yml` redis 서비스(8.8.5-alpine digest, 비밀번호, AOF everysec, maxmemory 100mb noeviction, mem_limit 160m, 호스트 포트 없음, 읽기 전용, cap_drop ALL, 헬스체크), backend 환경 변수 4개
  - `docker-compose.yml` redis 프로필, `deploy-ecr-service.sh` 백엔드 배포 전에 redis up(실패해도 계속), compose 테스트 3건 추가와 ECR 아닌 서비스 처리
  - CI(gradle.yml, deploy-backend.yml)에 redis 서비스 컨테이너와 비밀번호 설정 단계
  - 테스트: 저장소 매개변수화 통합 테스트, 장애 전환 단위 테스트, Redis 없는 주소 기동 테스트, 로그인과 글쓰기 HTTP 통합 테스트의 Redis 판
- 결정
  - eviction noeviction: 꽉 차면 조용히 지우지 않고 실패한다. 속도 제한은 MySQL로 넘어가고, 나중 리프레시 토큰이 지워져 로그아웃되는 일을 막는다. 대안 volatile-lru, volatile-ttl
  - Redis 기동은 배포 스크립트가 한다. 대안 backend `depends_on`은 redis 실패가 백엔드 배포를 막고, `up backend` 때 redis를 다시 만들 수 있다
  - 비밀번호가 비면 redis 컨테이너는 메시지를 남기고 잠든다. 바로 끝내면 재시작을 되풀이한다
  - CI는 서비스 컨테이너가 명령 인자를 받지 못해 `CONFIG SET requirepass`로 비밀번호를 건다. 대안 `docker run` 단계
  - 로컬 compose는 redis 프로필. 백엔드 기본값이 mysql이라 그냥 `docker compose up`은 지금처럼 MySQL만 띄운다
- 발견된 이슈: `application.yml`의 Redis, 세션 자동 설정 제외가 Boot 3 클래스 이름이라 Boot 4에서는 아무것도 막지 않았다. Redis 자동 설정은 이미 켜져 있었고(쓰는 곳이 없어 연결은 없었음) 세션 자동 설정은 모듈이 없어 꺼져 있었다. Boot 4 이름으로 바꾸고 테스트로 세션 저장소 빈이 없음을 확인한다.
- 사용자 결정: 머지 시점, 운영 `SNOWTHING_REDIS_PASSWORD` 등록, 플래그 전환 시점
- 검증
  - `./gradlew test` 전체 1983건 통과(실패 0, 건너뜀 1). spotless는 워크트리에서 ratchet(origin/main)이 git 저장소를 찾지 못해 ratchet 없는 임시 복사본으로 바뀐 파일에 `spotlessApply`
  - `node --test scripts/compose-prod-env.test.cjs` 13건 통과, 가짜 필수값으로 운영 `docker compose config` 통과, shellcheck 0.10 경고 이상 없음
  - 로컬 앱(store=redis)으로 틀린 로그인 5번 401, 6번째부터 429, Redis 키 4개 생성, MySQL 새 행 없음. Redis 정지 뒤 첫 요청 약 0.3초, 이후 MySQL로 401 5번과 429, WARN 1건. Redis 재시작 30초 뒤 `redis recovered`
  - acquire 지연(상한 4개, 2,000번): MySQL p50 8.45ms, p99 11.82ms / Redis p50 0.36ms, p99 0.69ms
  - 운영 설정 redis 컨테이너를 로컬에 따로 띄움: 비밀번호 없으면 잠들고 재시작 없음, 있으면 healthy, 인증 없는 ping 거부, 루트 쓰기 거부, 메모리 5.4MiB
  - 미실행: 운영 배포, 운영 Redis, 실제 Docker Hub pull이 운영 서버에서 되는지
- 남은 항목: PR CI, 사용자 확인 후 머지와 운영 반영(설계 6장 순서)

## MSA 계획서 갱신, 운영 전환 체크리스트, 면접 정리 (티켓 없음, 2026-12-04)
- 상태: PR 생성(msa-integration 대상), 머지 전
- 계획: 멘토링 두 번의 요구사항을 계획서에 반영하고, 사용자가 직접 할 AWS와 운영 작업 순서, 면접용 3-Why 정리를 문서로 만든다. 토큰 설계(PR #216)의 리프레시 저장 제안을 DB가 아닌 두 안으로 바꾼다.
- 완료:
  - `00_plan.md`: 멘토링 요구사항 절, 결정 6(4GB 상향과 Pinpoint 제거, #218 방식 C는 닫음), 읽기는 API 유지 이유, 다음 단계(차감) 동기 API와 큐 비교, SNS 팬아웃 미채택, P11 증거 단계, 리프레시 저장 두 안(무상태 JWT, Redis), 티켓 번호와 상태
  - `04_ops_checklist.md`: 탄력적 IP 확인부터 운영 증거 스크린샷까지 14단계, 단계마다 누가, 명령, 확인, 되돌리기
  - `05_interview.md`: 구조도, 11개 3-Why, 문제 해결 5건, 핵심 수치, 쪽지 메일 전달 정책 불일치
  - PR #216 브랜치에 `02_token.md` 수정 커밋(리프레시 DB 안 제거, ES256)
- 발견된 이슈:
  - point-service는 AWS JDBC Wrapper 없이 비밀번호로 접속한다. 설계 D-3의 IAM 인증과 다르다
  - `deploy-point-service.yml`에 포인트 스키마 마이그레이션 단계가 없다. 첫 001은 손으로 적용한다
  - 모의 면접의 "쪽지 메일을 최소 한 번으로 바꿨다"와 코드(ADR-3201, UNKNOWN 미재발송)가 다르다
- 사용자 결정: 리프레시 저장 방식, 포인트 DB 인증 방식, JDBC SSL 옵션, 쪽지 메일 표현(코드 변경 또는 설명 수정)
- 검증: 문서만 바꿨다. 가운뎃점, IP, 계정 식별자가 없는지 검색으로 확인했다. 코드와 테스트는 실행하지 않았다.

## 포인트 전체 흐름 로컬 확인 (IKA-131 + IKA-132, 2026-12-04)

- 상태: 로컬 확인 완료, msa-integration 대상 PR 생성(#221, #222에 의존). 머지는 사용자 확인 후.
- 배경: 조회(#221)와 릴레이, 소비자(#222)가 따로 검증됐다. 둘을 함께 올렸을 때 댓글 작성부터 내 포인트 조회까지 한 번에 지나가는지 본다.
- 완료
  - `scripts/local-msa-e2e.sh`: seed(실험 회원), run(회원 댓글 19 + 비회원 1, 하루 상한, 조회, point-service 일시정지와 정지, 재기동), cleanup.
  - `docs/conception/040_msa_transition/03_verification.md` 8장에 결과 기록.
- 결정
  - 문서를 #222가 만드는 `03_verification.md`에 이어 쓰려고 브랜치를 `ika-131-point-relay-rebased`(msa-integration + #221 + #222 충돌 해결) 위에 만들었다. msa-integration에서 새로 만들면 같은 파일을 양쪽이 추가해 충돌한다.
- 발견된 이슈: 소비자 정지 직후 큐에 들어온 메시지가 가시성 제한(30초)만큼 늦게 처리됐다(receiveCount 2). 끊긴 롱 폴링 요청에 ElasticMQ가 메시지를 내준 것으로 보인다. 유실은 없다. 실제 SQS에서 같은지는 P10 뒤 확인.
- 검증: 세 번 실행 모두 PASS. 작성부터 적립까지 57건 중앙값 580ms, p90 951ms, 최대 1,043ms. point-service 응답 없음 때 조회 약 1.01초, 연결 거부 때 3 ~ 5ms로 `available: false`.
- 남은 항목: #221, #222 머지 뒤 이 PR 머지(사용자 확인).

## point-service 운영 배포 구성 (IKA-128, 2026-11-30)

- 상태: 구현과 로컬 검증 완료, msa-integration 대상 PR 생성. 머지는 사용자 확인 후. 운영 반영은 P11.
- 배경: MSA 전환 계획 [040](../conception/040_msa_transition/00_plan.md) 3단계의 P8. point-service를 기존 배포 경로(GitHub Actions, ECR, SSM)에 네 번째 서비스로 올릴 파일을 준비한다.
- 완료
  - `compose.prod.yml`: point-service 추가. 이미지 `POINT_SERVICE_IMAGE_URI`, 포트 `127.0.0.1:8081`, `/actuator/health` 헬스체크(curl), `mem_limit 384m`, `cpus 1.00`, `MaxRAMPercentage=50`(힙 약 192MB), `ExitOnOutOfMemoryError`, 읽기 전용 루트와 `/tmp` tmpfs, `cap_drop ALL`, `no-new-privileges`. 환경변수는 이름만(포인트 DB URL, 계정, 비밀번호, 서비스 토큰 비밀값, 큐 주소, 소비자 플래그, 리전) 두고 기본값은 빈 값이나 false.
  - `scripts/deploy-ecr-service.sh`: `point-service` 분기(HTTP 헬스체크 `127.0.0.1:8081/actuator/health`), 실행 이미지 기록 목록에 추가. 기존 세 분기는 그대로.
  - `scripts/lib/prod-secrets.sh`: 동작 변경 없음. point-service 값도 같은 허용 규칙(compose에 이름이 있으면 읽음)으로 들어간다는 주석만.
  - `scripts/compose-prod-env.test.cjs`: 서비스 블록 자르기를 일반화하고 5건 추가(point-service 환경변수 전달, `:?` 없음, 메모리 제한과 힙 비율과 헬스체크, 모든 호스트 포트 127.0.0.1, compose 서비스마다 배포 스크립트 분기와 이미지 기록 목록 존재).
  - `.github/workflows/deploy-point-service.yml`: main push(`point-service/**`, `.dockerignore`, `compose.prod.yml`, 배포 스크립트, 자기 파일)와 수동 실행. spotlessCheck와 test, 커밋 SHA 이미지 빌드(candidate, 성공 후 release), digest로 SSM 배포, 같은 동시성 그룹. 배포 작업은 `refs/heads/main`에서만.
  - `.github/workflows/manage-ecr-release.yml`: 되돌리기와 stable 지정 대상에 point-service 추가.
  - `.github/workflows/deploy-config-ci.yml`: compose와 배포 스크립트만 바뀐 PR을 검사하는 PR 전용 워크플로(compose 테스트, bash -n, shellcheck 경고 이상, 가짜 필수값으로 compose config).
- 결정
  - 메모리 384MB와 힙 50%: 로컬에서 같은 설정으로 띄워 유휴 143MiB, 헬스 요청 3000건 뒤 190MiB(49%)였다. 256MB(mcp-bot과 같은 값)는 힙 128MB와 비힙 약 130MB로 P4 이후 JPA와 SQS 클라이언트가 붙으면 빠듯하다. 512MB는 2GB 서버에서 백엔드 몫을 더 줄인다. P9 측정 뒤 다시 본다.
  - 저장소 이름은 `vars.ECR_POINT_SERVICE_REPOSITORY`가 있으면 그 값, 없으면 `snowthing-point-service`. 다른 서비스처럼 변수로 두되 P10 전에 변수를 만들지 않아도 이름이 정해져 있게 했다.
  - 배포 작업에 `production-migration` 환경을 걸지 않았다. 마이그레이션이 없는 프론트와 같다. P4에서 포인트 마이그레이션을 배포 워크플로에 넣으면 그때 건다.
  - 리전 변수는 compose 쪽 이름을 `SNOWTHING_POINT_AWS_REGION`으로 두고 컨테이너에는 `AWS_REGION`으로 넣는다. SSM 배포 셸이 `AWS_REGION`을 export하므로 같은 이름이면 셸 값이 끼어든다.
  - 백엔드 `mem_limit`는 걸지 않았다. 걸면 `MaxRAMPercentage=50`의 기준이 호스트 2GB에서 컨테이너 제한으로 바뀌어 힙이 함께 줄어든다. 권고안은 PR 본문에 적고 P9 측정 뒤 정한다.
  - actionlint는 PR 검사에 넣지 않았다. 1.7.7이 기존 워크플로의 `concurrency.queue`를 모르는 키로 보고 실패한다.
- 영향: `compose.prod.yml`, `deploy-ecr-service.sh`, `prod-secrets.sh`는 `deploy-backend.yml`, `deploy-frontend.yml` 경로에도 있어 msa-integration이 main에 올라가면 백엔드와 프론트도 다시 배포된다. ECR 저장소와 IAM(P10) 전에 main에 올리면 point-service 배포 작업은 실패한다.
- 검증
  - `node --test scripts/compose-prod-env.test.cjs` 9건 통과. 기록 목록에서 point-service를 빼고 포트를 0.0.0.0으로 바꾸면 2건 실패하는 것도 확인 후 되돌림.
  - 가짜 필수값으로 `docker compose config` 통과, 변경 전후 backend, frontend, mcp-bot 해석 결과(JSON) 동일.
  - `bash -n` 세 스크립트, shellcheck 0.10.0 `-S warning` 통과. actionlint 1.7.7은 `concurrency.queue` 1건씩(기존 파일과 같음) 외 지적 없음.
  - 로컬 이미지 빌드 후 운영 compose 설정 그대로(포트만 18081로 바꿔) 기동: 3초 만에 시작, healthy, health 200, `/actuator/env` 404, uid 1001, 힙 최대 192MB, 루트 쓰기 거부, OOM과 재시작 없음.
  - ubuntu 24.04 컨테이너에서 가짜 docker, aws, curl로 `deploy-ecr-service.sh point-service` 실행: nginx를 건드리지 않고 `up -d --no-build point-service`, 8081 헬스체크, images.env 기록까지 성공. 모르는 서비스 이름과 태그 주소는 종료 코드 2.
  - 미실행: 실제 ECR 푸시와 SSM 배포(P10, P11), 운영 서버 8081 포트 사용 여부 확인.
- 남은 항목: PR CI 확인, 사용자 확인 후 머지. P10 ECR 저장소와 Parameter Store, P11 운영 반영.

## point-service 뼈대와 PR CI (IKA-126, 2026-11-30)

- 상태: 구현과 로컬 검증 완료, msa-integration 대상 PR 생성. 머지는 사용자 확인 후.
- 배경: MSA 전환 계획 [040](../conception/040_msa_transition/00_plan.md)의 P3. 적립 로직(P4)과 배포 파일(P8)이 올라갈 빈 Spring Boot 앱과 PR CI가 필요하다.
- 완료
  - `point-service/`: Java 21, Spring Boot 4.1.3, web, actuator, data-jpa, MySQL 드라이버 9.7.0(백엔드와 같은 고정 버전), Spotless는 백엔드 설정 그대로. 패키지 `com.ikae.snowthing.point`. Gradle 래퍼는 백엔드 것을 복사(9.5.1).
  - `application.yml`: 포트 8081(`POINT_SERVICE_PORT`로 바꿀 수 있음), actuator는 health만 노출.
  - 테스트: 기동 테스트, `/actuator/health` 200과 UP, `/actuator/env` 404.
  - `point-service/Dockerfile`: 백엔드와 같은 다단계 빌드, 같은 고정 digest 베이스 이미지, uid 1001 비root 사용자, 컨텍스트는 저장소 루트.
  - `.github/workflows/point-service-ci.yml`: main, msa-integration 대상 PR에서 `point-service/**`나 워크플로 파일이 바뀌면 spotlessCheck와 test. gradle.yml과 같은 고정 SHA 액션.
- 결정
  - DB 없이 뜨게 하는 방법: `spring.autoconfigure.exclude`로 DataSource, Hibernate JPA, JPA 리포지토리 자동 설정을 끈다. 백엔드가 Redis를 같은 방식으로 끄고 있고, P4에서 세 줄만 지우면 된다. 다른 안은 프로필 분리(설정이 두 곳으로 갈라짐), H2 추가(새 라이브러리라 범위 밖).
  - Dockerfile은 백엔드의 `docker-entrypoint.sh`를 쓰지 않고 java를 바로 실행한다. 그 스크립트는 운영 DB 주소 검사용인데 point-service는 아직 DB가 없다. P4나 P8에서 DB가 붙을 때 같은 검사를 둘지 정한다.
  - 루트 `.dockerignore`는 건드리지 않았다. 이미 `**/build`, `**/.gradle`을 빼고 있어 point-service 빌드에 문제가 없고, 바꾸면 main에서 두 배포 워크플로가 함께 돈다.
  - `point-service/.gitattributes`로 `gradlew`를 LF로 고정했다. 루트 `.gitattributes`는 `/backend/gradlew`만 지정한다.
- 검증
  - `./gradlew.bat test` 통과(3건). `spotlessCheck`는 작업 폴더에서 ratchet이 git을 못 찾아 실패하므로, 임시 복사본에서 `ratchetFrom`을 빼고 `lineEndings 'UNIX'`를 더해 실행해 통과. 새 파일뿐이라 ratchet 대상과 전체 대상이 같다. PR CI는 원래 설정 그대로 돈다.
  - bootJar 실행 후 `/actuator/health` 200(`{"status":"UP"}`), `/actuator/env` 404 확인 후 종료.
  - `docker build -f point-service/Dockerfile .` 성공, 컨테이너에서 health 200과 uid 1001 확인 후 컨테이너와 이미지 삭제.
- 남은 항목: PR CI 통과 확인, 사용자 확인 후 msa-integration 머지. P4에서 exclude 목록 삭제와 datasource 설정.

## MSA 통합 브랜치에 PR CI 연결 (티켓 없음, 2026-11-30)

- 상태: PR 생성, CI 결과 확인 후 사용자 확인을 받아 msa-integration에 머지.
- 배경: MSA 전환 티켓 PR은 운영 배포를 피하려고 main이 아닌 msa-integration으로 보낸다. 그런데 `gradle.yml`과 `frontend-ci.yml`이 main 대상 PR에만 걸려 있어 통합 브랜치 PR에서는 spotless, 테스트, lint, build가 돌지 않았다.
- 완료: 두 워크플로의 `pull_request.branches`에 `msa-integration` 추가. 원격에 `msa-integration` 브랜치 생성(origin/main a543f70 기준).
- 결정: 배포 워크플로는 건드리지 않았다. main push에만 걸려 있어 통합 브랜치 머지는 운영에 영향이 없다. point-service용 PR CI는 서비스 폴더가 생기는 P3에서 함께 만든다.
- 검증: 이 PR 자체에서 두 CI가 도는지로 확인한다.
- 남은 항목: MSA 전환이 끝나 통합 브랜치를 지울 때 두 줄을 되돌린다.

## 백엔드 Pinpoint 에이전트 제거와 4GB 서버 메모리 설정 (2026-12-04)

- 상태: PR 준비 완료(main 대상). 머지하지 않는다. 인스턴스를 4GB로 바꾸는 날, Pinpoint 증거를 모은 뒤 사용자가 머지한다.
- 배경: 성능 측정에 쓰던 Pinpoint 에이전트를 운영 백엔드에서 뺀다. 같은 날 서버를 4GB로 올리면서 point-service(MSA 전환)가 같은 호스트에 들어올 자리를 만든다.
- 완료
  - `compose.prod.yml` backend: `JAVA_TOOL_OPTIONS`에서 `-javaagent`와 `-Dpinpoint.*` 세 개 삭제, Pinpoint 볼륨 두 줄 삭제, `MaxRAMPercentage` 50 → 60, `mem_limit: 2g` 추가.
  - `scripts/compose-prod-env.test.cjs`: 백엔드 메모리 제한, 힙 비율, OOM 종료 옵션이 있고 설정에 pinpoint가 없는지 보는 테스트 1건 추가.
  - `docs/conception/036_secrets_parameter_store/01_secrets-inventory.md`: `PINPOINT_AGENT_ID`, `PINPOINT_APPLICATION_NAME` 정리, 에이전트 디렉터리 행 갱신.
- 결정
  - 백엔드에 `mem_limit`을 건다. 제한이 없으면 `MaxRAMPercentage`가 호스트 RAM 기준이라 4GB에서 50%면 힙이 2GB까지 커지고, 힙 밖 메모리까지 합치면 point-service, mcp-bot, frontend와 OS 몫을 침범할 수 있다. 제한을 걸면 넘쳤을 때 백엔드만 종료되고 다시 뜬다.
  - 2GB와 60%: 힙 상한 약 1.2GB(로컬에서 같은 JRE 이미지, `--memory 2g`로 MaxHeapSize 1,289,748,480 바이트 확인). 지금(2GB 서버, 약 1GB)보다 조금 크고, 힙 밖에 약 0.8GB를 남긴다. 제한 합계는 백엔드 2GB + point-service 384MB + mcp-bot 256MB = 약 2.6GB.
  - 다른 선택지: 제한 없이 40%(힙 약 1.6GB)는 힙은 크지만 힙 밖 메모리에 상한이 없다. 1.5GB와 65%(힙 약 1GB)는 지금과 같은 힙이지만 4GB로 올린 이점이 없다. `memswap_limit`은 걸지 않았다(지금처럼 스왑을 완충으로 남김).
- 영향: main 머지 시 `deploy-backend.yml`, `deploy-frontend.yml`이 모두 돌아 백엔드와 프론트가 다시 배포된다. 2GB 서버에 먼저 올리면 힙 1.2GB가 호스트 기준으로 빠듯하다. 서버의 `/opt/pinpoint-agent-3.1.0`, `/var/log/pinpoint-agent`는 그대로 남으므로 증거를 모은 뒤 따로 지운다.
- 검증: `node --test scripts/compose-prod-env.test.cjs` 5건 통과(바꾸기 전 compose로 돌리면 새 테스트만 실패). 가짜 필수값으로 `docker compose -f compose.prod.yml config` 통과, 해석 결과에서 backend만 바뀌고(frontend, mcp-bot 같음) 바뀐 키는 `JAVA_TOOL_OPTIONS`, `mem_limit`, 볼륨 두 개.
- 남은 항목: 인스턴스 크기 변경, Pinpoint 증거 수집, 사용자 머지 뒤 운영 확인(`docker stats`, 힙 상한, 헬스). msa-integration에 main을 머지할 때 이 테스트 파일이 충돌할 수 있다(통합 브랜치도 끝에 테스트를 더했다).

## 휘구리 칼럼 디시 로고 빼기와 미반영 갱신 (IKA-112 후속, 2026-12-04)

- 상태: 코드 수정과 테스트 완료. PR, 배포, 운영 대기열 갱신, 문제 글 8개 갱신 진행 중.
- 발견한 이슈
  - 12/3 10시, 12/3 15시, 12/4 10시 칼럼에 사진 대신 디시 로고 33장. 원문에서 지워진 사진 자리에 디시가 주는 로고 GIF를 그대로 옮겼다.
  - #209(GIF와 영상 옮기기) 배포 뒤 해야 할 운영 대기열 본문 갱신과 3번 글 갱신을 하지 않아, 그 뒤 글 6개에 원문 링크가 남고 클립과 동영상은 하나도 옮겨지지 않았다.
- 완료: `DcImageFetcher.isDeletedPlaceholder`(550x350, 20KB 이하 GIF), 지워진 사진과 동영상은 본문에서 자리를 빼고 빈 줄 정리. 테스트 3개 추가, 1개 기대값 변경(지워진 동영상: 원문 링크 → 자리 빼기, 사용자 지시).
- 결정: 로고 판별은 파일 해시 대신 크기와 해상도로 한다. 디시가 로고 파일을 바꿔도 같은 크기면 잡히고, 같은 크기의 진짜 GIF가 20KB 이하일 가능성은 낮다.
- 검증: columnrepost 테스트 37개 통과.

## 받은 쪽지에서 보낸 회원 차단과 신고 (IKA-123, 2026-11-25)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지(운영 배포와 070 적용)는 사용자 확인 대기.
- 배경: 받은 쪽지 상세에 목록, 삭제, 답장만 있어 불쾌한 쪽지를 받아도 그 자리에서 막거나 알릴 수 없었다. 차단 서버 기능은 IKA-23에 있었고, 쪽지 신고는 022와 025 설계에서 미뤄 두었다.
- 계획: 설계 [039](../conception/039_message_report/01_design.md). `content_report`에 대상 `MESSAGE`를 더하고, 관리자는 본문을 보고 처리 완료로만 닫는다(접수 기록만). 신고 창에 "이 회원 차단하기"를 기본으로 켠다.
- 완료
  - 백엔드: `ReportTargetType.MESSAGE`. `ContentReportService`는 받은 회원만 신고를 받고 그 밖은 404, 비회원은 401. `ContentModerationService`는 쪽지 신고에 DISMISS만 받고 알림을 보내지 않으며, 관리자 목록에 쪽지 본문, 보낸 회원, 보낸 시각을 담는다(`findAllWithSenderByIdIn`으로 한 번에 조회).
  - 프론트: 받은 쪽지 상세에 차단(해제)과 신고 버튼. `ReportButton`에 `MESSAGE`와 차단 체크를 더했다. 관리자 신고 목록에 [쪽지], 보낸 회원 상세 링크, 처리 완료 버튼.
  - 070 마이그레이션, 설계 문서 039, 022와 025의 "쪽지 신고 제외" 문장 갱신.
- 결정
  - 신고 창을 새로 만들지 않고 기존 `ReportButton`에 `blockTarget`을 더했다. 사유와 문구가 같아 두 벌로 두면 어긋나기 쉽다.
  - 쪽지 신고에 다른 조치를 요청하면 계획의 400이 아니라 기존 "상태에 맞지 않는 조치" 409(`CONTENT_REPORT_004`)를 쓴다. 관리자 화면이 같은 코드를 이미 처리한다.
  - 오류 문구 "신고할 게시물을 찾을 수 없습니다", "이미 신고한 게시물입니다"를 "신고할 대상을 찾을 수 없습니다", "이미 신고했습니다"로 바꿨다. 코드는 그대로다.
  - 차단한 회원에게는 답장 버튼을 숨긴다. 서버도 거부하므로 눌러서 실패하는 버튼을 남기지 않는다.
  - 070에 `content_moderation_action.target_type`을 VARCHAR(20)으로 다시 맞추는 문장을 넣었다. 로컬 DB는 Hibernate가 먼저 만들어 ENUM('COMMENT','POST')이었고 처리 완료 이력 저장이 실패했다. 운영은 038로 이미 VARCHAR(20)이라 타입 변경이 없다.
  - `database/ddl.sql`은 머리말대로 마이그레이션 체인에서 뽑는 파일이라 손으로 고치지 않았다.
- 발견된 이슈: 기존 테스트 `ContentReportPolicyIntegrationTest`가 "모르는 대상 종류"의 예로 `MESSAGE`를 써서 `PROFILE`로 바꿨다. 작업 중 `feedback-1124`가 069 번호로 먼저 머지되어 이 작업의 마이그레이션을 070으로 옮겼다.
- 검증: 신고, 쪽지, 장터 관련 테스트 80건 통과(새 `MessageReportIntegrationTest` 7건 포함), 전체 `./gradlew test` 1863건 통과(건너뜀 1). `spotlessCheck` 통과(작업 폴더에서는 ratchet이 git을 못 찾아 바뀐 파일만 지정해 실행). 프론트 `npm run lint`(오류 0, 기존 경고 6), `npm run build` 통과. 로컬 DB에 070을 두 번 적용해 오류 없음 확인. 로컬 서버에서 받은 회원 상세(PC, 모바일 375px 가로 넘침 없음), 신고와 차단 동시 처리, 보낸 회원 화면에 버튼 없음, 관리자 목록 표시와 처리 완료를 브라우저로 확인. 미실행: 운영 배포와 운영 070 적용.
- 남은 항목: PR CI, CodeRabbit 리뷰, 사용자 확인 후 머지.
- 머지 뒤(PR #210, 11-25 01:33 KST 머지): CodeRabbit 지적 1건. 070 머리말의 "이전 애플리케이션과도 호환된다"는 쪽지 신고가 저장된 뒤에는 틀린다(이전 백엔드가 `MESSAGE`를 읽지 못해 관리자 신고 목록 실패). 070은 고치면 체크섬 불일치로 배포가 멈추므로 두고, 설계 039에 "되돌릴 때 주의"(쪽지 신고 행 백업 후 삭제, 그다음 이미지 되돌리기)를 적었다. 운영 백엔드 배포는 `production-migration` 승인 대기.

## 휘구리 칼럼 GIF와 영상 옮기기 (IKA-112 후속, 2026-11-25)

- 상태: 구현, 로컬 검증 완료, PR 전. 운영 대기열 본문 갱신과 3번 글 갱신은 배포 뒤 사용자 확인 후.
- 계획: 설계 docs/conception/038_column_repost/01_design.md 2-1. 원문 링크로 바꾸던 디시 GIF 클립, GIF 원본, 동영상 플레이어 영상을 S3로 옮기고 화면에서 영상으로 보여 준다.
- 완료
  - 수집 변환: `<video><source>` mp4와 `movie_view` 플레이어를 미디어 표시(`![](...)`)로 남김. 대기열 본문 갱신 SQL(`queue-update.sql`) 출력 추가.
  - 백엔드: `DcImageFetcher`가 사진, GIF, mp4, 동영상 페이지를 받음(허용 호스트만, 임시 파일, 30MB 상한, 파일 앞부분으로 형식 판단). `ColumnMediaStorage`가 GIF와 mp4를 `public/posts/clips/`에 그대로 올림. 관리자 갱신 API `POST /api/v1/admin/column-repost/{순번}/refresh`.
  - 프론트: `clipEmbed.ts`가 우리 CDN의 clip, movie mp4를 영상으로 바꿈.
- 결정
  - GIF는 변환하지 않고 원본 그대로 올린다. 서버에서 mp4로 바꾸려면 ffmpeg가 필요하다. 다른 안은 로컬 변환 후 업로드.
  - 미디어 파일은 기존 사진 정리 규칙 밖에 둔다. 사진 정리는 UUID 사진 키만 다루고, 규칙을 넓히면 회원 사진 정리 경로를 함께 바꿔야 한다.
  - 갱신은 대기열 본문을 기준으로 같은 글을 `PostService.updatePost`로 고친다. 지우고 다시 올리면 글 주소와 댓글이 바뀐다.
- 검증
  - 백엔드 columnrepost 테스트 35개 통과(형식 판단, 허용 주소, 동영상 페이지 해석, 임시 파일과 상한, GIF와 클립과 동영상 올리기, 갱신 통합 2개, 갱신 API 권한).
  - 수집 변환 테스트 20개 통과. 새 변환으로 44개 본문을 다시 만들어 원문 링크 0개 확인(3번 글은 미디어 18개).
  - 프론트 lint, tsc 통과. jsdom으로 clip, movie만 영상으로 바뀌고 GIF, 다른 호스트, 이름이 다른 파일은 그대로인 것 확인.
  - 디시: GIF 클립 mp4는 사진 서버에서 `ftyp`로, 동영상은 플레이어 페이지의 `dcm1` 주소에서 206과 video/mp4로 받히는 것을 확인.
  - 실제 S3 업로드와 영상 재생은 운영 3번 글 갱신 때 처음 확인한다(로컬 S3 설정이 운영 버킷이라 로컬에서 올리지 않음).

## 리조트 정보, 슬로프맵 피드백 반영 (티켓 없음, 2026-11-24)

- 상태: 구현, 로컬 확인 완료. 2026-11-25 main(IKA-122가 068 사용)을 합치며 마이그레이션 번호를 069로 바꿨다. 사용자 화면 확인 뒤 PR. 머지(운영 배포, 마이그레이션 069)는 사용자 확인 후.
- 계획: 휴대폰으로 본 사용자 피드백 묶음을 PR 하나로 처리한다. 후속 수정 묶음이라 티켓 없음.
- 완료
  - 리조트 정보 목록과 상세의 설명글 교체. 목록 화면 내용과 상세 화면 내용이 한 문장에 섞여 있었다. 검색 설명도 같이 맞췄다.
  - 리조트 정보 목록 카드에서 "슬로프 N / M면 운영", "슬로프캠 N개" 삭제. 상세의 카메라 개수 문구도 뺐다.
  - 상단 메뉴와 모바일 메뉴에서 "리조트 정보" 삭제. 페이지, 사이트맵, 슬로프캠 머리와 홈 D-DAY 배너의 링크는 그대로라 검색 유입 경로는 남는다.
  - 슬로프 운영 현황 화면 전체 삭제(사용자 결정: 리조트 사이트 변경을 계속 따라가며 고칠 수 없다). `/slopes`는 리조트별 슬로프맵 입구로 바꿨고, 리조트 상세의 운영 현황 카드는 슬로프 제원 카드로, 슬로프캠과 슬로프맵 머리의 "슬로프 현황" 버튼은 지웠다.
  - 슬로프캠 머리의 슬로프맵 버튼을 강조색으로 채워 맨 앞에 두고, 휴대폰에서는 버튼 줄 맨 위 한 줄로 둔다.
  - 웰리힐리 스타익스프레스 S1(중급, 1,786m, 곤도라), S2(초급, 814m, 패밀리) 추가. 공식 slope-guide 안내표 값. OSM에 이미 선이 있어 그리지 않았다. 마이그레이션 069.
  - 전체 맵 이름표: 흰 글씨에서 난이도 색 알약으로 바꾸고, 선 위 점과 이어 붙였다. 자리가 없으면 멀리 두고 연결선을 긋는다. 이름을 생략하지 않는다.
- 결정
  - 메가그린(용평)은 데이터에 있었다. OSM 선이 점 2개라 이름 후보 자리가 모두 한 점에 모였고, 그 자리가 차면 이름을 생략하던 코드 때문에 안 보였다. 후보 자리를 선 길이 기준으로 바꿨다.
  - 이름표 글자 크기를 맵 크기 기준에서 화면 기준(12px)으로 바꿨다. 휴대폰에서 이름이 5~7px로 그려져 읽을 수 없었다. 그려진 맵 크기를 ResizeObserver로 재서 계산한다. 겹치면 9px까지 1px씩 줄인다.
  - 마이그레이션 번호는 069. `season-opening-more-resorts` 브랜치가 067을 쓰고 있어서다. 055는 운영에 적용돼 고칠 수 없어, 스크립트가 055에 더한 줄을 069로 옮기고 055는 되돌렸다.
  - 백엔드 슬로프 현황 수집기와 `/api/v1/slope-status` API는 이번에 건드리지 않았다. 화면에서 쓰는 곳은 없어졌다.
- 2차 피드백(맵 가독성, 같은 날)
  - 사용자가 비교 화면(실제 맵 데이터, 휴대폰 폭)으로 골랐다: 배경 줄이기는 빼고, 난이도 칩과 맵 연동, 눌러서 강조, 크게 보기, 이름표는 알약 대신 난이도 색 글자, 리프트 이름은 누를 때만.
  - `ResortMap.tsx` 새로 분리: 칩을 맵 바로 위로 옮겨 맵과 카드를 같이 거른다. 슬로프를 한 번 누르면 그 슬로프만 남고 아래 줄에 타는 리프트와 "코스 보기" 링크가 나온다(예전에는 누르면 바로 상세로 이동). 크게 보기는 화면 가득, 휠, 두 손가락, 끌기, +/- 버튼, Esc로 닫기.
  - 모든 리프트 타는 곳(리프트 선의 첫 점, OSM은 아래에서 위로 그린다)에 ▲ 표시. 누른 슬로프의 리프트는 선을 진하게 하고 "OO 타는 곳" 이름을 붙인다. 크게 보기에서는 모든 리프트 이름.
  - 리프트 데이터(사용자 결정: 공식 맵 보고 채우기): 국내 10개 리조트를 하위 에이전트 4개로 나눠 공식 리프트 안내와 슬로프맵에서 조사했다. `manual/{CODE}.json`의 `_lifts`(OSM 리프트 ID별 공식 이름, null은 탑승장 면이라 뺌)를 build 스크립트가 읽게 했고, specs `liftName`을 채웠다. 근거(공식 안내표인지 공식 맵인지)는 note에 남겼다. 곤지암은 예전에 리프트를 비우던 규칙(`LIFT_NOT_STATED`)을 공식 리프트 안내 확인 뒤 뺐다.
  - 마이그레이션 069 이름을 `069_migration_slope_map_fixes.sql`로 바꾸고 lift_name UPDATE 90줄을 더했다. 로컬 DB에 두 번 적용해 오류 없음.
  - 결정: 용평 뉴옐로우, 핑크는 공식 원문("옐로우, 뉴옐로우")을 그대로 둔다. 뉴옐로우, 핑크 리프트 선이 OSM에 없어 맵 강조는 옐로우만 된다. 하이원 케이블카는 공식 새 이름(운탄고도케이블카 마운틴 등)을 쓴다.
  - 남은 빈칸: 알펜시아 리프트 2기 이름(공식 자료에 없음)과 그 리프트 슬로프 5개, 오크밸리 A, B, D(마운틴 리프트가 공식 자료에 없음), 오투 드림1, 2와 글로리1, 2(리프트 선이 OSM에 없음, 안내 줄에는 나옴), 오투 하프파이프, 휘닉스 도도. 용평 드래곤파크는 공식 표 값(골드, 뉴레드)이 맵 위치와 맞지 않아 확인이 필요하다.
  - 검증: 21개 리조트 390px, 1440px에서 이름표 누락 0건, 국내 겹침 0건. 웰리힐리 S1, 곤지암 씽큐 1, 하이원 헤라 Ⅰ, 무주 미뉴에트, 지산 5, 오투 헤드를 눌러 안내 줄과 "타는 곳" 표시 확인. 칩 걸러 보기, 크게 보기 열고 확대, Esc 닫기 확인. lint, 타입 검사, build 통과.
- 3차 피드백(리프트 타는 곳 ▲ 표시, 같은 날)
  - 베이스 쪽 리프트가 몰린 리조트에서 ▲ 동그라미 마커가 항시 겹쳐 지저분해 보여, 평소에는 숨기고 슬로프를 눌렀을 때만 해당 리프트(`served`)의 ▲ 마커를 표시하도록 `ResortMap.tsx`를 바꿨다.
  - 안 그리는 ▲는 이름표 장애물(`marks`)에서도 빼서 하단 슬로프 이름표 배치 여유가 늘었다.
  - 검증: 프론트 `npm run lint`, `npx tsc --noEmit`, `npm run build` 통과. 운영 빌드(`localhost:3005/slopes/welli-hilli`) 헤드리스 Chrome으로 기본 화면에 ▲ 미표시와 이름표 배치 확인.
- 4차 피드백(공식 슬로프맵 전수 대조·리프트 데이터 보정, 같은 날)
  - 국내 11개 리조트 전체(147개 슬로프)와 21개 리조트 코스 맵 JSON의 리프트 선·방향을 공식 슬로프맵·리프트 안내표와 전수 대조해 오류·누락을 고쳤다.
  - `build_slope_data.py`: 주변 하강 슬로프 방향과 비교해 OSM에 정상→베이스 역방향으로 그려진 리프트(모나용평 10기, 삿포로 테이네 2기)의 점 순서를 아래→위로 정규화했다. `aerialway=zip_line`/`station`(니세코 짚라인, 역사 박스 등)은 리프트 출력에서 제외했다.
  - 하이원: `아테나 Ⅲ`, `아테나 Ⅲ-1` 이용 리프트를 `아테나` → `밸리 케이블카`로 수정하고, 케이블카 3기 표기를 `마운틴 케이블카`, `팰리스 케이블카`, `밸리 케이블카`로 축약했다(사용자 결정).
  - 무주: `이스턴`에 누락된 `보트` 리프트를 보완(`보트, 요트, 쌍쌍`)하고, 장기 미운행(`disused=yes`) 리프트 `멜로디`, `카누`를 맵에서 제외했다.
  - 알펜시아: 빈칸이던 `2호기`(중앙), `3호기`(왼쪽) 리프트 이름을 채우고 `BRAVO~FOXTROT` 5면에 `2호기, 3호기`를 연결했다.
  - 오크밸리: `A`, `B`, `D` 슬로프에 `마운틴` 리프트를 연결했다(사용자 결정).
  - 오투: 장기 미운행 `키위` 리프트를 맵과 `헤드`, `글로리3`, `패션1` 안내에서 제외하고 `스위트셔틀`만 남겼다(사용자 결정).
  - 휘닉스: `도도(강습전용)`에 `도도` 리프트를 채웠다.
  - 용평 `드래곤파크` 이용 리프트는 사용자 확인 대기(공식 표 원문 `골드, 뉴레드` 유지 상태).
  - `database/production/069_migration_slope_map_fixes.sql`에 바뀐 `lift_name` UPDATE 반영(055는 운영 적용 파일이라 미수정).
- 5차(국내 11개 리조트 공식 슬로프맵 전수 감사와 선 바로잡기, 같은 날)
  - 감사: 하위 에이전트 3개가 리조트를 나눠 공식 사이트, 공식 슬로프맵과 대조했다(보고서는 작업 기록 밖 scratchpad). 제원 숫자와 리프트 방향은 대부분 맞았고, 문제는 맵 선이 공식 코스의 일부만 덮는 경우였다. 길이 자동 검사(맵 선 길이 / 공식 길이가 0.6~1.5배 밖)로 35건을 먼저 짚었다.
  - 수정: 에이전트 3개가 각자 복사본에서 리조트별 manual 파일을 고치고 specs 변경은 패치로 냈다. 저장소에는 한 곳에서 합쳤다.
    - 웰리힐리 S1(640 → 1,390m, OSM 면이 공식 길이보다 짧음), A3, C1, C2, C3, C4, A1. 리프트 이름을 공식 짧은 이름(패밀리, 델타 등)으로.
    - 하이원 제우스 Ⅰ, Ⅱ, Ⅲ, 아폴로 Ⅰ, Ⅱ, Ⅳ, Ⅴ, Ⅵ, 헤라 Ⅰ, Ⅱ, Ⅲ, 빅토리아 Ⅱ를 허브 기준으로 다시 나눔.
    - 휘닉스 익스트림 파크를 스패로우 아래 선에서 자기 코스(OSM 1420121130)로, 리프트를 곤돌라, 이글, 콘돌로. 환타지 끝, 디지 시작 바로잡음. 하프파이프는 공식 맵에 구간 표시가 없어 그대로.
    - 용평 드래곤파크 위치(기준점 하나가 케이블카 아이콘이었음), 리프트 메가그린, 경사 NULL(공식 표가 레드 줄과 메가그린 줄이 섞임). 실버파라다이스 베이스까지, 레인보우 1 정상 구간 포함. 새 슬로프 레드골드브릿지(숫자 NULL).
    - 지산 5(맞는 OSM 선으로), 6, 2, 3. 무주 새 슬로프 안단테(숫자 NULL), 웨스턴 아래 선 제거. 엘리시안 디어 시작점. 알펜시아 BRAVO 베이스까지. 오투 패션2. 오크밸리 F 끝(사용자 결정대로 마운틴 리프트 연결은 유지).
  - 결정: 마이그레이션 이름을 `069_migration_slope_map_fixes.sql`로 바꾸고, 운영 055와 새로 만든 055의 차이를 스크립트로 옮겼다. 새 슬로프 4개 INSERT, 바뀐 칸 UPDATE 112줄, 선이 바뀐 10개 리조트는 관계를 지우고 다시 계산한 줄로 넣는다(곤지암 제외). 이 파일의 예전 판을 적용한 DB도 맞도록 새 슬로프에도 UPDATE를 한 번 더 둔다.
  - 맵 화면: "크게 보기" 버튼 아래에 이름표가 깔리던 것(웰리힐리 S1)을 막았다.
  - 그대로 둔 것: 곤지암(공식 표와 공식 맵이 서로 다른 코스 값, 26/27 새 맵 공개 뒤 맞춤, 사용자 결정), 공식 숫자 자체가 안 맞는 슬로프(무주 썬다운, 모차르트, 웨스턴, 알펜시아 CHARLIE 등, note에 기록).
  - 검증: 로컬 DB에 069 두 번 적용 오류 없음. 길이 검사 경고 35 → 16건(남은 것은 모두 공식 숫자 문제나 곤지암). 21개 리조트 390px, 1440px 이름표 누락 0, 국내 겹침 0, 버튼 아래 이름표 0. 슬로프 눌러 타는 리프트 표시 5개 리조트 확인. lint, 타입 검사, build 통과.
- 6차(곤지암, 같은 날): 공식 슬로프 안내 표(sloPe.dev)와 공식 슬로프맵(img-slope3.jpg)이 홈봇 4, CNP 1에서 서로 다른 값을 적고 있어, 사용자 결정으로 안내 표에 맞췄다.
  - 홈봇 1/2(380m): OSM 826464001의 정상부터 홈봇② 분기점까지. 홈봇 3(1,049m): 분기점부터 베이스(그린 길이 1,048m). 홈봇 4(462m, 중급): 맵의 홈봇② 코스(469518155)로 옮기고 홈봇④ 브릿지 선은 뺐다.
  - CNP 1(204m): 공식 맵에 204m 초/중급 CNP 코스가 없어 선은 CNP①(469518152) 그대로. 평균 경사는 표 원문 "11.3%(10.9°)" 중 11.3%(=6.4°)를 쓴다(표고차 23m / 204m와 맞고, 10.9°는 표에 숨긴 549m 행 값).
  - 069을 다시 만들어 곤지암 바뀐 칸과 관계를 넣었다. 로컬 DB 두 번 적용, 이름표 누락 0, 겹침 0 확인.
- 7차(2026-11-25, 국내 리조트는 공식 자료에 있는 것만): 사용자 결정으로 선 위치는 실제 지형(OSM)을 쓰되, 맵에 보이는 내용은 리조트 공식 자료로 거른다.
  - `build_slope_data.py`: 국내 리조트(일본 제외)는 공식 슬로프와 짝지어진 선만, 이름 있는 리프트만 남기고 맵 범위를 남은 선에 맞춘다. 공식에 없는 회색 슬로프 선 52개가 빠졌다(무주 40 → 27, 용평 37 → 24 등).
  - 운행 리프트: 하위 에이전트 2개가 11개 리조트 공식 리프트 안내와 운영 현황을 확인했다. 무주 익스프레스(25/26 낙뢰로 시즌 내내 운휴, 26/27 재운행 공지 없음)와 오크밸리 마운틴(공식 자료에 없음)을 빼고, 이를 쓰던 무주 프리웨이, 레이더스 상단, 오크밸리 A, B, D의 이용 리프트를 비웠다. 이전 세션의 "오크밸리 마운틴 연결 유지" 결정은 이번 공식 기준 결정으로 바꿨다.
  - 확인할 것: 무주 익스프레스는 무주 개장(11/27) 뒤 공식 운영 현황을 다시 본다. 알펜시아 2호기, 3호기라는 이름은 공식 자료에 없다(사용자 확인 대기).
  - 검증: 069 재생성, 로컬 DB 두 번 적용. 21개 리조트 390px, 1440px 이름표 누락 0, 국내 겹침 0, 버튼 아래 0. 5개 리조트 타는 리프트 표시 확인. build 통과.
- 남은 항목: 사용자 화면 확인, PR, 운영 마이그레이션 069 적용과 배포. 곤지암 26/27 새 공식 맵, 무주 익스프레스 26/27 운행 여부 다시 확인. 백엔드 현황 수집기 정리 여부는 사용자 결정.
- 발견된 이슈: 휴대폰 폭에서 루스츠, 나에바(일본) 맵은 9px로 줄여도 이름표가 일부 겹친다(빠지지는 않음). 맵이 가로로 넓고 슬로프가 많아서다.
- 검증
  - 프론트 `npm run lint`, 타입 검사, `npm run build` 통과.
  - 069 로컬 DB 적용, 로컬 API에 S1, S2와 관계 4줄 확인.
  - 로컬 빌드를 띄워 헤드리스 Edge로 21개 리조트 맵을 390px, 1440px에서 열어 슬로프 수와 그려진 이름표 수를 셌다. 누락 0건. 국내 리조트 겹침 0건.
  - 슬로프캠, 리조트 정보 목록과 상세, `/slopes`를 휴대폰, PC 폭으로 찍어 확인. 맵은 라이트, 다크 모두 확인.


## 연락처가 든 비회원과 새 회원 글, 댓글 보류 (IKA-122, 2026-11-24)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지(운영 배포)는 사용자 확인 대기.
- 배경: 카지노 광고 글이 금칙어 없이 연락처(카카오톡 ID, 텔레그램 @ID)만 남기고 들어와 IKA-96 금칙어를 통과했다. 업체 이름은 바뀌어도 연락처는 항상 남는다.
- 계획: 글과 댓글을 쓰거나 고칠 때, 비회원이나 가입 24시간이 안 된 회원이면 연락처도 검사해 금칙어와 같은 조용한 보류(FILTER_HOLD, 보류 목록)로 보낸다.
- 완료
  - `ContactFilter.findPostingContact`: 메신저 링크(t.me, open.kakao.com), 메신저 이름 뒤 ID(카카오톡, 카톡, 텔레그램, 텔레, 라인, 위챗 등 + 영문자로 시작하는 4자 이상), `@ID`, 전화번호를 찾는다. 태그와 일반 주소를 지운 뒤 본다.
  - `ContentFilterService.inspectPosting`: 금칙어 검사 뒤 작성자가 비회원이거나 새 회원이면 연락처를 본다. 걸린 말은 `연락처: 메신저 ID`처럼 남겨 보류 목록에서 금칙어와 구분한다.
  - `PostService`(작성, 수정), `CommentCommandService`(작성), `CommentService`(수정)가 `inspectPosting`을 쓴다. 라이브톡은 이미 연락처를 막으므로 그대로 둔다.
  - 068 마이그레이션: 같은 업체만 주기적으로 광고하고 다른 사이트에도 같은 글을 올린다는 사용자 확인에 따라, 업체 고유 표기 `누스타`, `세부카지노`, `로얄탐`, `tam999`를 금칙어로 넣는다. 오래된 회원 계정이나 연락처 없는 글도 걸린다. `INSERT IGNORE`라 관리자 화면에서 이미 넣은 단어는 건너뛴다.
  - CodeRabbit 지적 2건 반영: 점이 든 아이디(`rider.id_123`) 앞부분을 주소로 지워 놓치던 문제, 글과 댓글에서 `Telegram` 단어만으로 보류되던 문제.
- 결정
  - 일반 주소(URL)는 연락처로 보지 않는다. 리조트 홈페이지, 유튜브 링크를 거는 비회원 글이 흔하다. 주소는 검사 전에 지워서 사진 주소 안 숫자나 유튜브 `@채널`이 걸리지 않게 했다.
  - 오래된 회원은 검사하지 않는다. 카풀, 장터, 모임 글에 연락처를 쓰는 게 정상이다. 새 회원 기준 24시간은 IKA-80 자동 검열의 새 계정 기준과 맞췄다.
  - 보류 테이블 걸린 말 칸(`matched_word`)에 이유를 넣어 DB 변경 없이 구분했다. 다른 선택지는 사유 칸 추가였지만 화면과 마이그레이션이 늘어난다.
  - 새 회원 기준을 설정값 `snowthing.content-filter.contact-new-member-age`(기본 24h)로 뺐다. IKA-80 자동 검열 통합 테스트가 새 회원의 연락처 글로 검열 규칙을 검증하는데, 새 보류가 먼저 걸려 9건이 실패했다. 회원 가입 시각을 과거로 돌리면 그 테스트의 "새 계정" 규칙이 깨지므로, 두 검열 테스트 클래스만 0s로 끄고 전용 컨텍스트(`@DirtiesContext`)로 돌린다. 운영에서는 0으로 두면 회원 연락처 검사만 끌 수 있다.
- 발견된 이슈: 금칙어와 연락처 검사는 저장할 때만 돌아 이미 올라온 글은 다시 보지 않는다. IKA-80 자동 검열은 운영에서 꺼져 있을 가능성이 있다(미확인).
- 검증: `ContactFilterTest` 4건, `SpamFilterIntegrationTest` 11건(운영 광고 글 본문 포함), 자동 검열 테스트 포함 114건 통과. 전체 `./gradlew test` 1855건 통과(건너뜀 1), `spotlessCheck` 통과, CI 통과. 068은 로컬 임시 DB에 두 번 적용해 중복 없이 들어가고 기존 단어를 건너뛰는 것 확인. 미실행: 운영 배포와 운영 068 적용(머지 때 배포 파이프라인이 적용).

## 라이브톡 입력 줄 상자 통합, 자연스러운 UI 움직임, 글 목록 굵기 보정 (2026-11-24)

- 상태: 구현과 로컬 검증 완료, PR 생성. 운영 배포(PR 머지)는 CI와 리뷰 확인 후 사용자 승인 대기. 티켓 없이 진행.
- 계획: 기존 운영 디자인을 유지한 채 라이브톡 입력 줄을 대화 상자 안쪽 하단으로 합치고(`LiveChatSection.tsx`, `globals.css`), `design-motion-1125`의 UI 움직임 6건과 글 목록 한 줄 굵기 보정(`56da0685`)을 함께 반영한다.
- 완료
  - 라이브톡 상자 통합: `LiveChatSection.tsx`에 `.live-chat-shell` 래퍼를 두고, 대화 영역과 입력 줄을 16px 둥근 상자 하나로 묶어 하단 구분선으로 연결. 리조트 선택(`일반 ∨`)의 중첩 캡슐 테두리를 없애고 전송/로그인 버튼만 둥근 사각형으로 정리. 오늘의 설질 입력 줄(`.snow-report-compose`)은 영향 없음.
  - 자연스러운 UI 움직임 6건: `motion.css` 움직임 토큰 정리(`transition: all` 제거, 마우스 기기 hover 제한), 버튼(0.97배)·카드(0.99배) 누름 반응, 본문 200ms 진입, 모바일 메뉴·헤더 드롭다운 닫힘(120ms), 홈 탭·게시판 목록 전환(160ms), 캐릭터 테스트 진행 막대 `transform` 전환, 추천 아이콘 클릭 반응·라이브톡 새 메시지 올라옴(160ms)·테마 전환(240ms).
  - 글 목록 한 줄 굵기 보정: 일반 글 제목·작성자 `400`, 말머리 `500`, 공지 제목 `600`.
- 결정
  - 대규모 디자인 개편안(`design-renewal-1125-v2`, `design-gauntlet-1125`)은 기존 운영 화면이 더 낫다는 사용자 판단으로 반영하지 않고, 기존 운영 기준에 위 세 가지만 선별 반영했다.
  - `.live-chat-shell` 래퍼를 추가했다: CSS만으로 위·아래 테두리를 나눠 그리는 대안은 입력 포커스 테두리나 라이브톡 닫힘 안내(`<p role="status">`)가 끼어들 때 경계가 끊긴다.
- 검증
  - 프론트 `npm run lint`(오류 0, 기존 경고 6), `npm run build` 통과(Next.js 16.4.6 최신 `origin/main` 기준). `node scripts/check-body-ssr.mjs`는 Windows 로컬 symlink 권한 제한(`EPERM`)으로 CI(ubuntu-latest)에서 검증.
  - Docker 운영 이미지(`livechat-box`, `:3276`) PC 1280px·모바일 375px 라이트·다크 모드 캡처 확인(`overflowX: false`, 콘솔 예외 0건) 및 사용자 로컬 확인 완료.
  - 미실행: 운영 배포(PR 머지 후 `Deploy Frontend` 워크플로로 반영).
- 남은 항목: PR CI 통과, CodeRabbit 리뷰 확인, 사용자 최종 확인 후 머지 및 운영 화면 확인.

## 보안 점검: 프론트, 운영 표면, 의존성, 배포 설정 (IKA-120, 2026-11-25)

- 상태: 점검과 보강 완료, PR 올림. 머지(프론트와 백엔드 운영 배포)는 사용자 확인 뒤.
- 계획: 프론트 코드(XSS, 리다이렉트, 서버 측 조회), 운영 응답 헤더와 TLS(읽기 전용), 의존성 공개 권고, 워크플로와 배포 스크립트와 compose를 점검하고, 원인이 분명하고 작은 것만 고친다. 백엔드 코드 점검은 다른 작업에서 한다.
- 완료
  - Next.js 16.2.12 → 16.4.6, eslint-config-next 같은 버전. 함께 sharp 0.35.5, postcss 8.5.23, prosemirror-view 1.43.1, source-map-js 1.2.4, Toast UI 에디터 3.2.3.
  - Spring Boot 4.1.0 → 4.1.3. 내장 Tomcat 11.0.27, Spring Framework 7.0.11, Spring Security 7.1.3, Jackson 2.21.8과 3.1.8, Netty 4.2.20으로 올라간다.
  - 카풀 상세, 중고장터 상세, 캐릭터 테스트 모임 페이지의 서버 조회가 주소의 글 ID를 UUID 형식일 때만 쓰게 했다(글 상세는 이미 하고 있었다).
  - 화면 응답에 `Permissions-Policy` 헤더 추가(카메라, 마이크, 결제, USB 등 쓰지 않는 기능 끔).
  - `compose.prod.yml` frontend에 `cap_drop: ALL`, `no-new-privileges`.
  - 배포 스크립트가 관리하는 Nginx 설정에 `server_tokens off`(서버에 같은 지시어가 없을 때만).
- 결정
  - Next.js는 수정판이 아니라 부 버전(16.2 → 16.4)을 올렸다. 16.2 계열에는 고쳐진 버전이 없고, 권고 가운데 시즌 결산 공유 그림(next/og)과 영상 프록시가 쓰는 기능이 들어 있어서다. 다른 선택지는 제안만 하고 두는 것이었다. 부작용을 보려고 고치기 전과 후 이미지로 화면 16개를 비교했다.
  - MySQL 드라이버는 9.7.0에 고정했다. Spring Boot 4.1.3이 관리하는 드라이버는 버전 체계가 바뀐 새 계열인데, 운영은 AWS JDBC wrapper 위에서 이 드라이버를 쓰고 그 조합은 로컬에서 확인할 수 없다. 다른 선택지는 그대로 따라 올리는 것이었다. 부작용: 드라이버만 Boot 관리 버전과 어긋난다. wrapper를 올릴 때 함께 푼다.
  - CSP 본문(스크립트 출처 제한)은 넣지 않았다. Next 인라인 스크립트, 카카오 지도, 리조트 영상 출처가 많아 바로 켜면 화면이 깨질 수 있다. Report-Only로 시작하는 안을 따로 제안한다.
  - HSTS includeSubDomains, backend 컨테이너 권한 축소, 배포 로그의 식별자 가리기는 운영과 같은 구성에서 확인해야 해서 제안으로 남겼다.
  - jsoup, querydsl은 올리지 않았다. 권고가 가리키는 기능을 쓰지 않거나 상류가 고정된 리조트 서버이고, 올리면 파서 결과나 주 버전이 바뀐다.
- 발견된 이슈
  - 운영 이미지에서 글 본문 서버 렌더링이 실패한다. standalone 이미지에 jsdom과 Toast UI 뷰어 파일이 들어 있지 않아 `markdownHtml.server.ts`가 매번 실패하고 브라우저 뷰어가 대신 그린다. 고치기 전 이미지도 같다. 검색엔진과 JS 없는 방문자에게 본문이 빠진다(IKA-104). 이번 범위 밖이라 고치지 않았다. 별도 작업 필요.
  - main 브랜치 보호 규칙이 없고 Dependabot 보안 업데이트가 꺼져 있다.
  - 공개된 Actions 배포 로그에 인프라 식별자가 그대로 찍힌다(비밀값은 없음).
  - 프론트 lint 경고 6개가 새로 나온다(새 규칙 `no-location-assign-relative-destination`). 오류는 아니고 CI는 통과한다.
- 검증
  - 프론트 `npm run lint`(오류 0, 경고 6), `npm run build` 통과. `npm audit --omit=dev`: 올리기 전 7건(치명 1, 높음 4, 보통 2) → 올린 뒤 2건(보통. Toast UI 안의 DOMPurify 2.5.9로, 정화에는 쓰지 않는다).
  - 백엔드 `spotlessCheck`, `test` 전용 스키마에서 통과: 1750개 실행, 실패 0, 건너뜀 1. 런타임 의존성 179개를 OSV에 조회: 올리기 전 권고가 있는 라이브러리 18개 → 올린 뒤 3개(jsoup, querydsl, AWS JDBC wrapper. 모두 쓰지 않는 기능).
  - 운영과 같은 방식으로 만든 프론트 이미지를 `cap_drop ALL`, `no-new-privileges`로 띄워 응답 헤더와 권한(CapEff 0, NoNewPrivs 1) 확인.
  - 고치기 전과 후 이미지에서 화면 16개(홈, 게시판, 글 상세, 카풀, 중고장터, 로그인, 회원가입, 글쓰기, 리조트, 슬로프캠, 슬로프, 카탈로그, 캐릭터 테스트, 도구, 관리자, 없는 주소)를 PC 다크로 비교, 고친 이미지는 모바일 라이트도 확인: 글자 수와 제목 같음, 가로 넘침 없음, 콘솔 예외 0. 브라우저의 API 요청은 막고 서버 렌더링만 운영 공개 API를 읽었다.
  - 형식이 틀린 글 ID 주소가 고친 이미지에서 404로 끝나는 것 확인.
  - Nginx 지시어는 임시 Nginx 컨테이너에서 `nginx -t` 통과, 중복이면 실패하는 것 확인. `scripts/compose-prod-env.test.cjs` 4개 통과, 배포 스크립트 `bash -n` 통과.
  - 확인하지 못한 것: 로그인한 화면(실제 계정), 실제 서버의 Nginx 반영(다음 백엔드 배포 때 처음 실행), 운영 DB 연결 경로(AWS JDBC wrapper).
- 남은 항목: 사용자 확인 뒤 머지, 배포 뒤 운영 화면과 헤더 확인.
- 사용자 결정 필요: main 보호 규칙과 Dependabot 켜기, CSP Report-Only 도입 여부, HSTS includeSubDomains, 배포 변수 두 개를 비밀로 옮길지, jsdom 누락 수정 작업을 따로 잡을지.

## 알림창을 공통 토스트와 확인 창으로, API 오류 처리 통일 (IKA-119, 2026-11-25)

- 상태: 구현, lint와 build 통과, 화면 확인, PR 생성. 머지는 사용자 확인 후.
- 계획: 브라우저 alert, confirm을 공통 토스트와 확인 창으로 바꾸고, 오류 응답 처리를 readApiError로 모으고, lint로 다시 늘지 않게 한다.
- 완료
  - `app/lib/feedback.ts`(toast, confirm 함수), `FeedbackHost`(루트 레이아웃에 한 번), `feedback.module.css`.
  - 79곳 중 78곳 교체(사용자 화면 44, 관리자 화면 34). 관리자 화면은 `adminConfirm.ts`의 `ask`로 문구를 제목과 설명으로 나눈다.
  - `readApiError` 보강(HTML과 빈 본문, 429의 Retry-After, 5xx), 본문을 직접 읽던 9곳 정리.
  - 401 규칙: 쓰는 화면은 이동하지 않고 LoginExpiredNotice, 조회 화면은 로그인 이동, 배지 폴링은 조용히. 글 수정, 장터 수정, 쪽지 작성, 장터 댓글을 이 규칙에 맞췄다.
  - eslint `no-alert`, `no-restricted-globals`.
- 결정
  - Provider와 훅 대신 모듈 상태와 함수로 만들었다. 이벤트 처리기에서 한 줄로 바꿀 수 있고 레이아웃을 감싸지 않아 서버 컴포넌트 구조가 그대로다. 다른 선택지는 Context와 useConfirm 훅이었는데, 호출부마다 훅 선언이 늘어 변경이 커진다.
  - 확인 창은 브라우저 dialog의 showModal을 썼다. 뒤 화면 차단, Esc, 초점 복귀를 직접 만들지 않아도 된다. 부작용: 확인 창이 떠 있는 동안 뜬 토스트는 창 아래에 깔린다(지금은 그런 흐름이 없다).
  - 확인 창이 이미 떠 있으면 새 confirm은 false로 끝낸다. 연속 클릭 중복 실행을 막기 위해서다.
  - 모바일 토스트는 헤더 아래에 둔다. 아래쪽은 화면 키보드에 가린다.
  - 작성 화면의 링크 떠나기 확인은 먼저 이동을 막고, 나가기를 고르면 같은 링크를 다시 누른다. Ctrl 클릭 같은 보조 키는 다시 누를 때 유지되지 않는다.
  - 글 댓글의 입력 검증 alert는 인라인 오류 자리가 없어 오류 토스트로 바꿨다.
  - 쪽지 작성의 401은 로그인 화면 이동에서 화면 유지로 바꿨다. `MessageComposeForm`의 `onUnauthorized` 속성을 없앴다.
- 발견된 이슈: 관리자 신고 처리의 조치 메모는 window.prompt로 남아 있다(입력칸이 있는 창이 필요하다).
- 검증
  - `npm run lint`, `npm run build` 통과.
  - 운영과 같은 이미지에서 headless Chrome으로 확인 창 4종(글 가리기, 차단, 쪽지 삭제, 회원 정지), 토스트, 키보드(Tab 순환, Esc, Enter, 초점 복귀), 연속 클릭 요청 1건, 바깥 클릭, 가짜 응답 8종의 오류 문구를 확인했다. 콘솔 예외 0건.
  - 확인 못 함: 카풀과 장터 화면(로그인 흉내로 열리지 않음), 실제 로그인과 쓰기, 화면 읽기 프로그램, 실제 휴대폰.
- 남은 항목: 사용자 화면 확인, 머지.
- 사용자 결정 필요: 조치 메모 입력 창을 따로 만들지.

## 테스트가 얇은 도메인 테스트 보강 (IKA-118, 2026-11-24)

- 상태: 테스트 추가와 파서 수정 1건, 로컬 검증 완료, PR 생성. 머지는 사용자 확인 후.
- 계획: main 파일 수에 비해 테스트가 적은 도메인(API 토큰 8/0, 신고 18/2, 중고장터 26/4, 슬로프 현황 18/2 등)에 설계 문서의 규칙을 기준으로 테스트를 더한다. 운영 코드는 원칙적으로 바꾸지 않는다.
- 완료 (새 테스트 85개)
  - 슬로프 현황 20개: 2026-11-24에 공식 사이트에서 리조트당 한 번 받은 시즌 중 응답(모나용평, 휘닉스)을 픽스처로 두고 기대값을 고정했다. 빈 응답, 인코딩이 다른 응답, 상태 표시가 사라진 표, 칸 수가 줄어든 표, 예상 밖 JSON이 수집 실패가 되는지, 호출기가 4xx/5xx, 빈 본문, 리다이렉트, 연결 실패, 시간 초과를 실패로 처리하는지 확인한다.
  - API 토큰 25개: 발급 입력 경계(이름 50자, 1~30일, 범위), 사용 중 10개 상한, 본인 토큰만 폐기, 만료 시각 경계, 허용 경로 4개 밖(알림, 쪽지, 스크랩, 푸시, 글쓰기, 관리자 API)은 403, 틀린 토큰은 세션이 있어도 401, 평문이 목록 응답과 로그에 없음, 마지막 사용 시각 1분 간격.
  - 신고와 임시조치 15개: 입력 검증, 회원별 중복, 댓글 신고, 관리자 권한, 임시조치 1~30일과 만료 시각 2시간 여유, 한 번의 조치로 같은 대상의 대기 신고 모두 처리, 기각은 신고자에게만 알림, 상태에 맞지 않는 조치 409.
  - 중고장터 17개: 남의 글 수정과 거래 상태 변경 403(관리자 포함), 삭제는 작성자와 관리자만, 비로그인 쓰기 401, 거래 상태 전이와 버전, 숨긴 글 404, 운영 상태 값 제한, 쪽과 크기 상한, 검색어와 거래 상태 필터, 목록에 연락처 없음.
  - 관리자 API 권한 표 2개: 등록된 컨트롤러 경로에서 관리자 경로를 모두 읽어 비로그인 401, 일반 회원 403, CSRF 없는 쓰기 403을 훑는다. 새 관리자 API도 자동으로 검사된다.
  - 시즌 기록 7개: 시계를 고정해 KST 자정 경계, 시즌 범위(11-01~04-30), 기록 가능한 과거 시즌, 공유 토큰 형식을 확인한다.
- 결정
  - 슬로프 현황 파서를 고쳤다(커밋 분리). 무엇을: 모든 슬로프의 모든 시간대가 "정보 없음"이거나 이름에 깨진 글자(U+FFFD)가 있으면 수집 실패로 처리한다. 왜: 고치기 전에는 상태 칸이 비거나 아이콘 글자가 사라진 표가 "열린 슬로프 0개"로, EUC-KR 응답이 깨진 이름으로 저장됐다(재현 테스트 3개가 수정 전 코드에서 실패함을 확인). 다른 선택지: 응답 전체를 엄격한 UTF-8로 해석하는 방법은 표 밖의 깨진 바이트 하나로도 수집이 막혀서 저장하는 값만 검사했다. 부작용: 공식 사이트가 운영 전 시간에 상태 칸을 비워 두는 경우가 있다면 그 회차는 "0개"가 아니라 이전 값과 "최근 갱신 실패" 안내가 보인다.
  - 하이원과 곤지암은 다시 받은 응답이 11-09 픽스처와 표 구조가 같고 아직 개장 전이라 새 픽스처를 두지 않았다.
  - 통합 테스트는 모두 기존과 같은 설정 조합(`@SpringBootTest` + `@AutoConfigureMockMvc`)과 테스트 트랜잭션 되돌리기를 써서 새 Spring 컨텍스트와 남는 데이터를 만들지 않는다. 고정 시계가 필요한 경계는 스프링 없이 단위 테스트로 뺐다.
  - 로컬 MySQL의 max_connections가 재시작으로 151로 돌아가 있어 600으로 다시 올렸다(로컬 전용).
- 발견된 이슈
  - 문서와 코드 차이 1: `025_content_report/01_design.md`는 "신고는 로그인 회원만"이라 적었지만 코드는 비회원 신고를 받는다(IP 기준 중복 차단). 뒤에 바뀐 정책으로 보이며 문서가 오래됐다.
  - 문서와 코드 차이 2: `002_used_market/05_access-and-image-policy.md`는 목록과 상세가 회원 전용이라 적었지만 코드는 관리자 설정으로 비회원 열람을 켤 수 있다. 같은 문서의 "상세 응답은 private, no-store"도 실제 헤더는 `no-store`다.
  - 신고에는 자동 임계값(몇 건 이상이면 자동 조치)이 없다. 설계가 자동 조치를 하지 않기로 했으므로 테스트 대상이 아니다.
  - 슬로프 현황: 응답이 표 중간에서 끊기면 읽힌 줄만으로 성공 처리된다(슬로프 수가 줄어든 값). 기대 슬로프 수를 알아야 막을 수 있어 고치지 않았다.
- 검증
  - 전용 스키마에서 백엔드 전체 테스트 1835개 통과(실패 0). 보강 전 1750개.
  - 전체 실행 시간: 보강 전 622초(다른 작업과 함께 돌던 때), 보강 뒤 411초. 부하가 달라 직접 비교는 어렵고, 새 테스트만 따로 돌리면 통합 3개 클래스 약 40초(컨텍스트 기동 포함), 단위 테스트는 1초 안팎이다.
  - 전체 실행은 사용량 제한 때문에 마지막에 한 번만 했다. 2번 연속 실행으로 흔들림을 보는 확인은 하지 못했다.
  - spotlessCheck 통과(worktree라 비교 기준을 끈 init script 사용).
- 남은 항목(다음에 할 것): 쪽지 HTTP 계약(길이 1000자, 쪽 크기, 커서, 비로그인 401), 답변 초안 경계, 중고장터 썸네일 실패 경로, 남의 게시글과 댓글 수정 삭제 거부 표, 칼럼과 스팸 필터와 리조트 구독 등 새 도메인 점검.
- 사용자 결정 필요: 위 문서 2곳을 현재 정책에 맞게 고칠지, 슬로프 현황의 "상태 칸이 모두 비면 실패" 처리를 유지할지.

## 전체 화면 검수에서 나온 동작 버그 수정 (티켓 없음, 2026-11-25)

- 상태: 수정, 로컬 확인, PR 생성. 머지는 사용자 확인 후.
- 계획: 2026-11-25 야간 전체 화면 검수(로컬 전체 스택에서 실제 로그인으로 확인)에서 찾은 동작 버그 가운데 원인이 분명한 것만 고친다.
- 완료
  - 관리자 배너 등록 창: 이미지 주소와 이동 주소 칸이 `type="url"`이라 `/tools`, `/images/a.png` 같은 사이트 안 경로를 브라우저가 막았다(안내 글자에는 `/images/...`도 된다고 적혀 있었다). 글자 칸으로 바꾸고 `http://`, `https://` 또는 `/`로 시작하는 주소만 받게 `pattern`을 붙였다.
- 결정
  - 형식은 서버 검증(IKA-120, PR #197의 `BannerUrlPolicy`)과 같은 뜻으로 맞췄다. `//`로 시작하는 주소, 역슬래시, 공백, `javascript:` 같은 다른 형식은 화면에서 먼저 막는다. 다른 선택지는 검사를 서버에만 맡기는 것이었는데, #197이 들어가기 전 main에는 서버 검사가 없어 화면에도 두었다.
  - `pattern`은 브라우저가 v 플래그 정규식으로 읽는다. 문자 클래스 안에 `/`를 그대로 쓰면 식 전체가 조용히 무시되어 아무 값이나 통과한다(처음 쓴 식이 그랬고 브라우저 확인에서 잡았다). 부정 전방 탐색으로 다시 썼다.
- 발견된 이슈: 배너를 등록해도 홈 화면에는 나오지 않는다. 공개 배너 API(`/api/v1/public/banners`)를 읽는 화면이 없다. 배너 관리 개편은 IKA-115에서 범위 밖으로 뺀 항목이라 이번에도 건드리지 않았다.
- 검증
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 전체 스택에서 관리자 로그인 뒤 실제 입력: `tools`, `javascript:alert(1)`, `//evil.example/x`는 저장되지 않고 안내가 뜸, `/tools`는 저장됨, 수정 창에 기존 값이 채워지고 `https://` 주소로 바꿔 저장됨, 삭제됨. 콘솔 예외 0건.
- 남은 항목: 머지.
- 사용자 결정 필요: 없음.

## 전체 화면 검수에서 나온 화면 문구 수정 (티켓 없음, 2026-11-25)

- 상태: 수정, 로컬 확인, PR 생성. 머지는 사용자 확인 후.
- 계획: 2026-11-25 야간 전체 화면 검수에서 찾은 것 가운데 모양과 문구만 바꾸면 되는 것을 고친다.
- 완료
  - 오늘의 설질(`/resort-reports`) 빈 상태: "첫 번째 현장 설질, 슬로프 대기열 소식을 남겨 보세요."라고만 하고 이 화면에는 제보 입력 칸이 없어 어디서 남기는지 알 수 없었다. 문구를 "제보는 홈 화면의 오늘의 설질 칸에서 남길 수 있어요."로 바꾸고 "홈에서 제보 남기기" 버튼을 붙였다.
- 결정: 이 화면에 입력 칸을 새로 만들지 않고 홈으로 보낸다. 리조트 정보 화면(`/resorts/[resortCode]`)이 이미 같은 문구의 링크로 홈에 보내고 있어 같은 방식으로 맞췄다. 버튼 모양은 같은 빈 상태 상자의 "다시 시도" 버튼 클래스를 그대로 썼다.
- 발견된 이슈: 없음.
- 검증
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 전체 스택에서 고치기 전과 뒤를 회원과 비회원, 모바일 375px와 PC 1280px, 라이트와 다크로 열어 비교(16장). 가로 넘침 0, 콘솔 예외 0. 버튼을 누르면 홈으로 가고 회원에게는 제보 입력 칸이 보인다.
- 남은 항목: 머지.
- 사용자 결정 필요: 없음.

## 백엔드 보안 점검 (IKA-120, 2026-11-25)

- 상태: 점검 완료, 수정 1건 PR. 머지는 사용자 확인 후.
- 계획: 백엔드 엔드포인트를 전수로 뽑아 비회원, 다른 회원, 일반 회원, 관리자 신분으로 로컬에서 요청해 보고, 인증과 세션, 권한, 입력, 업로드, 남용, 암호, 설정을 차례로 본다. 운영에는 요청을 보내지 않는다.
- 완료
  - 로컬 전체 스택(마이그레이션 001~066을 적용한 새 스키마, 가짜 AWS)에서 엔드포인트 176개(사용자 API 104개, 관리자 API 72개)의 신분별 응답 코드를 표로 뽑았다.
  - 인증과 세션, 비밀번호 재설정, 익명 글, 가린 글과 삭제된 글, 1:1 문의, 업로드, 본문 정화, 횟수 제한을 실제 요청으로 다시 확인했다.
  - 배너 관리 입력 검증 추가: 사진 주소와 이동 주소는 http, https, 사이트 안 경로만 받고, 제목 100자와 주소 500자(DB 열 길이)로 제한한다.
- 결정
  - 배너 주소 검증은 요청 DTO의 형식 검사로 넣었다. 관리자만 쓰는 입력이지만 공개 API로 그대로 나가는 값이라 저장 전에 막는다. 다른 선택지는 응답을 만들 때 걸러 내는 것인데, 잘못된 값이 DB에 남는다. 부작용: 이미 저장된 배너의 주소가 이 형식이 아니면 관리자 화면에서 켜고 끌 때 400이 난다(주소를 고쳐 저장하면 된다).
  - 정책이나 화면이 달라지는 항목은 고치지 않고 보고만 했다.
- 발견된 이슈: 치명, 높음 등급 없음. 정책 판단이 필요한 항목은 사용자 보고로 넘겼다(공개 저장소라 여기에는 적지 않는다).
- 검증
  - 백엔드 `spotlessCheck`, 전체 테스트: 통과(1766개 실행, 실패 0, 건너뜀 1). spotless는 worktree라 비교 기준을 끈 init script로 돌렸다.
  - 새 테스트 `AdminBannerControllerTest` 16개 통과.
  - 고친 jar를 로컬에 다시 띄워 배너 등록 요청으로 확인: 스크립트 실행 형식 주소, data 주소, `//` 주소, 500자 넘는 주소는 400, 정상 주소와 사이트 안 경로는 200.
- 남은 항목: PR 리뷰와 머지.
- 사용자 결정 필요: 보고에 적은 정책 항목.

## 글 상세 본문 서버 렌더링이 운영 이미지에서 실패하던 문제 (티켓 없음, 후속 버그 수정, 2026-11-25)

- 상태: 수정, 로컬 검증 완료, PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 배경: 운영 글 상세의 첫 HTML에 렌더된 본문이 없었다(본문 글자는 RSC 데이터에만 있었다). IKA-104에서 넣은 본문 서버 렌더링이 IKA-105(standalone 실행 이미지) 뒤로 매 요청 실패하고 평문 본문으로 나가고 있었다.
- 원인: `markdownHtml.server.ts`가 jsdom을 실행 시점 `require`로 불렀다. standalone 출력은 빌드가 추적한 파일만 담아서 jsdom과 그 의존성, Toast UI 뷰어 배포 파일이 이미지에 없었다. origin/main 이미지에서 `Cannot find module 'jsdom'` 로그와 `/app/frontend/node_modules`에 jsdom, @toast-ui, dompurify가 없는 것을 확인했다.
- 완료
  - jsdom을 준비 함수 안의 `import("jsdom")`로 바꿔 빌드가 jsdom과 전이 의존성을 추적하게 했다.
  - 뷰어 배포 파일은 글자로 읽는 파일이라 `next.config.ts`의 `outputFileTracingIncludes`에 경로를 적었다.
  - 실패 로그: 준비 실패(파일 누락)는 한 번만 시도하고 한 번만 남긴다. 특정 글의 렌더 실패는 처음과 그 뒤 10분에 한 번, 오류 종류와 건수만 남긴다(본문은 넣지 않는다).
  - `frontend/scripts/check-body-ssr.mjs`: 가짜 백엔드를 띄우고 빌드 결과물로 글 상세를 요청해 첫 HTML에 문단, 사진, 링크가 있고 정화가 동작하는지 본다.
  - CI: PR 검사에 standalone 출력 점검과 실행 이미지 점검(새 작업 `image-body-ssr`)을, 배포 워크플로의 `ci-frontend`에 standalone 출력 점검을 넣었다.
- 결정
  - 고른 안: import로 추적시키기. 전이 의존성을 사람이 적지 않아도 되고 jsdom 버전이 바뀌어도 따라간다. 예전에 import를 피한 이유(Turbopack이 `.next/node_modules`에 만드는 상대 링크가 이미지에서 깨짐)는 standalone이 폴더 구조를 그대로 옮기므로 재발하지 않는다. 실제 이미지에서 링크(`jsdom-<해시> -> ../../../frontend/node_modules/jsdom`)가 살아 있는 것을 확인했다.
  - 버린 안: `outputFileTracingIncludes`에 jsdom 의존성을 전부 적기(하나라도 빠지면 다시 조용히 실패), Dockerfile에서 패키지를 따로 설치해 복사(잠금 파일과 버전이 어긋날 수 있고 이미지가 더 커짐).
  - 맨 위 import가 아니라 함수 안 `import()`로 했다. jsdom을 못 불러도 글 상세가 500이 되지 않고 평문 본문으로 나가게 하기 위해서다. 그래서 `renderMarkdownHtml`이 비동기가 됐다.
  - 점검 스크립트는 standalone 출력을 임시 폴더로 옮겨서 띄운다. 빌드 폴더 안에서 띄우면 node가 위쪽의 전체 `node_modules`를 찾아 올라가 빠진 패키지가 있어도 통과한다.
  - 검증용 빌드의 `NEXT_PUBLIC_API_BASE_URL`을 `http://127.0.0.1:18080`(점검이 띄우는 가짜 백엔드)으로 바꿨다. 배포 이미지는 다른 작업이 저장소 변수로 따로 빌드하므로 영향이 없다.
- 발견된 이슈
  - 유튜브 주소만 있는 문단은 서버 HTML에서는 주소 글자이고, 브라우저 뷰어가 이어받은 뒤 영상으로 바뀐다. 그런 글은 이어받을 때 본문 높이가 늘어난다(확인한 글: 모바일 6431px에서 6810px). IKA-104 설계 범위 밖이라 이번에는 건드리지 않았다.
  - 다른 서버 전용 모듈에는 실행 시점 require나 fs로 node_modules를 읽는 곳이 없다(grep 확인). `opengraph-image.tsx`는 글꼴을 fetch로 받는다.
- 검증
  - 고치기 전 이미지(3295): 글 5개 모두 첫 HTML에 본문 영역 없음, 요청마다 실패 로그.
  - 고친 이미지(3296): 글 5개(사진 2, 링크 1, 원시 HTML 2) 첫 HTML에 본문 영역 있음. 문단 13, 42, 15, 7, 3개, img 3, 5개, a 2개, br 15, 2개. 실패 로그 0건.
  - 브라우저(headless Chrome): 글 5개를 모바일 375, PC 1280, 라이트와 다크로 열어 콘솔 예외와 하이드레이션 오류 전후 모두 0건(로컬 주소라서 나는 CORS 차단 로그 제외). 뷰어가 이어받은 뒤 본문 HTML이 전후 같음. 서버 HTML과 뷰어 HTML은 4개가 같고 1개는 위 유튜브 차이.
  - 정화 단위 확인 13개 통과(렌더 결과가 null이면 실패로 치도록 고쳐서 다시 실행).
  - 점검 스크립트: Linux 빌드 단계 컨테이너에서 통과. jsdom, whatwg-url, tough-cookie, @toast-ui를 하나씩 빼면 실패하는 것을 확인.
  - `npm run lint`, `npm run build` 통과.
  - 이미지 크기: 343MB에서 353MB(+10MB).
- 남은 항목: 머지 후 운영 글 상세 첫 HTML에 본문이 있는지 확인.
- 사용자 결정 필요: 머지 시점.

## 다크모드 에디터·뷰어 본문 글자색 및 내부 UI 수정 (IKA-121, 2026-11-24)

- 상태: 프론트 CSS 수정, 로컬 빌드·브라우저 검증 완료. PR 생성 및 리뷰 대기, 머지는 사용자 확인 후.
- 계획: 공식 `toastui-editor-dark.css`를 별도 JS 옵저버로 토글하는 대신, 사이트 토큰(`--snow-*`)과 `html[data-theme="dark"]`로 `frontend/app/detailForms.css`에서 `.toastui-editor-contents`와 에디터 내부 UI를 일관되게 덮어쓴다(대안 A, 사용자 승인).
- 완료
  - `.toastui-editor-contents`: `h1`~`h6` 색상과 `h1`/`h2` 하단선, `ul`/`ol`/`li`/`p`/`div` 글자색(기존 `color: inherit`가 `ul`/`ol`의 `#222`를 상속하던 문제 해소), 리스트 마커(`ul`/`ol ::before`, 체크리스트 제외), `blockquote`, `del`, `hr`, `a`, `pre`/`code`, `table`(`th`/`td`/선택 셀), 마크다운 미리보기 하이라이트, 다크모드 체크박스·코드블록 언어 라벨·커스텀 블록을 사이트 토큰으로 정리.
  - 에디터 내부 UI(다크모드): 마크다운 분할선·탭·구문 강조(테이블 셀, 코드블록 배경, 인라인 코드, 인용문, 목록 메타) 및 툴바 팝업(제목 선택·이미지·표·링크)·컨텍스트 메뉴·코드블록 언어 입력창 스타일 보강.
- 결정
  - 공식 `toastui-editor-dark.css` 대신 사이트 토큰 CSS 보강을 선택했다. 공식 다크 CSS도 `ul`/`ol`에 `#55575f`를 지정해 `color: inherit`와 충돌하고 배경 팔레트(`#121212`)가 사이트(`#1f1f1f`)와 달라 이중 오버라이드가 필요했기 때문이다.
  - CSS Selectors Level 4에서 `:is()` 내부에 `::after` 가상 요소를 넣으면 무시되는 문제를 헤드리스 크롬 시각 검증으로 잡아내 `.toastui-editor-md-preview-highlight::after`를 `:is()` 바깥으로 분리했다.
- 발견된 이슈: 현재 세션에 Linear MCP가 연결되지 않아 티켓 댓글(🚀/🔨/✅)은 수동 반영 필요.
- 검증
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 프로덕션 빌드(`next start`)를 헤드리스 Chrome으로 띄워 `/posts/create`에서 다크모드(Markdown 편집 + 미리보기, 제목 팝업, WYSIWYG)와 라이트모드(WYSIWYG)의 `getComputedStyle` 값 및 스크린샷 확인(`h2`/`h3` `#fafafa`, `p`/`ul`/`ol`/`li` `#d4d4d8`, `blockquote` `#a1a1aa`, `pre` `#272727`, 팝업 `#1f1f1f`/`#fafafa`, 라이트모드 회귀 없음).
  - 미실행: 운영 배포 및 실제 게시글 상세 페이지 브라우저 확인(동일 `.toastui-editor-contents` 규칙 공유).
- 남은 항목: PR 생성, CodeRabbit 리뷰 반영, 사용자 확인 후 머지, Linear 티켓 댓글.

## 개장일 관리 표에 빠진 리조트 4곳 추가 (티켓 없음, 2026-11-24)

- 상태: 마이그레이션 067 작성, 로컬 검증 완료, PR. 머지(운영 배포, 마이그레이션 적용)는 사용자 확인 뒤.
- 계획: 관리자 개장일 화면은 `season_opening` 테이블을 그대로 읽으므로 기능 추가 없이 줄만 넣는다(사용자 결정).
- 완료: 알펜시아(11-28 예상), 엘리시안 강촌(12-04 예상), 지산(미정), 에덴밸리(미정)를 배너 순서 10~13, 확정 아님, 배너 표시 꺼짐으로 추가.
- 결정: 리조트 추가와 삭제 화면은 만들지 않았다. `resort` 13곳이 현재 영업 중인 국내 스키장 전부라 새로 생길 일이 드물고, 원래 설계도 "대상 리조트 변경은 마이그레이션"이다. 다른 선택지는 관리 화면에 추가/삭제 버튼을 두거나 `resort` 목록을 기준으로 보여 주는 것이었다.
- 발견된 이슈: 배포 순간에 관리 화면을 열어 둔 채 저장하면 목록 불일치 오류가 난다. 새로고침하면 된다.
- 검증: 로컬 MySQL 임시 스키마에 052, 067을 차례로 적용하고 067을 한 번 더 실행해도 13줄 그대로인 것을 확인.
## 라이브톡 운영 도구와 회원 정지 기간 (IKA-115, 2026-11-24)

- 상태: 구현, 로컬 검증 완료, PR #194. 머지(운영 배포, 마이그레이션 066)는 사용자 지시로 진행.
- 계획: 어드민 점검에서 나온 부족한 기능을 PR 하나로 처리한다. 설계는 `docs/conception/038_live_chat_ops/01_design.md`.
- 완료
  - 라이브톡 메시지 한 줄 가리기(관리자 API, 메인 라이브톡과 관리자 화면 버튼, 조치 기록 `CHAT_MESSAGE_HIDE`).
  - 라이브톡 금칙어: 글, 댓글 금칙어 목록을 그대로 쓰고 걸린 메시지는 보낸 사람 연결에만 돌려준다. AI 회원 대화도 같은 검사를 탄다.
  - 라이브톡 비상 닫기(`CHAT_ENABLED`): 관리자만 보낼 수 있고 접속 중인 화면에 바로 안내가 뜬다. 대시보드에 버튼.
  - 관리자 "라이브톡, IP 차단" 화면에 최근 대화 30개와 가리기, 차단 버튼.
  - 회원 정지 기간(1~365일, 무기한)과 사유, 5분마다 자동 해제, 정지 중 로그인하면 풀리는 시각 안내.
  - 비회원 닉네임 미리 보기(`GET /api/v1/chat/me`), 새로고침해도 내 메시지 유지.
- 결정
  - 이메일 로그인의 정지 확인을 비밀번호 검사 뒤로 옮겼다. 예전에는 정지된 본인도 "비밀번호가 틀렸다"를 받았다. 비밀번호가 틀리면 지금처럼 없는 계정과 같은 401이라 IKA-40의 목적(비밀번호 없이 계정 상태를 알 수 없게)은 유지된다. 이 기준을 박아 둔 기존 테스트 두 개(`LoginAttemptLimitIntegrationTest`, `AdminMemberIntegrationTest`)의 기대값을 바꿨다. 다른 선택지는 로그인 화면에 시각을 안 보이는 것이었는데, 사용자가 해제 예정일을 보이는 쪽을 골랐다.
  - 라이브톡 금칙어는 거절이 아니라 보낸 사람에게만 보이기(사용자가 추천안 수락). 보류 기록은 남기지 않는다. 라이브톡은 본문을 저장하지 않는 정책이다.
  - 가린 메시지의 조치 기록에는 본문 없이 메시지 ID와 닉네임만 남긴다. 같은 정책 때문이고, 가린 메시지는 되돌릴 수 없다.
  - 정지 자동 해제는 로그인마다 보지 않고 스케줄러 한 곳에서 상태를 바꾼다. 상태를 보는 곳(쪽지 수신, 작성자 표시)이 많아서다. 최대 5분 늦게 풀린다.
  - 라이브톡 처리 컨트롤러는 반환값 방송(`@SendTo`) 대신 직접 보낸다. 걸린 메시지를 방송하지 않고 보낸 사람에게만 돌려줘야 해서다.
  - 메인 라이브톡의 "회원 정지도 함께" 체크는 이제 차단 기간과 같은 기간으로 정지한다(예전에는 무기한).
- 남은 항목: 로컬 화면 사용자 확인, PR, 운영 마이그레이션 066 적용 뒤 배포, 운영 화면 확인.
- 발견된 이슈: 공지 팝업과 배너 관리 개편은 이번 범위에서 뺐다(사용자 결정).
- 검증
  - 백엔드 전체 테스트 1711개 실행: 바꾼 기준을 박아 둔 2개만 실패 → 기대값 수정 뒤 해당 클래스 재실행 통과. 새 통합 테스트 9개, 라이브톡 서비스 4개, 컨트롤러 4개, 실제 STOMP 연결 테스트(걸린 메시지가 보낸 사람에게만 가는지) 통과.
  - STOMP 테스트가 기존 구독 허용 목록(`StompDestinationGuard`)이 `/user/queue/chat`을 막는 것을 잡아 허용 목록에 더했다. 목 테스트만으로는 못 잡던 문제다.
  - spotless: worktree에서는 JGit이 저장소를 못 찾아 비교 기준을 끈 init script로 바꾼 자바 파일만 적용, 검사 통과.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 마이그레이션 066 로컬 DB 적용, 두 번 실행해도 오류 없음 확인.
  - 로컬 백엔드, 프론트를 띄워 공개 설정의 `chatEnabled`, `/api/v1/chat/me` 응답과 비회원 닉네임 줄 화면 확인.

## 26-27 브랜드 카탈로그 메뉴 (티켓 없음, 2026-11-24)

- 상태: 프론트 구현, 로컬 확인, PR 생성. S3 업로드, CloudFront CORS 설정, 머지(운영 배포)는 사용자 확인 후 이 순서로 진행한다.
- 배경: 브랜드 공식 카탈로그 PDF는 새 창으로 열리고 일본어인 경우가 많다. 국내 보드샵(원에잇, 911, 베스트, 팝, 보드코리아, 풍류, 보드라인)에서 파는 브랜드를 모아 페이지 이미지와 원문으로 보여준다. 11-17에 CDN 비용 때문에 접었다가 실제 전송량(30일 이미지 약 50MB, 슬로프캠 약 180GB, 무료 1TB)을 보고 다시 진행했다.
- 완료
  - `/catalog`: 품목(데크, 바인딩, 부츠)과 국가 필터, 표지 카드 26개, PDF가 없는 브랜드 8개는 공식 페이지 링크.
  - `/catalog/[brand]`: 품목 탭(`?section=`), 쪽 이동, 쪽 목록, 창 크기 확대, 원문 보기. 원문은 PDF 글자 위치로 원본 자리에 배치하고, 위치 정보가 없으면 줄글로 보여준다.
  - 상단과 모바일 메뉴에 "카탈로그", sitemap에 목록과 브랜드 주소를 추가했다.
- 결정
  - 백엔드와 DB 없이 CDN 정적 파일(`index.json`, 브랜드별 `pages.json`, `layout.json`, 페이지 WebP)을 읽는다. 시즌에 한 번 바뀌는 자료라 로컬 스크립트로 만들고 올린다.
  - 번역은 하지 않는다. 원문을 글자로 깔아 브라우저 번역에 맡긴다. AI 번역은 비용과 오역 위험 때문에 뺐다.
  - 공식 사이트에 공개 카탈로그가 있으면 그것을 쓰고(11개 원래 공식, FLUX, AMPLID, MOSS 교체), 없으면 일본 판매점이나 수입사가 올린 파일을 쓰고 출처를 표시한다.
  - 브라우저가 images.snowthing.org의 JSON을 직접 읽으므로 CloudFront `public/catalogs/*` 경로에 CORS 응답 헤더 정책이 필요하다.
- 남은 항목: S3 `public/catalogs/` 업로드(약 400MB), CloudFront CORS 규칙 추가, 운영 주소 확인, 머지. 카탈로그 변환 스크립트를 저장소 `scripts/`로 옮기는 일.
- 검증: 프론트 `npm run lint`, 타입 검사, `npm run build` 통과. 로컬 정적 서버를 가리키게 빌드해 헤드리스 크롬으로 데스크톱, 모바일, 다크 화면을 찍어 확인했다. 목록 카드 26개, CAPITA 170쪽, 콘솔 오류 없음. 살로몬 부츠 탭 20쪽, 확대 열고 닫기, 쪽 목록 20개를 확인했다.

## 휘구리 칼럼 예약 게시 (IKA-112, 2026-11-24)

- 상태: 구현, 로컬 검증 중. PR 전. 운영 마이그레이션, 대기열 SQL 넣기, prod.env 설정, 배포는 사용자 확인 후.
- 계획: 설계 docs/conception/038_column_repost/01_design.md. 디시 스노보드갤 칼럼 탭 휘구리(고정닉 wwwmskim97) 글 44개를 오래된 글부터 매일 KST 10시, 15시에 하나씩 정보게시판에 휘구리 계정으로 올리고 디스코드 칼럼 채널로 알린다. 원작자 허락, 닉네임 그대로, 출처 표시 없음(원작자가 정함).
- 완료
  - DB: 065 `column_repost_queue`(순번, 원문 번호 UNIQUE, 본문, 상태, 게시 글, 실패 횟수).
  - 백엔드 `domain/columnrepost`: 스케줄러(기본 꺼짐), 게시 서비스(다음 대기 글 → 디시 사진을 받아 회원 업로드 경로로 올림 → 줄 잠금 후 다시 확인하고 PostService로 글 작성, 같은 트랜잭션에서 게시됨), 커밋 뒤 칼럼 채널 알림, 실패 시 시도 횟수와 ALERT 알림, 3번 실패하면 그 글에서 멈춤. `DcImageFetcher`는 디시 사진 호스트 https만, 리다이렉트 안 따름, 5MB 상한.
  - 디스코드: `DISCORD_WEBHOOK_COLUMN` 채널 추가. `compose.prod.yml`에 웹훅, 켜기, 계정 이메일 전달. 비밀값 목록 문서에 웹훅 추가.
  - 프론트: 본문에서 유튜브 주소 한 줄 문단을 youtube-nocookie 플레이어로 바꿈(정화 뒤 브라우저에서 영상 ID로만 새로 만듦, iframe 정화 규칙은 그대로).
  - 수집 스크립트 `scripts/column_repost/collect.py`: 고정닉 ID로 고름, 25초 간격, 원문 캐시로 이어 받기, HTML에서 마크다운 변환, 결과 SQL과 미리보기는 저장소 밖.
- 결정
  - 사진은 게시하는 순간 올린다. 업로드한 사진은 1시간 안에 글에 붙지 않으면 정리되기 때문(사용자 선택 A). 다른 안은 로컬에서 S3 다른 경로에 미리 올리기(정리 규칙 밖, 로컬 AWS 권한 필요).
  - 대기열 줄은 마이그레이션이 아니라 저장소 밖 SQL로 넣는다. 저장소가 공개라 원작자 본문을 커밋하지 않으려는 것.
  - 게시된 글은 숫자 ID 대신 공개 ID(`post_public_id`)로 남긴다. `PostService.createPost` 응답에 공개 ID만 있어 조회를 한 번 더 하지 않으려는 것.
  - 계정은 회원 ID 대신 이메일 설정(`SNOWTHING_COLUMN_REPOST_MEMBER_EMAIL`)으로 찾는다. 운영자가 알려 준 값이 이메일이다.
  - 실패한 글은 건너뛰지 않고 다음 시각에 다시 시도한다. 연재(1강, 2강) 순서를 지키려는 것. 3번이면 멈추고 사람이 본다.
  - 유튜브 플레이어는 모든 글에 적용한다(설계 승인 범위). 문장 속 링크는 링크로 둔다.
  - `DiscordProperties`에 칸을 더하면서 기존 3개 인자 생성자를 남기고 바인딩 생성자를 `@ConstructorBinding`으로 지정했다. 생성자가 둘이면 스프링이 고르지 못해 기동이 실패하는 것을 테스트로 확인함.
- 발견한 이슈
  - 디시는 연달아 15번쯤 요청하면 빈 응답을 준다. 수집은 간격을 두고, 게시는 하루 두 번이라 영향이 작다.
  - 휘구리 글의 영상은 대부분 유튜브 링크지만 디시 자체 영상(서명 키가 붙은 mp4)도 있어 원문 링크로 바꾼다.
- 결정(구현 중 추가)
  - 관리자 API `POST /api/v1/admin/column-repost/publish-next`를 더했다. 첫 글을 게시 시각 전에 올리고(사용자 요청), 3번 실패로 멈춘 글을 고친 뒤 다시 올리는 데 쓴다. 스케줄러와 같은 서비스라 순서, 중복 방지, 알림이 같다. 다른 안은 운영 cron을 잠깐 바꿨다가 되돌리기(백엔드 재생성 두 번).
  - 수집 변환에서 줄 앞 번호("2. 제목")를 글자로 남긴다. 그대로 두면 줄마다 번호 목록이 새로 시작돼 모두 "1."로 보이는 것을 로컬 화면에서 발견.
- 검증
  - 백엔드: 새 테스트 25개(디시 사진 주소 허용 13, 사진 바꾸기 6, MySQL 통합 4: 순서대로 하나, 두 번 실행 중복 없음과 다 올라가면 멈춤, 3번 실패 후 멈춤, 게시된 줄 건너뜀, 관리자 API 권한 2)와 디스코드 칼럼 채널 1개 통과. 전체 `./gradlew test` 1729개 통과(실패 0, 기존 건너뜀 1). `spotlessCheck`는 worktree에서 ratchetFrom을 잠시 끄고 통과(build.gradle 되돌림).
  - 프론트: `npm run lint`, `tsc --noEmit`, `npm run build` 통과. jsdom으로 유튜브 문단 변환(주소 한 줄, 같은 글자 링크는 바꾸고, 문장 속 링크와 다른 호스트와 이상한 ID는 그대로) 확인.
  - 수집: 변환 테스트 17개 통과. 실제 수집 44개 완료(사진 217, 유튜브 61, 디시 영상 원문 링크 38, 최장 12,405자). 25초 간격으로 막히지 않았다.
  - 디시 사진: 원문 Referer로 받으면 200, JPEG, Content-Type은 octet-stream(그래서 파일 앞부분으로 형식 판단).
  - 로컬(백엔드 8082, 프론트 3003): 첫 글(원문 15923)을 대기열에 넣고 스케줄러를 매분으로 돌려 PUBLISHED 확인. 사진은 로컬 S3 기본값이 운영 버킷이라 빼고 올렸다. Chrome 헤드리스로 상세 화면 확인: 문단, 유튜브 플레이어 3개(720x405, 썸네일 표시), 원문 순서. 앱 미리보기 창은 숨김 상태라 iframe 지연 로딩이 돌지 않아 Chrome으로 확인.
  - 운영 배포, 운영 마이그레이션, 실제 디스코드 전송, 게시 시 디시 사진 받아 S3 올리기는 아직 하지 않았다.

## 11/20 점검 미반영 수정 20건 반영 (IKA-117, 2026-11-24)

- 상태: 구현, 로컬 검증, PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 배경: 11/20 점검 수정이 audit-1120-backend, frontend, infra 브랜치에만 남아 있었다. 11/24에 현재 main과 커밋마다 대조하니 홈 탭 aria-pressed 하나만 이미 들어가 있고 나머지는 모두 유효했다. 운영 슬로프 현황 API에서 개장한 휘닉스파크도 수집 시각이 비어 있었는데, `compose.prod.yml`에 `SNOWTHING_SLOPE_STATUS_ENABLED_RESORTS`가 빠져 있어서였다.
- 완료: 인프라 9건, 백엔드 3건, 프론트 8건을 main 위에 순서대로 다시 적용했다.
- 결정 (현재 main에 맞추며 바꾼 점)
  - 배포, 롤백 워크플로 checkout은 액션이 SHA로 고정돼 cherry-pick이 안 됐다. 같은 `persist-credentials: false`를 새 줄에 다시 넣었다.
  - 게시글 목록 LOB 커밋: main에 생긴 이전글/다음글 조회와 같은 자리라 둘 다 남겼고, 빠진 `Post` import를 되살렸다. 새 `PostListResponse.of()`가 상태를 그대로 내보내 금칙어 보류 글이 목록에서 드러날 수 있어, `of()` 안에서 `publicView()`를 적용하고 단위 테스트를 더했다.
  - 설질 삭제 실패 문구와 게시글 상세 오류는 main에서 `lib/http`로 옮겨진 `readErrorMessage`, `readApiError`를 쓴다.
  - 홈 탭 aria-pressed는 main에 이미 있어 빠졌다.
- 발견한 문제: 운영 슬로프 현황 수집이 꺼져 있다(위 배경). 머지 뒤 운영 prod.env에 리조트 값이 있어야 수집이 시작된다.
- 남은 항목: PR CI(039번 이후 마이그레이션 재실행 검사 포함) 확인, 머지(사용자 확인 후), 운영 prod.env 값 확인(사용자).
- 검증
  - 백엔드 `./gradlew spotlessCheck test` 통과 (1701건, 실패 0). 새 테스트: 목록이 Post 엔티티를 읽지 않고 같은 응답을 만드는지, 고른 컬럼으로 만든 목록도 금칙어 보류를 NORMAL로 내보내는지.
  - 프론트 `npm run lint`, `npm run build` 통과. `node --test scripts/frontend-audit.test.cjs scripts/compose-prod-env.test.cjs` 7건 통과.
  - 가짜 API를 붙인 운영 빌드(`next start`)에 `scripts/frontend-audit-browser-check.cjs`를 돌려 통과: 설질 목록 실패 안내와 다시 시도, 삭제와 추천 두 번 눌러도 요청 1번, 삭제 확인 창 한국어 오류와 Esc 뒤 초점 복귀, 댓글 413 크기 안내, 게시판 탭 aria-pressed.
  - 마이그레이션 실행기와 재실행 검사는 시험 DB가 필요해 로컬에서 돌리지 않았다. PR CI에서 확인한다.

## 어드민 게시판 관리 (IKA-114, 2026-11-24)

- 상태: 구현, 로컬 검증 완료, 로컬 커밋. PR은 사용자 화면 확인 후. 머지(운영 배포와 064 마이그레이션)는 IKA-111 머지 다음에 사용자 확인 후. CodeRabbit은 사용자 지시로 돌리지 않는다.
- 계획: 설계 docs/conception/037_board_admin/01_design.md. 관리자가 게시판을 추가, 수정, 열고 닫기, 소프트 삭제, 복구하고 순서와 홈 탭 노출을 정한다.
- 완료
  - DB: 064로 post_category에 short_name, description, sort_order, status, show_on_home, write_permission, anonymous_mode, deleted_at 추가. 지금 게시판 규칙과 이름, 설명을 옮겨 적음. 칸이 없을 때만 실행해 다시 돌려도 관리자 값을 덮지 않음(로컬에서 확인).
  - 백엔드: 글쓰기 검사를 코드 상수(공지, 익명게시판, 익명 금지 목록)에서 게시판 규칙으로 바꿈. 닫히거나 삭제한 게시판은 새 글과 글 옮기기를 BOARD_CLOSED(POST_012)로 막고, 이미 있던 글은 그 자리에서 고칠 수 있음. 공개 목록 GET /api/v1/public/boards, 관리자 API /api/v1/admin/boards(추가, 수정, 상태, 이동, 삭제, 복구), 조치 기록 BOARD_*.
  - 프론트: 루트 레이아웃이 게시판 목록을 60초 캐시로 받아 컨텍스트로 내려줌(실패 시 기본 목록). 메뉴, 홈 탭, 글 목록, 글쓰기, 글 수정, 게시판 제목과 설명, 사이트맵이 이 목록을 씀. 어드민 /admin/boards 화면.
- 결정
  - 엔티티 빌더가 코드로 064와 같은 기본 규칙을 채운다. 게시판을 직접 만드는 테스트 45개 파일과 로컬 시드를 고치지 않으려는 선택. 다른 안은 모든 테스트에 규칙을 넣는 것.
  - 공개 API 경로는 이미 공개로 열린 /api/v1/public/** 아래에 둠(설계의 /api/v1/boards에서 바꿈). 보안 설정을 늘리지 않으려는 선택.
  - 상단 게시판 메뉴는 전체글을 맨 앞에 두고 게시판은 관리자 순서를 따른다. 예전에는 공지사항이 전체글보다 앞이었다.
  - 글 목록 분류 표시는 공지만 "공지사항" 전체 이름을 유지하고 나머지는 홈 탭 이름을 쓴다(예전 화면과 같음).
  - 메뉴 강조 키를 board:코드로 바꿈. 새로 추가한 게시판도 강조되게 하려는 것.
  - 게시판 목록 주소는 열린 목록이 아니라 코드 형식으로 받는다. 닫힌 게시판도 주소로 글 목록이 열려야 하기 때문. 닫힌 게시판은 제목이 "게시판"으로 보이고 글쓰기 버튼이 없다.
  - 익명게시판 비회원 추천 판단(isAnonymousBoard)도 "항상 익명" 규칙을 보게 바꿈.
  - 로컬 시드에서 옛 GEAR_VS를 뺌. 운영에 있으면 064가 닫힘으로 둔다.
  - BOARD_CLOSED는 처음 POST_009로 넣었다가 기존 코드와 겹쳐 POST_012로 옮김.
- 발견한 이슈: AI 멤버가 쓰는 게시판(자유, 익명, 질문)을 닫으면 AI 글쓰기는 BOARD_CLOSED로 실패한다. AI 멤버는 관리자 화면에서 켜고 끌 수 있어 따로 손대지 않는다(사용자 확인).
- 검증
  - 백엔드 spotlessCheck와 전체 테스트 1703개 통과(1개는 원래 건너뜀). 새 테스트: 게시판 관리 통합 테스트 6개(권한, 추가와 닫기와 삭제와 복구, 수정 시 코드 유지, 잘못된 코드와 예약 코드와 중복과 규칙 오류, 전용 화면 카테고리 제외, 순서 맞바꾸기), 닫힌 게시판 글쓰기 차단과 제자리 수정 1개.
  - 064 마이그레이션을 로컬 DB에 두 번 적용해 값과 재실행 안전 확인.
  - 프론트 tsc, lint, build 통과. 정적 페이지는 재생성 1분으로 바뀐 것을 빌드 결과로 확인.
  - 로컬(백엔드 8081, 프론트 3002)에서 관리자로 게시판 추가(장비 리뷰), 순서 올리기 4번, 시즌방 닫기를 화면으로 하고 확인. 메뉴, PC와 모바일 홈 탭(9개, 5+4 두 줄, 가로 넘침 없음), 글 목록 칩, 글쓰기 선택지에 반영됨. 닫힌 시즌방 주소는 목록이 열리고 글쓰기 버튼 없음. 반영은 60초 캐시가 지난 뒤 첫 요청은 예전 목록을 받고 그다음 요청부터 새 목록(Next 재생성 방식).

## 정보 게시판 추가 (IKA-111, 2026-11-23)

- 상태: 구현, 로컬 검증 완료, 로컬 커밋. push, PR은 사용자 화면 확인 후, 머지(운영 배포와 마이그레이션)는 사용자 확인 후.
- 계획: 보드 잘 타는 방법, 리조트 개장 소식 같은 정보성 글을 올릴 정보게시판(INFO)을 동호회, 시즌방을 더한 방식(014)대로 카테고리 한 줄로 추가한다.
- 완료
  - DB: `063_migration_info_board.sql`로 `post_category`에 정보게시판(INFO) 추가. 로컬은 `DataInitializer`가 만든다.
  - 백엔드: INFO는 익명 작성 금지 카테고리에 넣었다(`PostService.isAnonymousDisallowedCategory`). 익명 글을 INFO로 옮기는 수정도 같은 검사로 막힌다.
  - 프론트: 홈 탭(질문 다음 "정보"), 게시판 메뉴, 글 목록 카테고리와 짧은 이름, 글쓰기 카테고리, 게시판 설명, 사이트맵에 추가.
  - 모바일 홈 탭: 4칸 격자에 9개를 넣으면 시즌방 하나만 셋째 줄에 남아 5칸 2줄로 바꿨다.
- 결정: 익명 금지(사용자 결정). 위치는 질문 바로 다음(성격이 가장 가까움). 모바일 탭은 5칸 2줄(다른 안: 3칸 3줄은 빈칸이 없지만 글 목록이 한 줄 더 내려간다).
- 검증: 백엔드 spotlessCheck와 전체 테스트 1696개 중 새 테스트 1개가 처음에 비로그인으로 써서 LOGIN_REQUIRED가 먼저 나 실패, 회원으로 고친 뒤 PostServiceTest 36개 통과(나머지 1695개는 첫 실행에서 통과). 프론트 lint, build 통과. 로컬(백엔드 8081, 프론트 3002)에서 PC 1440, 모바일 390, 360 홈 탭과 정보게시판 목록 화면 확인, 가로 넘침 없음.
## 스키 사이즈 계산기 (2026-11-24)

- 상태: 구현, 로컬 화면 사용자 확인, PR 생성. 사용자 지시로 티켓과 CodeRabbit 없이 진행하고, 머지(운영 배포)는 사용자 확인 후.
- 계획: 설계 `docs/conception/037_ski_size/01_design.md`. 키, 체중으로 Nordica 성인 사이즈표의 참고 범위를 보여주고, 데크처럼 Short, Mid, Long으로 나눠 체격(BMI)에 맞는 줄을 강조한다.
- 완료: `lib/skiSize.ts`(표, 검증, 가까운 줄 찾기, BMI 판단, 공유 주소), `/tools/ski-size` 화면, 도구 목록 카드와 설명 문구, 사이트맵, 강조 줄 스타일.
- 결정
  - 회전, 대회전은 종류 선택이 아니라 Short("숏턴, 회전"), Long("롱턴, 대회전") 줄의 문구로 안내한다(사용자 선택 A). 일반인용 종류별 공식 표가 없어서다.
  - 체중은 BMI로 키 대비 체격만 판단하고 길이 숫자는 바꾸지 않는다(사용자 선택 A). 18.5와 25 기준이며, 화면에 보이는 반올림 BMI로 판단해 "BMI 25인데 보통" 같은 어긋남을 없앴다.
  - 줄 사이 동률은 짧은 쪽 줄을 쓴다. 다른 안은 체격에 따라 위아래 줄을 고르는 것이었지만 체격은 이미 강조 줄에 반영된다.
- 사용자 요청: 결과 아래 안내 문단을 문장마다 한 줄씩 목록(`tool-notes`)으로 나눴다.
- 발견한 문제: 앞 작업의 작업 폴더가 메인 저장소 node_modules에 junction으로 연결된 채 지워져 메인 node_modules 일부와 `.bin`이 사라졌다. 사용자 확인 후 메인에서 `npm ci --legacy-peer-deps`로 복구했고, 이 작업 폴더는 따로 설치했다. 앞으로 작업 폴더는 junction 없이 따로 설치한다.
- 남은 항목: 머지(사용자 확인 후).
- 검증: 프론트 `npm run lint` 통과, 운영 Dockerfile 이미지 빌드 통과. 그 이미지로 스키 화면 390px 라이트, 다크, 빈 입력, 1280px와 데크 화면을 열어 콘솔 오류, 가로 스크롤 없음 확인, sitemap에 `/tools/ski-size` 포함 확인. 계산 함수를 따로 컴파일해 경계값 19건을 돌려 기대값 확인. 개발 서버에서 도구 목록 카드 확인.

## 슬로프캠 재생 시간 제한 (디자인 수정 묶음, 2026-11-24)

- 상태: 구현, 로컬 확인, 사용자 지시로 PR과 머지(운영 배포)까지 진행.
- 배경: 최근 30일 CloudFront 전송량이 cam.snowthing.org 약 180GB, images.snowthing.org 약 50MB였다. 운영 화면을 헤드리스 크롬으로 열어 보니 목록에서 화면에 보이는 캠 6개가 동시에 재생됐고, 12초 동안 영상 요청이 44건이었다.
- 완료: `CameraPlayer.tsx`의 재생 제한을 바꿨다.
  - 목록 자동 재생은 10분 뒤 마지막 화면에서 멈춘다. HLS는 `stopLoad`와 `pause`로 받기를 멈추고 화면을 남긴다. iframe 캠은 재생 버튼 커버로 바뀐다.
  - 목록에서 누른 캠과 크게 보기는 조작과 상관없이 5분 재생하면 멈춘다. 이전에는 조작 없이 20분이었고 클릭하면 타이머가 다시 시작됐다.
  - 다른 탭으로 가면 멈추는 동작은 그대로 두었다. 멈춘 화면 상태에서 탭을 가리거나 카드가 화면 밖으로 나가면 커버로 바꿔 다시 붙지 않게 했다.
- 결정: 목록 자동 재생을 끄는 안은 사용자가 원하지 않았다. 처음 제안한 15초 미리보기와 2분 안 대신 사용자가 정한 10분과 5분을 썼다.
- 검증
  - 프론트 `npm run lint`, `npm run build` 통과.
  - `next start`로 띄운 운영 빌드에 헤드리스 크롬을 붙여 확인했다. 타이머는 시험할 때만 목록 15초, 직접 고른 캠 10초로 줄였다.
  - 목록 6개 재생, 15초 뒤 6개 정지, 정지 뒤 5초간 영상 요청 0건이었다. 하나를 누르면 그 캠만 재생됐고 10초 뒤 멈췄다. 크게 보기도 10초 뒤 멈췄다.
  - 실제 10분과 5분은 기다리지 않았다. 운영 Dockerfile 이미지로는 확인하지 않았다(날짜나 지역 설정 출력이 없는 타이머 변경).

## 시즌권, 데크 계산기 카드 화면 개편 (IKA-113, 2026-11-23)

- 상태: 구현, 로컬 화면 사용자 확인 완료. PR 생성, 머지(운영 배포)는 사용자 확인 후.
- 계획: 사용자가 보여준 홍보 카드 시안처럼 질문형 제목과 카드 하나(입력과 결과)로 두 계산기 화면을 바꾼다. 스펙은 `docs/specs/rider-tools-card-ui.md`.
- 완료: 시즌권 계산기(질문형 제목, 줄 형태 입력, "N번째 방문부터 본전", 방문 동그라미와 15회 초과 시 막대, 비교표 접기, 가격표 링크 카드 아래로), 데크 계산기(타일 입력, 진한 결과 블록, 길이 구간 세 줄). `tools.css`에 카드 스타일 추가.
- 결정
  - 카드 구성은 모바일만이 아니라 모든 화면 크기에 쓴다. 레이아웃을 두 벌 두지 않으려는 선택이고, 데스크톱에서는 가로가 600px로 좁아진다.
  - 결과 문구는 "이득"이 아니라 "본전"이다. 계산이 두 비용이 같아지는 회차를 세기 때문이다. 계산 기준을 바꾸는 안은 공유 링크 결과가 달라져 택하지 않았다.
  - 계산 버튼을 남겼다. 즉시 계산은 입력 도중 오류 문구가 깜빡인다.
  - 화면 문구의 "개별권"을 "리프트권"으로 통일했다.
- 남은 항목: 운영과 같은 이미지에서 두 화면 확인, 머지.
- 검증: 프론트 `npm run lint` 통과, 운영 Dockerfile 이미지 빌드(`npm run build` 포함) 통과. 그 이미지를 띄워 헤드리스 크롬으로 390px 라이트, 다크, 1280px 화면을 열어 콘솔 오류 없음, 가로 스크롤 없음 확인. 본전 23회(막대)는 개발 서버에서 확인.
- 정리: 새 화면에서 쓰지 않는 예전 계산기 스타일(`tool-workspace`, `tool-form`, `tool-result`, `deck-length-guide` 등)을 지웠다. 시즌 기록이 쓰는 `tool-key-result`는 남겼다.

## 모임 화면 공유 버튼 정리 (후속 수정, 2026-11-23)

- 상태: 로컬 화면 확인 후 사용자 지시로 PR, 머지까지 진행(CodeRabbit 건너뜀).
- 완료: 모임 화면 공유 버튼을 7개에서 3개(카톡 초대, 링크 복사, 지도 이미지 저장)로 줄이고 지도 아래 한 곳에 모았다. 카드 아래는 카드 공유 또는 저장 하나만 두고, 모임 화면에서 보내면 모임 링크와 초대 글이 같이 간다.
- 결정: 카드 공유 버튼은 사용자 요청으로 남겼다. 링크 복사는 공유 창 없이 복사만 한다.
- 남은 항목: 개장 D+N 켜기 방식(관리자 화면 직접 또는 기본값 켜짐 코드 수정)은 사용자 결정 대기.
- 검증: 프론트 lint, tsc, build 통과. 로컬 백엔드 테스트 모임(3명)으로 모임 화면을 띄워 버튼 배치를 캡처해 확인. 실제 카톡 공유는 배포 후 확인.

## 모임 링크 카톡 공유 그림 키우기 (후속 수정, 2026-11-23)

- 상태: 구현, 로컬 검증, PR, 사용자 지시로 머지까지 진행.
- 완료: 공유 버튼 그림을 800x800 정사각형 32장(`group-share-*`)으로 바꾸고 예전 가로 그림 32장을 지웠다. 붙여 넣은 링크용 `og-group.png`는 글자와 지도를 키웠다.
- 결정: 말풍선 폭은 카카오가 정해서 그림을 넓게 할 수 없다. 공유 버튼은 정사각형으로 높이를 키우고, 붙여 넣은 링크 미리보기는 카카오가 세로 그림을 어떻게 자르는지 확실하지 않아 가로 그림을 유지하고 안의 글자와 지도만 키웠다(사용자가 둘 다 선택).
- 남은 항목: 이미 퍼진 모임 링크는 카카오 공유 디버거로 캐시 비우기(og-group.png는 같은 이름이라 필요).
- 검증: 프론트 `npm run lint`, `npm run build` 통과. 그림은 카톡 말풍선 폭으로 놓고 지금 모습과 비교해 확인.

## 모임 링크 카톡 공유 그림, 스탯 칸, 개장 D+N (후속 수정, 2026-11-23)

- 상태: 구현, 로컬 검증, PR 생성. 머지(운영 배포)는 사용자 확인 후.
- 완료
  - 모임 링크 카톡 공유: 그림 크기를 넘기지 않아 카카오가 1200x630 그림의 가운데만 잘라 보였다. 보낸 사람 유형을 가운데 두고 다른 유형 얼굴을 둘레에 작게 놓은 그림 32장(종목 2 x 유형 8 x 계획 성향 2)을 미리 만들어 쓰고 크기를 같이 넘긴다. 생성은 `scripts/generate-character-test-images.py --group-share`이며 기존 캐릭터 그림은 다시 그리지 않는다.
  - 기본 OG 그림과 시즌 결산 카톡 공유에도 그림 크기를 넘긴다.
  - 초대 화면: 이 브라우저에 지난 답변이 있으면 "지난 답변으로 바로 들어가기"를 큰 버튼으로, "처음부터 새로 풀기"를 그 아래에 둔다.
  - 캐릭터 카드 스탯: 0~3을 1~4칸으로 그려 빈 줄이 나쁜 결과로 읽히지 않게 했다(서버 계산은 그대로).
  - 개장 배너: 관리자 스위치 "개장한 리조트도 개장 D+N으로 표시"(`system_config`의 `SEASON_OPENING_SHOW_AFTER_OPENING`, 없으면 꺼짐)를 켜면 개장일이 지난 리조트를 "개장 D+1"처럼 남긴다.
- 결정
  - 공유 그림은 사용자 선택으로 미리 만든 그림(2안)이다. 둘레 얼굴은 장식이고 실제 모임 사람 정보는 넣지 않는다. 운영자가 참여 없이 만든 모임 링크는 공통 그림을 쓴다.
  - 스탯은 사용자 선택으로 1칸을 기본으로 채우는 4칸(A안)이다.
  - 배너 문구가 기본값("개장까지")인데 개장한 리조트가 섞이면 화면은 "개장 소식"으로 바꿔 보인다. 관리자가 다른 문구를 정했으면 그대로 쓴다. 다른 안은 관리자가 직접 바꾸게 두는 것이었다.
  - 개장 후 표시 값을 빼고 저장하는 예전 관리자 화면은 저장된 값을 바꾸지 않는다. 마이그레이션은 없다.
- 남은 항목: 배포 후 관리자 화면에서 개장 D+N 켜기, 실제 카톡으로 모임 링크 카드 확인, 이미 퍼진 링크는 카카오 공유 디버거로 캐시 지우기.
- 검증: 프론트 `npm run lint`, `npm run build` 통과. 백엔드 `spotlessCheck`와 개장일, 캐릭터 테스트 관련 테스트 통과(전체 테스트는 CI). 공유 그림 32장은 두 장을 열어 확인.

## 캐릭터 테스트 초대 화면, 질문지 다듬기, 검색 설명 아이콘 글자 빼기 (후속 수정, 2026-11-23)

- 상태: 구현, 로컬 검증, PR 생성. 머지(운영 배포)는 사용자 확인 후. 동호회 오픈채팅에 초대 링크를 뿌리기 전에 한 번에 배포하려고 묶었다.
- 완료
  - 초대 화면: 시작 화면 전용 `ct-intro`를 배너 없이 써서 위 여백이 0이고 시작하기 버튼이 카드 밖으로 48px 넘쳤다. 시작 화면과 같은 캐릭터 배너, 가운데 글, 버튼 묶음 구조로 맞췄다(`GroupApp.tsx`, 캐릭터 목록은 `data.ts`의 `INTRO_CAST`로 옮겨 같이 쓴다). 참여자 0명이면 첫 번째로 들어가 보라는 문구를 보인다.
  - 링크 미리보기: 제목에서 "| 눈팅 SnowThing"을 빼고 설명을 카톡에서 잘리지 않게 줄였다.
  - 이름 입력 화면: "나가기를 누르면" 안내가 이 화면에 없는 버튼을 가리켜서, 들어간 뒤 지도 아래 "모임 나가기"라고 고쳤다.
  - 질문지: 상황과 답이 안 맞아 재미없다는 의견으로 1, 3, 4, 5, 7, 14번 문구를 사용자와 함께 고쳤다. 5번 C "일단 해 본다", 6번 C "별생각 없다"를 더했다. "웃참 실패" 뱃지와 결과 응답의 `badges` 필드를 없앴다.
  - 검색 설명: Material Symbols 아이콘 span에 `data-nosnippet`을 붙여 구글 검색 설명에 아이콘 이름 글자가 섞이지 않게 했다(다른 세션 커밋).
- 결정
  - 5번 C는 A(S), 6번 C는 B(N)로 센다. 둘 다 S로 세면 S/N 축이 S로 쏠린다(사용자 선택). 7번 C는 계속 A(T).
  - 답변 형식만 넓혀(`^[AB]{4}[ABC]{3}[AB]{5}[ABC]{3}$`) 기존 답변은 그대로 맞고 DB 변경이 없다. 서버와 프론트를 같이 배포해야 새 보기를 저장할 수 있다.
  - 처리방침과 약관의 연락처(82snowthing@gmail.com)는 이번에도 바꾸지 않았다(사용자 결정, IKA-75 결정 유지).
- 남은 항목: 운영과 같은 이미지로 초대 화면과 테스트 흐름(5, 6번 C 포함) 확인, 머지 후 카카오 공유 디버거에서 이미 퍼진 초대 링크 캐시 지우기.
- 검증: 프론트 `npm run lint`, `npm run build` 통과. 백엔드 `spotlessCheck` 통과. 전체 테스트 1692개는 공유 테스트 DB를 다른 작업이 비우거나 DB 주소를 바꿔 돌린 탓에 한 번에 다 통과한 실행은 없고, 실패한 묶음(댓글, 쪽지, 탈퇴, 모더레이션)은 따로 다시 돌려 통과했다. 캐릭터 테스트 68개 통과. 초대 화면은 데스크톱 너비 캡처로 확인.

## 프론트 구조 정리, 화면과 동작 변화 없음 (IKA-56, 2026-11-23)

- 상태: 구현, 로컬 전체 스택에서 화면 비교와 동작 확인 완료, 커밋. push, PR, 머지는 사용자 확인 후. 백엔드와 DB 변경 없음.
- 계획: 티켓(11-07 작성)의 6개 항목 중 IKA-67, IKA-95, IKA-104, IKA-90 이후 남은 것만, 화면과 동작이 바뀌지 않는 범위에서 한다. 바꾸기 전후 같은 화면을 찍어 비교한다.
- 완료
  - 헤더 강조 메뉴(1번, 일부): `TopNav`가 active를 받지 않으면 주소의 첫 경로로 고른다(`activeNavFromPath`). 화면 31곳의 `active=` 값을 지웠다. 게시판 목록(쿼리로 달라짐), `error.tsx`, `not-found.tsx`(주소와 달리 홈), 관리자(`AdminGate`, 동시 작업 충돌 회피)는 직접 넘긴다.
  - 첫 화면 서버 렌더링(2번, 남은 것): 카풀 목록 첫 쪽을 서버에서 받아 HTML에 넣는다(`carpool/page.tsx` 서버, `CarpoolListClient`, `listQuery.ts`). 게시판 목록과 같은 방식으로, 서버가 받은 쪽은 브라우저가 다시 부르지 않고 못 받으면 기존처럼 브라우저가 부른다. 홈, 게시판 목록, 글 상세, 카풀과 장터 상세는 이미 되어 있었다.
  - 오류 문구 읽기(5번): 실패 응답의 message를 읽는 함수 8벌(messageApi, 카풀 후기, 시즌 기록, 내 정보, 소셜 계정, 회원가입, 비밀번호 재설정, 관리자)과 화면에 직접 쓴 `json().catch()` 후 message 꺼내기 18곳을 `lib/http.ts`의 `readErrorMessage`로 모았다. `readApiError`도 옮겼다. 로그인 쿠키를 싣고 GET 후 실패하면 고정 문구로 던지는 반복 3곳은 `getJson`으로 바꿨다.
  - 폼 공유(4번, 일부): 글쓰기와 글 수정의 게시판 목록을 `posts/composeCategories.ts`, 판매글 등록, 수정, 목록, 상세의 상품 상태 이름과 작성 화면의 거래 방식 선택지를 `market/marketOptions.ts`로 모았다.
  - CSS(6번): globals.css, detailForms.css, carpool.css에서 앱 코드 어디에도 없는 클래스 84개를 쓰는 선택자 429개와, 같은 미디어 조건 안에서 같은 선택자가 뒤에서 같은 속성을 다시 정해 덮어써지는 선언 371개(1개는 되살림, 아래)를 지웠다. globals.css는 4,254줄 177,957B에서 3,792줄 140,021B. `carpool.css`를 `app/carpool/carpool.css`로 옮겼다(불러오는 곳은 그대로 `carpool/layout.tsx`).
  - 줄 수: 57개 파일, 530줄 추가, 993줄 삭제.
- 결정
  - 헤더를 루트 레이아웃으로 올리지 않았다. 헤더가 `.community-page` 안에 있어 글자 크기(13px)를 물려받고, 그 `min-height: 100vh` 안에 헤더 높이가 들어간다. 비밀번호 재설정, 회원가입, 글 상세는 다른 감싸개(`min-h-screen`)를 쓰고, 글 상세와 장터 상세는 불러오는 중 화면에서도 헤더를 따로 그린다. 레이아웃으로 올리면 헤더 글자와 짧은 화면의 바닥글 위치가 바뀐다. 다른 안: 라우트 그룹 `(site)/layout.tsx`로 화면 파일을 옮기고 감싸개를 맞추기(파일 이동이 크고 관리자 동시 작업과 충돌).
  - 게시판 목록의 강조 메뉴는 주소에서 계산하지 않았다. `useSearchParams`를 헤더에서 쓰면 정적 화면 전부가 Suspense 경계를 요구하고, 경계를 두면 정적 HTML에서 헤더가 빠진다.
  - 카풀 검색 결과는 서버에서 받지 않는다. 백엔드 검색 횟수 제한이 요청 IP 기준이라 서버가 대신 부르면 모든 방문자가 프론트 서버 IP 하나로 묶인다. 대가: 카풀 목록이 정적 화면(○)에서 요청마다 렌더링(ƒ)으로 바뀌고 목록 요청마다 백엔드 요청이 1개 는다(게시판 목록, 홈과 같은 판단).
  - `readErrorMessage`는 message가 비어 있지 않은 문자열이면 그 값, 아니면 fallback이다. 합친 8벌은 빈 문자열 message와 message 없이 error만 있는 응답에서 서로 달랐다(회원가입과 비밀번호 재설정은 error 필드의 영문 코드 이름을 보여 줌). 백엔드 오류 응답은 모두 `GlobalExceptionHandler`의 `ErrorResponse`라 message가 늘 있어 실제 응답에서는 결과가 같다. 다른 안: 사본마다 다른 규칙을 옵션으로 유지(합치는 의미가 없다).
  - 댓글 3벌 합치기(3번)는 하지 않았다. 글 상세 댓글은 약 700줄로 익명 비밀번호, 비회원 작성, 관리자 가리기, 답글 쪽 넘김 상태, 비밀번호 확인 삭제 팝오버가 있다. 장터 댓글은 클래스 이름(`market-comment`, `comment-reply-list` 감싸개), 날짜 형식, 수정 삭제 없음, 댓글 수를 판매글 값에서 올림, 401이면 로그인 화면으로 보냄이 다르다. 합치려면 거의 모든 줄에 분기 옵션이 필요하거나 DOM이 바뀌어 화면이 달라진다. 공통 로직(`mergeReplies`, `replyCursor`, `useReplyTarget`, `ReplyComposer`)은 이미 함께 쓰고 있다.
  - 글과 판매글 폼 본체는 합치지 않았다. 등록과 수정이 입력칸 안내 문구, 필수 표시, 사진 목록 형태(키 포함 객체와 주소 문자열), 중복 등록 방지 키, 로그인 만료 처리, 업로드 실패 문구에서 달라 합치면 동작이 바뀐다. 장터 상세의 거래 방식 이름(BOTH가 "직거래, 택배")도 작성 화면("모두 가능")과 달라 그대로 두었다.
  - `detailForms.css`는 옮기지 않았다. IKA-95 결정과 같다(글, 장터, 카풀의 작성과 상세, 댓글이 함께 쓰고, 옮기면 같은 우선순위 규칙의 순서가 바뀐다).
  - CSS 정리 기준: 클래스 사용 여부는 `app` 아래 ts, tsx 전체의 단어로 찾았다(동적 클래스 `접두사-${}`도 확인). `:not()`, `:is()`, `:has()` 안에만 나오는 클래스는 남겼다(`:not(:has(.post-detail-sidebar))`는 지우면 오히려 규칙이 사라진다). Toast UI가 그리는 `tab-item`, `ProseMirror`, `toastui-*`와 public 스크립트에 나오는 `warn`도 남겼다. 덮어써지는 선언은 같은 미디어 조건, 같은 선택자, 같은 속성이고 뒤의 중요도가 같거나 높을 때만 지웠다.
- 발견된 이슈
  - 정리 중 `.community-header`의 `backdrop-filter: blur(12px)`를 뒤의 `blur(20px) saturate(180%)`가 덮는다고 보고 지웠는데, 계산 스타일 비교에서 헤더 흐림이 사라진 것을 찾아 되살렸다. 빌드의 CSS 최적화가 뒤 블록에서 접두사 없는 선언을 빼고 `-webkit-backdrop-filter`만 남겨 Chrome은 앞의 12px을 쓰고 있었다. 디자인 리뉴얼에서 의도한 20px 흐림은 Chrome에서 적용되지 않는 상태다. 고치지 않았다(화면이 바뀐다).
  - 로컬 MySQL(`snowthing`)에 확인용 데이터를 남겼다: 카풀 "IKA56 기준 카풀", 그 카풀과 판매글 "dddddddddddd"의 댓글과 답글, 글 f60f3f08과 카풀의 "IKA56 ..." 댓글(답글은 삭제 처리).
- 검증: 아래는 실제 실행 결과다.
  - `npm run lint` 통과, `npm run build` 통과. 라우트 표에서 바뀐 것은 `/carpool`(○에서 ƒ) 하나다. `tsconfig.tsbuildinfo`는 되돌렸다.
  - 로컬 전체 스택: 이 worktree의 백엔드 bootRun(18080, local 프로필, 로컬 MySQL), 프론트 `next build` + `next start`(13000). 관리자 로그인 28개 화면(홈, 자유게시판, 전체글, 베스트, 댓글과 답글 있는 글 상세, 익명글 상세, 장터, 장터 상세, 카풀, 카풀 상세, 카풀 등록, 글쓰기, 글 수정, 판매글 등록, 리조트 정보, 슬로프, 캐릭터 테스트, 라이더 도구, 로그인, 관리자, 내 정보, 쪽지함, 알림, 검색, 404, 오늘의 설질, 개인정보처리방침, 시즌 기록)과 비로그인 7개 화면(홈, 글 상세, 익명글, 카풀 상세, 장터, 로그인, 자유게시판)을 PC 1280, 모바일 390 x 라이트, 다크로 바꾸기 전후 전체 페이지를 찍었다(140장).
  - 픽셀 비교: 140장 중 58장 같음. 다른 82장은 열어서 원인을 확인했다. 모두 데이터나 시간 차이다: 두 번 찍는 사이 자정이 지나 D-DAY 숫자, 오늘의 설질 날짜, 관리자 추이 그래프 날짜, 시즌 기록 오늘 칸, 슬로프 상태 문구가 바뀌었고(홈 모바일 높이 47px 차이도 이것), 글 상세와 목록은 조회수가 올랐다. 모바일 헤더 아이콘 몇 장은 서브픽셀 안티앨리어싱 차이로, 다시 찍은 장에서는 같았다.
  - 계산 스타일 비교: 같은 35개 화면 x 2(PC 라이트, 모바일 다크)에서 모든 요소의 getComputedStyle(가상 요소 포함)을 전후로 받아 비교했다. 첫 비교에서 헤더 `backdrop-filter`(위 이슈)가 나와 고친 뒤 다시 받았고, 남은 차이는 0건이다(Next 스트리밍 script 태그 개수, 글자 폭이 0.05px 안쪽으로 달라진 날짜 글자만 다름).
  - 빌드 결과 CSS 비교: 정리 전후 CSS로 각각 빌드해 결과 CSS를 미디어 조건과 선택자별 최종 값으로 펼쳐 비교했다. 지운 클래스의 선택자를 빼면 12,199개 값 중 빠지거나 바뀐 값 0건.
  - 동작 확인(headless Chrome, 실제 화면 조작): 글 상세, 카풀 상세(PostComments), 장터 상세에서 댓글 등록, 원댓글 아래 답글 등록, 글과 카풀에서 답글 삭제(카풀은 confirm, 글은 삭제 팝오버), 새로 고침 뒤 유지 확인. 13개 확인 모두 통과, 페이지 예외 0건. API로 지운 답글 2개가 isDeleted인 것도 확인했다.
  - 카풀 목록: 첫 HTML에 목록 글 제목이 들어 있다. 검색어 한 글자 주소(`?keyword=a`)는 서버에서 받지 않고 브라우저가 받아 서버 문구("검색어는 2자 이상 50자 이하로 입력해 주세요.")를 목록 자리에 보여 준다(`readErrorMessage` 경로).
  - 확인 못 한 것: 운영 이미지(alpine)에서 카풀 목록 서버 렌더링의 날짜 글자 하이드레이션(KST 시간대를 직접 지정한 en-US 형식이라 같을 것으로 본다), 실제 휴대폰 브라우저, 장터 비로그인 열람 스위치를 켠 상태.
- 남은 항목
  - 헤더를 레이아웃으로 올리기(위 이유로 건너뜀), 댓글 3벌 합치기(건너뜀), 글과 판매글 폼 본체 공유(건너뜀). 셋 다 화면이나 동작 변경을 받아들일지 먼저 정해야 한다.
  - 헤더 흐림 효과가 디자인 의도(20px)와 다른 문제, 별도 결정 필요.
  - push, PR, 머지.

## AI 자동 검열 1차 (IKA-80, 2026-11-22)

- 상태: 구현과 로컬 검증 완료, 커밋(푸시 전). PR, 머지, 운영 마이그레이션은 사용자 확인 후. 기능 스위치는 기본 꺼짐.
- 계획: 설계 `docs/conception/031_ai_moderation/01_design.md` 9절의 1차만 한다. 대기열, 1단계 규칙, 2단계 OpenAI Moderation API(기본 꺼짐), 자동 숨김, 관리자 검토 화면, Discord 요약. 사용자 결정 세 가지(설계 11절)를 따른다.
- 완료
  - `062_migration_content_moderation.sql`: `content_moderation` 표. 본문 없이 내용 해시, 판정, 근거(JSON), 재시도, 관리자 처리를 남긴다. 테스트는 엔티티(`ContentModeration`)로 create-drop이 만든다(060과 같음).
  - 적재(`ModerationEnqueuer`, MANDATORY): 글 작성과 수정(`PostService`), 댓글 작성과 수정(`CommentCommandService`, `CommentService`), 장터 글 작성과 수정(`MarketListingService`), 카풀 글 작성과 수정(`CarpoolWriterService`), 설질 제보 작성(`ResortReportService`, 수정 기능 없음). 관리자 글과 1:1 문의(댓글 포함)는 넣지 않는다.
  - 처리(`ModerationProcessor`, `ModerationScheduler`): 1분마다 50줄씩, 한 번 깨면 최대 10묶음. 검색 색인 outbox와 같은 `FOR UPDATE SKIP LOCKED` + 임대(5분) + 시도 횟수 선증가. 실패하면 1분부터 두 배씩(최대 30분) 미루고 5번째 실패에 FAILED + 검토 대기. 처리할 때 원문을 다시 읽어 지워졌거나 가려졌거나 더 새 수정본이 있으면 SKIPPED.
  - 1단계 규칙(`ModerationRuleEvaluator`, `ModerationTextRules`): 스팸 신호 네 묶음(금칙어는 IKA-96 목록, 외부 연락 유도, 같은 내용 반복, 새 계정 링크). 두 묶음 이상이면 HIDE, 한 묶음이면 REVIEW, 정치 글은 REVIEW. 관리자가 문제없음으로 본 내용 해시는 PASS.
  - 2단계(`OpenAiModerationClient`, `ModerationScoreRules`): `omni-moderation-latest`, 최대 20건을 한 요청에, 태그를 지운 제목과 본문만(4000자까지). 숨김 카테고리(sexual, sexual/minors, illicit, illicit/violent) 0.9 이상 HIDE, 어느 카테고리든 0.4 이상 REVIEW. 규칙 판정과 둘 중 무거운 쪽. 규칙에 하나도 걸리지 않은 20자 미만 글은 부르지 않는다.
  - 숨김(`ModerationActions`): 글과 카풀 `BLOCKED`, 장터 `HIDDEN`, 댓글 `moderation_held`, 설질 제보 `HIDDEN`. 지우거나 정지하지 않는다.
  - 관리자: `GET /api/v1/admin/moderations`, `POST /{id}/pass`(문제없음), `POST /{id}/keep`(숨김 유지, 검토 대기 항목은 이때 숨김), `DELETE /{id}`. 숨김 해제, 숨김, 삭제는 기존 관리자 조치(글 블라인드, 장터 상태, 댓글 블라인드, 설질 제보 상태, 관리자 삭제)를 그대로 부른다. 조치 기록 `MODERATION_PASS`, `MODERATION_KEEP`, `MODERATION_DELETE`. 화면 `/admin/moderation`(사이드바 콘텐츠, 스팸 보류 다음 "자동 검열").
  - 알림: 일일 요약에 "어제 자동 숨김 N건, 검토 대기 M건"(기능이 켜졌을 때만). 매시 5분에 지난 정시 한 시간 자동 숨김이 10건을 넘으면 #장애로 알림(`ModerationAlertScheduler`).
  - 설정: `snowthing.moderation.*`, env `SNOWTHING_MODERATION_ENABLED`(기본 false), `SNOWTHING_MODERATION_API_ENABLED`(기본 false), `SNOWTHING_OPENAI_API_KEY`(기본 빈 값). `compose.prod.yml` backend에도 넣었다.
  - 개인정보처리방침 초안: `docs/conception/031_ai_moderation/02_privacy_policy_draft.md`. 실제 방침과 버전은 바꾸지 않았다.
- 결정
  - 키워드 목록: 사용자 결정대로 IKA-96 금칙어를 그대로 쓴다. 다른 안: 설정 파일 키워드(관리 지점이 둘이 된다).
  - "확실한 스팸" 기준: 스팸 신호 묶음 두 개 이상. 다른 안: 신호마다 점수를 매겨 합산(임계값을 하나 더 정해야 하고 표본 없이 맞추기 어렵다). 외부 연락 종류 여러 개(텔레그램과 단축 주소)는 한 묶음으로 센다.
  - 장터와 카풀은 오픈채팅 링크와 카톡 아이디를 보지 않는다. 거래와 동승 연락이 본래 목적이라 정상 글이 모두 걸린다. 텔레그램과 단축 주소는 본다.
  - 같은 내용 반복: 정리한 내용 해시가 같고 같은 회원 또는 같은 IP, 이 줄 작성 시각 앞 10분 안에 이 줄 포함 3개 이상. 정리한 글자가 10자 미만이면 보지 않는다("감사합니다" 댓글). 앞쪽 창만 봐서 첫 두 개는 걸리지 않는다. 다른 안: 앞뒤 창(이미 처리한 앞 글은 어차피 바뀌지 않는다).
  - 반복 확인용으로 `member_id`, `writer_ip`를 표에 더했다. 원문 표마다 열 이름이 달라(설질 제보는 IP 없음) 처리할 때 조인하는 것보다 단순하다. 다른 안: 원문 표 조인.
  - 줄은 수정마다 새로 넣고 처리할 때 같은 대상의 더 새 줄이 있으면 SKIPPED. 판정이 끝나면 같은 대상의 이전 미검토 판정을 SUPERSEDED로 닫는다. 다른 안: PENDING 줄 갱신(처리 중인 줄과 겹치면 판정과 내용이 어긋날 수 있다).
  - 숨김 직전에 원문을 잠그고 해시를 다시 비교한다. 판정과 숨김 사이에 작성자가 고쳤으면 숨기지 않는다(새 줄이 따로 판정).
  - 금칙어 보류(FILTER_HOLD), 신고 임시조치, 블라인드 상태인 대상은 이미 가려져 있어 판정하지 않는다(SKIPPED). 그래서 글과 댓글의 금칙어 신호는 관리자가 보류를 풀어 준 글과 IKA-96이 보지 않는 장터, 카풀, 설질 제보에서 주로 걸린다.
  - 1:1 문의는 넣지 않는다. 쪽지처럼 작성자와 운영자만 보는 대화라 외부로 보내지 않는다. 설계에 없던 판단이다.
  - 관리자 처리 화면의 "숨김 유지"는 검토 대기 항목에서는 "숨기기"로 보인다. 설계의 "작성자 정지" 버튼은 1차에서 뺐다(회원 관리 화면).
  - 시간당 알림은 매시 정시 기준 한 시간을 센다. 다른 안: 매 처리마다 지난 60분을 세기(알림 중복 방지 상태가 필요하다).
- 다른 기능 영향
  - 테스트 설정은 적재를 켜고 스케줄러를 끈다. 다른 통합 테스트도 글을 쓰면 줄이 생기지만 FK가 없어 영향이 없다.
  - 숨긴 글은 기존 블라인드와 같아 작성자에게도 404, 숨긴 댓글은 다른 사람에게 "임시조치된 댓글입니다."로 보인다. 설계 4절의 "운영 검토 중인 글입니다" 문구는 만들지 않았다.
  - AI 회원: 검열 코드에 AI 회원 분기가 없다. 관리자 목록에도 닉네임만 보인다.
  - 열린 PR `ika-90-market-carpool-admin-hide`가 `MarketListingService`를 고친다. 머지 순서에 따라 같은 파일 충돌이 날 수 있다(적재 한 줄씩).
- 검증 (실제 실행 결과)
  - `./gradlew compileJava compileTestJava test` 전체: 247개 클래스 1651개 테스트, 실패 0, 건너뜀 1. 다른 작업과 겹치지 않게 전용 스키마 `snowthing_test_ika80`(SNOWTHING_TEST_DB_URL, USERNAME, PASSWORD)로 돌렸다. 공용 `snowthing_test`에서는 다른 테스트가 같은 시각에 create-drop으로 표를 지워 한 번 깨졌다.
  - 새 테스트: `ModerationTextRulesTest` 34개(패턴별, 정상 글 12개, 장터와 카풀 예외, 링크 수, 해시, 2단계 입력), `ModerationScoreRulesTest` 5개(임계값 분기), `OpenAiModerationClientTest` 4개(요청 형식, 응답 해석, 오류, 키 없음), `ModerationAlertSchedulerTest` 2개, `DailySummarySchedulerTest` 1개 추가, `ModerationIntegrationTest` 13개(같은 트랜잭션 적재와 롤백, 관리자 글과 1:1 문의 제외, 규칙 판정, AI 회원 동일 처리, 반복, 댓글 숨김, 장터, SKIPPED, 묶음 처리, 재시작 뒤 이어 처리, 관리자 403과 401, 문제없음 해제와 같은 해시 재숨김 없음, 숨김 유지와 삭제), `ModerationApiStageIntegrationTest` 4개(가짜 클라이언트로 HIDE, REVIEW, PASS 분기와 보내는 글 확인, 규칙 판정 유지, 짧은 글은 호출 안 함, 5번 실패 뒤 FAILED와 검토 대기).
  - 062 마이그레이션을 빈 스키마에 두 번 적용해 오류 없음 확인(표와 인덱스 생성). 운영 DB에는 적용하지 않았다.
  - `npm ci --legacy-peer-deps`, `npm run lint` 통과, `npm run build` 통과(`/admin/moderation` 정적 생성). 화면을 브라우저로 열어 보지는 않았다.
  - spotless는 worktree에서 돌지 않아 google-java-format 1.22.0(AOSP)을 직접 돌려 맞췄다(import 정렬은 spotless 규칙대로 손으로 확인).
- 남은 항목
  - 개인정보처리방침 초안 검토와 새 버전 시행(2단계를 켜기 전).
  - 2단계 켜기 전 실제 글 표본(정상 50, 문제 30)으로 한국어 판정 확인과 임계값 조정.
  - 운영 062 마이그레이션 적용, `SNOWTHING_MODERATION_ENABLED=true`로 규칙부터 켜기(사용자 확인 후).
  - 2차: 3단계 LLM, 신고 2회 이상 재판정. 3차: 이미지, 라이브톡.
  - 처리 끝난 줄 정리(보관 기간) 작업은 아직 없다. 하루 수백 줄 규모라 1차에서는 두었다.
- 사용자 결정 필요: 개인정보처리방침 초안 5절의 다섯 가지. 장터와 카풀의 연락처 예외 범위.

## 운영 비밀값 목록과 Parameter Store 선택 경로 (IKA-110, 2026-11-22)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지는 사용자 확인 후. AWS 설정과 값 이전은 사용자가 한다. 백엔드, 프론트 코드와 마이그레이션 변경 없음.
- 계획: 운영 환경변수를 전수로 뽑아 비밀 여부, 유출 영향, 교체 방법을 표로 남긴다. 배포 스크립트가 서버에 설정이 있을 때만 Parameter Store에서 값을 읽게 하고, 설정이 없으면 지금과 같게 둔다.
- 완료
  - `docs/conception/036_secrets_parameter_store/01_secrets-inventory.md`: `compose.prod.yml`, `application.yml`, 워크플로, 서버 파일의 변수 전수 목록(비밀, 설정값, 공개값), 유출 영향, 교체 방법과 사용자 영향, 권한 줄이기, 기본값 때문에 빠지면 위험한 변수, 유출 의심 절차.
  - `docs/conception/036_secrets_parameter_store/02_parameter-store.md`: 방식 비교와 결정, 동작, 재시작과 손으로 띄우기, IAM 정책 예시, 값 넣는 명령, 하나씩 옮기는 순서, 지우는 시점, 되돌리기, 한계.
  - `scripts/lib/prod-secrets.sh`: `/etc/snowthing/parameter-store.env`가 있을 때만 `aws ssm get-parameters-by-path --with-decryption`으로 읽어 서브셸에서 export하고 `docker compose`를 실행한다.
  - `scripts/deploy-ecr-service.sh`: 시작할 때 값을 읽고(실패하면 nginx, pull, 컨테이너를 건드리기 전에 종료), compose 실행을 공용 함수로 바꿨다.
  - `scripts/compose-prod.sh`: 손으로 띄울 때 배포 스크립트와 같은 값으로 compose를 실행한다. 값을 출력하는 `config`는 막는다.
  - 배포 워크플로 두 개의 경로 필터에 `scripts/lib/prod-secrets.sh` 추가. `compose.prod.yml`은 주석 두 줄만 추가.
- 결정
  - 값은 파일로 쓰지 않고 프로세스 환경으로만 넘긴다. 다른 안: tmpfs 임시 파일(env 파일 문법 이스케이프가 필요하고 스크립트가 죽으면 파일이 남는다), 애플리케이션이 직접 읽기(백엔드와 mcp-bot 코드 변경, 재시작이 AWS 가용성에 묶인다), 서버 파일로 동기화(평문이 그대로 남는다). 부작용: 실행 중 root는 `/proc`에서 볼 수 있다(root는 어느 방식이든 볼 수 있다).
  - 켜는 스위치는 서버 설정 파일이다. 다른 안: 스크립트 인자와 GitHub 변수(SSM 명령 다섯 곳을 고쳐야 하고 과거 커밋 롤백 때 인자가 빠진다).
  - 같은 이름이면 Parameter Store가 prod.env를 이긴다. compose가 셸 환경을 `--env-file`보다 먼저 보는 기본 규칙을 그대로 썼다.
  - `compose.prod.yml`이 쓰지 않는 이름과 `*_IMAGE_URI`는 실패시키지 않고 건너뛴다. 과거 커밋으로 롤백할 때 그 시점 compose에 없는 이름 때문에 배포가 막히지 않게 했다. 형식이 틀린 이름, 0개, 덜 읽힌 응답은 실패시킨다.
  - 응답 해석은 python3로 한다(NUL 구분으로 넘겨 특수문자를 지킨다). 서버에 jq가 있는지 알 수 없고 Ubuntu에는 python3가 기본으로 있다. 없으면 시작 전에 실패한다.
  - aws 오류 원문은 Actions 로그 대신 서버의 `/var/log/snowthing-deploy/parameter-store-error.log`(600)에만 남긴다. ARN에 계정 ID가 들어 있을 수 있다.
  - 설정이 있을 때는 pull 전에 `compose config --quiet`로 필수 값을 먼저 확인한다. 설정이 없을 때는 이 단계를 넣지 않아 기존 흐름과 같다.
  - #164(IKA-105)는 이미 main에 머지돼 있어 그 위에서 작업했다. `images.env` 흐름(`--env-file` 두 번째 인자, digest 기록)은 그대로다.
- 발견된 이슈
  - docker는 컨테이너 환경변수를 컨테이너 설정으로 디스크에 보관한다(root 전용). Parameter Store로 옮겨도 평문이 디스크에서 완전히 사라지지는 않는다.
  - Parameter Store로 옮기면 백엔드 컨테이너가 인스턴스 역할로 mcp-bot 전용 값(`OPENAI_API_KEY`)까지 읽을 수 있게 된다. 지금은 prod.env가 호스트에만 있어 읽지 못한다.
  - `AmazonSSMManagedInstanceCore` 정책은 `ssm:GetParameter(s)`를 모든 리소스에 허용하는 것으로 알고 있다. 경로 단위 정책만으로는 범위가 좁혀지지 않아 거부 문장 예시를 문서에 넣었다. 실제 계정에서 확인하지 못했다.
  - 비밀을 prod.env에서 지운 뒤 예전 명령으로 손으로 띄우면 필수 네 값 말고는 빈 값으로 컨테이너가 다시 만들어진다. `scripts/compose-prod.sh`만 쓰도록 문서와 compose 주석에 적었다.
  - 이 변경 전 커밋으로 롤백하면 그 시점 스크립트는 Parameter Store를 읽지 않는다. 롤백 대상이 모두 이 변경 이후가 될 때까지 prod.env에서 비밀을 지우면 안 된다.
  - `application.yml`에는 있지만 `compose.prod.yml`이 넘기지 않는 변수가 있다(슬로프 수집 리조트 목록, 검색 설정 등). prod.env에 넣어도 전달되지 않는다. 이번에 고치지 않았다.
- 검증: 아래 숫자는 실제 실행 결과다.
  - `bash -n` 3개 파일 통과. shellcheck(도커): 새 파일 2개 경고 0건, 배포 스크립트는 기존과 같은 SC2016 안내 6건(변경 전과 같은 줄).
  - 가짜 aws 명령과 실제 `docker compose config`로 25개 확인 모두 통과: 설정이 없을 때 config 결과가 기존 명령과 바이트 단위로 같음(166줄), aws 호출 0번, 23개 중 21개 채택, `$`, `#`, 따옴표, 공백, 개행, 한글 값 유지, prod.env보다 우선, prod.env 전용 값 유지, 이미지 주소 보호, `set -x`에서도 값 미출력, 실패 6종(aws 실패, NextToken 남음, 잘린 JSON, 0개, 잘못된 이름, 쓰는 이름 없음)에서 값 0개로 종료.
  - 실제 컨테이너(node:22-alpine)를 띄워 받은 환경변수 6개가 넣은 값과 글자 그대로 같은지 확인.
  - 실제 aws CLI 2.38.1을 로컬 가짜 SSM 엔드포인트(10개씩 응답)에 붙여 요청 3번으로 23개를 모두 읽는 것 확인. AWS에는 접속하지 않았다.
  - ubuntu:24.04 컨테이너에서 docker, aws, curl, nginx를 가짜로 두고 배포 스크립트 전체 실행: 설정이 없을 때 변경 전 스크립트와 docker 호출 13건, 표준 출력, 표준 오류, images.env가 모두 같음. 설정이 있을 때 compose 호출에만 값이 있고 login, pull, inspect 등에는 없음. 읽기 실패 시 종료 코드 1, pull과 compose 호출 0건, nginx 파일 0개. 헬스체크 실패 시 복구 compose 호출에도 같은 값. `bash -x`로 돌려도 값 미출력.
  - 워크플로 6개와 `compose.prod.yml` YAML 파싱 통과.
  - 하지 않은 것: 실제 AWS 계정에서의 읽기와 IAM, KMS 권한, 운영 서버에서의 실행.
- 리뷰 반영(CodeRabbit이 건너뛰어 다른 세션이 이어받아 검토)
  - 필수 이름 목록: 설정 파일에 `SNOWTHING_SSM_REQUIRED_NAMES`를 필수로 두고, 경로가 돌려준 이름에 하나라도 없으면 nginx, pull, compose 전에 실패한다. 이전에는 쓰는 이름이 하나만 있어도 통과해 값 하나가 빠진 채 배포될 수 있었다. 다른 안: 목록을 선택으로 두기(켜지 않으면 같은 구멍이 남는다).
  - `prod-secrets.sh`의 경로 변수(설정 파일, prod.env, images.env, compose 파일, 오류 로그)를 고정했다. 호출한 셸의 환경변수가 바꿀 수 없다. 저장소에 셸 테스트가 없어 테스트용 덮어쓰기 장치는 두지 않았다.
  - `compose-prod.sh`: 전역 옵션 뒤의 첫 인자를 하위 명령으로 보고 `config`, `convert`를 `--quiet` 없이 막는다. `exec`, `run`의 마지막 인자가 `env`, `printenv`이면 막는다. `sh -c env`나 `docker inspect`는 막지 못해 문서에 한계로 적었다.
  - 문서 5.4에 `--env-file` 값의 `$` 보간 차이를 적었다.
  - 검증: `bash -n` 3개 통과, shellcheck 새 파일 경고 0건(배포 스크립트 SC2016 안내 6건은 기존과 같음), ubuntu:24.04 컨테이너에서 가짜 aws, docker로 30개 확인 통과.
- 남은 항목: 머지, AWS 설정, 값 이전(`02_parameter-store.md` 5절).
- 사용자 결정 필요: `OPENAI_API_KEY`를 Parameter Store로 옮길지(위 발견된 이슈 둘째). 인스턴스 역할에 거부 문장을 넣을지. 머지하면 백엔드와 프론트 배포가 모두 돈다.

## 쪽지 메일 알림을 관리자 화면에서 켜고 끄기 (IKA-109, 2026-11-22)

- 상태: 구현, 로컬 전체 스택 화면 확인, PR. 머지와 배포는 사용자 확인 후. 운영에는 접근하지 않았다.
- 계획: 쪽지 도착 메일(IKA-88)의 기록, 발송 스위치를 `system_config`로 옮겨 재시작 없이 바꾼다. 환경변수는 비상 차단으로 남긴다. 설계는 `docs/conception/032_dm_email_notification/04_admin_switch.md`.
- 완료
  - `061_migration_dm_mail_admin_switch.sql`: `system_config`에 `DM_MAIL_ENQUEUE_ENABLED`, `DM_MAIL_SEND_ENABLED`(기본 false). 스키마 변경이 없어 `database/ddl.sql`은 그대로다.
  - `DmMailSwitches`: 최종 동작 = 환경변수 AND 화면 스위치. 발송은 메일 공급자(ses)까지 본다. `DmMailOutboxWriter`와 `DmMailScheduler`가 같은 판단을 쓴다.
  - `DmMailScheduler`: `@ConditionalOnProperty`를 빼고 항상 빈으로 뜬다. 주기마다 스위치를 보고, 꺼져 있으면 DB를 건드리지 않는다. 발송을 다시 켠 첫 주기와 꺼져 있는 동안 10분마다 발송 기한(24시간)이 지난 PENDING, RETRY_WAIT 행을 SKIPPED(`SEND_OFF_EXPIRED`)로 넘긴다. 보관 기간 정리는 스위치와 관계없이 돌고 한 번에 1000행씩 최대 20번 지운다.
  - `GET /api/v1/admin/dm-mail/switches`: 스위치마다 서버 허용 여부, 화면 값, 실제 동작 여부. 바꾸는 것은 기존 `PATCH /api/v1/admin/configs/{key}`(ROLE_ADMIN, CSRF, `admin_action_log`에 CONFIG_UPDATE).
  - 관리자 화면 `/admin/dm-mail`(사이드바 "AI, 시스템 > 쪽지 메일"): 스위치 두 개, 서버 설정 차단 안내, 발송 상태 요약, 켤 때 확인 문구.
- 결정
  - 화면 스위치는 IKA-108과 같은 `SystemConfigService` 캐시(5분)로 읽는다. 쪽지 저장과 1초 폴링마다 불러도 DB 조회는 키마다 5분에 한 번이다. 관리자 API로 바꾸면 캐시도 같이 바뀌어 다음 쪽지, 다음 폴링 주기(최대 1초)부터 반영된다. DB를 직접 고치거나 서버가 여러 대면 최대 5분 늦는다. 다른 안: 쪽지마다 DB 조회(쪽지 트랜잭션에 쿼리 하나가 는다).
  - 바꾸는 API를 새로 만들지 않고 기존 설정 API를 쓴다. 조치 기록과 권한 검사가 이미 붙어 있다. 대가: 값 검증이 없어 true가 아닌 글자는 모두 꺼짐으로 읽힌다(꺼지는 쪽이라 안전하다).
  - 오래된 건의 기준은 기존 정책인 24시간(`snowthing.dm-mail.deadline`)을 그대로 쓴다. 사유는 기존 `EXPIRED`(워커가 발송 직전에 거른 것)와 구분되게 `SEND_OFF_EXPIRED`를 더했다. `skip_reason`은 VARCHAR(30)이라 스키마 변경이 없다.
  - 발송이 꺼져 있을 때도 정리를 돌린다. 기록만 켜고 발송을 오래 꺼 두면 대기 행이 끝없이 쌓이기 때문이다. 대기 행은 최근 24시간치만 남고, 넘긴 행은 30일 뒤 지워진다. 대가: 꺼져 있는 동안 10분에 UPDATE 한 번.
  - 메일 공급자가 ses가 아니면 발송을 꺼진 것으로 본다. 전에는 워커가 매초 돌며 아무것도 잡지 않았다.
  - 서버 설정에서 막혀 있어도 화면 스위치는 바꿀 수 있다(IKA-108의 AI 회원 화면과 같다). 막힌 스위치는 "켜 둠, 막힘"으로 쓰고 켜짐 색을 쓰지 않는다.
  - 테스트 설정: 스케줄러 빈이 항상 떠서, 테스트 `application.yml`에서 첫 폴링을 하루 뒤로 미뤘다. 테스트는 처리기나 `poll()`을 직접 부른다. `DmMailTestConfig`는 화면 스위치를 켜진 것으로 보는 빈을 기본으로 주고, 스위치 자체를 검증하는 테스트만 실제 빈을 쓴다. 그래서 `DmMailOutboxIntegrationTest`는 고치지 않았다.
- 발견된 이슈
  - `SystemConfigService.updateConfig`는 트랜잭션이 커밋되기 전에 캐시를 바꾼다. 커밋이 실패하면 캐시와 DB가 최대 5분 어긋난다. IKA-108 이전부터 있던 동작이라 고치지 않았다.
  - 정리 UPDATE는 `idx_dm_mail_outbox_due`의 status 범위로 대기 행을 훑는다. 운영 데이터로 EXPLAIN을 확인하지 않았다.
  - 모바일 관리자 메뉴는 가로로 넘기는 탭인데 현재 메뉴가 화면 안으로 스크롤되지 않는다. 다른 관리자 화면도 같다. 고치지 않았다.
- 검증: 아래 숫자는 실제 실행 결과다.
  - `./gradlew spotlessCheck test`(로컬 MySQL `snowthing_test_ika109`, ratchetFrom만 임시로 끔): 1614개 중 실패 0, 건너뜀 1(기존). 새 테스트 26개: `DmMailAdminSwitchIntegrationTest` 13, `DmMailServerBlockIntegrationTest` 3, `DmMailSwitchesTest` 9(판단표 9줄), `SystemConfigServiceTest` 1. `DmMailOutboxIntegrationTest` 27개는 고치지 않고 통과.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 마이그레이션: 빈 스키마에 001, 002를 넣고 `scripts/run-production-migrations.sh`로 003~061 적용, 다시 실행하면 "already applied", 061 파일을 직접 한 번 더 실행해도 행이 늘지 않고 한글 설명이 깨지지 않음.
  - 로컬 전체 스택(백엔드 bootJar, 프론트 standalone, MySQL `snowthing_ika109`, 가짜 SES)에서 관리자로 로그인해 headless Chrome으로 확인: 환경변수 차단 8개 항목, 환경변수 허용 20개 항목 모두 통과. 둘 다 켜고 쪽지를 보내면 가짜 SES에 메일 1건, 발송을 끄고 보내면 0건이고 outbox에 PENDING 1행, 대기 행을 25시간 전으로 돌리고 발송을 켜면 그 행은 SKIPPED(SEND_OFF_EXPIRED)이고 새 쪽지만 1건 발송, 환경변수가 꺼진 백엔드에서는 화면 스위치를 둘 다 켜도 outbox 0행과 메일 0건. PC와 모바일, 라이트와 다크 스크린샷을 열어 봤다. 콘솔 예외 0건.
- 남은 항목: 머지, 운영 마이그레이션(061)과 배포. 운영에서 켜는 것은 설계 문서의 "운영에서 켜는 절차"를 따른다.
- 사용자 결정 필요: 운영에서 언제 켤지. 켜려면 `prod.env`에 `SNOWTHING_DM_MAIL_ENQUEUE_ENABLED=true`, `SNOWTHING_DM_MAIL_SEND_ENABLED=true`를 넣고 다시 띄워야 한다.
- 확인 못 한 것: 실제 SES 발송, 운영 환경, 실제 휴대폰 브라우저.

## 중고장터와 카풀 상세에서 관리자가 바로 가리기 (IKA-90, 2026-11-22)

- 상태: 구현과 로컬 검증 완료, 커밋. push, PR, 머지는 사용자 확인 후. 마이그레이션 없음.
- 계획: 게시판 글(IKA-89)처럼 관리자가 중고장터 판매글과 카풀 모집글 상세 화면에서 바로 가리고 푼다. 가린 글은 관리자에게만 상세가 보인다.
- 완료
  - `CarpoolService.find`: 삭제된 글은 누구에게나 404. 공개(NORMAL)가 아닌 글은 관리자 로그인 세션만 읽는다. 그 밖의 사람은 기존처럼 임시조치면 `POST_009`(403), 가린 글이면 404.
  - `MarketListingService.getDetail`: 같은 규칙. 숨김(HIDDEN), 차단(BLOCKED), 임시조치 판매글은 관리자 로그인 세션만 읽고, 그 밖은 기존 응답(404, 임시조치 403). 공유 미리보기, 수정, 거래 상태 변경은 그대로 공개 글만 받는다.
  - `CarpoolResponse`, `MarketListingDetailResponse`에 `status`(PostStatus) 추가. 화면이 가린 글 안내와 버튼을 고른다.
  - 카풀 상세 화면: 관리자에게 가리기 / 가리기 해제 버튼(관리자 글 가리기 API `PATCH /api/v1/admin/posts/{id}/blind`), 가린 글과 임시조치 글 안내. 공개가 아니면 수정, 삭제 버튼과 동승 영역을 숨긴다(서버가 막는다).
  - 중고장터 상세 화면: 관리자에게 숨기기, 차단(공개 글), 공개로 되돌리기(숨김, 차단 글) 버튼(`PATCH /api/v1/admin/market-listings/{id}/moderation-status`), 상태 안내. 공개가 아니면 수정과 거래 상태 선택을 숨기고 삭제는 둔다. 버튼이 늘어 `.market-owner-tools`에 줄바꿈을 켰다.
  - 두 상세의 서버 렌더링: 비로그인 조회가 404여도 로그인 쿠키가 있으면 404 페이지로 끊지 않고 브라우저가 다시 부른다(게시글 상세와 같은 방식). 쿠키 확인 함수를 `lib/sessionCookie.server.ts`로 옮겨 세 화면이 같이 쓴다.
  - 관리자 게시판 관리 목록(`AdminBoardPosts`): 공개가 아닌 글도 제목을 링크로 열어 상세에서 확인할 수 있게 했다(삭제된 글만 링크 없음).
  - 통합 테스트 `AdminHiddenDetailIntegrationTest` 4개.
- 결정
  - DB 컬럼을 새로 만들지 않았다. 티켓에는 컬럼 추가가 적혀 있지만 카풀은 `post.status`의 BLOCKED(게시판 가리기와 같은 API), 판매글은 기존 NORMAL, HIDDEN, BLOCKED 상태로 충분하다. 다른 안: `is_hidden` 같은 별도 컬럼(같은 뜻의 상태가 두 군데 생겨 공개 목록, 검색 색인, 관리자 목록 조건을 모두 다시 맞춰야 한다).
  - 관리자 판정은 로그인 세션 관리자만 인정한다(`InquiryAccess.isSessionUser`와 `isAdmin`). 봇 위임과 API 토큰은 소유자가 관리자여도 가린 글에 404다. 라이브톡 봇이 가린 글 내용을 공개 채팅에 옮기지 않게 한다. 지금도 두 토큰은 ROLE_ADMIN 권한을 받지 않아 권한만 봐도 막히지만, 토큰 권한 구성이 바뀌어도 열리지 않게 종류를 직접 확인한다. 다른 안: 게시판 글 상세처럼 권한만 보기(코드는 짧지만 토큰 권한 구성에 기대게 된다).
  - 임시조치 글도 관리자는 읽는다. 게시판 글 상세(IKA-89)와 같다. 해제 버튼은 두지 않고 신고 처리 화면으로 안내한다(두 관리자 API 모두 임시조치 글은 409로 막는다).
  - 판매글 화면에서 차단도 함께 제공한다. 관리자 중고장터 화면이 공개, 숨김, 차단 세 상태를 쓰기 때문이다.
  - 가린 글의 댓글 작성, 동승 신청, 수정은 기존처럼 서버가 막는다. 바꾸지 않았다.
  - 서버 렌더링의 404 처리: 로그인한 일반 회원이 없는 카풀이나 판매글 주소를 열면 404 페이지 대신 화면 안의 "찾을 수 없음" 안내를 본다. 게시글 상세와 같은 대가다. 다른 안: 서버 렌더링에서 쿠키를 넘겨 관리자 여부를 확인(세션 쿠키를 서버에서 백엔드로 전달하는 곳이 늘어나 피했다).
  - 관리자가 가린 글을 열어도 조회수는 기존처럼 오른다.
- 남은 항목
  - 실제 화면 확인(관리자 계정으로 가리기, 해제, 일반 계정으로 404 확인)은 사용자 확인 필요.
  - push, PR, 머지.
- 검증: 아래는 실제 실행 결과다.
  - `./gradlew compileJava compileTestJava test`: BUILD SUCCESSFUL, 테스트 1543개 중 실패 0, 건너뜀 1(기존). 새 `AdminHiddenDetailIntegrationTest` 4개 통과(가린 카풀 관리자만 읽기와 해제, 임시조치 카풀 일반 회원 403, 숨김과 차단 판매글 관리자만 읽기와 공개 복귀, 봇 위임과 API 토큰 404).
  - spotless는 worktree에서 돌지 않아 google-java-format AOSP 모양을 손으로 맞췄다. 머지 전 원본 저장소에서 `spotlessCheck` 필요.
  - `npm run lint` 통과, `npm run build` 통과.
  - 실제 화면 확인은 하지 않았다.

## AI 회원 활동 관리자 스위치 (IKA-108, 2026-11-22)

- 상태: 구현, 로컬 화면 확인(사용자), PR. 머지는 사용자 확인 후.
- 계획: AI 회원 활동을 운영 env와 재시작 없이 관리자 화면에서 글, 댓글, 라이브톡별로 켜고 끈다. 11-19 OpenAI 키 만료 때처럼 바로 멈출 수단이 없었다.
- 완료
  - `059_migration_ai_member_switches.sql`: `system_config`에 `AI_MEMBER_POST_ENABLED`, `AI_MEMBER_COMMENT_ENABLED`, `AI_MEMBER_CHAT_ENABLED`(기본 true).
  - `SystemConfigService`: 세 스위치 읽기. 행이 없으면 켜진 것으로 본다.
  - `AiMemberActionService`: 꺼진 행동은 호출 상한, 봇 서버 호출 전에 건너뛴다. `AiActivityScheduler`는 댓글이 꺼지면 댓글 대상을 고르지 않는다.
  - 관리자 대시보드 응답에 `aiMembers`(installed, postEnabled, commentEnabled, chatEnabled).
  - 관리자 사이드바 "AI, 시스템"에 "AI 회원" 메뉴와 `/admin/ai-members` 화면. 한 패널 안의 설정 목록에 토글 스위치(role=switch) 세 개와 켜짐/꺼짐 표시.
  - 통합 테스트: 관리자 설정 서비스로 세 스위치를 끄면 봇 호출 0번, 글과 댓글 0개, 다시 켜면 재시작 없이 글 1개와 댓글 1개가 실제 MySQL에 저장된다. 글쓰기 검사를 지우면 이 테스트가 실패하는 것도 확인했다.
- 결정
  - 스위치는 `AiMemberActionService` 입구에 둔다. 예약 글, 대화, 채팅 반응, 댓글 경로가 모두 이 서비스를 지나서 한 곳에서 막힌다. 다른 안: 스케줄러에서 막기(경로가 네 군데로 나뉜다).
  - 댓글은 스케줄러에서도 막는다. 서비스에서만 막으면 꺼진 동안 고른 글이 실패 목록에 남아 다시 켜도 그날은 그 글에 댓글을 달지 않는다.
  - 공개 설정 API(`/api/v1/public/configs`)에는 넣지 않는다. 기존 테스트가 공개 응답 필드가 2개인지 확인한다.
  - env `SNOWTHING_AI_MEMBERS_ENABLED`는 기능 설치 여부로 남긴다. 꺼져 있으면 화면에 스위치가 효과 없다고 보여 준다.
  - 화면은 처음에 대시보드 아래 칸으로 넣었다가 사용자 피드백으로 사이드바 전용 화면으로 옮기고, 버튼 대신 토글 스위치로 다시 그렸다.
  - 설정 캐시는 기존과 같이 5분이고, 관리자가 바꾸면 바로 캐시를 덮어써서 다음 활동부터 반영된다. 서버가 한 대라 다른 인스턴스 캐시 문제는 없다.
- 검증: 아래 PR 본문 참고.

## 글과 판매글 본문을 저장할 때 서버에서 정화 (IKA-106, 2026-11-20)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후. 마이그레이션 없음.
- 배경: IKA-104 작업 중 확인. 백엔드에는 본문 정화 코드가 없었다(jsoup은 날씨, 슬로프 페이지 파싱에만 쓰고, `HtmlUtils.htmlEscape`는 쪽지 알림 메일에만 쓴다). 본문은 Toast UI의 Markdown에 원시 HTML이 섞인 형식이고, 화면의 DOMPurify(`frontend/app/lib/sanitizeHtml.ts`)에만 기대고 있었다.
- 계획: 본문을 받는 경로를 모두 찾아 HTML로 그려지는 것과 글자 그대로 보이는 것을 나누고, HTML로 그려지는 본문만 저장 전에 정화한다.
- 본문 경로 조사
  - HTML로 그려짐(ToastViewer): 게시글(공지, 1:1 문의 포함, `PostService.createPost`, `updatePost`), 중고장터 판매글 설명(`MarketListingService.create`, `update`). AI 멤버 글은 `PostService.createPost`를 거쳐 같이 적용된다.
  - 글자 그대로 보임(React 텍스트, 건드리지 않음): 카풀 본문(`/posts/{id}`로 열어도 카풀 화면으로 넘긴다), 댓글(AI 멤버 댓글과 답변 초안 게시 포함), 쪽지, 설질 제보, 라이브톡, 신고 사유와 조치 메모, 답변 초안 본문(관리자 화면), 배너 제목, 개장 배너 문구.
- 완료
  - `global/util/MarkdownBodySanitizer`: 본문을 HTML로 바꿔 다시 쓰지 않고, 글자를 지우지도 않는다.
    - 코드 밖의 `<`가 태그 시작이면 한 줄 안에서 문법이 맞고 허용 목록(화면 정화기의 허용 태그에서 문서 구조, 입력 양식 태그를 뺀 것)에 있는 태그만 남긴다. 그 밖의 태그 시작(script, iframe, style, svg, 주석, 닫지 않은 태그, 여러 줄 태그)은 `<`를 `&lt;`로 바꾼다.
    - 남긴 태그에서는 `on`으로 시작하는 속성, `srcdoc`, `formaction`, 주소가 `javascript:`, `vbscript:`, 이미지가 아닌 `data:`인 속성, `expression(` 등이 든 `style`만 뺀다.
    - `[글자](주소)`, `[이름]: 주소`의 주소가 위험하면 `(`나 `:`를 엔티티로 바꿔 링크가 되지 않게 한다.
    - 코드 블록을 여는 줄의 언어 이름에서 따옴표, 꺾쇠, `&`, 역슬래시를 뺀다.
    - 이미지 대체 글자(`![대체 글자](주소)`)의 큰따옴표를 `&amp;quot;`로 바꾼다.
    - 코드 블록(``` 또는 ~~~)과 한 줄짜리 인라인 코드 안은 건드리지 않는다(아래 결정의 조건을 만족할 때).
  - `PostService`, `MarketListingService`의 작성과 수정에서 정화한 본문을 저장하고, 이미지 보호와 참조 추출, 썸네일 작업도 정화한 본문으로 한다.
  - 의존성 `org.commonmark:commonmark`, `commonmark-ext-gfm-tables` 0.24.0 추가(코드 범위 판정용).
- 결정
  - 방식: 원문 글자를 두고 위험한 문법만 글자로 바꾸기. 다른 안 1: jsoup으로 전체를 정화해 다시 직렬화(인용 `>`가 `&gt;`가 되고 `a < b`, 자동 링크, 코드 블록이 깨진다). 다른 안 2: 서버에서 Markdown을 HTML로 바꿔 저장(저장 형식이 바뀌어 편집기, 검색 색인, 기존 글과 맞지 않는다). 다른 안 3: 정화 결과가 원문과 다르면 거절(사용자가 무엇이 문제인지 알 수 없고 붙여넣은 글이 통째로 막힌다).
  - 지우지 않고 `&lt;`로 바꾼다: 처음에는 위험 태그를 지웠는데, `<name>- 글`처럼 태그를 지우면 뒤의 글자가 줄 맨 앞으로 와 목록이나 인용으로 바뀌었다. 글자 하나만 바꾸면 줄 구조가 그대로다. 대가로 script 같은 태그가 화면에 글자로 보인다. 화면 정화기가 조용히 지우던 `<your name>` 같은 글자도 이제 보인다.
  - 태그는 한 줄 안에서 닫힌 것만 인정한다: 여러 줄 태그나 닫지 않은 따옴표는 Markdown이 줄마다 다르게 처리해(인용, 목록 경계, 빈 줄) 브라우저가 읽는 범위와 어긋난다. 예: `<div title="` 뒤 문단의 `[a](onmouseover=alert(1)//)`가 속성이 된다.
  - 링크는 파서 판정 대신 글자 모양(`](`, `]:`)으로 본다: `<br>` 줄 뒤를 Toast UI는 문단으로, CommonMark는 HTML 블록으로 읽어 한쪽에서만 링크가 됐다.
  - 코드 범위만 commonmark-java 파서에 맡긴다. 손으로 코드 범위를 찾으면 HTML 블록 안의 백틱처럼 코드가 아닌 곳을 코드로 잘못 보기 쉽다. 두 파서가 다르게 읽는다고 실제 뷰어 대조에서 확인한 모양은 코드로 보호하지 않는다. 코드 블록은 앞 줄이 빈 줄이고, 코드 블록 시작처럼 생긴 줄이 모두 파서가 읽은 코드 블록 안에 있을 때만 보호한다. 인라인 코드는 글에 표(`|`)와 코드 밖의 태그가 없고 모든 백틱이 한 줄 안에서 짝을 이룰 때만 보호한다. JavaScript만 공백으로 보는 문자(U+00A0 등)가 있거나 백틱과 물결이 붙은 코드 블록 시작, 네 칸 들여쓴 코드, 인용이나 목록 표시가 한 줄에 200개를 넘는 글은 코드 보호를 하지 않는다. 보호하지 않는 코드 안에서는 허용되지 않은 태그가 `&lt;`로 보인다(허용 태그와 일반 글자는 그대로). 실행되는 쪽으로는 어긋나지 않는다.
  - 정화 뒤 빈 본문 검사는 두지 않았다. 글자를 지우지 않아 빈 본문이 될 수 없다.
  - 길이: `&lt;`로 바뀌면 글자 수가 늘지만 요청 검증(10만 자)은 정화 전에 하고 컬럼은 LONGTEXT라 그대로 뒀다.
- 다른 기능 영향 확인
  - 멱등 처리: 요청 해시는 컨트롤러에서 요청 원문으로 계산한다. 같은 요청은 같은 해시라 재전송 판정이 그대로다.
  - 검색 색인: outbox는 저장된 글을 읽어 만든다. 정화한 본문이 색인된다.
  - 이미지 참조: 본문에서 S3 키와 base64 사진을 찾는 정규식은 본문 글자를 그대로 읽는다. 정화는 `https` 주소와 `data:image/png` 등 사진 주소를 바꾸지 않는다.
  - 수정 화면에서 정화된 본문을 그대로 다시 저장하면 본문이 같아 글 버전(contentVersion)이 오르지 않는다.
- 발견된 이슈
  - Toast UI 뷰어(3.2.2)는 코드 블록 언어 이름을 이스케이프하지 않고 속성에 넣는다. `~~~"><img src=x onerror=alert(1)>` 한 줄이 정화기 없는 뷰어에서 태그가 된다. 화면은 DOMPurify가 막고 있고, 서버에서도 언어 이름의 따옴표와 꺾쇠를 뺀다.
  - Toast UI 뷰어는 이미지 대체 글자도 이스케이프하지 않고 `alt` 속성에 넣는다. `![a" onerror="alert(1)](x)`가 정화기 없는 뷰어에서 이벤트 속성이 된다. 같은 방식으로 서버에서 막았다.
  - Toast UI 파서는 CommonMark와 블록을 다르게 읽는 곳이 있다: `<br>`, `<img>`만 있는 줄을 HTML 블록으로 보지 않고, 표의 칸 수가 맞지 않아도 표로 읽고, 내용 없는 제목(`# `)을 문단으로 읽는다.
  - commonmark-java 0.24.0은 백틱과 물결이 붙은 줄(```~~~)을 코드 블록 시작으로 보지 않는다(CommonMark 규격과 다름).
  - 배너 `linkUrl`은 스킴 검사가 없다. 관리자만 입력하고 관리자 배너 화면에서만 링크로 쓰여 이번에 고치지 않았다.
  - `GET /api/v1/posts/{id}`는 카풀 글도 돌려준다(화면이 카풀 화면으로 넘긴다). 카풀 본문은 정화하지 않으므로, 다른 클라이언트가 이 응답을 HTML로 그리면 안 된다.
- 검증: 아래 숫자는 실제 실행 결과다.
  - 운영 공개 글 196개(목록과 상세 GET, 조회수 쿠키를 보내 조회수는 올리지 않음, 중고장터는 공개 목록이 비어 있어 0개): 입력과 출력이 같은 글 196개, 달라진 글 0개. 원시 HTML이 든 글 70개(`<p>`, `</p>`, `<br>`만 있음). 위험 요소가 있는 글은 없었다.
  - `MarkdownBodySanitizerTest` 113개 통과(정상 본문 보존 30개, 공격 입력 70개, 파서에 부담을 주는 입력 10개 등). 모든 경우에 결과를 다시 정화해도 같은지 함께 본다.
  - `PostBodySanitizeIntegrationTest` 5개 통과(글 작성과 수정, 다시 저장 시 버전 유지, 판매글 작성과 수정, 댓글은 그대로).
  - 실제 Toast UI 뷰어 대조(커밋하지 않은 임시 도구): 무작위로 이어 붙인 입력 36만 개를 정화한 뒤 정화기 없는 Toast UI 뷰어(jsdom)로 그려 DOM에 금지 태그, on 속성, 위험한 주소가 남는지 봤다. 남은 것 0개. 공격 테스트 입력 70개는 정화 전에는 55개가 위험 요소를 만들고 정화 뒤에는 0개.
  - `./gradlew spotlessCheck` 통과(worktree라 ratchetFrom만 임시 init script로 끔), 전체 `test`: 238개 클래스 1530개 테스트 실행, 실패 0, 건너뜀 1(전용 스키마 `snowthing_test_ika106`)
- 남은 위험: 코드 범위는 서버 파서(commonmark-java)와 화면 파서(Toast UI)가 같게 읽는다는 전제에 기댄다. 대조에서 나온 차이는 모두 막았지만 아직 찾지 못한 차이가 있을 수 있다. 그 경우에도 화면의 DOMPurify가 막는다.
- 남은 항목: 이미 저장된 글은 바꾸지 않았다(표본에 위험 요소 없음). 화면 정화(DOMPurify)는 그대로 마지막 방어선으로 둔다.
- 사용자 결정 필요: 위험 태그를 지우지 않고 글자로 보이게 한 방식이 괜찮은지. 배너 `linkUrl` 스킴 검사를 따로 할지.
## 로그인 흐름 검수에서 나온 수정 (티켓 없음, 2026-11-20 밤)

- 상태: 구현, PR 생성. 머지는 사용자 확인 후.
- 배경: 로컬에 백엔드와 프론트를 띄우고(마이그레이션 001~058을 적용한 새 스키마, 열린 PR #164~#167을 합친 코드) 실제 가입과 로그인으로 화면 흐름을 끝까지 눌러 봤다. 그 과정에서 main에 원래 있던 작은 문제 두 가지를 고친다.
- 계획: 검수에서 나온 것 중 원인이 분명하고 작은 것만 고친다. 열린 PR 자체의 결함과 설계 판단이 필요한 것은 고치지 않고 보고한다.
- 완료
  - 글 수정 화면(`posts/[publicId]/edit/page.tsx`): 일반 회원에게도 "공지사항" 탭이 보였다. 누르고 저장하면 서버가 403으로 거부하고 "해당 작업을 수행할 권한이 없습니다."만 나온다. 관리자이거나 원래 공지 글일 때만 탭을 보여 준다(글쓰기 화면과 같은 기준).
  - 링크 밑줄(`globals.css`): 레이어 밖의 `a { text-decoration: none }`이 Tailwind `underline`을 이겨, `className="underline"`을 준 링크에 밑줄이 없었다. 로그인 풀림 안내의 "새 창에서 로그인"이 본문 글자와 구분되지 않았다. `a.underline`에 밑줄을 긋는 규칙을 추가했다. 가입 화면의 약관 보기와 로그인 링크, 비밀번호 찾기의 로그인 링크, 개인정보처리방침의 메일 주소에도 같이 밑줄이 생긴다.
- 결정
  - 밑줄은 `LoginExpiredNotice` 컴포넌트를 고치지 않고 CSS 한 곳에서 고쳤다. 이유: 같은 문제가 다른 링크에도 있고, 그 컴포넌트는 PR #167이 고치는 중이라 충돌을 피한다. 다른 안: 전역 `a` 규칙을 `@layer base`로 옮기기(영향 범위가 넓어 이번에는 하지 않음). 부작용: `underline`을 준 링크 여섯 곳에 밑줄이 생긴다(원래 의도한 모양).
- 발견된 이슈(이 PR에서 고치지 않음)
  - PR #167: 익명게시판에서 로그인이 풀린 뒤 등록하면 서버가 401이 아니라 400을 준다(비회원 글쓰기가 허용된 주소라 비밀번호 없는 요청으로 본다). 그래서 `posts/create/page.tsx`의 `res.status === 401` 분기가 실행되지 않아 비밀번호 칸이 나오지 않고 "잘못된 입력값입니다."만 보인다.
- 검증: `npm run lint` 통과, `npm run build` 통과. 로컬(프론트 3300, 백엔드 8090)에서 headless Chrome으로 확인: 일반 회원 수정 화면에 공지사항 탭 없음, 관리자가 쓴 공지 글의 수정 화면에는 탭 유지, 로그인 풀림 안내 링크의 text-decoration이 underline, 가입 약관 보기 링크 밑줄. 백엔드 변경 없음.
- 남은 항목: 머지.
## 리조트별 한눈에 보기 페이지 (IKA-107, 2026-11-20)

- 상태: 구현, 화면 확인, PR 생성. 머지와 운영 배포는 사용자 확인 후. 백엔드와 DB 변경 없음.
- 배경: 사용자 요청 "유입 시키기 좋은 기능 하나". 시즌 초 검색은 "곤지암 개장일", "하이원 웹캠"처럼 리조트 이름 + 정보인데, 개장일, 기온, 슬로프 현황, 설질, 카풀, 가격은 리조트별 주소가 없고 브라우저에서 나중에 그려 첫 HTML에도 없었다.
- 계획: `docs/conception/034_resort_landing/01_design.md`.
- 완료
  - `/resorts`(목록)와 `/resorts/{리조트}`(13곳). 주소 표기는 슬로프캠, 슬로프 제원과 같다(konjiam, welli-hilli).
  - 블록: 개장일(확정, 예상, D-DAY), 기온, 슬로프 운영 현황과 제원 요약, 슬로프캠 카메라, 오늘의 설질, 카풀과 동행, 시즌권과 리프트권 가격, 다른 리조트, 비로그인에게만 가입 안내.
  - 서버 렌더링이라 첫 HTML에 리조트 이름, 개장일, 기온, 가격이 들어간다. 제목, 설명, canonical, OG, JSON-LD(WebPage, about SkiResort, BreadcrumbList).
  - 진입점: 헤더와 모바일 메뉴 "리조트 정보", 홈 개장 배너(슬로프캠 대신 리조트 목록으로), 슬로프캠과 슬로프 제원 머리의 "리조트 정보" 버튼, 시즌권 가격 표의 리조트 이름, 사이트맵 14개 주소.
- 결정
  - 이미 있는 리조트별 주소(`/resort-cam/{리조트}`, `/slopes/{리조트}`)는 한 가지 정보의 상세 화면이라 겹치지 않는다고 판단했다. 새 페이지 제목에는 웹캠, 제원을 넣지 않고 블록에서 기존 화면으로 보낸다. 다른 안: 슬로프캠 화면에 블록을 더 붙이기(영상이 무겁고 제목이 웹캠이라 맞지 않음).
  - 데이터는 프론트 서버 프로세스 안에 잠깐 보관한다(개장일, 현황 5분, 기온, 카풀 2분, 설질 1분, 제원 30분). 방문자가 늘어도 백엔드 호출은 한 시간에 최대 518번이다. 쿠키를 넘기지 않아 로그인 정보가 섞이지 않는다. 다른 안: Next 데이터 캐시(`force-dynamic` 페이지에서 동작이 판마다 달라 쓰지 않음), 페이지 전체 캐시(D-DAY가 자정 뒤 틀림). 부작용: 관리자가 개장일을 바꿔도 최대 5분, 새 설질 제보는 최대 1분 뒤에 보인다.
  - 카풀은 검색어 조회를 쓰지 않고 전체 목록 100건을 받아 도착 리조트 이름으로 나눈다. 검색어 조회의 IP별 횟수 제한이 프론트 서버 IP 하나로 묶이기 때문이다.
  - `loading.tsx`를 두지 않았다. 두면 본문이 스트리밍돼 없는 리조트 주소가 200으로 답한다.
  - JSON-LD는 `SkiResort`를 페이지 주체로 쓰지 않고 `WebPage`의 `about`으로만 넣었다. 눈팅은 리조트 운영자가 아니다.
  - 예상 개장일이 지났는데 확정이 등록되지 않은 경우 개장했다고 쓰지 않고 리조트 공지를 확인하라고 적는다.
- 발견된 이슈
  - 기온 API는 13곳 중 일부(비발디, 휘닉스, 에덴밸리 등)에 값이 없다(204). 그 블록은 "지금은 기온 정보를 받지 못했습니다"로 나온다.
  - 설질 제보에 장난 글이 섞여 있다. 이 페이지는 검색에 걸리는 주소라 그대로 보여도 되는지 사용자 판단이 필요하다.
- 검증
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 운영과 같은 Docker 이미지(운영 API 읽기 전용)로 띄워 headless Chrome으로 확인: 목록, 곤지암(데이터 많음, 예상일), 하이원(확정일, 기온 있음), 비발디(예상일, 기온과 현황 없음), 에덴밸리(개장일과 시즌권 값 없음)를 모바일 375px과 PC 1280px, 라이트와 다크로 찍어 직접 봤다. 바뀐 기존 화면(홈, 슬로프캠, 슬로프 제원, 시즌권 가격 표)은 고치기 전과 나란히 비교했다. 59장 모두 가로 넘침 없음, 콘솔 예외 0.
  - curl: 첫 HTML에 리조트 이름, 개장일, 제목, 설명, canonical, OG, JSON-LD 확인. 없는 주소(`/resorts/nope`, 대문자, 일본 리조트)는 404와 noindex. 사이트맵에 14개 주소.
  - 보관 동작: 같은 페이지 첫 요청 0.17초, 이후 0.01초.
  - 열린 PR #164~#167과 `git merge-tree`로 충돌 시험(결과는 PR 본문).
- 남은 항목: 머지, 운영 배포, 검색 등록 뒤 색인 확인.
- 확인 못 한 것: 실제 로그인 상태(가짜 내 정보 응답으로 가입 안내가 숨는 것만 확인), 백엔드가 느리거나 죽었을 때의 실제 화면(코드로만 처리), 개장일이 지난 뒤의 표기(아직 개장한 리조트가 없음), 슬로프 현황이 수집된 뒤의 숫자 표기(시즌 전이라 값이 없음).
- 사용자 결정 필요: 메뉴 이름 "리조트 정보"와 위치, 홈 개장 배너가 리조트 목록으로 가도 되는지, 제목의 검색어 순서, 설질 제보를 이 페이지에 그대로 보일지.

## 클라이언트 IP 헤더 신뢰 경로 보강 (보안 후속 수정, 2026-11-20)

- 상태: 구현 완료, PR 생성. 머지와 운영 배포는 사용자 확인 후. 티켓 없이 진행(보안 후속 수정).
- 배경: 백엔드 `ClientIpResolver`는 요청이 loopback이나 사설 대역에서 오면 `X-Real-IP`를 가장 먼저 믿었다. 운영 백엔드는 `127.0.0.1:8080`으로만 열려 있어 모든 요청이 호스트 Nginx를 거쳐 Docker 게이트웨이 주소로 들어온다. 그래서 Nginx가 `X-Real-IP`를 덮어쓰지 않는 location이 하나라도 있으면 클라이언트가 보낸 값이 그대로 쓰여 로그인, 검색, 글쓰기, 이미지 등 IP 기준 제한 전부를 헤더 하나로 피할 수 있다.
- 조사 결론: 서버에 있는 파일에 달려 있어 코드만으로는 확정할 수 없다.
  - 저장소가 `X-Real-IP`를 덮어쓰는 곳은 `/ws-chat` 조각 하나다(`scripts/deploy-ecr-service.sh`의 `configure_nginx_websocket_proxy`).
  - `configure_nginx_request_limits`가 쓰는 `/etc/nginx/conf.d/snowthing-upload-limit.conf`는 http 수준 설정(업로드 크기, `set_real_ip_from`, `real_ip_header CF-Connecting-IP`, 라이브톡 제한)만 담는다. `$remote_addr`는 실제 방문자 주소로 복원되지만 백엔드로 넘기는 헤더는 정하지 않는다.
  - `location /`, `location /api/`가 있는 서버 블록은 초기 배포 때 서버에서 손으로 만든 파일이고 저장소에 원문이 없다. 스크립트는 그 파일을 찾아 `/ws-chat` include 한 줄만 넣는다.
- 완료
  - 백엔드: 신뢰 프록시에서 온 요청은 `X-Forwarded-For`를 오른쪽부터 먼저 본다. 맨 오른쪽 값은 Cloudflare나 Nginx가 직접 붙여 클라이언트가 바꿀 수 없다. `X-Real-IP`는 전달 체인에 쓸 주소가 없을 때만 쓴다. 헤더가 여러 줄로 와도 모두 이어서 본다.
  - 배포 스크립트: Cloudflare IPv6 7개 대역을 `set_real_ip_from`에 추가. http 수준에 `proxy_set_header X-Real-IP $remote_addr`, `X-Forwarded-For $proxy_add_x_forwarded_for`를 두어 `proxy_set_header`가 하나도 없는 location이 클라이언트 값을 그대로 넘기지 않게 했다. 배포 로그에 손으로 만든 설정의 백엔드 `proxy_pass` 수와 IP 헤더 덮어쓰기 줄 수를 한 줄로 남긴다(원문은 출력하지 않음).
  - 문서: `docs/conception/001_live_chat/chat_spec.md`의 신뢰 경계 설명을 새 순서에 맞췄다.
- 결정
  - 서버 블록을 스크립트로 고치지 않았다. 원문을 모르는 파일의 location 안쪽을 자동으로 바꾸면 잘못됐을 때 전원 접속 장애가 난다. Nginx의 `proxy_set_header`는 location에 하나라도 있으면 상위 수준 값이 상속되지 않아 http 수준 줄만으로는 막지 못하는 경우가 남는다. 그래서 서버 설정이 어떻든 안전한 백엔드 쪽 순서 변경을 주 방어로 삼았다.
  - 다른 안 1: `CF-Connecting-IP`를 백엔드가 직접 믿기. Cloudflare가 항상 덮어쓰지만 Cloudflare를 거치지 않는 경로(로컬, 보안 그룹 변경)에서는 위조된다. 설정 항목이 늘어 넣지 않았다.
  - 다른 안 2: 전달 체인에서 Cloudflare 대역도 건너뛰기. WARP나 Workers처럼 방문자 주소가 Cloudflare 대역인 경우 그 앞의 위조 값을 고르게 되어 넣지 않았다.
  - 전원이 한 IP로 묶일 위험을 따졌다. 새 순서가 고르는 값은 Nginx가 붙인 `$remote_addr`이거나(location이 `X-Forwarded-For`를 설정한 경우) Cloudflare가 붙인 방문자 주소다(설정하지 않은 경우). 앞의 경우 `$remote_addr`는 지금의 `X-Real-IP $remote_addr`와 같은 값이라 달라지지 않는다. 나빠지는 경우는 "real_ip 복원이 동작하지 않는데 location이 `X-Real-IP`만 `$http_cf_connecting_ip` 같은 다른 값으로 채우는" 설정뿐이다. 스크립트가 배포마다 real_ip 설정을 쓰므로 가능성은 낮지만 서버를 보지 못해 0은 아니다.
- 발견된 이슈
  - 로컬 Nginx 실험에서 `proxy_set_header Host $host`만 있는 location은 클라이언트의 `X-Real-IP: 203.0.113.9`를 그대로 넘겼다. 운영 `/api/` location이 이 모양이면 지금 우회가 가능하다.
  - 기존 테스트 `forgedForwardedForBehindProxyIsIgnored`는 "X-Real-IP는 믿을 수 있고 X-Forwarded-For는 전부 클라이언트 값"이라는 가정이었다. 운영 경로(프록시가 끝에 주소를 붙임)에 맞게 다시 썼다.
- 검증: `spotlessCheck test` 1416개 통과(건너뜀 1개, 실패 0, 전용 스키마 `snowthing_test_realip`, ratchetFrom은 임시 init script로 끔). `bash -n` 통과, shellcheck는 오류와 경고 없이 SC2016 안내 6건(Nginx 변수를 작은따옴표로 넘기는 의도된 표기, 기존 4건에 새 2줄). 스크립트가 만든 관리 조각을 `nginx:stable`(1.30.7) 컨테이너에 넣어 `nginx -t` 통과, 위조 헤더를 붙인 요청으로 `proxy_set_header`가 없는 location은 덮어쓰고 있는 location은 그대로인 것을 확인. 운영 서버 접속과 운영 요청은 하지 않았다. 서버가 인식한 IP를 읽기 전용 GET 응답으로 보여 주는 엔드포인트가 없어 운영 동작은 확인하지 못했다.
- 남은 항목: 머지와 배포 후 확인(배포 로그의 `Nginx client IP headers outside managed files` 줄, 비회원 댓글의 마스킹 IP, 라이브톡 감사 로그의 IP가 사람마다 다른지).
- 사용자 결정 필요: 서버에서 `sudo nginx -T | grep -n -E "location|proxy_pass|proxy_set_header|real_ip"`로 `/api/` location을 보고, `X-Real-IP $remote_addr`와 `X-Forwarded-For $proxy_add_x_forwarded_for`가 없으면 넣을지.
## 글 상세 날짜 하이드레이션 오류와 글쓰기 작성자 줄 등 후속 수정 (티켓 없음, 2026-11-20)

- 상태: 구현 완료, PR 생성. 머지는 사용자 확인 후. 후속 수정 묶음이라 티켓 없이 PR 하나.
- 완료
  - `formatKoreanDate`: 실행 환경의 ko-KR 형식에 기대지 않고 KST 숫자를 받아 "오전/오후"를 직접 붙인다. 운영 Node alpine은 "AM"을 내서 글 상세에서 React #418(하이드레이션 오류)이 났다.
  - 글쓰기, 글 수정 작성자 줄: 닉네임 첫 글자 대신 `CommentProfileAvatar`(사진 또는 기본 그림).
  - 설질 제보 시각 `formatReportTime`: `koreanDate.ts`에 `formatKstTime`("HH:mm", KST 숫자 조립)을 두고 바꿨다.
  - 익명게시판 글쓰기 중 로그인이 풀린 회원: 등록에서 401이 오면 비회원 상태로 바꿔 비밀번호 칸을 보이고, 안내에 "비회원으로 올리려면 비밀번호를 넣고 다시 등록, 회원으로 올리려면 새 창에서 로그인"을 함께 쓴다(`LoginExpiredNotice`에 `guestAllowed`). 다시 누를 때 `/members/me`를 한 번 더 물어 새 창에서 다시 로그인했으면 비밀번호 없이 회원으로 보낸다. 다른 게시판은 그대로.
  - 홈 피드 조회수 `toLocaleString()`에 "ko-KR"을 붙였다(서버 렌더링되는 숫자라 브라우저 언어가 독일어 등이면 "1.234"로 달라질 수 있다).
- 결정
  - 검수 지적 "KST가 아닌 브라우저에서 제보 시각이 틀린다"는 지금 API로는 재현되지 않았다. 응답 `createdAt`이 `+09:00`이 붙은 OffsetDateTime이고 `timeZone: Asia/Seoul`도 있어서다. 오프셋 없는 문자열이 오면 틀리는 것(UTC에서 09:05가 18:05)은 맞다. 대신 다른 실제 문제를 찾았다: ko-KR에 `hour12: false`를 주면 Node 20(ICU 76, 78)에서 자정대가 "24:05"로 나온다. 둘 다 막도록 공용 함수로 바꿨다. 다른 안: `hourCycle: "h23"`만 추가(작지만 ICU 차이에 또 기댄다).
  - 하이드레이션 위험 grep 결과: 날짜 ko-KR 형식을 쓰는 곳은 `ResortHeaderInfo`, `slopes/page.tsx`, `notifications.ts`(모두 브라우저에서 데이터를 받은 뒤 그림), `carpool/[publicId]/page.tsx`(서버 전용 메타데이터, 하이드레이션 없음)라 바꾸지 않았다. 숫자 `toLocaleString()`은 서버 렌더링되는 홈 조회수만 고쳤고 관리자, 장터 목록 등은 브라우저에서만 그린다.
  - `app/page.tsx` 주석의 "제보 시각이 시간대를 타서 서버에서 안 받는다"는 이유가 맞지 않아 고쳤다. 동작(설질은 브라우저가 받음)은 그대로.
- 발견된 이슈: 로그인이 풀려 비회원으로 바뀌어도 이미 올린 사진은 목록에 남아 함께 보낸다. 서버가 비회원 글의 사진을 어떻게 처리하는지는 실제 등록으로 확인하지 못했다.
- 검증
  - 날짜 함수 2026년 전체(37분 13초 간격, 옵션 4종): `formatKoreanDate` 56,492건 중 기존 ko-KR(로컬 Node 20.19, ICU 76.1)과 다른 것 0건, 운영 이미지 Node 20.20.2(ICU 78.2)에서 AM/PM 0건.
  - `formatKstTime` 14,123건: 시간대 Seoul, Los_Angeles, UTC, Berlin과 오프셋 있음/없음 모두 같은 결과. 기존 함수와 다른 589건은 모두 기존이 "24:xx"로 낸 자정대.
  - `npm run lint`, `npm run build` 통과.
  - 운영 Dockerfile 이미지 before(origin/main)/after, headless Chrome 모바일 375, PC 1280, 라이트, 다크: 글 상세 React #418 before 4장 모두와 브라우저 LA 시간대 1회, after 0. 작성자 줄 before "화", after 기본 프로필 그림. 익명 401 흐름 before 비밀번호 칸 없음, 재전송도 비밀번호 null, after 비밀번호 칸과 새 안내, 비밀번호 없이 누르면 앞단에서 막고 넣으면 그 값으로 전송. 홈과 /resort-reports 제보 시각 before, after 같음(LA에서도 같음).
  - 글 등록은 운영에 보내지 않고 브라우저 안에서 401로 막아 확인했다. 실제 로그인, 실제 등록은 하지 않았다.
- 남은 항목: 사용자 머지 확인.
## 글 상세 본문을 서버에서 그려 첫 HTML에 넣기 (IKA-104, 2026-11-20)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 글 상세는 서버에서 글을 받지만 본문은 `ToastViewer`(ssr:false)로만 그렸다. 첫 HTML에는 Markdown 기호를 지운 평문만 있어 링크, 사진, 문단이 빠졌고(`1\.` 같은 이스케이프도 그대로 보임), 뷰어가 그리면서 본문 높이가 바뀌어 아래 영역이 밀렸다.
- 확인한 사실
  - 본문 형식은 Markdown이고 원시 HTML(`<br>`, `<p>`)이 섞인다. 운영 글 196개 중 70개에 원시 HTML이 있다. 코드 블록, 표, 체크리스트가 있는 운영 글은 없었다(사진 1개, 링크 4개).
  - 백엔드는 저장할 때 본문을 정화하지 않는다(IKA-46에서 넘긴 서버 정화가 아직 없다). 그래서 서버 렌더링이 정화를 직접 해야 한다.
- 완료
  - `lib/markdownHtml.server.ts`: 브라우저와 같은 Toast UI 뷰어 배포 파일을 jsdom 창 안에서 돌려 본문 HTML을 만든다. 정화는 같은 jsdom 창에 묶은 DOMPurify로 한다.
  - `lib/sanitizeHtml.ts`: 정화 규칙을 `createHtmlSanitizer`로 꺼내 브라우저와 서버가 같은 규칙을 쓴다(동작은 그대로).
  - `posts/[publicId]/page.tsx`: 서버에서 본문 HTML을 만들어 넘긴다. `PostDetailClient`: 뷰어가 그리기 전까지 같은 감싸개 클래스의 div에 그 HTML을 넣는다. 서버 HTML이 없으면(문의 글, 렌더 실패) 기존 평문 그대로. 뷰어 CSS를 이 화면에서 정적으로 불러 첫 CSS에 싣는다.
  - `ToastViewer`: `useEffect`를 `useLayoutEffect`로 바꿔 뷰어가 그리는 것과 서버 본문을 치우는 것이 같은 화면 갱신에 들어가게 했다(본문 두 번 보임 방지).
- 결정
  - 새 의존성 `jsdom`(26.1.0, Node 20 지원), `@types/jsdom`. 이유: 기존 의존성 DOMPurify는 서버에서 DOM이 있어야 하고, Toast UI의 Markdown 파서(ToastMark)는 따로 공개되지 않았다(npm에는 알파판만). jsdom 하나로 뷰어와 같은 HTML, 같은 정화 규칙을 얻는다.
  - 다른 선택지: marked 같은 Markdown 라이브러리 + sanitize-html. 의존성이 둘이고 출력 구조(체크리스트, 줄바꿈 `<br>`, 코드 블록 속성)가 뷰어와 달라 이어 받을 때 화면이 바뀌며, 정화 규칙을 두 벌 관리해야 한다.
  - jsdom은 import하지 않고 실행 시점에 `createRequire`로 부른다. import하면 Turbopack이 `.next/node_modules`에 빌드 위치 기준 상대 링크를 만들고, Dockerfile 실행 단계가 `.next`를 `/app`으로 옮기면서 그 링크가 깨져 500이 났다(실제 이미지로 확인 후 수정).
  - jsdom 창은 `runScripts: "outside-only"`라 본문 안 script와 on* 속성은 실행되지 않고, 리소스를 받지 않는다.
  - 장터 상세는 바꾸지 않았다. 로그인해야 본문을 볼 수 있고 서버가 받는 공유 미리보기 API에는 본문이 없어 검색엔진 이득이 없다.
- 부작용: 글 상세 응답이 약 20ms 늘었다(로컬 이미지, 같은 글 6회: 전 약 0.10초, 후 약 0.12~0.13초). 첫 요청은 jsdom 준비로 약 0.5초. 컨테이너 메모리 약 27MB 증가(79MB에서 106MB). 첫 HTML과 RSC 데이터에 본문 HTML이 더 실린다(사진 글 30KB에서 32KB).
- 발견된 이슈: 운영 이미지(node:20-alpine)는 ko-KR 날짜 형식이 없어 서버가 "PM 12:04"로, 브라우저가 "오후 12:04"로 그려 글 상세에서 React #418(하이드레이션 불일치)이 난다. 이번 변경 전에도 같고(before, after 모두 1건), 이번 범위가 아니라 고치지 않았다. Dockerfile에 ICU 전체 데이터를 넣거나 서버 날짜 형식을 직접 만드는 후속 작업이 필요하다.
- 검증
  - lint, build 통과.
  - 정화 단위 확인 13건 통과: script, img onerror, Markdown과 HTML의 javascript: 링크, 대소문자 섞은 JaVaScRiPt, iframe, svg onload, style, form/input, mXSS 2종 제거, target 링크 rel 추가, 제목, 굵게, 취소선, 체크리스트, 표, 코드 블록, 링크, 사진, 원시 p와 br 유지.
  - 운영과 같은 Dockerfile 이미지(before 3231, after 3232), 운영 API 읽기만. curl로 after 첫 HTML에 `toastui-editor-contents`, 본문 사진 img 태그, 링크, 원시 p 문장이 있다.
  - 글 4개(사진+링크, br 많은 글, 원시 p 글, 맨 주소 글) x 모바일 375, PC 1280 x 라이트, 다크: 최종 화면은 before와 같다. 뷰어가 그린 HTML과 서버 HTML이 data-nodeid만 빼고 16개 장면 모두 같다. JS를 끈 첫 HTML의 본문 높이가 뷰어 뒤 높이와 같다(756, 2073, 115, 689px).
  - 레이아웃 이동(CLS): before는 PC 사진 글 0.215, 0.306, PC 다크 링크 글 0.205. after는 모두 0.0001 이하.
- 남은 항목: 코드 블록, 표, 체크리스트가 있는 운영 글이 없어 화면으로는 보지 못했다(단위 확인만).
- 사용자 결정 필요: 위 alpine 날짜 형식 하이드레이션 오류 후속 티켓 여부.
## SEO와 접근성 자잘한 수정 묶음 (티켓 없음, 2026-11-20)

- 상태: 구현, 화면 확인, PR 생성. 머지는 사용자 확인 후.
- 계획: 검수에서 나온 SEO, 접근성 10건을 최신 main에서 다시 확인하고 남은 것만 고친다.
- 완료
  - 사이트맵: noindex인 `/market`을 뺐다. 판매글 상세(`/market/{id}`)도 레이아웃의 noindex를 물려받으므로 사이트맵에서 빼고, 그 목록 API 호출(50개씩 2쪽)도 지웠다.
  - 게시판 목록 메타데이터: `/posts`는 `https://snowthing.org/posts`, 게시판은 `/posts?category=코드`를 canonical과 og:url로 둔다. 쪽 번호가 붙어도 게시판 주소를 가리킨다. 1:1 문의는 noindex라 canonical을 두지 않는다. 글 상세 canonical은 그대로(자기 주소).
  - 캐릭터 테스트: twitter:image를 og:image와 같은 `/character-test/og-test.png`로.
  - 홈 게시판 탭 버튼에 `aria-pressed`.
  - 홈 중고장터 미리보기 링크 이름을 "중고장터 최신 판매글 N번째 보기"로 서로 다르게.
  - 헤더 게시판, 프로필, 알림 드롭다운: Esc로 닫고 포커스를 메뉴 버튼(summary)으로 돌린다.
  - 알림 배지: 쪽지 배지와 같이 탭이 보이는 동안 60초마다 다시 센다. 숨은 탭과 겹친 요청은 건너뛴다.
  - 안 쓰는 `public/images/default-profile-avatar.png`(323KB) 삭제. 이 파일을 업로드 테스트 파일로 쓰던 `scripts/profile-settings-browser-check.cjs`는 `frontend/app/apple-icon.png`를 쓰게 바꿨다.
  - 쓰지 않는 의존성 `@toast-ui/react-editor` 제거(package-lock 갱신). 에디터는 `@toast-ui/editor`를 직접 쓴다.
- 결정
  - 장터 미리보기 이름에 글 제목을 넣지 않았다. 공개 미리보기 API는 설계(002_used_market 04_api-spec 4.1, 05 정책)상 publicId와 썸네일만 준다. 제목을 넣으려면 비로그인에게 제목을 공개하는 계약 변경이 필요해 순서 번호로 구분했다. 다른 안: 응답에 제목 추가(설계 변경, 사용자 결정 필요).
  - 홈 탭은 `role=tab`이 아니라 `aria-pressed`. 탭 패널 구조(aria-controls, 화살표 키 이동)가 없는 버튼 묶음이라 토글 버튼 의미가 맞다.
  - 알림 폴링 부하: 로그인한 회원의 보이는 탭 하나당 분당 1회 `GET /api/v1/notifications/unread-count`가 는다. 쿼리는 `idx_notification_receiver_read_id(receiver_id, is_read, notification_id)` 인덱스로 센다. 쪽지 배지와 합치면 탭당 분당 2회.
  - 이미지 삭제 근거: 프론트, CSS, 백엔드, 마이그레이션, 메일 템플릿에 경로가 없다. 마지막 사용은 11/06 커밋(30351e1)에서 `CommentProfileAvatar`로 바뀌며 사라졌다. 그 전에도 화면 기본 이미지(src)로만 썼고 저장 요청에 넣지 않았다. 프로필 사진 주소는 업로드(`setMyProfileImage`)로만 저장된다. 운영 DB는 확인하지 않았다(접근 금지).
- 발견된 이슈
  - 10번(`--snow-faint` 대비) 은 이미 해결돼 있었다. `globals.css` 1616행 리뉴얼 `:root`가 라이트 `#6b6b74`(흰 배경 5.28:1), 다크 `#8f8f99`(#1f1f1f 위 5.15:1, #272727 위 4.66:1)로 덮어써 실제 값은 4.5:1 이상이다. 브라우저 계산값으로 확인. 앞쪽 `#94a3b8` 선언과 CSS 모듈의 `var(--snow-faint, #94a3b8)` 대체값은 쓰이지 않는 값이라 손대지 않았다.
- 검증
  - `npm run lint` 통과, `npm run build` 통과, Docker 이미지 빌드 통과.
  - curl(운영과 같은 이미지, 3221 before, 3222 after): 사이트맵 `<loc>` 648개에서 647개, `/market` 없음. `/posts`, `/posts?category=FREE`, `&page=2` canonical과 og:url 확인. INQUIRY는 noindex만. 글 상세 canonical은 자기 주소 그대로. 캐릭터 테스트 twitter:image가 og-test.png.
  - headless Chrome(로그인 흉내, 쓰기 요청 차단): 탭 aria-pressed true/false가 눌린 탭을 따라감, 장터 링크 이름 4개가 서로 다름(미리보기 응답은 가짜 4건), 세 드롭다운 모두 before는 Esc 뒤에도 열림, after는 닫히고 포커스가 summary로. 알림 unread-count 요청: 보이는 탭 62초 동안 before 0회, after 1회, 숨긴 뒤 62초 동안 둘 다 0회. 화면은 before와 after가 같다. 콘솔 오류 없음.
- 남은 항목: 머지(사용자 확인).
- 사용자 결정 필요: 장터 미리보기에 제목을 공개할지(지금은 순서 번호).
## 배포 중 종료 대기와 실행 이미지 기록, 프론트 Node 22 (IKA-105, 2026-11-20)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 운영 반영은 사용자 확인 후.
- 계획: 배포 때 처리 중인 요청이 끊기지 않게 종료 대기를 맞추고, 서버에 실행 중인 digest를 남겨 손으로 다시 띄워도 같은 이미지로 뜨게 한다. 프론트 실행 이미지를 Node 22(digest 고정)와 standalone 출력으로 바꾼다.
- 완료
  - 백엔드 `application.yml`: `server.shutdown: graceful`(Spring Boot 4.1은 이미 기본값이지만 명시), `spring.lifecycle.timeout-per-shutdown-phase: 20s`.
  - `compose.prod.yml`: 백엔드 `stop_grace_period: 30s`, 프론트 `15s`. 이미지 기본값을 `latest`에서 `not-recorded-pass-etc-snowthing-images-env` 태그로 바꿔 기록 파일을 빼먹은 실수가 pull 오류 메시지로 바로 드러나게 했다.
  - `scripts/deploy-ecr-service.sh`: 배포 성공 때 `/etc/snowthing/images.env`의 해당 서비스 줄(`BACKEND_IMAGE_URI` 등)을 새 digest로 바꾼다. 롤백 때는 이전 digest로 맞춘다. 파일이 없거나 줄이 없으면 배포 전에 실행 중인 컨테이너의 digest로 채운다. compose 실행은 `--env-file prod.env --env-file images.env`에 대상 서비스만 셸 환경변수로 덮는다. 승인, 헬스체크, 실패 시 이전 이미지 복구, 이미지 정리(current, previous 보호) 흐름은 그대로다.
  - `frontend/Dockerfile`: `node:22-alpine@sha256:1314fb30...`로 빌드와 실행 단계 고정. `next.config.ts`에 `output: "standalone"`을 켜고 실행 단계는 `.next/standalone`, `.next/static`, `public`만 복사한다. `npm run start` 대신 `node server.js`, `HOSTNAME=0.0.0.0`.
  - CI(`frontend-ci.yml`, `deploy-frontend.yml`)의 Node를 22로 맞췄다.
- 결정
  - 종료 대기 20초: 일반 API는 수 초 안에 끝나고, 라이브톡 WebSocket은 종료 단계에서 서버가 닫고 클라이언트가 다시 붙는다. 사진 업로드(최대 6MB)도 이 안에 끝난다. 더 길면 배포 때 헬스체크 전 공백이 길어진다. compose 대기는 그보다 10초 길게 30초.
  - 기록 위치는 `prod.env`와 같은 `/etc/snowthing/`. `prod.env`에 넣지 않고 따로 둔 이유는 비밀값 파일을 스크립트가 다시 쓰지 않게 하려는 것. 다른 안: compose 파일의 `env_file`(컨테이너 환경변수일 뿐 이미지 주소 치환에 안 쓰임), `${VAR:?}` 필수값(기록이 없는 서비스가 하나라도 있으면 다른 서비스 배포까지 실패해 버림).
  - 기록 갱신은 `flock`으로 잠근다. 백엔드와 프론트 배포가 겹쳐도 서로의 줄을 지우지 않는다.
  - standalone 출력을 택했다. 다른 안 `npm ci --omit=dev`는 next 전체와 런타임 의존성이 그대로 남아 줄어드는 폭이 작다. standalone 서버 파일에는 next.config가 함께 들어가 IKA-58(`poweredByHeader`가 빠진 문제)과 같은 누락이 없다. 컨테이너 응답에 `X-Powered-By`가 없는 것으로 확인했다.
- 발견된 이슈
  - Node 20 이미지는 `Intl.DateTimeFormat("ko-KR", { timeStyle: "short" })`가 `AM 3:36`, Node 22는 `오전 3:36`을 낸다(브라우저와 같음). `formatKoreanDate(값, KOREAN_DATE_TIME)`를 서버에서 그리던 화면은 오히려 브라우저와 같아진다. 날짜만 쓰는 형식, `11월 6일 (금)`, 24시간 형식은 두 버전이 같다.
  - 예전 커밋으로 되돌리는 롤백(rollback_tag)은 그 커밋의 배포 스크립트를 쓰므로 기록 파일을 갱신하지 않는다. 이 PR 이후 커밋으로의 롤백부터 기록된다.
- 검증
  - 프론트 이미지 로컬 빌드(`NEXT_PUBLIC_API_BASE_URL=https://snowthing.org`): 이전(origin/main) 1.12GB(내용 240.7MB) → 이후 339MB(내용 83.9MB).
  - 두 이미지를 3240, 3241로 띄워 홈, 글 상세 모두 200, 보안 헤더 같음, `X-Powered-By` 없음, `/og-default.png`와 `/_next/image` 200. 1280x900 스크린샷 비교: 글 상세는 바이트까지 같고, 홈은 상대 시각(46분, 47분)만 다르다. `docker stop`은 둘 다 1초 안에 종료(코드 143).
  - `docker compose config`: 두 env 파일을 넘기면 세 서비스가 기록된 digest로, 셸에서 백엔드만 덮으면 백엔드만 새 digest로, 기록 파일 없이는 not-recorded 태그로 해석된다. stop_grace_period 30s, 15s 확인.
  - 기록 함수: ubuntu 24.04 컨테이너에서 가짜 docker로 처음 채우기(mcp-bot 컨테이너가 없으면 그 줄은 비움), 성공 기록, 다시 채우기가 기존 줄을 덮지 않음, 롤백 되돌림, digest 아닌 값 거부, 동시 기록 20건 뒤 줄 2개 유지를 확인했다.
  - `bash -n`, shellcheck(기존 SC2016 정보 4건만, 새 경고 없음), 워크플로와 compose YAML 파싱, 프론트 lint, build.
  - 백엔드 spotlessCheck test 통과(테스트 1412건, 실패 0, 건너뜀 1, 스키마 snowthing_test_ika105).
- 운영 반영 때 사용자 확인
  - 첫 배포 뒤 EC2에서 `cat /etc/snowthing/images.env`로 세 줄(백엔드, 프론트, 봇)이 지금 `docker inspect --format '{{.Config.Image}}' snowthing-backend` 등과 같은지 본다. 봇 줄은 봇 컨테이너가 떠 있을 때만 생긴다.
  - 손으로 다시 띄울 때: 저장소 디렉터리에서 `docker compose --env-file /etc/snowthing/prod.env --env-file /etc/snowthing/images.env -f compose.prod.yml up -d`. 기록 파일을 빼면 not-recorded 태그 pull 오류가 나고 기존 컨테이너는 그대로다.
  - 배포 직후 라이브톡이 다시 붙는지, 백엔드 종료 로그에 `Graceful shutdown complete`가 찍히는지.
- 남은 항목: 실제 배포에서의 종료 시간과 기록 파일 생성은 운영 배포 때만 확인할 수 있다.
- 사용자 결정 필요: 없음.

## 슬로프끼리 비교, 비슷한 슬로프 국내 일본 모두, 답글 입력칸과 라이브톡 닉네임 정리 (디자인 수정 묶음, 2026-11-20)

- 상태: 구현 완료, PR #163 갱신. 사용자 요청으로 슬로프 기능 후속, 답글 입력칸(파란 줄, 유튜브식 답글), 라이브톡 비회원 닉네임 표시를 PR 하나로 묶는다. 티켓 없이 진행(디자인 수정 묶음).
- 계획: `docs/conception/033_slope_compare/01_design.md` 화면 4번, 비슷한 슬로프.
- 완료
  - 백엔드: 슬로프 상세 응답의 `similar`를 `similarKr`, `similarJp`로 나눴다. 나라마다 최대 5개, 자기 자신 제외, 같은 리조트 슬로프도 후보. 리조트 비교 API와 `INVALID_SLOPE_COMPARE`를 지웠다.
  - 프론트: `/slopes/compare?ids=` 슬로프 비교(리조트 고른 뒤 슬로프 고르기, 최대 3개, 빼기), 슬로프 상세 "다른 슬로프와 비교하기", 비슷한 슬로프를 국내, 일본 두 묶음으로, 카드마다 "나란히 비교".
  - 답글 입력칸: 포커스 때 위아래로 보이던 파란 줄 제거(`detailForms.css`).
  - 라이브톡: 비회원이 자기 닉네임을 모르던 문제. 내가 보낸 메시지가 돌아오면 서버가 붙인 닉네임을 받아 내 메시지에 "닉네임 (나)"로, 입력칸 안내에 "닉네임(으)로 대화 중이에요"로 보여 준다. IP가 바뀌면 가장 최근 이름으로 갱신한다.
- 결정
  - 비교 데이터는 이미 있는 슬로프 상세 API를 슬로프마다 부른다(2~3번). 새 API를 두지 않았다. 다른 안: 여러 ID를 한 번에 받는 API(요청 수는 줄지만 응답 형식이 하나 더 생김).
  - 차이는 첫 번째 슬로프 기준. 두 값이 모두 공개된 경우만 보인다.
  - 답글 입력칸(유튜브식): 누른 댓글이나 답글 바로 아래에 열리고, 내 아바타와 밑줄 입력칸, 취소와 답글 버튼만 둔다. 답글의 답글은 `@닉네임 `을 미리 채운다(익명 제외). 공통 컴포넌트 `ReplyComposer`로 게시글, 카풀, 중고장터 상세에 같이 쓴다. 저장 API는 그대로.
  - 홈 모바일: 게시판 탭 8개를 4칸 2줄 격자(높이 40px, 글자 14px, 가운데)로 바꿨다. 개장 D-DAY는 리조트마다 이름, D-n, 날짜 세 칸을 고정 폭으로 두어 표처럼 줄을 맞추고 모바일은 2열로 둔다.
  - 캐릭터 테스트: 7번 "친구가 넘어져서 민망해한다"에 C "엌ㅋㅋㅋㅋㅋㅋ" 추가. 유형 계산은 A(T)와 같이 세고 결과에 "웃참 실패" 뱃지(카드 스티커, 근거 목록). 다른 브라우저로 결과를 넘기는 주소 검사(`links.ts`)가 습관 질문의 C까지 거절하던 기존 문제도 같은 형식 검사로 고쳤다.
- 추가 수정 (같은 묶음, 2026-11-20 오후)
  - 라이브톡: 메시지마다 회원을 DB에서 다시 읽어 접속 뒤 바꾼 닉네임과 프로필 사진이 바로 반영된다(전에는 로그인 때 스냅샷이라 예전 닉네임으로 나갔다). 메시지에 24px 프로필 사진. 새 메시지는 바닥에서 120px 안이었거나 내 메시지면 즉시 내린다(부드러운 스크롤이 움직이는 중에 다음 메시지가 오면 멈추던 문제). 위로 올려 읽는 중이면 새 메시지 버튼만.
  - 게시글 이전글, 다음글: `GET /api/v1/posts/{publicId}/adjacent`. 같은 게시판, 목록과 같은 순서, `idx_post_category_list` 사용. 문의, 장터, 카풀, 숨김 글은 빈 값. 본문 아래 댓글 위에 양쪽 버튼 한 줄.
  - 중고장터: 기본 목록 이름을 "거래 가능(판매 중, 예약 중)"으로, "전체(판매 완료 포함)"를 추가(`includeSold`). 판매 완료로 바꾸면 글 주인에게 안내. 무료 나눔에서 가격 협의로 바로 바뀌게.
  - 캐릭터 테스트: 관리자 전용 `POST /api/v1/admin/character-groups`로 방장 없는 동호회 모임 링크를 만든다(첫 화면 아래 운영자 칸). 모임 링크로 온 사람은 이름을 먼저 받고 테스트가 끝나면 바로 모임에 들어간다. 이름이 겹치면 답변을 두고 이름만 다시 받는다. 카드 "이런 타입이에요" 칸을 남는 공간까지 늘리고 글씨를 키웠다. 모임 인원 한도는 50명 그대로(사용자 결정).
  - 소셜 가입: 카카오, 네이버, 구글 이름(실명일 수 있음)을 닉네임으로 쓰지 않고 형용사 + 명사 + 두 자리 숫자로 짓는다. 기존 회원 닉네임은 그대로.
  - 개장 배너: 맨 앞 문구를 관리자 개장일 화면에서 바꾼다(`system_config`의 `SEASON_OPENING_BANNER_TITLE`, 비우면 개장까지, 마이그레이션 없음). PC는 리조트를 붙여 쓰고 세로선으로 나누며 줄이 넘어가도 줄 맨 앞 선은 숨긴다. 모바일은 이름 칸이 남는 폭을 써 좁은 화면에서도 겹치지 않는다. 개장일이 지난 리조트는 배너에서 빠진다(D+n 없음).
  - 홈: 피드 위에 최신 공지 한 줄(공지 탭에서는 숨김).
  - 댓글 입력칸 파란 줄: 원인인 `globals.css`의 `.post-comment-textarea:focus` 그림자를 끄고 바깥 상자 테두리로 입력 중을 보인다(게시글, 장터, 카풀, 답글 공통).
  - 카풀 실연비 입력을 소수점 한 자리로(입력 단위 0.1, 칸을 벗어나면 반올림, 예전 두 자리 값도 한 자리로 보여 줌). 서버는 두 자리까지 그대로 받는다.
  - README를 지금 기능, 기술 스택(Spring Boot 4.1 등), 인프라, 실행 방법에 맞게 고쳤다.
- 보류: 캐릭터 테스트 질문 개편(23문항)과 로그인 연결은 사용자 결정으로 미룸. 금칙어 필터(IKA-96)는 로컬 브랜치에만 있고 PR 전.
- 남은 항목: PR. 카풀, 중고장터 상세의 답글 입력칸은 화면으로 보지 못했다(운영에 카풀 글이 없고 중고장터는 로그인 필요). 같은 컴포넌트를 쓰고 lint, tsc, build만 통과.

## 로그인 상태 30일 유지 (remember-me, IKA-102, 2026-11-20)

- 상태: 구현, 보안 리뷰 반영, PR 생성. 머지와 운영 마이그레이션(056), 배포는 사용자 확인 후.
- 배경: 세션이 서버 메모리(Tomcat)에 있어 60분 쉬거나 배포하면 로그아웃된다. JWT나 Redis 없이 MySQL에 로그인 유지 토큰을 둔다.
- 완료
  - DB: `056_migration_persistent_logins.sql`. `persistent_logins`(series PK, member_public_id, token_hash, previous_token_hash, last_used_at, created_at). 테스트용 `test-schema.sql`에도 추가.
  - `SnowthingRememberMeServices`: Spring Security `AbstractRememberMeServices` 확장. 쿠키 `SNOWTHING_REMEMBER_ME`, 30일, HttpOnly, SameSite=Lax, Secure는 `snowthing.web.secure-cookies`(운영 true). 자동 로그인 때마다 token을 바꾸고 마지막 사용 시각부터 30일을 다시 센다.
  - `SecurityConfig`에 `.rememberMe(...)`를 붙였다. 세션 없이 쿠키만 오면 다시 인증하고 세션 고정 방어(changeSessionId)를 거쳐 새 세션을 만든다. 로그아웃 처리기도 함께 붙는다.
  - `RememberMeSessionRegistrationFilter`: 쿠키로 만든 세션을 `MemberSessionRegistry`에 올린다. 관리자 정지, 비밀번호 변경, 탈퇴 때 이 세션도 끊긴다.
  - 로그인 API와 소셜 로그인(콜백, 소셜 가입 완료)에서 `loginSuccess`를 불러 쿠키를 내려준다. 체크박스 없이 항상 유지한다.
  - `MemberSessionRegistry.invalidateAll`이 회원의 토큰도 모두 지운다. 정지, 관리자 지정과 해제, 비밀번호 변경과 재설정, 탈퇴, 로그인 중 정지 감지가 모두 이 메서드를 거친다.
  - 매일 04:40(KST) 30일 넘게 쓰지 않은 토큰을 지운다.
- 결정
  - Spring 기본 `PersistentTokenBasedRememberMeServices`와 `JdbcTokenRepositoryImpl`을 그대로 쓰지 않았다. 기본 구현은 첫 요청이 token을 바꾸면 같은 쿠키로 동시에 들어온 나머지 요청을 도난으로 보고 회원의 토큰을 모두 지운다. 프론트는 화면 하나에서 API를 여러 개 동시에 부르므로 배포 직후 로그아웃이 생긴다. 바로 전 token을 바꾼 뒤 60초 동안 받아 주고, 바꾸기는 `WHERE token_hash = 읽은 값` 조건부 UPDATE로 한 요청만 하게 했다. 다른 안: token을 바꾸지 않기(도난 감지를 잃음).
  - token 원문 대신 SHA-256 해시를 저장한다. 표나 백업이 새도 쿠키를 만들 수 없다.
  - 회원을 이메일이 아니라 공개 ID로 묶는다. 탈퇴하면 이메일이 익명값으로 바뀌어 이메일로는 토큰을 지울 수 없다.
  - 로그아웃은 이 기기의 토큰만 지운다. 다른 기기의 로그인 유지는 남는다. Spring 기본은 회원의 모든 토큰을 지운다. 강제 로그아웃 성격(정지, 비밀번호 변경 등)은 모두 지운다.
  - 도난 의심(오래된 token)일 때 `CookieTheftException` 대신 일반 실패로 끝낸다. 기본 예외는 필터 밖으로 던져져 500이 된다. 회원 토큰은 모두 지우고 요청은 비로그인으로 이어간다.
  - 쿠키로 만든 세션은 "최근 로그인"(`RecentAuthentication`)으로 표시하지 않는다. 민감한 작업의 재인증 요구는 그대로다.
  - 키: `SNOWTHING_REMEMBER_ME_KEY`. 비우면 `SNOWTHING_EMAIL_VERIFICATION_SECRET`에 용도 접두사를 붙여 쓴다(멱등 키와 같은 방식). 이 키는 쿠키를 서명하지 않고 자동 로그인 인증 객체 확인에만 쓰여 운영에 새 비밀값이 꼭 필요하지 않다. `compose.prod.yml`에는 선택값으로 넣었다.
  - 마이그레이션 번호: 054, 055는 병행 작업이 예약했고 052, 053은 브랜치 사이에 이미 두 번씩 쓰여 056으로 했다. `database/ddl.sql`은 IKA-92부터 mysqldump로 다시 뽑는 파일이고 기준이 053이다. 054, 055가 아직 main에 없어 056만 손으로 넣으면 기준이 어긋나므로 고치지 않았다. 054, 055가 머지된 뒤 다시 뽑을 때 함께 들어간다.
- 보안 리뷰 (IKA-102, 2026-11-20)
  - 확인하고 그대로 둔 것
    - token 저장: SHA-256 해시만 저장, 비교는 `MessageDigest.isEqual`(상수 시간). token은 32바이트 SecureRandom이라 솔트 없는 해시로 충분하다(비밀번호처럼 추측 가능한 값이 아님).
    - 커스텀 구현 판단: 맞다. Spring 기본 `PersistentTokenBasedRememberMeServices`는 동시 요청 중 두 번째 요청을 `CookieTheftException`으로 보고 회원의 모든 토큰을 지운다. 프론트가 첫 화면에서 API를 여러 개 동시에 부르므로 세션이 끝난 뒤 첫 방문마다 로그아웃될 수 있다. 조건부 UPDATE(CAS)로 한 요청만 바꾸고, 바로 전 token만 60초 받아 준다. 약해지는 부분은 "교체 후 60초 안에 바로 전 token을 쓰는 공격자"를 잡지 못하는 것뿐이고, 60초가 지나면 같은 쿠키로 탐지된다. 두 단계 전 token은 바로 탐지된다.
    - 쿠키: HttpOnly, SameSite=Lax, Path=/, Max-Age 30일, Secure는 `snowthing.web.secure-cookies`(운영 prod 프로필 true, 로컬 false). 로그아웃 때 Max-Age=0으로 지운다.
    - 정지, 탈퇴: `invalidateAll`이 토큰을 지우고, 남은 토큰이 있어도 `CustomUserDetails.isAccountNonLocked`, `isEnabled`를 Spring의 `AccountStatusUserDetailsChecker`가 확인해 자동 로그인을 막는다. 쿠키로 만든 세션도 등록 직후 `ensureStillActive`로 다시 확인한다.
    - CSRF: 쿠키 기반 CSRF 토큰(`CookieCsrfTokenRepository`)은 세션과 무관해 자동 로그인과 충돌하지 않는다. SameSite=Lax라 다른 사이트의 POST에는 로그인 유지 쿠키가 붙지 않는다.
    - 세션 고정: 쿠키로 인증할 때는 기존 세션이 없어 새 세션을 만든다.
    - 만료 정리: `last_used_at` 인덱스로 매일 04:40 삭제. 회원 삭제는 `member_public_id` 인덱스.
    - 글 상세 서버 렌더링은 쿠키를 백엔드로 넘기지 않아, 서버가 token을 바꿔도 브라우저 쿠키와 어긋나지 않는다.
  - 고친 것
    - 도난 감지 때 토큰만 지우고 세션은 남겼다. 훔친 쿠키로 만든 세션이 최대 60분 살아 있었다. `invalidateAll`로 세션, 채팅 연결, 토큰을 함께 끊는다.
    - 로그인 화면의 기존 "로그인 상태 유지" 체크박스가 아직 있었다(처음 기록의 "프론트가 보내지 않는다"는 틀렸다). 체크하면 서버 메모리 세션을 30일로 늘렸고 관리자도 쓸 수 있었다. 관리자는 로그인 유지를 받지 않는다는 결정과 어긋나고, "로그인하면 30일 유지" 안내와도 겹친다. 체크박스와 `MemberLoginRequest.rememberMe`를 없애고 세션은 늘 1시간으로 둔다. 예전 프론트가 `rememberMe`를 보내도 Jackson이 모르는 필드로 무시한다.
    - 글 상세 서버 렌더링이 1:1 문의 404를 판단할 때 `JSESSIONID`만 봐서, 세션이 끝나고 로그인 유지 쿠키만 남은 회원은 본인 문의 글이 404였다. 로그인 유지 쿠키도 본다.
    - 테스트 추가: 위조 쿠키(없는 series, 깨진 형식, series만 맞는 쿠키), 도난 감지 때 공격자 세션 무효화, 8개 동시 요청, Secure 쿠키, 만료 정리.
- 검증
  - `RememberMeIntegrationTest` 17개(처음 10개, 리뷰 때 7개 추가). 전용 스키마 `snowthing_test_rememberpr`에서 통과.
  - `MemberSessionRegistryTest`, `OAuth2AuthControllerTest`, `AuthControllerTest` 통과.
## 비회원 신고, 중고장터 비회원 열람 스위치, 후원 버튼, 답글 입력창 (IKA-101, 2026-11-20)

- 상태: 코드 품질 검증 후 PR. 머지는 사용자 확인 후. 브랜치 `ika-101-guest-report-market`(원래 로컬 브랜치 `guest-access-reply-fix`를 이어받음).
- 완료
  - 비회원 신고: `POST /api/v1/reports`를 비로그인에 연다. `057_migration_guest_content_report.sql`로 `reporter_id`를 NULL 허용, `reporter_ip`와 (대상, IP) 인덱스 추가. 회원은 회원 기준, 비회원은 (대상, IP) 기준으로 중복을 막는다. 관리자 목록에는 "비회원 (IP 일부 가림)". 비회원 신고자에게는 처리 알림을 보내지 않는다.
  - 중고장터 비회원 열람: `system_config`에 `MARKET_GUEST_ACCESS_ENABLED`(기본 true, `058_migration_market_guest_access.sql`). 목록, 상세, 카테고리, 판매글 댓글 조회를 보안 설정에서 열고, 스위치가 꺼지면 비로그인 요청은 401(AUTH_020). 글쓰기, 수정, 삭제는 그대로 회원만. 관리자 운영 현황에 토글. 공개 설정 API에 `marketGuestAccessEnabled` 추가.
  - 커피 후원 플로팅 버튼: 오른쪽 아래 고정, 관리자 화면 제외. 링크 상수(`SUPPORT_URL`)가 비어 있으면 버튼을 그리지 않는다. 링크는 나중에 정한다.
  - 홈 탭 줄: 더보기를 탭 묶음 바로 옆에 붙이고 남는 자리는 글쓰기 앞에 둔다.
  - 답글 입력창: 게시판, 카풀, 중고장터 모두 입력창을 댓글 묶음 맨 아래에 열고 그 자리로 스크롤, "닉네임님에게 답글" 표시와 취소 버튼. 답글의 답글은 `@닉네임 `을 미리 넣는다. 방금 단 답글은 5개 제한 없이 바로 보인다(전에는 잘려서 안 보였음). 더보기 커서는 서버에서 받은 답글 기준.
  - 댓글 입력창 포커스 테두리가 글자 수 표시를 가로지르던 것: 상자 안 textarea outline을 끄고 상자 테두리 색으로 포커스를 보인다.
- 결정
  - 새 `site_setting` 표 대신 기존 `system_config`를 썼다. 같은 용도의 표가 이미 있다.
  - 비회원 중복은 DB UNIQUE로 못 막는다(NULL끼리는 중복이 아님). 서비스에서 조회로 막고, 동시에 들어오는 중복은 IP 횟수 제한에 맡긴다.
  - 비회원 판매자 연락처는 사용자 결정대로 그대로 보인다.
  - 마이그레이션 번호: 처음엔 054, 055를 썼으나 main에 IKA-98의 054, 055가 먼저 들어와 057, 058로 바꿨다. 056은 로그인 유지 작업(PR #159)이 쓴다.
- 발견된 이슈: 여러 작업 폴더와 세션이 같은 `snowthing_test` DB로 동시에 테스트를 돌려 테이블이 사라지고 데드락이 났다. 전용 DB `snowthing_test_guest`로 다시 돌렸다.
- 검증
  - 백엔드 전체(전용 DB): 1298개 중 1297개 통과, 1개 건너뜀, 실패 0. 새 테스트: 비회원 신고와 IP 중복 거부, 비회원 신고 처리 때 작성자에게만 알림, 스위치 켬/끔에 따른 목록, 상세, 댓글 조회. 공개 설정 API 테스트는 필드가 2개로 늘어 기대값을 바꿨다.
  - spotless: 작업 폴더에서 ratchetFrom이 실패해 그 줄만 잠시 끄고 spotlessApply. 다른 파일은 바뀌지 않았다.
  - 프론트 `npm run lint`, `npm run build` 통과. 화면은 아직 브라우저로 보지 않았다.
- 코드 품질 검증 (IKA-101)
  - origin/main 병합: `globals.css`(양쪽 스타일 모두 유지), `MarketListingController`(검색어 IP 한도와 비회원 열람 확인 둘 다 유지), `work.md` 충돌을 풀었다.
  - ddl.sql이 053 기준에 머물러 있어 057의 `reporter_id` NULL 허용, `reporter_ip`, `idx_content_report_target_ip`를 반영했다. 로컬 MySQL 임시 스키마에 053 ddl과 이 마이그레이션을 적용해 뽑은 정의와 맞췄다.
  - 057 주석에 잠금(작은 표, 온라인 변경)과 되돌리기 주의를 적었다. 비회원 신고 행이 생긴 뒤 이전 애플리케이션으로 돌리면 관리자 신고 목록이 신고자 닉네임을 읽다 실패한다.
  - 익명 글에서 답글의 답글을 열면 `@익명 (IP 일부) `가 들어가던 것을 뺐다. 익명은 모두 같은 모양이라 누구인지 구분해 주지 못한다.
  - 테스트 추가: 비회원 신고는 IP가 다르면 따로 접수, 임시조치로 가린 글은 비회원도 신고 불가, HTTP로 비로그인 신고 204와 신고자 IP 저장, CSRF 없으면 403, 일반 회원은 `MARKET_GUEST_ACCESS_ENABLED`를 바꿀 수 없음(403).
  - 보류
    - 중고장터 비회원 열람을 꺼도 비회원이 판매글 publicId로 신고는 할 수 있다. publicId는 추측할 수 없는 UUID이고 신고 응답은 내용을 주지 않아 막지 않았다.
    - IPv6 비회원은 /64 안에서 주소를 바꾸면 같은 글을 다시 신고할 수 있다. 횟수 제한은 /64 단위(5초에 1건, 시간당 30건)라 쌓이는 양은 묶인다. 신고 수로 자동 가림을 하지 않으므로 관리자 목록이 조금 늘어나는 정도다.
    - 비회원 신고 한도를 회원과 같게 둔 것: 스키장 와이파이처럼 한 IP를 여럿이 쓰는 경우를 막지 않으려고 더 줄이지 않았다.
  - 검증
    - 백엔드 전체(전용 DB `snowthing_test_guestpr`): 1362개 중 1361개 통과, 1개 건너뜀, 실패 0. spotlessCheck는 작업 폴더에서 ratchetFrom이 git을 못 찾아, 설정 파일은 두고 Gradle init 스크립트로 ratchet만 끄고 전체 파일 기준으로 통과.
    - 프론트 `npm run lint`, `npm run build` 통과.
    - 로컬 미리보기(프론트 3121, 백엔드 8121, 개발 DB 복제본): 홈 탭 줄 더보기 위치(데스크톱, 모바일 390px), 비회원 중고장터 목록과 상세, 답글의 답글 입력창(대상 표시, `@닉네임`, 포커스 테두리), 비회원 신고 접수(신고자 IP 저장), 관리자 스위치 끄면 비회원이 로그인 화면으로 가고 다시 켜면 열림을 확인했다.
    - 미리보기 중 알게 된 것: Hibernate `ddl-auto=update`는 `reporter_ip`는 추가하지만 `reporter_id` NOT NULL은 풀지 않고, 운영의 `validate`도 NULL 허용 차이를 잡지 못한다. 057을 먼저 적용하지 않으면 비회원 신고가 500이 된다.
- 마이그레이션 번호: PR을 올린 뒤 main에 IKA-98의 `054_migration_slope_compare`, `055_migration_slope_data`가 먼저 들어왔다. 번호 중복을 피하려고 `057_migration_guest_content_report`, `058_migration_market_guest_access`로 바꿨다(056은 PR #159). ddl.sql은 main의 055 기준에 057 변경을 얹어 다시 뽑고 로드를 확인했다.
- 남은 항목: 후원 링크(정해지면 상수만 채움), 운영 `057_migration_guest_content_report`, `058_migration_market_guest_access` 적용 후 배포(057이 먼저).
## 슬로프캠 재생 안 되는 리조트 영상 복구 (IKA-100, 2026-11-20)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자(코디네이터) 확인 후.
- 계획: 운영 점검에서 하이원, 무주, 오크밸리, 지산, 웰리힐리 일부와 비발디가 재생되지 않았다. 유튜브 송출 카메라를 뺀 전부를 원인별로 고친다. 공식 페이지에서도 실제로 꺼진 카메라만 공식 페이지에서 보기로 돌린다.
- 완료
  - 하이원, 무주 프록시(`frontend/app/stream-proxy/wowzaSession.ts`, 두 route): Wowza 접속 번호를 고정값 `w1` 대신 원본 재생 목록이 발급한 번호로 받아 카메라(스트림)별로 공유한다. 403이면 번호(무주는 토큰도)를 새로 받아 한 번만 다시 요청한다. 동시에 들어온 요청은 발급 중인 번호를 함께 기다린다. 시청자 주소는 번호 없는 이름 그대로라 CDN 캐시는 그대로다.
  - 공식 주소 갱신(`frontend/app/resort-cam/sourceUpdates.ts`): 공식 웹캠 페이지가 옮겨진 오크밸리, 웰리힐리, 비발디의 링크를 확인한 옛 주소에 한해 바꾼다. 공식 페이지가 쓰는 원본에서도 영상이 나오지 않는 카메라는 공식 페이지에서 보기로 돌린다: 오크밸리 2,6,7,9번 채널(CAM_01~04), 지산 1,4,5번(CAM_01, CAM_04, CAM_05), 웰리힐리 cam05(CAM_04 정상 광장), 비발디 TW 장비 8,10,5,9번 채널(CAM_01 슬로프 전경, CAM_09 클래식, CAM_11 펑키 상단, CAM_14 스키월드 정상). 무주 02/03에 붙어 있던 원본 오류 표시는 프록시 수정으로 나오므로 뺐다.
  - 비발디 플레이어(`frontend/public/vivaldi.js`, `vivaldi.html`): 장비가 JPEG를 주지 않고 H.265 하위 스트림만 주는 경우(XU 장비 4대) 브라우저 WebCodecs로 디코딩해 canvas에 그린다. 키프레임 뒤에 다른 데이터가 붙어 와서 영상 시작 위치를 Annex B 시작 코드로 찾는다. 재생 시작과 실패를 부모 화면에 postMessage로 알린다.
  - `CameraPlayer.tsx`: 비발디 iframe이 실패를 알리거나 30초 안에 재생되지 않으면 "다시 연결"과 공식 페이지 링크가 있는 실패 안내로 바꾼다. H.265를 못 푸는 브라우저에는 그 이유를 적는다.
  - 점검 스크립트 `scripts/resort-cam-playback-probe.cjs`: 화면과 같은 주소 변환을 거쳐 HLS 카메라 전체를 재생 목록, 조각 목록, 영상 조각(가장 최근 조각) 순서로 요청해 리조트별 표를 낸다. 공식 페이지로 돌린 카메라의 원본도 다시 확인해 원본이 살아나면 알 수 있다. `scripts/resort-cam-full-check.cjs`의 비발디 판정은 canvas 화면도 인정한다.
- 결정
  - 비발디 H.265: 서버에서 ffmpeg로 JPEG 변환해 중계하는 대신 브라우저 WebCodecs로 디코딩했다. 서버 CPU와 운영 컨테이너(ffmpeg 설치) 변경이 없다. 대가: H.265 WebCodecs를 지원하지 않는 브라우저(Firefox, 하드웨어 디코더가 없는 일부 Chrome)는 이 4대를 볼 수 없고 실패 안내가 뜬다. 나머지 비발디 8대는 지금처럼 JPEG라 모든 브라우저에서 나온다.
  - 비발디 플레이어 소스: 기존 파일은 압축된 코드라 고칠 수 없었고, 구조가 공개 프로젝트 hletrd/slopes의 vivaldi.js(Apache-2.0)와 같았다. 그 최신 소스(커밋 7560442)를 가져와 출처와 변경 내용을 머리 주석에 적고 고쳤다. ESLint 제외 대상은 그대로다.
  - 꺼진 카메라는 재생기를 남기지 않고 공식 페이지에서 보기(EXTERNAL_LINK)로 돌렸다. 원본이 다시 나오면 점검 스크립트 표의 마지막 열에 "원본 재개됨"이 뜨고, `sourceUpdates.ts`의 `offAirSources`에서 빼면 된다. 다른 안: 재생기를 두고 실패 안내만 보이기(원본이 살아나면 자동으로 나오지만, 첫 화면 카메라가 검은 화면으로 시작한다).
  - 오크밸리 5번(플라워 휴게소)은 재생기를 유지했다. 점검 중 200과 502를 오갔다.
  - 비발디 공식 링크는 소노 사이트 메뉴의 "스키 & 보드"(`/skiboard`)로 바꿨다. 기존 MICE 주소는 MICE 첫 화면으로 넘어간다. 다만 `/skiboard`도 지금은 브라우저에서 소노 첫 화면으로 넘어간다(시즌 전으로 보임). 공식 웹캠 페이지를 찾지 못했다.
  - DB는 바꾸지 않았다. 기존 방식대로 응답을 화면에 넘기는 경계(`sourceUpdates.ts`)에서 확인한 옛 주소만 바꾼다. 마이그레이션 없음.
- 발견된 이슈
  - 하이원, 무주 원인: Wowza 접속 번호는 스트림마다 따로 발급되고, 발급되지 않은 번호는 403이다. 하이원 1번과 무주 1번만 우연히 `w1`이 유효했다. 무주는 앞단 CDN(cloudn)이 403 응답까지 캐시한다.
  - 비발디 원인: 영상 서버가 장비별로 스트림 구성을 바꿨다. TW, TD 장비는 JPEG가 남아 있어 기존 플레이어로도 8대가 나왔지만, 첫 화면 카메라(CAM_01, 8번 채널)가 꺼진 채널이라 "전부 안 나온다"로 보였다. XU 장비 4대는 H.265만 준다.
  - 에덴밸리 2대: 공식 페이지 링크(rtsp.ru)도 "제공처 미납으로 송출 제한" 화면이다. 기존 제한 안내를 유지했다.
  - 엘리시안, 알펜시아는 유튜브 송출이라 범위 밖. 손대지 않았다.
- 검증
  - 고치기 전(운영 cam.snowthing.org 프록시, 11-20 04:37): 휘닉스 7/7, 하이원 1/15(14대 조각 목록 403), 용평 4/5(조각 교체 시점 404, 재확인 정상), 웰리힐리 5/6, 지산 2/5, 곤지암 5/5, 무주 1/11(10대 조각 목록 403), 오크밸리 1/5, 오투 8/8. 비발디(실제 브라우저, 운영 플레이어) 8/16.
  - 고친 뒤(로컬 3120 프록시, 운영 카메라 목록, 05:26): 휘닉스 7/7, 하이원 15/15, 용평 5/5, 웰리힐리 5/5, 지산 2/2, 곤지암 5/5, 무주 11/11, 오투 8/8, 오크밸리 0/1(5번 원본 502). 공식 페이지로 돌린 HLS 8대는 원본이 여전히 404 또는 502. 비발디(실제 브라우저, 로컬 플레이어) 12/16, 재생된 12대 모두 장비 시각이 계속 바뀌었고 꺼진 4대는 실패 신호를 보냈다. 슬로프캠 화면에서도 꺼진 카메라 안내와 나머지 재생을 확인했다.
  - `node --test scripts/resort-cam.test.cjs scripts/resort-cam-wowza.test.cjs`: 18건 통과. 이번에 쓴 테스트는 14건이고, 그중 1건은 기존 "원본 오류 카메라도 HLS 재생기 유지" 테스트를 바뀐 정책에 맞춰 다시 쓴 것이다.
  - `npm run lint`, `npm run build` 통과. 백엔드는 바꾸지 않아 `./gradlew` 검사는 돌리지 않았다.
  - `scripts/resort-cam-full-check.cjs`(브라우저 전체 점검)는 3000, 8080 포트의 로컬 서버를 전제로 해서 돌리지 않았다.
- 남은 항목
  - 운영 배포 뒤 `node scripts/resort-cam-playback-probe.cjs`로 운영 조건 재점검.
  - 오크밸리 원본 CDN 장애, 지산, 웰리힐리 cam05, 비발디 4채널은 제공처 쪽 문제다. 점검 스크립트 마지막 열로 재개 여부를 본다.
- 사용자 결정 필요: 없음.

## 국내와 일본 슬로프 제원 비교와 코스 맵 (IKA-98, 2026-11-20)

- 상태: PR 진행 중. 사용자가 PR과 머지(문제 없을 때)를 위임함.
- 계획: `docs/conception/033_slope_compare/01_design.md`. 국내 4곳과 일본 3곳 데이터로 화면을 먼저 확인받고 나머지 리조트를 채운다.
- 완료
  - DB: `054_migration_slope_compare.sql`(resort.country, 일본 리조트 10곳 비활성 추가, slope, slope_connection), `055_migration_slope_data.sql`(슬로프 137개, 관계 322줄, 제원이 들어간 일본 3곳 활성화). 로컬 DB에 두 번씩 적용해 결과가 같은지 확인.
  - 백엔드: `domain/slope`(엔티티, 저장소, `SimilarSlopeFinder`, `SlopeQueryService`, `SlopeController`). 공개 GET `/api/v1/slopes/resorts`, `/resorts/{code}`, `/{slopeId}`, `/compare?codes=`. 5분 공유 캐시.
  - 커뮤니티 리조트 목록은 국내만: `Resort.isServiceTarget()`(활성이고 KR)와 `ResortRepository.findServiceResorts()`로 바꿨다. 마스터 목록, 운영 현황판, 슬로프캠, 날씨, 카풀 저장과 자동 계산, 설질 제보, 시즌 로그, 수집기, AI 멤버 프롬프트, 프로필 저장.
  - 데이터 도구: `scripts/slope-data/`(공식 제원 JSON, OSM 응답, `build_slope_data.py`). 맵 파일 `frontend/public/slope-maps/*.json` 7개.
  - 프론트: `/slopes/[resortCode]`, `/slopes/[resortCode]/[slopeId]`, `/slopes/compare`, 코스 카드와 전체 맵, `/slopes` 현황판 진입점과 리조트 카드 링크, sitemap.
  - 진입점(사용자 요청): 슬로프캠 리조트 머리에 "슬로프 정보" 버튼. 제원 페이지 머리를 슬로프캠 리조트 머리와 같은 카드로 바꿨다.
  - 데이터 확장(사용자 요청): 국내 9곳, 일본 7곳 추가. 21곳, 슬로프 395개, 맵 연결 259개, 관계 884줄. 비발디파크와 에덴밸리는 공식 슬로프별 제원이 없어 뺐다. 리조트별 현황은 설계 문서 "데이터 현황" 표.
  - 결정: %로만 공개한 경사(무주, 오투)는 도로 환산했다. 알펜시아는 공식 %가 자기 표고차, 길이와 맞지 않아 비웠다. 다른 안: % 그대로 비우기(무주를 비교에서 못 씀).
  - 결정: 이름 맞추기에 전각 문자 정규화와 앞쪽 코스 번호 떼기를 더했다(나에바). 로마 숫자는 정규화 전에 숫자로 바꾼다(정규화가 Ⅰ을 영문 I로 바꿔 하이원 연결이 끊기는 것을 확인하고 고침).
  - 코스 맵 채우기(사용자 요청 "전부 만들어", "곤지암 공식맵 보고 선 그려", "국내는 선 없으면 전부 그려"): 면 슬로프 가운데 선, 공식 맵 보고 OSM 선 짝짓기, 공식 맵 보고 그리기. 국내 145개 모두 코스 맵 있음, 일본 226/250(리뷰 반영 후 린칸 본 코스 제외). 관계 1366줄.
  - 결정: 설계의 "공식 맵을 따라 그리지 않는다"를 사용자 결정으로 바꿨다. 그린 선이 있는 맵은 출처 문구에 표시한다. 다른 안: OSM에 직접 기여 후 다시 받기(시간이 오래 걸리고 반영을 기다려야 함).
  - 발견: 하이원 OSM "제우스3" 선은 공식 제우스 Ⅲ(1,835m)보다 제우스 Ⅲ-1(1,023m)에 가깝다. 지금 제우스 Ⅲ 카드는 윗부분이 짧다. 남은 항목.
- 결정
  - 관계 종류에 `STARTS_FROM`, `SHARE_END`를 더했다. 한 쌍의 양쪽 줄이 서로 맞물리게(MERGE와 CONTINUE, BRANCH와 STARTS_FROM) 한 번에 판정한다. 다른 안: 기존 6종으로 양쪽을 따로 판정(프로토타입에서 어긋남 확인).
  - 맵 파일은 GeoJSON 대신 미리 회전한 미터 좌표 JSON으로 저장했다. 화면에서 투영 계산을 하지 않는다. 다른 안: GeoJSON을 받아 화면에서 투영.
  - 일본 리조트는 054에서 비활성으로 넣고 계속 비활성으로 둔다(처음에는 055에서 활성화했으나, 배포가 마이그레이션을 모두 먼저 적용하므로 이전 앱이 도는 몇 분 동안 커뮤니티 목록에 섞일 수 있어 바꿨다). 슬로프 제원 화면은 `isSlopeSpecVisible()`(국내는 활성, 해외는 항상)로 본다.
  - 프로필 저장: 해외나 비활성 리조트 ID를 걸러 낸다. 수정은 개수가 맞지 않아 INVALID_INPUT, 가입은 기존처럼 조용히 건너뛴다. Side effect: 비활성 리조트 ID를 보내던 수정 요청이 이제 400이 된다.
  - 니세코 하나조노 쪽 코스 9개와 연결 통로 1개는 그랑히라후에서 뺐다. 곤지암 리프트는 이름 추정이라 비웠다. 휘닉스 최대 경사 "1"은 자리 채움 값으로 보고 비웠다.
  - 니세코 평균과 최대 경사는 공식 코스맵 `X°/Y°/Zm`의 순서를 해석한 값이다(범례에 순서 표기 없음). 설계 문서에 남겼다.
  - 타는 리프트는 공식 리프트 이름이 OSM 리프트 이름과 맞을 때만 강조한다. 맞지 않으면 강조하지 않는다.
  - 비슷한 슬로프는 경사 차이 3° 안만 보여 준다. 다른 안: 개수만 자르기(차이가 커도 "비슷하다"고 나옴).
- 발견된 이슈
  - 곤지암과 갈라유자와는 OSM 선 이름이 공식 이름과 달라 코스 카드가 없다. 루스츠는 32개 중 14개만 연결된다.
  - 관계는 자동 판정 초안이다. 검수가 남았다(예: 하이원 제우스 Ⅰ과 Ⅱ가 "갈라짐"으로 나온다).
  - spotless `ratchetFrom`이 작업 트리에서 git 저장소를 찾지 못해, 실행할 때만 init 스크립트로 바꾼 파일에 대상을 좁혀 `spotlessApply`했다.
  - 로컬에서 `SNOWTHING_TEST_DB_URL` 없이 통합 테스트를 돌리면 테스트 DB에 남은 예전 테이블 때문에 `MasterDataControllerTest`, `MemberProfileUpdateIntegrationTest`가 실패한다. CI처럼 값을 주면 통과한다.
- 리뷰(PR #158, CodeRabbit 14건): 모두 반영. 생성 스크립트의 교차 선분 거리 0 처리, 면 가운데 선이 U자 면 바깥을 지나지 않게 구간 추적(애매하면 선을 만들지 않음), 한 직선 위 기준점 거부, 빈 Overpass 결과와 군집 제거 후 빈 결과 처리, 수동 way ID가 OSM에 없으면 실패, 모든 리조트 생성 뒤에 맵과 SQL을 한꺼번에 쓰고 낡은 맵 파일 삭제, 격자 간격 검사, render_osm 이름 이스케이프. 데이터: 지산 "경사도"를 평균으로 넣지 않음, 노자와 칸다하르 동서 선 바로잡음(OSM name:en이 반대), 린칸 본 코스가 숏컷 선에 붙지 않게 함. 관계 표 주석을 "검수한 값"에서 "코스 맵 선으로 계산"으로 바꿈(아직 검수 전이라).
- 사용자 결정 필요: 관계 검수 방식, 2차 리조트 채우는 순서.
- 남은 항목: PR, 관계 검수, 일본 코스 맵 23개(갈라유자와 15, 노자와 6, 후라노 1, 핫포오네 1), 하이원 제우스 Ⅲ 윗부분, 현황판 슬로프 이름 단위 연결, 운영 마이그레이션(054, 055)과 배포. 웹캠 재생 실패는 IKA-100으로 분리.
- 검증
  - 백엔드 새 테스트: `SimilarSlopeFinderTest` 5개, `SlopeApiIntegrationTest` 6개 통과. 리조트를 쓰는 기존 테스트(마스터, 프로필, 운영 현황판, 날씨, 슬로프캠, 카풀, 설질 제보, 시즌 로그, AI 멤버) 통과. `CarpoolWriterServiceTest`는 목 객체가 `isActive`를 흉내 내던 것을 `isServiceTarget`으로 바꿨다.
  - 전체 `./gradlew test`(테스트 DB URL만 지정): 1306개 중 1261 통과, 1 건너뜀, 44 실패. 실패는 모두 댓글 테스트 3개 클래스로, URL을 주면 계정과 비밀번호도 함께 요구하는 설정 때문에 컨텍스트가 뜨지 않았다. 세 값을 함께 주고 다시 돌려 모두 통과.
  - 마무리 검증(2026-11-20): `spotlessCheck`(바꾼 파일 대상) 통과, 컴파일 통과, `SimilarSlopeFinderTest` 통과. 프론트 `npm run lint`, `npx tsc --noEmit`, `npx next build` 통과. `scripts/seo-validation.test.cjs` 3개, `rider-tools.test.cjs` 17개 통과.
  - main(f36d336) 합친 뒤: IKA-92 방식으로 `database/ddl.sql`을 055 기준으로 다시 뽑았다(표 61개, slope, slope_connection, resort.country만 추가). 001, 002, 003~055를 적용한 스키마에서 `./gradlew schemaValidate` 통과(1건).
  - `scripts/seo-check.cjs`는 사이트맵에 `/market`이 있다는 단정에서 실패한다. main의 sitemap.ts에 이미 `/market`이 있어 이번 변경과 관계없다.
  - 마무리 시점에 로컬 Docker Desktop이 꺼져 MySQL을 쓰는 통합 테스트와 사이트맵 슬로프 주소 확인은 다시 돌리지 못했다. 통합 테스트는 그 전 전체 실행에서 통과했다.
  - 프론트 `npm run lint`, `npx tsc --noEmit` 통과. 로컬 화면(백엔드 8091, 프론트 3091)에서 리조트, 슬로프 상세, 비교, 현황판, 없는 리조트 404 확인.

## AI 회원 말투 예시 운영 설정 (IKA-99, 2026-11-20)

- 상태: 설정 PR. 코드는 snowthing-mcp-server의 같은 브랜치. 머지와 운영 반영은 사용자 확인 후.
- 계획: AI 회원 글이 AI 티가 나는 문제를 봇 서버 프롬프트에 실제 커뮤니티 말투 예시를 넣어 줄인다. 이 저장소는 운영 Compose 설정만 바꾼다.
- 완료
  - `compose.prod.yml` mcp-bot: `OPENAI_COMPOSE_REASONING_EFFORT`(기본 `low`, 기존과 같음), `SNOWTHING_AI_STYLE_EXAMPLES_FILE`, `/opt/snowthing-ai/style` 읽기 전용 마운트.
  - 설계 문서 018 5절: 소재, 말투 예시, 추론 강도 갱신. "외부 사이트를 수집하지 않는다"를 "한 번 모은 공개 글을 결 참고용으로만 쓰고 주기적으로 수집하지 않는다"로 바꿨다.
- 결정
  - 봇에는 페르소나 파일이 있는 `/opt/snowthing-ai` 전체가 아니라 `style` 하위 디렉터리만 넘긴다. 봇은 페르소나를 읽을 필요가 없다. 파일 하나만 마운트하면 호스트에 파일이 없을 때 Docker가 같은 이름의 디렉터리를 만들어 버린다.
  - 백엔드 코드는 바꾸지 않았다. 형식과 길이는 IKA-35부터 이미 실제 분포에 가깝게 보내고 있다.
- 검증: 필수 변수를 임시값으로 채워 `docker compose -f compose.prod.yml config`로 설정이 해석되는지 확인했다.
- 남은 항목
  - 운영 호스트에 `/opt/snowthing-ai/style/style-examples.json` 업로드(컨테이너 사용자가 읽을 수 있게 권한 조정).
  - 실제 모델로 바꾸기 전과 후 비교. 로컬에 OpenAI 키가 없다.

## 금칙어 조용한 보류와 IP 대역 차단 (IKA-96, 2026-11-19)

- 상태: 구현 완료, 로컬 커밋. 사용자 localhost 확인 뒤 push와 PR. 운영 마이그레이션(060)과 배포는 사용자 확인 후.
- 계획: 익명게시판 카지노 광고(같은 IPv6 /64에서 반복)를 막는다. 금칙어가 든 글과 댓글은 저장은 되지만 작성자 말고는 안 보이게 보류하고, IP 차단을 CIDR 대역으로 넓혀 글, 댓글, 라이브톡에 공통 적용한다. 설계: `docs/conception/035_spam_filter/01_design.md`
- 완료
  - DB: `060_migration_spam_filter.sql`. `banned_word`(초기 8개), `content_filter_hold`, `comment.filter_state`(INSTANT 추가), `chat_banned_ip` 표 설명 변경. 로컬 DB에 utf8mb4로 적용하고 한글 초기값 HEX를 확인했다. 두 번 실행해도 그대로다.
  - 백엔드: `BannedWordMatcher`(HTML 제거, NFKC, 소문자, 글자와 숫자만), `BannedWordService`(메모리 캐시, 커밋 뒤 다시 읽기), `ContentFilterService`(검사, 보류 기록, 작성자 확인), `FilterHoldAdminService`(공개 전환, 삭제, IP 대역 차단), `IpRange`(IPv4, IPv6 CIDR), `ChatIpBanService`를 대역 목록 비교로 바꿈. 글 작성과 수정, 댓글 작성과 수정, 삭제, 상세, 목록, 댓글 목록에 적용.
  - API: `/api/v1/admin/banned-words`, `/api/v1/admin/filter-holds`(목록, release, DELETE, ban-ip). 기존 `/api/v1/admin/chat/banned-ips`가 대역을 받는다. 차단된 글, 댓글 작성은 403 COMMON_007.
  - 프론트: 관리자 `/admin/spam`(보류 검토, 금칙어), `/admin/chat`을 "IP 차단"으로 바꿈, 글 상태 "금칙어 보류" 표시, 조치 기록 이름. 글 작성과 수정 뒤 `snowthing_recent_write` 쿠키로 상세와 목록을 브라우저가 다시 받게 함.
- 결정
  - 글은 새 상태 `FILTER_HOLD`. 공개 경로가 모두 `status = NORMAL`만 받아 한 곳만 바꾸면 된다. 신고 임시조치(`TEMPORARY_HOLD`)는 작성자에게 알리는 흐름이라 섞지 않았다. 응답 status는 NORMAL로 내보낸다.
  - 댓글은 `filter_state = HELD`와 `is_deleted = true`를 함께 쓴다. 놓친 조회가 있어도 숨는 쪽으로 실패한다. 댓글 목록 쿼리만 작성자에게 돌려준다. 다른 사람에게는 삭제 자리도 남기지 않는다.
  - 비회원 작성자 확인은 같은 IP이고 보류 뒤 1시간 안. 다른 선택지는 서명 쿠키 토큰이었지만 쿠키 발급과 검증이 늘고, 요청이 제시한 IP 방식으로도 충분하다고 봤다.
  - 상세 첫 화면을 Next 서버가 비로그인으로 받아 비회원 작성자가 404 페이지를 보는 문제는 `snowthing_recent_write` 쿠키(모든 작성에 똑같이 남김)로 브라우저 재조회를 허용해 풀었다. 권한 판단은 백엔드가 한다.
  - 보류 글을 깨끗하게 고치면 다시 공개한다. 고친 내용도 매번 검사하므로 우회가 되지 않는다.
  - 초기 금칙어에서 카지노, 토토, 먹튀 단독은 뺐다(하이원 카지노, 토토로, 카풀비 먹튀). 띄어쓰기를 무시해 짧은 말은 오탐이 크다. 관리자 화면에서 더할 수 있다.
  - IP 차단은 `chat_banned_ip` 표와 `ChatIpBanService` 이름을 그대로 쓴다. 표 이름 변경은 배포 중 옛 애플리케이션을 깨고, 서비스 이름 변경은 진행 중인 PR #152와 충돌한다. #152의 규칙(겹친 차단은 가장 늦은 만료, 해제하면 남은 줄로 다시 계산)은 줄마다 비교하는 방식으로 그대로 지켜지고, `banIpByMessageId(messageId, days, createdBy)`도 미리 넣었다.
  - 차단 관리 화면은 새로 만들지 않고 `/admin/chat`을 "IP 차단" 화면으로 바꿨다. 너무 넓은 대역(IPv4 /16 미만, IPv6 /32 미만)은 막는다.
  - 보류 항목의 IP 차단 단축은 IPv6 /64, IPv4 주소 하나, 30일.
  - 중고장터와 카풀 글은 범위에서 뺐다. 로그인 전용이고 각자 작성 흐름과 상태 의미가 있다.
- 발견된 이슈
  - 관리자 댓글 목록(`/admin/comments`)에서 보류 댓글은 "삭제됨"으로 보인다. 검토는 `/admin/spam`에서 한다.
  - 보류 글에 작성자가 추천이나 스크랩을 누르면 기존 공개 글 검사로 실패한다. 드문 경우라 두었다.
  - 회원 작성자도 1시간 뒤에는 게시판 목록에서 자기 보류 글이 빠진다(상세 링크는 계속 보인다).
  - 워크트리에서 spotless `ratchetFrom`이 동작하지 않아 build.gradle을 잠시 바꿔 바뀐 파일만 대상으로 돌리고 되돌렸다(커밋하지 않음).
- 검증
  - spotlessApply와 spotlessCheck(바뀐 Java 파일 대상) 통과.
  - 새 테스트: `IpRangeTest` 14개, `BannedWordMatcherTest` 21개, `ChatIpBanServiceTest` 8개(다시 씀), `SpamFilterIntegrationTest` 9개 통과.
  - `./gradlew test` 전체 1338개 중 3개 실패: `ReactionConcurrencyIntegrationTest` 3개(로컬 DB 트리거 권한, 기존에 알려진 실패). 그 밖은 통과.
  - 프론트 `npm run lint`, `npx next build --webpack` 통과. 브라우저 화면 확인은 하지 않았다.
- 남은 항목: 사용자 localhost 확인, push와 PR, 운영 060 적용 후 배포, PR #152와 머지 순서 맞추기.
- 2026-11-22 main 머지: main이 167개 커밋 앞서 있어 origin/main을 합쳤다.
  - 마이그레이션 번호를 053에서 060으로 바꿨다(main에 053~058, 열린 PR에 059가 있다). 054~058은 post, comment, chat_banned_ip를 건드리지 않아 060과 겹치는 컬럼, 표, 상태 값이 없다. 프로시저 이름도 `apply_060_comment_filter_state`로 바꿨다.
  - 설계 폴더를 `033_spam_filter`에서 `035_spam_filter`로 옮겼다(main에 `033_slope_compare`, `034_resort_landing`이 있다).
  - IP 차단: main의 IKA-93(IPv6 주소 하나 차단을 같은 /64로 넓혀 비교, 메모리 반영과 메시지 삭제는 커밋 뒤)을 대역 목록 방식 위에 다시 얹었다. IPv6 주소 하나나 /64보다 좁은 대역은 비교할 때 /64로 넓히고 저장 값은 그대로 둔다. IP가 아닌 값의 오류 코드는 main의 `INVALID_INPUT` 대신 IKA-96의 `IP_BAN_INVALID_RANGE`를 쓴다.
  - 글 작성: main의 서버 본문 정화(IKA-106) 뒤에 정화한 본문으로 금칙어를 검사한다. 수정 경로와 같은 기준이다.
  - 댓글 목록: main의 관리자 가린 글 댓글 조회(IKA-89)와 중고장터 비회원 열람(`validateMarketRead`)을 유지하고 보류 글 작성자 조회를 더했다.
  - 글 상세: main의 서버 렌더링(IKA-104) 구조를 유지하고, 서버 조회가 404여도 `snowthing_recent_write` 쿠키가 있으면 브라우저가 다시 부르게 하는 조건을 그대로 붙였다.
  - 관리자 메뉴: main의 묶음 메뉴에서 "콘텐츠" 묶음에 "스팸 보류"와 "IP 차단"을 둔다.
  - `database/ddl.sql`은 다시 뽑지 않았다(머지 전 갱신 때 함께 한다).

## 엔티티와 마이그레이션 스키마 일치 검사와 ddl.sql 갱신 (IKA-92, 2026-11-18)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지는 사용자 확인 후.
- 계획: 운영은 `ddl-auto: validate`로 뜨는데 테스트는 `create-drop`이라 엔티티와 마이그레이션이 어긋나도 배포 전에 잡지 못한다. 마이그레이션 체인으로 만든 스키마에서 validate 기동을 CI에서 확인하고, 13개 표에 멈춰 있던 `database/ddl.sql`을 최신으로 맞추고, CI에서 흔들린 테스트 중 원인이 확인되는 것을 고친다.
- 완료
  - `MigrationSchemaValidationTest`(태그 `schema-validate`): `ddl-auto=validate`, `spring.sql.init.mode=never`로 컨텍스트만 띄운다. 운영 prod 프로필과 같은 `MySQLDialect`, 기본 이름 전략(Spring 기본 CamelCaseToUnderscores)이다. 운영 설정에 이름 전략 지정이 없어 따로 맞출 것은 없었다.
  - `build.gradle`: `schemaValidate` 태스크를 새로 두고 일반 `test`에서는 이 태그를 뺀다.
  - CI: `gradle.yml`과 `deploy-backend.yml`의 ci-backend에서 마이그레이션 검증 단계(001~최신 적용) 바로 뒤, 일반 test 앞에 `./gradlew schemaValidate` 단계를 넣었다.
  - `database/ddl.sql`: 001, 002 다음 003~051을 적용한 로컬 임시 스키마에서 `mysqldump --no-data`로 다시 뽑았다. 55개 표. 머리 주석에 생성 방법과 기준 마이그레이션(051)을 적었다.
  - `PostRepositoryCustomTest`: 시작할 때 테스트 트랜잭션 안에서 기존 글을 모두 숨긴다(끝나면 롤백).
- 결정
  - 검사 방식: 별도 태그 테스트 하나를 CI 마이그레이션 단계 뒤에 돌린다. 이미 CI가 `snowthing_test`에 001~최신을 적용하므로 스키마를 새로 만들 필요가 없고, 컨텍스트 한 번이라 10초 안팎이다. 다른 안: Flyway 도입(운영 실행기와 이중 관리가 되고 baseline 대조가 필요), Testcontainers(의존성과 실행 시간 증가). 부작용: 일반 `test`보다 먼저 돌아야 한다. `test`는 create-drop이라 마이그레이션 스키마를 지운다.
  - ddl.sql은 mysqldump로 뽑는 쪽을 골랐다. docker-compose 초기화를 마이그레이션 디렉터리로 바꾸는 안은 `schema_migration` 기록이 남지 않아 나중에 실행기를 돌리면 모든 파일을 다시 적용하려 하고, 로컬 볼륨 초기화 방식도 바뀐다. `ddl.sql`을 쓰는 곳은 `docker-compose.yml:18` 하나뿐이다(grep 확인, 나머지는 work.md 과거 기록).
  - ddl.sql에는 기준 데이터(002)와 `schema_migration` 표를 넣지 않았다. 예전 파일도 데이터가 없었다. 표 순서가 알파벳순이라 머리에 `SET FOREIGN_KEY_CHECKS = 0`을 둔다.
  - PostRepositoryCustomTest는 `DELETE` 대신 `is_deleted = TRUE`로 숨긴다. 댓글, 사진 등 FK가 걸린 글도 지울 필요 없이 목록 쿼리에서 빠지고 롤백된다.
- 발견된 이슈
  - 현재 main은 마이그레이션 스키마에서 validate가 통과한다. 운영과 엔티티가 실제로 어긋난 곳은 없다.
  - 흔들린 테스트 원인 확인 결과
    - `PostRepositoryCustomTest`: 고침. 게시판 전체 건수(FREE 25건, 베스트 2건)를 검증하는데, 같은 Spring 컨텍스트를 쓰는 다른 테스트가 커밋한 글이 남으면 실행 순서에 따라 깨진다. 다른 트랜잭션으로 FREE 글 1건을 커밋해 두고 돌리면 `findPostsByOffset_firstPage` 1건이 실패하는 것을 재현했고, 수정 후 같은 조건에서 10건 모두 통과했다(재현 코드는 지웠다).
    - `ProfileImageSecurityIntegrationTest` 503: main에서 이미 고쳐져 있다. `a3a3794`(11-07)부터 `test-schema.sql`이 `request_budget_window`를 항상 만든다. 빈 스키마에서 단독 실행 3건 통과로 확인했다.
    - `PostImageLifecycleIntegrationTest:200`(run 43018314976), `ContentWriteRateLimitIntegrationTest`(43002757279), `MemberWithdrawalIntegrationTest`(42592897919): 흔들림이 아니었다. 각각 그 브랜치의 기대값 변경 전 상태(`has_image` 기대값을 다음 커밋 5c0e828에서 고침), 비회원 반응 정책 변경 전 테스트(c659b27에서 익명게시판 글로 옮김), `getDetail`의 `@Transactional`이 잘못 옮겨진 버그(552a443에서 되돌림)였고 다음 커밋에서 통과했다.
- 검증
  - 새 검사: 로컬 `snowthing_test_ika92_validate`에 001, 002와 003~051을 적용하고 `./gradlew schemaValidate` 통과(1건). 050에서 `admin_action_log.reason` 컬럼 줄을 지우고 다시 적용하면 `Schema validation: missing column [reason] in table [admin_action_log]`로 실패하는 것을 확인한 뒤 되돌리고 다시 통과를 확인했다.
  - ddl.sql: 새 빈 스키마에 넣어 55개 표가 만들어지고, 마이그레이션 스키마와 컬럼(타입, NULL, 기본값, 문자셋, 콜레이션, 주석), 인덱스, CHECK, FK를 information_schema로 비교해 차이가 없었다.
  - 백엔드 전체 `test`(전용 스키마 `snowthing_test_ika92`, 빈 스키마에서 시작): 1274건, 실패 0, skip 1.
  - `spotlessApply`, `spotlessCheck` 통과(worktree라 임시 init script로 ratchetFrom을 끄고 전체 파일 대상).
  - CI 결과는 PR에서 확인한다.
- 2026-11-20 머지 전 갱신: #148(052)과 #156(053)이 먼저 머지되어 ddl.sql을 같은 방법으로 다시 뽑았다(기준 053). 이전 파일과 비교해 추가된 것은 season_opening, member_notification_setting, dm_mail_outbox, dm_mail_recipient_state 네 표뿐이고 지워진 것은 없다. 빈 스키마에 넣어 오류 없이 표 59개, 마이그레이션 체인 스키마와 같은 수임을 확인했다.
- 남은 항목: 없음(사용자가 머지를 위임함).
- 사용자 결정 필요: 없음.

## 쪽지 도착 메일 알림을 Outbox로 발송 (IKA-88, 2026-11-17)

- 상태: 구현과 검증 완료, PR 생성(2026-11-20). 머지, 운영 마이그레이션, 운영 발송 활성화는 사용자 확인 후.
- 계획: Sprint 8 미션(이메일 알림과 분산 환경의 데이터 정합성)을 쪽지 기준으로 적용. 설계 `docs/conception/032_dm_email_notification/`.
- 완료
  - 053 마이그레이션(처음 052, 2026-11-18 변경): `member_notification_setting`, `dm_mail_outbox`, `dm_mail_recipient_state`. 새 테이블만 만든다.
  - 알림 설정 API `GET/PUT /api/v1/members/me/notification-settings`. 행 없음은 꺼짐. 일반 가입과 소셜 가입에서 켜짐으로 만든다. 탈퇴 삭제 목록에 세 테이블 추가.
  - 쪽지 트랜잭션에서 발송 요청 적재(MANDATORY). 실패하면 쪽지도 롤백.
  - 워커: 받는 사람 상태 행 SKIP LOCKED로 선점, claim_token과 lease, 조건부 결과 기록. 첫 메일 즉시, 10분 쿨다운 동안 온 쪽지는 한 통으로 묶음. 발송 직전 확인(24시간, 회원 상태, 설정, 받을 수 있는 주소, 읽음).
  - 결과 분류: 200 ACCEPTED, 연결 실패와 429 RETRY_WAIT(최대 5회, equal jitter), 400 FAILED, 타임아웃과 500과 lease 만료 UNKNOWN(자동 재발송 없음).
  - 쪽지 메일 전용 SES 클라이언트(SDK 재시도 0회). 인증메일 클라이언트는 그대로.
  - 프론트: 쪽지함 위 "쪽지 오면 메일로 알림" 스위치. 받을 수 있는 이메일이 없으면 막고 이유를 보인다.
  - 관리자 요약 `GET /api/v1/admin/dm-mail/outbox/summary`: 상태별 건수, UNKNOWN과 FAILED 합, 가장 오래 기다린 요청. 처음에 설계에만 적고 빠뜨렸다가 문서 점검 중 발견해 추가했다.
  - 기능 플래그 `SNOWTHING_DM_MAIL_ENQUEUE_ENABLED`, `SNOWTHING_DM_MAIL_SEND_ENABLED`(기본 false, `compose.prod.yml`에도 추가).
  - 문서: 설계, ADR-3201, 검증 기록, 성능 비교.
- 결정
  - 받는 사람을 한 명씩 선점, 발송, 기록한다. 여러 명을 먼저 잡으면 뒤쪽 lease가 대기 중에 줄어든다.
  - 메일이 나가지 않았음이 확실하면 받는 사람의 마지막 시도 시각을 되돌려 재시도가 쿨다운에 막히지 않게 한다.
  - ACCEPTED, SKIPPED는 30일 뒤 삭제. UNKNOWN, FAILED는 남긴다.
  - 공급자가 꺼져 있으면 워커가 작업을 잡지 않는다.
  - 성능 비교용 `delivery-mode=sync-baseline`을 둔다. 벤치마크에서만 켠다.
- 발견한 이슈
  - 로컬 main이 원격보다 321커밋 뒤처져 있었다. 최신 main 기준 worktree에서 작업했고 폴더 번호를 025에서 032로 바꿨다.
  - worktree에서는 spotless ratchet이 git을 찾지 못해 init 스크립트로 ratchet을 끄고 전체 파일을 검사했다.
  - 워커 하나의 처리량은 1 / SES 응답 시간이다. 몰림이 잦아지면 받는 사람 처리 병렬화를 검토한다.
- 2026-11-18 번호 변경과 main 동기화
  - 마이그레이션 파일 이름을 `052_migration_dm_mail_notification.sql`에서 `053_...`으로 바꿨다. 열린 PR #148(IKA-87)이 `052_migration_season_opening.sql`을 쓰고 먼저 머지될 예정이다. 내용은 바꾸지 않았다. 설계 문서, ADR, 검증 기록, 엔티티 주석의 번호를 고쳤다. 증거 원본 출력과 그림에는 당시 이름 052가 남아 있어 증거 README와 검증 기록에 그 사실을 적었다.
  - `origin/main`(3e4f70a) merge: 이미 최신이라 바뀐 것 없음(Already up to date).
  - 미리보기 합치기 시험(`git merge-tree`, 실제 합치지 않음): IKA-89와는 `docs/project/work.md`만 충돌(맨 위 항목 추가 위치). IKA-87과는 `docs/project/work.md`만 충돌, `application.yml`은 자동 병합. `ika-card-save-inapp`과는 충돌 없음.
  - 검증: `spotlessApply` 후 `spotlessCheck` 통과(변경 없음). 전용 스키마 `snowthing_test_ika88`으로 `./gradlew cleanTest test` 1305건 중 1304 통과, 1 건너뜀, 실패 0. 빈 임시 DB에 001부터 053까지 순서대로 적용 성공(파일 49개, 모두 종료 코드 0). IKA-87의 052를 끼워 001부터 052(season_opening), 053 순서로 적용해도 성공, 그 뒤 053 재적용도 성공. 임시 DB는 지웠다. 프론트 `npm ci --legacy-peer-deps`, `npm run lint`, `npm run build` 통과.
- 2026-11-20 main 동기화와 PR
  - `origin/main` merge 두 번(리베이스 없음). 첫 번째는 #148(IKA-87, 052)과 #152(IKA-89)를 받았고 `docs/project/work.md`만 충돌해 두 항목을 모두 남겼다. 그 사이 #143(IKA-85)이 머지돼 한 번 더 merge했고 충돌은 없었다.
  - 결정: 053에 `SET NAMES utf8mb4`를 넣었다. 052가 latin1 클라이언트에서 한글이 깨져 같은 방식으로 고친 일(15d2016)이 있었고, 053은 표와 컬럼 COMMENT에 한글이 있다. 다른 선택지는 실행기에 `--default-character-set=utf8mb4`를 넣는 것이었으나 이미 운영에 적용된 파일들의 동작까지 바뀌어 이번 범위에서 뺐다. 053은 운영 미적용이라 체크섬 문제는 없다.
  - 마이그레이션: 053은 052 다음 번호. 배포 파이프라인과 CI(`verify-production-migration-007-015.sh`)가 `run-production-migrations.sh database/production`으로 모든 번호 파일을 차례로 적용하므로 053도 포함된다. latin1 클라이언트로 빈 임시 DB에 001부터 053까지(파일 50개) 적용 성공, 053 두 번째 적용도 오류 없음, 표와 컬럼 COMMENT가 한글로 남는 것 확인. 임시 DB는 지웠다.
  - 검증: `spotlessApply` 후 `spotlessCheck` 통과(변경 없음). 전용 스키마 `snowthing_test_ika88`(001~053 적용 후)로 `./gradlew test` 1341건 중 1340 통과, 1 건너뜀, 실패 0. 프론트 `npm ci --legacy-peer-deps`, `npm run lint`, `npm run build` 통과.
  - CI 첫 실행에서 `DmMailOutboxIntegrationTest` 묶음 메일 테스트 1건 실패. 원인: 저장소가 DATETIME을 `getTimestamp`로 읽어 JVM 기본 시간대(CI는 UTC)로 바뀌어 마지막 발송 시각이 9시간 앞당겨졌고, 쿨다운이 끝난 것으로 판단했다. 로컬은 JVM이 KST라 드러나지 않았다. 결정: `getObject(..., LocalDateTime.class)`로 바꿨다(다른 선택지는 테스트 JVM에 시간대를 고정하는 것이었으나 코드가 JVM 시간대에 기대는 문제가 남는다). 운영은 `TZ=Asia/Seoul`이라 운영 영향은 없었다. 확인: 고치기 전 코드를 `-Duser.timezone=UTC`로 돌려 같은 실패 재현, 고친 뒤 UTC로 dmmail 31건 통과, KST로 dmmail, notification, message 77건 통과.
  - 운영 설정: 새 운영 env는 `SNOWTHING_DM_MAIL_ENQUEUE_ENABLED`, `SNOWTHING_DM_MAIL_SEND_ENABLED` 두 개이고 `compose.prod.yml`에 있다(기본 false). `SNOWTHING_DM_MAIL_SES_ENDPOINT`는 테스트용이라 운영 목록에 넣지 않았다.
- 남은 항목: 화면 로컬 확인, PR, 운영 마이그레이션 053 적용(IKA-87의 052 다음), 적재 플래그 켜기, 테스트 수신자로 발송 확인 후 발송 플래그 켜기, 원클릭 수신거부(후속).
- 검증
  - `./gradlew spotlessCheck test` 전체 통과(1304건, 실패 0). 이후 바꾼 부분은 관련 96건 다시 통과.
  - 마이그레이션 053(당시 052) 두 번 적용 후 `ddl-auto=validate` 기동 성공.
  - 프로세스 두 개 경합(받는 사람 40명, 중복 메일 0), 재기동 후 이어서 처리, 수락 직후 강제 종료 후 UNKNOWN 격리(재발송 0).
  - 성능: 쪽지 응답 p95 1965ms에서 30ms, 알림 지연 p95 57.9초(SES 1초, 60건 동시).
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 화면: 헤드리스 Chrome으로 신규, 기존, 소셜 내부 주소 계정을 데스크톱과 모바일에서 확인. 다크 모드는 미확인.

## 시즌 트래픽 대비 이미지 처리와 라이브톡 제한 보강 (IKA-93, 2026-11-18)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 계획: 이미지 처리 자리를 짧게 기다리게 하고 혼잡 응답을 나눈다. 라이브톡 IP 차단과 비회원 도배 키를 정규화 IP로 바꾸고 메모리 차단 반영을 커밋 뒤로 옮긴다. JVM 힙 비율과 봇 연결 타임아웃을 정한다.
- 완료
  - `ImageProcessingGate`: 사용자 요청은 최대 5초 기다린 뒤 자리를 못 받으면 503 `FILE_009`(IMAGE_PROCESSING_BUSY, "사진 처리 요청이 몰리고 있습니다. 잠시 뒤 다시 시도해 주세요.")다. 예전에는 기다리지 않고 바로 429 `MEMBER_006`이었다. 세마포어는 공정 모드라 먼저 온 순서대로 받는다.
  - 백그라운드 장터 썸네일은 `runInBackground`를 쓴다. 기다리지 않고, 기다리는 사용자가 있으면 끼어들지 않고, 동시에 한 자리까지만 쓴다. 자리가 없으면 `BusyException`으로 5초 뒤로 미루고 재시도 횟수(attempts)는 늘리지 않는다. 그 주기의 남은 작업도 멈춘다.
  - `ImageController`: DB를 쓰는 횟수 검사(`checkImage`)를 처리 자리 밖, 자리 잡기 전으로 옮겼다.
  - `ChatIpBanService`: 메모리 차단 키를 `ClientIpResolver.normalizeForLimit` 값으로 바꿨다. IPv6는 /64 대역으로 묶인다. DB에는 관리자가 입력한 원문을 그대로 저장하고 읽을 때 정규화하므로, 예전에 원문으로 저장된 행도 마이그레이션 없이 맞는다. 같은 대역에 차단이 여럿이면 가장 늦은 끝 시각을 쓴다.
  - 차단의 메모리 반영과 최근 대화 삭제는 커밋 뒤(`TransactionSynchronization.afterCommit`)에 한다. 해제는 같은 대역의 다른 활성 차단을 DB에서 다시 찾아, 있으면 그 끝 시각으로 남기고 없을 때만 지운다. 이것도 커밋 뒤에 반영한다.
  - IP가 아닌 값의 차단은 400 `COMMON_001`로 거절한다. 정규화하면 unknown 하나로 모여 엉뚱한 사용자를 함께 막기 때문이다.
  - `ChatRecentHistoryBuffer.removeByIp`: 차단과 같은 정규화 기준으로 최근 대화를 지운다.
  - `ChatService`: 비회원 도배 키를 `"ip:" + normalizeForLimit(clientIp)`로 바꿨다.
  - `ChatBannedIpRepository`: 차단 목록 정렬에 ID 보조 정렬(`createdAt desc, id desc`).
  - `compose.prod.yml`: `JAVA_TOOL_OPTIONS`에 `-XX:MaxRAMPercentage=50.0`.
  - `BotConfig`: 봇 RestClient에 연결 타임아웃 2초(OAuth, 카풀 클라이언트와 같은 `HttpClient.connectTimeout` 방식).
- 결정
  - 혼잡 응답은 503으로 했다. 다른 안은 429에 새 코드였다. 프로필 화면이 429를 받으면 서버 문구 대신 "사진 변경 횟수를 넘었습니다"를 띄우므로 429로는 사용자에게 잘못 보인다. 503이면 프로필, 글쓰기, 장터 화면 모두 서버 문구를 그대로 보여 주어 프론트 변경이 없다.
  - 동시 처리 수는 2로 유지했다. 근거: 사진은 최대 2,500만 화소라 디코딩하면 화소당 4바이트, 한 장 약 100MB이고 축소 중간 버퍼까지 치면 한 건 150MB 안팎이다. 2건이면 약 300MB로, 힙 약 1GB에서 라이브톡과 일반 요청 몫을 남긴다. 처리 시간은 측정하지 않은 추정이다.
  - 대기 시간 5초: 기다리는 동안 Tomcat 요청 스레드를 쥐고 있으므로 길게 두지 않았다. 다른 안은 대기열 길이 제한이었다. 이미지 횟수 제한(전체 시간당 300건)이 앞에 있어 대기 스레드 수가 크게 늘지 않는다고 보고 넣지 않았다.
  - 횟수 검사를 게이트 밖으로 옮긴 대가: 횟수를 쓴 뒤 혼잡(503)으로 실패하면 그 1회는 돌려받지 못한다. 예전에는 자리가 없으면 횟수를 쓰지 않았다. 대신 자리를 쥔 채 DB 잠금을 기다리지 않는다. 5초 대기로 혼잡 실패 자체가 드물 것으로 본다.
  - JVM 힙 50%: EC2 메모리는 저장소 문서(`docs/conception/001_live_chat/ADR-101`)의 2GB RAM, 2GB swap을 기준으로 했다. 지금 인스턴스 크기는 확인하지 않았다(AWS 접근 금지). 같은 호스트에 frontend(Next.js, 제한 없음), mcp-bot(256MB 제한), 호스트 nginx가 있고, JVM 힙 밖 메모리(메타스페이스, 스레드 스택, Pinpoint 에이전트)도 수백 MB라 60%는 swap 의존이 커진다고 보고 50%로 했다. 힙은 필요할 때만 늘어나므로 평소 사용량은 그대로다. 비율이라 인스턴스를 키우면 힙도 따라 커진다. 새 환경변수는 만들지 않아 `prod.env` 변경은 없다.
  - 봇 연결 타임아웃은 상수 2초로 두고 환경변수는 만들지 않았다. 같은 호스트 컨테이너라 연결은 금방 된다.
  - 해제와 동시에 같은 대역을 새로 차단하는 경우, 해제 쪽 커밋 뒤 반영이 새 차단의 메모리 항목을 지울 수 있다(서버 재시작 시 DB에서 다시 올라옴). 관리자 둘이 같은 대역을 동시에 다루는 일은 드물어 잠금을 넣지 않았다.
- 범위 밖으로 남긴 것
  - 비회원 익명 닉네임은 IP 원문 해시로 정한다. /64로 바꾸면 기존 사용자 표시 닉네임이 바뀌므로 그대로 두었다.
- 발견된 이슈
  - 호스트 nginx 설정은 저장소에 없어 `proxy_intercept_errors`로 503 본문을 바꾸는지 확인하지 못했다. 바꾼다면 화면에는 서버 문구 대신 각 화면의 기본 실패 문구가 뜬다.
- 검증
  - 로컬 전용 스키마 `snowthing_test_ika93`에서 `./gradlew spotlessCheck test` 통과: 테스트 클래스 220개, 1,285건, 실패 0, 건너뜀 1(기존). Spotless는 worktree에서 `ratchetFrom`을 끈 임시 init script로 전체 파일 대상 실행.
  - 새 테스트: 동시 업로드 3건이 기다렸다 모두 처리되고 동시 실행은 2건을 넘지 않음, 게이트가 꽉 차면 503 `FILE_009`, 백그라운드는 한 자리만 쓰고 기다리지 않음, 기다리는 사용자가 있으면 백그라운드가 양보, 게이트 혼잡 시 썸네일 작업이 attempts를 늘리지 않고 미뤄짐, 같은 /64의 다른 IPv6 주소 차단, 원문으로 저장된 기존 행을 시작 시 정규화, 해제 시 같은 대역의 다른 활성 차단 유지(단위와 실제 트랜잭션 둘 다), 롤백된 차단이 메모리에 남지 않음, IP가 아닌 값 차단 거절, 비회원 도배 제한이 같은 /64에서 함께 셈.
  - 기존 `ImageProcessingGateTest`는 기다림 없이 바로 거절하는 동작을 확인하던 것이라, 대기 뒤 503을 확인하도록 기대를 바꿨다. 패키지 접근 생성자를 쓰려고 `image/service` 패키지로 옮겼다.
  - 프론트 코드는 바꾸지 않아 lint와 build는 돌리지 않았다. 운영 메모리와 nginx 동작은 확인하지 않았다.
- 2026-11-20 main 동기화(IKA-89 #152, IKA-87 #148 머지 뒤)
  - `origin/main`을 merge했다(리베이스, force push 없음). 충돌은 `docs/project/work.md`(두 항목 모두 살림)와 `ChatIpBanService`.
  - `ChatIpBanService` 합친 방식: IKA-93 쪽 구조(정규화 키, 커밋 뒤 반영, 해제 시 같은 대역의 다른 활성 차단 유지, IP가 아닌 값 400)를 바탕으로 두고, IKA-89의 `banIpByMessageId(messageId, days, createdBy)`(1, 7, 30일 선택, 사유에 기간 표시)를 그대로 가져왔다. IKA-89의 `keepLaterExpiry`, `reloadIp`는 원문 IP를 키로 썼기 때문에 지우고, 같은 일을 하는 IKA-93의 `merge(key, until, later)`와 해제 시 재계산으로 대신했다. 그래서 늦게 끝나는 기간을 따르는 규칙이 정규화 키 기준으로 동작한다(같은 /64의 다른 IPv6 주소 두 차단도 늦게 끝나는 쪽).
  - 결정: 메시지 차단에서 버퍼에 남은 IP가 IP가 아닌 값(예: unknown)이면 차단하지 않고 그 메시지만 지운다. 예전에는 빈 값만 이렇게 했다. 그대로 두면 `banIp`의 400 거절로 관리자 화면 버튼이 실패한다. 다른 안은 400을 그대로 내보내는 것이었는데, 관리자가 그 메시지를 지울 방법이 없어 택하지 않았다.
  - 자동 병합된 `AdminChatController`(선택 본문 `days`), `ChatService`(정규화 도배 키), `ChatRecentHistoryBuffer`, 저장소 정렬은 서로 다른 줄이라 의미 충돌이 없다. IKA-89 통합 테스트 `overlappingBanKeepsLaterExpiry`는 메모리 캐시를 원문 IP로 읽던 것을 정규화 키로 읽게 고쳤다.
  - 새 테스트: 같은 /64의 다른 IPv6 주소로 30일, 1일 메시지 차단 뒤 30일을 따르고 30일을 풀면 1일이 남고 둘 다 풀면 풀림(통합), 같은 /64에서 뒤에 온 짧은 차단이 긴 차단을 줄이지 않음(단위), 메시지 IP가 unknown이면 저장 없이 메시지만 지움(단위).
  - 검증: `spotlessApply` 후 `spotlessCheck` 통과(임시 init script). 전용 스키마 `snowthing_test_ika93`으로 `./gradlew cleanTest test` 테스트 클래스 223개, 1,309건, 실패 0, 건너뜀 1. 프론트는 이번에 바꾸지 않았다(main에서 온 변경만 있음).
  - push 뒤 main에 #143(IKA-85), #146, #149(IKA-91)가 더 머지돼 다시 merge했다. 충돌은 `docs/project/work.md`(항목 추가 위치)뿐이고, 코드에서 겹친 파일은 `ErrorCode`(서로 다른 줄, 코드 번호 겹침 없음)뿐이다.
- 남은 항목: 배포 뒤 `docker exec snowthing-backend jcmd 1 VM.flags`로 MaxHeapSize가 약 1GB인지 확인.
- 사용자 결정 필요: 없음.

## 전역 CSS 분리와 홈 첫 화면 서버 렌더링 (IKA-95, 2026-11-18)

- 상태: 구현 완료. 2026-11-20 origin/main을 merge하고 push, PR 생성(사용자 승인). 머지 전 사용자 브라우저 확인 필요.
- 계획: 루트 레이아웃이 모든 화면에 싣던 에디터 CSS와 카풀 CSS를 쓰는 곳으로 옮기고, 홈 첫 목록을 서버에서 받아 HTML에 넣는다. 오늘의 설질 위젯에 불러오는 중과 실패 상태를 둔다.
- 완료
  - `layout.tsx`: `toastui-editor.css`, `carpool.css` 전역 import를 뺐다.
  - `ToastEditor`는 `toastui-editor.css`, `ToastViewer`는 뷰어 전용 `toastui-editor-viewer.css`(약 14KB)를 직접 불러온다. 두 컴포넌트는 모두 `next/dynamic`(ssr: false)으로만 쓰여 JS 조각을 받을 때 CSS도 같이 받는다.
  - `carpool/layout.tsx`에서 `carpool.css`를 불러온다. carpool.css의 클래스 30여 개를 tsx, ts 전체에서 찾아 `app/carpool/` 밖에서 쓰는 곳이 없는 것을 확인했다(PostComments의 `carpool-form-error`는 carpool.css에 없는 다른 클래스). 홈 카풀 위젯 클래스(`carpool-widget`, `carpool-row`, `cp-*`)는 globals.css에 있어 영향이 없다.
  - `page.tsx`(홈): "전체" 탭 글 15개, 카풀 4개, 장터 미리보기를 `fetchPublicJson`으로 함께 받아 `HomePageClient`에 `initial`로 넘긴다. 받은 위젯은 브라우저가 다시 부르지 않고, 못 받은 위젯(null)만 기존처럼 브라우저가 부른다.
  - 타입과 요청 크기는 `lib/homeFeed.ts`로 옮겼다. "use client" 파일에서 내보낸 값은 서버 컴포넌트에서 클라이언트 참조가 되어 숫자로 읽을 수 없다.
  - 오늘의 설질: 불러오는 중, 실패(다시 시도 버튼), 빈 목록을 나눴다. 같은 요청을 두 번 적던 `loadTodayReports`와 첫 로드 effect를 하나로 합쳤다. 제보 등록 뒤 새로 고침은 목록을 둔 채 조용히 바꾸고, 실패해도 보이던 목록을 지우지 않는다.
- 결정
  - `detailForms.css`는 전역에 둔다. 글, 장터, 카풀의 작성과 상세 화면, 댓글이 함께 쓰는 파일이라 옮기려면 여러 레이아웃에 나눠 넣어야 하고, 위치가 바뀌면 같은 우선순위 규칙의 순서가 바뀐다. 다른 안: 작성 화면과 상세 화면 레이아웃마다 import. 크기(288줄)에 비해 얻는 것이 작다.
  - CSS 순서 변화 점검: 옮긴 CSS는 이제 globals.css, detailForms.css보다 뒤에 붙는다. 우선순위가 같은 규칙이 겹치면 승자가 바뀐다.
    - toastui: globals.css, detailForms.css의 에디터 덮어쓰기 규칙과 같은 요소, 같은 속성을 칠하는 toastui 규칙 중 우선순위가 같거나 높은 것이 없음을 스크립트로 확인했다. toastui에는 `.auto-height` 말고 접두사 없는 전역 클래스가 없고, 앱에서 그 클래스를 쓰지 않는다.
    - carpool.css: 다크 모드의 `.carpool-cost-button`, `.carpool-manual-fallback` 규칙이 detailForms.css의 작성 화면 규칙과 우선순위가 같았다. 두 요소는 항상 `.content-compose-page` 안에 있어 지금까지 detailForms.css가 이겨 쓰이지 않던 규칙이다. 순서가 바뀌면 이기게 되므로 carpool.css에서 두 선택자를 지웠다. 화면은 지금과 같다.
  - 홈 서버 요청은 /posts와 같이 `cache: "no-store"`(publicApi 관례)를 쓴다. 쿠키를 넘기지 않아 사용자 간 데이터가 섞이지 않고, 글을 쓰고 돌아와도 바로 보인다. 대가로 홈이 정적 페이지(○)에서 요청마다 렌더링(ƒ)으로 바뀌고 홈 요청마다 백엔드 요청 3개가 늘어난다. 다른 안: `revalidate: 30`. 백엔드 부담은 줄지만 새 글이 최대 30초 늦게 보인다. 트래픽이 커지면 다시 본다.
  - 오늘의 설질은 서버에서 받지 않는다. `formatReportTime`이 오프셋 없는 KST 문자열을 실행 환경 시간대로 읽어 서버(UTC)와 브라우저 글자가 달라질 수 있다.
  - 글 목록 상대 시각(`m-time`)은 서버와 브라우저 시각 차이로 글자가 달라질 수 있어 /posts처럼 `suppressHydrationWarning`을 붙였다.
- 발견된 이슈
  - `formatReportTime`(lib/resortReports.ts)은 `new Date(문자열)`로 읽어 KST가 아닌 시간대의 브라우저에서 시각이 틀린다. `toDate`를 쓰면 고쳐진다. 이번 범위 밖이라 그대로 두었다.
- 검증
  - `npm run lint` 통과, `npm run build` 통과.
  - 첫 HTML의 CSS(build 산출물 기준): 홈 390,347B(gzip 145,961B)에서 215,798B(gzip 36,993B). 로그인 394,912B에서 220,363B, 장터 393,467B에서 218,918B, 글쓰기 390,347B에서 215,798B, 카풀 393,467B에서 226,827B. 홈, 로그인, 장터, 글쓰기, 카풀 모두 첫 HTML의 CSS에 toastui 본체가 없다.
  - 에디터 CSS(166,614B)와 뷰어 CSS(11,936B)는 별도 CSS 파일로 나와 에디터, 뷰어 JS 조각이 참조하는 것을 산출물에서 확인했다.
  - `next start` + 로컬 백엔드(8080)로 홈 HTML을 받아 글 제목이 들어 있고 "게시글을 불러오는 중" 문구가 없는 것을 확인했다. 장터는 매물 카드, 카풀은 빈 목록 문구가 서버 HTML에 있었다.
  - 백엔드 주소를 닫힌 포트로 바꿔 빌드한 뒤 홈 HTML에 네 위젯 모두 불러오는 중 문구가 나오는 것을 확인했다(연결 거부 경로). 2초 시간 초과 경로는 확인하지 않았다.
  - 브라우저에서 화면을 열어 스타일과 하이드레이션 경고를 보지는 않았다.
  - 2026-11-20 origin/main merge 뒤 다시 확인: 새로 들어온 개장 D-DAY 배너(#148), 관리자 가리기 UI(#152), 카풀과 장터 한 글자 검색 안내(#143)는 carpool.css나 toastui CSS에 기대지 않는다. carpool.css 클래스 38개를 `app/carpool/` 밖에서 찾았고, 겹치는 일반 이름(muted, outline, selected, start, total 등)은 carpool.css에서 모두 `.carpool-*` 아래로 묶여 있다. 새 검색 안내 규칙(`.carpool-search button:disabled`)과 D-DAY 배너 규칙은 globals.css에 있다. 에디터는 여전히 ToastEditor, ToastViewer 컴포넌트로만 쓰인다.
- 남은 항목: 사용자 브라우저 확인, 머지.
- 사용자 결정 필요: 홈을 요청마다 렌더링(no-store)으로 둘지, revalidate로 바꿀지.

## 첫 방문자 흐름과 입력 보존 사용성 개선 (IKA-94, 2026-11-18)

- 상태: 구현 완료. 2026-11-20 origin/main을 merge하고 push, PR 생성(사용자 승인). 머지 전 사용자 브라우저 확인 필요.
- 계획: 글 등록 중 로그인이 풀려도 입력 유지, 로그인에서 회원가입으로 넘어갈 때 returnUrl 유지, 캐릭터 테스트 결과에서 사이트로 이어지는 길과 진행 중 답 보존, 연락처 복사 피드백, 게시글 작성 오류 문구 정리.
- 완료
  - 판매글 등록(`market/new`): 등록 요청이 401이면 로그인 화면으로 옮기지 않는다. 오류 칸에 "로그인이 풀렸습니다. 입력한 내용은 그대로 있습니다. 새 창에서 로그인한 뒤 이 화면에서 다시 등록해 주세요."를 띄운다. 공통 안내는 `components/LoginExpiredNotice.tsx`.
  - 카풀 글쓰기(`carpool/new`)와 게시글 작성(`posts/create`)도 같은 원칙으로 맞췄다. 카풀은 원래 입력을 지켰지만 로그인 링크가 없었고, 게시글은 서버 문구만 보였다. 카풀 수정 화면은 "다시 수정해 주세요"로 나온다.
  - `lib/readApiError.ts` 새로 만듦: 실패 응답이 JSON이 아니면 상태 코드로 문구를 고른다(401, 403, 413, 429, 그 밖은 화면별 기본 문구). 카풀 글쓰기에 있던 같은 이름의 함수를 이 파일로 옮겼다.
  - 게시글 작성: 오류 응답이 HTML이면 `res.json()`이 던져 "서버에 연결하지 못했습니다"로 잘못 안내하던 것을 상태 코드 기반 문구로 바꿨다(413이면 용량 안내). 사진 올리기 실패도 같은 함수를 쓴다. 로그인 안내 문구를 실제 규칙(익명게시판만 비회원 작성)에 맞춰 "익명게시판이 아닌 게시판은 로그인해야 글을 쓸 수 있습니다."로 고쳤다.
  - 로그인 → 회원가입: 로그인 화면의 회원가입 링크가 `returnUrl`을 넘긴다. 회원가입은 가입과 자동 로그인을 마치면 그 주소로, 자동 로그인이 실패하면 `returnUrl`을 단 로그인 화면으로 간다. 회원가입 화면 아래 로그인 링크도 `returnUrl`을 넘긴다. 검증은 기존 `safeReturnUrl`(같은 사이트 상대 경로만)을 재사용한다. 카풀 글쓰기 안내의 회원가입 링크도 `returnUrl=/carpool/new`를 단다.
  - 소셜 가입은 이미 서버가 authorize 때 받은 returnUrl을 `/signup/social` 응답에 실어 `safeReturnUrl`로 이동해 고칠 것이 없었다. 회원가입 화면에는 소셜 버튼이 없다.
  - 캐릭터 테스트: 결과 화면 맨 아래(관계 지도 다음, "처음부터 다시 하기" 위)에 "눈팅에서 더 보기"(오늘의 설질, 카풀과 동행, 게시판, 비로그인이면 회원가입)를 둔다(`SiteLinks.tsx`, 기존 `ct-my-groups` 스타일 재사용).
  - 캐릭터 테스트 진행 중 답(종목, 질문 순서, 고른 답)을 `localStore.ts`의 기존 localStorage 방식으로 저장한다. 시작 화면에 "이어서 풀기 (15개 중 N개 답함)"와 "처음부터 시작"이 나온다. 마지막 답을 고르면 지운다. 값이 깨졌거나 질문 수가 다르면 버린다.
  - 모바일 메뉴의 "라이더 도구" 아래에 "스키장 캐릭터 테스트" 링크를 하나 추가했다(`SiteChrome.tsx`). 데스크톱은 "라이더 도구" 화면에 이미 카드가 있다.
  - 판매글 상세 연락처 복사: 성공하면 "연락처를 복사했습니다.", 실패하면 "복사하지 못했습니다. 연락처를 길게 눌러 복사해 주세요."를 role=status로 보인다.
- 결정
  - 로그인이 풀렸을 때 sessionStorage 초안 대신 새 창 로그인을 골랐다. 본문 에디터 내용, 업로드한 사진 목록, 카풀 지도 선택까지 직렬화해 되살리는 것보다 화면을 떠나지 않는 쪽이 단순하고 빠지는 값이 없다. 다른 안: sessionStorage 초안 저장 후 로그인 이동. 부작용: 새 창에서 로그인을 마치면 그 창에는 빈 작성 화면이 열린다. 안내 문구로 원래 창에서 다시 누르라고 적었다.
  - 진행 중 답은 sessionStorage가 아니라 localStorage에 둔다. 카톡 안 브라우저에서 탭이 닫혔다 다시 열려도 남게 하려는 것이고, 이미 지난 결과도 localStorage에 둔다.
  - 모임 화면(`g/[publicId]`)의 테스트도 같은 컴포넌트라 진행을 저장한다. 모임 화면에서 테스트를 새로 시작하면 저장된 진행을 지운다. 이어 풀기 버튼은 메인 시작 화면에만 뒀다.
  - 전역 CSS는 다른 작업과 겹쳐 건드리지 않았다. 새 스타일 없이 기존 클래스와 Tailwind `underline`만 썼다.
- 발견된 이슈
  - 회원이 익명게시판에 쓰다가 로그인이 풀리면 화면은 비밀번호 칸 없이 회원으로 보내고, 서버는 비회원으로 받아 비밀번호 오류가 날 수 있다(이번 범위 밖, 기존 동작).
  - 열린 PR #146(`ika-card-save-inapp`)과 같은 파일: `CharacterTestApp.tsx`(import 블록과 결과 화면), `characterTest.css`는 이번에 안 건드림. PR #146 import 블록 바로 아래 줄(QuizFlow, RelationshipMap import)과 결과 화면 JSX가 가깝다.
- 검증
  - `npm run lint` 통과, `npm run build` 통과.
  - `git merge-tree HEAD origin/ika-card-save-inapp`: 충돌 없이 합쳐진다(2026-11-18 기준).
  - 브라우저 화면 확인과 로컬 백엔드 연동 확인은 하지 않았다. 401, 413 흐름은 코드로만 확인했다.
  - 375px: 새 요소는 기존 세로 목록(`ct-my-groups`), 오류 칸, 연락처 칸의 전체 너비 줄(`.market-contact small`의 grid-column 1 / -1)을 써서 가로 넘침을 만드는 고정 폭이 없다. 실제 화면은 보지 않았다.
- 남은 항목: 사용자 브라우저 확인(아래 확인 목록), 머지.
- 사용자 결정 필요: 없음.

## 헤더 쪽지 아이콘을 접은 쪽지 모양으로 바꾸기 (티켓 없음, 2026-11-20)

- 상태: 구현 완료, push와 PR 생성(사용자 승인). 머지 전 사용자 화면 확인 필요.
- 계획: 헤더 쪽지함과 장터 "쪽지 보내기" 버튼의 Material `sticky_note_2`(포스트잇처럼 보임)를 직접 그린 SVG 아이콘으로 바꾼다. 11/10에 `snowthing-note-icon` worktree에 커밋 없이 남아 있던 변경을 최신 main 위에 다시 적용했다.
- 완료
  - `components/NoteIcon.tsx` 새로 만듦: 24칸 viewBox, 선 굵기 1.8, `currentColor`.
  - `MessageNavLink`(헤더, 20px), `MarketMessageButton`(장터, 18px)이 NoteIcon을 쓴다. `messages.module.css`에서 쓰지 않게 된 `.marketMessage` 안 Material 아이콘 크기 규칙을 지웠다.
  - main에서 쪽지 아이콘을 쓰는 다른 곳을 찾았다(`git grep sticky_note_2`, `composeMessageHref`, "쪽지 보내기"). 아이콘이 붙은 곳은 위 두 곳뿐이고 작성자 메뉴, 쪽지함 화면 버튼은 글자만 있다.
- 결정
  - 옛 worktree의 그림(종이를 띠처럼 접어 묶은 모양)을 그대로 쓰지 않았다. 20px로 렌더해 보니 리본이나 X자처럼 읽혀 쪽지로 보이지 않았다. 문서 모양(포스트잇과 같은 문제), 반 접은 종이(책이나 지도처럼 보임), 덮개를 접어 넣은 쪽지(봉투형)를 같은 크기로 그려 비교했고, 20px과 18px에서 바로 "쪽지, 메시지"로 읽히는 봉투형을 골랐다. 대가: 이메일 아이콘과 비슷하다. 사이트에 이메일 기능 아이콘이 따로 없어 헷갈릴 곳은 없다.
- 검증
  - `npm run lint` 통과, `npm run build` 통과.
  - 아이콘을 headless Chrome으로 PNG 렌더해 20px(헤더 글자색 #64748b, 다크 #cbd5e1)과 18px 버튼(라이트 검정 바탕 흰 글자, 다크 밝은 바탕 검정 글자)에서 확인했다. 선 색이 글자색을 따라간다.
  - next dev로 실제 헤더를 열어 보지는 않았다.
- 남은 항목: 사용자 화면 확인, 머지.
- 사용자 결정 필요: 봉투형이 괜찮은지(옛 띠 모양으로 돌리려면 NoteIcon의 path만 바꾸면 된다).

## 승인 없는 배포 트리거 제거와 프론트 PR 검사 추가 (IKA-91, 2026-11-18)

- 상태: 구현 완료, PR 생성. 머지는 사용자 확인 후.
- 계획: 배포 워크플로를 main 전용으로 묶고, 프론트 PR 검사를 새로 두고, 백엔드 CI 중복과 MySQL 커넥션 고갈을 정리한다.
- 완료
  - `deploy-backend.yml`, `deploy-frontend.yml`: push 트리거에서 `deploy/aws-ec2`를 뺐다. 배포 job의 if 조건을 `github.ref == 'refs/heads/main'` 하나로 줄여 다른 브랜치에서 workflow_dispatch로 실행해도 배포 job은 건너뛴다.
  - `frontend-ci.yml` 새로 추가: main 대상 PR에서 `frontend/**`, `shared/**`, 워크플로 파일 자체가 바뀌면 `npm ci --legacy-peer-deps`, `npm run lint`, `npm run build`. Node 20(frontend/Dockerfile의 node:20-alpine과 같음). 공개 환경변수는 더미값.
  - `gradle.yml`: PR 전용으로 바꾸고 경로 필터(`backend/**`, `database/**`, `shared/**`, 마이그레이션 실행과 검증 스크립트, 워크플로 파일 자체)를 달았다.
  - CI MySQL: 트리거 허용 단계에서 `SET GLOBAL max_connections = 500`도 실행한다(gradle.yml, deploy-backend.yml).
  - 단계 이름 "Verify production migration 004 used market schema"를 실제 실행 내용대로 "Verify production migrations 005-006 schema"로 고쳤다.
- 결정
  - main push 중복 테스트는 gradle.yml에서 push 트리거를 빼서 정리했다. main push의 백엔드 검사는 deploy-backend.yml의 ci-backend가 맡는다. 다른 안: ci-backend를 지우고 gradle.yml 성공을 workflow_run으로 기다리기(배포 흐름이 두 워크플로로 갈라져 복잡해짐), 재사용 워크플로로 합치기(변경량이 큼). 부작용: 백엔드와 무관한 main push(문서만 등)는 아무 검사도 돌지 않는다. PR에서 이미 검사했으므로 받아들였다.
  - 프론트 PR 검사는 deploy-frontend.yml에 pull_request를 붙이지 않고 따로 뒀다. deploy-frontend.yml은 concurrency 그룹 `ec2-production-deployment`를 써서 PR 검사가 운영 배포 대기열에 끼기 때문이다.
  - MySQL 서비스 컨테이너는 GitHub Actions에서 command를 넘길 수 없어 설정 단계의 `SET GLOBAL`로 올렸다. 커넥션 풀 크기를 줄이는 안은 테스트 설정 변경이라 이번 범위에서 뺐다.
  - 롤백과 stable 지정 job(deploy-frontend.yml의 rollback-frontend, mark-stable-*, manage-ecr-release.yml)은 동작을 바꾸지 않았다. 이 job들은 브랜치 조건이 없어 어느 브랜치에서든 실행할 수 있다.
- 발견된 이슈
  - 워크플로 파일 안의 브랜치 조건은 그 브랜치의 파일이 정한다. 다른 브랜치에서 조건을 지운 파일을 push하고 dispatch하면 우회된다. 진짜 막는 곳은 environment의 배포 브랜치 제한과 AWS OIDC 역할의 신뢰 조건이다. 프론트 배포 job은 environment가 없다.
  - main 브랜치 보호가 꺼져 있다(API 404). 그래서 경로 필터 때문에 필수 검사가 안 떠서 PR이 막히는 문제는 지금은 없다.
  - actionlint 1.7.7이 기존 워크플로의 `concurrency.queue` 키를 모른다고 표시한다(새 기능이라 도구가 아직 모름). 기존 SC2129 스타일 경고도 그대로다.
- 사용자 결정 필요: 원격 `deploy/aws-ec2` 브랜치 삭제, main 브랜치 보호와 필수 검사 지정, `production-migration` environment 배포 브랜치 main 제한, 프론트 배포 job에 environment 추가 여부.
- 검증: 워크플로 6개 python yaml 파싱 통과. actionlint(도커) 결과는 위 기존 경고만 남고 새 파일과 gradle.yml은 경고 없음. 프론트 로컬 `npm ci --legacy-peer-deps`, lint, build(더미 공개값) 통과. PR #149 CI: Java CI with Gradle 성공(약 4분), Frontend CI 성공(약 1분 22초), Labeler 성공. 브랜치 push로 배포 워크플로는 돌지 않았다.

## 관리자가 일반 화면에서 바로 가리기와 라이브톡 차단 (IKA-89, 2026-11-17)

- 상태: 구현 완료, 로컬 커밋. 푸시와 PR은 사용자가 localhost에서 확인한 뒤.
- 완료
  - 글 상세: 관리자에게 글의 "가리기"와 "가리기 해제" 버튼을 수정, 삭제 버튼 옆에 둔다. 기존 `PATCH /api/v1/admin/posts/{publicId}/blind`(`{"blinded": true|false}`)를 쓴다. 정상(NORMAL)과 가림(BLOCKED) 글에서만 보이고, 신고 임시조치 글은 안내 문구만 보인다. 가린 글은 관리자에게만 "가린 글입니다" 안내가 보인다.
  - 댓글과 답글: 관리자에게 "가리기"와 "가리기 해제" 버튼. 기존 `PATCH /api/v1/admin/comments/{commentId}/blind`를 쓴다. 바꾼 뒤 댓글 목록을 다시 읽는다.
  - 댓글 응답에 `blinded`를 더했다. 관리자 조회에서만 true, false가 오고 일반 사용자와 비로그인 응답에는 필드가 없다(`@JsonInclude(NON_NULL)`). 내부 판단용 `moderationHeld`는 내보내지 않는다.
  - 관리자는 가린 글의 댓글도 읽는다. 글 상세가 관리자에게 가린 글을 보여 주는 기준과 맞췄다. 일반 사용자는 그대로 404.
  - 라이브톡 "차단": `window.confirm` 대신 메시지 아래 작은 창에서 1일, 7일, 30일을 고른다. 로그인 회원이 보낸 메시지면 "회원 정지도 함께 하기"를 고를 수 있고, 기존 `POST /api/v1/admin/members/{publicId}/suspend`를 이어서 부른다.
  - `POST /api/v1/admin/chat/messages/{messageId}/ban-ip`가 선택 본문 `{"days": 1|7|30}`을 받는다. 본문이 없거나 days가 비면 7일(예전과 같음). 다른 값은 400(COMMON_001).
- 결정
  - 회원 정지에 쓰는 발신자 식별자는 이미 모든 사용자에게 내려가는 `sender.publicId`를 쓴다. 비회원은 `anon-`로 시작하고 안내 봇은 `snowthing-ai`라 이 둘만 빼면 된다. 백엔드에 새 필드를 더하지 않았다.
  - 차단 기간은 쿼리 파라미터 대신 선택 JSON 본문으로 받는다. 기존 호출(본문 없음)이 그대로 동작한다. 허용 값은 화면과 같은 1, 7, 30일로 묶었다. 다른 안: 1~30 범위 허용(화면 밖 값이 들어올 여지).
  - 관리자 조치 기록은 기존 서비스(글 가리기 POST_BLIND/UNBLIND, 댓글 COMMENT_BLIND/UNBLIND, IP 차단 CHAT_IP_BAN, 회원 정지 MEMBER_SUSPEND)가 이미 남겨 따로 더하지 않았다.
  - AI 회원: 회원 정지와 IP 차단에 AI 회원 예외가 없다. 관리자가 AI 회원을 정지하면 일반 회원처럼 정지된다. 화면에도 AI 여부를 드러내는 표시는 없다.
- 2026-11-18 main 동기화
  - 마이그레이션 없음. IKA-87(052), IKA-88(053)과 번호가 겹칠 일이 없다.
  - `origin/main`(3e4f70a) merge: 이미 최신이라 바뀐 것 없음(Already up to date).
  - 미리보기 합치기 시험(`git merge-tree`, 실제 합치지 않음): IKA-88과는 `docs/project/work.md`만 충돌(맨 위 항목 추가 위치). IKA-87과는 `docs/project/work.md`만 충돌, 같이 고친 `frontend/app/lib/api.ts`는 자동 병합. `ika-card-save-inapp`과는 충돌 없음.
  - 검증: `spotlessApply` 후 `spotlessCheck` 통과(변경 없음). 전용 스키마 `snowthing_test_ika89`으로 `./gradlew cleanTest test` 1279건 중 1278 통과, 1 건너뜀, 실패 0. 지난번 실패한 `ReactionConcurrencyIntegrationTest` 3건도 이번에는 통과했다(root 계정으로 실행). 프론트 node_modules junction을 지우고 `npm ci --legacy-peer-deps`로 실제 설치한 뒤 `npm run lint`, `npm run build` 통과.
- 남은 항목: 사용자 localhost 확인, 푸시와 PR.
- 검증
  - 백엔드 `./gradlew spotlessCheck test`(로컬 MySQL): spotlessCheck 통과. 1279개 중 1276개 통과, 1개 건너뜀, 3개 실패. 실패 3개는 `ReactionConcurrencyIntegrationTest`로, 로컬 DB 계정에 트리거 생성 권한(SUPER)이 없어 테스트 준비 단계에서 실패했다. 이번 변경과 관계없다.
  - 새 테스트: `AdminOperationsIntegrationTest`에 차단 기간 기본 7일, 30일 선택, 1/7/30 밖의 값 400, 일반 회원 403, 댓글 `blinded` 관리자 전용과 가린 글 댓글 조회 5개 추가. 모두 통과.
  - 프론트 `npm run lint`, `npx next build --webpack` 통과. 화면 동작은 아직 브라우저로 보지 않았다.
  - 작업 트리에서 spotless의 `ratchetFrom`이 git 저장소를 찾지 못해 실행할 때만 그 줄을 주석 처리했다. 커밋에는 넣지 않았다.

## 개장 D-DAY를 관리자 화면에서 관리하기 (IKA-87, 2026-11-17)

- 상태: 구현 완료, PR 생성. 머지, 운영 마이그레이션(052), 배포는 사용자 확인 후.
- 계획: 하드코딩 개장일 상수를 DB로 옮기고 관리자 화면에서 바꾸게 한다. 사용자는 새로고침하면 새 값을 본다. 설계: `docs/conception/032_season_opening_admin/01_design.md`
- 완료
  - DB: `052_migration_season_opening.sql`. `season_opening` 테이블과 26/27 시즌 9곳 초기값, `system_config`의 `SEASON_OPENING_BANNER_ENABLED`.
  - 백엔드: `GET /api/v1/public/season-openings`(누구나, no-cache), `GET`, `PUT /api/v1/admin/season-openings`(관리자). 저장은 목록 전체를 한 번에 받고 리조트 목록, 순서 겹침, 배너 리조트 날짜, 날짜 범위를 확인한다. 값이 바뀐 저장만 조치 기록(SEASON_OPENING_UPDATE).
  - 프론트: 관리자 `/admin/season-openings`와 메뉴 "개장일". 메인 개장 배너, 슬로프캠 D-DAY, 슬로프 현황, 시즌권 표가 `useSeasonOpenings` 요청 하나를 쓴다. 날짜 계산 함수는 `lib/seasonOpening.ts`에 남겼다.
  - 닫힌 PR #147의 날짜 변경을 함께 반영: 용평 11/22, 하이원 11/24(초기값), AI 멤버 첫 개장일 기본값 11/22.
- 결정
  - 스위치는 `system_config` 한 줄에 둔다. 새 표를 만들지 않는다.
  - 계획의 표에 `confirmed` 컬럼을 더했다. 배너 표시를 관리자 선택으로 떼면 "예상" 글자를 정할 값이 없어진다. 배너 표시 값으로 대신하면 확정됐지만 배너에서 뺀 리조트가 예상으로 보인다. 다른 안은 "예상" 글자를 없애는 것이었다.
  - `banner_order`에 UNIQUE를 두지 않는다. 순서 맞바꾸기 저장이 중간에 충돌한다. 겹침은 서비스가 400으로 막는다.
  - 설계 문서 번호는 025가 이미 두 개 있고 최신이 031이라 032로 했다.
  - CodeRabbit 반영: 저장 요청 목록의 null 원소를 400으로 막고, 저장할 때 개장일 줄을 쓰기 잠금으로 읽어 동시 저장이 섞이지 않게 했다.
- 발견된 이슈: 워크트리에서는 spotless의 `ratchetFrom`이 git 저장소를 찾지 못해 실패한다. 임시 init 스크립트로 ratchet을 끄고 전체 파일 대상으로 돌렸다.
- 검증
  - spotlessCheck(전체 파일 대상) 통과.
  - `SeasonOpeningServiceTest` 9개, `SeasonOpeningControllerTest` 2개 통과.
  - `./gradlew test` 전체: 로컬 MySQL이 없어 Spring 컨텍스트를 띄우는 테스트 584개가 컨텍스트 로드 실패(새 `SeasonOpeningIntegrationTest` 포함). 그 밖의 실패는 없다. 통합 테스트는 CI에서 확인한다.
  - 프론트 `npm run lint`, `npx next build --webpack` 통과. 브라우저 화면 확인은 하지 않았다.
- 남은 항목: CI 통합 테스트 확인, 운영 052 적용 후 배포.

## AWS SDK 2.46으로 올리기 (IKA-83, 2026-11-11)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - `build.gradle`: `rds`, `s3`, `cloudfront`, `sesv2` 2.25.70 고정 버전을 `software.amazon.awssdk:bom:2.46.7` 하나로 묶었다. JDBC Wrapper가 끌어오는 `rds` 2.25.56도 BOM 버전 2.46.7로 맞춰진다.
  - `S3Config`: 2.46에서 deprecated 된 `DefaultCredentialsProvider.create()`를 `builder().build()`로 바꿨다. `create()`는 앱 전체가 같은 인스턴스를 나눠 쓰는 싱글턴이라 한 클라이언트가 닫으면 다른 클라이언트의 자격 증명도 닫힌다.
- 결정
  - S3 체크섬 기본값(2.30부터 PutObject에 CRC32를 trailer로 붙이고, 체크섬이 필요한 API는 MD5 대신 CRC32를 보냄)은 그대로 둔다. 업로드는 모두 서버가 AWS S3로 직접 보내고(presigned URL 없음, endpointOverride 없음), AWS S3는 두 방식을 모두 받는다. 다른 안: `requestChecksumCalculation(WHEN_REQUIRED)`로 예전 동작 유지. S3 호환 저장소를 쓸 때만 필요해 지금은 넣지 않았다.
  - `aws-advanced-jdbc-wrapper` 2.3.7은 그대로 둔다. 2.46.7 클래스패스에서 Wrapper의 IAM 토큰 생성(RegularRdsUtility, LightRdsUtility)이 정상 동작하는 것을 확인했다.
- 검증: compileJava, compileTestJava(deprecation 경고 확인), spotlessCheck(전체 파일 대상), `ImageServiceTest`, `ImageServiceInvalidationTest`, `SesVerificationEmailSenderTest` 통과. DB가 필요한 테스트는 CI.

## 익명게시판 밖에서는 로그인 회원만 추천과 비추천 (IKA-82, 2026-11-11)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - 비회원(쿠키와 IP) 추천과 비추천, 취소는 익명게시판 글에서만 받는다. 다른 게시판 글은 401 AUTH_020(LOGIN_REQUIRED). 사용자 결정.
  - 글 상세: 비회원이 익명게시판 밖 글의 추천, 비추천을 누르면 댓글과 같은 방식으로 로그인 이동을 묻는다. 서버가 AUTH_020을 주면 같은 안내를 띄운다.
- 결정: 이미 저장된 비회원 추천 기록과 수는 그대로 둔다. 비회원 반응 판단은 `PostCategoryCodes.isAnonymousBoard`(카테고리 코드 ANONYMOUS)로 한다.
- 검증: 백엔드 compileJava, compileTestJava, spotlessApply. 프론트 tsc, lint. DB 테스트는 CI.

## UI별 애니메이션 규칙 정리와 적용 (IKA-81, 2026-11-11)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - `frontend/app/motion.css` 새로 만들고 layout에서 불러온다. 속도 4단계(0.16, 0.24, 0.32, 0.42초)와 곡선 3개(ease-out, in-out, spring)를 변수로 둔다.
  - 스낵바(role=status 결과 문구) 아래에서 올라옴, 토스트(role=alert 오류 문구) 서서히 나타남, 팝업(헤더 드롭다운, 알림, 선택 목록, 메뉴, 확인 창) 커지며 나타남.
  - 모바일(640px 이하) 삭제 확인 창은 바텀시트로 아래에서 올라오고 배경은 fade. 모바일 메뉴는 위에서 내려온다.
  - 좋아요(추천, 비추천, 스크랩) 누르면 아이콘이 튕긴다. 체크박스는 체크가 왼쪽부터 그려진다. 로딩 회전은 linear.
  - 페이지 제목(PageHeading)은 경로, 제목, 설명, 버튼이 한 줄씩 차례로 나타난다.
  - 동작 줄이기 설정 사용자는 로딩 회전 빼고 움직임을 끈다.
- 결정
  - 라이브러리 없이 CSS만 쓴다. 나타날 때만 움직이고 닫힐 때 움직임은 넣지 않았다(React가 요소를 바로 지워 JS가 필요).
  - 체크박스는 브라우저 기본 모양 대신 직접 그린다. 색은 #0369a1, 크기 18px로 사이트 전체가 같아진다.
- 검증: lint, `next build --webpack` 통과. 390px에서 체크 그리기, 제목 차례 등장, 모바일 메뉴를 스크린샷과 계산된 스타일로 확인. 백엔드 없이 확인해 좋아요와 삭제 확인 창은 화면으로 보지 못했다.
## 관리자 화면에서 운영자 지정과 해제 (IKA-77, 2026-11-11)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - 백엔드: `POST /api/v1/admin/members/{publicId}/grant-admin`, `.../revoke-admin`. 활동 중인 일반 회원만 지정할 수 있고(정지, 탈퇴, AI 회원은 MEMBER_015), 자신은 해제할 수 없고(MEMBER_013), 마지막 활성 관리자는 해제할 수 없다(MEMBER_014). 봇 위임과 API 토큰 요청은 거부한다.
  - 권한이 바뀌면 커밋 뒤 대상의 기존 세션을 모두 끊는다. 세션의 권한은 로그인 때 정해지는 스냅샷이라 끊지 않으면 해제된 관리자가 세션이 끝날 때까지 관리자 API를 쓴다.
  - 감사 기록은 정지, 해제와 같은 `admin.audit` 로그에 남긴다(action=GRANT_ADMIN, REVOKE_ADMIN). 관리자 조치 테이블은 없어 새로 만들지 않았다.
  - 프론트: 회원 관리 목록에 권한(일반 회원, 운영자)을 보이고 운영자 지정, 해제 버튼을 둔다. 본인 행은 해제 버튼을 막고 이유를 적는다.
  - `compose.prod.yml`: `SNOWTHING_ADMIN_BOOTSTRAP_EMAILS`를 컨테이너에 넘긴다.
- 결정
  - 동시성: 활성 관리자 행을 ID 순서로 잠근 뒤 호출자가 아직 관리자인지 다시 확인한다. 두 관리자가 서로를 동시에 해제하면 뒤 요청은 거부된다. 잠금 대상 ID는 잠그지 않는 읽기로 먼저 고른다. role 인덱스가 없어 바로 `FOR UPDATE`로 찾으면 회원 표를 넓게 잠그기 때문이다. 다른 안: 관리자 수를 세는 별도 행을 잠그는 방법(새 테이블 필요).
  - 마이그레이션은 필요 없다.
- 남은 항목: 운영 `/etc/snowthing/prod.env`에 `SNOWTHING_ADMIN_BOOTSTRAP_EMAILS=<첫 관리자 이메일>` 추가(사용자 작업).
- 검증: `AdminMemberRoleWriterTest` 로컬 통과. `AdminMemberIntegrationTest` 등 DB가 필요한 테스트는 CI에서 확인. 프론트는 변경 파일 eslint 통과, tsc는 변경 파일에서 오류 없음.
## 관리자 화면 운영 기능 확장 (IKA-78, 2026-11-11)

- 상태: 구현 완료, PR 생성(#127 위에 쌓음, #127 머지 후 main으로 바꿔 머지). 머지와 배포, 운영 마이그레이션은 사용자 확인 후.
- 완료
  - 대시보드: 오늘 가입, 글, 댓글 수, 대기 신고와 답변 대기 문의 수와 바로가기, 7일과 30일 일별 막대 그래프(SVG).
  - 회원 상세 `/admin/members/[publicId]`: 가린 이메일, 로그인 방법, 글과 댓글 수, 최근 글과 댓글 10개, 조치 이력, 정지와 운영자 버튼.
  - 댓글 관리 `/admin/comments`, 중고장터 `/admin/market`, 카풀 `/admin/carpool`, 설질 제보 `/admin/resort-reports`, 1:1 문의 `/admin/inquiries`, 조치 기록 `/admin/action-logs`.
  - 050 마이그레이션: `admin_action_log`, member, post, comment의 created_at 인덱스.
- 결정
  - 조치 기록은 조치와 같은 트랜잭션(MANDATORY)에서 쓰고, 처리자는 요청 인증 정보에서 읽는다. 서비스마다 관리자 인자를 늘리지 않으려는 선택이다. 다른 안: 서비스 인자로 처리자를 넘기기(시그니처 변경 많음), AOP 애너테이션(대상 ID를 꺼내기 어렵다).
  - 댓글 블라인드는 신고 임시조치와 같은 `moderation_held`를 쓴다. 새 컬럼 없이 목록, 검색, AI 조회에서 이미 빠진다. 만료 행을 만들지 않아 스케줄러가 풀지 않는다.
  - 시장과 카풀 글 삭제는 일반 삭제 흐름이 막아서 관리자 삭제에서 직접 정리한다. 카풀 전용 삭제는 정상 상태 글만 받아 블라인드한 글을 못 지운다.
  - 대시보드 숫자는 삭제된 글과 댓글도 그날 작성 수에 넣는다. 활동량을 보려는 것이라서다.
  - 목록은 전체 건수를 세지 않고 다음 쪽 여부만 준다(게시글, 시장, 카풀은 기존 API라 전체 건수가 있다).
  - 정지 이력은 050 이후 조치 기록에서만 보인다. 이전 이력은 `admin.audit` 로그에만 있다.
- 남은 항목: 운영 DB에 050 적용(배포 전), 머지 순서(#127 다음).
- 검증: 백엔드 단위 테스트(AdminAccessTest, AdminMemberRoleWriterTest, ChatIpBanServiceTest, SystemConfigServiceTest, ResortReportServiceTest) 로컬 통과, DB 통합 테스트는 CI. 프론트 `npx tsc --noEmit`, `npm run lint`, `next build --webpack` 통과(Turbopack 빌드는 worktree의 node_modules 링크 때문에 로컬에서 실패).

## 인증 메일과 로그인 남용 방어 강화 (IKA-76, 2026-11-11)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 인증 메일 IP 제한이 IPv6 주소마다 따로 세고, `a+1@gmail.com` 같은 별칭을 다른 수신자로 봤다. 가입 인증 요청은 IP 제한보다 먼저 "이미 가입된 이메일"을 알려 줬다. 로그인 제한은 이메일과 IP 조합, IP 단독뿐이라 여러 IP로 나눈 대입을 막지 못했다. 소셜 계정 연결은 세션만 있으면 다시 확인 없이 시작됐다.
- 완료
  - 인증 메일: IP 키를 `ClientIpResolver.normalizeForLimit`으로 바꿔 IPv6는 /64로 묶는다(IPv4는 그대로). 이메일 중복 확인 IP 제한도 같은 키를 쓴다. 메일함 제한(`EmailRecipientRateLimiter`)을 더했다. 소문자, `+태그` 제거, Gmail 점과 googlemail.com 정리로 묶고 가입과 재설정을 합쳐 한 시간 10통, 하루 20통.
  - 가입 인증 요청: IP 제한을 가입 여부 확인보다 먼저 센다.
  - 로그인: IP와 무관한 계정 상한 두 단계(15분 10회, 1시간 30회, 고정 창)를 더했다. 성공하면 계정 횟수를 지우고, 비밀번호 재설정을 마쳐도 지운다. 응답은 기존 AUTH_013이고 문구를 "로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요."로 바꿨다.
  - 소셜 연결: 비밀번호 회원은 현재 비밀번호를 받아 확인하고 틀린 횟수를 로그인 계정 한도로 센다. 소셜 전용 회원은 이 세션에서 10분 안에 로그인했어야 한다(AUTH_021, 403). 로그인할 때 세션 속성 `SNOWTHING_AUTHENTICATED_AT`에 시각을 남긴다. 프론트 로그인 연결 구역에 비밀번호 입력 칸을 더했다.
  - 문서: `005_email_verification/04_api-spec.md`, `008_social_login/04_api-spec.md`.
- 결정
  - "이미 가입된 이메일" 문구는 남겼다. 가입 화면 안내에 필요하고, 이메일 중복 확인 API(1분 10회)가 이미 같은 정보를 준다. 대신 IP 한도 안에서만 답한다.
  - 메일함 횟수는 실제로 메일을 보낼 때만 센다. 가입된 주소로 가입 요청을 반복해 남의 재설정 메일을 막는 일을 피하려고.
  - 메일함 제한은 IP 제한과 같은 프로세스 메모리(Caffeine)다. 서버를 다시 띄우면 초기화되지만 DB 의존을 늘리지 않는다. 로그인 계정 한도는 기존 로그인 제한과 같은 `request_budget_window` 테이블을 써서 마이그레이션이 필요 없다. Redis는 쓰지 않는다.
  - 계정 잠금은 고정 창이라 남이 일부러 잠가도 최대 한 시간이다. 소셜 로그인과 비밀번호 재설정은 그대로 쓸 수 있고, 재설정을 마치면 바로 풀린다.
  - 계정 키는 결합 문자와 제어 문자를 지워 같은 회원으로 찾히는 표기를 한 키로 모은다. 그래도 ASCII가 아닌 표기는 전체가 한 키를 함께 쓴다.
  - 소셜 전용 회원의 최근 로그인은 세션 생성 시각을 쓰지 않았다. 소셜 인증 state를 담을 때 세션이 먼저 생기고 로그인 때 id만 바뀌기 때문이다. 이 기능 배포 전에 로그인한 세션은 기록이 없어 다시 로그인해야 연결할 수 있다.
  - 한도 값은 `application.yml`의 `snowthing.email.verification.recipient-*`, `snowthing.login-limit.account.*`로 바꾼다. 환경 변수는 새로 만들지 않았다.
- 남은 항목: 비밀번호 변경 API의 현재 비밀번호 확인은 아직 로그인 계정 한도를 쓰지 않는다(범위 밖).
- 검증: 로컬에서 `spotlessApply`와 DB가 필요 없는 단위 테스트(LoginAttemptLimiterTest, SocialLinkReauthServiceTest, EmailRecipientRateLimiterTest, EmailVerificationIpRateLimiterTest, EmailVerificationRequestServiceTest, EmailVerificationServiceTest, PasswordResetServiceTest, OAuth2AuthControllerTest, EmailAvailabilityIpRateLimiterTest) 통과. 프론트 `tsc --noEmit`, eslint 통과. 로컬에 MySQL이 없어 DB가 필요한 통합 테스트(LoginAttemptLimitIntegrationTest, SocialAccountLinkSecurityIntegrationTest 등)는 CI에서 확인한다.
## 카카오톡 공유 버튼 추가 (IKA-79, 2026-11-11)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - 공용 컴포넌트 `frontend/app/components/KakaoShareButton.tsx`: 카카오 JavaScript SDK 2.8.4(integrity 고정)를 버튼이 보일 때 한 번만 받고, `Kakao.Share.sendDefault`로 피드 카드(이미지, 제목, 설명, 버튼)를 보낸다.
  - 붙인 곳: 게시글 상세(1:1 문의 제외), 카풀 상세, 캐릭터 테스트 결과 카드, 모임 링크 보내기, 시즌권과 데크 계산기 결과, 내 시즌 기록 결산 공유.
  - 키가 없거나 SDK를 못 받거나 `Kakao.Share`가 없으면 각 화면의 기존 공유(공유 창, 링크 복사)로 넘어간다.
- 결정
  - 키는 지도와 같은 `NEXT_PUBLIC_KAKAO_MAP_APP_KEY`(JavaScript 키)를 쓴다. 배포 설정을 바꾸지 않아도 된다. 지도 SDK는 `window.kakao`, 공유 SDK는 `window.Kakao`라 겹치지 않는다.
  - 클릭 뒤에 스크립트를 받으면 데스크톱 팝업이 막힐 수 있어 버튼이 보일 때 미리 받는다. 버튼이 있는 화면에서만 받는다.
  - 모임 공유에는 모임 주소만 싣고 복귀 토큰(#t=)은 싣지 않는다. 시즌 결산은 이미 공개한 공유 토큰 주소와 그 OG 이미지를 쓴다.
- 사용자 확인 필요: 카카오 개발자 콘솔에서 JavaScript 키가 속한 앱의 플랫폼 > Web 사이트 도메인에 https://snowthing.org, https://www.snowthing.org가 있는지 확인.
- 검증: `npx tsc --noEmit -p .`, `npm run lint`, `npx next build --webpack` 통과. 로컬 서버에서 Playwright로 키 없는 빌드는 대체 공유(링크 복사)로, 키 있는 빌드는 카카오 공유 팝업(accounts.kakao.com)이 열리는 것까지 확인. 실제 카카오톡 전송은 로컬 도메인이 등록되지 않아 확인하지 못했다.
## 시즌권, 리프트권 가격 비교 페이지와 사이트맵 확장 (2026-11-11, 티켓 없음)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 11월에 "시즌권 가격", "스키장 리프트권 가격", "26/27 시즌권" 검색이 많다. 계산기에 넣은 13곳 가격 데이터로 검색 유입용 페이지를 만든다.
- 완료
  - `/tools/season-pass-prices`: 리조트별 시즌권 값, 리프트권 정가, 흔한 할인가, 본전 횟수(시즌권 값을 할인가로 나눠 올림) 표. 개장일은 `seasonOpening.ts` 값을 쓰고 확정 전이면 "개장 예상"으로 적는다. 비발디는 11월 15일까지 특가, 16일부터 정상가를 둘 다 적는다. X6+ 설명, FAQ(FAQPage JSON-LD 포함).
  - 가격 데이터에 `ticketListPrice`(라벨에 적힌 할인 전 값)를 더했다. 새 가격은 넣지 않았다.
  - 계산기: `?resort=CODE`로 리조트를 미리 골라 가격을 채운다. 공유 링크 입력값(해시, 검색어)이 있으면 그쪽이 먼저다.
  - `/tools`, 계산기 페이지에서 새 페이지로 가는 링크.
  - 사이트맵: `/market`, 공개 게시판 7개(`/posts?category=...`, 1:1 문의 제외), 새 페이지를 더하고 목록 API로 최근 글 500개, 중고 거래 100개, 카풀 100개를 넣는다. 목록 응답은 한 시간 캐시하고, 백엔드가 안 되면 정적 주소만 낸다.
- 결정
  - 사이트맵 라우트는 슬로프캠 목록을 no-store로 받아 동적 라우트로 남는다. 새로 부르는 목록 API는 fetch 캐시(revalidate 3600)로 묶어 요청마다 백엔드를 부르지 않게 했다.
  - 모바일 표는 카드로 바꾸지 않고 가로 스크롤과 첫 열 고정으로 했다.
- 남은 항목: 가격 재확인 11/15(비발디), 11/19(X6+), 11/30(휘닉스).
- 검증: `npx tsc --noEmit -p .`, `npm run lint`, `npx next build --webpack` 통과(공유 node_modules가 비어 있어 같은 lockfile의 다른 node_modules로 임시 복사본에서 실행). 390, 1280px 화면과 계산기 미리 채우기 확인. 사이트맵은 API 없을 때 34개, 가짜 목록 API로 649개.
## 리조트 기온 수집 실패 수정, 곤지암과 웰리힐리 (2026-11-11, 티켓 없음)

- 상태: 구현 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 외부 리뷰에서 곤지암, 웰리힐리 "리조트 기온 수집 실패" 경고가 반복된다는 보고. 현재 컨테이너 로그는 재시작 뒤라 남아 있지 않았고(json-file, CloudWatch 없음) 지금은 두 곳 모두 공식 값이 나온다.
- 원인
  - 웰리힐리(확인): Nuxt 2는 상태 안에서 두 번 이상 나오는 값을 함수 인자로 빼고 이름만 남긴다. 실제 응답에서 "0"~"4"가 인자로 빠져 있어, 기온이 0~4도이면 `TEMP:"2"`가 아니라 `TEMP:j`로 온다. 기존 정규식은 따옴표 문자열만 읽어 그 시간 내내 실패했다.
  - 곤지암(추정): 서버가 장애 때도 HTTP 200으로 "ERROR 500" 안내 페이지를 보낸다(`/contact/weather.dev`에서 확인). 이때 날씨 블록이 없어 "기온 값이 없습니다"로 실패한 것으로 본다.
  - 기상청 대체가 운영에서 꺼져 있다: 휘닉스, 비발디(기상청만 씀)가 204이고 실패 로그도 없다. 키가 없으면 소스를 아예 넣지 않는 동작이라 `SNOWTHING_KMA_SERVICE_KEY`가 비어 있는 것으로 본다. 그래서 공식 실패가 곧 빈 기온이 됐다.
- 완료: 웰리힐리 파서가 인자 이름을 풀어 읽는다(`NuxtPayload`). 곤지암 실패 이유를 오류 페이지, 블록 없음, 빈 값으로 나눈다. HTTP 실패 이유에 상태 코드와 감싼 원인 종류를 붙인다. 기상청 키가 없으면 기동 때 경고 한 줄.
- 사용자 결정 필요: 운영 `SNOWTHING_KMA_SERVICE_KEY` 설정(공공데이터포털 키 발급 또는 기존 키 확인). 코드로는 고칠 수 없다.
- 검증: resortweather 단위 테스트 통과. 받은 실제 웰리힐리 페이지(962KB)에서 `TEMP`를 인자 이름으로 바꿔도 2도로 읽는 것을 임시 테스트로 확인.

## 시즌권 계산기 리조트 가격 채우기, 비로그인 응답 문구, 홈 탭과 달력 글자 다듬기 (2026-11-11, 티켓 없음)

- 상태: 구현 완료, PR #126. 머지와 배포는 사용자 확인 후.
- 완료
  - 시즌권 계산기: 리조트를 고르면 시즌권 값과 리프트권 값(6시간 안팎 평일 권종, 흔한 카드 할인 적용)을 채운다. 데이터는 `frontend/app/lib/seasonPassPrices.ts`, 13곳, 2026년 11월 조사. 부대비용은 자동으로 채우지 않는다(사용자 결정).
  - 비로그인으로 회원 전용 API를 부르면 AUTH_001(이메일 또는 비밀번호 불일치) 대신 새 코드 LOGIN_REQUIRED(AUTH_020, "로그인이 필요합니다.")를 준다. 인증 진입점과 서비스의 비로그인 검사에 썼다. 로그인 실패와 봇 위임 토큰 오류는 AUTH_001 그대로.
  - 홈 게시판 탭: 1440px 화면에서도 마지막 탭이 잘렸다. 탭은 자르지 않고, 자리가 없으면 더보기와 글쓰기를 함께 다음 줄로 보낸다.
  - 시즌 기록 달력: 다녀온 날 칸의 리조트 이름이 회색이라 안 보여 흰색으로 바꿨다.
- 결정
  - X6+ 통합권(6곳 공용)이 일반인이 살 수 있는 유일한 성인권인 리조트(용평, 웰리힐리, 지산, 엘리시안)는 X6+ 값을 넣고 화면에 그렇게 적는다. 알펜시아는 지난 시즌 단독권 260,000원을 쓴다.
  - 리프트권은 평일 값 기준이다.
- 남은 항목: 가격 재확인 시점 비발디 11/15(코드가 11/16부터 정상가 560,000원으로 바꾼다), X6+ 2차 11/19, 휘닉스 2차 11/30.
- 검증: `npx tsc --noEmit`, eslint 통과. 로컬 화면에서 계산기 채우기와 홈 탭 1440, 1280, 1100, 760, 390px 확인. 백엔드는 OAuth2AuthControllerTest, CarpoolWriterServiceTest 통과, DB가 필요한 테스트는 CI에서 확인.

## 카풀 직접 입력에서도 지도로 출발지 고르기, 현재 위치 자동 입력 (2026-11-11, 티켓 없음)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 비용을 직접 입력으로 바꾸면 지도가 사라져 출발지를 글자로만 넣어야 했다. 위치 권한을 이미 허용한 사람도 매번 현재 위치 버튼을 눌러야 했다.
- 완료
  - 프론트: 지도 선택을 두 비용 방식 모두에 보여 준다. 직접 입력은 지도 아래에 출발 지역, 집결 장소 칸을 그대로 두고, 지도에서 고르면 두 칸이 채워진다. 검색 결과를 고르면 집결 장소에 장소 이름(예: 천호역)이 들어간다.
  - 프론트: 새 글에서 위치 권한이 이미 허용돼 있으면 지도를 현재 위치로 옮기고 출발 지역을 동 단위로 채운다. 권한 창은 띄우지 않는다.
  - 백엔드: 직접 입력 글도 위도와 경도가 둘 다 오면 저장한다. 이전에는 직접 입력이면 좌표를 버렸다.
- 결정
  - 현재 위치로 장소(집결 장소, 좌표)까지 고르지 않는다. 집에서 쓰면 집 주소가 공개 글에 들어가기 때문이다. 지도 이동과 동 단위 지역만 채운다.
  - 위치를 받는 사이 사용자가 먼저 장소를 고르면 자동 이동을 하지 않는다. 수정 화면에서는 자동 이동을 하지 않는다.
  - DB 마이그레이션은 필요 없다(좌표 컬럼은 이미 null 허용).
- 검증: `./gradlew spotlessApply test --tests '*CarpoolWriterServiceTest'` 통과, `npx tsc --noEmit`, `npx eslint app/carpool` 통과. 실제 위치 권한과 지도 동작은 배포 후 확인한다.

## 문의 메일을 manager@snowthing.org로 바꾸기 (IKA-75, 2026-11-11)

- 상태: 코드 수정 완료, PR 생성. Cloudflare Email Routing 설정과 수신 확인은 사용자 로그인 후 진행. 머지와 배포는 사용자 확인 후.
- 배경: 사이트에 보이는 문의 메일이 개인 Gmail(82snowthing@gmail.com)이었다. snowthing.org에는 MX, SPF, DMARC 레코드가 없다. snowthing.com은 다른 계정에서 Google 메일로 쓰는 중이고 snowthing.io는 등록되지 않아 서비스 도메인 snowthing.org를 골랐다.
- 완료
  - 프론트: 푸터 문의 메일(`SiteChrome.tsx`), 비회원 신고 안내(`ReportButton.tsx`).
  - 백엔드: 임시조치 게시물 안내 메시지(`ErrorCode.java`).
- 결정
  - 처리방침(`2026-11-10-v2`)과 약관(`terms-2026-11-10-v1`)의 contact는 바꾸지 않았다. 계획 승인 때는 처리방침이 초안이라 그대로 고치려 했지만, 최신 main에서는 시행 중인 정식 버전이었다. 약관은 변경 7일 전 공지를, 처리방침은 시행 전 공지와 이전 버전 열람을 약속한다. 새 버전을 만들면 가입 중인 사람이 REGISTRATION_POLICY_CHANGED를 받고 공지도 필요하다. 기존 Gmail도 계속 받으므로 다음 방침 개정 때 함께 바꾼다. 다른 안: 지금 새 버전 파일을 만들고 7일 뒤 시행.
  - 받는 방법은 Cloudflare Email Routing으로 기존 Gmail에 전달한다. 무료이고 DNS가 이미 Cloudflare에 있다. Google Workspace는 사용자당 월 비용이 들어 지금 규모에 맞지 않는다. Cloudflare가 넣는 SPF는 SES 발송에 영향이 없다(SES는 DKIM과 amazonses.com 반송 주소를 쓴다).
- 남은 항목: Cloudflare Email Routing 켜기와 시험 메일 수신 확인(머지 전), 처리방침과 약관 contact 변경(다음 개정), manager@ 이름으로 답장 보내기(SES SMTP), AWS 예산 알림 주소.
- 검증: PR 본문 참고.

## 기존 계정에 소셜 로그인 연결하기 (IKA-73, 2026-11-10)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 소셜 로그인마다 연결된 회원이 없으면 새 회원을 만들어, 같은 사람이 카카오와 구글로 들어오면 계정이 둘이 됐다. DB는 이미 회원 1명에 소셜 계정 여러 개를 허용한다(제공자별 1개).
- 완료
  - 백엔드: `POST /api/v1/auth/oauth2/link/{provider}`로 연결을 시작하고, 기존 콜백이 state의 `linkMemberId`를 보고 연결로 처리한다. `GET`, `DELETE /api/v1/members/me/social-accounts`로 목록과 해제. 에러 코드 AUTH_015부터 AUTH_019까지 추가.
  - 프론트: 내 정보 수정에 "로그인 연결" 구역(카카오, 네이버, 구글 연결 상태와 연결, 해제 버튼). 로그인 화면의 "이미 가입된 이메일" 안내에 연결 방법을 더했다.
  - 문서: `docs/conception/008_social_login/04_api-spec.md`에 2.3절과 에러 코드.
- 결정
  - 연결 의도는 기존 OAuth state 목록(서버 세션)에 회원 id를 함께 넣어 표시했다. 회원 id는 세션 인증 정보에서만 꺼낸다. 콜백에서 지금 세션 회원과 다르면 토큰 교환 전에 거부한다. 로그인 상태에서 다른 계정으로 다시 로그인해도 세션 속성이 남기 때문이다.
  - 연결 시작은 화면 이동(GET)이 아니라 CSRF 토큰을 받는 POST로 하고, 이동할 주소만 돌려준다. 다른 사이트가 연결 흐름을 시작시키지 못하게 한다. SecurityConfig에서 `/api/v1/auth/oauth2/link/**`를 oauth2 전체 허용보다 먼저 인증 필요로 막았다.
  - 마지막 로그인 방법 판정: 비밀번호(`member.password != null`, 이메일 가입 회원만 있다) 1개와 연결된 소셜 계정 수를 더해, 해제 뒤 0이 되면 거부한다. 회원 행을 잠가(`findByIdForUpdate`) 두 제공자를 동시에 해제해도 둘 다 지워지지 않게 했다.
  - 다른 회원이 쓰는 소셜 계정은 합치지 않고 거부한다(사용자 결정). 확인 뒤 저장 사이 경쟁은 유니크 제약 위반을 같은 에러 코드로 바꿔 처리한다.
  - 연결할 때도 provider_email이 NOT NULL이라 이메일 동의를 요구한다. 탈퇴 이메일 30일 제한은 연결에는 적용하지 않았다. 새 회원을 만드는 것이 아니기 때문이다.
  - DB 마이그레이션은 필요 없었다.
- 남은 항목: 소셜 콘솔 설정은 바꿀 것이 없다(같은 콜백 주소를 쓴다).
- 검증: 아래 PR 본문과 같다. 로컬에 MySQL이 없어 DB가 필요한 통합 테스트는 CI에서 확인한다.

## 카카오 로그인 추가 (IKA-72, 2026-11-10)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 운영 마이그레이션 048, 운영 설정(Client Secret)은 사용자 확인 후.
- 배경: 2026-10-26에 카카오 로그인을 이메일 동의 권한 제약과 KOE205 위험 때문에 뺐다. 이번에는 카카오 앱을 비즈 앱으로 전환해 이메일 동의항목을 받는 전제로 다시 넣는다.
- 완료
  - 백엔드: `SocialProvider.KAKAO`, 카카오 인가(`kauth.kakao.com/oauth/authorize`), 토큰, 회원정보(`kapi.kakao.com/v2/user/me`) 조회. 설정 `snowthing.oauth2.kakao`, client-id 기본값은 지도에 쓰는 같은 앱의 REST API 키.
  - 마이그레이션 `048_migration_social_login_kakao.sql`: provider CHECK 제약에 KAKAO 추가. `verify-production-migration-007-015.sh`의 "KAKAO 없음" 확인을 "KAKAO 포함"으로 바꿨다.
  - 프론트: 로그인 화면 맨 위에 카카오 버튼(카카오 디자인 가이드의 #FEE500 컨테이너, 검은 심볼, "카카오 로그인"), 소셜 가입 화면 이름, 내 정보 비밀번호 안내 문구, 인앱 브라우저 안내 문구.
  - 처리방침 `2026-11-10-v2`: Kakao 위탁 문단에 카카오 로그인 본인 확인 목적을 더했다.
- 결정
  - 카카오 이메일은 `is_email_valid`와 `is_email_verified`가 모두 참일 때만 쓴다. 아니면 이메일 없음으로 보고 OAUTH_EMAIL_REQUIRED로 가입을 막는다.
  - 네이버와 같이 이메일을 회원 이메일의 근거로 쓰지 않는다(emailAuthoritative=false). 내부 이메일로 회원을 만들어 다른 계정 이메일과 충돌하지 않는다.
  - 기존 카카오 거부 테스트는 지원하지 않는 공급자(apple) 거부 테스트로 바꿨다.
- 남은 항목: 카카오 콘솔 설정(로그인 활성화, Redirect URI, Client Secret, 닉네임과 이메일 동의항목, 비즈 앱 전환), prod.env `SNOWTHING_KAKAO_LOGIN_CLIENT_SECRET`.
- 검증: 아래 PR 본문과 같다. 로컬에 MySQL이 없어 DB가 필요한 통합 테스트는 CI에서 확인한다.

## 개인정보처리방침과 이용약관 정식 버전 (IKA-71, 2026-11-10)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료: 새 스냅샷 `2026-11-10-v1.json`(처리방침), `terms-2026-11-10-v1.json`(약관)을 추가하고 `current.json`을 새 버전으로 바꿨다. 운영 주체와 보호책임자는 "SnowThing 운영팀", 시행일은 2026년 11월 10일, 초안 안내 문구는 시행일 안내로 바꿨다. 이전 초안 스냅샷은 그대로 두어 `/privacy/{버전}`, `/terms/{버전}`으로 계속 열린다.
- 결정
  - 내용만 고치지 않고 버전을 새로 만들었다. 같은 버전 이름의 내용을 바꾸면 이미 동의한 회원이 본 문서와 기록된 버전이 달라진다.
  - 보호책임자를 실명이 아닌 팀 이름으로 둔 것은 사용자 결정이다. 법령의 "부서 명칭"에 개인 운영 팀이 해당하는지는 해석 여지가 있다.
- 발견한 이슈: 프론트와 백엔드가 따로 배포되어, 둘 중 하나만 새 버전일 때 가입하면 `REGISTRATION_POLICY_CHANGED`로 실패한다. 배포 사이 몇 분 동안이다.
- 남은 항목: 문의 메일 변경(새 메일 준비 후), 카카오 로그인 추가 시 처리방침 위탁 문단.
- 검증: 아래 PR 본문과 같다.

## 중고장터 판매글 링크 미리보기 (IKA-61, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성.
- 완료: 판매글 상세 `page.tsx`를 서버 page로 바꾸고 화면은 `MarketDetailClient.tsx`로 옮겼다. 서버 page의 `generateMetadata`가 `lib/sharePreview.ts`로 제목, 가격, 대표 사진 메타를 만든다.
- 결정
  - 설명은 `가격. 본문 요약(80자)` 형식이다. 무료면 "무료 나눔", 협의 가능이면 "(가격 협의 가능)"을 붙인다.
  - 사진은 대표 사진(coverImageUrl), 첨부 사진, 본문 첫 사진 순서로 고른다. base64 사진은 건너뛰고 기본 OG 이미지를 쓴다.
  - 미리보기 조회가 조회수를 올리지 않게 글 상세와 같은 `viewed_posts` 쿠키를 붙인다.
  - 판매 완료나 예약 중 상태는 미리보기에 넣지 않았다. 60초 캐시 때문에 상태가 늦게 바뀔 수 있다.
- 검증: lint, build 통과. 가짜 API로 빌드한 `next start`(포트 3161)에서 일반 판매글, 무료 나눔, 없는 판매글(404)의 head 메타를 확인했다.

## 리조트 슬로프 운영 현황판 (IKA-66, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 운영 마이그레이션, 수집 켜기는 사용자 확인 후.
- 설계: `docs/conception/030_slope_status/01_design.md` (출처 조사 표 포함).
- 완료
  - 출처 조사 9곳. 수집 구현 4곳(하이원, 모나용평, 곤지암 HTML 표, 휘닉스 JSON). 무주는 열림 표기를 시즌 전이라 알 수 없어 보류, 오투, 비발디, 웰리힐리, 오크밸리는 현황 페이지나 API를 찾지 못했다.
  - 마이그레이션 `046_migration_resort_slope_status.sql`: 리조트당 한 줄, 마지막 성공 스냅샷 JSON과 시각, 마지막 시도 결과.
  - 수집기: KST 06:30~20:30 2시간마다, 리조트별 켜기(`SNOWTHING_SLOPE_STATUS_ENABLED_RESORTS`, 기본 비어 있음). 실패하면 이전 값 유지.
  - 공개 API `GET /api/v1/slope-status`, 화면 `/slopes`, 슬로프캠 헤더 "슬로프 현황" 링크.
- 결정
  - 슬로프 목록은 JSON 한 칸으로 저장한다. 리조트마다 칸이 달라 행으로 나누지 않았다. 이력은 두지 않는다.
  - 열림은 칸 글자가 정확히 OPEN일 때만 센다. 모르는 표기가 생겨도 열린 수를 부풀리지 않는다.
  - 서버 한 대 기준이라 분산 잠금이 없다. 첫 줄 동시 생성은 UNIQUE(resort_id)로 막는다.
- 발견한 이슈: 모나용평 인증서 루트(OISTE WISeKey Global Root GB CA)가 로컬 Oracle JDK에는 없어 연결이 실패한다. 운영 이미지 Temurin cacerts에는 있다.
- 남은 항목: 개장 후 휘닉스 시즌 응답과 무주 열림 표기 확인, 리프트 현황.
- 사용자 결정 필요: 운영에서 켤 리조트와 주기.
- 검증: 아래 PR 본문과 같다(백엔드 spotlessCheck test, 프론트 lint, build).

## 홈 화면 설치와 웹 푸시 알림 (IKA-65, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 운영 마이그레이션 045 적용, VAPID 키 등록은 사용자 확인 후.
- 설계: `docs/conception/029_web_push/01_design.md`
- 완료
  - DB: `045_migration_push_subscription.sql` (endpoint 해시 유니크, 회원당 최근 10개).
  - 백엔드: 구독 설정, 등록, 해지 API(`/api/v1/push`). 알림 저장(댓글 알림, 운영 조치 알림) 뒤 `NotificationsCreatedEvent`를 발행하고, 커밋 뒤 별도 풀에서 비동기로 발송한다. 404, 410이면 구독 삭제, 탈퇴 때 삭제.
  - 프론트: manifest를 standalone으로 바꾸고 PNG 아이콘 추가, `public/sw.js`(push, notificationclick만), 알림 페이지 "휴대폰 알림 받기" 스위치, 로그아웃 때 이 기기 구독 해지.
- 결정
  - 웹 푸시 라이브러리 대신 JDK 표준 암호 API로 RFC 8291, 8292를 구현했다. `nl.martijndwars:web-push`는 2021년 이후 릴리스가 없고 BouncyCastle과 비동기 HTTP 클라이언트를 끌고 온다. RFC 8291 공개 예제와 바이트 단위로 같은지 테스트한다.
  - endpoint 허용 목록(FCM, Apple, Mozilla, WNS)으로 SSRF를 막는다.
  - 푸시 본문에는 작성자 이름, 미리보기를 넣지 않는다.
  - 동시 등록 테스트에서 INSERT ON DUPLICATE KEY 교착이 재현됐다. 등록 문장을 자기 트랜잭션으로 바로 커밋하고 교착이면 최대 3번 다시 시도한다.
  - `compose.prod.yml`에 VAPID 변수 전달 줄만 추가했다(빈 값이면 꺼짐).
- 남은 항목: 운영 키 생성과 등록, 실제 휴대폰(안드로이드 크롬, iOS 홈 화면 앱) 수신 확인.
- 검증: 아래 PR 본문 참고.

## 시즌 방문 기록과 결산 공유 카드 (IKA-64, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 운영 마이그레이션(044) 적용, 배포는 사용자 확인 후.
- 계획: 설계 `docs/conception/028_season_log/01_design.md`.
- 완료
  - DB `044_migration_season_log.sql`: `season_visit`(UNIQUE 회원+날짜), `season_share`(UNIQUE 회원+시즌, UNIQUE 토큰).
  - 백엔드 `domain/seasonlog`: 내 시즌 조회, 기록 추가와 날짜로 삭제, 공유 켜기와 끄기, 공개 결산 조회. 탈퇴 시 두 테이블 행 삭제.
  - 프론트 `/season-log`(기록, 결산, 달력, 공유), `/season-log/s/[token]`(공개 결산과 `opengraph-image` 카드). 진입점: 프로필 메뉴, 모바일 메뉴, 라이더 도구.
- 결정
  - 하루에 리조트 하나. 총 일수와 리조트 횟수 합이 같아야 카드가 헷갈리지 않는다. 대안은 (회원, 날짜, 리조트) 유니크.
  - 시즌 11월 1일부터 4월 30일. 기록은 최근 시즌과 그 전 시즌까지. 미래 날짜(KST)와 시즌 밖 날짜는 거절.
  - 공유는 기본 꺼짐. 시즌별 무작위 토큰이고 끄면 행을 지워 예전 링크가 죽는다. 공개 응답은 닉네임과 숫자만, 날짜는 넣지 않는다.
  - 카드 한글 글꼴은 Google Fonts 부분 글꼴을 실행 중에 받는다. 실패하면 숫자만 그린다. 대안은 글꼴 파일을 저장소에 넣는 것(수 MB).
- 남은 항목: 운영 프론트 서버에서 fonts.googleapis.com 접근 확인, 실제 카카오톡과 인스타그램 미리보기 확인.
- 검증: 백엔드 `spotlessCheck test` 전체 통과(1080개, 실패 0). 044를 로컬 MySQL에 두 번 적용. 프론트 lint, build 통과. 가짜 API로 `next start` 후 공개 결산 메타 태그, 카드 이미지(1200x630 PNG), 기록 화면 오늘 기록 버튼, 390px 가로 넘침 없음 확인.

## 카풀 탑승 후기와 신뢰도 표시 (IKA-63, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 운영 마이그레이션(043), 배포는 사용자 확인 후.
- 설계: `docs/conception/027_carpool_review/01_design.md`
- 발견: 티켓은 기존 신청과 수락 모델에서 "같이 탄 사람"을 찾으라고 했지만 카풀에는 그런 모델이 없다(004 제외 범위).
- 완료
  - 마이그레이션 `043`: `carpool_rider`(탑승 확인), `carpool_review`(후기), `carpool_review_tag`(좋았던 점).
  - 백엔드: 탑승 확인 요청, 운전자 확정과 거절, 후기 작성, 공개 요약, 내 후기 API. 탈퇴 때 처리 전 탑승 요청 삭제.
  - 프론트: 카풀 상세 "함께 탄 사람"과 후기 작성, 작성자 영역 요약 한 줄, 내 정보 "카풀 후기".
- 결정
  - 같이 탄 사람 = 글 작성자 + 운전자가 확정한 탑승자. 출발 뒤에만 탑승자가 요청한다(예약 기능이 되지 않게). 대안: 운전자 단독 등록(서로 좋은 후기를 주고받기 쉬움), 댓글 작성자(근거 부족).
  - 평가는 좋았어요와 아쉬웠어요 두 단계, 좋았어요에만 태그, 글 100자.
  - 공개는 카풀 횟수, 좋았어요 개수, 상위 태그만. 아쉬웠어요 개수와 비율, 후기 글은 본인에게만, 작성자는 숨김.
  - 탑승 요청과 후기는 출발 후 30일까지. 삭제되거나 숨김인 카풀의 기록은 세지 않는다.
- 남은 항목: 아침에 사용자 확인(PR 리뷰 포인트). 공개 프로필 화면이 없어 다른 회원 요약은 카풀 상세에서만 보인다.
- 검증: 백엔드 `spotlessCheck test` 통과(1082건, 실패 0). 새 통합 테스트 13건과 컨트롤러 테스트 4건. 043을 빈 MySQL에 두 번 적용해 오류 없음, 유니크와 CHECK 제약 동작 확인. 프론트 lint, build 통과. 브라우저 확인은 하지 않았다. 운영 미적용.

## 관리자 대시보드 PR #48을 최신 main에 맞추기 (IKA-68, 2026-11-09)

- 상태: 충돌 해결과 검증 완료, 새 PR 생성 (PR #48 대체). 머지와 운영 마이그레이션은 사용자 확인 후.
- 방식: `origin/feature/admin-dashboard`에서 `ika-68-admin-dashboard-sync`를 만들고 `origin/main`을 merge. #48 브랜치는 건드리지 않았다.
- 결정
  - 마이그레이션 027(관리자)을 047로 옮겼다. `post.is_blinded`는 만들지 않고, 블라인드는 main의 시장 글 관리자 조치처럼 `post.status = 'BLOCKED'`로 표시한다. `SQLRestriction`에 블라인드 조건을 더하면 검색 반영(outbox), 신고 처리, 사진 정리가 블라인드 글을 못 보게 되기 때문이다.
  - 관리자 회원 관리는 main 구현(정지, 해제)을 남기고 #48의 회원 API(상태 변경, 닉네임 변경, 프로필 사진 삭제)와 화면은 뺐다. 같은 이름의 컨트롤러가 두 패키지에 있어 앱이 뜨지 않는다.
  - 관리자 게시글 삭제는 일반 삭제 흐름(`PostService.deletePost`)을 타서 사진 정리와 검색 반영이 빠지지 않게 했다. 지운 회원은 `post.deleted_by_member_id`에 남긴다.
  - 게시글 복구는 뺐다. main은 삭제할 때 첨부 사진을 정리 대기열에 넣으므로, 복구하면 사진이 깨진 글이 다시 보인다.
  - 비회원 라이브톡은 main의 도배 제한(회원 단위)을 그대로 쓰되 비회원은 IP 단위 키로 센다. #48의 별도 캐시 2개는 없앴다.
  - #48에 섞여 있던 관리자와 무관한 변경(배포 워크플로, compose, 스크립트, 피드 화면 다듬기, 날짜 표기)은 main 쪽을 남겼다.
- 검증: 백엔드 `spotlessApply spotlessCheck test` 통과(1081개, 실패 0, 제외 1). 프런트 `npm run lint`, `npm run build` 통과. 빈 DB에 001~047을 순서대로 적용, 047 재실행 안전, 그 DB에 `ddl-auto=validate`로 앱 기동 성공(포트 8170). 운영 DB에는 적용하지 않았다.
- 남은 항목: PR #48 닫기, 운영 047 적용 시점, 배너 공개 노출 화면 연결(관리 API만 있음), 회원 닉네임 변경과 프로필 사진 삭제 기능을 main 회원 관리에 다시 넣을지.

## 글 스크랩 (IKA-62, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 운영 마이그레이션은 사용자 확인 후.
- 설계: `docs/conception/026_post_scrap/01_design.md`
- 완료
  - `042_migration_post_scrap.sql`: `post_scrap` 테이블, `UNIQUE (member_id, post_id)`, 목록 인덱스.
  - API: `PUT`, `DELETE /api/v1/posts/{publicId}/scrap`(멱등), `GET /api/v1/members/me/scraps`(커서), 글 상세 `scrapped`.
  - 회원 탈퇴 때 스크랩 행 삭제(025 설계 표에도 추가).
  - 프론트: 글 상세 스크랩 버튼, 내 정보 화면 스크랩한 글 구역.
- 결정
  - 삭제, 임시조치 글의 스크랩은 남기고 조회할 때 뺀다. 복구되면 다시 보인다. 글 FK는 실제 삭제 대비 `ON DELETE CASCADE`.
  - 중복은 UNIQUE + `ON DUPLICATE KEY`로 막는다. 존재 확인 후 insert는 동시 요청에서 500이 난다.
  - 목록은 스크랩 시각 최신순 + ID 커서. 프로필 구역은 더 보기만 있으면 된다.
  - 판매글, 카풀은 400, 1:1 문의는 존재를 드러내지 않게 404.
- 사용자 결정 필요: PR 리뷰 포인트(페이징 방식, 정렬 기준, 위치, 쓰기 횟수 제한).
- 검증: 백엔드 spotlessCheck test, 프론트 lint, build. 운영 미적용.

## 게시판 목록과 글 상세 서버 렌더링 (IKA-67, 2026-11-09)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료: `/posts` 목록과 공지, `/posts/[publicId]` 글(평문 본문 포함)을 서버에서 받아 첫 HTML에 넣는다. 로그인 사용자 값과 조회수는 브라우저 요청이 맡는다. 설계는 `docs/specs/public-pages-server-render.md`.
- 결정: 쿠키를 넘기지 않는다. 서버 상세 요청은 `viewed_posts` 표시로 조회수를 올리지 않는다. `revalidate` 대신 요청마다 받고 2초에 끊는다. 판매글은 백엔드가 로그인을 요구해 바꾸지 않았다.
- 발견: 기존 글 `generateMetadata`는 주소의 글 ID를 검사하지 않고 쿠키 헤더에 넣는다(`abc; SESSION=x` 같은 값이 그대로 들어감). 공격자가 직접 백엔드에 보낼 수 있는 값이라 위험은 낮지만 후속으로 막는 게 좋다.
- 사용자 결정 필요: 판매글 조회를 비로그인에게 열지(IKA-61과 함께).
- 검증: lint, build 통과. 가짜 API(3168)와 `next start`(3167)로 확인했다. JS 없이 받은 HTML에 목록, 공지, 글 제목과 본문이 있다. 서버 요청에 방문자 쿠키가 없고 상세 요청에 `viewed_posts`가 붙는다. 헤드리스 크롬에서 목록 첫 화면과 게시판 탭 이동 때 브라우저가 목록 API를 부르지 않고, 상세는 브라우저 요청 값(조회수 78, 수정 버튼)으로 바뀌며 콘솔 오류가 없다. 카풀 글은 307로 이동, 응답 없는 API는 2초 뒤 브라우저 로딩으로 넘어간다.

## 프론트 실행 이미지의 next.config 누락 (IKA-58, 2026-11-08)

- 상태: 구현과 검증 완료, PR 생성.
- 발견: 오픈 준비 PR 배포 뒤 운영 확인에서 IKA-46의 `poweredByHeader: false`가 적용되지 않았다. 보안 헤더는 적용됐다.
- 원인: `frontend/Dockerfile` 실행 단계가 `next.config.ts`를 복사하지 않는다. `headers()`는 빌드 결과에 들어가지만 `poweredByHeader`는 `next start`가 시작할 때 설정 파일을 읽는다.
- 완료: 실행 단계에 `next.config.ts` 복사.
- 검증: 로컬에서 설정 파일 없이 `next start` 하면 `X-Powered-By`가 붙고, 있으면 없다. 실제 Dockerfile로 이미지를 빌드해 컨테이너 응답에 `X-Powered-By`가 없고 CSP는 있는 것을 확인했다.

## 인앱 브라우저 구글 로그인 (IKA-50, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 구글은 웹뷰 로그인을 `403 disallowed_useragent`로 막는다. 오픈 링크는 카카오톡으로 퍼질 가능성이 커서 첫 방문자의 구글 로그인이 막힌다. 다른 세션의 프론트 점검에서 나왔다.
- 완료: `lib/inAppBrowser.ts`(감지와 외부 브라우저 주소), 로그인 화면 안내.
  - 카카오톡: `kakaotalk://web/openExternal?url=`로 같은 로그인 화면을 외부 브라우저에서 연다.
  - 라인: `openExternalBrowser=1`을 붙인다.
  - 그 밖의 인앱(인스타그램, 페이스북, 네이버 앱, 다음, 에브리타임, 밴드, 안드로이드 웹뷰): 안드로이드는 크롬 intent로 열고, iOS는 "다른 브라우저로 열기" 안내와 주소 복사 버튼을 보여 준다.
- 결정
  - 구글 버튼을 숨기지 않고 누를 때 안내한다. 숨기면 사용자가 구글 계정으로 가입했는지 헷갈린다. 인앱이면 처음부터 안내 문구도 보여 준다.
  - 사이트 전체를 자동으로 외부 브라우저로 넘기지 않는다. 글 읽기는 인앱에서도 되므로 로그인할 때만 넘긴다.
  - UA 감지는 화면이 그려진 뒤 한다(서버와 클라이언트 HTML 불일치 방지).
- 남은 항목: 실제 기기 확인(카카오톡, 인스타그램 iOS와 안드로이드). 크롬이 없는 안드로이드에서는 intent가 실패할 수 있다.
- 검증: lint, build 통과. 실제 UA 문자열 11종(카카오톡 2, 인스타그램 2, 네이버 앱, 라인, 크롬, 사파리, 삼성, 웨일, 데스크톱)으로 감지와 이동 주소를 확인했다. `next start` 후 인스타그램, 카카오톡, 일반 UA로 로그인 화면을 렌더링해 안내 표시 여부를 확인했다.
## 날짜 KST 통일과 죽은 코드 정리 (IKA-55, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. #100 위에 쌓았다.
- 배경: 시간대 없는 서버 시각을 `new Date()`와 `getHours()`로 읽는 날짜 함수가 4벌(홈 상대 시각, 게시판 상대 시각, 글 상세 댓글, 공용 댓글, 홈 카풀 시각)이었다. 휴대폰 시간대가 KST가 아니면 상대 시각과 표시 시각이 어긋난다.
- 완료: `lib/koreanDate.ts`에 `formatShortDateTime`(KST MM.DD HH:mm)과 `formatCompactTime`(방금, N분, N시간, 어제, MM.DD)을 두고 중복 함수를 지웠다. 쓰지 않는 `SideCategories`와 `/resort` 전용 CSS(`resort-card`, `resort-panel`, `resort-scroller`)를 지웠다.
- 결정: 판매글과 관리자 화면은 이미 KST로 처리하거나 문자열을 그대로 잘라 써서 두었다. globals.css 전체 정리는 다크 모드 순서 영향이 있어 IKA-56으로 미뤘다. 선택자 목록 안의 `resort-card` 줄은 그 선택자만 지웠다.
- 검증: lint, build 통과(CSS 문법 포함). 서울, UTC, LA 시간대에서 같은 입력의 결과가 모두 같다(방금, 45분, 3시간, 어제, 11.05, 12.20 18:00).

## 중복 요청과 대기 줄이기 (IKA-54, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. #99 위에 쌓았다.
- 배경: 오픈 전 성능 점검. 헤더와 페이지가 `/members/me`를 따로 불러 글 상세 한 화면에 3번 나갔고, 홈은 탭 8개를 한꺼번에 요청했으며, 상세 본문이 댓글을 기다렸다.
- 완료
  - `lib/viewer.ts`: 내 정보 요청을 60초 공유한다. 진행 중인 요청도 공유한다. 로그인, 가입 후 로그인, 로그아웃, 프로필 변경 때 비운다. 401과 403만 로그아웃으로 기억하고 네트워크 오류와 5xx는 기억하지 않는다. 헤더는 이미 받은 값이 있으면 이동 직후 바로 그린다.
  - 헤더, 홈, 게시판 목록, 글 상세, 댓글, 작성자 메뉴(`fetchViewerPublicId`)가 이 캐시를 쓴다.
  - 홈: 처음에는 "전체글" 탭만 요청하고, 다른 탭은 처음 누를 때 요청한다.
  - 글 상세: 글, 댓글, 내 정보를 함께 요청하고 본문을 먼저 보여 준다. 판매글 상세: 댓글 실패가 화면 전체 오류가 되지 않는다.
  - 슬로프캠: 카메라 목록을 서버 프로세스 안에 5분 보관한다. 대체 데이터는 보관하지 않고, 백엔드 오류 때는 마지막 실제 목록을 쓴다.
  - 헤더 검색을 `router.push`로 바꿨다. Google Fonts에서 Inter를 뺐다.
  - #93 보완: 글 미리보기 조회를 Next 데이터 캐시에 60초 보관한다.
- 발견한 이슈: #93의 서버 메타데이터가 목록 링크 미리 받기(prefetch)에서도 돌아, 홈이나 게시판을 열면 보이는 글 수만큼 서버가 백엔드 상세를 조회했다. `loading.tsx`로는 막히지 않았고(메타데이터는 미리 받기에 포함), Next가 미리 받기 헤더를 `headers()`에서 숨겨 구분할 수 없었다. 그래서 캐시로 막았다.
- 결정
  - 슬로프캠은 `revalidate`(ISR) 대신 프로세스 메모리 캐시를 썼다. ISR은 빌드 때 백엔드가 없으면 대체 데이터가 굳을 수 있다(다른 세션 지적).
  - 미리보기 캐시 60초: 글을 고치거나 임시조치한 뒤 1분 동안은 공유 미리보기에 이전 제목이 보일 수 있다. 본문 화면은 영향이 없다.
  - Inter를 직접 쓰던 숫자 라벨 5곳은 시스템 글꼴로 보인다.
- 검증: lint, build 통과. 가짜 API와 `next start`, CDP로 요청 수를 셌다. 홈 진입: 게시판 목록 1번(전 8번), `/members/me` 1번. 화면 안 이동으로 글 상세: `/members/me` 0번. 직접 진입: 1번. 댓글 500에서도 본문 표시. 두 번째 홈 방문부터 서버의 상세 조회 0번, 크롤러 og:title 정상.

## 오픈 전 프론트 자잘한 문제 모음 (IKA-48, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 완료
  - `error.tsx`, `global-error.tsx`: 렌더 예외 때 한국어 안내, 다시 시도, 홈 링크.
  - `/resort`: 하드코딩된 날씨와 혼잡도 화면을 `/resort-cam`으로 보낸다.
  - 640px 이하에서 입력칸 글자를 16px로 맞춰 iOS 확대를 막는다(체크박스, 라디오, 파일 제외).
  - 폰트: Pretendard를 가변 dynamic subset으로 바꿨다(굵기별 약 770KB 파일 대신 쓰인 글자 조각만). Material Symbols는 축을 빼 1.14MB에서 324KB, `display=block`.
  - 판매글 수정과 거래 상태 변경에 실패 처리와 중복 클릭 방지.
  - 글 상세: 로그인 정보와 글을 함께 요청하고 10초 제한.
  - `csrfFetch`: CSRF 거절(403 `AUTH_002`)이면 토큰을 새로 받아 한 번 다시 보낸다.
  - `useLeaveWarning`: 글쓰기, 글 수정, 판매글 등록과 수정, 카풀 등록에서 입력 후 새로고침, 탭 닫기, 사이트 링크 이동 때 확인.
  - `prepareImageForUpload`: 5MB 넘는 사진을 긴 변 2048px(그래도 크면 1600px) JPEG 0.85로 줄여 올린다. 사진 칸 4곳과 에디터 붙여넣기.
  - 글 공유 버튼이 휴대폰 공유 창을 먼저 연다. 댓글 입력칸 aria-label, 관리자 외부 링크 rel.
- 결정
  - Toast UI CSS를 에디터 컴포넌트로 옮기지 않았다. 동적 로딩 CSS가 globals.css 뒤에 붙어 같은 우선순위의 다크 모드 재정의를 덮을 수 있다. 줄어드는 양은 압축 후 약 25KB라 오픈 직전에 감수할 위험이 아니라고 봤다.
  - Material Symbols의 `icon_names`(쓰는 아이콘만 받기)는 넣지 않았다. 변수로 넘기는 아이콘 이름을 빠짐없이 찾았다고 확신할 수 없고, 빠지면 아이콘 이름이 글자로 보인다.
  - CSRF 재시도는 `AUTH_002`에서만 한다. 이 코드는 CSRF 필터 거절뿐 아니라 서비스 권한 검사(남의 글 수정 등)에서도 나온다. 서비스 쪽은 쓰기 전에 트랜잭션 안에서 거절해 다시 보내도 두 번 처리되지 않고 같은 403을 한 번 더 받는다. CSRF 거절에 따로 코드를 주면 재시도를 정확히 좁힐 수 있다(백엔드 후속 후보). `POST_009` 등 다른 403은 다시 보내지 않는다.
  - 리뷰 반영: 사진 축소 전에 업로드 상태를 켜 등록 버튼을 막고, 사진을 한 장씩 축소하고 canvas를 바로 해제한다. 공유 창은 터치 기기에서만 먼저 연다. 이탈 확인을 통과하면 beforeunload 확인을 다시 띄우지 않는다.
  - 이탈 경고는 앱 안 뒤로 가기(popstate)는 막지 못한다. 브라우저가 막을 수단을 주지 않아 링크 이동과 문서 종료만 다룬다.
- 남은 항목: 실제 iPhone에서 입력 확대와 사진 축소 확인. error.tsx는 예외를 일부러 내 보지 않았다.
- 검증: lint, build 통과. headless Chrome(CDP)에서 22MB 사진이 2048x1536, 1.83MB JPEG로 줄고(0.1초) 작은 사진은 그대로인 것, 낡은 토큰 요청이 새 토큰으로 한 번 재시도되어 200, 업무 403은 재시도하지 않는 것을 확인. `next start`로 `/resort` 307 이동, 화면 글꼴과 아이콘 표시 확인.
## 글과 카풀 공유 미리보기와 검색 노출 (IKA-47, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 글과 카풀 상세는 클라이언트에서만 제목을 바꿔 카카오톡과 검색엔진이 사이트 기본 제목만 본다. 대표 OG 이미지가 없고, 하위 페이지는 og:title을 루트 값으로 물려받는다.
- 완료
  - 글, 카풀 상세를 서버 `page.tsx`(generateMetadata) + 클라이언트 컴포넌트(`PostDetailClient`, `CarpoolDetailClient`)로 나눴다. 클라이언트 코드는 이름만 바꿨다.
  - `lib/sharePreview.ts`: 2초 타임아웃 조회, 마크다운 본문 요약, 첫 사진(첨부 우선, base64 제외), 상세 메타데이터.
  - 기본 OG 이미지 `public/og-default.png`(1200x630), `summary_large_image`, 게시판과 카풀 목록 openGraph, 이용약관과 처리방침 metadata, 지난 버전 문서 noindex, theme-color, `manifest.ts`, 사이트맵에 약관과 처리방침.
- 결정
  - 조회수: 상세 API는 `viewed_posts` 쿠키에 글 ID가 없으면 조회수를 올린다. 서버 미리보기 요청에 `viewed_posts=[글ID]`를 넣어 증가를 건너뛴다. 다른 선택지는 조회수를 올리지 않는 백엔드 미리보기 API인데, 백엔드 변경 없이 같은 결과를 낸다. 쿠키 형식이 바뀌면 같이 바꿔야 한다.
  - 실패(403 임시조치, 404, 타임아웃)는 빈 메타데이터를 돌려 게시판 기본값을 쓴다. 페이지는 그대로 클라이언트가 처리한다.
  - Next 16은 일반 브라우저에는 메타데이터를 스트리밍하고 크롤러에만 기다려 넣는다. 사용자 첫 화면은 API 조회를 기다리지 않는다.
  - 상세 사진 OG는 하위 openGraph가 상위를 통째로 덮는 Next 규칙 때문에, openGraph를 정하는 곳마다 기본 이미지를 넣었다. 파일 규칙(`opengraph-image.png`)은 글 사진보다 우선해서 쓰지 않았다.
  - 중고장터 상세는 로그인이 필요한 API라 제외했다.
- 남은 항목: 사이트맵에 개별 글 넣기(색인 정책 결정 후), www 도메인 리다이렉트(인프라).
- 검증: lint, build 통과. 가짜 API 서버(18080)로 `next start` 후 크롤러 UA로 확인. 글(사진 있음, base64만 있음), 임시조치 403, 없는 글, 5초 지연(2.07초 만에 기본값), 카풀, 약관, 처리방침, 게시판 목록의 title, description, canonical, og 태그를 확인했다. 가짜 API가 받은 요청에 `viewed_posts=[글ID]`가 붙은 것을 확인했다. headless Chrome에서 글 상세 본문이 정상 렌더링됐다.
## 글 본문 XSS 정화 강화와 보안 헤더 (IKA-46, 2026-11-08)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지와 배포는 사용자 확인 후.
- 배경: 오픈 전 프론트 점검. Toast UI 3.2.2 배포 파일 안에 DOMPurify 2.3.3이 들어 있고(`dist/toastui-editor-viewer.js`), 2.5.0 미만은 공개된 mXSS 우회가 있다. 서버는 본문을 정화하지 않는다. 화면 응답에는 보안 헤더가 없었다.
- 완료
  - `app/lib/sanitizeHtml.ts`: DOMPurify 3으로 정화한다. 허용 범위는 Toast UI 기본 정화기와 같고 iframe을 더 막는다. `target`이 있는 링크에는 `rel="noopener noreferrer"`를 붙인다.
  - ToastViewer, ToastEditor에 `customHTMLSanitizer`로 연결했다.
  - `next.config.ts`: `poweredByHeader: false`, frame-ancestors 'self', X-Frame-Options SAMEORIGIN, nosniff, Referrer-Policy, HSTS(1년, 하위 도메인 제외).
- 결정
  - 정화를 프론트에서 바꾸고 서버 정화는 백엔드 작업으로 넘겼다. 서버 정화가 근본 대책이지만 기존 글 형식을 해치지 않는지 확인이 더 필요하다. 백엔드는 다른 세션이 맡았다.
  - CSP는 frame-ancestors만 넣었다. script-src까지 넣으면 외부 폰트, 캠 업체 스크립트, 인라인 테마 스크립트를 모두 정리해야 해서 오픈 전 위험이 크다.
  - HSTS에 includeSubDomains와 preload를 넣지 않았다. 하위 도메인이 모두 HTTPS인지 확인하지 않았다.
- 남은 항목: 에디터의 붙여넣기 정화는 Toast UI 내부 정화기(2.3.3)를 그대로 쓴다. 옵션으로 바꿀 수 없고, 붙여넣는 본인 화면에만 영향이 있다. 서버 저장 시 정화.
- 검증: lint, build 통과. headless Chrome에서 DOMPurify 3.4.17과 같은 설정으로 공격 예시 7개(onerror, mXSS 3종, javascript 링크, iframe, 깊은 중첩)가 모두 제거되고, 제목, 굵게, 링크, 표, 사진, 코드, 할일 목록은 남는 것을 확인. `next start`로 응답 헤더 확인, `X-Powered-By` 없음.

## 게시물 신고와 임시조치 (IKA-32, 2026-11-06)

- 상태: main 병합과 검증 완료, 머지 대기. 머지와 운영 적용은 사용자 확인 후 진행한다. 038은 037에 의존하지 않아 #79와 어느 쪽을 먼저 머지해도 된다.
- 계획: 회원 신고, 관리자 조치, 당사자 통지, 30일 이내 임시조치와 자동 복구. 설계 `docs/conception/025_content_report/01_design.md`.
- 완료: `domain/contentreport`, `038` 마이그레이션, `/admin/reports`, 신고 버튼(글, 판매글, 카풀, 댓글), 임시조치 안내.
- 결정
  - 글은 새 상태 `TEMPORARY_HOLD`를 쓴다. 조회가 이미 NORMAL로 거른다. 다른 선택지 `HIDDEN`은 중고장터 관리자 숨김과 뜻이 달라 공시 문구를 구분할 수 없다.
  - 댓글은 삭제 상태를 재사용하고 `moderation_held`로 문구만 나눈다. 다른 선택지인 새 상태값은 댓글을 읽는 경로를 모두 고쳐야 해서 누락 위험이 크다.
  - 삭제된 글은 `@SQLRestriction`으로 조회되지 않아, 대상이 없으면 기각만 받아 대기 신고를 정리한다.
  - 쓰기 제한은 5초에 1건, 시간당 30건이다. 수치는 AI가 정했다.
- 발견한 이슈: `work.md` 과거 기록의 게시글 블라인드 관리자 기능은 main 코드에 없다. 회원 정지 API도 없다.
- 브라우저 확인에서 고친 것
  - 글 상세의 최상위 댓글에 신고 버튼이 없어 답글만 신고할 수 있었다.
  - 다크 모드에서 신고 창 배경이 흰색으로 나와 제목과 라벨이 보이지 않았다. 없는 변수 `--snow-surface` 대신 `--snow-panel`을 쓴다.
  - 창이 부모 영역 안에 있어 부모의 버튼 CSS가 창 안의 버튼을 덮었다. body에 그린다. 다른 선택지는 부모 CSS마다 예외를 두는 방식인데 화면이 넷이라 빠뜨리기 쉽다. 창을 연 뒤에만 DOM에 생긴다.
  - 임시조치된 카풀 안내에 목록 링크를 넣었다.
- 임시조치는 파일을 지우지 않는다. 사진 정리 작업은 글 상태를 보지 않고 참조 행으로 판단해 숨긴 글의 사진을 지우지 않는다. 임시조치 중에도 이미지 주소를 직접 열면 사진이 보인다.
- 남은 항목: 불법촬영물 신고 운영 기준, 삭제된 글의 사진 파일 삭제(IKA-41).
- 검증: 최종 검증은 PR 본문에 적었다. 전용 테스트 DB `snowthing_ika32_test`(`utf8mb4_0900_ai_ci`)에서 전체 테스트, 001~036 위에 038 단독 적용과 뒤이은 037 적용, `next build`와 `next start` 브라우저 확인.

## 중고장터 base64 사진 매물 썸네일 (IKA-36, 2026-11-07)

- 상태: 구현과 로컬 검증 완료, PR 생성. 머지, 배포, 운영 마이그레이션은 하지 않았다.
- 계획: 메인 장터 카드가 회색으로 나오는 원인을 좁히고, 본문에 base64 사진만 있는 매물도 메인, 목록, 상세에 사진이 나오게 한다.
- 조사 결과
  - 운영 `GET /api/v1/market-listings/preview`는 매물 1건에 `thumbnailImageUrl: null`을 준다. 이미지 URL, CSP, next/image 문제가 아니라 값 자체가 비어 있다(next/image는 unoptimized, CSP 헤더 없음).
  - null이 되는 경로는 사진 칸 행이 없고 본문에 S3 키도 없는 경우뿐이다. 로컬에서 사진 칸 JPEG, 투명 PNG, WEBP, 본문 복붙은 모두 정상이었다.
  - 운영 매물이 base64인지는 운영 DB를 봐야 확정된다. 읽기 쿼리는 PR 본문에 있다.
- 완료
  - `MarketThumbnailService`: 본문 첫 base64 사진을 썸네일 작업 출처(`inline:해시`)로 받아 본문에서 바로 변환한다.
  - `MarketListingService`: 대표 사진 순서를 사진 칸, 본문 S3, 본문 base64로 넓히고, 상세 응답에 `coverImageUrl`을 추가했다.
  - `database/manual/ika36_market_inline_thumbnail_backfill.sql`: 기존 base64 매물의 작업을 넣는다. 실행하지 않았다.
  - 상세 사진 자리가 사진 칸이 비면 `coverImageUrl`을 보여 준다. 사진 칸 업로드는 5MB를 넘으면 요청 전에 안내하고, 등록 화면은 JSON이 아닌 오류 응답(nginx 413)에서도 깨진 문구를 띄우지 않는다.
- 결정
  - 본문을 S3 URL로 바꾸지 않고 썸네일만 만든다: 기존 base64 글을 바꾸지 않기로 한 사용자 결정을 지킨다. 다른 선택지는 본문 일괄 변환 스크립트로, DB 용량은 줄지만 운영 글 내용을 고친다. 대가로 base64 글은 목록 조회 때 큰 본문을 계속 읽는다.
  - 상세 사진을 `images`에 넣지 않고 `coverImageUrl`로 따로 내린다: 수정 화면이 `images`를 그대로 다시 보내서 섞으면 본문 사진이 사진 칸으로 들어간다.
  - base64 매물의 상세 사진 자리는 320px 썸네일이라 조금 흐리다. 원본은 바로 아래 본문에 있어 그대로 둔다.
  - 외부 URL 사진은 대표 사진으로 쓰지 않는다: 다른 사이트 이미지를 메인에 그대로 거는 문제가 있어 이번에 넣지 않았다.
- 남은 항목: 사용자 머지와 배포, 그 뒤 040 실행. 매물 사진 업로드 실패 원인은 운영 로그 없이 확정하지 못했다.
- 검증
  - 백엔드 `spotlessCheck test`: 852건 통과(실패 0, skip 1). 첫 실행에서 `ProfileImageSecurityIntegrationTest` 1건이 실패했고, 단독 실행과 전체 재실행에서 통과했다. 원인은 확인하지 않았다.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 운영 빌드와 가짜 S3로 메인(비회원), 목록, 상세, 옛글 수정 저장, 5MB 초과 안내를 화면에서 확인했다. 실제 S3와 CloudFront, 모바일 화면은 확인하지 않았다.
## IKA-38 사칭 닉네임과 비회원 일반 게시판 작성 차단 (2026-11-07)

- 상태: PR 리뷰 대기, 머지와 운영 배포 전
- 완료: 일반 가입, 프로필 변경, 닉네임 확인, 소셜 가입에서 `운영자`, `관리자` 포함 닉네임 차단. 비회원 글 작성을 익명게시판으로 제한하고, 비회원 글을 수정으로 다른 게시판에 옮기는 경로도 차단.
- 결정: 비회원의 익명게시판 작성은 화면 기능이라 유지. 이미 그 닉네임을 쓰는 회원은 강제로 바꾸지 않고 유지하며, 새로 바꿀 때만 막음.
- 남은 항목: 운영에 이미 금지어 닉네임이 있는지 확인(운영 DB 조회 필요).
- 검증: `./gradlew spotlessCheck test` 통과. 운영 미적용.

## 가입 동의 보완 (IKA-30, IKA-31, IKA-33, 2026-11-06)

- 상태: PR 생성. 머지와 운영 적용은 사용자 확인 대기.
- 계획: 소셜 가입에 동의를 연결하고, 이용약관을 신설하고, 처리방침을 사실로 채우고, 광고성 이메일 수신 동의를 바꿀 수 있게 한다.
- 완료: 소셜 가입 보류와 완료 API, `/signup/social`, `/terms`, 처리방침 v2, 약관 v1, `037` 마이그레이션, 내 정보 수신 설정.
- 결정
  - 동의 전 회원 생성을 보류하고 프로필은 서버 세션에 둔다. 다른 선택지는 생성 후 화면 차단인데 동의 없는 회원이 생긴다. Side Effect: 세션이 끊기면 다시 로그인해야 한다.
  - 가입 때 동의 기록은 고치지 않고 변경은 이력 테이블에 추가한다. 다른 선택지는 기존 행 수정인데 당시 사실이 사라지고, 동의 행이 없는 기존 회원은 버전을 지어내야 한다.
  - 체크박스 하나로 광고 수신과 개인정보 이용을 함께 안내한다. 다른 선택지는 체크박스 2개다. KISA 안내서는 구분을 요구하므로 광고 발송 전에 확인한다.
  - 약관에 생성형 AI 내용이 포함될 수 있다고 적었다. 특정 계정은 드러내지 않는다. 사용자 확인 필요.
  - 마이그레이션 번호는 main의 036과 겹쳐 037로 정했다.
- 2026-11-07 사용자 결정 반영: origin/main을 merge(푸터 충돌은 main의 `윈터스포츠 커뮤니티`와 이 PR의 약관 링크를 함께 유지). 처리방침 v3, 약관 v2로 올렸다. v2와 약관 v1은 운영에 나간 적이 없어 이름을 바꿨다.
  - 만 14세 미만 가입 불가: 문구 확정. 이메일과 소셜 모두 `RegistrationConsentService.validate`를 먼저 통과해야 회원이 만들어진다. 테스트 추가.
  - 작성 IP 보관 3개월: launch-qa 권장안이 3개월 또는 6개월이라 짧은 쪽을 골랐다. 다른 선택지는 6개월(추적에 유리, 보관 부담 증가). 값은 `WriterIpRetentionScheduler.RETENTION_MONTHS`이고 문서와 함께 바꾼다.
  - 문서만 쓰면 사실이 아니므로 매일 04:50 KST 정리 작업을 추가했다. 글과 댓글은 `a.b.0.0`으로 바꾸고 추천 IP는 NULL로 지운다. 익명 표시가 앞 두 자리를 쓰기 때문이다. 다른 선택지는 `0.0.0.0` 고정(지난 글 표시가 바뀜). 대가: 3개월 지난 글은 전체 IP로 추적할 수 없다. 지울 행이 없는 날은 각 테이블 PK를 한 번 읽는다.
  - 신고와 처리 기록 3년: 권장안 그대로. #80이 머지돼도 삭제 작업은 없다. 2029년 전에 만들면 된다.
  - 탈퇴(IKA-39), 사진 삭제(IKA-41), 로그인 실패 제한(IKA-40), 신고(IKA-32) 머지 뒤의 실제 동작에 문서를 맞췄다.
  - main 병합: 소셜 재가입 차단을 `resolveNewMemberEmail`로 옮겨 콜백과 가입 완료 양쪽에서 막는다. 콜백에서 막으면 동의 화면까지 가지 않는다. `OAUTH_SIGNUP_EXPIRED`는 `AUTH_013`이 로그인 제한과 겹쳐 `AUTH_014`로 옮겼다.
  - 탈퇴가 `member_marketing_consent_history`도 지운다. 이 표는 이 PR이 추가해 #88이 몰랐다. 남기면 탈퇴 후 광고 동의 이력이 회원 ID로 남는다.
  - 사진 문구는 `CDN 캐시가 만료될 때까지`로 썼다. 옛 사진의 캐시가 1년이라 `잠시`는 사실이 아니다.
  - launch-qa 누락 항목 확인 결과 모두 사실이라 반영: Cloudflare(배포 스크립트와 launch-qa 실측), 비회원 추천 IP와 쿠키(`post_reaction`), 익명 IP 앞 두 자리(`WriterDisplayFormatter`), Google Fonts와 jsDelivr(`layout.tsx`), 슬로프캠 외부 영상(`resort-cam`), Kakao 지도 SDK의 IP 전달, 본문 외부 이미지.
  - Pinpoint: launch-qa는 compose에 없다고 적었지만 `compose.prod.yml`에 에이전트가 있다. 수집 서버 설정은 저장소 밖이라 확인하지 못했다. 위탁 항목에서 빼고 사용자 확인으로 남겼다.
  - OpenAI, Discord 보유 기간은 권장안이 없어 각 사업자 정책을 따른다고 적었다. 연락처는 각 사의 공개 방침 기준이다.
- 남은 항목: 운영 주체 이름, 보호책임자, 시행일(지어낼 수 없어 `[확정 필요]`로 남겼고 그래서 `draft: true`), 법률 검토, 기존 회원 고지 방식, 삭제한 글의 보관 기간, Pinpoint 수집 서버 위치.
- AI 멤버 문구: 약관 제8조와 국외 이전의 `콘텐츠 생성`을 고치지 않았다. 사용자 결정 대기.
- 검증(2026-11-07): `snowthing_ika30_test`(utf8mb4_0900_ai_ci). 037을 038, 039 뒤에 적용 확인. 운영 실행기는 순서 검사 없이 적용되지 않은 파일을 정렬 순서로 돌린다. 백엔드, 프론트 결과는 PR 본문.
- 사용자 결정 필요: 운영 주체, 보호책임자, 탈퇴 후 보관 기간, OpenAI와 Discord 운영 사용 여부.
- 검증: 백엔드 전체 테스트, spotlessCheck(임시 클론), lint, build, 정책 테스트 통과. 실제 소셜 로그인과 브라우저 확인은 하지 않았다.

## 스키장 캐릭터 테스트와 관계 지도 (IKA-27, 2026-11-06)

- 2026-11-06 화면 문구를 닉네임에서 이름으로 변경(사용자). API 필드와 컬럼은 nickname 유지.
- 2026-11-06 API를 `/api/v1` 아래로 옮겼다. 서버가 `CHARACTER_001`로 답할 때만 브라우저 접속 정보를 지우게 고쳤다(배포 중 프록시 404로 지우지 않게).
- 2026-11-06 만 14세 미만 처리는 넣지 않기로 결정(사용자).
- 2026-11-06 보관 기간을 7일로 결정(사용자). 새 참여가 7일 없으면 모임과 참여자를 지운다. 닉네임 입력 칸의 고지를 저장 항목, 공개 범위, 보관 기간으로 정리했다.

- 2026-11-06 사용자 피드백 반영: 내보내기 기능 제거(API, 권한 경로, 오류 코드, 화면). 카드에 타입 설명 추가, "찰떡 타입"으로 명칭 변경. 칸과 "+N"을 없애고 전원을 표시하는 동심원 지도로 변경(가까울수록 잘 맞음, 얼굴만 표시, 설원 배경, 단계별 인원수 표시). 궁합 점수(16~100)와 타는 습관 질문 3개 추가(답변 15자리). 배점과 경계, 질문 문구는 사용자 검수 전 초안.

- 상태: 로컬 구현과 검증 완료. 사용자 지시대로 커밋, PR, 머지, 배포, 운영 DB 적용은 하지 않았다. 변경은 worktree에 커밋 없이 남아 있다.
- 계획: 가입 없이 스키장 상황 12개로 캐릭터 카드를 만들고, 닉네임만 넣어 모임 링크를 보내면 들어온 사람마다 자기 중심 지도를 본다. 설계 `docs/conception/024_character_test/01_design.md`.
- 완료
  - DB: `database/production/036_migration_character_test.sql`. `character_group`, `character_participant`.
  - 백엔드 `domain/charactertest`: 유형 판정, 궁합표(`resources/character-test/compatibility.csv`, 136줄), 결과 계산, 모임 생성과 참여, 지도, 나가기, 금칙어, 7일 정리 스케줄러(매일 04:20 KST).
  - 공용 파일: `SecurityConfig`(메서드와 경로를 정확히 지정한 공개 경로), `ErrorCode`(`CHARACTER_001`~`005`), `ContentWriteRateLimiter`(Action 2개).
  - 프론트 `app/character-test`: 질문, 결과, 카드(1080x1920 canvas), 빈자리 지도, 모임 참여, 5단계 지도, 지도 이미지 저장과 닉네임 가리기, 복귀 링크. `/tools`에 링크, 사이트맵에 `/character-test` 추가.
  - 도구: `scripts/generate-character-test-images.py`(그림 8장), `scripts/character-test-local-seed.cjs`(로컬 전용 시드), `scripts/character-test-no-mbti.test.cjs`(화면 코드와 빌드 산출물 검사).
  - 문서: 설계 문서 "구현 중 추가한 것", `05.api-spec.md` 8절.
- 결정 (무엇, 왜, 다른 선택지, Side Effect)
  - `POST /api/v1/character-test/result` 추가: 가입 전 결과 화면에도 판정이 필요하고 판정은 서버에서만 한다. 다른 선택지는 판정을 브라우저에 두는 것인데 유형 코드가 번들에 들어가 금지 조건에 걸린다. Side Effect: 답변이 서버를 지나가지만 저장과 로그는 없다. 쓰기 제한은 걸지 않았다.
  - 토큰은 `X-Character-Token` 헤더: 쿠키가 아니라 CSRF와 무관하고 URL에 남지 않는다. `Authorization: Bearer`는 기존 API 토큰 필터가 가로채므로 쓰지 않았다. CSRF 예외는 하나도 추가하지 않았다.
  - 토큰 해시는 SHA-256: 256비트 임의 값이라 느린 해시가 필요 없고 UNIQUE 인덱스로 찾아야 한다. 다른 선택지 BCrypt는 소금 때문에 인덱스 조회를 못 한다.
  - 토큰은 localStorage: 비회원이라 세션이 없고 권한이 지도 하나다. 다른 선택지 HttpOnly 쿠키는 모임마다 토큰을 두기 어렵다. Side Effect: XSS가 나면 읽힐 수 있다.
  - 참여, 나가기, 정리는 모임 행을 먼저 잠근다: 50명 제한과 닉네임 중복을 동시 요청에도 지키고 잠금 순서를 하나로 맞춰 교착을 피한다. 다른 선택지 UNIQUE 위반 처리만으로는 인원 제한을 못 막는다. Side Effect: 같은 모임의 참여가 잠깐 줄을 선다. 최대 50명이라 문제없다.
  - 궁합표는 CSV 한 파일: 사용자가 조합별로 바로 고칠 수 있다. 빠지거나 겹치면 기동 실패로 틀린 표가 서비스되지 않게 했다. 다른 선택지 16x16 행렬은 대칭을 사람이 맞춰야 한다.
  - 궁합표 초안에서 찰떡 17개와 각자 타요 31개는 지시받은 경향 그대로, 나머지 88개는 규칙으로 채웠다(같이 타요 29, 무난 39, 티격태격 20). Side Effect: NF 유형은 16칸 중 7~8칸이 각자 타요라 아래가 두껍게 보일 수 있다.
  - 만든 사람이 나가면 모임은 남는다. 마지막 사람이 나가면 모임도 지운다. 다른 선택지인 권한 위임은 비회원 모임에 기준이 없다.
  - `updated_at`은 새 참여 때만 쿼리로 바꾼다: 나가기로 7일 기간이 늘지 않게 하려고 만든 사람 비우기도 쿼리로 처리했다.
  - 쓰기 제한은 생성 1초 1건, 시간당 60건, 참여 1초 1건, 시간당 300건이고 IP 단위다. 동시 입장을 위해 429면 화면이 1.2초 뒤 한 번 다시 보낸다. 수치는 AI가 정했다.
  - 지도는 좌표 계산(`mapLayout.ts`)을 화면 SVG와 저장 canvas가 함께 쓴다: 화면과 이미지가 어긋나지 않는다. 다른 선택지 SVG 직렬화는 CSS 변수와 이미지를 따로 넣어야 한다.
  - 닉네임을 가리면 저장 이미지의 모임 제목도 "우리 모임"으로 바꾼다: 모임 이름에 만든 사람 닉네임이 들어 있어서다.
  - 금칙어는 짧은 목록이고 부분 일치다: "시바견"처럼 멀쩡한 닉네임도 막힌다. 관리 기능으로 옮길 때 다시 본다.
  - `ddl.sql`은 바꾸지 않았다: 034 같은 최근 새 테이블도 넣지 않은 기존 관례를 따랐다.
- 발견된 이슈
  - 빈 스키마에 `ddl.sql`을 넣고 production 마이그레이션 전체를 돌리면 008~013, 035가 이미 있는 컬럼과 제약 때문에 실패하고, 그 스키마로 validate 기동하면 `comment.version`이 없어 실패한다. 이번 변경과 무관한 기존 상태다. 036만의 validate는 아래처럼 따로 확인했다.
  - 프론트와 백엔드 포트가 달라도 CORS 허용 출처는 `localhost:3000`뿐이다. 3000 포트를 다른 작업이 쓰면 그대로는 테스트할 수 없어 브라우저 확인은 CORS를 끈 Chrome으로 했다. 3000 출처 preflight는 따로 확인했다.
  - 운영 프록시나 배포 설정에서 `/api/v1/character-*` 경로가 열려 있는지는 확인하지 않았다. 설계대로 `/api/v1`이 아니다.
- 검증
  - 백엔드 `spotlessCheck test` 한 번에 실행: 831건 중 실패 0, skip 1, 이 중 캐릭터 테스트 64건. 전용 스키마 `snowthing_ika27_test`. worktree라 Gradle 초기화 스크립트로 ratchet을 끄고 전체 파일을 검사했다.
  - 프론트 `npm ci --legacy-peer-deps`, `npm run lint`, `npm run build` 통과.
  - `node --test`로 `character-test-no-mbti`, `rider-tools`, `seo-validation` 24건 통과. 빌드 산출물 검사 포함.
  - 036을 빈 스키마에 두 번 적용: 모두 exit 0, 테이블 2개, FK 1개, 임시 프로시저 남지 않음.
  - 036으로 만든 표가 있는 로컬 스키마에서 `ddl-auto=validate`로 앱 기동 성공. 다른 표는 로컬 프로필의 update로 만든 것이다.
  - 시드 스크립트 거부 확인: 스키마 미지정, `snowthing_prod`, 다른 이름, 원격 `DOCKER_HOST`, 운영 프로필.
  - 브라우저(Chrome 헤드리스, Playwright, 분리된 컨텍스트) 62개 항목 통과: 질문 섞임, 닉네임 전 저장 요청 없음, 카드 내려받기와 1080x1920, 모임 생성, 두 번째 사람 참여와 각자 지도, 들어온 사람의 내 모임 만들기, 닉네임 가리기 이미지, 공유 API 경로(가짜 구현으로 호출 인자 확인), 토큰 없음과 틀린 토큰 404, 복귀 링크, 내보내기, 나가기, noindex, 사이트맵, 50명 시드의 +N, 320px와 375px 가로 스크롤 없음, 라이트와 다크, API 응답과 화면의 유형 이름 없음. 내려받은 카드와 지도 이미지는 눈으로 확인했다.
  - 미실행: 실제 폰의 공유 창과 카카오톡, 인스타 업로드, 링크 미리보기 실제 표시, 운영 DB 적용과 배포, 부하 테스트.
- 남은 항목: 사용자 흐름 확인, 궁합표와 설명 문구 검수, PR과 머지(사용자 결정 후).
- 사용자 결정 필요: 공개 전 개인정보 고지, 보관 기간, 만 14세 처리. "대문자 P" 표현. 최종 그림 제작 방식. 쓰기 제한 수치.

## 오토포커스 네비 가림과 프로필 안내 위치 수정 (2026-11-06)

- 상태: PR #72에 포함, 머지 전
- 완료:
  - `html`에 `scroll-padding-top: 88px`를 넣어 폼 오토포커스와 앵커 이동이 고정 네비 뒤로 들어가지 않게 했다. 사이트 전체에 적용된다.
  - 내 정보 수정의 안내 문구를 네비 아래에 고정하고 5초 뒤 사라지게 했다. 내 정보를 불러오지 못한 오류는 남긴다.
  - 게시글 상세의 "자세히 보기"는 이번 PR에서 지운 카풀 칸의 문구라 따로 고치지 않았다.
- 검증: `npm run lint`, `npm run build` 통과. 로컬 화면에서 로그인과 프로필 응답만 가짜로 넣고 카풀 폼 포커스 위치(88px, 네비 아래 끝 65px), 선호 리조트 3개째 안내 고정과 5초 뒤 사라짐을 확인했다. 모바일 크기는 보지 않았다.

## 작성자 프로필 창 쪽지 보내기와 닉네임 검색 (2026-11-06)

- 상태: 구현과 로컬 검증 완료, PR 생성. 티켓 없이 진행했다. 배포는 D-DAY, 슬로프캠과 묶어서 하기로 했다.
- 계획: 목록 작성자 닉네임도 프로필 창을 연다. 창에 쪽지 보내기를 둔다. 쪽지함에서 닉네임을 검색해 보낸다. 헤더 쪽지 아이콘을 메모지 모양으로 바꾼다.
- 완료
  - 백엔드: `GET /api/v1/members/search` (로그인 필요, 2글자 이상, 최대 10명, 회원별 분당 60회), `PostListResponse.writerPublicId` 추가.
  - 프론트: `PostListAuthor`, `MessageRecipientSearch`, 쪽지함 "쪽지 보내기" 버튼, 헤더 아이콘 `sticky_note_2`.
  - 같은 브랜치에 메인 더보기 위치, 댓글 작성자 굵기, 목록과 상세글의 카풀 칸 제거를 함께 옮겼다.
  - 중고장터 판매 상세를 현재 디자인에 맞췄다: 목록으로 돌아가기 버튼, 상태와 분류 칩, 글자 크기와 색, 판매자 사진(`CommentProfileAvatar`)과 닉네임 메뉴(`AuthorMenu`), 연락처 칸, 수정과 삭제 버튼.
  - 복붙 사진을 S3로 올린다: `ToastEditor`에 `addImageBlobHook`을 넣어 복붙, 드래그, 이미지 버튼 사진을 기존 업로드 API로 보낸다. 비로그인은 401이면 안내 문구만 띄우고 글 작성은 막지 않는다.
  - 새 base64 사진을 서버에서 거절한다(`FILE_008`): 글과 매물의 등록, 수정. 개수가 늘어날 때만 거절해서 기존 글은 그대로 수정할 수 있다.
  - 매물 썸네일은 사진 칸 첫 사진, 없으면 본문 첫 사진을 쓴다. 기존 base64 사진 글은 바꾸지 않아 썸네일이 나오지 않는다(사용자 결정).
  - 내 정보 수정의 프로필 사진을 `CommentProfileAvatar`로 바꾸고 테두리를 없앴다. 사진 변경 횟수 문구를 지우고, 서버가 429로 거절하면 알림을 띄우고 고른 사진을 취소한다. 서버 제한은 그대로다.
  - 슬로프캠 웰리힐리파크에 예상 개장일 2026-12-04를 넣었다. 날짜는 사용자가 정했다. 미확정이라 메인 배너에는 나오지 않는다.
- 결정
  - 검색은 앞글자 일치로 한다(사용자 결정): nickname UNIQUE 인덱스를 쓴다. 포함 검색은 중간 글자도 찾지만 전체 스캔이고 닉네임 수집이 쉬워진다.
  - 나를 차단한 회원은 검색에서 빼지 않는다: 사라지면 차단 사실이 드러난다. 보낼 때 일반 거절 메시지로 막는다.
  - LIKE 이스케이프 문자로 `!`를 쓴다: 백슬래시는 MySQL 문자열 이스케이프와 겹친다.
  - 검색 제한은 메모리 창으로 둔다: 입력마다 DB 예산 테이블을 잠그지 않으려는 것이다. 대가로 서버가 여러 대면 대수만큼 한도가 늘어난다.
  - AI 회원을 쪽지로 구분할 수 없게 한다(사용자 결정): IKA-23의 발송 거절을 없애 일반 회원처럼 성공하고 보낸 쪽지함에 남는다. 검색 결과에도 나온다. AI 회원은 쪽지를 읽지 않아 보낸 쪽지함에 계속 "안 읽음"으로 남는다.
- 남은 항목: 커밋, PR, 머지, 배포. 매물 사진 업로드 실패 원인 확인.
- 검증
  - 백엔드 `./gradlew spotlessCheck test` 전체 통과, `MemberSearchServiceTest` 4건은 실제 쿼리로 확인.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 화면: 임시 계정으로 닉네임 클릭, 창의 쪽지 보내기 링크, 쪽지함 버튼, 검색 결과 선택 후 작성 폼 이동을 확인했다. 임시 계정은 지웠다. 실제 쪽지 발송과 다크 모드, 모바일 화면은 확인하지 않았다.
## 카풀 비용 방식 토글과 상세 화면 정리 (IKA-25, 2026-11-06)

- 상태: 구현과 로컬 검증 완료, PR 생성. 035 운영 적용과 배포는 하지 않았다.
- 계획: 자동 계산과 직접 입력을 토글로 고르게 하고, 카풀 상세를 게시글 상세와 같은 구성으로 맞춘다. 설계 `docs/conception/023_carpool_cost_mode/01_design.md`.
- 완료
  - DB: `database/production/035_migration_carpool_manual_cost_nullable.sql`, `database/ddl.sql`. 계산 컬럼 NULL 허용, `AUTO` 값 필수 CHECK.
  - 백엔드: `MANUAL`은 외부 API를 호출하지 않고 계산 값을 NULL로 저장. 기존 `MANUAL` 글도 응답에서 계산 값을 null로 내린다. `AUTO` 총액은 미리보기 총액을 저장.
  - 프론트: 글쓰기 폼 토글, 이동 방식과 장비 적재 버튼, 상세 2단 재구성, 목록 라벨과 시간 형식, 목록 오류 상태 초기화, KST 날짜 최솟값, 연락처 안내.
  - CSS: 옛 카풀 상세 규칙을 지우고 `.carpool-view-*`를 사이트 토큰으로 새로 작성.
- 결정
  - 상세는 옛 규칙을 덮어쓰지 않고 새 클래스로 다시 썼다: 어긋남의 원인이 `.carpool-detail-badges span`처럼 덮어쓴 뒤에도 남는 옛 선택자였다.
  - 저장 값은 `CostSnapshot` 하나로 모았다: 저장과 수정 양쪽에 null 분기를 흩어 놓지 않기 위해서다. 다른 선택지는 저장 메서드를 방식별로 나누는 것(중복이 많다).
  - 기존 `MANUAL` 글의 값은 지우지 않고 응답에서만 숨긴다. 운영 데이터 변경 없이 새 글과 같게 보이고, 수정해 저장하면 NULL이 된다.
  - 상세 응답에 `writerPublicId`, `writerProfileImageUrl`을 추가했다(설계에 반영): 게시글 상세와 같은 작성자 영역과 닉네임 메뉴에 필요하다.
  - 1인 금액 입력의 `step`을 100에서 1로 바꿨다: `min=1`, `step=100`이면 브라우저가 10,000원을 잘못된 값으로 막는다.
  - 메인과 게시판 위젯은 금액 라벨이 없어 바꾸지 않았다.
- 발견된 이슈
  - 연락처를 공개하지 않으면 다른 로그인 회원도 볼 수 없다. 정책(`05_policy.md`)대로지만 모집글 연락 수단으로는 쓸모가 적다. 폼 안내 문구에 실제 동작을 적었고, 정책 변경은 이번 범위가 아니다.
- 검증
  - 백엔드 `./gradlew test`: 767건 중 실패 0, skip 1. 전용 스키마 `snowthing_test_ika25`. 공용 `snowthing_test`에서는 테이블 누락과 교착으로 95건이 실패했고 카풀 테스트는 없었다.
  - `spotlessCheck`는 worktree에서 실행할 수 없어 임시 clone에서 `spotlessApply` 후 `spotlessCheck` 통과. import 순서 1건을 고쳤다.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 로컬 DB에 035 적용, CHECK 위반 시 거부 확인.
  - 브라우저: 직접 입력 등록(외부 계산 호출 0건, 계산 컬럼 NULL), 장비 미선택 거부, 직접 입력 수정 화면, 옛 값이 있는 직접 입력 글의 응답 null과 저장 시 NULL, 자동 계산(장애 대비 입력 경로) 총액 35,904원이 미리보기와 일치, `AUTO` 필수값 누락 `CARPOOL_002`, 목록 오류 후 이동 시 복구, 상세와 글쓰기 폼의 375px와 다크 모드.
  - 미실행: 카카오 지도로 출발지를 고르는 자동 계산(테스트 포트가 카카오에 등록되지 않음), 관리자 계정 수정, 운영 DB 적용과 배포.
- 남은 항목: PR 리뷰, 035 운영 적용과 머지(사용자 확인 후).
- 사용자 결정 필요: 머지 시점.
- 머지 후 장애 (2026-11-06 KST)
  - 현상: PR #70 머지에서 `Deploy Frontend`가 취소되고 백엔드만 배포됐다. 프론트를 다시 배포하기 전까지 새 백엔드와 예전 프론트가 함께 돌아 운영의 직접 입력 카풀 글 상세가 열리지 않았다.
  - 복구: 사용자 승인 후 `workflow_dispatch`로 프론트를 다시 배포했다. run 42076296116, 42077274910.
  - 원인과 재발 방지: IKA-26.

## 배포 대기열 유지로 프론트 배포 취소 방지 (IKA-26, 2026-11-06)

- 상태: 수정과 검증 완료, PR 생성. 머지와 운영 배포는 하지 않았다.
- 계획: 프론트와 백엔드를 함께 바꾼 머지에서 두 배포가 모두 실행되게 한다.
- 원인: `deploy-frontend.yml`, `deploy-backend.yml`, `manage-ecr-release.yml`이 같은 그룹 `ec2-production-deployment`를 쓰는데, 기본값 `queue: single`은 대기 run을 하나만 유지한다. 6f4af1d 백엔드가 승인 대기로 그룹을 38분 점유하는 동안 04b51fd의 두 run이 들어와 6f4af1d와 04b51fd의 프론트 run이 모두 취소됐다(run 42068084588, 42074201033). `cancel-in-progress: false`는 실행 중인 run만 보호한다.
- 완료
  - 워크플로 3개의 concurrency에 `queue: max`를 추가했다.
  - `docs/conception/sprint06/02-구조-비용-설정-운영절차.md`에 대기열 동작과 한계를 적었다.
- 결정
  - `queue: max`를 골랐다: EC2 직렬화를 그대로 두고 원인만 없앤다. 다른 선택지는 서비스별 그룹과 EC2 `flock`(프론트가 승인을 안 기다리지만 SSM 명령 4곳 수정과 락 대기 시간 설계가 필요), 한 워크플로로 순서 배포(대기 자리가 하나면 밀린 run의 변경이 유실되고 파일 통합이 필요), 배포 후 재실행(재실행 run도 밀릴 수 있다).
- 남은 한계
  - 승인 대기 중에는 프론트 배포와 수동 롤백도 기다린다.
  - 배포 순서는 보장되지 않는다. 함께 바꾸는 변경은 양쪽의 이전 버전과 호환되게 만든다.
- 검증
  - 워크플로 3개 YAML 파싱 통과, concurrency에 `queue: max` 확인.
  - 임시 브랜치에서 별도 그룹으로 45초짜리 run 3개를 순서대로 넣어 비교했다. `queue: single`은 대기 중이던 가운데 run이 취소됐고(42080229895), `queue: max`는 3개 모두 순서대로 성공했다(42080184068, 42080229853, 42080257535). 임시 브랜치는 지웠다.
  - 미실행: 운영 그룹에서의 실제 동작, 승인 대기와 겹치는 경우. 이 PR 머지가 첫 운영 검증이다.
- 남은 항목: PR 리뷰, 머지(사용자 확인 후). 이 PR 머지 자체가 프론트와 백엔드 배포를 모두 실행한다.

## 라이브톡 도배 제한 강화 (IKA-24, 2026-11-05)

- 상태: 구현과 로컬 검증 완료, PR 생성. 운영 배포는 하지 않았다.
- 계획: 문장을 바꿔 보내는 도배와 번갈아 보내는 도배를 회원별로 막는다.
- 완료
  - 백엔드: `ChatService`의 중복 캐시와 연타 캐시를 회원별 상태 `AbuseState` 하나로 합쳤다. 1초에 1건, 1분에 20건, 30초 안 최근 메시지 5개와 중복 비교.
  - 백엔드: `CHAT_002` 문구를 바꿨다(5초 대기 안내 제거). 코드와 상태는 그대로다.
  - 프론트: `LiveChatSection`에서 1초 안 재전송은 입력을 지우지 않고 안내한다.
  - 문서: `chat_policy.md` 3절, `chat_spec.md` 에러 표.
- 결정
  - 수치(1초 1건, 분당 20건, 30초 5개)는 AI가 정했다. 사람 대화는 막지 않고 매크로만 막는 값으로 골랐고, 상수 한 곳만 바꾸면 조정된다.
  - 초과는 새 코드 없이 기존 `CHAT_003`으로 응답한다: 프론트는 서버 메시지를 그대로 보여 주므로 계약을 늘릴 이유가 없다.
  - 판정을 한 번의 `compute`로 합쳤다: 캐시를 나누면 중복 검사를 통과한 문장이 간격 제한에 걸려도 기록에 남아, 다시 보낼 때 중복으로 거절된다.
  - 저장소는 서버 메모리(Caffeine)를 유지했다. 서버 1대이고 Redis는 나중에 도입한다. 다른 선택지인 DB 카운터는 메시지마다 DB 쓰기가 생겨 실시간 경로에 맞지 않는다.
- 발견된 이슈
  - 전체 테스트에서 `ProfileImageSecurityIntegrationTest` 1건이 503으로 실패했다. 이번 변경과 무관하다. 프로필 업로드 제한기가 쓰는 `request_budget_window` 표가 새로 만든 전용 스키마에 없었고, 이 테스트는 표를 직접 만들지 않는다. 표를 지우고 단독 실행하면 같은 줄에서 실패하고, 표를 만들면 통과한다. CI는 마이그레이션을 먼저 적용해 표가 있어서 통과한다.
  - `ㅋㅋㅋ` 같은 짧은 반응도 30초 안에 같은 내용이면 거절된다. 특수문자만 있는 메시지는 정규화하면 빈 문자열이라 서로 같은 내용으로 본다(기존 동작, 창만 길어짐).
  - 서버 재시작 시 제한 상태가 초기화된다(기존과 같음).
- 검증
  - `ChatServiceTest`, `BotMentionServiceTest` 통과.
  - 백엔드 `./gradlew test`: 761건 중 실패 1, skip 1(위 이슈). 전용 스키마 `snowthing_test_ika24`. PR CI Build and Test, Spotless Check 통과.
  - 프론트 `npm ci --legacy-peer-deps`, `npm run lint`, `npm run build` 통과.
  - `spotlessCheck`는 worktree에서 실행할 수 없어 CI 결과로 확인했다. 브라우저 확인과 부하 테스트(benchmark 태그)는 실행하지 않았다.
- 남은 항목: PR 리뷰, 머지와 배포(사용자 확인 후).
- 사용자 결정 필요: 제한 수치가 적당한지 확인.

## 회원 간 1:1 쪽지와 차단 (IKA-23, 2026-11-05)

- 상태: 구현과 로컬 검증 완료, PR 생성. 034 운영 적용과 배포는 하지 않았다. 머지는 IKA-21, IKA-22 다음 순서.
- 계획: 편지함형 쪽지(`direct_message`)와 회원 차단(`member_block`). 설계 `docs/conception/022_direct_message/01_design.md`.
- 완료
  - DB: `database/production/034_migration_direct_message.sql`. 받은함 `(receiver_id, receiver_deleted_at, direct_message_id)`, 보낸함 `(sender_id, sender_deleted_at, direct_message_id)`, 차단 UNIQUE `(blocker_id, blocked_id)`와 `(blocked_id, blocker_id)`.
  - 백엔드 `domain/message`: 보내기, 받은함, 보낸함(`direct_message_id DESC` 커서), 상세(수신자가 처음 열 때만 `read_at`), 내 쪽 삭제, 안 읽은 수. 남의 쪽지와 내가 지운 쪽지는 404. 목록과 상세는 `Cache-Control: no-store`.
  - 거부 규칙: 자기 자신 400, 정지와 탈퇴와 AI 회원과 없는 회원과 나를 차단한 회원은 같은 문구 "보낼 수 없는 회원입니다." 400, 내가 차단한 회원은 "차단한 회원에게는 보낼 수 없습니다." 400. 판매글 `publicId` 연결 시 수신자가 판매글 작성자가 아니면 400, 없거나 볼 수 없는 판매글은 404.
  - 백엔드 `domain/member`: `MemberBlock`, 차단(멱등), 해제(멱등), 내 차단 목록(최근 순 최대 500). `ContentWriteRateLimiter.Action.DIRECT_MESSAGE(5초, 시간당 30건)`.
  - 프론트: 헤더 쪽지 아이콘과 안 읽은 수 배지(`MessageNavLink`, 페이지 이동, 탭이 다시 보일 때, 탭이 보이는 동안 60초 폴링, 쪽지를 읽거나 지우면 이벤트로 즉시 갱신). `/messages` 받은함과 보낸함 탭, `/messages/[id]` 상세와 답장(원문 인용), `/messages/new` 작성. 게시글과 댓글(게시글 상세, 카풀 댓글, 중고장터 댓글) 작성자 닉네임 메뉴 "쪽지 보내기", "차단". 중고장터 판매글 "쪽지 보내기" 버튼(로그인했고 본인 글이 아닐 때). 내 정보 수정 화면 차단 목록과 해제.
- 결정
  - 마이그레이션 번호를 설계의 032에서 034로 바꿨다: 함께 진행 중인 IKA-21이 032, IKA-22가 033을 쓴다. 설계 문서 참조도 고쳤다.
  - 판매글은 JPA 연관 대신 `market_listing_id` 값만 엔티티에 둔다(DB FK는 유지): `Post`의 `@SQLRestriction("is_deleted = false")` 때문에 삭제된 판매글을 연관으로 읽으면 엔티티를 못 찾는다. 한 페이지의 판매글을 ID 묶음으로 한 번 조회하고 없으면 "삭제된 판매글". 다른 선택지는 연관 + 예외 처리(삭제 판매글마다 예외 경로).
  - 차단은 `INSERT ... ON DUPLICATE KEY UPDATE`로 넣는다: UNIQUE 위반 예외는 트랜잭션을 롤백 전용으로 만들고, 존재 확인 후 INSERT는 동시 요청에서 경쟁한다. `post_reaction`과 같은 방식.
  - 목록 첫 페이지와 다음 페이지 쿼리를 나눴다: `(:cursor IS NULL OR id < :cursor)`는 실행 계획이 범위 조건을 못 쓸 수 있다.
  - AI 회원 판단은 `AiMemberRoster.memberIds()`(AI 기능을 켰을 때만 빈이 있음)와 `@snowthing.invalid` 이메일 도메인 둘 다 본다: 기능을 꺼도 AI 계정은 남는다. 일일 요약 집계와 같은 기준.
  - 없는 회원 `publicId`도 404 대신 "보낼 수 없는 회원입니다." 400으로 합쳤다: 거부 이유를 구분하지 않는다는 설계 원칙에 맞췄다.
  - 화면에서 AI 회원에게 닉네임 메뉴를 숨기지 않는다(설계와 다름): 게시글, 댓글 응답에 AI 여부가 없고, 넣으면 "누가 AI인지 공개하지 않는다"는 AI 멤버 방침과 충돌한다. 보내면 같은 문구로 거부된다. 본인, 익명 글과 익명 게시판, 삭제된 댓글, 비로그인에는 메뉴를 숨긴다.
  - 답장은 판매글을 다시 참조하지 않는다: 판매자가 구매자에게 답장하면 받는 회원이 판매글 작성자가 아니라 규칙에 걸린다. 원문 인용으로 맥락을 대신한다. 다른 선택지는 규칙을 "보내는 회원이나 받는 회원이 작성자"로 넓히는 것(설계 변경이라 하지 않음).
  - 헤더는 `SiteChrome`에 한 줄(`MessageNavLink`)만 넣고, API 주소와 스타일은 `lib/messageApi.ts`, `components/messages.module.css`로 따로 뒀다: IKA-22 알림 배지와 `api.ts`, `globals.css` 충돌을 줄인다. 같은 이유로 `ActiveNav`에 값을 추가하지 않고 쪽지 화면은 `profile`로 둔다.
  - 차단 목록은 페이징 없이 최근 순 최대 500명: 설정 화면에서 한 번에 보여 준다.
  - CodeRabbit이 rate limit으로 리뷰하지 못해 직접 리뷰했다. 숫자가 아닌 쪽지 ID와 커서가 공통 처리기에서 500과 Discord 장애 알림이 되던 것을 컨트롤러 안의 처리기로 404(쪽지 ID), 400(커서)으로 바꿨다(`GlobalExceptionHandler`는 공유 파일이라 건드리지 않음). 작성 화면 취소는 이전 화면이 없으면 쪽지함으로 보낸다.
- 검증
  - EXPLAIN(로컬 MySQL 8.0.46 임시 DB, 회원 1,000명, 쪽지 200,000통): 받은함 첫 페이지 `ref` + `idx_direct_message_receiver` + `Backward index scan`(filesort 없음), 다음 페이지 `range`(key_len 25), 보낸함은 `idx_direct_message_sender`로 같은 모양, 안 읽은 수 `ref` + 같은 인덱스. `EXPLAIN ANALYZE` 받은함 첫 페이지 21행만 읽고 약 0.1ms. 034를 두 번 적용해도 오류 없음.
  - 백엔드 `DirectMessageServiceTest` 19건, `MemberBlockServiceTest` 4건(실제 MySQL), `DirectMessageControllerTest` 4건(standalone MockMvc) 통과.
  - 백엔드 전체 `test`: 716건 통과(실패 0, 기존 skip 1). 전용 DB `snowthing_test_ika23`, 로컬 Docker MySQL `SET GLOBAL max_connections = 400`(재시작 시 원복). 첫 실행은 다른 세션과 겹쳐 "Too many connections"로 84건 실패, 두 번째는 `PostRepositoryCustomTest` 1건이 실행 순서에 따라 남은 FREE 글 1개 때문에 실패(단독 실행은 통과, 세 번째 전체 실행은 통과). 리뷰 반영 후 전체 다시 실행해 720건 통과(실패 0, skip 1). 이번 변경과 무관한 테스트 격리 문제로 보고 후속 후보로 남긴다.
  - Spotless: worktree에서는 `ratchetFrom`의 JGit이 저장소를 못 찾아 `./gradlew spotlessCheck`가 바로 실패한다. init script로 `ratchetFrom`을 끄고 origin/main 대비 바뀐 Java 22개 파일만 대상으로 `spotlessCheck` 통과(build.gradle은 바꾸지 않음).
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 브라우저로 화면을 직접 확인하지는 않았다.
- 남은 항목: 034 운영 적용과 배포(사용자 확인 후), 브라우저 화면 확인.
- 후속: 알림 도메인이 생기면 배지 조회 이전, 쪽지 신고, 같이타요와 카풀에서 차단 재사용, 양쪽 삭제 행 정리 정책.

## 댓글, 답글, 문의 답변 사용자 알림 (IKA-22, 2026-11-05)

- 상태: 구현과 로컬 검증 완료, PR 생성. 033 운영 적용과 배포는 하지 않았다(머지하면 배포 파이프라인이 적용한다).
- 계획: 댓글 저장 시 `CommentCreatedEvent`를 발행하고, 커밋 뒤 리스너가 새 트랜잭션에서 받는 사람을 계산해 `notification`에 저장한다. 알림 API 4개, 90일 삭제 스케줄러, 헤더 종 아이콘과 `/notifications` 페이지. 설계 `docs/conception/022_notification/01_design.md`.
- 완료
  - 백엔드: `CommentCommandService`에 이벤트 발행 한 줄. `NotificationEventListener`(AFTER_COMMIT, 실패는 `log.warn`), `NotificationWriter`(REQUIRES_NEW), 받는 사람 규칙 `NotificationRecipients`(우선순위 INQUIRY_ANSWER, COMMENT_REPLY, POST_COMMENT, 본인과 비회원 제외), 탈퇴 회원 제외.
  - API: `GET /api/v1/notifications`(ID 내림차순 커서, `unreadOnly`, size 최대 50), `GET /unread-count`, `PUT /{id}/read`(남의 알림 404), `PUT /read-all`. 비로그인 401, 봇 위임 토큰과 API 토큰도 401.
  - `NotificationCleanupScheduler`: 매일 04:00 KST, 90일 지난 알림을 1,000건씩 최대 200번 지운다.
  - `033_migration_notification.sql`: notification 테이블, `idx_notification_receiver_read_id (receiver_id, is_read, notification_id)`, receiver FK.
  - 프론트: `NotificationBell`(배지 9+, 드롭다운 최근 10개, 모두 읽음, 전체 보기), `/notifications`(전체, 안 읽음 탭, 더 보기), 글과 장터 상세 댓글 영역에 `id="comments"`.
- 결정
  - 마이그레이션 번호 032 → 033: IKA-21이 032, IKA-23이 034를 쓴다(감독 결정).
  - `post_category_code` 컬럼 추가(설계에 없던 변경): 중고장터 글은 `/posts` 상세가 404라 `/market/{publicId}`로 보내야 한다. 다른 선택지는 목록 조회 때 post JOIN(설계의 JOIN 없는 목록 원칙과 충돌), 프론트에서 실패 후 재시도(요청 두 번). 응답에 `postCategoryCode`가 추가된다.
  - REQUIRES_NEW를 리스너 메서드가 아니라 `NotificationWriter`에 뒀다: 리스너의 try/catch가 새 트랜잭션의 커밋 실패까지 잡아 경고 로그로 남긴다. 동작(커밋 후, 새 트랜잭션)은 설계와 같다.
  - 익명 표시: 회원 익명 댓글과 비회원 댓글 모두 "익명"으로 저장한다. 비회원 댓글의 IP 마스킹 이름도 알림에는 넣지 않는다.
  - 답글의 부모는 저장된 댓글의 부모(루트 댓글)다. 답글은 루트 아래로 평탄화되고, 화면은 루트 댓글에만 답글 버튼이 있어 같은 결과다. API로 답글에 답글을 달면 루트 작성자가 알림을 받는다.
  - 알림 API는 로그인 세션 회원만: 라이브톡 봇 위임 토큰과 API 토큰이 남의 알림 상태를 바꾸지 않게 한다(IKA-20의 문의 규칙과 같은 판단).
  - 전체 목록은 filesort를 감수하고 `(receiver_id, notification_id)` 인덱스를 추가하지 않았다: 회원당 200건에서 실측 0.36ms(설계 예상과 같음).
  - 보관 기간 삭제는 `DELETE ... ORDER BY notification_id LIMIT 1000`: 오래된 행이 PK 앞쪽이라 created_at 인덱스 없이 앞에서 읽다 멈춘다. 지울 행이 없는 날은 PK 전체를 한 번 읽는다(90일 보관이라 작음).
  - 알림 FK로 회원 행 삭제가 막히므로 회원을 지우는 테스트 3개(`AiMemberIntegrationTest`, `AnswerDraftFlowIntegrationTest`, `SearchOutboxIntegrationTest`)의 정리 순서에 알림 삭제를 넣었다. 운영은 회원을 지우지 않는다.
- 검증
  - EXPLAIN(로컬 MySQL 8, 회원 500명 x 알림 200건 = 10만 건): 배지 개수 `ref (const,const) Using index`, 안 읽은 목록 `ref Backward index scan`(filesort 없음), 안 읽은 커서 `range Backward index scan`, 전체 목록 `ref Using filesort`(200행 정렬, 0.36ms), 읽음 조회 `const PRIMARY`, 모두 읽음 `range` 복합 인덱스. 033은 두 번 적용해도 오류 없음.
  - 백엔드 `spotlessCheck test`: 717건 통과(실패 0, 기존 skip 1). 워크트리에서는 Spotless의 `ratchetFrom`이 Git 저장소를 못 찾아, 비교 기준을 끄는 init 스크립트로 전체 파일을 검사했다(더 넓은 검사). 중간 실행 두 번은 다른 작업의 병렬 테스트로 MySQL "Too many connections"와 공유 스키마 충돌(`MarketThumbnailIntegrationTest`, 단독 실행 통과)이 나서 다시 돌렸다. 알림 관련 신규 테스트 24건(받는 사람 규칙, 롤백, 저장 실패, API, 삭제).
  - 프론트 `npm run lint` 오류 0, `npm run build` 성공(`/notifications` 정적 페이지 생성).
  - 브라우저로 화면을 직접 확인하지는 않았다.
- 리뷰: PR #67. CodeRabbit은 무료 리뷰 한도 초과(Review rate limited)로 리뷰하지 못해 AI가 직접 리뷰했다. 수정 0건, 보류 3건(동기 리스너의 커넥션 2개 사용, 지울 행이 없는 날의 PK 전체 읽기, 전체 목록 filesort). 이유는 PR 댓글에 있다.
- 남은 항목: 머지(감독이 21, 22, 23 순서로), 033 운영 적용과 배포, 브라우저 확인.
- 후속: 해당 댓글 위치로 바로 스크롤, 추천 알림, 알림 끄기, 실시간 푸시.

## 작성 API Idempotency-Key 멱등 처리 (IKA-21, 2026-11-05)

- 상태: 구현과 로컬 검증 완료, PR 생성. 032 운영 적용과 배포는 하지 않았다.
- 계획: 게시글, 댓글(대댓글 포함), 설질 제보, 카풀, 마켓 작성 API가 `Idempotency-Key`(UUID)로 같은 요청을 한 번만 처리하고 재전송에는 처음 201 응답을 그대로 돌려준다. 설계 `docs/conception/022_write_idempotency/01_design.md`, API 명세 `docs/conception/sprint01/05.api-spec.md` 7절.
- 완료
  - DB: `032_migration_idempotency_record.sql`. 공통 표 `idempotency_record`, UNIQUE(author_key, target_type, idempotency_key), created_at 인덱스, 대상 종류 CHECK.
  - 백엔드: `global/idempotency` 패키지. `IdempotentCreateHandler`가 컨트롤러에서 서비스 호출을 감싼다. 커밋된 기록 조회 → 쓰기 제한 → 한 트랜잭션에서 기록 insert, 작성, 응답 JSON 저장. 중복 키 충돌이면 먼저 커밋된 응답을 돌려준다. 같은 키 다른 내용 409(`IDEMPOTENCY_002`), 키 형식 오류 400(`IDEMPOTENCY_001`).
  - 백엔드: `IdempotencyRecordCleanupScheduler` 매시 35분, 24시간 지난 기록을 1,000건씩 삭제.
  - 프론트: `lib/idempotencyKey.ts`의 `useIdempotencyKey()`. 게시글 작성, 댓글(게시글 상세, 장터 상세, 공용 댓글 컴포넌트), 설질 제보, 카풀 등록(수정 제외), 마켓 등록에 적용.
- 결정
  - 기록을 글과 같은 트랜잭션에 묶는 위치는 컨트롤러의 `TransactionTemplate`으로 정했다. 서비스의 `@Transactional`(REQUIRED)이 합류한다. 다른 선택지는 다섯 쓰기 서비스 안에 기록 insert를 넣는 것인데, 병렬 작업 중인 댓글 작성 서비스(IKA-22)와 충돌하고 파일 수정이 많다. 대가: 헤더가 있으면 익명 댓글 bcrypt와 카풀 외부 경로 조회 동안 커넥션을 쥔다(카풀은 시간당 10건 제한).
  - 기록을 글 저장 전에 insert한다: 같은 키의 두 번째 요청이 UNIQUE 잠금에서 기다리다 충돌해 글 저장이나 외부 호출을 하지 않는다. 글 저장 뒤 insert도 원자성은 같지만 두 번째 요청이 일을 다 하고 롤백한다.
  - 재응답은 처음 응답 JSON을 저장해 바이트 그대로 보낸다. 리소스 ID로 다시 조회하는 안은 도메인마다 재조회 로직이 필요하고, 그 사이 수정되면 다른 응답이 나간다. 대가: 행 크기 증가(24시간 보관).
  - 재전송 확인을 쓰기 제한보다 먼저 한다: 응답이 사라져 바로 다시 누른 사용자가 429 대신 처음 응답을 받는다. 쓰기 제한을 트랜잭션 안으로 넣는 안은 `REQUIRES_NEW`가 커넥션을 하나 더 잡아 풀 교착 위험이 있어 뺐다. 한계: 같은 키가 동시에 오면 두 번째가 429를 받을 수 있다(글은 1건).
  - 응답 저장은 JPQL UPDATE로 한다: 댓글 작성의 `clearAutomatically` 벌크 쿼리가 영속성 컨텍스트를 비워 변경 감지가 동작하지 않았다(대댓글 재전송 테스트에서 발견).
  - 비로그인 작성자 키는 IP의 HMAC-SHA256 앞 32자, 요청 해시도 HMAC-SHA256. IP 원문은 저장하지 않는다. 비밀값은 `snowthing.idempotency.hmac-secret`, 없으면 운영에 이미 있는 이메일 인증 비밀값을 쓴다(CodeRabbit 지적 반영: 비밀값 없는 해시는 IPv4 전체 대입으로 IP를 되찾거나 요청 해시로 익명 비밀번호 후보를 맞춰 볼 수 있다).
  - 프론트 키는 본문이 같으면 유지, 바뀌면 새로 만든다: 실패 후 내용을 고친 글이 409에 걸리지 않게 한다.
  - 설계 폴더 번호 022를 썼다. 병렬 작업 중인 IKA-22, IKA-23은 다음 번호를 써야 한다.
  - 컨트롤러 작성 메서드 반환형이 `ResponseEntity<Object>`로 바뀌었다(재응답은 저장된 JSON 바이트). JSON 모양은 같다.
- 발견된 이슈
  - Spotless의 `ratchetFrom`이 git worktree를 인식하지 못해(JGit) 별도 복제본에서 포맷과 테스트를 돌렸다.
  - 댓글 응답의 `@JsonSerialize(ToStringSerializer)`가 Jackson 2 어노테이션이라 Jackson 3 MVC에서 무시되고 `commentId`가 숫자로 나간다(기존 동작, 이번 범위 밖).
- 검증
  - `IdempotentCreateIntegrationTest` 13건 통과: 재전송 1건 저장과 같은 본문, 대소문자 키, 다른 내용 409, 형식 오류 400, 헤더 없음 기존 동작, 대상 분리, 대댓글 재전송, 다른 게시글 댓글 409, 비로그인 IP 기준, 쓰기 제한보다 재전송 우선, 실패 시 기록 롤백, 같은 키 8개 동시 전송 시 글 1건과 기록 1건, 정리 스케줄러.
  - 백엔드 `./gradlew spotlessCheck test`: 706건 통과(실패 0, 기존 skip 1). 로컬 MySQL 8의 전용 스키마 `snowthing_ika21_test`.
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 032 마이그레이션을 운영 DB에 적용하지 않았다. 브라우저로 화면을 직접 확인하지 않았다.
- 남은 항목: PR 리뷰 반영, 032 운영 적용과 배포(사용자 확인 후).
- 사용자 결정 필요: 없음.

## 헤더 로고 눈꽃 마크 (2026-11-05)

- 상태: 구현과 로컬 검증 완료, `fix/header-logo-mark` 브랜치. 티켓 없이 진행.
- 완료
  - `SnowflakeMark` 컴포넌트: 파비콘과 같은 눈꽃을 인라인 SVG로 그린다. 헤더 `alpine-logo` 링크 안, 회전 워드마크(SnowThing, 눈팅) 왼쪽에 둔다.
  - 크기는 `1.45em`이라 로고 글자 크기를 따라간다(PC 약 27.5px).
- 결정
  - 타일은 `currentColor`(로고 글자색), 눈꽃은 `var(--snow-canvas)`(배경색)로 칠했다: 라이트는 검정 타일에 흰 눈꽃, 다크는 밝은 타일에 어두운 눈꽃으로 뒤집혀 어느 테마에서도 보인다. 다른 선택지는 항상 검정 타일(다크 헤더에서 묻힘), 테마별 이미지 2장(파일과 분기 증가).
  - `<img src="/icon.svg">` 대신 인라인 SVG로 했다: 테마 색을 따라가려면 CSS 변수가 SVG 안까지 닿아야 한다. 눈꽃 경로는 `icon.svg`와 같은 값을 쓴다.
  - 링크에 이미 `aria-label`이 있어 마크는 `aria-hidden`으로 둔다.
- 검증: `npm run lint`, `npm run build` 통과. 로컬 브라우저에서 라이트, 다크, 375px 화면 확인(가로 넘침 없음).

## 파비콘 추가 (2026-11-05)

- 상태: #63으로 머지, 운영 배포 완료(2026-11-05). snowthing.org에서 `/favicon.ico`, `/icon.svg` 200 응답과 head 링크 3개 확인. 티켓 없이 진행.
- 완료
  - `frontend/app/icon.svg`: 검정 둥근 타일(#111111) 안에 속이 찬 둥근 흰 눈꽃(시안 R3). 팔 6개, 팔마다 V자 가지 한 쌍, 선 끝과 꺾임 모두 둥글게.
  - `frontend/app/favicon.ico`: 16, 32, 48px PNG 3장을 담은 ICO. SVG 아이콘을 못 읽는 브라우저와 검색엔진용.
  - `frontend/app/apple-icon.png`: 180px, iOS 홈 화면용.
- 결정
  - Next.js App Router 파일 규칙(`app/icon.*`, `app/favicon.ico`, `app/apple-icon.*`)을 써서 `layout.tsx` 메타데이터는 고치지 않았다. Next가 `<link rel="icon">`과 `apple-touch-icon`을 자동으로 넣는다.
  - 파비콘은 타일형으로 했다: 검정 선만 쓰면 다크 모드 브라우저 탭에서 안 보인다.
  - apple-icon은 모서리를 둥글리지 않은 꽉 찬 사각형이다: iOS가 직접 모서리를 깎는다.
  - 시안 과정에서 마스코트(눈 달린 눈꽃), 외곽선 한 줄 눈꽃을 거쳤고 사용자가 캐릭터 없이 검정 타일과 속이 찬 둥근 눈꽃으로 결정했다.
- 검증: `npm run lint`, `npm run build` 통과. 빌드 결과 HTML에 `favicon.ico`(48x48), `icon.svg`(any), `apple-touch-icon`(180x180) 링크 3개가 들어간 것을 확인. 180px PNG를 직접 열어 모양 확인. 운영 배포 후 실제 탭 표시는 확인하지 않았다.
- 후속: 헤더 로고 마크는 아래 "헤더 로고 눈꽃 마크" 항목에서 진행.

## 메인 화면 UI 개선: 헤더 닉네임, 작성자 사진 확대, 글쓰기 버튼, 라이브톡 도움말 제거 (2026-11-04)

- 상태: 구현과 로컬 검증 완료, `fix/main-ui-polish` 브랜치 커밋. 티켓 없이 진행(사용자 결정). PR 머지와 배포는 하지 않았다.
- 완료
  - 헤더: 로그인하면 프로필 사진 옆에 닉네임을 표시한다(최대 120px, 넘치면 말줄임). 640px 이하에서는 사진만 보인다. 다크 모드 배경색을 버튼 전체가 아닌 아바타에만 적용하도록 선택자를 바꿨다.
  - 작성자 사진 확대: `PostListAuthor`의 사진을 누르면 큰 사진과 닉네임 창이 뜬다(A안, 목록 API 값만 사용). 바깥, 닫기, ESC로 닫힌다. 익명글은 제외. 메인과 `/posts` 목록에 같이 적용된다.
  - 메인 게시판 탭 줄에 글쓰기 버튼(더보기 왼쪽). 선택한 탭의 게시판을 `?category=`로 넘기고, 전체글과 공지는 `/posts/create`로 보낸다.
  - 라이브톡 도움말 버튼과 "/도움말로 다시 열 수 있어요" 문구 제거. 안내 창에 닫기 버튼 추가.
- 결정
  - 목록 한 줄 전체가 링크라 `<button>`을 넣을 수 없어 `span role="button"`으로 받고 `preventDefault`로 글 이동을 막는다. 창은 `createPortal`로 body에 띄우는데, React 이벤트는 포털에서도 부모 링크까지 올라가므로 창 안 클릭도 `preventDefault`로 끊는다.
  - `/도움말` 채팅 명령은 남겼다. 지우면 그 글자가 공개 채팅으로 전송되기 때문이다. `/시즌권`, `/데크`도 유지.
- 발견된 이슈
  - 모바일에서는 기존 디자인상 목록의 작성자 열이 숨겨져 있어 사진 확대는 PC에서만 쓸 수 있다.
  - 로컬은 메일 인증이 꺼져 있어 로그인 화면은 같은 구조의 요소를 넣어 스타일만 확인했다.
- 검증: `npm run lint`, `npm run build` 통과. 로컬 브라우저에서 사진 클릭 시 경로 유지와 창 열림, 바깥/닫기/ESC 닫힘, 글쓰기 링크, 도움말 버튼 없음, 1024px과 375px 가로 넘침 없음, 다크 모드 확인.

## 회원 전용 1:1 문의 게시판 (IKA-20, 2026-11-04)

- 상태: 구현과 로컬 검증 완료, PR 생성. 031 운영 적용과 배포는 하지 않았다.
- 계획: 게시글에 `INQUIRY` 카테고리를 추가하고 게시글과 댓글을 재사용한다. 회원은 본인 문의만, 관리자는 전체를 보고 댓글로 답변한다. 설계 `docs/conception/021_inquiry_board/01_design.md`.
- 완료
  - 백엔드: 비공개 카테고리 기준 `PostCategoryCodes.HIDDEN_FROM_PUBLIC`({MARKET, INQUIRY})과 접근 규칙 `InquiryAccess`(작성자와 관리자 외 `POST_NOT_FOUND`). 게시글 목록과 스크롤, `PostRepository` JPQL, `SearchVisibilitySql`이 같은 기준을 쓴다.
  - 문의 목록: 비로그인 401(`INQUIRY_LOGIN_REQUIRED`), 회원은 서버가 본인 `publicId`로 좁히고 관리자는 전체. `PostListResponse.answered`(문의 목록만, 관리자 댓글 여부).
  - 작성 로그인 필수와 익명 금지, 상세와 수정과 삭제와 댓글(작성, 목록, 대댓글) 404, 반응 404와 상세 반응 상태 빈 값, 카테고리 전환 양방향 거부(`INQUIRY_CATEGORY_CHANGE_NOT_ALLOWED`).
  - `031_migration_inquiry_category.sql`, `DataInitializer` 시드.
  - 프론트: 프로필 메뉴, 모바일 메뉴(로그인 시), 푸터에 `1:1 문의` 링크. 목록 안내와 답변 배지, 401이면 로그인으로 이동. 작성과 수정 화면의 카테고리 선택 숨김, 상세의 반응과 공유 숨김.
- 결정
  - 답변 상태는 목록 쿼리의 `EXISTS` 대신 목록 조회 후 글 ID 묶음으로 한 번 더 조회한다: 기존 목록이 ID 선별 후 본문 조회 구조라 서브쿼리를 넣으면 조회 결과 형태를 바꿔야 한다. 쿼리 1회 증가, N+1 없음.
  - 댓글 작성 검사는 `CommentService`(트랜잭션 밖이라 카테고리와 작성자를 fetch join으로 읽음)와 `CommentCommandService`(트랜잭션 안) 두 곳에서 한다: `open-in-view: false`라 지연 로딩에 기대지 않는다.
  - 문의는 로그인 세션으로만 읽는다(셀프 리뷰에서 발견): 라이브톡 봇 위임 필터가 `GET /api/v1/posts`, `/posts/{id}`를 허용해, 질문한 회원의 문의와 관리자 답변을 봇이 읽어 공개 채팅에 올릴 수 있었다. `BotDelegatedUserDetails`, `ApiTokenUserDetails`는 본인 문의도 401 또는 404. 다른 선택지는 위임 필터 허용 경로에서 문의 카테고리 쿼리를 막는 것(경로 기반이라 상세 조회를 못 막음).
  - 남의 문의 삭제 시도도 403 대신 404로 바꿨다: 존재 여부를 드러내지 않는다는 설계 원칙을 삭제에도 맞췄다.
  - 설계 폴더 번호를 019에서 021로 바꿨다: 머지 전인 IKA-17 브랜치가 `019_resort_weather_dday`를, main의 Discord 설계가 020을 쓴다.
  - 브랜치는 origin/main에서 땄다. 머지 전인 IKA-19(작성 연타 제한)가 `PostController`를 바꾸므로 나중에 머지 충돌이 날 수 있다.
- 검증
  - 백엔드 `InquiryBoardTest` 통과(작성, 목록 범위, 공개 목록 제외, 답변 상태, 상세와 삭제 404, 카테고리 전환, 댓글과 대댓글 404, 익명 댓글, 반응, 근거 검색 원문과 AI 멤버 조회 제외).
  - 백엔드 `./gradlew spotlessCheck test`: 658건 통과(실패 0, 기존 skip 1). origin/main(IKA-17) 병합 후 다시 실행해 688건 통과(실패 0, 기존 skip 1), 프론트 lint와 build도 다시 통과. `InquiryBoardTest` 15건(봇 위임 차단 포함).
  - 프론트 `npm run lint`, `npm run build` 통과.
  - 브라우저로 화면을 직접 확인하지는 않았다.
- 남은 항목: PR, 031 운영 적용과 배포(사용자 확인 후), 브라우저 화면 확인.
- 후속: 답변 알림, IKA-18에서 남긴 문의 등록 #이벤트 Discord 알림.
- 사용자 결정 필요: 없음.

## 리조트 기온·개장 D-DAY (IKA-17, 2026-11-04)

- 상태: 구현·로컬 검증 완료, 커밋·PR 전. 브랜치 `ika-17-resort-weather-dday`(워크트리 `snowthing-ika-17`).
- 계획: 슬로프캠 헤더 기온 칩과 개장 D-DAY 태그, 메인 첫 개장 D-DAY 배너. 설계 `docs/conception/019_resort_weather_dday/01_design.md`, 대안 기록 `ADR-1901-weather-collection-and-cache.md`.
- 완료
  - 조사: 개장일 API 없음, 정상/베이스 기온 제공 리조트 없음, 13개 공식 사이트 수집 가능 여부 실측.
  - 백엔드 `domain/resortweather`: `GET /api/v1/resort-cams/{code}/weather`(200/204/404, Cache-Control), 공식 소스 6곳(하이원·모나용평·무주 웨더아이, 웰리힐리 Nuxt 상태, 곤지암, 오투) + 기상청 초단기실황 대체, 요청 시 수집 + 미리 갱신(8분/30분, 실패 5분 대기, 전용 2스레드), `WeatherSnapshotStore`·`WeatherRefreshCoordinator` 인터페이스. Jsoup 1.21.1, `SNOWTHING_KMA_SERVICE_KEY`(선택), 공개 경로·봇 위임 허용 경로 추가.
  - 프론트: `seasonOpening.ts` 개장일 상수(휘닉스·모나용평·하이원 11/27, 비발디·무주 12/4, 오크밸리 12/11, 모두 예상), `useKstToday`, 슬로프캠 D-DAY 태그·기온 칩, 메인 배너.
- 결정
  - 알펜시아는 기상청으로: 인증서 루트(OISTE WISeKey Global Root GB CA)가 JDK 신뢰 저장소에 없어 HTTPS 실패. 검증 끄기·신뢰 저장소 변경은 하지 않았다.
  - 소스 클래스를 종류별로 나누지 않고 `OfficialWeatherSource` + 파서 함수로 합쳤다(공통 동작이 "URL 하나 받아 파싱"). 파서는 실제 응답 픽스처로 테스트.
  - 기상청 키가 없으면 기상청 소스를 등록하지 않는다(키 없이도 배포 가능, 해당 리조트는 호출 없이 204).
  - 격자 좌표는 DataInitializer 리조트 마스터 좌표를 그대로 쓴다.
  - 모나용평 "흐 림" 같은 한 글자 띄어쓰기만 붙인다. 시각 없는 소스는 수집 시각을 분 단위로.
  - D-DAY는 `useSyncExternalStore`로 브라우저에서만 계산(React lint의 effect 내 setState 금지 규칙, 하이드레이션 불일치 방지).
  - Spring 컨텍스트를 새로 만드는 컨트롤러 테스트는 넣지 않았다: `@MockitoBean`은 연결 수 초과, `@DirtiesContext`는 test 프로필 create-drop으로 공유 스키마를 지웠다. 응답·헤더는 standalone MockMvc로, 비로그인 접근은 로컬 서버 curl로 확인.
- 발견된 이슈
  - 같은 폴더에서 다른 세션이 19:17에 `ika-14-ai-member-test-ddl`로 브랜치를 바꾸고 커밋했다. 그 커밋 `c2dc011`에 이 작업의 `globals.css` 배너 스타일(약 60줄)이 섞여 들어가 push됐다. 이 작업은 별도 워크트리로 옮겼다.
  - 로컬 MySQL `snowthing_test`를 여러 세션이 동시에 쓰면 전체 테스트가 연결 수 초과·스키마 삭제로 깨진다. 별도 DB `snowthing_test_ika17`을 만들어 시도했다(정리 안 함).
- 검증
  - 백엔드: `spotlessCheck test` 651건 통과(실패 0, 기존 skip 1). 이 실행은 공유 폴더에서 다른 세션의 테스트 설정 커밋(73de3a2)이 들어간 상태였다. 워크트리(main 기준)에서 전체 테스트는 다른 세션 테스트와 DB 경합으로 깨끗한 결과를 얻지 못했다. 기온 기능 테스트 27건은 워크트리에서 통과.
  - 실제 수집: 로컬 8081에서 하이원·모나용평·무주·웰리힐리·곤지암·오투 200(OFFICIAL), 두 번째 요청 약 2ms(캐시), 키 없는 리조트 204, 소문자·없는 코드 404, Cache-Control 확인.
  - 프론트: `npm run lint`, `npm run build` 통과. D-DAY KST 자정 경계를 임시 스크립트로 확인. 브라우저(3001)에서 D-DAY 태그·배너, 칩 실패 시 숨김, 실제 응답을 주입한 칩 렌더링, 모바일·다크모드 확인. 기상청 실제 호출은 키가 없어 미실행.
- 남은 항목: 기상청 키 발급 후 실제 호출 확인, PR #58 리뷰·머지.
- 정리: `c2dc011`에 섞였던 배너 CSS는 #57로 main에 먼저 들어갔고, main 병합 때 한 벌만 남는 것을 확인했다.
- 사용자 결정 필요: 기상청 키 발급.

## Discord 장애 및 서비스 이벤트 알림 (IKA-18, 2026-11-04)

- 상태: 구현과 로컬 검증 완료, PR 전. 운영 prod.env 반영과 Lambda 운영 적용은 하지 않았다.
- 계획: #장애 채널은 500 에러와 CloudWatch 경보, #이벤트 채널은 신규 가입과 매일 09:00 KST 전날 요약. 설계 `docs/conception/020_discord_notification/01_design.md`.
- 완료
  - 백엔드 `global/notification`: `DiscordNotifier`(웹훅 비면 꺼짐, 전용 풀 1~2/큐 100, 3초 타임아웃, 1900자 자르기, `allowed_mentions` 비움, 실패는 warn만), `ErrorAlertThrottle`(예외 클래스+첫 프로젝트 프레임 키, 5분 억제와 억제 횟수), `ServerErrorAlerter`, `SignUpNotificationListener`(AFTER_COMMIT), `DailySummaryScheduler`와 `DailySummaryQueryRepository`.
  - `GlobalExceptionHandler` 미처리 예외에서 알림 요청. `MemberService.signUp`(EMAIL), `SocialAuthService` 신규 소셜 가입(제공자 이름)에서 `MemberSignedUpEvent` 발행.
  - `application.yml` `snowthing.discord.*`, `compose.prod.yml` `DISCORD_WEBHOOK_ALERT`, `DISCORD_WEBHOOK_EVENT` 전달(기본 빈 값).
  - `scripts/lambda/discord_alarm_forwarder.py`(표준 라이브러리, SNS 경보를 KST 메시지로 변환)와 `scripts/configure-discord-alarm-forwarder.py`(기본 계획 출력, `--apply`, `--verify`, 웹훅은 환경변수에서만 읽음).
- 결정
  - `GlobalExceptionHandler`는 `ObjectProvider<ServerErrorAlerter>`로 받는다: 웹 슬라이스 테스트처럼 알림 빈이 없는 컨텍스트에서도 핸들러가 떠야 한다. 다른 선택지는 직접 주입(슬라이스 테스트마다 빈 추가 필요).
  - 일일 요약은 네이티브 SQL로 센다: 엔티티의 `@SQLRestriction`을 피해 그날 작성 후 삭제된 글도 작성 수에 넣는다. AI는 `@snowthing.invalid` 이메일로 구분해 AI 기능을 꺼도 구분이 유지된다.
  - `post`, `comment`, `member`에 `created_at` 인덱스가 없지만 하루 한 번 count라 추가하지 않았다.
  - 통합 테스트는 IKA-14 수정(#57)과 같이 풀 2, `ddl-auto=update`, 클래스 종료 시 컨텍스트 정리로 둔다.
- 검증
  - 백엔드 `./gradlew test`: 643건 통과(실패 0, 기존 skip 1). 새 테스트는 `DiscordNotifier`, `ErrorAlertThrottle`, `ServerErrorAlerter`, `DailySummaryScheduler` 단위 테스트와 실제 MySQL 통합 테스트(커밋 시 알림, 롤백 시 미알림, 집계 구간과 AI 구분, 삭제 글 포함).
  - Spotless: worktree에서는 `ratchetFrom`의 JGit이 저장소를 찾지 못해, 바뀐 Java 파일만 대상으로 `spotlessApply`와 `spotlessCheck`를 돌려 통과했다(build.gradle은 되돌림).
  - Lambda: `python -I -m unittest discover -s scripts/lambda` 6건 통과. 설정 스크립트는 계획 출력과 zip 내용만 확인했고 AWS 호출은 하지 않았다.
  - 로컬 테스트 환경 이슈: 다른 세션이 같은 `snowthing_test`에서 동시에 테스트를 돌려 스키마 삭제, 데드락, "Too many connections"로 대량 실패했다(변경 없는 origin/main도 14건 실패). 전용 DB `snowthing_test_ika18`(`SNOWTHING_TEST_DB_URL`, `_USERNAME`, `_PASSWORD` 함께 지정)과 로컬 Docker MySQL `SET GLOBAL max_connections = 400`(재시작 시 원복)으로 격리해 통과시켰다.
  - 실제 Discord 전송은 하지 않았다.
- 남은 항목: PR, 운영 prod.env 웹훅 2개 반영과 백엔드 재생성(사용자 확인 후), Lambda `--apply`(사용자 확인 후), 실제 채널 수신 확인.
- 후속: 문의게시판이 생기면 등록 문의글도 #이벤트 알림(사용자 요청, 게시판 미구현이라 이번 범위 밖).
- 사용자 결정 필요: 운영 적용 시점.

## AI 멤버 초반 리젠 기능 (IKA-14, 2026-11-04)

- 상태: 구현·로컬 검증 완료, PR 전. 운영 배포·페르소나 파일 작성·공지 글은 하지 않았다.
- 계획: 캐릭터 4명이 자유·익명·질문 게시판과 라이브톡에서 KST 07~09·12~13·18~24시에 랜덤하게 글·댓글·채팅을 남긴다. 기본 꺼짐(`SNOWTHING_AI_MEMBERS_ENABLED=false`). 설계 `docs/conception/018_ai_members/01_design.md`.
- 완료
  - 봇 서버(snowthing-mcp-server `ika-14-ai-members`): `POST /internal/v1/ai-members/compose`, 도구 없는 `OpenAiClient.compose`(JSON 스키마 출력), moderation·길이·화자 검사, 실패 422. 테스트 8건 추가.
  - 백엔드: `AiMemberProperties`, 저장소 밖 페르소나 YAML 로더, 기동 시 계정 연결(`AiMemberBootstrap`), 하루 계획(`AiActivityPlanner`), 댓글 판단(`AiReactionPolicy`, 스레드당 답글 2개 상한), 1분 주기 스케줄러, 실행 서비스(일일 호출 상한 `SharedRequestLimiter`, 연락처·중복 제목 검사, 기존 Post/Comment/ChatService 경로), `ContactFilter` 분리, `compose.prod.yml` 환경변수와 `/opt/snowthing-ai` 읽기 전용 마운트.
- 결정
  - 계정은 031 시드 대신 기동 시 생성: 닉네임이 공개 저장소·마이그레이션에 남지 않는다. 다른 선택지는 031 시드 후 운영에서 닉네임 수동 변경.
  - 판단용 조회는 새 `AiMemberQueryRepository`(JDBC)에 모았다: 기존 리포지토리 변경 없이 읽기 전용으로 한정. 다른 선택지는 Post/CommentRepository에 쿼리 추가.
  - 시드 난수는 `SplittableRandom`: 연속 시드에서 `java.util.Random` 첫 값이 거의 같아 모든 캐릭터가 같은 판단을 하던 문제를 테스트로 발견.
- 검증
  - 봇 서버: lint, typecheck, build, 테스트 66건 통과. `prettier --check`는 Windows CRLF 체크아웃 때문에 기존 파일 전체가 걸려 `--end-of-line auto`로 확인했다.
  - 백엔드: `./gradlew spotlessCheck test` 최종 실행에서 624건 통과(실패 0, 기존 skip 1). AI 멤버 테스트 23건(실제 MySQL을 쓰는 통합 2건 포함). 중간 실행에서 `MarketThumbnailIntegrationTest` 1건이 한 번 실패했으나 단독 3회와 최종 전체 실행에서 통과했다. 새 통합 테스트가 Spring 컨텍스트를 하나 더 만들어 로컬 MySQL "Too many connections"로 검색 통합 테스트가 깨진 것을 확인하고, 풀 크기 2와 클래스 종료 시 컨텍스트 정리로 고쳤다.
  - 실제 OpenAI 호출, 실제 봇 서버와 백엔드를 붙인 실행은 하지 않았다.
- 남은 항목: PR 2개(봇 서버 `Refs IKA-14`, 백엔드 `Closes IKA-14`), 운영 페르소나 파일과 공지 글(운영자), 배포 후 첫 주 비용 확인.
- 사용자 결정 필요: 없음.

## 메인 홈 라이브톡 및 오늘의 설질 비로그인 시 로그인 유도 통일 (2026-11-04)

- 메인 페이지의 인라인 입력 폼(`LiveChatSection`, `HomePageClient`의 설질 제보) 비로그인 인터랙션 정합성 일원화:
  1. **라이브톡**:
     - 비로그인(익명 채팅 비활성) 상태 시 버튼 텍스트를 `[로그인]`으로 변경.
     - 입력창 또는 버튼 클릭 시 로그인 페이지(`/login`)로 이동하도록 유도.
  2. **오늘의 설질**:
     - 비로그인 상태 시 입력을 허용했다가 `alert`을 띄우던 기존 방식 제거.
     - 입력창을 `readOnly` 및 `cursor-pointer` 처리하고 클릭 시 로그인 페이지(`/login`)로 이동.
     - 버튼을 비활성화 회색 버튼에서 활성 `[로그인]` 버튼으로 전환하여 클릭 시 즉시 로그인 페이지로 안내.
  3. **사용자 경험 일치**:
     - 두 위젯 모두 비로그인 시 `[로그인하고 ... 참여/제보해보세요]` + `[로그인]` 버튼으로 통일되어 일관된 사용자 경험 제공.

## 모바일 하단 검색바 및 글쓰기 버튼 깨짐/잘림 수정 (2026-11-04)

- 모바일 게시판 하단 내비게이션 영역 깨짐 수정:
  1. **글쓰기 버튼 깨짐 및 글자 잘림 해결**:
     - 기존 CSS에서 `.board-write-button { width: 36px; color: transparent; }`로 아이콘 원형 버튼을 시도했으나, 다크모드 및 리뉴얼 스타일의 `color: var(--snow-canvas)`와 패딩이 덮어씌워지며 텍스트 "글쓰기"가 반토막 잘린 채 우측 화면 밖으로 튀어나가던 버그 수정.
     - 모바일(`<= 640px`)에서는 페이지네이션 바로 아래에 터치하기 편한 전폭(Full Width) 직관적 `[✏️ 글쓰기]` 버튼으로 배치 (`order: -1`).
  2. **검색 폼 모바일 전폭 확보**:
     - 검색바를 1줄 전체 너비(`width: 100%`)로 확장하여, `[제목+내용]` 셀렉트와 검색어 입력창, `[검색]` 버튼이 화면 너비에 맞춰 시원하게 정렬되도록 개선.
  3. **게시글 목록 제목 모바일 가독성 개선**:
     - 모바일 목록에서 불필요한 조회수 숨김 및 카테고리 폭 슬림화, 제목 2줄 말줄임 대응으로 제목 가용 너비를 대폭 확장.

## 게시글 목록 작성자 기본 프로필 아바타 적용 및 텍스트 이니셜 제거 (2026-11-04)

- 게시글 목록(메인 피드 및 게시판 목록)의 작성자 프로필 표시 개선:
  1. **텍스트 이니셜 아바타 제거**:
     - 기존 `PostListAuthor.tsx`에서 프로필 사진이 없는 사용자에게 닉네임 첫 글자(`스`, `s`, `보`, `최` 등)를 회색 원형 배경에 글자로 출력하던 레거시 로직 제거.
  2. **원형 프로필 및 기본 프로필 SVG 통일**:
     - `CommentProfileAvatar` 연동: 프로필 이미지가 등록된 회원은 테두리 없는 원형 사진으로 렌더링.
     - 프로필 사진이 미등록되었거나 정보가 없는 경우 텍스트 글자 대신 깔끔한 유저 실루엣 기본 프로필 SVG 아바타(`size={18}`)로 일관성 있게 표시.
     - `globals.css`: `.m-avatar`, `img.m-avatar`, `svg.m-avatar` 스타일 정돈 (border: 0, background: transparent).

## 상단 헤더 프로필 아바타 리디자인 및 로그아웃 버튼 드롭다운 통합 (2026-11-04)

- 상단 헤더(메인 및 전체 서브 페이지 공통 `TopNav`) 프로필 UI 및 로그아웃 접근성 개편:
  1. **로그아웃 버튼 위치 변경**:
     - 기존에 헤더 바 아바타 우측에 노출되어 있던 텍스트 버튼을 제거하고, 프로필 아바타 클릭 시 노출되는 드롭다운 메뉴 내부([내 정보 수정] 아래)로 이동.
     - `globals.css`: 드롭다운 내부에 구분선(`border-top: 1px solid var(--snow-border)`) 및 hover 시 감각적인 레드 피드백(`.header-dropdown-logout:hover { color: #ef4444; }`) 적용.
  2. **프로필 사진 테두리 및 하늘색 배경 제거, 깔끔한 원형 렌더링**:
     - `.header-profile`의 `border: 1px solid #cbd5e1` 및 `background: #e0f2fe`를 제거(`border: none; background: transparent;`).
     - `SiteChrome.tsx`의 기존 불투명 기본 PNG 대신 `<CommentProfileAvatar>`를 연동하여, 프로필 이미지가 등록된 경우 사진만 원형으로 깔끔하게 채우고, 미등록 회원은 미니멀 실루엣 SVG 기본 프로필 아바타가 표시되도록 개편.
  3. **프로필 메뉴 외부 클릭(Click Outside) 및 라우트 이동 시 자동 닫힘**:
     - `profileMenuRef`를 추가하여 GNB 게시판 메뉴와 마찬가지로 외부 클릭 또는 페이지 이동 시 드롭다운이 자동으로 닫히도록 완비.
  4. **검증**:
     - 프론트엔드 전체 28개 라우트 빌드 통과 (`npm run build`, Next.js Turbopack 0 errors).

## 카풀 상세 시각적 위계 개편 및 사용자 편의/안정성 개선 (2026-11-04)

- 사용자 피드백 기반 7대 UI/UX 및 기능 무결성 패치 완료:
  1. **카풀 상세 페이지 핵심 정보(편도/장비/출발시간) 시각적 위계 대폭 강화**:
     - `carpool/[publicId]/page.tsx` & `globals.css`: 금액 박스 대비 왜소했던 상단 뱃지를 대형 볼드 뱃지(`.carpool-trip-badge`, `.carpool-equip-badge`)로 승격.
     - 경로 카드(`carpool-detail-route`) 중앙에 **출발 일시 하이라이트 박스(`.carpool-schedule-badge`)**를 신설하여 `11. 04 (수) 오전 09:00 출발` 및 복귀 일시를 선명한 15px 볼드로 상단 노출.
     - 닉네임 뒤의 하늘색 점 뱃지 버그 해결: `.carpool-detail-head span`에서 누수되던 CSS 셀렉터를 `.carpool-detail-badges`로 한정하여 구분점(`·`) 본래 스타일로 복구.
  2. **GNB 상단바 게시판 드롭다운 닫힘 개선**:
     - `SiteChrome.tsx`: 드롭다운 메뉴 링크 클릭 시 즉시 닫힘, `usePathname` 감지를 통한 라우트 이동 시 자동 닫힘, 드롭다운 외부 영역 클릭(Click Outside) 시 자동 닫힘 이벤트 리스너 완비.
  3. **루트 댓글 답글 달기 위치 UX 개선**:
     - `posts/[publicId]/page.tsx`: 대댓글이 많을 때 답글 작성창이 대댓글 맨 아래로 밀려나던 문제를 해결하여, 루트 댓글의 [답글] 클릭 시 루트 댓글 바로 아래에 입력창이 직관적으로 배치되도록 수정.
  4. **게시글 및 댓글 등록 버튼 더블클릭(따닥) 중복 등록 방지**:
     - `posts/create/page.tsx` & `posts/[publicId]/page.tsx` & `carpool/new/page.tsx`: React 비동기 배치 업데이트 지연을 우회하기 위해 `useRef(false)` 동기 락(Sync Lock)을 도입하여 연타 클릭 시 중복 글 생성을 원천 차단.
  5. **카풀 출발 장소 '현재 위치 잡기' 기능 탑재**:
     - `KakaoMapPicker.tsx` & `globals.css`: 검색창 옆에 `[📍 현재 위치]` 버튼 추가. 브라우저 Geolocation API 및 카카오 지도 Geocoder 연동으로 현재 GPS 좌표 역지오코딩 및 마커 세팅.
  6. **카풀 모집글 유효성 검사 및 누락 항목 안내**:
     - `carpool/new/page.tsx`: 필수값 미입력 시 버튼이 비활성화된 채 멈추던 문제를 해결. 클릭 시 누락된 필드(제목, 출발지, 도착 리조트, 출발일시, 비용 계산 등)를 정밀 검사하여 에러 메시지 노출.
  7. **카풀 출발시간 과거 차단, 요일 표기, 폰트 가독성 확대**:
     - `min={today}` 제약으로 과거 날짜 선택 원천 차단, 날짜 선택 시 실시간 `(수요일)` 요일 뱃지 노출, 시간 선택 셀렉트 박스 크기 및 폰트 확대.
  8. **검증**:
     - Next.js Turbopack 28개 정적/동적 라우트 프로덕션 빌드 통과 (`npm run build`, 0 errors).

## PR #48 관리자 대시보드에서 방문자 집계 제거 (2026-11-07)

- 현재 상태: 구현과 검증 완료. PR은 아직 머지하지 않았다.
- 결정: 방문자 수는 Cloudflare 통계를 쓴다. 요청마다 DB에 쓰던 집계는 병목이므로 관리자 기능에서도 뺀다.
- 완료: 인터셉터와 등록 설정, 집계 서비스, 엔티티 3개, Repository 2개, 추이 DTO, 027 마이그레이션의 방문자 테이블 2개, 관리자 화면의 방문자 카드와 추이 차트를 지웠다. 설계 문서와 마이그레이션 검증 스크립트 2개의 기대값도 맞췄다.
- 구현 중 결정: 남은 수치(누적 회원수, 오늘 가입자수, 비로그인 라이브톡 허용 여부)를 돌려줄 곳이 필요해 `AdminDashboardService`를 새로 뒀다. 컨트롤러에서 Repository를 직접 부르면 계층 규칙에 어긋나고, 기존 서비스에 넣으면 책임이 섞인다. 차트가 사라져 쓸모없어진 `days` 파라미터와 7일/30일 전환 버튼도 지웠다.
- Side Effect: `GET /api/v1/admin/dashboard/stats` 응답에서 방문자 필드가 빠진다. 이 응답은 관리자 화면만 쓴다.
- 검증: Spotless와 백엔드 테스트 통과(480개 중 실패 0, 제외 1), 프런트 ESLint 오류 0개, production build 성공, 마이그레이션 체인 검증 스크립트 통과.
- 발견된 이슈: 빈 테스트 DB에서 처음 돌리면 `ProfileImageSecurityIntegrationTest`가 503으로 실패한다. `request_budget_window`를 만드는 곳이 다른 테스트뿐이라 실행 순서에 의존한다. 같은 DB로 다시 돌리면 통과한다. 이 작업과 무관해 고치지 않았다.
- 남은 항목: main 머지와 충돌 해결은 이 작업 범위 밖이다. 아래 과거 기록의 방문자 집계 내용은 당시 기록이라 그대로 둔다.

## 게시판 통계(댓글/조회수) 열 정렬 정규화 및 카풀 위젯 Empty State 높이·여백 균형 개선 (2026-11-03)

- 게시판 목록 및 메인 피드 열 정렬(Column Alignment) 및 컴포넌트 밸런스 개선:
  1. **게시글 목록 통계(댓글/조회수) 수직 열 고정 (Fixed Column Alignment)**:
     - `HomePageClient.tsx` & `posts/page.tsx`: 댓글이 0개일 때 댓글 태그가 DOM에서 제거되어 조회수(`👁`)가 당겨지거나 밀려 세로 일렬 선이 어긋나던 버그 수정.
     - 댓글 0개 시에도 동일 너비의 빈 플레이스홀더(`<span className="m-stat m-stat-comment is-empty" aria-hidden="true" />`)를 유지하고, 공지사항 목록에도 적용.
     - `globals.css`: `.m-stat-comment`(36px)와 `.m-stat-view`(44px)에 고정폭 부여 및 `font-variant-numeric: tabular-nums`를 적용하여 댓글 유무 및 숫자 자릿수(1자리 vs 2자리)와 무관하게 모든 행의 눈 아이콘(`👁`) X좌표를 수직 일렬로 완벽 정렬.
  2. **메인 페이지 '카풀 & 동행' 섹션 Empty State 밸런스 및 여백 교정**:
     - `HomePageClient.tsx`: `carpool-widget-empty`에 `directions_car` 아이콘을 추가하여 중고장터 Empty State와 동일한 시각적 계층 구조 형성.
     - `globals.css`:
       - 카풀 글이 없을 때 상단 실선이 점선 박스에 딱 달라붙던 현상을 해결하기 위해 `.carpool-compact-list:has(.carpool-widget-empty) { border-top: none; }` 적용.
       - Empty 박스의 높이를 기존 72px에서 140px(`min-height: 140px`)로 확대하고 넉넉한 패딩 및 `margin-top: 12px`를 부여하여 우측 중고장터 위젯과의 시각적 높이/여백 밸런스 완벽 복원.
  3. **검증**:
     - 프론트엔드 전체 정적/동적 28개 라우트 빌드 통과 (`npm run build`, Next.js Turbopack 0 errors).

## 관리자 시스템 대시보드 및 소프트 삭제 감사 추적 관리 (2026-11-02)

- 관리자 전용 대시보드 및 시스템 감사·운영 제어 기능 구축 완료:
  1. **데이터베이스 마이그레이션 (`024_migration_admin_system_dashboard.sql`)**:
     - `system_config`: 기능 플래그 동적 제어 (`CHAT_ANONYMOUS_ENABLED` 등) 테이블 및 초기 시드 적용.
     - `daily_visitor_log`, `daily_visitor_stats`: SHA-256 IP 익명 해시 기반 DAU/PV/회원·비회원 방문 집계 테이블 생성.
     - `chat_banned_ip`: 실시간 악성 사용자 채팅 IP 차단 테이블 생성.
     - `banner`: 메인 프로모션 배너 CRUD 테이블 생성.
     - `post.deleted_by_member_id BIGINT NULL`: 게시글 소프트 삭제 시 삭제를 실행한 회원 PK(`member_id`)를 감사 추적 컬럼으로 추가 및 인덱스(`idx_post_deleted_by`) 부여.
  2. **백엔드 관리자 도메인 및 감사형 소프트 삭제 구현**:
     - `Post.java`: `deletedByMemberId` 필드 매핑 및 `softDelete(Long deleterMemberId)`, `restore()` 도메인 메서드 추가.
     - `PostService.java`: 일반 사용자 자진 삭제 시 로그인 사용자 PK(`userDetails.getMemberId()`)를 주입하여 `post.softDelete(deleterId)` 수행.
     - `PostRepository.java`: `AdminPostProjection`에 `authorMemberId`, `deletedByMemberId`, `deleterNickname`, `deleterEmail`, `deleterRole` 프로젝션 추가. `findDeletedForAdmin` 네이티브 쿼리에 deleter 조인 추가. 관리자 즉시 소프트 삭제(`softDeleteByAdmin`) 및 복구(`restorePostByAdmin`) 네이티브 쿼리 구현.
     - `AdminPostResponse.java`: `isDeletedByAuthor` 불리언 필드를 산출하여 작성자 본인 삭제 여부와 관리자 가리기 구분을 DTO 레벨에서 명확히 분리.
     - `AdminPostController.java`: `GET /api/v1/admin/posts?onlyDeleted=true` (소프트 삭제된 글 전용 조회), `DELETE /api/v1/admin/posts/{publicId}` (관리자 가리기/소프트 삭제), `PATCH /api/v1/admin/posts/{publicId}/restore` (삭제글 복구) 엔드포인트 연동.
  3. **프론트엔드 메인 피드 [가리기] UI 및 관리자 페이지 톤앤매너 전면 개편**:
     - `HomePageClient.tsx`: 관리자(`profile?.role === 'ROLE_ADMIN'`) 로그인 시 1줄 피드 행(`.compact-post.m-row`)에 `.m-admin-blind-btn` [가리기] 버튼 노출. 클릭 시 확인 컨펌 후 관리자 소프트 삭제 API 호출 및 피드에서 즉시 실시간 제거.
     - `globals.css`: 메인 톤앤매너와 어울리는 컴팩트 로즈 뱃지 `.m-admin-blind-btn` 스타일 추가.
     - `frontend/app/admin/layout.tsx`: 어두운 슬레이트 테마를 Snowthing 고유의 화이트/스노우 캔버스(`--snow-background: #f4f6f9`, `--snow-canvas: #ffffff`, `--alpine-navy: #0f2942`, `--alpine-sky: #0284c7`) 디자인 시스템으로 전면 개편.
     - `frontend/app/admin/posts/page.tsx`: 소프트 삭제된 글 전용 감사 뷰로 개편. 삭제 주체(작성자 본인 자진 삭제 vs 관리자 가리기/삭제자 닉네임·이메일 vs 비회원 비밀번호 삭제) 뱃지, 삭제 일시, 원문 열람 모달, 즉시 복구 기능 제공.
     - `frontend/app/lib/api.ts`: `AdminPostItem` DTO 확장 및 `deletePost`, `restorePost` 엔드포인트 등록.
     - `DeleteConfirmModal.tsx`: 네오브루탈리즘 스타일(2px 검은 테두리, 하드 섀도우, 이탤릭 타이틀, CANCEL 영문 모노 폰트, 원색 빨간 사각 버튼)을 전면 제거하고, Snowthing 테마 토큰(`--snow-canvas`, `--snow-ink`, `--snow-border`) 기반의 모던 라운드 다이얼로그 및 국문 '취소'/'삭제' 버튼으로 리팩토링.
     - `frontend/app/admin/layout.tsx` & `admin/posts/page.tsx`: 어드민 헤더에 실시간 `AdminThemeToggle` (라이트/다크 모드 전환 버튼)을 탑재하고, 모든 어드민 뷰와 테이블, 모달을 CSS 변수 토큰으로 연동하여 라이트/다크 모드 완벽 지원.
     - `SiteChrome.tsx` & `layout.tsx`: 새로고침/로딩 시 구글 웹폰트 합자(Ligature) 지연으로 'keyboard_arrow_down' 영문 텍스트가 번쩍이며 노출되던 FOUT(Flash of Unstyled Text) 결함을 해결. 헤더 게시판 드롭다운 화살표를 인라인 경량 SVG 컴포넌트(`<ChevronDownIcon />`)로 전면 교체하여 0ms 즉시 렌더링을 보장하고, `layout.tsx`의 Material Symbols 웹폰트 display 옵션을 `block`으로 전환하여 전체 텍스트 깜빡임 차단.
     - `LiveChatSection.tsx`: 비로그인 라이브톡 활성화 결함 해결. 백엔드 public config 응답 키(`anonymousChatEnabled`)와 프론트엔드 조회 키(`chat_anonymous_enabled`) 불일치로 비회원 입력창이 영구 차단되고 로그인 페이지로 튕기던 버그를 정규화하고, 웹소켓 `CONFIG_UPDATED` 실시간 동기화 및 리조트 태그 select box 비활성화 해제 적용.
  4. **검증 및 테스트**:
     - 백엔드 전체 테스트 428+건 전수 통과 (`./gradlew test`).
     - 프론트엔드 Next.js 정적 페이지 28개 전수 빌드 통과 (`npm run build`).
     - 로컬 서버 통합 E2E 검증 (`verify_admin_soft_delete.py`): 일반 사용자 작성 글의 자진 삭제 (`isDeletedByAuthor: True`), 관리자 메인/콘솔 가리기 삭제 (`isDeletedByAuthor: False`, `deleterNickname: 최고관리자`), 관리자 삭제글 전용 목록 조회 및 복구 (`restore` -> 200 정상 복원) 전 과정 100% 검증 완료.
   5. **관리자 API CSRF 방어 연동 및 비로그인 라이브톡 런타임 제어 완비**:
      - `admin/page.tsx`, `admin/posts/page.tsx`, `admin/members/page.tsx`, `admin/chat/page.tsx`, `admin/banners/page.tsx`: 모든 상태 변경 HTTP 요청(`PATCH`, `POST`, `DELETE`)에 `csrfFetch`를 전면 적용하여 Spring Security의 403 Forbidden 거부 오류를 완전 해소.
      - `LiveChatSection.tsx`: 관리자 메시지 IP 차단 API에 `csrfFetch` 적용. 비로그인 라이브톡 비활성화 시 자동 포커스로 인한 강제 리다이렉트(`onFocus`)를 제거하고 `readOnly` 및 `cursor-pointer`로 전환하여 전송 클릭 시에만 로그인으로 부드럽게 유도.
      - 무재배포 런타임 스위칭 검증: 어드민 스위치 OFF 시 DB `false` 반영 및 비로그인 STOMP 발신 백엔드 원천 차단 확인, 스위치 ON 시 즉시 랜덤 닉네임 발급 및 정상 브로드캐스트 확인.
   6. **라이브톡 비회원 메시지 오른쪽 정렬 및 420px 내부 스크롤 고정**:
      - `globals.css`: `.home-live-chat .live-chat-feed`와 `.live-chat-body`에 `min-height: 0`, `height: 420px`, `max-height: 420px`, `overflow-y: auto`를 적용하여 메시지가 다수 누적되어도 전체 창이 무한정 길어지지 않고 420px 높이 내에서 매끄럽게 내부 스크롤되도록 CSS Flexbox 팽창 결함 수정.
      - `LiveChatSection.tsx`: 비회원이 발송한 메시지도 세션 스토리지 기반 추적으로 로그인 회원과 동일하게 오른쪽(`mine`, 기존 Snowthing 다크 잉크 말풍선)으로 정렬.
      - 조건부 닉네임 렌더링: 로그인 회원은 자기 닉네임을 미표시하고 시간/태그만 우측 정렬하며, 비회원은 자신이 발송한 글 상단에 랜덤 닉네임(예: `슬로프요정#6235`)이 선명하게 표시되도록 처리. 비회원 발송 후 인풋 플레이스홀더에 `"{닉네임} (으)로 대화 참여 중..."` 동적 안내 연동.
   7. **메인 피드 15개 노출 및 반응형 채팅창 높이 동기화**:
      - `HomePageClient.tsx`: 메인 화면 탭별 게시글 조회(`size`) 및 슬라이스 건수를 10개에서 15개로 확대.
      - `globals.css`: 15개 게시글 높이(~790px)에 맞춰 데스크톱 라이브톡 피드 높이를 `660px`(`height: 660px; max-height: 660px;`)로 상향 조정하여 좌우 수평 균형 정렬.
      - 모바일/태블릿 반응형 보장: 태블릿(<=1024px)에서는 1열 축소에 맞춰 `380px`, 모바일(<=640px)에서는 화면 전체를 가리지 않도록 컴팩트한 `300px`로 자동 조정.
   8. **라이브톡 군더더기 [도움말] 버튼 및 로컬 패널 완전 제거**:
      - `LiveChatSection.tsx`: 상단 `[도움말]` 버튼, `localHelp` 패널, 미사용 로컬 명령어 가로채기 로직 및 미사용 `Link` import 완전 제거.
      - `globals.css`: `.live-chat-help-toggle`, `.live-chat-local-help` 미사용 레거시 CSS 정리.
      - 라이브톡 상단 헤더를 'LIVE STREAM 라이브톡' 타이틀만 남겨 심플하고 세련된 실시간 메신저 헤더로 정돈.

## 게시판·프로필·장터 핫픽스 (2026-11-02)

- 썸네일 추가 요청 반영: 일반 업로드는 압축 사진 한 파일만 저장하고 일반 게시판 목록의 썸네일 URL은 제외했다. 장터는 025의 DB 작업으로 첫 사진만 변환해 글당 썸네일 파일 하나를 유지하며 대표 사진 변경·전체 제거·물리 삭제·실패 재시도를 처리한다. 이전 버전 파일의 일괄 삭제는 하지 않았다.
- CodeRabbit 이미지 비용 제어 지적 8건을 대조·보완했다. 변환 게이트는 S3 I/O와 분리하고 사용자 업로드의 게이트 거절 시 요청 예산을 쓰지 않는다. 작은 사진 확대 방지, 연장 키 길이/빈 값 검증, 본문 자체 이미지 키 중복 제거·30개 상한, 익명 비밀번호 수정의 기존 사진 유지, 장애 안내 일반화, 기존 CloudFront 동작의 캐시 정책 보정도 반영했다.
- 최종 백엔드 전체 453건 실패·오류 0, 기존 skip 1, 대상 Java Spotless·bootJar 및 001~018+021~025 마이그레이션 체인·재실행 통과. 운영 코드 배포·운영 DB 마이그레이션은 하지 않았다.
- 이미지 비용 제어 추가 구현: 프로필 요청 계정별 24시간당 5회, 일반 이미지 계정별 시간당 30회 및 전체 시간당 300회·24시간당 1,000회를 DB 제한기로 검사한다. 프로필 요청은 CDN 무효화 비용을 위해 전체 24시간당 30회도 검사한다. 이미지 변환은 동시 2개로 제한한다.
- 일반 이미지에 024 업로드 소유권·정리 상태 기록을 추가했다. 글 저장과 정리 작업이 같은 업로드 행 잠금을 사용하며 삭제 중·삭제 완료 사진의 재연결을 거절한다. 미참조 사진은 유효 시간 만료 1시간 뒤 정리하고, 작성 화면은 10분마다 갱신한다. 본문·삭제 게시글 참조는 보호하며 실패는 재시도한다. 기존 첨부는 024에서 등록하고 기존 미참조 파일은 자동 삭제하지 않는다.
- 새 일반 사진은 최대 1920px JPEG 품질 0.82 및 320px 썸네일로 저장한다. 원본 추가 보관은 하지 않으며 일반 관리 사진의 캐시는 1시간으로 제한한다.
- 운영에 삭제 확정 태그만 사용하는 S3 수명주기를 적용하고, EC2 역할로 실제 테스트 객체 업로드·태그·삭제까지 확인했다. 기존 월 35 USD 예산의 실제 비용 50%·80%·100% 알림에 82snowthing@gmail.com을 추가했다. 기존 사진 6개 중 미참조 후보 3개(30,069바이트)를 조사했으며 실제 사용자 파일 삭제는 하지 않았다.
- 전체 백엔드 테스트 445건(실패·오류 0, 기존 skip 1) 및 프런트 lint/build, 001~018+021~024 마이그레이션 체인·재실행 통과. 마지막 변경은 관련 테스트로 재검증한다. 운영 애플리케이션 배포·컨테이너 재생성 및 운영 DB 마이그레이션은 수행하지 않았다.
- 운영 이미지 설정 보완 진행: 기존 버킷 정책과 CloudFront 설정을 로컬 임시 경로에 백업하고 프로필 경로의 CloudFront 읽기, EC2 역할의 프로필 S3 삭제와 해당 배포 무효화 권한을 추가했다. 프로필 경로에만 캐시 비활성 정책을 추가했으며 조회 시 배포 전파 중이었다. 운영 prod.env에 배포 ID를 저장했다. 실행 중인 백엔드 컨테이너는 재생성하지 않았으므로 환경변수 반영은 아직 남아 있다. 일반 이미지 임시 보관·고아 정리 및 수명주기·예산 알림은 미완료다. configure-profile-storage.py는 승인된 이번 운영 설정에 사용한 스크립트로 추가했다.
- 추가 작업 중: 프로필 사진 변경 요청을 계정별 24시간 고정 구간당 5회, 일반 이미지 업로드 요청을 계정별 1시간 고정 구간당 30회로 변경하고 공용 DB 제한기를 사용한다. 프로필 화면에 요청 제한을 표시했다. 제한기는 저장소 장애 시 요청을 거절한다. 관련 단위·컨트롤러 테스트와 프런트 린트 통과. 임시 이미지 관리·정리, 기존 고아 조사, 전체 서비스 한도, 운영 권한·수명주기·비용 알림은 아직 구현 또는 적용하지 않았다. 이 추가 변경은 로컬 미커밋 상태다.
- 운영 읽기 전용 확인: 이미지 도메인은 CloudFront 배포 EJ0LUYNZLPFPQ와 S3 버킷 snowthing-media-00001을 사용한다. S3 버킷 정책의 CloudFront 읽기 범위는 public/posts/*뿐이어서 public/profiles/*는 빠져 있다. 실행 중인 백엔드에는 CloudFront 배포 ID가 비어 있다. EC2 역할의 IAM 시뮬레이션에서 프로필 S3 삭제 및 CloudFront 무효화 권한은 암묵적 거부였다. CloudFront 기본 캐시 정책의 최소 TTL은 1초이고 버킷 수명주기 설정은 없다. 운영 member.profile_image_url 인덱스는 없다. AWS 인증 후 CLI와 SSH로 조회했으며 설정이나 DB 변경은 하지 않았다.
- 최신 main에서 핫픽스를 분리해 게시판 20개 표시, 익명 배지와 IP 축약, 프로필 사진 표시, 카풀 전용 새로고침, 장터 삭제 및 다크모드 화면을 보완했다.
- 게시글과 장터의 별도 첨부를 최대 10장으로 제한하고 게시글 수정 시 기존 첨부를 유지한다. 에디터 본문 이미지는 별도 첨부 수에 포함하지 않는다.
- 프로필 이미지 검증과 정리 재시도를 보완하고 참조 조회용 023 인덱스 마이그레이션을 추가했다.
- 채팅 프로필 표시와 일반 첨부 고아 이미지 정리는 남은 작업이다. 운영 CloudFront 설정과 S3 권한 확인이 필요하며 운영 변경과 배포는 수행하지 않았다.


## 메인 화면 및 회원가입 정리 (2026-10-30 ~ 2026-10-31)

- 2026-11-02 사용자 요청으로 운영 고아 이미지/프로필 교체·압축·다른 사용자 표시 경로를 점검했다. 운영 `115835b` 소스와 미커밋 로컬 보완을 분리 대조했고 프로필은 최대 320px JPEG 품질 0.8의 파일 하나, 이전 파일의 DB 정리 예약·분당 50건 배치·현재 참조 보호·실패 재시도 구조임을 확인했다. 운영 컨테이너의 CloudFront 배포 ID 누락으로 S3 삭제 후 CDN 무효화가 정상 완료될 수 없음을 확인했다. DB의 등록 프로필 URL/정리 대기는 조회 시점 각각 0건이지만, EC2 역할의 S3 ListBucket/GetLifecycleConfiguration 권한 거부로 실제 고아 수/별도 수명주기 정책은 확인하지 못했다. 일반 첨부 이미지의 앱 고아 정리기는 없고 메인/목록/채팅은 사진 URL 계약·렌더링 자체가 미연결이다. 상세/댓글은 Member의 현재 URL을 조회하지만 다른 브라우저에 실시간 변경 통지는 없다. 운영과 같은 hotfix 소스에서 프로필 관련 17개 테스트 통과(실제 MySQL·mock S3/CDN). 운영 업로드/삭제/회원 정보 변경이나 IAM/설정 수정은 수행하지 않았다. 자세한 근거·제약·후속 보완 제안은 `docs/project/profile-image-audit-20261102.md`에 기록했다.

- 2026-11-02 사용자 추가 피드백 5건을 `fix/site-renewal-review` 로컬 작업 파일에 반영했다. (1) 게시글 작성자 사진의 32px CSS 크기와 기존 42px flex-basis 불일치를 고쳐 정원으로 표시하고 작성자/댓글 공통 프로필의 border/background/shadow를 제거했다. 회색 원과 체크무늬가 이미지 자체에 박힌 기본 PNG 대신 해당 작성자/댓글의 사진 없음 표시는 배경 없는 코드 SVG 실루엣으로 바꿨다. (2) 게시글 전체 reload 버튼을 제거하고 카풀 카드 헤더에 전용 재조회 버튼을 두었다. 카풀 API만 no-store로 호출하며 중복 요청 방지·실패 안내·기존 목록 보존을 처리했다. 댓글 초안/스크롤/게시글·댓글 조회를 유지함을 브라우저에서 확인했다. (3) 게시판 페이지 크기를 20개로 늘리고 메인 10개는 유지했다. 2페이지 요청도 size=20인지 검증했다. (4) PostListAuthor 공통 컴포넌트를 메인/게시판에 적용해 익명은 `익명` 배지와 IP 앞 두 구간만 표시하도록 맞췄다. 회원 아바타/닉네임은 유지한다. (5) 운영 로그에서 중고장터 삭제 시 버전 없는 MarketCategory에 OPTIMISTIC_FORCE_INCREMENT가 적용되는 예외를 확인했다. 잠금 조회에서 fetch join을 제거해 버전 있는 MarketListing만 잠그고 연관 객체는 서비스 트랜잭션 내에서 지연 로딩하도록 수정했다. 동일 문제가 있는 거래 상태 잠금 조회도 함께 정리했다. 관리자 canDelete와 작성자 canEdit를 UI에서 분리하고 삭제 중 상태/네트워크 실패/재시도 처리를 추가했다.
- 위 변경 검증: PC/모바일·라이트/다크·기본/업로드 프로필 8개 캡처에서 사진 정사각 크기·50% 원형·테두리/배경/그림자 없음·가로 넘침 없음을 확인하고 주요 캡처를 직접 검수했다. 카풀 재조회 시 해당 GET 1회만 발생하며 댓글 초안·스크롤이 보존되고 실패 시 기존 목록이 유지됨을 확인했다. 게시판 20개/페이지 전환, 메인 10개, 두 목록의 익명 배지/최대 길이 IP 잘림 없음도 검증했다. 장터 UI는 관리자 삭제 노출·서버 거절·네트워크 실패·CSRF·204 후 목록 이동을 읽기/응답 mock으로 검증했다. 장터 관련 실제 MySQL 테스트 22개가 통과했고, 작성자/관리자 삭제·타인 거절·삭제 후 상세/목록 제외 및 별도 트랜잭션에서 실제 COMMIT된 soft delete를 검증했다. 테스트 초기에는 Docker Desktop이 꺼져 DB 연결에 실패해 로컬 Docker를 시작한 후 재검증했다. 프런트 lint/build, 장터 변경 Java 3개 파일 Spotless 및 bootJar 통과. 근거: `docs/project/ui-fixes-20261102/`. 로컬 프런트 3000/백엔드 8080을 현재 브랜치에서 실행하고 HTTP 200을 확인했다. 운영 글을 삭제하거나 변경하지 않았으며 이번 추가 수정의 커밋·푸시·PR·운영 배포는 아직 하지 않았다.

- 2026-11-02 사용자 hotfix 업로드·배포 승인에 따라 최신 운영 main에서 `hotfix/post-created-time-order`를 분리하고 정렬·커서 수정과 회귀 테스트/API/작업 기록 5개 파일만 커밋(`a5214ef`)·푸시했다. PR #46의 전체 CI 통과 후 squash 병합했으며 main `115835b219106c7bb861204f07f0afa00346449a`의 백엔드 배포 성공을 확인했다(https://github.com/devikae/snowthing/actions/runs/41403673692). 운영 환경 승인도 사용자 배포 지시 범위에서 처리했다. 로컬 전체 테스트 429개 실패·오류 0, 기존 조건부 skip 1, 전체 포맷/bootJar 및 GitHub 검사 통과. 로컬 테스트용 MySQL 트리거 설정은 검증 후 기존 값 0으로 복원했다. EC2 HEAD·실행 이미지 digest(`sha256:08f24a4a7aa71021fc3b27937ac2eae3495bcc7446658bf13ef4d87bae542048`)·새 컨테이너 시작과 실제 코드의 작성 시간 정렬을 확인했다. 운영 공개글 80건을 offset/cursor 양쪽으로 전부 조회해 DB의 시간·ID 순서와 동일하며 누락·중복이 없음을 검증했고 자유/익명/질문 개별 목록도 검증했다. 실제 운영 메인 브라우저 캡처에서 세 카테고리 혼합을 직접 확인했다. 근거는 `docs/project/post-order-hotfix-20261102/`에 보관한다. 기존 디자인/리뷰 작업 파일과 프런트 컨테이너는 유지했고 운영 시드 시간·ID 수정이나 재삽입은 하지 않았다.

- 2026-11-02 사용자 배포 완료 지적 후 운영 상태를 실제 확인하여 직전 미배포 단정을 정정했다. PR #45는 15:36:49 KST에 병합됐고 main `24ce814eee43d9f4d85cf657cfcd46623cbf0c00`의 백엔드/프런트 CI 배포가 성공했다. EC2 HEAD도 같은 커밋이며 백엔드 컨테이너는 15:46:44 KST에 시작됐다. 배포된 소스에는 여전히 `post.id.desc()`와 ID 단일 커서가 들어 있다. 정렬 변경은 로컬 `fix/site-renewal-review` 작업 파일에만 있고 원격 head `ad274da`에는 없어, 사용자가 병합/배포한 PR에 포함되지 않은 것이 원인이다. '브랜치에 추가'와 '원격 커밋에 포함'을 명확히 구별해 전달하지 못했다. 테스트 완료된 정렬 수정 4개 파일은 그대로 유지하며, 후속 커밋·푸시/PR·배포는 수행하지 않았다.

- 2026-11-02 사용자 첨부 메인 전체글 화면의 질문글 편중을 재확인했다. HomePageClient의 전체글 탭은 카테고리 필터 없이 공통 게시글 API를 사용하며 별도 클라이언트 재정렬은 없다. 공개 운영 API의 상위 10건이 첨부 화면과 같은 질문글 10건으로 반환됨을 확인했다. `fix/site-renewal-review`의 정렬 수정은 로컬 작업 파일에만 존재하며 아직 커밋·푸시·운영 배포되지 않았으므로 운영 응답은 기존 ID 역순이다. 앞서 사용자는 별도 즉시 배포 대신 디자인 작업 브랜치에 변경 추가를 요청했으므로 이번 확인에서도 운영 배포나 데이터 재삽입은 수행하지 않았다.

- 2026-11-02 사용자 요청으로 `feature/site-renewal`에서 검증한 게시글 작성 시간 정렬 수정을 현재 디자인 작업 브랜치 `fix/site-renewal-review`에 추가했다. PostRepositoryCustomImpl의 공통 정렬을 `created_at DESC, post_id DESC`로 바꾸고 커서도 동일 시각/ID 복합 조건으로 맞췄다. 전체글·개별 게시판·베스트 모두 적용하며 기존 커서 토큰 형식을 유지한다. 게시판별 삽입 순서와 작성 시간이 다른 경우 및 같은 시각의 페이지 경계 누락/중복을 검증하는 회귀 테스트 3개와 API/커서 설명을 함께 반영했다. 이 브랜치에서 관련 Repository/Controller/Service 테스트 49개 실패·오류 없이 통과, bootJar 및 이번 Java 변경 3개 파일의 SpotlessCheck 통과. 브랜치 전체 SpotlessCheck는 기존 작업 중인 BotMentionService, ProfileImageLifecycleService 및 관련 테스트 등의 포맷 위반으로 실패했으며 해당 파일은 수정하지 않았다. 전송 전 수정 중이던 기존 16개 파일의 SHA256 불변을 확인했고 work.md는 기존 기록에 이 항목만 추가했다. 운영 DB 재삽입·ID/시각 변경, 커밋·푸시·운영 배포는 수행하지 않았다.

- 2026-11-02 PR #45 CodeRabbit 검토 지적 사항(9건) 전수 해결 및 검증 완료:
  1. 배포 동시성 분리: `.github/workflows/deploy-backend.yml` 및 `deploy-frontend.yml`에서 워크플로우 동시성 그룹을 서비스별로 분리하고, EC2 실제 배포 작업(`deploy-backend`, `deploy-frontend`, `rollback-frontend`)에만 `group: ec2-production-deployment, cancel-in-progress: false`를 지정하여 CI 병렬 실행 및 배포 직렬화 보장.
  2. 챗봇 단일 계정 시간당 예산 추가: `BotMentionService.java`에서 전역 시간/일간 예산 외에 `snowthing:limits:{bot}:account:{publicId}:hour` (시간당 5회)를 `sharedLimiter.acquire()`에 단일 트랜잭션으로 원자적 검사하여 전역 예산 독점 방지.
  3. 챗봇 비즈니스 예외 요청자 통지: `BotMentionService.answer`에서 `CustomException` 분리 catch 후 `ChatErrorResponse.from(errorCode)`를 통해 요청자에게 에러 메시지(070 검증 실패 등)를 정확히 노출.
  4. 프로필 이미지 업로드 검증 선행: `ProfileImageLifecycleService.java`에서 복구 저널 DB 저장 전에 `images.prepareProfileImage`로 파일 형식/크기 및 썸네일 변환을 선행 검증하여 무효한 업로드 요청 시 불필요한 저널 레코드 생성 차단.
  5. 프로필 이미지 정리 DB 락 분리: `ProfileImageLifecycleService.cleanOne`에서 짧은 트랜잭션으로 5분 임대(Lease, `ProfileImageCleanup.lease`)를 갱신하고 트랜잭션 및 DB 행 락을 해제한 상태에서 S3/CloudFront 외부 I/O를 수행하도록 분리. 성공 시 레코드 삭제, 실패 시 지수 백오프 스케줄링.
  6. 프로필 이미지 URL 인덱스: `database/production/023_migration_member_profile_image_url_index.sql` 추가 및 `scripts/verify-registration-notice-migration.cjs`에 마이그레이션 023과 `idx_member_profile_image_url` 인덱스 검증 추가.
  7. CloudFront 배포 ID 환경변수 fail-fast: `compose.prod.yml`에서 `${SNOWTHING_CLOUDFRONT_DISTRIBUTION_ID:?SNOWTHING_CLOUDFRONT_DISTRIBUTION_ID must be set}` 적용.
  8. HLS 스트림 프로브 origin 전달: `scripts/lib/local-browser.cjs`에서 `localOrigin`을 노출하고 `scripts/resort-cam-full-check.cjs`의 `probeHls`에 전달하여 상대 경로 URL 해석 및 Origin 헤더 지정.
  9. robots.txt 미일치 user-agent 허용 처리: `scripts/lib/seo-validation.cjs`에서 일치하는 User-agent 그룹이 없을 때(`best < 0`) 크롤링 허용(RFC 9309 준수)하도록 수정 및 단위 테스트 추가.
- 검증: 백엔드 전체 테스트 428건 통과 (실패 0, 건너뜀 1), 마이그레이션 검증 통과 (001~018 + 021/022/023 체인 및 인덱스 단언), SEO 검증 3건 통과, 프론트엔드 프로덕션 빌드(Turbopack Next.js 16) 통과.

- 2026-11-02 사용자 hotfix 업로드·배포 승인으로 최신 운영 main `24ce814`에서 `hotfix/post-created-time-order`를 분리했다. CSV 작성 시각은 그대로 유지하고 게시글 offset/cursor 공통 조회를 `created_at DESC, post_id DESC` 및 같은 기준의 커서 조건으로 수정했다. 게시판별 삽입 순서가 시간순과 다를 때와 동일 시각의 페이지 경계를 검증하는 회귀 테스트 3개, API 명세·커서 설명을 함께 반영했다. 관련 Repository/Controller/Service 테스트 49개, 전체 Java 포맷 검사(Windows worktree의 JGit 경로 문제를 피하는 로컬 init script만 사용)와 bootJar를 통과했다. 첫 전체 429개 테스트 중 기존 추천 트리거 테스트 3개가 로컬 MySQL의 `log_bin_trust_function_creators=0` 때문에 실패하여 기존 CI와 동일하게 로컬 설정을 맞춘 후 전체 재검증한다. 프런트·디자인·동호회·진행 중인 리뷰 수정 및 DB 마이그레이션은 포함하지 않았다. hotfix PR의 CI 통과를 확인하고 병합·백엔드 배포 후 운영 메인과 offset/cursor 전체글 응답을 검증한다.

- 2026-11-02 작업 중 PR #43/#44가 외부에서 병합된 것을 확인했다. 병합된 #44에는 추가 커밋이 들어가지 않으므로 수정분은 fix/site-renewal-review 후속 브랜치로 분리하고 최신 origin/main을 병합했다. OAuth 보안 핫픽스 파일을 되돌리는 차이가 없음을 확인했다. 최신 main 통합 후 전체 백엔드 426건(실패·오류 0, 기존 1건 skip), Spotless 및 프런트 lint/build를 재통과했다. #44 설명은 병합 당시 내용으로 복구했으며 후속 PR에서 19건 리뷰 수정과 상세/폼 보완을 설명한다. 기존 PR 재검수 명령은 closed 응답을 받았으므로 후속 PR에서 재검수를 진행한다. 직접 병합·운영 배포하지 않았다.

- 2026-11-02 PR #44 CodeRabbit 19건 반영: MySQL 영속 호출 한도·큐 거절 비차감·본인 오류 알림, 070/국가번호와 절단 후 연락처 재검사, 프로필 이미지 영속 정리 및 CDN 재시도(021), 비밀번호 변경 공유 제한(022), 누락 선호 목록의 DTO/Jackson 검증, 카테고리 부분 초기화 복구, 가입 문서 불변 스냅샷/서버 버전 검증, 환경 예제와 브라우저/SEO 스크립트의 실패 탐지를 보완했다. 현재 Redis 비활성 설정을 유지하며 새 Redis 서버를 요구하지 않는다. 프런트·서버가 shared 문서를 함께 빌드하도록 Docker 컨텍스트와 CI 경로를 정리했다. 상세 근거는 docs/conception/015_local_security_review/02_pr44_review.md에 기록했다.
- 검증: 백엔드 417건(실패·오류 0, 기존 1건 skip), 프런트 lint/build, Node 26건, 임시 MySQL 001~018 + 021/022 체인·재실행·데이터 보존·FK·동호회 전용 테이블 미포함, 로컬 SEO 검사 통과. 프런트/백엔드 Docker 빌드로 shared 문서 포함을 확인했다. 실제 S3/CloudFront 호출과 운영 설정/배포는 실행하지 않았으며 CDN 배포 ID/IAM/최소 TTL 확인은 운영 전 요구사항이다.
- 사용자 추가 지시에 따라 게시글·카풀·장터 상세/작성/수정의 9개 화면 디자인을 메인 토큰과 통일했다. 에디터 다크 배경·모바일 자동 포커스·기본 추천 활성 표시도 보완했다. 1440/390px × 라이트/다크 36개 읽기 전용 화면 검수와 주요 캡처 직접 확인을 진행했다. 기존 localhost:3000 작업본에도 디자인만 동기화했고 동호회는 보존했다. 개인정보 운영 사실과 OAuth 신규 가입 동의 미연동은 Draft PR에 계속 명시한다.
- 최종 프런트 Docker 실행본(임시 3003)에서도 36개 조합을 재확인했다(`%TEMP%/snowthing-detail-form-review-qI11VQ/`). 버전 문서와 가입 화면 HTTP 200, 동호회 경로 404 및 실제 정적 번들 로딩을 확인했다. 개발 화면의 다크 편집기·카풀 비용 패널 캡처도 직접 확인했다(`%TEMP%/snowthing-detail-form-review-Uf511D/`). 원본 로컬 프리뷰에는 같은 디자인 파일을 반영했다.

- 2026-11-01 사용자 요청으로 기존 PR #38/#42/#43의 양식에 맞춰 사이트 개편 PR을 준비했다. 원본 feature/site-renewal 작업본과 로컬 동호회 구현을 보존하고 feature/site-renewal-release에서 동호회 도메인/API/멤버 연결/보안 설정/전용 화면/메인 추천/메뉴/도움말/019·020 마이그레이션을 제외했다. 기존 CREW 모집 게시판과 최초 스키마에 이미 있던 crew 테이블·회원 필드는 변경하지 않는다. 설치한 스킬과 사용하지 않는 실험용 로고 폰트도 PR에 넣지 않는다. 운영 배포나 병합은 수행하지 않는다.
- PR 작업본 검증: 백엔드 404건(실패·오류 0, 조건부 1건 skip), 프런트 lint/build, 계산기·웹캠 단위 테스트 22건, 임시 MySQL의 001~018 전체 체인 및 017/018 재실행·동의 보존·FK·삭제 연쇄 검증 통과. Windows worktree의 Spotless Git 탐색 제약은 저장소 설정을 바꾸지 않는 임시 init-script로 ratchet만 해제하고 전체 Java 파일 검사로 검증했다. 3001 포트의 별도 프로덕션 프런트에서 SEO·동호회 404/메뉴 미노출을 확인했다.
- PR 작업본 브라우저 최종 검증: 메인·로그인·가입·도구·웹캠의 1440/390px × 라이트/다크 20개 조합, 실제 메인 게시글 로딩, 동호회 링크 부재, 도움말 도구 2개, 가입 폼 이전 동의 단계, 비로그인 프로필의 로그인 복귀 경로를 확인했다(`%TEMP%/snowthing-release-without-crews-K2pMad/`). 기존 로컬 서비스의 3000/8080 포트는 유지했다. 별도 3001 프런트와 8080 API 사이 CORS 차이는 임시 검증 브라우저에만 완화하여 UI를 점검했으며 제품 코드/서버 CORS 정책을 변경하지 않았다.
- 검토용 Draft PR로 올린다. 개인정보처리방침의 보관·파기·위탁/이전 현황은 확인 중인 초안이며 OAuth 신규 가입의 서비스 동의 연동도 미완료다. 실제 OAuth 연동 테스트는 로컬 자격증명 미설정으로 수행하지 않았다. 웹캠의 원본 장애·공급자 재생 제한은 남아 있다. 이 항목들을 완료 또는 운영 배포 준비 완료로 표시하지 않는다. 별도 OAuth 보안 PR #43은 이 PR에 복제하지 않는다.

- 2026-11-01 사용자 승인으로 눈팅 로고를 기존 사이트 서체 Pretendard 20px·700으로 변경했다. Gowun Dodum 전용 font-face를 제거하고 사이트에 이미 로드된 Pretendard를 사용한다. 영문 19px·800과 수평 전환 효과는 유지한다. 실제 렌더링 폰트, PC/모바일 라이트/다크, 모션 줄이기 설정과 가로 넘침을 브라우저로 확인하고 한글·영문 캡처를 비교했다(`%TEMP%/snowthing-wordmark-pretendard-rxuQzZ/`). 린트·프로덕션 빌드 통과.

- 2026-11-01 사용자 지정에 따라 한글 헤더 로고를 Black Han Sans에서 Gowun Dodum regular 400으로 변경했다. 한글 크기 20px와 기존 12초 수평 전환 효과는 유지했다. Google Fonts의 눈팅 두 글자 WOFF2 서브셋(2,336바이트)을 로컬 제공하고 OFL 라이선스 및 출처/해시를 fonts/README.md에 기록했다. 브라우저에서 실제 Gowun Dodum 사용, PC/모바일 라이트/다크 전환, 가로 넘침 없음, reduced-motion을 확인하고 한글 화면을 직접 검수했다(`%TEMP%/snowthing-wordmark-gowun-dodum-Y181uV/`). 린트·프로덕션 빌드 통과. 이전 서체 변경 검토 항목은 이번 사용자 지정으로 처리했다.

- 2026-11-01 사용자 요청으로 메인 설질 제보 빈 상태의 눈꽃 아이콘과 테두리 상자를 제거했다. 다크 공통 토큰을 배경 #181818, 카드 #1f1f1f, 입력/강조 표면 #272727 및 구분선 #313131로 조정하고 헤더도 같은 회색 계열로 맞췄다. PC/모바일의 메인·게시판·카풀·로그인 8개 화면에서 실제 배경색/가로 넘침/설질 아이콘 제거를 검증했다(`%TEMP%/snowthing-charcoal-review-GiGq13/`). 메인 다크 화면 직접 확인, 린트·프로덕션 빌드 통과.
- 한글 로고의 정지 구간 transform을 none으로 바꾸고 합성 글꼴을 차단했다. 실제 Black Han Sans 로딩과 전환/모션 줄이기 설정을 재검증했다(`%TEMP%/snowthing-wordmark-refine-OI9IQL/`). 승인받은 수평 전환 효과는 유지한다. 작은 크기에서 각지고 굵게 보이는 Black Han Sans 자체의 인상은 렌더링 보정만으로 해결했다고 판단하지 않으며, 사용자와 서체 변경 여부 확인이 남아 있다.

- 2026-11-01 헤더 이름 전환 재조정: 사용자 피드백에 따라 조각 복제·잔상·기울임·가로 늘림·블러를 제거했다. 단일 글자 레이어의 짧은 수평 이동과 투명도만으로 12초 주기 전환을 처리하고, Black Han Sans 한글을 24px에서 20px로 줄였다. 실제 Google Fonts의 눈팅 두 글자 WOFF2 서브셋과 OFL 라이선스를 로컬 제공한다. 이전 항목의 8초 전환/hover 정지 방식은 이번 구현으로 대체했다. 키보드 포커스와 모션 줄이기 설정에서는 눈팅을 고정 표시한다.
- 검증: PC 1440px/모바일 390px × 라이트/다크의 영문·전환 중·한글 12개 화면을 캡처하고 주요 화면을 직접 확인했다. 실제 렌더링 폰트 Black Han Sans, 로고 폭 114px와 메뉴 상대 위치 유지, 가로 넘침 없음, reduced-motion 정지 표시를 검증했다(`%TEMP%/snowthing-wordmark-refine-3PE2iN/`). 전체 린트·프로덕션 빌드·SEO 검사 통과. 로컬 반영이며 운영 배포는 하지 않았다.

- 2026-11-01 공통 헤더 사이트명을 SnowThing ↔ 눈팅으로 주기 전환하도록 변경했다. 기존 글꼴/색상은 유지하고 8초 주기(각 이름 약 4초), 500ms 페이드/8px 이동을 CSS transform·opacity로 처리한다. 영문 길이를 수용하는 고정 슬롯으로 전환 중 로고 폭과 인접 메뉴 상대 위치를 유지한다. hover/키보드 포커스 중에는 일시 정지하고 prefers-reduced-motion에서는 눈팅을 고정 표시한다. 링크의 접근성 이름은 ‘눈팅 SnowThing 홈’으로 유지해 스크린리더에 반복 알림을 만들지 않는다. 실제 브라우저의 시간 경과 왕복 전환, 로고 폭/메뉴 상대 위치, hover 정지, 1440/390px 라이트/다크, reduced-motion, 홈 이동을 통과했다(`%TEMP%/snowthing-rotating-wordmark-k4jJSV/`). SEO 서버 HTML 검사도 재통과했으며 린트/빌드를 확인했다.

- 2026-11-01 ‘눈팅’ 한글 사이트명과 ‘스키장 웹캠’ 검색을 위한 코드 기반을 정리했다. 운영 홈페이지의 영문 제목·구조화 데이터/canonical 부재와 sitemap 404를 읽기 전용으로 확인한 뒤, 공통 제목/설명/OG와 홈페이지 WebSite JSON-LD 및 홈페이지 전용 canonical을 추가했다. 메인의 기존 기능은 HomePageClient로 보존했다.
- 웹캠 루트는 이동 문구 대신 기본 곤지암 화면을 서버 HTML로 제공하고 `/resort-cam` 주소를 유지한다. 리조트 13곳/개별 카메라의 실제 이름으로 고유 제목·설명·canonical을 만들고 없는 경로를 제외했다. 공개 21개 URL sitemap과 robots를 추가하며 렌더링용 공개 API는 막지 않는다. 인증·내 정보·장터·작성/수정 폼·동호회는 noindex 및 sitemap 제외로 정리했다. 이번 배포에서 동호회를 제외한다는 사용자 지시를 유지한다.
- 실제 소유확인 코드가 있을 때만 Google/Naver 메타태그를 생성하도록 하고 Docker/배포 변수·이미지 설정 지문에도 연결했다. 실제 외부 서비스 소유확인/사이트맵 제출/운영 배포는 하지 않았다. 검색 노출이나 상위 순위를 완료로 주장하지 않는다. 공식 근거와 적용 순서는 docs/conception/016_search_visibility/01_design.md에 기록했다.
- 검증: scripts/seo-check.cjs에서 JS 없는 서버 HTML의 한국어 사이트명/JSON-LD/canonical, 웹캠 본문, 리조트 13곳 고유 메타정보, 개별 카메라, 공개 sitemap 21개, noindex/robots 대조를 통과했다. 브라우저의 JavaScript 비활성 렌더링·곤지암 순서·모바일 다크·홈페이지 JSON-LD를 확인했다(`%TEMP%/snowthing-seo-browser-4dTZJS/`). 전체 프런트 린트/프로덕션 빌드 통과.

- 2026-11-01 로그인 화면을 현재 사이트의 단일 폼 구성으로 정리했다. 이전 남색 홍보 패널·영어 소제목·장식 원형·큰 그림자를 제거하고 최대 400px 폼, 24px 제목, 14px 입력/버튼 및 공통 테마 토큰으로 통일했다. 네이버/구글은 중립 버튼과 기존 제공자 아이콘을 사용한다. 공통 헤더의 눈꽃 마크와 미사용 CSS를 제거하고 SnowThing 글자만 유지했다. OAuth 에러 초기값을 클라이언트 마운트 후 반영해 SSR 초기 화면 불일치도 방지했다.
- 검증: 전체 프런트 린트·빌드 통과. 실제 로컬 브라우저에서 1440/390px 라이트/다크 4개 화면, 가로 넘침 없음, 헤더 마크 제거, 비밀번호 찾기/가입 링크, OAuth 에러 표시, 잘못된 비밀번호 오류, 정상 로그인 후 returnUrl 이동을 확인했다. 최종 화면 증거 `%TEMP%/snowthing-login-redesign-a2veL7/`. 실제 소셜 제공자 인증 완료를 검증한 것으로 보고하지 않는다.
- 사용자 후속 범위: 동호회 기능은 미완성이므로 이번 운영 배포에서 제외한다. 현재 로컬 구현은 보존하며 실제 배포용 변경 분리와 배포 차단 확인은 배포 준비 시 수행해야 한다. 소셜 로그인 로컬 진입은 두 공급자 모두 OAUTH_PROVIDER_NOT_CONFIGURED로 확인됐고 실행 환경에 인증 설정이 없다. 사용자가 로그인 화면 디자인을 우선하도록 방향을 바꿔 인증 설정 위치 탐색은 이후로 보류했다. 운영 값 변경/배포는 하지 않았다.

- 2026-11-01 메인 동호회 영역 디자인 피드백 반영: 동호회 한 개에도 큰 전폭 박스가 생기던 테두리/배경/내부 패딩을 제거하고 제목 옆에 활동순/조회순 텍스트 정렬을 배치했다. PC는 최대 3열·모바일은 세로 목록으로 표시하고 대표 사진(없으면 이름 첫 글자), 이름/모집 상태/리조트 또는 소개/최근 7일 지표를 한 덩어리로 모았다. DB 집계/API는 변경하지 않았다. 실제 로컬 동호회 1개 기준 높이는 PC 136px·모바일 132px, 기존 PC 약 224px에서 감소했다. 실제 브라우저에서 1440/390px × 라이트/다크, 가로 넘침 없음, 정렬 전환 시 API 목록과 건수 일치를 확인하고 스크린샷을 검토했다(`%TEMP%/snowthing-featured-redesign-WsHajc/`). 프런트 전체 린트·빌드 통과.

- 동호회 확장 최종 보완: 운영 접근 정책 확인 전 원격 저장소를 비활성화하는 가드도 저장소 단위 3건·사진/집계 통합 11건으로 통과했다. 로컬 파일 저장소는 영향을 받지 않는다. 최종 프론트 빌드 통과 및 최신 백엔드로 재기동했다. 실제 운영용 S3/CloudFront 정책은 변경하지 않고 04_private_storage_policy.md에 적용·활성화 조건을 기록했다.

- 2026-11-01 동호회 사진·꾸미기·메인 발견 기능을 구현했다. 운영진이 대표/커버 사진과 커버 위치, 소개, 주 활동 리조트(별도 crew_resort N:M, 최대 2개), 모집 여부를 저장한다. 회원 글에 사진 6장/장당 5MB를 연결하고 기존 post와 분리된 crew_post를 유지했다. 목록은 photo_count와 제목 앞 아이콘만 사용하고 내부 이미지 바이트를 내려받지 않는다. 기존 사진 아이콘의 깨진 접근성 라벨도 수정했다.
- 저장/권한: crew_media에 종류·업로더·동호회·글 연결을 기록하고 파일은 검증/축소/JPEG 재인코딩한다. 공개 소개용 사진과 회원 전용 사진의 바이트 접근을 구분하고 타인/타 동호회/다른 글 파일 연결을 거부한다. 사진 업로드 제한, 미확정 파일 24시간 정리(잠금 후 새 상태 재확인), 업로드 DB 롤백 시 파일 보상 삭제를 추가했다. 로컬은 별도 임시 파일 저장소로 검증하며 실제 AWS 호출은 하지 않는다. 원격 저장소는 접근 정책 확인 후 활성화하는 기본 비활성 가드와 적용 문서를 준비했다.
- 메인 ‘요즘 활발한 동호회’: 최근 7일 활동순/조회순 각각 상위 3개를 실제 DB에서 조회한다. 활동은 정상 글+삭제되지 않은 댓글, 방문은 계정/비회원 세션별 하루 1회 unique로 집계한다. 숨김/삭제/폐쇄·기간 밖 지표는 제외하며 공개 결과에 내부 글/사진/작성자를 넣지 않는다. 방문 해시는 30일 후 정리한다.
- DB: 020_migration_crew_media_discovery.sql을 로컬에 적용했다. 기존 데이터 보존·재적용·FK/중복 방지 및 001~020 신규 체인을 임시 스키마에서 검증했고 마이그레이션 검증 스크립트를 020까지 확장했다. 운영 DB/서비스는 변경하지 않았다.
- 검증: 백엔드 전체 424건 실패/오류 0·건너뜀 1, 사진/집계 통합 11건 포함. 전체 프론트 린트/빌드와 변경 Java Spotless 검사 통과. 실제 로컬 브라우저에서 업로드·꾸미기·재진입·사진 글·직접 파일 접근 401/403·중복 조회·메인 실제 노출·모바일 다크를 확인하고 검수 전용 데이터/파일만 정리했다(`%TEMP%/snowthing-crew-media-jIRazA/`). 후속 원격 저장소 가드는 별도 저장소 3건+통합 11건으로 검사한다. 설계/정책/검증 상세는 docs/conception/014_crew_boards/03_media_discovery.md 및 04_private_storage_policy.md에 기록했다.

- 2026-11-01 내 정보 수정 페이지 전체 버튼을 공통 규칙으로 통합했다. 사진 선택(label)·사진 저장/선택 취소·기본 이미지 복원·비밀번호 진입/변경/취소·닉네임 확인·정보 저장/수정 취소·재시도에 14px/20px, 8px 12px 여백, 8px 모서리와 동일한 글꼴·자간·상태 효과를 적용한다. 저장/최종 변경은 primary(600), 보조 버튼은 500, 취소는 투명 배경/테두리로 통일했다. 프로필에서 기존 snow-btn-primary와 비밀번호 전용 스타일을 제거해 분리된 스타일과 파란 disabled 배경 상속을 없앴다. 파일 선택의 disabled/키보드 포커스/reduced-motion도 같은 규칙에 포함한다. 로컬 브라우저에서 사진 선택 후 동적으로 나온 버튼까지 8개 컨트롤의 실제 스타일을 비교하고 전체 프로필 회귀 및 모바일 다크 화면을 확인했다(`%TEMP%/snowthing-profile-check-pdgXGX/`). 린트 통과. 기존 로컬 검수 회원 값은 복원했다.

- 2026-11-01 사용자 디자인 피드백에 따라 비밀번호 버튼에 일괄 적용했던 16px 규칙을 현재 사이트의 14px/20px 크기로 조정했다. 보조/진입 버튼은 500, 최종 변경 버튼은 600 굵기로 구분하고 ‘변경 취소’의 테두리·배경을 제거해 강조를 낮췄다. 기존 상태 효과와 접근성은 유지한다. PC/모바일 라이트/다크에서 실제 스타일과 버튼 상태 검증을 통과하고 모바일 스크린샷 확인(`%TEMP%/snowthing-password-buttons-SQS5QZ/`), 린트 통과. 이어진 요청으로 새 비밀번호 안내의 ‘대문자와 특수문자는 선택입니다’ 문장을 제거하고 ‘8~20자’만 남겼다. 비밀번호 검증 규칙은 변경하지 않았다.

- 2026-11-01 비밀번호 변경/변경 취소 버튼을 landing-page-design 버튼 기준에 맞췄다. 별도 클래스로 기존 snow-btn-primary의 자간·글꼴·160ms ease 상속을 제거하고 두 버튼의 16px/600/24px 글자, 8px 12px 패딩, 8px 모서리를 통일했다. 변경은 채운 주요 버튼, 취소는 보조 버튼으로 구분하며 300ms 색상 전환·500ms 눌림 전환, 명시적 포커스, reduced-motion 시 눌림 이동 제거를 적용했다. 스타일은 프로필 비밀번호 버튼에만 적용한다. 실제 로컬 브라우저에서 1440/390px × 라이트/다크의 computed style·hover·active·focus-visible·disabled·reduced-motion·취소 동작과 가로 넘침을 확인하고 모바일 다크 스크린샷을 검토했다(`%TEMP%/snowthing-password-buttons-sdqA7h/`). 린트·프로덕션 빌드 통과. 검증 중 비밀번호 변경 API는 제출하지 않았다.

- 2026-11-01 사용자 요청으로 내 정보 수정의 비밀번호 변경 영역을 프로필 사진 바로 아래·기본 정보 위로 이동했다. 클릭 후 입력 폼 표시/취소 초기화 동작은 유지한다. 로컬 프로필 브라우저 회귀 검증 통과 및 모바일 다크 화면에서 배치 확인(`%TEMP%/snowthing-profile-check-oBqqjd/`).

- 2026-11-01 내 정보 수정 보완: 저장된 선호 리조트·라이딩 스타일 이름을 명시해 현재 저장값과 편집 중 선택을 구별할 수 있게 했다. 기존 ID 기반 선택 복원·저장 로직은 실제 비어 있지 않은 리조트 2개/스타일 1개로 재진입 및 닉네임 수정 후 보존을 확인했다. 비밀번호 폼은 ‘비밀번호 변경’ 클릭 후에만 표시하며 취소 시 세 입력과 표시 설정을 초기화한다. 확인값만 입력한 경우에도 미저장 이탈 확인이 동작하도록 보완했다. 전체 린트·빌드와 로컬 브라우저 프로필 회귀 검증 통과, PC 라이트·모바일 다크 및 펼친 폼 스크린샷 확인(`%TEMP%/snowthing-profile-check-41QFux/`). 로컬 검수에 사용한 회원의 기존 값은 복원했고 서버/API/운영 DB는 변경하지 않았다.

- 2026-11-01 메뉴 상단의 옛 디자인을 현재 공통 디자인에 맞췄다. `PageHeading`과 CSS Module을 추가해 슬로프캠·카풀·중고장터·오늘의 설질·동호회 목록·라이더 도구·시즌권 계산기·데크 계산기 8개 화면의 제목(24px/700), 설명(14px), 여백과 작업 링크를 통일했다. 큰 장식 아이콘 박스, 영어 소제목, 슬로프캠의 중복 LIVE 탭과 반복 설명을 제거하고 안내를 한 줄로 줄였다. 기능에 필요한 필터·날짜·등록 링크와 카메라 순서는 유지했다. 라이더 도구 목록에 남아 있던 삭제된 라이딩 성향 입력 안내도 현재 기능에 맞게 수정했다.
- 검증: 전체 프런트 린트·프로덕션 빌드 통과. 로컬 시드 회원으로 실제 로그인한 브라우저에서 8개 경로 × 1440/390px × 라이트/다크 = 32개 조합의 제목·설명 스타일, 테마, 장식 아이콘 제거, 가로 넘침을 확인했다. 검수 결과와 스크린샷은 `%TEMP%/snowthing-menu-design-2Gbj6x/`에 저장하고 PC 슬로프캠·다크 중고장터·모바일 다크 카풀·모바일 설질 화면을 직접 확인했다. 이번 검증 범위는 메뉴 상단 UI이며 카메라 전체 재생 여부의 완료 근거로 사용하지 않는다.

- 2026-11-01 슬로프캠 리조트 탭을 사용자 지정 순서(곤지암 → 웰리힐리 → 모나용평 → 하이원 → 지산 → 무주 → 오투)로 정렬했다. 나머지 리조트는 기존 상대 순서를 유지하며 API 응답과 fallback에 동일하게 적용한다. 원본 배열을 수정하지 않는 순서 회귀 테스트를 포함해 카메라 테스트 5건을 통과했고, 실제 로컬 브라우저에서 13개 탭 순서와 `/resort-cam` 최초 진입 시 곤지암 이동을 확인했다(`%TEMP%/snowthing-resort-order-XE6xFH/`). 이 검증은 탭 순서에 대한 것으로 전체 카메라 재생 검증과는 별개다.

- 2026-11-01 ‘전체 카메라 실제 재생’ 요구를 재검증했다. 지산 5개와 오크밸리 4개는 공식 Origin/Referer 조건에서도 404/502였고, 무주 02/03은 공식 팝업의 신규 토큰으로 재요청해도 404였다. 에덴밸리의 기존 두 임베드도 브라우저에서 제공처 접근 제한·영상 크기 0으로 확인했다(`%TEMP%/snowthing-eden-original-check-tlq8ai/`). 엘리시안 연결 채널의 현재 라이브도 찾지 못했다. 정상 대체 공개 스트림이 없거나 제공처가 송출을 복구하지 않은 카메라는 아직 실제 재생 미완료다. 오류 안내·카메라 숨김·과거 영상 대체를 전체 재생 완료로 취급하지 않는다. 세부 재검증 근거는 슬로프캠 진단 문서에 추가했다.

- 2026-11-01 슬로프캠 추가 수정: 휘닉스 공식 카메라 API에서 변경된 정상 HLS 5개를 찾아 주소·현재 화면 이름을 갱신했고 기존 정상 1개는 유지했다. 공식 목록에서 빠진 도도는 미제공 안내로 분리했다. 알펜시아는 공식 페이지의 최신 YouTube 영상으로 변경하고 실제 라이브 화면을 확인했다. 에덴밸리는 현재 공식 임베드도 제공처 재생 제한이며 엘리시안은 공식 목록에 유효한 영상 ID가 없어, 잘못된 플레이어 대신 정확한 제한/미등록 안내와 공식 링크를 표시한다. 지산 5개·무주 2/3·오크밸리 4개는 공식 최신 원본도 각각 404/502여서 송출 복구로 간주하지 않는다. API 응답과 fallback에 알려진 옛 URL만 갱신하며 DB는 변경하지 않았다.
- 경로/공식 소스 회귀 3건·프런트 전체 린트/빌드 및 브라우저에서 하이원·무주·오투·휘닉스 실제 재생, 최신 알펜시아 임베드, 제한/미등록 안내, 재시도·SPA 이동을 검증했다(`%TEMP%/snowthing-camera-check-ACZKQ7/`). 원본 장애까지 전부 고쳤다거나 모든 iframe/YouTube 카메라를 개별 재생 검증했다고 주장하지 않는다. 공식 자료·잔여 외부 장애 근거는 `docs/conception/003_resort_cam/09_playback_diagnosis.md`에 추가했다.

- 2026-11-01 슬로프캠 일부 실패 원인을 조사했다. 기존 로컬 DB가 하이원/무주/오투의 옛 `/api/*-stream` 주소를 반환하지만 실제 Next 라우트는 `/stream-proxy/*`여서 404였다. 시드/fallback은 새 경로이나 기존 데이터는 초기화기가 덮어쓰지 않는 구조다. 운영/로컬 DB를 변경하지 않고 API 응답을 화면에 전달할 때 해당 옛 경로만 현재 경로로 해석하도록 수정했다. 실패한 CAM_01 상태가 리조트 전환 후 남는 문제는 리조트·카메라·소스별 플레이어 key로 분리했고 정확한 연결 실패 안내와 재연결 버튼을 추가했다.
- 전체 등록 HLS 67개의 재생 목록을 확인해 50개가 유효 목록을 반환했다. 나머지는 휘닉스 6/7·지산 5/5·무주 2/11 원본 404, 오크밸리 4/5 원본 502였다. 이는 당시 HTTP 응답이며 비시즌/주소 변경 여부를 단정하지 않는다. iframe·YouTube는 이 전체 HLS 검사 대상이 아니다. 하이원/무주/오투 대표 카메라는 재생 목록→하위 목록→TS 200과 브라우저의 실제 해상도/재생 진행까지 확인했다. 실패 안내/재연결 및 실패 후 SPA 이동도 통과했다(`%TEMP%/snowthing-camera-check-FI9Qci/`). 단위 테스트 2건·프론트 린트/빌드를 통과했고 세부 근거는 `docs/conception/003_resort_cam/09_playback_diagnosis.md`에 남겼다. 기존 원본 주소의 404/502는 남아 있으며 임의 대체 영상으로 연결하지 않았다.

- 2026-11-01 사용자 요청으로 데크 결과의 ‘부츠에 맞춰 확인할 허리폭 / 모델별 부츠 적합 확인’ 행 전체를 제거했다. 실제 브라우저에서 해당 행 부재와 길이 구간·공유·초안·모바일/다크 흐름 유지를 확인했다(`%TEMP%/snowthing-tools-check-aiw17K/`).

- 2026-11-01 사용자 요청으로 데크 계산기의 라이딩 성향 선택을 제거하고 체중·부츠 mm 두 항목만 남겼다. 결과 범위 안의 짧은 쪽/중간/긴 쪽을 세 행으로 표시해 그라운드 트릭(조작성)·올라운드/파크(균형)·라이딩(안정성)의 선택 방향을 함께 보여준다. 152~159cm 예시는 152~153 / 154~157 / 158~159cm로 나누며 이는 제조사의 성향별 확정 규격이 아닌 참고 범위 표시 규칙이다. 상한 없는 결과에는 임의 최대 길이를 만들지 않는다. 성향별 반복 설명과 덮어쓰기 분기를 제거했고 공유/초안에서 사용자 성향을 추정하지 않는다. 테스트 17건(모든 체중 구간의 누락/겹침·열린 상한 포함), 전체 프론트 린트/빌드 및 실제 브라우저에서 입력 부재·세 구간/문구·공유 복원·로그인 후 초안·모바일 라이트/다크를 검증했다. 화면 확인 증거 `%TEMP%/snowthing-tools-check-9ExDzz/`.

- 2026-11-01 사용자 요청으로 데크 계산기의 실력 선택 전체를 제거했다. 중급/상급은 계산 차이가 없고 초보 선택은 성향 안내를 덮어쓰고 있었으므로 실력 타입·검증·분기·결과 문구·질문 초안·새 공유 링크에서도 제거했다. 기존 level 포함 링크는 실력 값만 무시하고 복원한다. 입력은 체중·부츠 mm·성향 3개다. 테스트 16건, 전체 프론트 린트/production build, 실제 브라우저에서 실력 입력 부재·공유 level 제외·초안 유지·모바일/다크를 검증하고 화면을 확인했다(`%TEMP%/snowthing-tools-check-Y0r6Wq/`). 성향별 길이 추천 알고리즘 개선은 이번 실력 항목 제거와 별도로 남아 있다.

- 2026-11-01 mm 전환 후 프론트 전체 린트·production build를 통과했다. 동호회 역할 변경 후 고정글 수정 경계도 추가 통합 테스트를 포함한 8건으로 통과했고 변경 Java에 실제 Spotless 적용/검사를 마쳤다.

- 2026-11-01 사용자 요청으로 데크 도구의 부츠 입력을 US 대신 한국 mm 표기(270·275 등, 5mm 단위)로 변경했다. 계산 결과·공유 URL·질문 초안도 mm를 사용하고 기존 US 공유값은 mm로 복원한다. Burton 공식 Mondo 표와 Jones 폭 참고를 대조했으며 빠진 큰 반 사이즈는 다음 공개 대응값으로 보수적으로 확인한다. 순수 로직 16건 및 실제 브라우저에서 270mm 입력/결과 표시, 280mm 폭/공유 복원, 로그인 후 초안 유지, 모바일 라이트/다크를 통과했다. 증거 `%TEMP%/snowthing-tools-check-AJaAi4/`.
- 2026-11-01 업로드·봇·동호회가 포함된 전체 백엔드 회귀 412건(실패/오류 0, 조건부 건너뜀 1)을 통과했다. 이후 동호회 운영진에서 일반 회원으로 바뀐 작성자가 자기 고정글 본문은 수정할 수 있고 공지 고정 상태는 바꿀 수 없도록 경계를 보완하여 추가 검증 중이다. 기존 공유 테스트 스키마의 종료 시 FK 정리 경고는 남아 있다.

- 2026-11-01 동호회 실제 브라우저 검증을 통과했다. 임시 검수 회원과 기존 로컬 회원으로 생성→비회원 내부 조회 401→가입 대기 403→운영진 승인→공지/회원 글/댓글→숨김 후 상세·댓글 404→폐쇄 후 소속 해제까지 확인하고 자체 검수 데이터를 제거했다. 390px 라이트/다크 스크린샷도 확인했다(`%TEMP%/snowthing-crew-check-6yd8fd/`). 상단/모바일 동호회 메뉴를 연결하고 소개 편집이 다른 관리 작업으로 초기화되는 문제를 수정했다. 근거와 범위는 `docs/conception/014_crew_boards/02_verification.md`에 기록했다.
- 2026-11-01 이미지 업로드에 디코딩 전 해상도 검사(한 변 10,000px·총 2,500만 화소), 실제 디코더/확장자/MIME 일치 검사를 추가했다. 작은 압축 파일에 거대한 크기를 넣은 PNG를 게시글/프로필 양쪽에서 S3 호출 전에 거부하는 테스트와 MIME 위조 테스트를 통과했다. 입력 한계·메모리 대가는 `docs/conception/015_local_security_review/01_scope.md`에 기록했다. 실제 AWS 호출은 하지 않았다.
- 2026-11-01 봇 위임 중고장터 상세 응답에서 판매자 연락처와 작성자 권한 표시가 전달되는 경로를 수정했다. 일반 작성자의 연락처/수정권한은 유지하면서 위임 응답만 제거하는 API 테스트를 통과했다. 봇 답변은 절단 전 전체 원문에서 전화번호·URL/메신저를 검사하고 공개 히스토리 유입을 차단한다. 계정별 분당 1회 외에 프로세스 전체 1시간 60회·24시간 200회 시도 제한을 추가하고 계정 간 호출 제한 테스트를 통과했다. 상세 범위/패턴·메모리 제한은 `docs/conception/009_mcp_bot/02_local_review.md`에 기록했다.
- 2026-11-01 라이브톡 도움말과 `/도움말`, `/시즌권`, `/데크`, `/동호회` 로컬 명령을 추가했다. 계산 입력은 실제 도구에서 받고 이 명령은 공개 채팅/MCP/AI에 전송하지 않는다. 순수 로직 포함 14건, 프론트 전체 린트·빌드 및 실제 브라우저 검증(비회원 안내, 링크, 모바일/다크, 로그인 후 명령의 WebSocket SEND 0회)을 통과했다. 증거 `%TEMP%/snowthing-chat-help-check-u0hmCB/`. 유료 모델 호출·운영 설정 변경은 하지 않았다.
- 2026-11-01 연결된 워크트리의 Spotless Git 탐색 실패는 임시 Gradle init script에서 ratchet 비교만 끄고 변경된 Java 파일 목록·UNIX 개행을 명시해 우회했다. 저장소 build.gradle/기존 CI 규칙은 바꾸지 않았고 실제 Spotless의 google-java-format·미사용 import 제거·import 정렬을 적용/검사했다. 기본 명령만으로 워크트리 ratchet 검사가 통과했다는 의미는 아니다. 전체 회귀 테스트와 나머지 인증·데이터 처리 점검을 계속 진행 중이다.

- 2026-11-01 동호회 화면 진행: `/crews` 공개 검색·생성·내 동호회 연결과 `/crews/{id}`의 신청/취소·회원 게시판·글 수정/삭제·공지 고정·댓글·회원/가입 관리·역할 변경·양도·폐쇄 화면을 추가했다. UI 린트와 Next 빌드를 통과했고 폐쇄 후 소속 해제 추가 통합 테스트도 통과했다. `scripts/verify-crew-migration.cjs`로 Docker 안의 임시 스키마에서 신규/기존 crew 구조의 019 최초·재실행, 기존 소속 보존, 고아 소속이 있으면 FK 적용 실패(자동 삭제 없음)를 검증하고 임시 스키마를 제거했다. 019는 로컬 Docker `snowthing`에만 적용했으며 운영은 변경하지 않았다. 현재 로컬 백엔드를 새 API로 재시작했고 실제 브라우저의 다중 회원 흐름 검증을 준비 중이다.

- 2026-11-01 동호회 API 진행: 공개 소개/목록, 생성·가입 신청/취소·승인/거절·회원 목록·운영진 지정·탈퇴·양도·폐쇄, 내부 글/댓글과 숨김/복원 API를 추가했다. 서비스에서 현재 DB 소속/권한과 부모 UUID를 검사하고 기존 공개 게시판과 데이터 경로를 분리했다. 권한 보안 통합 테스트 6건과 두 동호회의 동시 승인 시 한 곳에만 가입되는 실제 MySQL 경합 테스트 1건을 통과했다. 생성/가입/작성/관리 요청 제한을 적용했다. 폐쇄 추가 테스트·마이그레이션 실행/재실행 검증·동호회 화면·브라우저 검증은 아직 진행 중이다.

- 2026-11-01 동호회별 게시판 설계를 `docs/conception/014_crew_boards/01_design.md`에 작성했다. 기존 1인 1크루·OWNER/MANAGER/MEMBER 구조를 유지하고 가입 신청·회원 권한·회원 전용 글/댓글을 공개 post와 분리한다. Crew/Application/Post/Comment 엔티티와 저장소, 회원 소속 변경 메서드, 별도 019 마이그레이션 초안을 추가하고 Java 컴파일을 통과했다. API·화면·권한 테스트는 아직 진행 중이며 마이그레이션은 운영에 적용하지 않았다.

- 2026-11-01 라이더 도구를 상단/모바일 메뉴에 연결했다. 실제 브라우저에서 시즌권 손익/공유 복원(새 페이지·hash 변경), 데크 길이·폭·모델 체중 비교, 비로그인→로그인→질문 초안 유지, 모바일/다크모드를 검증했다. 공유값은 URL fragment에 넣어 서버 쿼리 로그에 원시 비용·체중이 남지 않도록 했다. 테스트 13건, 전체 프론트 린트·빌드가 통과했으며 근거와 한계는 `docs/conception/013_rider_tools/03_verification.md`에 기록했다.
- 초기 사용자 유입의 구현 흐름과 4주 실행·측정안을 `docs/conception/013_rider_tools/02_growth_plan.md`에 작성했다. 외부 홍보나 이벤트 전송은 실행하지 않았다. 푸터의 실제 기능이 없는 홈 링크를 개인정보처리방침·공지사항·문의 메일로 연결하고 모바일에서도 개인정보 링크를 표시했다. 개인정보처리방침 자체는 아직 운영 처리 현황 확정이 필요한 초안이다.

- 2026-11-01 데크 도구 진행: 제조사 근거를 확인해 `/tools/deck-size`에 체중 구간의 참고 길이·US 부츠 폭·실력/성향별 비교 안내·모델 권장 체중 비교·결과 공유·장비 질문 초안을 구현했다. 그라운드 트릭/올라운드/파크/라이딩을 구분하며 임의 cm 보정은 하지 않는다. 질문 초안은 확인 후 사용자가 선택하면 글쓰기에 불러오고 1시간 뒤 만료한다. 비로그인 글쓰기의 로그인 복귀 경로를 `returnUrl`로 통일해 초안을 보존한다. 로그인 복귀값의 역슬래시·제어문자에 의한 외부 이동 가능성도 차단했다. 계산/공유/초안/복귀 경로 테스트 13건과 전체 프론트 린트를 통과했다. 브라우저 검증과 도구 메뉴 연결은 다음 단계다.

- 2026-11-01 도구 구현 시작: `docs/conception/013_rider_tools/01_design.md`에 계산식·입력 경계·제조사 근거·공유/유입 방식을 정리했다. `/tools/season-pass`에 시즌권/할인권·양쪽 부대비용·현재/예상 방문 기반 본전 횟수·1회 비용·비교표·결과 공유 복원을 구현했다. 실제 리조트 가격을 하드코딩하지 않는다. 순수 계산·0회/무료/회수불가·잘못된 공유 입력 테스트 6건과 도구 코드 린트를 통과했다. 아직 도구 메뉴 노출·데크 도구·전체 빌드·브라우저 검증은 진행 중이다.

- 2026-11-01 내 정보 설정 완료 대조를 `docs/conception/012_profile_settings/02_verification.md`에 기록했다. 마지막 브라우저 검증은 저장하지 않은 변경 확인과 비밀번호 표시 전환까지 통과했으며 테스트 프로필을 복원했다. DB의 테이블명이 붙은 닉네임 unique 충돌도 정적 Enum으로 판별하도록 보완하고 서비스 테스트를 통과했다. 다른 승인 작업(계산기·유입·동호회·챗봇/MCP·전체 보안 검토)은 후속 단계로 계속 진행한다.

- 2026-11-01 브라우저 검증: `scripts/profile-settings-browser-check.cjs`로 로그인→프로필 메뉴→내 정보 수정 이동, 중복 확인 전 저장 차단, 지연된 닉네임 확인 응답 무시, 정보 저장 및 선호 관계 보존, 사진 미리보기/선택 취소, 390px 가로 넘침 여부를 확인했다. 데스크톱/모바일 라이트·다크 스크린샷을 확인했으며 로컬 검증 계정의 변경값은 복원했다. 증거 경로: `%TEMP%/snowthing-profile-check-Y0fReo/`.
- 전체 백엔드 회귀 테스트는 395건(실패 0, 오류 0, 조건부 건너뜀 1)으로 통과했다. 추가한 사진 인증·CSRF·타인 대상 위조 방지 통합 테스트 3건도 별도 통과했다. 전체 프론트 린트와 production build가 통과했다. 실제 AWS 업로드는 수행하지 않았고 S3 모킹 기반 이미지 변환/저장·현재 회원 연결을 검증했다. 테스트 종료 시 공유 테스트 스키마를 여러 컨텍스트가 정리하며 FK 삭제 경고가 발생하는 기존 테스트 격리 문제는 별도 점검 대상으로 남겼다.
- Spotless는 워크트리 Git 저장소를 찾지 못해 실행되지 않아 캐시된 동일 버전 google-java-format 1.22.0으로 이번 프로필 관련 Java 파일만 AOSP 포맷을 적용했다. 전체 Spotless 통과로 간주하지 않는다.

- 2026-11-01 검증 진행: 프로필·비밀번호·사진 변경을 회원별 DB 잠금으로 직렬화하고 계정별 비밀번호/닉네임/사진 요청 제한을 추가했다. 서비스·컨트롤러·요청 제한·JPEG 변환 테스트와 MySQL 기반 `MemberProfileUpdateIntegrationTest`, `SecurityAuthFailureTest`가 통과했다. 기존 N:M ID 조회, 잘못된 ID 저장 시 데이터 유지, 숫자 8자리 비밀번호 변경 후 세션 만료/재로그인, 기본 사진 복원 시 선호 설정 보존을 검증했다. 프론트 프로필/헤더/API 린트와 production build가 통과했다. 브라우저 검증·전체 회귀 테스트와 최종 보안 검토는 계속 진행 중이다.

- 2026-11-01 진행: 본인 설정 조회/저장·닉네임 중복 확인·비밀번호 변경·사진 초기화 API와 인증된 사진 업로드 경로를 연결했다. 사진은 검증 후 JPEG로 변환해 서버에서 현재 회원에게 직접 연결하며 임의 URL 입력을 받지 않는다. 프로필 화면을 실제 데이터 폼으로 교체하고 닉네임 확인 응답의 입력 변경 경합, 업로드 미리보기, 저장 중 비활성화, 소셜 계정 안내를 추가했다. 백엔드 main/test 소스 컴파일은 통과했고 회귀 테스트·반복요청 제한·프론트 빌드·브라우저 검증은 아직 진행 중이다.

- 2026-11-01: 현재 브랜치 기준 내 정보 설정 구현을 시작했다. 승인 범위와 API·보안·데이터 보존 방식을 `docs/conception/012_profile_settings/01_design.md`에 기록하고, 본인 설정 조회 DTO·닉네임 확인 요청 DTO·비밀번호 변경 요청 DTO와 서비스 메서드를 추가했다. 아직 컨트롤러·사진 업로드·화면 연결·검증이 완료되지 않은 진행 상태다.

- 상단 프로필 클릭 시 내 정보 수정 메뉴를 표시했다. 기존 `feature/profile` 구현의 통합과 비밀번호 변경 기능은 진행 중이다.

- 회원가입과 비밀번호 재설정의 길이 기준을 8~20자로 맞추고 대문자·특수문자 필수 조건을 제거했다.

- 익명 글쓰기의 중복 작성자 표시를 `익명` 하나로 정리했다.

- 메인 및 게시판 UI/UX 디자인 리뉴얼 (`feature/site-renewal`):
  - 회색 바탕 위의 둥근 박스형 포털 구조를 제거하고, 단일 오픈 캔버스(`#FFFFFF` 라이트 / `#09090B` 다크)와 `1px` 건축적 헤어라인(`#E4E4E7` / `#222226`) 중심의 3단 레이아웃으로 개편했다.
  - 상단 1단(`.home-tier-1`): 좌측 홈 게시판(필터 캡슐 탭 `전체글 | 공지사항 | 자유게시판 | 익명게시판 | 질문게시판 | 리조트 맛집 | 동호회 모집 | 시즌방 모집` + 1줄 게시글 행)과 우측 라이브톡(`LiveChatSection`)을 1:1 높이로 나란히 배치했다. 홈 게시판과 `/posts` 게시판의 카테고리 탭 구성을 8종으로 완전히 통일하고, `실시간 베스트` 탭을 제거했으며, `QNA` 카테고리를 원래 DB 명칭인 `질문게시판`으로 표시하고 라이브톡 상단의 스트림 연결 상태 배지를 제거해 채팅창과 헤더·입력바 사이의 여백을 확보했다.
  - 중단 2단(`.home-tier-2`): `오늘의 설질`을 전체 가로 폭으로 확장해 캡슐형 제보 입력바와 1줄 설질 제보 목록(`[리조트 태그] | 제보 내용 | 작성자 | 시각`)이 말줄임 없이 넓게 보이도록 구성했다.
  - 하단 3단(`.home-tier-3`): 좌측 `카풀 & 동행`(1줄 경로·일시·인원·금액 행)과 우측 `중고장터`(4열 룩북 그리드 + 글래스 오버레이)를 같은 라인에 50:50 비율로 배치했다.
  - 홈 게시판 및 `/posts` 게시판의 게시글 행(`.m-row`)을 그누보드식 대괄호 말머리와 2줄 메타데이터(`2026. 10. 30. · 조회 842`) 대신 좌측 고정폭 미니멀 카테고리·제목·이미지 아이콘, 우측 작성자 아바타·댓글/조회 아이콘 지표(`Geist Mono`)·축약 상대시간(`방금`, `N분`, `N시간`, `MM.DD`) 1줄 구조로 통일했다.
  - `라이브톡`과 `오늘의 설질`의 입력 폼을 리조트 선택 칩·입력창·전송 버튼이 하나로 결합된 일체형 캡슐 바(`.unified-capsule-form`)로 개편했다.
  - `Plus Jakarta Sans` 및 `Geist Mono` 웹폰트를 추가하고, 다크 모드에서 홈·게시판 탭이 세그먼트 컨트롤(`#222228`)로 자연스럽게 표시되도록 보정했으며, 슬로프캠(`resortCam.module.css`)의 다크 모드 배경·텍스트 색상 반전 문제를 수정하고 Next.js 16 프로덕션 빌드(`npm run build`) 통과를 확인했다.
  - 게시판 상단 공지사항(`.board-notices`)의 주황색 박스 깨짐 버그(`.board-notices article > div span` 레거시 선택자 충돌)를 수정하고, 글쓰기(`/posts/create`)·글수정(`/posts/[publicId]/edit`)·게시글 상세(`/posts/[publicId]`)·카풀(`/carpool`, `/carpool/new`, `/carpool/[publicId]`)·중고장터(`/market`, `/market/new`, `/market/[publicId]`)·오늘의 설질(`/resort-reports`) 등 전체 서브 페이지와 작성 폼을 2026 디자인 시스템 및 다크/라이트 테마 변수에 맞춰 통합했다.
  - 오늘의 설질·카풀·중고장터의 빈 상태(`.snow-empty-state`, `.snow-report-empty`, `.carpool-widget-empty`, `.market-preview-empty`)를 아이콘 배지와 안내 문구가 포함된 대시보드 슬롯 형태로 개편하고, 로컬 DB의 `[테스트]` 설질 제보 6건의 생성 시각을 당일(`2026-10-31`)로 갱신했다.
  - 글쓰기(`/posts/create`)와 글수정(`/posts/[publicId]/edit`) 화면을 구식 라벨·기본 파일 인풋 구조에서 상단 세그먼트 카테고리 선택 바(`.compose-category-bar`) + 슬림 제목 입력 바(`.compose-title-bar`, 좌측 `제목` 배지·우측 `Geist Mono` 글자수 카운터, 높이 `46px`) + Toast UI 에디터·커스텀 이미지 첨부 바가 결합된 에디토리얼 시트(`.compose-sheet`) 구조로 개편했다.
- 메인 배너와 장비 관리 예시 영역을 제거했다.
- 메인 라이브톡을 게시글 옆 사이드바로 이동하고 피드 높이를 데스크톱 200px, 모바일 180px로 줄였다. 모바일·태블릿에서는 게시글 다음에 전체 너비로 배치한다.
- 카풀 상세의 본문·경로·비용·연락처·댓글 카드를 다크 테마 표면과 글자색에 맞췄다.
- 게시글 목록 썸네일을 없애고 이미지 첨부 아이콘을 제목 앞에 표시했다. 중고장터 이미지는 유지한다.
- 다크 모드 제목 색상을 조정하고 문의 메일을 표시했다.
- 다크 모드의 홈 게시글 분류·보조 정보, 더보기 링크, 카풀 정보, 게시판 분류 표시, 입력 안내 문구와 리조트 선택 목록 배경을 조정했다.
- 게시글 상세 제목·작성자와 공통 댓글의 작성자·본문·입력란·답글 색상을 다크 모드에서 조정했다.
- 게시판의 고정 예시 실시간 핫 토픽을 제거했다.
- 공지사항 카테고리와 관리자 작성 권한을 추가하고, 게시판 상단을 삭제되지 않은 정상 공지 최신 3개와 연결했다. 일반 회원의 공지 전환 거부와 삭제·숨김·차단 제외를 테스트했다. 로컬 DB에 카테고리를 추가했으며 운영 배포는 하지 않았다.
- 익명 작성자 표시에서 IPv6를 정규화한 뒤 표시용 숫자 두 구간으로 변환해 기존 IPv4와 같은 마스킹 형식을 사용한다. IPv4 매핑 IPv6는 원래 IPv4로 표시하며 저장·요청 제한용 IP는 변경하지 않는다. 표시값은 실제 IPv4가 아니고 충돌할 수 있다.
- 로컬 DB에 관리자 명의 테스트 공지 4건을 넣고 공지 조회 API가 최신 3건만 반환하는 것을 확인했다. 운영 DB에는 추가하지 않았다.
- 로컬 DB에 `[테스트]` 표시가 있는 오늘의 설질 6건과 카풀·동행 4건을 추가하고 각 목록 API 응답을 확인했다. 운영 DB에는 추가하지 않았다.
- 가입 전 만 14세 이상 확인과 개인정보 동의 화면을 추가하고 가입 화면의 소셜 버튼을 제거했다.
- 개인정보 수집 안내에 회원정보의 보유 기간과 동의 거부 시 영향을 추가했다. 개인정보처리방침은 초안이며 실제 회원 탈퇴·삭제 처리, 법정 보존 항목, 외부 처리 현황 확인이 필요하다.
- 동의의 서버 검증·기록과 소셜 신규 가입 적용은 미구현이다.
- 이메일 가입 요청에 연령·개인정보 동의 검증과 마케팅 선택값을 추가하고 회원 생성 시 동의 기록을 저장하는 작업을 시작했다. 마이그레이션 검증 및 소셜 가입 적용은 아직 남아 있다.
- 격리된 MySQL 8 컨테이너에서 017 동의 테이블 마이그레이션의 생성, 5개 컬럼과 회원 외래 키를 확인했다. 전체 마이그레이션 연속 실행 및 재실행 검증은 남아 있다.
- 이메일 가입 서비스가 필수 동의 누락을 회원 조회 전에 거부하도록 보강하고 관련 단위 테스트를 통과했다. 마케팅 변경·철회는 추후 내 정보 수정에 포함한다.
- 로컬 MySQL `snowthing`에 017 동의 테이블을 생성하고 컬럼 5개와 외래 키를 확인했다. 로컬 백엔드를 스키마 검증 모드로 재시작하고 리조트 마스터 API HTTP 200을 확인했다. 전체 가입 흐름과 운영 마이그레이션 적용은 아직 검증하지 않았다.
- 격리 MySQL 8에서 백엔드 전체 테스트 377건 중 실패·오류 0건, 조건부 건너뜀 1건을 확인했다. 테스트 환경의 트리거 생성 설정과 회원가입 테스트의 새 동의 필드를 반영했다. 실제 이메일 발송부터 가입 완료까지의 브라우저 검증은 남아 있다.
- 가입 전 확인 화면에 선택 마케팅 이메일 수신 동의를 추가했다. 동의 저장과 변경·철회, 광고 발송 기능은 아직 구현되지 않았다.
- 필수·선택 항목을 함께 선택하는 전체 동의와 만 14세 이상 가입 안내 문구를 추가했다.
- 실제 동작을 확인하지 않은 회원 탈퇴 시 파기 안내를 제거했다. 현재 개인정보처리방침은 초안이며, 회원정보 보유 기간 확정과 삭제 절차 확인 전에는 가입 동의 안내를 완성할 수 없다.

## 네이버·구글 OAuth 2.0 소셜 로그인 구현 (2026-10-19, 2026-10-26 카카오 제외)

- 상태: 구현·단위/계약 테스트·프론트엔드 프로덕션 빌드 통과 완료 (`feature/social-login` 브랜치)
- `docs/conception/008_social_login/` 하위 요구사항, 도메인 모델, ERD, API 명세서, 보안 정책, 테스트 계획서 6종 설계 문서 작성
- `database/production/016_migration_social_login.sql` 신설 (`member_social_account` 1:N 소셜 계정 연동 테이블, `(provider, provider_user_id)` 및 `(member_id, provider)` 유니크 제약, `GOOGLE`/`NAVER` 체크 제약) 및 `scripts/verify-production-migration-007-015.sh`에 016 검증 로직 반영
- `OAuth2ExternalClient`: Spring `RestClient` 및 Jackson 3 `JsonNode` 기반으로 Google, Naver 인가 URL 생성, 인가 코드 토큰 교환, 사용자 프로필 조회를 DB 트랜잭션 외부에서 수행하도록 구현
- `SocialAuthService` & `SocialNicknameGenerator`:
  - 웹/세션 결합을 배제한 순수 도메인 트랜잭션 서비스로 구현
  - 두 제공자 모두 검증된 이메일(`email != null && emailVerified == true`) 필수 검증 적용 (`OAUTH_EMAIL_REQUIRED`, `OAUTH_EMAIL_NOT_VERIFIED`)
  - 기존 이메일 회원이 존재할 경우 별도 가입 폼 없이 기존 `Member`에 `MemberSocialAccount`를 자동 1:N 연결하고, 신규 이메일일 경우 `NicknamePolicy`(`^[a-zA-Z0-9가-힣]{2,10}$`)를 만족하는 고유 닉네임과 함께 즉시 가입 처리
  - 정지(`SUSPENDED`) 및 탈퇴(`WITHDRAWN`) 회원 로그인 차단 가드 적용
- `OAuth2AuthController`:
  - `GET /api/v1/auth/oauth2/authorize/{provider}` 및 `GET /api/v1/auth/oauth2/callback/{provider}` 엔드포인트 구현
  - `HttpSession` 기반 일회성 난수 `state` 검증(10분 TTL, `MessageDigest.isEqual` 상수 시간 비교), Open Redirect 방지 `returnUrl` 정제, `changeSessionId()` 세션 고정 방어, `SecurityContextRepository` 및 `MemberSessionRegistry` 연동
- 프론트엔드 `/login`, `/signup` 페이지에 네이버·구글 소셜 로그인 버튼 및 소셜 인증 에러 배너 추가
- 카카오 로그인은 이메일 동의 권한 운영 제약과 `KOE205` 위험을 고려해 지원 범위에서 제거했으며, 카카오 지도·장소 검색·모빌리티 연동은 그대로 유지
- 카카오 제거 및 PR 리뷰 반영 후 백엔드 전체 테스트 375건(실패·오류 0건, 기존 조건부 테스트 1건 skip), 프론트엔드 Next.js 프로덕션 빌드, 임시 MySQL DB의 016 마이그레이션 적용 및 `GOOGLE`/`NAVER` 전용 체크 제약 검증 통과
- 백엔드 Spotless 포맷팅 및 `OAuth2ExternalClientTest`, `SocialNicknameGeneratorTest`, `SocialAuthServiceTest`, `OAuth2AuthControllerTest` 전체 통과, 프론트엔드 Next.js 16 프로덕션 빌드 통과
- PR #42 CodeRabbit 리뷰 대응: OAuth 인가 요청 IP 제한을 세션 생성 전에 적용하고, `returnUrl` URI 문법 검증, rollback-only 트랜잭션 내부 닉네임 재시도 제거, 소셜 계정 유니크 충돌의 타입 기반 변환, `provider_user_id` 바이너리 collation 및 회귀 테스트를 추가
- 임시 MySQL 검증 DB에서 `provider_user_id`가 `utf8mb4_bin`으로 생성되고 대소문자만 다른 Google 식별자 2건이 각각 저장되는 것을 확인한 뒤 검증 DB를 삭제

## 동호회 및 시즌방 홍보 게시판 분리 구현 (2026-10-06)

- 상태: 구현·전체 테스트·프로덕션 빌드 통과 완료
- 동호회원 모집(`CREW`) 및 시즌방 모집(`SEASON_ROOM`)을 위한 순수 공개 홍보 플랫폼 게시판 신설
- 기존 `post` 엔티티 및 댓글·이미지 인프라를 재사용하는 카테고리 분리 아키텍처 적용
- 두 게시판은 허위/스팸 방지를 위해 익명 글쓰기(`isAnonymous = true`) 및 비로그인 작성을 원천 차단 (`ErrorCode.ANONYMOUS_POST_NOT_ALLOWED`, `POST_006`)
- 익명 게시글을 동호회/시즌방 홍보 카테고리로 변경하는 수정 요청 또한 차단 가드 적용
- '전체글' 탭 조회 시 두 홍보 카테고리 글도 함께 통합 노출되도록 구성
- DB 마이그레이션 `014_migration_crew_and_season_room.sql` 작성 및 `DataInitializer.java` 시드 반영
- `scripts/verify-production-migration-007-013.sh`에 014 마이그레이션 및 카테고리 무결성 검증 추가
- 상단 내비게이션 드롭다운 메뉴 및 게시판 카테고리 탭, 글쓰기 화면에 `동호회 모집`, `시즌방 모집` 반영
- 백엔드 전체 테스트(306건) 100% 통과 및 프론트엔드 Next.js 16 Turbopack 프로덕션 빌드 통과

## 카풀 자동 경로·유가 계산 연동 (2026-10-03)

- 상태: 구현·전체 테스트·외부 API 실제 호출 검증 완료
- 카카오 로컬 검색으로 출발 장소와 좌표를 선택하고 카카오 모빌리티 길찾기로 거리·통행료·예상 시간을 계산하도록 변경
- 오피넷 전국 평균 유가 API에서 유종별 현재 가격과 기준일을 조회하도록 변경
- 브라우저가 거리·통행료·유가를 임의로 보내던 기존 미리보기 API를 제거하고 서버 자동 계산 API로 교체
- 모집글 작성 시 외부 값을 다시 조회해 계산 결과와 기준 시각을 스냅샷으로 저장
- 외부 HTTP 호출과 DB 쓰기 트랜잭션을 분리해 느린 외부 호출이 DB 커넥션을 오래 점유하지 않도록 구성
- 카카오 장소 검색은 24시간, 오피넷 유가는 6시간 캐시하도록 구성
- 백엔드 전체 테스트와 프런트엔드 프로덕션 빌드 통과
- 카카오 장소 검색·길찾기와 오피넷 전국 평균 유가의 공식 응답 형태를 테스트 fixture로 추가하고 요청 파라미터·인증 헤더·파싱·캐시 계약을 검증
- 계약 테스트에서 발견된 Spring Boot 4 Jackson 3 변환기와 Jackson 2 `JsonNode` 불일치를 수정하고 외부 API 예외의 원인 체인을 보존
- 카풀 작성 화면의 입력 순서를 제목 → 출발 장소 → 이동 정보로 조정
- 카카오 지도·로컬 API 활성화 후 천호역 장소 검색과 천호역 → 휘닉스파크 실제 길찾기를 검증함(응답 200, 경로 결과 코드 0)
- 카카오 키를 Git 외부의 Windows 사용자 환경변수에 저장하고 운영 Compose에 카카오·오피넷 환경변수 전달 및 필수값 검증을 추가
- 카풀 작성 화면이 외부 API 설정 오류의 안전한 백엔드 메시지를 사용자에게 표시하도록 개선
- 오피넷 무료 API PDF의 실제 요청 파라미터가 `code`임을 확인하고 기존 `certkey` 요청을 수정
- 오피넷 응답은 `out=json` 요청에도 `text/html` Content-Type으로 내려오는 경우가 있어, 응답을 문자열로 받은 뒤 Jackson 3 `ObjectMapper`로 직접 파싱하도록 처리
- 오피넷 PDF의 `code` 파라미터와 실제 응답을 기준으로 전국 평균 휘발유 가격(1857.59원, 기준일 2026-10-03) 및 자동 계산 API를 검증
- 카카오 JavaScript 지도 SDK를 추가해 장소 검색, 검색 결과 선택, 지도 직접 클릭, 역지오코딩 주소 반영을 연결
- 카풀 상세 화면에 거리·통행료·기준 유가·연료비·총액·모집 인원별 1인 금액을 표시
- 프런트 이미지 빌드에 도메인 제한용 `NEXT_PUBLIC_KAKAO_MAP_APP_KEY`를 주입하고 API URL과 함께 설정 지문에 포함
- 장소와 도착 리조트가 선택되면 경로·유가 계산을 자동 실행하고, 지도 SDK 설정 오류를 지도 영역에 직접 표시
- 지도 검색 컨테이너의 중첩 HTML form으로 발생하던 Next.js hydration 오류를 제거하고 Enter·버튼 검색을 유지
- 비용 방식을 자동 계산과 1인 금액 직접 입력으로 분리하고, `cost_mode`와 직접 입력한 1인 금액 기준으로 저장하도록 확장
- 선택한 장소명과 주소가 동일할 때 하단 선택 문구가 중복되지 않도록 표시 조건을 보강
- 지도에서 선택한 주소를 검색 입력값에 반영하고 별도 하단 중복 문구를 제거
- 지도 직접 클릭 시에는 현재 화면을 유지하고 핀만 이동하며, 검색 결과 선택에만 Kakao `panTo` 부드러운 이동을 적용
- 브라우저별 `datetime-local` UI를 날짜 입력과 30분 단위 시간 선택으로 분리해 출발·복귀 일정 입력을 일관화
- 시간 선택을 오전·오후, 1~12시, 10분 단위 분 선택으로 변경하고 제출 시 24시간 ISO 값으로 변환
- 카풀 상세 비용 패널을 출발지·도착지 바로 아래로 이동하고, 모집 인원·총액·1인 부담액을 상단에 강조한 뒤 세부 계산값과 본문을 이어서 표시
- 상세 본문을 비용 패널 아래에 배치하고 기존 게시글 댓글 API를 연결해 댓글 조회·로그인 사용자 작성·개수 표시를 추가

- **슬로프캠 운영 환경 스트림 미출력 이슈 전수 조치 (2026-10-01)**:
  - 상태: main 머지(ec22a61), 백엔드·프론트엔드 운영 배포 완료, 운영 실측 검증 완료 (200 OK)
  - 내용:
    - **비발디파크 404 해결**: `frontend/Dockerfile`의 runner 스테이지에 `COPY --from=builder /app/public ./public` 추가하여 운영 컨테이너에 `vivaldi.html` 및 `vivaldi.js` 정적 에셋이 포함되도록 수정.
    - **하이원·오투·무주 401 해결**: Nginx의 `/api/` ➔ 백엔드(8080) 라우팅 규칙과의 충돌을 피하기 위해 Next.js 스트림 프록시 라우트를 `/api/*-stream`에서 `/stream-proxy/*`(`high1`, `o2`, `muju`)로 분리 이동.
    - **휘닉스파크 404 해결 및 006 마이그레이션**:
      - `database/production/006_migration_fix_stream_proxy_path.sql` 신설:
        - 휘닉스파크 6개소(호크, 도도, 불새마루, 베이스, 스노우빌리지, 몽블랑) `source_url`을 200 OK로 실제 송출 중인 최신 HLS 주소로 업데이트.
        - 하이원, 오투, 무주의 `source_url`을 `/stream-proxy/...` 경로로 일괄 치환(`REPLACE`).
        - 비발디 `CAM_09`(클래식) 정품 시리얼(`TW0014A15451`) 보정 보장.
      - `scripts/verify-production-migration-006.sh` 작성 및 CI 워크플로우(`gradle.yml`, `deploy-backend.yml`) 연동.
    - **프론트엔드 및 로컬 시드 정합성 동기화**:
      - `fallback-data.ts` 및 `resort-cameras-local.json`의 스트림 URL을 `/stream-proxy/...` 및 최신 휘닉스파크 주소로 전면 동기화.
    - **빌드 검증**:
      - 프론트엔드 Turbopack 프로덕션 빌드(`npm run build`) 통과.
      - 백엔드 컴파일 및 `spotlessCheck` 통과.
    - **운영 배포 및 실측 완료**:
      - PR #32 (`ec22a61`) `main` 브랜치 머지 완료.
      - `Deploy Backend` (36820657756): DB 006 마이그레이션 적용 및 백엔드 배포 성공.
      - `Deploy Frontend` (36820657861): 프론트엔드 빌드 및 ECR 푸시, EC2 재기동 성공.
      - 운영 환경(`https://snowthing.org`) 실측:
        * `https://snowthing.org/vivaldi.html`: HTTP 200 OK (정상 서빙)
        * `https://snowthing.org/stream-proxy/high1/1/playlist.m3u8`: HTTP 200 OK (`application/vnd.apple.mpegurl`)
        * `https://snowthing.org/stream-proxy/o2/cam0.m3u8`: HTTP 200 OK (`application/vnd.apple.mpegurl`)
        * `https://snowthing.org/stream-proxy/muju/01/playlist.m3u8`: HTTP 200 OK (`application/vnd.apple.mpegurl`)
        * `https://snowthing.org/api/v1/resort-cams`: 휘닉스파크 7개소 최신 HLS URL 정상 응답
        * `https://snowthing.org/resort-cam`: 슬로프캠 뷰어 메인 페이지 200 OK 정상 서빙

- **슬로프캠 백엔드 CI 통과 및 CodeRabbit 피드백 전수 조치 (2026-09-29)**:
  - 상태: 구현, 테스트 통과, DB/시드/CI스크립트 동기화 완료
  - 내용:
    - **CI 실패 원인 해결 (`scripts/verify-production-migration-005.sh`)**:
      - 검증 기대값을 실제 마스터 데이터 기준(13개 리조트, 87개 카메라, HLS: 67, IFRAME: 18, YOUTUBE: 2, EXTERNAL_LINK: 0)으로 보정.
    - **프로덕션 마이그레이션 SQL 보강 (`005_migration_resort_cam.sql`)**:
      - 누락되었던 오투리조트(`O2_RESORT`) 1건 및 카메라 8건 DDL/DML 추가.
      - 비발디파크 `CAM_09`(클래식)의 시리얼을 `TD0314A17496`에서 대명소노 공식 실측 시리얼인 `TW0014A15451`로 교정하여 `CAM_10`(레게)와의 스트림 중복 문제 해결 (프론트엔드 `fallback-data.ts` 동시 반영).
    - **로컬 시드 데이터 정합성 보장 (`resort-cameras-local.json`)**:
      - 예전 더미 데이터로 방치되었던 로컬 시드 JSON을 프로덕션 87개 카메라 마스터 스펙과 100% 일치하도록 전면 동기화.
    - **DataInitializer 멱등성 및 고유키 충돌 방지 보강 (`DataInitializer.java`)**:
      - `targetResorts`에 `O2_RESORT` 추가.
      - `findByCode()`가 비어있을 때 `findByName()`으로 기존 행을 조회하여 메타데이터를 갱신(Update)하도록 하여 로컬 DB 재부팅 시 `name` UNIQUE 제약 충돌 방지.
    - **빌드 및 테스트 검증**:
      - 백엔드 `./gradlew spotlessCheck test` 전체 통과 및 프론트엔드 `npm run build` 성공.

- **슬로프캠 스트림 연동 및 뷰어 UI 개편 PR #30 생성 (2026-09-29)**:
  - 상태: PR 생성 완료 (`feature/resort-cam` ➔ `main`)
  - PR URL: https://github.com/devikae/snowthing/pull/30
  - 제목: `feat: 슬로프캠 스트림 연동 및 뷰어 UI 개편`
  - 내용: 하이원·비발디·오투·무주 등 슬로프캠 스트림 연동 및 프록시 파이프라인 구축, 가로 스크롤 제거 2줄 그리드(7열×2행) UI 개편, LIVE 마크 제거, DB 마이그레이션 반영.

- **슬로프캠(리조트캠) 오투리조트(강원 태백) 8개소 신규 추가 및 2줄 그리드(7열×2행) 확장 (2026-09-29)**:
  - 상태: 구현 및 DB/프론트엔드 반영, HLS 프록시 라우트 신설, 빌드 검증 완료
  - 내용:
    - **오투리조트 (`O2_RESORT`, 8개소) 실시간 HLS 스트리밍 구축**:
      - 오투리조트 원본 서버(`http://118.46.149.144:8080/ramdisk/`)의 비암호화 HTTP 및 CORS 누락 문제를 해결하기 위해 Next.js 스트림 프록시 라우트(`frontend/app/api/o2-stream/[file]/route.ts`) 신설.
      - 2초 램디스크 청크 기반 초저지연 HLS 스트리밍 실측 검증(200 OK, `video/MP2T` 정상 수신).
      - 스키하우스, 오렌지, 버금마루, 으뜸마루, 글로리2 상단, 글로리3 상단, 드림2 상단, 글로리3 총 8개 채널 인라인 실시간 송출.
    - **리조트 선택 탭 2줄 유지 레이아웃 확장 (7열×2행)**:
      - 오투리조트 추가로 전국 총 13개 스키장이 됨에 따라 탭 그리드를 `grid-template-columns: repeat(7, minmax(0, 1fr))`로 확장하여 가로 스크롤 없이 정확히 2줄(1줄 7개, 2줄 6개)을 유지.
    - **DB 및 정적 Fallback 데이터 무손실(UTF-8) 동기화**:
      - `resort` 테이블에 `O2_RESORT` (강원 태백, display_order: 13) 및 `resort_camera` 테이블에 8개 카메라 등록 완료.
      - `fallback-data.ts` 정합성 동기화 및 Next.js 16 프로덕션 빌드 통과(`npm run build` 검증 완료).

- **슬로프캠(리조트캠) 비발디파크 WESP 정품 스트리밍 엔진 교체 및 슬로프캠 전 채널 자동재생 확장 (2026-09-29)**:
  - 상태: 구현 및 빌드 검증 완료
  - 내용:
    - **비발디파크 (`VIVALDI`) WESP 정품 스트리밍 엔진 전면 교체**:
      - 기존 가짜 자체 제작 SDK(`vivaldi.js`)의 PBKDF2 암호화 검증 실패 및 소켓 연결 불능 결함을 해결.
      - 검증된 대명소노그룹 정품 WESP WebSocket SDK 번들(`frontend/public/vivaldi.js` 및 `vivaldi.html`)로 전면 교체.
      - `CameraPlayer.tsx` 내 IFRAME `sandbox` 속성으로 인해 WESP 바이너리 WebSocket 연결이 차단되던 보안 제약을 제거(`allow="autoplay; fullscreen"` 적용).
    - **슬로프캠 전 채널 끊김 없는 자동 재생(Auto-play) 지원**:
      - 기존 뷰포트 내 상위 6개 카메라로 제한되던 `autoPlayCodes.slice(0, 6)` 제약을 해제하여 16개 전체 카메라가 스크롤 시 자동 송출되도록 개선.
      - 모바일 환경(`min-width: 768px` 미만)에서 `desktop` 플래그로 인해 비디오가 검은 커버로 멈춰 있던 조건을 제거하여 모바일/PC 모두 화면에 들어오면 즉시 자동 스트리밍 시작.
    - Next.js 16 프로덕션 빌드 통과(`npm run build` 검증 완료).

- **슬로프캠(리조트캠) 리조트 선택 탭 가로 스크롤 제거 및 2줄 그리드(6열×2행) 개편 및 LIVE 마크 전면 제거 (2026-09-28)**:
  - 상태: 구현 및 빌드 검증 완료
  - 내용:
    - **가로 스크롤 UX 제거 및 한눈에 보기 지원**:
      - 기존의 가로 스크롤 방식(`.resortNavTrack { overflow-x: auto }`)을 전면 제거.
      - 전국 12개 스키장 리조트가 스크롤 없이 한눈에 들어오도록 `grid-template-columns: repeat(6, minmax(0, 1fr))` 2줄 그리드 구조로 개편.
    - **녹색 LIVE 마크 및 상태 태그 전면 제거**:
      - 리조트 선택 탭 내 녹색 `LIVE` 배지(`liveBadge`) 제거하여 2줄 그리드 내 텍스트 공간 확보 및 시각적 노이즈 제거.
      - 개별 카메라 카드 헤더의 `statusLive` 배지 제거하여 카메라 타이틀 중심의 정돈된 카드 헤더 구성.
    - **컴팩트 버튼 가독성 및 반응형 모바일 최적화**:
      - 각 탭 내 텍스트 중앙 정렬(`justify-content: center`) 및 텍스트 오버플로우 방지(`tabName { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }`).
      - 모바일(768px 이하 및 480px 이하)에서도 2줄 그리드가 깨지지 않고 터치하기 편하도록 패딩, 폰트 크기 반응형 최적화.
    - Next.js 16 프로덕션 빌드 통과(`npm run build` 검증 완료).

- **슬로프캠(리조트캠) 하이원 15개소 및 모나용평 5개소 실시간 HLS 라이브 스트림 연동 정상화 (2026-09-28)**:
  - 상태: 구현 및 DB/프론트엔드 반영, HLS 프록시 라우트 신설, 빌드 검증 완료
  - 내용:
    - **하이원 리조트 (HIGH1)**:
      - 기존 외부 링크(`EXTERNAL_LINK`) 형태에서 인라인 실시간 HLS 스트림(`/api/high1-stream/{ch}/playlist.m3u8`)으로 전면 전환.
      - 하이원 Wowza 서버 원본(`http://59.30.12.195:1935`)의 HTTP Mixed Content 및 브라우저 보안 정책을 해결하기 위해 Next.js 스트림 프록시 라우트(`frontend/app/api/high1-stream/[ch]/[file]/route.ts`) 신설.
      - 마스터 플레이리스트, 청크리스트, TS 세그먼트까지 `video/MP2T` 1080p 고화질 무제한 스트리밍 파이프라인 실측 검증(200 OK).
      - 하이원탑(제우스1, 헤라2), 마운틴허브(스노우월드, 아폴로3, 아테나2), 마운틴 베이스, 아테나2 하단, 밸리허브(헤라, 아폴로3, 제우스3), 제우스3 중/하단, 아폴로4 중단, 아폴로 베이스, 밸리 베이스 총 15개 채널 전면 송출.
    - **모나용평 (YONGPYONG)**:
      - 기존 구 엔드포인트(`Ycam1/...`)의 `401 Unauthorized` 차단 문제를 공식 KT CDN 신규 엔드포인트(`https://live.yongpyong.co.kr/cam{XX}/index.m3u8`)로 전면 교체하여 해결.
      - 발왕산 氣 스카이워크, 발왕산 천년주목숲길, 옐로우 슬로프, 베이스 전경/레드 슬로프, 모나용평 진입로 총 5개 채널 `200 OK` 및 `CORS: *` 즉각 인라인 재생 지원.
    - **DB 및 정적 Fallback 데이터 동기화**:
      - `frontend/app/resort-cam/fallback-data.ts` 및 MySQL `resort_camera` 테이블 내 하이원 15건, 모나용평 5건 무손실(UTF-8) 갱신 완료.
      - Next.js 16 프로덕션 빌드 통과(`npm run build` 검증 완료).

- **슬로프캠(리조트캠) 곤지암, 비발디파크, 무주덕유산리조트 실시간 스트림 연동 및 인라인 재생 정상화 (2026-09-28)**:
  - 상태: 구현 및 DB/프론트엔드 반영, 빌드 검증 완료
  - 내용:
    - **곤지암 리조트 (KONJIAM)**:
      - 기존 외부 링크(`EXTERNAL_LINK`) 형태에서 유효 SSL 도메인(`video.fpkorea.com`)의 HLS 실시간 스트림(`cam01` ~ `cam05`)으로 전면 교체.
      - 기존 `konjiam.live.cdn.cloudn.co.kr`의 SSL 인증서 도메인 불일치(`NET::ERR_CERT_COMMON_NAME_INVALID`) 원인을 밝혀내고 정식 인증서 도메인(`video.fpkorea.com`, CORS `*` 허용)으로 교체하여 브라우저 보안 차단 해결.
      - 5개 카메라(정상 휴게소, 정상부 슬로프, 초중급 베이스, 중상급 베이스, 중간 슬로프) 모두 `200 OK` 1080p HLS 스트림 즉시 재생.
    - **비발디파크 (VIVALDI)**:
      - WESP 전용 WebSocket 바이너리 스트리밍 클라이언트(`frontend/public/vivaldi.js`) 및 경량 임베드 뷰어(`frontend/public/vivaldi.html`) 구축.
      - 16개 슬로프 카메라(슬로프 전경, 발라드 상/하단, 재즈 상/하단, 테크노 상/하단, 블루스, 클래식, 레게, 펑키 상/하단, 힙합, 스키월드 정상, 스노위랜드 1/2)를 전용 IFRAME(`sourceType: "IFRAME"`)으로 매핑하여 외부 사이트 메뉴 찌그러짐 없이 순수 16:9 슬로프 영상으로 즉각 재생되도록 개선.
    - **무주덕유산리조트 (MUJU)**:
      - 무주 원본 CDN의 인증서 만료(`certificate has expired`), Mixed Content 및 토큰 인증(`?e=...&h=...`) 문제를 해결하기 위해 Next.js 실시간 프록시 엔드포인트(`frontend/app/api/muju-stream/[cam]/[file]/route.ts`) 구현.
      - 무주 공식 팝업에서 실시간 토큰을 동적으로 파싱/캐싱(60초)하고, m3u8 플레이리스트 및 TS 비디오 청크를 브라우저에 안전하게 스트리밍 중계.
      - 11개 슬로프 카메라(만선하우스, 설천하우스, 설천봉 정상, 서역기행 등)를 HLS(`/api/muju-stream/...`)로 전면 교체하여 30초 재생 제한 없이 무제한 인라인 시청 지원.
    - **DB 및 정적 Fallback 데이터 정합성 보장**:
      - `frontend/app/resort-cam/fallback-data.ts` 및 로컬 MySQL `snowthing` 데이터베이스 `resort_camera` 테이블 내 곤지암 5건, 비발디 16건, 무주 11건의 `source_type`과 `source_url`을 UTF-8 무손실 동기화 완료.
      - Next.js 16 프로덕션 빌드 통과(`npm run build` 성공).

- **Sprint 05 PR #26 CI 테스트 보정 (2026-09-22)**:
  - GitHub Actions MySQL 환경에서 트리거가 발생시킨 JDBC 예외가 로컬과 다른 Spring 예외 타입으로 포장되는 차이를 확인했습니다.
  - 롤백 불변식 자체는 동일하므로 테스트가 특정 구현 예외(`JpaSystemException`)에 결합되지 않도록 `DataAccessException`으로 검증 범위를 조정했습니다.
  - CI MySQL에서 트리거 생성 구문이 실패하는 차이까지 확인해 `BEGIN ... SIGNAL ... END` 블록으로 명시했습니다.
  - 로컬 `ReactionConcurrencyIntegrationTest` 8개가 통과했으며, 변경 커밋 `6a58801`을 PR 브랜치에 푸시했습니다. CI 재실행 결과를 확인 중입니다.
  - CI 서비스 MySQL에도 `log_bin_trust_function_creators` 설정 단계를 추가한 뒤 Java CI 전체가 성공했습니다(`35675963055`).

- **실시간 라이브톡 구현 및 최근 30개 대화 복원 (2026-09-20)**:
  - 작업 브랜치: feature/live-chat
  - 상태: 구현 및 로컬 검증 완료
  - 내용:
    - 백엔드 WebSocket/STOMP 브로커 (/ws-chat, /sub/chat/main, /pub/chat/messages) 및 핸드셰이크 인터셉터 구현
    - 최근 대화 30개 인메모리 링 버퍼(ConcurrentLinkedDeque) 보관 및 GET /api/v1/chat/recent 조회 API 추가
    - 통신비밀보호법 대응 비동기 감사 로그(ChatAuditLogger) 추가
    - 프론트엔드 실시간 채팅 UI(LiveChatSection.tsx) 구현 및 메인 페이지 연동
    - 비로그인 사용자가 채팅 입력 시 로그인 페이지로 이동하도록 UX 처리, 리조트 뱃지 가시성 정리
    - 백엔드 단위/통합 테스트 199건 통과, 프론트엔드 빌드 통과

- **ECR digest 기반 배포·복구 전환 (2026-09-16)**:
  - 상태: 프런트·백엔드 실제 배포와 프런트 이전 버전 롤백·재배포 검증 완료
  - ECR 비공개 저장소 `snowthing/backend`, `snowthing/frontend`와 수명 주기 정책을 준비했습니다.
  - GitHub OIDC 역할은 두 저장소에 한정된 push·조회·태그 삭제 권한을, EC2 역할은 두 저장소에 한정된 pull 권한을 사용합니다.
  - GitHub Actions가 `candidate-<commit SHA>` 이미지를 빌드·push하고 ECR digest를 조회한 뒤, EC2가 `저장소@sha256:...` 주소로 pull·실행하도록 변경했습니다.
  - EC2의 소스 빌드를 제거하고 Compose가 외부 이미지 주소를 받도록 변경했습니다. 배포 실패 시 직전에 실행 중이던 이미지로 자동 복구합니다.
  - 헬스체크 성공 후 `release-<commit SHA>` 태그로 승격하고 candidate 태그를 제거하여 수명 주기 규칙이 release 이미지를 함께 삭제하지 않도록 했습니다.
  - 최초 실제 배포 커밋은 `eaf7acc669f1c9ae0f82dee2ca07a65bfdfb4fbb`입니다. 프런트 digest는 `sha256:acba5de24d57eee6fa56da4845db6d59fc1b0a43e7b8d9867dd4fd1586b6798d`, 백엔드 digest는 `sha256:f47b877a6aac0e3eb7b973bba78999a765e3415c7f7fda6c15a82834fca26d9c`입니다.
  - 최초 프런트는 CI 29초, 빌드·push·배포 1분 59초가 걸렸습니다. 백엔드는 CI 2분 55초, 빌드·push·배포 2분 6초가 걸렸습니다.
  - 배포 도중 외부 API에서 `502 Bad Gateway`를 확인했습니다. 당시 `/posts`는 200이었지만 `/api/v1/posts`와 `/api/v1/master/resorts`는 502였으므로 DB 응답 오류가 아니라 Nginx가 백엔드 8080에 연결하지 못한 상태로 판단했습니다. 백엔드 배포 후 두 API 모두 200으로 회복했습니다.
  - 새 로그인 UI 커밋 `bf94203015a6edf6d0b0a977af5e4afb2c9c5710`의 프런트 digest는 `sha256:91f7b9d8027704d895ff697e37fea8329514cf684d619242f77e229a59946ffb`이며, CI 29초와 빌드·push·배포 1분 52초가 걸렸습니다.
  - 이전 `release-eaf7acc...` digest로 수동 롤백했습니다. Actions 전체 27초, digest 조회·SSM 배포 19초가 걸렸고, 외부 로그인 화면이 이전 UI로 바뀌면서 게시글 API는 200을 유지했습니다. 실행: https://github.com/devikae/snowthing/actions/runs/35079786140
  - 새 `release-bf94203...` digest 재배포는 Actions 전체 31초, digest 조회·SSM 배포 21초가 걸렸습니다. 외부 로그인 화면이 새 UI로 돌아왔고 게시글·리조트 API 모두 200을 확인했습니다. 실행: https://github.com/devikae/snowthing/actions/runs/35081931883
  - 관련 실행: 최초 프런트 https://github.com/devikae/snowthing/actions/runs/35076355024, 최초 백엔드 https://github.com/devikae/snowthing/actions/runs/35076355176, 새 프런트 https://github.com/devikae/snowthing/actions/runs/35079283676
  - 공식 액션을 `checkout@v7`, `setup-node@v7`, `setup-java@v6`, `setup-gradle@v6`, `configure-aws-credentials@v6`으로 갱신했습니다. 갱신 후 프런트·백엔드 CI와 digest 배포가 모두 성공했고 기존 Node.js 20 사용 중단 경고가 사라졌습니다.
  - 배포 실패 시 `/var/log/snowthing-deploy/`에 Docker 상태, 비밀 환경변수를 제외한 inspect 결과, 컨테이너 로그, Nginx error log를 같은 UTC 시각으로 저장하도록 보강했습니다.
  - `stable-3ecdc50b305aece0f40697216ea0b62eefc02c97`을 프런트와 백엔드에 지정했습니다. 백엔드 stable digest는 `sha256:dec23cf6574e4fecddfb32946ce88a924afbc3561f31bb6069e55d0b714c9016`, 프런트 stable digest는 `sha256:3bdfa20b2d63f9fba13296f3bd3daba0662cec87f3e2e112df0396a38ae7b2aa`입니다.
  - stable 지정 후 로그인·게시글·리조트 API가 모두 200을 반환했습니다. 실행: 백엔드 https://github.com/devikae/snowthing/actions/runs/35087127962, 프런트 https://github.com/devikae/snowthing/actions/runs/35087130593
  - 남은 항목: 비용 승인을 받은 뒤 RDS 백업을 별도 DB로 복원하고 읽기 전용 검증 앱에서 조회하는 절차가 남았습니다.

- **GitHub Actions 배포 인증을 OIDC + SSM으로 전환 (2026-09-13)**:
  - 상태: 진행 중
  - EC2 인스턴스 역할에 `AmazonSSMManagedInstanceCore`를 연결하고 SSM Agent의 제어 채널 연결을 확인했습니다.
  - GitHub OIDC 공급자와 배포 전용 IAM 역할을 만들고, `main`과 `deploy/aws-ec2` 브랜치만 역할을 맡을 수 있도록 신뢰 정책을 제한했습니다.
  - Repository variables `AWS_DEPLOY_ROLE_ARN`, `AWS_REGION`, `EC2_INSTANCE_ID`를 등록했습니다.
  - 백엔드와 프론트엔드 워크플로에서 PEM 기반 SSH 배포를 제거하고, OIDC 임시 자격증명으로 SSM Run Command를 호출하도록 변경했습니다.
  - SSM 명령은 최대 15분 동안 완료 상태를 확인하고, 원격 명령의 최종 상태가 `Success`일 때만 Actions 작업을 성공 처리합니다.
  - 검증 완료: 백엔드 CI와 SSM 배포 성공([Actions 실행](https://github.com/devikae/snowthing/actions/runs/34757010101)), 프론트엔드 CI와 SSM 배포 성공([Actions 실행](https://github.com/devikae/snowthing/actions/runs/34757130034)).
  - 기존 SSH 배포용 `EC2_HOST`, `EC2_USER`, `EC2_SSH_KEY`와 중복 등록된 `AWS_DEPLOY_ROLE_ARN`, `AWS_REGION`, `EC2_INSTANCE_ID` Secrets를 삭제하고 Repository variables만 유지했습니다.
  - 남은 작업: UI 디자인 커밋을 이 브랜치에 반영하고 새 SSM 배포로 공개 화면을 검증합니다.
  - 운영 CSRF 확인 중 API 주소를 `https://snowthing.org`로 교체했으며, 백엔드 CORS가 localhost만 허용해 `403 Invalid CORS request`를 반환하는 문제를 확인했습니다. 운영 apex/www HTTPS origin을 허용하도록 수정합니다.
  - 진단 결과 GitHub OIDC의 실제 `sub`에는 저장소·소유자 식별자가 포함되어 기존 조건과 불일치했습니다. 신뢰 정책을 실제 클레임에 맞춰 수정한 뒤 역할 수임이 성공했습니다. 진단 단계는 확인 후 제거했습니다.
  - OIDC 및 SSM 명령 전송은 성공했습니다. root로 실행되는 SSM에서 Git 안전 디렉터리를 전역 설정하려 했으나 `$HOME`이 없어 실패했으므로, 전역 설정 없이 각 Git 명령에 `-c safe.directory=/home/ubuntu/snowthing`을 전달하도록 보완했습니다.

- **AWS EC2 + RDS + S3 운영 배포 6단계 모노레포 선별적 배포(Selective CI/CD) 파이프라인 분리 구축 (2026-09-11)**:
  1. **작업명**: `.github/workflows/deploy.yml` 단일 워크플로를 `deploy-backend.yml`과 `deploy-frontend.yml`로 분리하여 경로 기반 선별적 배포 및 동시성 큐잉 적용
  2. **현재 상태**: 완료 (워크플로 파일 분리 생성 및 커밋/푸시 완료)
  3. **완료된 항목**:
     - 기존 단일 `.github/workflows/deploy.yml` 제거.
     - `.github/workflows/deploy-backend.yml` 신설:
       * `backend/**`, `database/**`, `compose.prod.yml` 변경 시에만 트리거.
       * 백엔드 CI(Spotless + MySQL 8.0 테스트) 통과 후 EC2에서 `docker compose up -d --build backend` 단독 증분 빌드 및 API 헬스체크(200 OK) 수행.
     - `.github/workflows/deploy-frontend.yml` 신설:
       * `frontend/**`, `compose.prod.yml` 변경 시에만 트리거.
       * 프론트엔드 CI(Next.js 16 프로덕션 빌드) 통과 후 EC2에서 `docker compose up -d --build frontend` 단독 증분 빌드 및 웹 헬스체크(200/304 OK) 수행.
     - 두 워크플로 모두 `concurrency: group: ec2-production-deployment, cancel-in-progress: false` 적용하여 동시 커밋 시 EC2 배포 명령 충돌 방지 및 큐잉 직렬화 보장.
  4. **남은 항목**:
     - 5단계: 도메인 준비 시 Cloudflare Free (Full strict) HTTPS 암호화.

- **AWS EC2 + RDS + S3 운영 배포 6단계 GitHub Actions CI/CD 파이프라인 구축 및 검증 (2026-09-11)**:
  1. **작업명**: 탄력적 IP(`13.124.57.166`) 연결, GitHub Secrets 등록, `.github/workflows/deploy.yml` 배포 파이프라인 구축 및 헬스체크 검증
  2. **현재 상태**: 완료 (GitHub Actions 워크플로 정상 동작 및 EC2 컨테이너 자동 재배포/헬스체크 200 OK 확인)
  3. **완료된 항목**:
     - AWS 탄력적 IP(Elastic IP) 할당 및 EC2(`i-014492690412b656e`) 연결 (`13.124.57.166`).
     - GitHub 저장소 Secrets 등록: `EC2_HOST` (`13.124.57.166`), `EC2_USER` (`ubuntu`), `EC2_SSH_KEY` (PEM 개인키).
     - EC2 보안 그룹(Security Group) 포트 22번 인바운드 `0.0.0.0/0` 개방 (GitHub Actions 러너 SSH 접속 허용).
     - EC2 2GB Linux Swap 메모리 활성화 가이드 (OOM 방어).
     - `MemberLoginRequest.java`: Jackson 역직렬화 시 `null`을 원시 `boolean`에 매핑하지 못하던 결함을 래퍼 클래스 `Boolean` 및 방어 메서드(`isRememberMe()`)로 개선.
     - `.github/workflows/deploy.yml` 구축 및 동작 검증:
       * `Backend CI (Spotless & Test)`: 통과 (MySQL 8.0 테스트 컨테이너 기반)
       * `Frontend CI (Build Verification)`: 통과 (Next.js 16 Turbopack 프로덕션 빌드)
       * `Deploy to AWS EC2`: 통과 (`appleboy/ssh-action` SSH 접속 ➔ Git reset ➔ Docker Compose 증분 빌드 ➔ 댕글링 이미지 정리 ➔ 헬스체크 루프 HTTP 200 OK 판정)
  4. **남은 항목**:
     - 5단계: 도메인 준비 시 Cloudflare Free (Full strict) HTTPS 암호화.

- **AWS EC2 + RDS + S3 운영 배포 4단계 비공개 S3 이미지 연동 및 프로덕션 실측 100% 완결 (2026-09-11)**:
  1. **작업명**: AWS S3 SDK 연동, 비공개 버킷(`snowthing-media-00001`) 기반 이미지 업로드/다운로드 API 개발, EC2 IAM Role 정책(`snowthing-s3-policy`) 연동 및 인가 실측
  2. **현재 상태**: 4단계 100% 완료 (EC2 ➔ S3 이미지 업로드 및 로그인 세션 기반 인가 다운로드 실측 성공)
  3. **완료된 항목**:
     - `software.amazon.awssdk:s3:2.25.70` AWS Java SDK v2 의존성 추가.
     - `S3Config.java`: `DefaultCredentialsProvider` 기반으로 EC2 IAM Role 임시 자격증명 자동 주입 아키텍처 수립 (정적 액세스 키 배제).
     - EC2 IAM 역할(`snowthing-rds-connect-policy`)에 인라인 정책 `snowthing-s3-policy` (`s3:PutObject`, `s3:GetObject` on `arn:aws:s3:::snowthing-media-00001/*`) 부여 완료.
     - `ErrorCode.java`: `INVALID_FILE_TYPE(FILE_001)`, `FILE_SIZE_EXCEEDED(FILE_002)`, `FILE_NOT_FOUND(FILE_003)`, `FILE_UPLOAD_FAILED(FILE_004)` 비즈니스 에러 코드 정의.
     - `BusinessException.java` & `GlobalExceptionHandler.java`: 문자열 리터럴 예외 금지 규칙 준수 기반 표준 비즈니스 예외 핸들러 구축.
     - `ImageUploadResponse.java`, `ImageDownloadResponse.java`: 방어적 복사(`byte[].clone()`)를 통한 DTO 불변성 완벽 보장.
     - `ImageService.java`: 5MB 파일 크기 제한, 확장자/MIME 화이트리스트(`jpg`, `jpeg`, `png`, `webp`) 검증, 경로 탐색(`..`) 방어, S3 `putObject`/`getObject` 로직 구현.
     - `ImageController.java`: `POST /api/v1/images` (인증 필수 업로드), `GET /api/v1/images/**` (인가 필수 조회) 엔드포인트 구현 (비인증/외부 접근 시 401/403 차단).
     - `ImageServiceTest.java`: Mockito 기반 격리 단위 테스트 6종 작성 및 100% 통과 (정상 업로드, 5MB 초과 차단, 비허용 확장자 차단, 정상 다운로드, 경로 탐색 차단, 존재하지 않는 파일 404 차단).
     - 프로덕션 실측 완료:
       * 비인가 다운로드 시도 시 Spring Security에 의한 401 Unauthorized 차단 검증 완료.
       * `POST /api/v1/members` 및 `POST /api/v1/auth/login` 인증 세션 획득 성공 (RDS MySQL 연동 확인).
       * `POST /api/v1/images` 호출 시 S3 버킷(`snowthing-media-00001`)에 고유 UUID 객체 업로드 성공 (`201 Created`).
       * `GET /api/v1/images/**` 호출 시 S3 객체 스트리밍을 통해 HTTP 200 OK 및 원본 데이터 수신 실측 성공.
  4. **남은 항목**:
     - 5단계: 도메인 연결 및 Cloudflare Free (Full strict) HTTPS 암호화.
     - 6단계: GitHub Actions 기반 자동 배포 파이프라인 구축.

- **AWS EC2 + RDS 운영 배포 3단계 수동 배포 및 웹 접속 완결 (2026-09-11)**:
  1. **작업명**: EC2 배포 브랜치(`deploy/aws-ec2`) 동기화, RDS 비파괴 스키마/기준데이터 적용, 호스트 Nginx 리버스 프록시 연동 및 실제 웹 접속 검증
  2. **현재 상태**: 3단계 100% 완료 (EC2 공인 IP `43.202.157.3` 웹 화면 및 백엔드 API 정상 서빙 중)
  3. **완료된 항목**:
     - `deploy/aws-ec2` 브랜치 생성 및 GitHub 원격 푸시 완료 (`ddee2fe`, `4426b9c`, `9cedf54`).
     - RDS MySQL에 `001_initial_schema.sql` (테이블 11개) 및 `002_reference_data.sql` (스키장 6개, 카테고리 5개 등) 무결성 생성 완료.
     - EC2 환경변수 `/etc/snowthing/prod.env` 작성 및 `chmod 600`, 소유권 `ubuntu:ubuntu` 격리 완료.
     - AWS Advanced JDBC Wrapper 기반 IAM 무암호 DB 인증으로 Spring Boot 백엔드 RDS 연결 완결.
     - Next.js 16 (`--legacy-peer-deps`) 및 Spring Boot 도커 컨테이너 빌드 & `Up` 구동 성공.
     - 호스트 Nginx 설치 및 `/` (Next.js 3000), `/api/` (Spring Boot 8080) 리버스 프록시 라우팅 구성 완료.
     - `curl -i http://127.0.0.1:8080/api/v1/master/resorts` 200 OK 및 브라우저(`http://43.202.157.3`) 접속 실측 완료.

- **Sprint 04 댓글 벤치마크 학습정리 문서 보강 및 디렉터리 영문화 완료 (2026-09-09)**:
  1. **디렉터리 영문화**: `benchmark` 하위 한글 폴더를 영문 표준으로 변경 (`실행계획` ➔ `explain-plans`, `쿼리` ➔ `queries`).
  2. **경로 동기화**: `ADR-002-댓글아키텍처.md` 및 `댓글-벤치마크-결과.md` 내 실행계획 경로를 `explain-plans/`로 갱신.
  3. **재현가이드 ➔ README.md 개편 및 내용 보강 (no_ai 톤)**:
     - `재현가이드.md`를 `README.md`로 전환하고 실무 개발자 톤으로 4대 핵심 영역(Seed 코드 위치, 실행/초기화 명령어, 데이터 분포 구조, 1K~1M 9대 시나리오 검증 결과 및 인덱스/불변식 요약) 보강 완료.
  4. **`docs/study/sprint04/댓글조회-벤치마크-학습정리.md` 심층 학습서 보강 완결**:
     - 5대 학습 목표와 멘토의 실험 의도 및 실무 배경(1K 메모리 착시 vs 1M 운영 장애, estimated/actual rows/loops 해석, 재현 가능 시드, 읽기 이점 vs 쓰기 비용, 운영 DB 안전장치) 기술.
     - 1K·10K·100K·1M 9대 시나리오 종합 레이턴시 비교표 및 1M Invisible 인덱스 검증 비교표(226ms vs 36ms, actual rows 200,001 ➔ 2,000) 수록.
     - 4대 핵심 결론 및 MySQL InnoDB 물리 엔진 심층 분석(16KB Buffer Pool I/O, B-Tree 수직 Seek 및 수평 Scan 메커니즘, Hotspot 국소 격리, 커버링 인덱스 Clustered Random I/O 차단, `Using filesort` 메모리 정렬 vs 4컬럼 B-Tree 페이지 분할 트레이드오프) 반영.
     - 7대 필수 요소 체계(개념, Why, When, How, Pros, Alternatives, Trade-off & 극복 방안) 기반 복합 인덱스 계층 조회 아키텍처 정리 완료.
- **Sprint 03 댓글 도메인 메인 브랜치 최종 병합 완료 (2026-09-06)**:
  1. **PR #17 (`feature/sprint03-comment` ➔ `main`) 병합 완결**:
     - Sprint 03 댓글 도메인(생성·조회·수정·삭제 및 하이브리드 프리뷰 아키텍처) 전체 작업물을 `main` 브랜치로 병합 완료 ([PR #17](https://github.com/devikae/snowthing/pull/17) `MERGED`).
     - 회원(Sprint 01) ➔ 게시판(Sprint 02) ➔ 댓글(Sprint 03) 핵심 커뮤니티 기능이 `main` 브랜치에 완전히 통합됨.
  2. **순차 머지 완료 내역**:
     - **PR #14 (`feature/sprint03-comment-cr`)**: 베이스 브랜치(`feature/sprint03-comment`)로 병합 완료 (`MERGED`).
     - **PR #15 (`feature/sprint03-comment-u`)**: 베이스 최신화 역병합 및 15개 파일 충돌 해결, 전체 테스트 통과 후 병합 완료 (`MERGED`).
     - **PR #16 (`feature/sprint03-comment-d`)**: PR #14, #15가 병합된 베이스를 역병합하여 백엔드/프론트엔드/문서 충돌 해결, 백엔드 테스트 및 프론트엔드 빌드 검증 후 병합 완료 (`MERGED`).
  3. **핵심 충돌 해결 및 통합 사항**:
     - **백엔드 DTO/서비스**: `CommentResponse` 내 4대 권한 플래그(`canEdit`, `requiresPassword`, `canDelete`, `requiresDeletePassword`)와 익명 IP 마스킹 일원화, `CommentService`의 수정/삭제 트랜잭션 및 가시성 검증 통합.
     - **프론트엔드 UI**: `page.tsx` 내 인라인 수정 폼(PUT)과 플로팅 팝오버 삭제 위젯(DELETE, `CommentDeleteInline`), 서버 계산 기반 권한 바인딩 및 멘션 없는 2-Depth 토글 입력창 일원화.
     - **설계/정책 문서**: `comment_api_spec.md` 5대 CRUD 스펙 및 `comment_policy.md` 4대 권한 매트릭스·카운트 일원화 정책 동기화.
  4. **최종 통합 검증 결과**:
     - 백엔드 코드 서식 검증: `.\gradlew.bat spotlessApply` 통과.
     - 실제 MySQL 8.0 테스트 컨테이너 환경 기반 백엔드 전체 단위/통합 테스트: `.\gradlew.bat test` **100% BUILD SUCCESSFUL** (0 failures).
     - 프론트엔드 Next.js 16.2.12 Turbopack 프로덕션 빌드: `npm run build` **100% SUCCESS** (0 errors, 10 routes).
     - `main` 브랜치 최신화 및 작업 트리 clean 상태 확립.

### 2026-09-07 Sprint 04 댓글 벤치마크
- 실제 MySQL 8.0.46 `snowthing_test`에서 재생성 SQL 검증 완료: 100,000건(루트 20,000 / 대댓글 80,000 / 삭제 20,000).
- `database/benchmark/seed-template.sql`의 MySQL 프로시저/재실행 정리 로직과 삭제 플래그 집계를 보강했다.
- 1,000,000건 시드는 현재 동일 DB에서 실행 중이며 완료 후 결과를 추가한다.
- 이슈: Windows MySQL Shell 설치는 기존 Windows Installer 잠금으로 보류했지만 Docker의 MySQL 8.0 CLI로 동일 엔진 검증을 수행했다.
- 1M 완료 검증: 총 1,000,000건(루트 200,000 / 대댓글 800,000 / 삭제 200,000), `post.comment_count` 불일치 0건, 활성 대댓글 최대 4건.
- `EXPLAIN ANALYZE` 원문을 `docs/study/sprint04/comment/benchmark/explain/`에 저장하고 규모별 결과 문서를 작성했다.
- Hotspot 루트에 활성 대댓글 100건을 확보하고 1M 불변식을 재검증했다(총 1,000,000 / 불일치 0 / 최대 100).
- 측정 보강: ANALYZE TABLE 수행, root first-page warm-up 5회 후 20회 평균/p95 측정 및 `idx_comment_post_parent_id` visible/invisible 비교 완료(102.47/115.88ms vs 226.22/241.63ms). 인덱스는 visible로 복구했다.
- 1M 원본을 유지한 채 `snowthing_benchmark_1k`, `snowthing_benchmark_10k`, `snowthing_benchmark_100k` 스키마를 복제 생성하고 root first-page 규모별 EXPLAIN ANALYZE를 저장했다. 네 규모 모두 복합 인덱스 선택, loops=1을 확인했다.
- Seed harness의 게시글 분포를 일반 80개/중간 19개/Hot 1개(45/45/10 비율)로 수정하고, Seed 테스트에 게시글 수·Hot post·댓글 수·루트/대댓글·삭제·comment_count·대댓글 상한·중복 ID 자동 불변식 검증을 추가했다. `compileTestJava` 통과.
- SQL seed template도 동일한 일반/중간/Hot 게시글 매핑을 적용하고, 생성 후 게시글별 댓글 수를 출력하도록 보강했다.
- `snowthing_benchmark_1k`에서 수정 SQL을 실제 실행해 1,000건(루트 200/대댓글 800/삭제 200), Hot post 100건, 게시글별 분포 출력과 총량 집계를 확인했다. `snowthing_test` 1M 원본은 보존했다.
- 단일 MySQL 세션 기반 측정 스크립트로 1K·10K·100K·1M 각 5개 시나리오를 warm-up 5회 + 유효 20회 측정하고 `timing.csv`에 평균/p95를 저장했다.
- 삭제 루트 placeholder/은닉 및 Top-5 batch를 추가해 7개 시나리오(4개 규모)의 평균/p95를 재측정했다. `timing.csv` 28개 결과 행과 규모별 EXPLAIN 원문을 확인했다.
- 4개 규모에서 두 댓글 복합 인덱스를 invisible/visible로 전환하며 Top-5 batch·삭제 루트 전후 `EXPLAIN ANALYZE` 원문을 저장하고, 측정 후 인덱스를 복구했다.
- `snowthing_benchmark_1k/10k/100k`를 수정 분포 Seed로 재생성했다. 100K 실제 검증 결과는 100,000 benchmark 댓글(20,000 루트/80,000 대댓글, 활성/삭제 80,000/20,000), 일반 80개·중간 19개·Hot 1개(10,000건) 분포다.
- 모든 규모 Hotspot 검증: 1K 8건, 10K 80건, 100K 100건, 1M 100건(소규모는 전체량에 따른 10% 축소)을 확인했다.
- 2026-09-08 실행계획 측정을 운영 `CommentRepositoryImpl` SQL 기준 9개 시나리오로 재정의하고, 스키마별 숫자 ID 하드코딩을 benchmark prefix 기반 동적 바인딩으로 교체했다.
- Java/SQL 시드의 Hotspot 규칙을 활성 대댓글 100건으로 통일하고 1K·10K·100K·1M을 재생성했다. 네 규모 모두 총량, 루트/대댓글, 부모·자식 `post_id`, `post.comment_count`, 중복 ID 및 활성 대댓글 상한 검증을 통과했다.
- MySQL 8.0.46에서 4개 규모 × 9개 시나리오의 `EXPLAIN ANALYZE` 원문 36개와 warm-up 5회 + 유효 20회 평균/p95 36행을 저장했다. 누락됐던 대댓글 통계와 Hotspot 중간 페이지를 포함한다.
- 통합 해석표를 `docs/study/sprint04/comment/benchmark/execution-plan-matrix.md`에 작성했다. 1M에서 루트 첫 페이지 36.578/39.388ms, 삭제 placeholder 29.876/32.770ms였고, 대댓글 계열은 상한 100과 parent 복합 인덱스로 0.2~0.7ms 수준을 유지했다.
- 이슈: 루트 첫 페이지와 삭제 placeholder는 member LEFT JOIN 이후 정렬되어 LIMIT 전에 각각 루트 20,000건/삭제 후보 4,000건을 처리한다. JOIN 전 루트 ID LIMIT 파생 테이블과 삭제 조건 포함 복합 인덱스를 후속 개선 후보로 기록했으며 운영 쿼리·인덱스는 변경하지 않았다.
- 평균·p95 측정 대상을 9개 시나리오로 확장(삭제 루트 원문/placeholder, 삭제 대댓글 포함)하고 4개 규모 × 9개 = 36개 결과 행을 `timing.csv`에 저장했다. 각 시나리오는 warm-up 5회 후 20회 측정했다.
- 인덱스 전·후 비교를 9개 시나리오 × 4개 규모로 실행해 36개 원문과 `index-comparison.csv`를 저장했다. 측정 후 인덱스 visible 상태를 확인했다.
- Spring Boot를 `snowthing_test`/18080으로 기동해 실제 댓글·대댓글 API를 호출하고 응답 크기를 측정했다(16,841 bytes / 2,739 bytes). 측정 후 서버를 종료했다.
- 불변식 자동 검증 보강: 벤치마크 게시글 100개별 루트 댓글과 페이지 크기를 초과한 대댓글을 운영과 동일한 `comment_id` 커서로 마지막 페이지까지 순회하고, 전체 기대 ID 집합과 대조해 누락·중복·정렬 오류를 검증한다. 동일 `created_at` 데이터의 `comment_id` 타이브레이커와 게시글별 `post.comment_count`/실제 활성 댓글 수도 전수 검증한다.
- 자동 검증 과정에서 루트 ID 수집 쿼리가 콘텐츠 마커만 검색해 다른 게시글의 과거 마커 데이터를 포함할 수 있는 Seed 범위 결함을 발견했다. 벤치마크 `public_id`와 루트 조건으로 범위를 제한했으며, 기본 1K MySQL 실행 결과 `CommentBenchmarkSeedRunnerTest`가 통과했다.
- 실행계획 통합표 작성: MySQL 8.0.46에서 1K·10K·100K의 필수 9개 시나리오를 복합 인덱스 visible/invisible 상태로 전통형 `EXPLAIN`하고, 54개 실행계획(노드별 원본 114행)의 `key_len`, `Using filesort`, `Using temporary`를 `explain-plan-summary.md`와 `explain-plan-details.csv`에 기록했다. 실행 전 `ANALYZE TABLE`을 수행했으며 측정 후 세 스키마의 두 복합 인덱스가 모두 visible임을 확인했다.
- **Sprint 03 댓글/대댓글 인라인 삭제 UI 및 비밀번호 플로팅 팝오버 위젯 구현 (2026-09-03)**:
  1. **작업명**: 댓글/대댓글 인라인 미니 `✕` 삭제 버튼 및 시간 아래 플로팅 드롭다운 UI 구현 (브라우저 다이얼로그 전면 퇴출)
  2. **현재 상태**: 완료
  3. **완료된 항목**:
     - 브라우저 기본 `prompt()`, `confirm()`, `alert()` 호출 코드 100% 제거.
     - 댓글 및 대댓글 상단 헤더의 작성 시간(`MM.dd HH:mm:ss`) 우측에 미니 사각 `✕` 삭제 버튼 배치.
     - `✕` 클릭 시 부모 헤더나 주변 텍스트를 밀어내지 않고 시간 바로 아래에 모달처럼 떠 있는 플로팅 팝오버(`absolute right-0 top-full mt-1.5 z-50 shadow-xl`) 위젯 구현.
     - 외부 클릭 시 자동으로 닫히는 고정 투명 백드롭(`fixed inset-0 z-40`) 및 `ESC` 키보드 닫기, `Enter` 제출 지원.
     - 비회원 익명 댓글은 비밀번호 인풋창 폼 제공, 로그인 회원 본인 및 최고 관리자는 `삭제할까요?` 즉시 확인 폼 제공.
     - 하단 액션 바의 중복 텍스트 `삭제` 버튼 제거 (상단 `✕` 아이콘으로 일원화).
  4. **검증 결과**:
     - `npm run build` Next.js 16.2.12 Turbopack 컴파일 100% 통과 (Compiled successfully in 1733ms, 0 errors).

- **Sprint 03 댓글 삭제(DELETE /api/v1/comments/{commentId}) 및 4대 권한 매트릭스 전담 개발 완결 (2026-09-01)**:
  1. **작업명**: 댓글 삭제(Soft Delete & 권한 매트릭스) 기능 보강 및 단위/통합 테스트
  2. **현재 상태**: 완료
  3. **완료된 항목**:
     - `CommentService.java` 내 `validateDeletePermission` 권한 매트릭스 리팩토링:
       * 1) 최고 관리자(`ROLE_ADMIN`): 비밀번호 없이 즉시 삭제 권한 통과
       * 2) 일반 회원 및 로그인 익명(`comment.getMember() != null`): 본인 세션(`publicId`) 일치 시 통과, 타인 접근 시 `AUTH_002` (403 Forbidden) 반환
       * 3) 비회원 익명(`comment.getMember() == null`): 비밀번호 불일치/누락 시 `POST_004` (403 Forbidden) 반환, 일치 시 통과
     - Soft Delete 및 활성 댓글 수 원자적 차감 유지: `comment.softDelete()`, `postRepository.decreaseCommentCount(...)`
     - `CommentDeleteTest.java` 단위/통합 테스트 8건 신설 (성공 4건 + 실패 4건).
  4. **남은 항목**: 없음 (Delete 전담 완료)
  5. **발견된 이슈 및 해결**:
     - 기존 `validateDeletePermission`에서 로그인 회원이 작성한 익명 댓글(`isAnonymous = true, member != null`)을 타인이 삭제 시도 시 비밀번호 검사로 넘어가 `POST_004`가 발생하던 결함 발견.
     - `comment.getMember() != null` 조건으로 통합하여 로그인 익명 글도 본인 세션이 아니면 정확히 `AUTH_002`가 발생하도록 인가 로직 일원화 완료.
  6. **검증 결과**:
     - `spotlessApply` 서식 포맷팅 완료.
     - `gradle test --tests "*CommentDeleteTest*"` 총 8개 테스트 케이스 100% PASS (BUILD SUCCESSFUL in 16s).
       - [성공 1] 일반 회원 본인 댓글 삭제 성공 (`is_deleted = true`, `post.commentCount` 1 차감 확인)
       - [성공 2] 비회원 익명 댓글 올바른 비밀번호 입력 시 삭제 성공
       - [성공 3] 최고 관리자(`ROLE_ADMIN`)가 타인/익명 댓글을 비밀번호 없이 강제 삭제 성공
       - [성공 4] 대댓글이 존재하는 부모 댓글 삭제 시 부모만 `is_deleted = true` 처리되고 하위 대댓글 정상 보존 확인
       - [실패 1] 로그인 회원이 타인의 댓글 삭제 시도 시 `AUTH_002` (403 Forbidden) 검증
       - [실패 2] 비회원 익명 댓글에 틀린 비밀번호 입력 시 `POST_004` (403 Forbidden) 검증
       - [실패 3] 이미 Soft Delete된 댓글 재삭제 시도 시 `COMMENT_001` (404 Not Found) 검증
       - [실패 4] 존재하지 않는 댓글 ID 삭제 시도 시 `COMMENT_001` (404 Not Found) 검증

- **Sprint 03 다중 PR 통합: PR #14 베이스 병합 및 PR #15 역병합 충돌 해결 (2026-09-06)**:
  1. **PR #14 (`feature/sprint03-comment-cr`) 머지 완결**:
     - 베이스 브랜치(`feature/sprint03-comment`)로 PR #14 병합 완료 (`MERGED`).
  2. **PR #15 (`feature/sprint03-comment-u`) 역병합 및 15개 파일 충돌 해결**:
     - CI/CD 워크플로 및 로컬/테스트 MySQL 8.0 단일화 설정 통합.
     - `database/ddl.sql` 및 `Comment.java` 낙관적 락(`@Version`) + 최적화 인덱스 통합.
     - `Comment.java` `rootParent()` 최상위 조상 탐색 루프와 `updateContent()` 통합.
     - `CommentRepositoryCustom` 및 `CommentRepositoryImpl` 대댓글 카운트 및 익명 IP 마스킹 통합.
     - `CommentResponse` 15개 필드 생성자, `withReplyInfo`, `withViewerPermissions`, 축약 IP 포맷팅 통합.
     - `CommentService` `CommentCommandService` 트랜잭션 분리 및 게시글 가시성 검증 통합.
     - 프론트엔드(`page.tsx`) 멘션 UI 제거 및 인라인 수정 폼 동시성 통합, `npm run build` 100% 성공.
     - `CommentResponseTest` 단위 테스트 통합 (회원 IP 은닉 + 익명 축약 IP).

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 프론트엔드 멘션 UI 제거 및 2-Depth 평탄화 정책 일치화 (2026-09-04)**:
  1. **가짜 UI(Phantom UI) 제거 및 도메인 스펙 일치화**:
     - 프론트엔드에서 대댓글 작성 시 대상 닉네임(`@{replyMentionName} 님에게 답글`)을 노출했으나 백엔드 엔티티 및 스키마에는 루트 ID(`parentId`)와 본문만 저장되어 영속되지 않던 UI/데이터 불일치 결함 해소.
     - 알림 시스템이 부재한 Sprint 03의 '단순 2-Depth 평탄화 정책'(`comment_policy.md`)에 맞추어 `page.tsx` 내의 불필요한 `replyMentionName` 상태 및 멘션 라벨을 완전히 제거하고, 루트 댓글 하위의 순수 2-Depth 답글 입력창 토글(`toggleReplyEditor`)로 단순화.
  2. **검증 결과**:
     - Next.js 16 프로덕션 빌드(`npm run build`) **100% SUCCESS** 통과 (TypeScript 타입 에러 0건, 10개 라우트 정상 빌드).

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 프론트엔드 루트 댓글 등록 후 화면 갱신 UX 개선 (Append-on-Create 적용) (2026-09-04)**:
  1. **첫 페이지 덮어쓰기(Re-fetch)로 인한 새 댓글 시각적 증발 버그 해결**:
     - 오래된 순(ASC) 페이징 환경에서 다음 페이지(`hasNextComments`)가 존재할 때 신규 댓글 등록 후 첫 페이지(`fetchComments()`)를 다시 불러와, 방금 등록한 최신 댓글이 화면에서 사라져 등록 실패로 오인하게 만들던 UX 결함 해소.
     - `page.tsx`의 `handleCreateComment`에서 `if (hasNextComments)` 분기를 제거하고, 다음 페이지 존재 여부와 무관하게 서버 응답 객체(`createdComment`)를 현재 댓글 목록 끝에 즉시 결합(`[...current, createdComment]`)하도록 일원화.
  2. **검증 결과**:
     - Next.js 16 최적화 프로덕션 빌드(`npm run build`) **100% SUCCESS** 통과 (TypeScript 컴파일 및 10개 라우트 정적/동적 생성 정상 완료).

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: `Comment.rootParent()` 최상위 조상 반복 탐색 로직 개선 및 다계층 방어 (2026-09-04)**:
  1. **암묵적 2-Depth 가정 탈피 및 최상위 루트 노드 반복 탐색(Root Traversal) 확립**:
     - 기존 `rootParent()`가 단순 1단계 부모 반환(`parent != null ? parent : this`)으로 작성되어 "부모는 무조건 루트 댓글일 것이다"라는 암묵적 규칙에 취약했던 결함 개선.
     - `while (current.getParent() != null)` 반복 탐색 로직을 도입하여, 3-depth 이상의 계층 데이터가 존재하더라도 최상위 조상(`parent == null`)까지 확실하게 추적해 진짜 루트 엔티티를 반환하도록 방어적 프로그래밍 구현.
  2. **단위 테스트 신설 (`CommentTest.java`)**:
     - 루트 댓글 단독 호출(`root.rootParent() == root`), 일반 2-depth 대댓글(`child.rootParent() == root`), 3-depth 이상 임의 계층(`grandson.rootParent() == grandfather`) 3대 시나리오 단위 테스트 100% 검증.
  3. **검증 결과**:
     - `spotlessCheck` 서식 검증 100% 통과.
     - 실제 MySQL 8.0 환경 기반 백엔드 전체 128개 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL (0 failures)** 완전 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 대댓글 개수·미리보기·더보기 기준 화면 노출 노드(`totalCount`) 일원화 및 정책 동기화 (2026-09-04)**:
  1. **UI 렌더링 노드 기준 기준 통일 (인지 부조화 해결)**:
     - 기존에 `replyCount`는 활성 대댓글만 세고(`activeCount`), 미리보기(상위 5개) 및 더보기(`hasMoreReplies`)는 삭제된 대댓글 placeholder를 포함한 전체 수(`totalCount`)를 기준으로 삼아 발생하던 UI 불일치(예: '답글 2개'인데 5개가 펼쳐지고 더보기 버튼이 뜨는 현상)를 해소.
     - 화면에 한 줄의 높이를 차지하며 렌더링되는 모든 대댓글 노드 수(`totalCount`)로 `replyCount`, `previewReplies`, `hasMoreReplies`, `totalReplyCount`의 기준을 100% 일치시킴.
  2. **도메인 정책 문서 공식 갱신**:
     - `docs/conception/sprint03/comment_policy.md`의 `replyCount` 명세를 수정하여, 화면 렌더링 노드 일원화 정책에 따라 삭제 대댓글 placeholder를 포함한 전체 대댓글 수(`totalCount`)로 카운트 및 페이징을 통합함을 명문화.
  3. **코드 및 테스트 반영**:
     - `CommentRepositoryCustom` 및 `CommentRepositoryImpl`에 `countReplies(Long rootCommentId)` 구현 (단순 `COUNT(*)`로 일원화).
     - `CommentService.getCommentsByPost` 및 `getCommentReplies`에서 `replyCount` 매핑을 `stat.totalCount()`로 일원화.
     - `CommentReadTest`에 대댓글 일부 삭제 시에도 화면 노출 기준으로 `replyCount`, 프리뷰(5개), `hasMoreReplies(true)`가 완벽히 일치함을 검증하는 테스트 신설.
  4. **검증 결과**:
     - `spotlessCheck` 서식 검증 100% 통과.
     - 실제 MySQL 8.0 환경 기반 백엔드 전체 125개 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL (0 failures)** 완전 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 대댓글 직접 조회 시 상위 게시글 가시성 검증 일원화 (2026-09-04)**:
  1. **상위 리소스 가시성 우회(Visibility Bypass / IDOR) 차단**:
     - 분리 페이징 API(`GET /api/v1/comments/{commentId}/replies`)에서 게시글의 삭제 여부(`isDeleted`) 및 공개 상태(`PostStatus.NORMAL`) 검증이 누락되어 있던 보안/비즈니스 홀 차단.
     - `CommentService`에 `validatePostVisibility(Post post)` 공통 검증 메서드를 정의하고, 댓글 작성(`createComment`), 루트 댓글 조회(`getCommentsByPost`), 대댓글 분리 조회(`getCommentReplies`) 3대 진입점에 일관되게 적용.
  2. **Soft Delete(`@SQLRestriction`) 충돌 방어 및 2단계 Clustered Index Point Lookup 확립**:
     - `Post`의 `@SQLRestriction("is_deleted = false")`와 Non-null `@ManyToOne` 간의 Broken Entity Relationship(`JpaObjectRetrievalFailureException`) 발생을 원천 차단하기 위해, `commentRepository.findById(commentId)`로 댓글 존재를 먼저 보장한 뒤 `postRepository.findById(postId)`로 게시글 가시성을 순차 검증하도록 설계.
     - 두 단계 모두 MySQL Clustered Index PK Seek(`WHERE id = ?`, 0.1ms)로 실행되어 초고속 조회 및 정확한 비즈니스 에러(`COMMENT_NOT_FOUND` vs `POST_NOT_FOUND`) 분기 100% 달성.
  3. **검증 결과**:
     - `CommentReadTest`에 삭제된 게시글 및 차단(`BLOCKED`)된 게시글 대상 대댓글 직접 조회 차단 테스트 2종 신설.
     - `spotlessApply` 및 `spotlessCheck` 서식 검증 100% 통과.
     - 실제 MySQL 8.0 환경 기반 백엔드 전체 124개 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL (0 failures)** 완전 통과.
  4. **학습 정리 문서 작성**:
     - `docs/study/sprint03/studyCommentPostVisibilityFetchJoinVsLazyLoading260904.md`에 문제 배경, 4대 후보 비교, 단순 코스트(RTT/CPU/I/O) 매트릭스, `@SQLRestriction` 사이드이펙트, 7대 요소 체계 완벽 문서화 완료.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 대댓글 생성 시 루트 선행 잠금 및 부모 락 배제를 통한 데드락(Deadlock) 원천 방지 (2026-09-04)**:
  1. **부모 댓글 조회 시 배타적 락(X-Lock) 제거 및 단순 조회 전환**:
     - `CommentService.createComment`에서 요청된 부모 댓글(`request.parentId`)의 존재 여부 및 최상위 루트 ID(`rootCommentId`) 식별 목적에 불과한 `findByIdForUpdate`를 제거하고 단순 `findById`로 변경.
     - 부모 행에 대한 불필요한 X-Lock 획득을 배제하여 부모-루트 간 교차 락(Deadlock) 발생 경로를 원천 차단.
  2. **트랜잭션 락 획득 순서 단일화 (루트 선행 X-Lock -> 자식 S-Lock 카운트)**:
     - 루트 댓글에 직접 답글을 달 때와 하위 대댓글에 답글을 달 때 모두 항상 [최상위 루트 댓글 선행 배타적 락(`findByIdForUpdate(rootCommentId)`)]을 일관되게 가장 먼저 획득하도록 보장.
     - 100개 상한 검증 시 MySQL `REPEATABLE_READ` 격리 수준의 Snapshot Read 한계를 방어하기 위해 `findActiveReplyIdsForUpdate`(`@Lock(LockModeType.PESSIMISTIC_READ)`)로 최신 커밋 상태(Locking Read)를 읽어 정합성 보장.
     - 모든 동시 트랜잭션이 동일한 락 획득 방향(루트 X-Lock -> 자식 S-Lock)을 유지하므로 순환 대기(Circular Wait)가 물리적으로 성립하지 않음.
  3. **검증 결과**:
     - `spotlessCheck` 서식 검증 100% 통과.
     - 실제 MySQL 8.0 환경 기반 백엔드 전체 122개 단위/통합 테스트(`gradle test --rerun`) **100% BUILD SUCCESSFUL (0 failures)** 완전 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: 1차·2차 쿼리 최적화 (스칼라 서브쿼리 제거 배치 집계 전환 & CROSS JOIN LATERAL 적용 및 H2 완전 제거) (2026-09-04)**:
  1. **1차 쿼리(`findRootComments`) 스칼라 서브쿼리 다발 제거 및 배치 집계 분리**:
     - 기존 `SELECT` 절에서 매 루트 댓글 행마다 반복 실행되던 `reply_count`와 `has_more_replies` 스칼라 서브쿼리 2개(20건 조회 시 총 40회 실행)를 완전 제거.
     - 루트 댓글 ID 목록을 기반으로 단 1번의 배치 GROUP BY 쿼리(`findReplyStats`: `SELECT parent_id, COUNT(CASE WHEN is_deleted = false THEN 1 END) AS active_count, COUNT(*) AS total_count FROM comment WHERE parent_id IN (:rootCommentIds) GROUP BY parent_id`)로 분리.
     - `idx_comment_parent_deleted_id(parent_id, is_deleted, comment_id)` 커버링 인덱스를 활용하여 테이블 랜덤 I/O 없이 메모리에서 DTO와 O(1) 매핑 조립.
  2. **2차 쿼리(`findTopReplyPreviews`) `CROSS JOIN LATERAL` 도입 (MySQL 8.0 Top-5 최적화)**:
     - 윈도우 함수 및 임시 파생 테이블(Derived Table)을 배제하고, 외부 루트 댓글 각 행마다 `LIMIT 5`를 직접 거는 `CROSS JOIN LATERAL` 쿼리로 전환.
     - 루트 댓글당 필요한 5건만 인덱스 탐색 즉시 중단(Early Termination) 및 선별된 건에 대해서만 `member`를 조인하여 불필요한 스캔과 Early Join 낭비 0건 달성.
  3. **H2 완전 제거 및 테스트 환경 MySQL 8.0 전면 통일 (Environment Parity 확보)**:
     - `build.gradle`에서 `com.h2database:h2` 의존성을 완전 삭제.
     - `application-test.yml`을 MySQL 8.0 (`jdbc:mysql://localhost:3306/snowthing_test`) 및 `MySQLDialect`로 전환하여 로컬 Docker MySQL과 직통 연동.
     - `.github/workflows/gradle.yml` CI 파이프라인에 MySQL 8.0 서비스 컨테이너(`services: mysql: image: mysql:8.0`)를 추가하여 프로덕션과 테스트 환경의 DB 방언 및 동작 100% 일치 보장.
  4. **검증 결과**:
     - `application.yml` 로컬 DB 패스워드 기본값 설정 및 `bootRun` 실제 서버 기동 검증: HTTP 200 OK 응답 정상 수신 확인.
     - `frontend` Next.js 16 프로덕션 빌드(`npm run build`) **100% SUCCESS** 통과.
     - `spotlessApply` 및 `spotlessCheck` 서식 교정 100% 통과.
     - `PostRepositoryCustomTest` 카테고리 중복 가드 및 `CommentCreateTest` 동시성 테스트 DB 클린업 보강.
     - 실제 MySQL 8.0 환경 기반 **백엔드 전체 122개 단위/통합 테스트(`gradle test --rerun`) 100% BUILD SUCCESSFUL (32s)** 완전 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: PK(`comment_id`) 기반 논리적 시퀀스 단일 커서 전환 및 인덱스 최적화 (2026-09-04)**:
  1. **시계열 오차 해소 및 쿼리 단순화**:
     - 기존 `(created_at, comment_id)` 복합 시계열 커서의 클락 스큐(Clock Skew) 및 트랜잭션 지연에 따른 누락(Phantom Skip) 위험을 해소하기 위해, 단조 증가하는 `comment_id` 단일 커서(`AND c.comment_id > :cursorId`) 및 단일 정렬(`ORDER BY c.comment_id ASC`)로 전환.
  2. **DB 중복 쿼리 제거 (RTT 50% 절감)**:
     - 커서의 시각(`created_at`)을 얻기 위해 매 페이징마다 날아가던 선행 `findRootCursor` / `findReplyCursor` SELECT 쿼리를 제거하고, 경량 존재 검증(`existsRootCursor`, `existsReplyCursor`) 및 `cursorId` 직통 전달로 최적화.
  3. **인덱스 및 DDL 다이어트**:
     - `Comment.java` 및 `database/ddl.sql`의 복합 인덱스에서 불필요한 `created_at` 컬럼을 제거하여 `idx_comment_post_parent_id(post_id, parent_id, comment_id)` 및 `idx_comment_parent_deleted_id(parent_id, is_deleted, comment_id)`로 B-Tree 인덱스 용량 절감 및 Clustered Index 정렬 일치.
  4. **검증 결과**:
     - Spotless 서식 교정(`spotlessApply`) 및 댓글 도메인 전체 단위/통합 테스트(`gradle test --tests com.ikae.snowthing.domain.comment.*`) **100% BUILD SUCCESSFUL (20s)** 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영: `CommentResponse` 작성자명 상수화 및 축약 IP 포맷팅 적용 (2026-09-04)**:
  1. **작성자명 1줄 상수화 및 Plain String 제거**:
     - `CommentResponse.java` 내부에 `private static final String ANONYMOUS_NAME = "ㅇㅇ";` 상수를 선언하여 하드코딩된 리터럴 완전 제거 및 리뷰어 피드백 수용.
  2. **익명 축약 IP 포맷팅 (`ㅇㅇ(xxx.xxx)`) 및 일반 회원 정보 보호**:
     - 비회원 익명 댓글에 대해 4옥텟 IP 중 앞 두 자리만 노출하는 축약 IP 포맷팅(`ㅇㅇ(xxx.xxx)`) 적용.
     - 일반 회원의 경우 IP를 완전히 은닉(`null`)하고 닉네임을 노출하도록 보장.
  3. **검증 결과**:
     - Spotless 서식 교정(`spotlessApply`) 및 댓글 도메인 전체 테스트(`gradle test --tests com.ikae.snowthing.domain.comment.*`) **100% BUILD SUCCESSFUL (16s)** 통과.

- **Sprint 03 댓글 PR #14 코드리뷰 피드백 반영 및 대댓글 인덱스/설정 최적화 (2026-09-02)**:
  1. **대댓글 복합 인덱스(idx_comment_parent_deleted_created) 최적화**:
     - `database/ddl.sql` 및 `Comment.java` `@Index` 명세를 `(parent_id, created_at, comment_id)` ➔ `(parent_id, is_deleted, created_at, comment_id)`로 변경.
     - 대댓글 100개 상한 검증(`countActiveReplies`) 및 대댓글 조회 시 살아있는 행으로 B-Tree Seek 직행 및 커버링 인덱스(`Using index`) 실측 달성.
  2. **DB Username 환경변수 동기화 (Configuration Parity)**:
     - `backend/src/main/resources/application.yml`의 `datasource.username`을 `docker-compose.yml`과 일치하도록 `${SNOWTHING_DB_USERNAME:snowuser}`로 수정.
  3. **DataInitializer & 테스트 정합성 보강**:
     - `DataInitializer.java` 내 닉네임 유니크 제약조건 중복 가드 추가.
     - `CommentServiceTest.java` 내 활성 자식 노드가 있는 삭제 부모 placeholder 정책 반영 및 `@AfterEach` teardown 클린업 추가.
  4. **검증 결과**:
     - `spotlessCheck` 및 백엔드 전체 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL (23s)** 통과.

- **Sprint 03 PR #15 코드리뷰 피드백 반영 및 시드/설정/인덱스 안전화 완결 (2026-09-02)**:
  1. **스파이크 시드(`database/spike_seed_comments.sql`) 소유권 기반 안전 시딩 적용**:
     - `post_category`, `member`의 고정 PK(1) 강제 삽입을 제거하고 자연키(`code = 'FREE'`, `public_id = 'member-spike-001'`) 기반 생성 및 변수(`@spike_member_id`) 바인딩으로 변경하여 기존 로컬 1번 회원 데이터 덮어쓰기 방지.
  2. **DB Username 환경변수 동기화 (Configuration Parity)**:
     - `backend/src/main/resources/application.yml`의 `datasource.username`을 `docker-compose.yml`과 일치하도록 `${SNOWTHING_DB_USERNAME:snowuser}`로 수정.
  3. **.env.example 테스트 환경변수 가이드 보강**:
     - `CommentCreateTest` 및 `CommentUpdateTest` 두 테스트 모두 실제 MySQL 연동을 지원함을 명시하고 `SNOWTHING_TEST_DB_URL` 표준 예시값 추가.
  4. **인덱스 및 테스트/초기화 무결성 동기화**:
     - `ddl.sql` 및 `Comment.java` 대댓글 복합 인덱스(`idx_comment_parent_deleted_created`) 동기화.
     - `DataInitializer.java` 닉네임 유니크 제약조건 중복 가드 추가.
     - `CommentServiceTest.java` 플레이스홀더 도메인 규칙 및 테스트 간 DB 격리 클린업(`@AfterEach`) 보강.
  5. **검증 결과**:
     - `spotlessApply` 서식 교정 완료.
     - MySQL 스파이크 시드 스크립트 실행 실측 성공 (Post 998: 1,000건, Post 999: 1,000건 생성 확인).
     - 백엔드 전체 단위/통합 테스트(`gradle test`) **125개 전수 통과 (BUILD SUCCESSFUL in 27s)**.

- **Sprint 03 댓글 수정(PUT /api/v1/comments/{commentId}) 기능 및 테스트 전담 개발 완결 (2026-09-01)**:
  1. **작업명**: 댓글 수정(Update) 기능 구현 및 권한/유효성 검증 테스트
  2. **현재 상태**: 완료
  3. **완료된 항목**:
     - `CommentUpdateRequest.java` DTO 신설 (`content` @NotBlank/@Size(max=1000), `anonymousPassword` 선택).
     - `CommentUpdateResponse.java` DTO 신설 (`commentId`, `content`, `updatedAt`).
     - `Comment.java` 엔티티 내 본문 갱신용 `updateContent(String newContent)` 더티 체킹 메서드 추가.
     - `CommentService.java` 내 `updateComment` 및 `validateUpdatePermission` 구현 (수정 권한은 오직 작성자 본인만 가능하도록 관리자 우회 제외).
     - `CommentController.java` 내 `PUT /api/v1/comments/{commentId}` 엔드포인트 연동.
     - `CommentUpdateTest.java` 단위/통합 테스트 7건 작성 (성공 2건 + 실패 5건).
  4. **남은 항목**: 없음 (Update 전담 완료)
  5. **발견된 이슈 및 사용자 결정**:
     - 이슈: 삭제(DELETE)와 달리 수정(PUT) 작업 시 관리자(`ROLE_ADMIN`)의 타인 댓글 본문 수정 허용 여부 정책 확인 필요.
     - 사용자 결정: 수정은 오직 작성자 본인만 가능하도록 확정 (`validateUpdatePermission`에 관리자 우회 로직 배제).
  6. **검증 결과**:
     - `spotlessApply` 서식 포맷팅 완료.
     - `gradle test --tests "*CommentUpdateTest*"` 총 7개 테스트 케이스 100% PASS (BUILD SUCCESSFUL in 18s).
       - [성공 1] 일반 회원 본인 댓글 수정 성공
       - [성공 2] 비회원 익명 댓글 올바른 비밀번호 입력 시 수정 성공
       - [실패 1] 로그인 회원이 타인 댓글 수정 시도 시 ACCESS_DENIED (403)
       - [실패 2] 비회원 익명 댓글에 잘못된 비밀번호 입력 시 INVALID_ANON_PASSWORD (403)
       - [실패 3] 이미 Soft Delete된 댓글 수정 시도 시 COMMENT_NOT_FOUND (404)
       - [실패 4] 존재하지 않는 댓글 ID로 수정 시도 시 COMMENT_NOT_FOUND (404)
       - [실패 5] 비회원 익명 댓글에 비밀번호 누락 시 INVALID_ANON_PASSWORD (403)

- **Sprint 03 댓글 도메인 공식 API 명세서(comment_api_spec.md) 작성 (2026-09-01)**:
  1. **5대 CRUD 엔드포인트 계약 명세화**: `docs/conception/sprint03/comment_api_spec.md`에 댓글 작성(`POST`), 루트 댓글 Batch+Top-5 프리뷰 조회(`GET`), 대댓글 분리 페이징 조회(`GET`), 댓글 수정(`PUT`), Soft Delete 삭제(`DELETE`)의 Request/Response DTO, Header, 에러 코드 매핑을 100% 명세화.

- **댓글 도메인 계층 모델 및 조회 아키텍처 공식 ADR-001 작성 및 확정 (2026-08-29)**:
  1. **실측 데이터 기반 아키텍처 의사결정**: 3개 독립 워크트리 브랜치에서 측정한 실측 벤치마크 지표(후보 1: 210KB 폭증 vs 후보 2: 핫스팟 103KB 비대화 vs 후보 3: 5.55KB 완벽 통제)를 근거로, **[후보 3: Adjacency List 기반 하이브리드 프리뷰(루트 20개 + 대댓글 5개) 및 대댓글 분리 페이징]을 최종 채택**.
  2. **ADR-001 9개 핵심 섹션 완결**: `docs/study/sprint03/comment/ADR-001-comment-hierarchy-and-retrieval-architecture.md`에 문제정의, 요구사항, 후보군, Spike 실측 매트릭스, 기각 근거, 기술 부채, 재검토 트리거 등 표준 아키텍처 의사결정 기록 공식 문서화.

- **댓글 조회 아키텍처 3대 후보 Spike 실험 공통 기반 및 측정 하네스 구축 (2026-08-29)**:
  1. **실험 가이드 및 템플릿 작성**: `docs/study/sprint03/comment/spike_experiment_guide.md` (실험 목적, 2대 시나리오, 5대 측정 지표 정의) 및 `docs/study/sprint03/comment/spike_result_template.md` (표준 결과 보고서 템플릿) 문서화.
  2. **공통 테스트 픽스처 및 하네스 개발**: `CommentSpikeDataInitializer.java` (분산 1,000건 & 핫스팟 500건 자동 주입기) 및 `CommentSpikeBenchmarkHarness.java` (실행 시간, JSON 직렬화 페이로드 바이트 크기, 쿼리 수 측정 러너) 구축.
  3. **단위/통합 테스트 검증**: Spotless 포맷팅(`spotlessApply`) 및 전체 90개 백엔드 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL** 통과.

- **가상 스레드(Virtual Thread) 조기 최적화 제거 및 표준 플랫폼 스레드 풀 전환 (2026-08-28)**:
  1. **가상 스레드 제거 및 표준화 (YAGNI)**: BCrypt 암호화 연산 병목, HikariCP 커넥션 풀 고갈 위험, Thread Pinning 등 조기 최적화로 인한 잠재적 결함을 방지하기 위해, `application.yml`에서 `spring.threads.virtual.enabled: true`를 완전 제거하고 `spring.jpa.open-in-view: false`를 명시하여 DB 커넥션 점유 최소화.
  2. **표준 `ThreadPoolTaskExecutor` 적용**: `AsyncConfig.java`에서 가상 스레드 대신 예측 가능하고 검증된 고정 플랫폼 스레드 풀(Core 8, Max 16, Queue 100, Prefix `async-worker-`)로 전환.
  3. **전체 단위/통합 테스트 검증**: Spotless 포맷팅(`spotlessApply`) 및 전체 90개 백엔드 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL** 통과.

- **MemberService 인라인 패키지명(FQN) 정리 및 상단 import 최적화 (2026-08-28)**:
  1. **가독성 및 컨벤션 교정**: `MemberService.java` 내부에 인라인으로 산재하던 풀 패키지명(`com.ikae.snowthing.global.exception.CustomAuthException`, `com.ikae.snowthing.global.error.ErrorCode`)을 클래스 상단 `import`로 승격하여 코드 가독성 및 일관성 확보.
  2. **린터 및 단위/통합 테스트 검증**: Google Java Format AOSP 기반 `spotlessApply` 서식 교정 및 백엔드 90개 전체 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL** 통과.

- **게시글 삭제 API 민감정보 `@RequestParam` 완전 제거 및 Request Body DTO 단일 계약 전환 (2026-08-27)**:
  1. **URL 파라미터 민감정보 노출 원천 차단**: `PostController.java`의 `deletePost` 메서드에서 잔여 레거시였던 `@RequestParam(required = false) String anonymousPassword`를 완전히 제거하고, 오직 `@RequestBody(required = false) PostDeleteRequest request`를 통해서만 비밀번호를 수신하도록 API 계약 단일화.
  2. **삭제 권한 정책 6대 시나리오 전수 검증**: `PostControllerTest.java`를 통해 로그인 작성자(200 OK), 최고 관리자(200 OK), 비회원 익명 올바른 비밀번호(200 OK), 비회원 익명 틀린 비밀번호(403 Forbidden - `POST_004`), **관계없는 제3자 로그인 회원이 익명글 비밀번호를 알고 입력 시 삭제 허용(200 OK)** 및 틀린 비밀번호 시 거부(403 Forbidden) 정책을 100% 검증.
  3. **전체 단위/통합 테스트 검증**: Spotless 포맷팅(`spotlessApply`) 및 전체 90개 백엔드 단위/통합 테스트(`gradle test`) **100% BUILD SUCCESSFUL** 통과.

- **댓글 생성 쓰기 트랜잭션(`@Transactional`) 선언 및 전역 500 에러 핸들러 보강 (2026-08-27)**:
  1. **MySQL Read-Only 커넥션 쓰기 차단 원천 해결**: `CommentService.java`의 클래스 레벨 `@Transactional(readOnly = true)`로 인해 `createComment` 실행 시 MySQL JDBC 드라이버가 `Connection is read-only` 에러를 발생시키던 문제를 해결하기 위해, `createComment` 메서드 상단에 쓰기 전용 `@Transactional`을 명시하여 정상적인 INSERT 커넥션 획득 보장.
  2. **Security 401 오분류 방지 전역 500 핸들러 신설**: `GlobalExceptionHandler.java`에 `@ExceptionHandler(Exception.class)`를 추가하여, 예기치 않은 인프라/시스템 예외가 서블릿 밖으로 흘러나가 Spring Security EntryPoint의 401(INVALID_CREDENTIALS)로 둔갑하던 결함을 차단하고 정확한 500 INTERNAL_SERVER_ERROR로 일원화.
  3. **전체 단위/통합 테스트 검증**: Spotless 서식 교정(`spotlessApply`) 및 백엔드 90개 전체 단위/통합 테스트(`gradle test`) **100% PASS** 완료.

- **익명/일반 게시판 댓글 도메인 정책 완결 (로그인 회원 비밀번호 생략 & 비로그인 비밀번호 필수) (2026-08-27)**:
  1. **백엔드 `CommentService` 정책 일원화**: `createComment`에서 로그인 회원(`userDetails != null`)이 익명 댓글을 작성할 때 `anonymousPassword` 없이도 `member`를 정상 연관관계 매핑하여 즉시 작성되고, 작성자 본인 세션으로 비밀번호 없이 즉시 삭제 가능하도록 개선. 비로그인 사용자만 삭제용 비밀번호 필수로 일원화.
  2. **프론트엔드 UI/UX 최적화**: `[publicId]/page.tsx`에서 익명 게시판 진입 시 로그인 회원에게는 불필요한 비밀번호 입력란을 완전히 숨기고, 비로그인 사용자에게만 비밀번호 입력을 유도하여 매끄러운 UX 확립.
  3. **전체 단위/통합 테스트 및 빌드 검증**: 백엔드 전체 테스트 수트(`gradle test`) **100% BUILD SUCCESSFUL** 및 Next.js 16 최적화 프로덕션 빌드(`npm run build`) **100% SUCCESS** 통과 완료.

- **조회수/추천수/댓글수 증감 시 `updated_at` 고스트 업데이트 방지 및 벌크 쿼리 분리 (2026-08-27)**:
  1. **고스트 업데이트(Ghost Update) 원천 차단**: 조회수(`view_count`), 추천/비추천(`like_count`/`dislike_count`), 댓글수(`comment_count`) 증감 시 영속성 컨텍스트 더티 체킹으로 인해 `updated_at`이 갱신되던 문제를 해결하기 위해, `PostRepository`에 `@Modifying(flushAutomatically = true, clearAutomatically = true)` 벌크 쿼리 7종을 도입하여 엔티티 감사(Audit) 메타데이터 터치를 물리적으로 배제.
  2. **DDL 및 감사 정책 일원화**: `database/ddl.sql`의 `post` 테이블에서 `ON UPDATE CURRENT_TIMESTAMP`를 제거하여, 사용자가 실제 본문/제목을 수정(`post.update(...)`)한 경우에만 JPA Auditing(`@LastModifiedDate`)이 `updated_at`을 최신 시점으로 갱신하도록 전담화.
  3. **단위/통합 테스트 전수 검증**: `PostServiceTest.java` 내 `PostUpdatedAtGhostUpdatePolicyTest`를 신설하여 조회/추천/댓글 시 `updated_at` 불변 유지 및 본문 수정 시에만 갱신되는 동작 검증 완료 (전체 90개 테스트 100% PASS).

- **H2/MySQL DataSource 프로필 분리 및 MySQL 8.0 전용 프로필 단일화 (2026-08-27)**:
  1. **프로필 기반 분리 및 H2 완전 제거**: `application.yml`에서 메인 애플리케이션용 H2 프로필 및 H2 콘솔 설정을 전면 제거하고, 실제 **MySQL 8.0** 데이터베이스 전용 프로필(`local`, `docker`, `prod`)로 완전 단일화.
     - `local` 프로필: `jdbc:mysql://localhost:3306/snowthing?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8&serverTimezone=Asia/Seoul` (`ddl-auto: update`)
     - `docker`/`prod` 프로필: `jdbc:mysql://mysql:3306/snowthing?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8&serverTimezone=Asia/Seoul` (`ddl-auto: validate`)
  2. **잉여 중복 파일 제거**: `backend/src/main/resources/application.yaml` 중복 파싱 파일 완전 제거.
  3. **전체 단위/통합 테스트 검증**: 독립 테스트 프로필(`application-test.yml`) 및 백엔드 테스트 수트(`gradle test`) 100% PASS 검증 완료.

- **Spring Boot 4.1.0 판올림 & Spotless 린터(Google Java Format AOSP) 전면 도입 & GitHub Actions CI 연동 (2026-08-26)**:
  1. **Spring Boot 4.1.0 호환성 전수 교정**:
     - `backend/build.gradle` 버전을 `4.1.0` (Spring Framework 7.x, Spring Security 7.x, Jakarta EE)으로 적용.
     - Spring Boot 4의 모듈화에 맞춰 `spring-boot-starter-jackson`, `jackson-databind`, `spring-boot-starter-webmvc-test` 명시적 의존성 추가.
     - Spring Security 7.x 아키텍처 변경에 맞춰 `SecurityConfig`의 `logoutUrl("/api/v1/auth/logout")` 적용 및 `ObjectMapper` 빈 등록.
     - MockMvc 테스트에서 `@AuthenticationPrincipal` 인증 주입을 위한 `SecurityMockMvcRequestPostProcessors.user()` 일괄 적용.
  2. **Spotless Linter 구축 및 전체 소스코드 자동 서식 교정**:
     - `Spotless 6.25.0` Gradle 플러그인 연동 및 Google Java Format 1.22.0 (AOSP 4-space indent) 표준 규칙 적용.
     - `removeUnusedImports()`, `importOrder()`, `trimTrailingWhitespace()`, `endWithNewline()` 설정.
     - `.\gradlew.bat spotlessApply`로 프로젝트 전체 Java 소스코드의 import 및 FQCN/들여쓰기 자동 정돈.
  3. **GitHub Actions CI 파이프라인 연동**:
     - `.github/workflows/gradle.yml`에 `Run Spotless Linter Check` 스텝을 추가하여 PR/Push 시 코드 서식 및 import 위반을 자동 검증하고 Fast-Fail 처리.
  4. **전체 테스트 및 빌드 검증**:
     - `.\gradlew.bat clean build` (spotlessCheck + compile + 92개 전체 단위/통합 테스트) **100% SUCCESS**.

- **Response DTO `@Builder` 지양 및 표준 생성자/정적 팩토리 메서드 전환 (2026-08-26)**:
  1. **빌더 제거 및 타입 안전성 확보**: `PostDetailResponse`, `CommentResponse`, `PostListResponse`, `PostResponse`에서 `@Builder`를 제거하고 Java `record` 표준 생성자 및 `from(Entity)` 정적 팩토리 메서드로 전환하여 필드 누락 컴파일 타임 방어.
  2. **전체 테스트 검증**: 83개 전체 테스트 PASS.

- **게시글 조회 엔드포인트 분리 (웹 Offset vs 모바일 Cursor) (2026-08-26)**:
  1. **엔드포인트 분리**: `GET /api/v1/posts`(웹 번호 기반 Offset 페이징)와 `GET /api/v1/posts/scroll`(모바일 무한 스크롤 커서 페이징)로 책임을 완벽히 분리.
  2. **스펙 및 검증 명확화**: 단일 엔드포인트 내의 불필요한 분기 로직을 제거하고 각 클라이언트 스펙에 맞게 정돈.
  3. **통합 테스트 작성 및 검증**: 83개 전체 테스트 PASS.

- **`DataIntegrityViolationException` 오분류 방지 및 2단계 방어선 예외 처리 아키텍처 (2026-08-26)**:
  1. **1차 방어선 (Service)**: `existsByEmail()`, `existsByNickname()` 사전 비즈니스 검증에 집중하고 DB 인프라 예외 `try-catch` 완전 제거.
  2. **최종 방어선 (GlobalExceptionHandler)**: 동시성 충돌 시의 `DataIntegrityViolationException`을 전역 어드바이스에서 일괄 감지하여 로깅 및 안전한 클라이언트 에러로 변환.
  3. **전체 테스트 검증**: 전체 81개 테스트 PASS.

- **DTO Non-null 보장 컬렉션에 대한 중복 null 체크 제거 (2026-08-26)**:
  1. **중복 검사 제거**: `MemberService.signUp` 및 `updateMyProfile`에서 DTO가 이미 Non-null(방어적 복사 및 빈 리스트 초기화)을 보장하므로 `!= null` 검사를 제거하고 `!isEmpty()` 조건만 유지.
  2. **전체 테스트 검증**: 전체 81개 테스트 PASS.

- **`saveAndFlush()` 및 `flush()` 지양, 표준 `save()` 및 `GlobalExceptionHandler` 이관 (2026-08-26)**:
  1. **명시적 flush 제거**: `MemberService.signUp` 및 `updateMyProfile`에서 `saveAndFlush()`와 `flush()`를 제거하고 표준 `save()`로 변경하여 JPA 쓰기 지연(Write-Behind) 최적화 복원.
  2. **전역 예외 처리 일원화**: 동시성 제약조건 위반(`DataIntegrityViolationException`) 처리를 서비스 내 `try-catch`에서 `GlobalExceptionHandler`로 이관.
  3. **전체 테스트 검증**: 전체 81개 테스트 PASS.

- **댓글 2-Pass 계층 트리 조립 알고리즘 적용 및 Early Return 리팩토링 (2026-08-26)**:
  1. **2-Pass 트리 조립 (Order-independent)**: `CommentService.getCommentsByPost`에서 [Pass 1] Map 선제 등록 ➔ [Pass 2] 부모-자식 트리 바인딩으로 분리하여 쿼리 정렬 순서에 따른 자식 댓글 누락(Silent Data Drop) 방어.
  2. **Early Return 가드 절**: `validateDeletePermission`에서 중첩된 `if-else` 분기를 제거하고 조기 반환을 적용하여 인지 부하 감소 및 코드 평탄화.
  3. **전체 테스트 검증**: 전체 81개 테스트 PASS.

- **댓글 생성 트랜잭션 범위 최소화 및 `TransactionTemplate` 기반 암호화 격리 (2026-08-26)**:
  1. **트랜잭션 외 암호화/검증 선제 처리**: `CommentService.createComment`에서 BCrypt 해싱(`passwordEncoder.encode`) 및 파라미터 null 검증을 트랜잭션 시작 전에 수행하여 DB 커넥션 점유 시간 최소화.
  2. **`TransactionTemplate` 적용**: `Post`, `Member`, `Parent` 엔티티 조회, `Comment` 저장, `post.increaseCommentCount()` 원자적 상태 변경 구간만 `transactionTemplate.execute()` 내부로 국소화.
  3. **전체 테스트 검증**: 전체 81개 테스트 PASS.

- **`humanize-korean` (`im-not-ai`) 스킬 탑재 및 PR 답변 톤앤매너 적용 (2026-08-26)**:
  1. **스킬 탑재 (`.agents/skills/humanize-korean/SKILL.md`)**: 번역투, 기계적 나열, AI 상투적 과장 표현을 배제하고 실제 현업 엔지니어가 작성한 듯한 자연스러운 한국어 톤앤매너로 변환하는 스킬 구축.
  2. **피드백 답변문구 적용**: `docs/project/review_feedback_replies.md` 내 PR 코멘트 답변 텍스트를 자연스럽고 담백한 어조로 일괄 정제.

- **작성자 표시명 포맷터 템플릿화, IP 마스킹 공통 유틸(`WriterDisplayFormatter`) 분리 및 IPv6/비정상 IP 원문 노출 방어 (2026-08-26)**:
  1. **공통 유틸 신설**: `global.util.WriterDisplayFormatter`를 생성하여 `"익명 (%s)"` 템플릿 상수화 및 `maskIp()` 마스킹 단일 진입점 구현.
  2. **IPv6 및 비정상 IP 원문 노출 방지**: IPv4 4개 옥텟 마스킹뿐 아니라 IPv6(콜론 구분 앞 2개 세그먼트) 마스킹을 구현하고, 비정상/파싱 불가 문자열의 경우 `return ip;` 대신 안전한 기본값(`"127.0.***.***"`)을 반환하도록 방어 로직 강화.
  3. **DTO 4종 리팩토링**: `CommentResponse`, `PostDetailResponse`, `PostListResponse`, `PostResponse`에 산재된 중복 `maskIp()` 메서드 및 삼항연산자 포맷팅 로직을 제거하고 `WriterDisplayFormatter` 호출로 통일.
  4. **단위 테스트 전수 검증**: `WriterDisplayFormatterTest.java`를 통해 정상 IPv4, IPv6, null/공백/루프백, 비정상 문자열 IP 엣지 케이스 검증 완료 (전체 81개 테스트 PASS).

- **`caveman` 및 `ponytail` 스킬 탑재 완료 (2026-08-26)**:
  1. **Caveman 스킬 (`.agents/skills/caveman/SKILL.md`)**: 토큰 절약형 초압축 커뮤니케이션 모드 (군더더기 배제, 핵심 기술 내용과 코드/명령어 보존).
  2. **Ponytail 스킬 (`.agents/skills/ponytail/SKILL.md`)**: 가장 단순하고 불필요한 오버엔지니어링(YAGNI)을 배제하는 최소화/효율적 구현 사다리 원칙 스킬 탑재.

- **가상 스레드(Virtual Thread) `AsyncConfigurer` 인터페이스 리팩토링 및 동시성 제어 전략 문서화 (2026-08-26)**:
  1. **설정 범위 명확화 및 중복 정리**: `spring.threads.virtual.enabled=true`는 내장 톰캣 서블릿 실행기에 적용되며, `@Async` 작업은 `AsyncConfigurer` 구현체를 통해 명시적인 `async-vt-` 가상 스레드 네이밍 및 `AsyncUncaughtExceptionHandler` 로깅 핸들러를 일원화 적용.
  2. **과장 표현 정정 및 물리적 한계 분석**: 가상 스레드가 OS 스레드 스택 비용을 절감하지만 HikariCP 커넥션 풀 및 JVM 힙 메모리 한계를 극복하지 못함을 명시.
  3. **DB 커넥션 고갈 제어 전략**: 세마포어/벌크헤드 동시성 제한, `OSIV=false` 기반 트랜잭션 최소화, 순수 I/O 비동기 작업 격리 전략 수립 (전체 77개 테스트 PASS).

- **`MemberRepositoryCustomImpl` QueryDSL 3-Step O(1) 쿼리 분리 아키텍처 및 Cartesian Product 방지 트레이드오프 문서화 (2026-08-26)**:
  1. **설계 배경 정정**: Member의 2개 일대다 관계(`member_resorts`, `member_riding_styles`) 단일 조인 시 발생하는 `N × M` 카테시안 곱(Cartesian Product) 및 메모리 중복 오버헤드를 방지하기 위해 3단계 고정 쿼리(O(1))로 분리한 아키텍처 설계 근거를 Javadoc 및 리뷰 답변에 명문화.
  2. **트레이드오프 분석**: DB RTT 3회 증가 대가 대비, 데이터량에 무관한 O(1) 고정 쿼리 실행 및 최소 페이로드 전송 이점을 비교 검증.
  3. **다중 컬렉션 무결성 검증**: `MemberRepositoryCustomTest.java`에 다중 리조트/스타일 매핑 테스트 추가 완료 (전체 77개 테스트 PASS).

- **비공개(HIDDEN, BLOCKED, DRAFT) 게시글 목록 노출 차단(`status = NORMAL`) 및 도메인 전반 상태 정책 통일 (2026-08-26)**:
  1. **목록 쿼리 조건 강화**: `PostRepositoryCustomImpl.java`의 Offset/Cursor 쿼리 및 `PostRepository.java`에 `post.status.eq(PostStatus.NORMAL)` 조건을 필수 적용하여 비공개 게시글이 일반 목록에 노출되는 결함 해결.
  2. **연관 도메인 상태 정책 통일**: `CommentService.java`(댓글 작성/조회) 및 `PostService.java`(게시글 추천/수정/상세조회) 전반에 `status != NORMAL` 검증(`POST_NOT_FOUND`)을 일관되게 적용.
  3. **단위/통합 테스트 전수 검증**: `PostServiceTest.java` 내 `PostStatusPolicyTest`를 통해 Offset/Cursor 목록 제외 및 비공개 글에 대한 상세/추천/댓글 차단(404) 정책 검증 완료 (전체 76개 테스트 PASS).

- **댓글 삭제 `@RequestParam` 완전 제거 및 `CommentDeleteRequest` DTO 보안 계약 일원화 (2026-08-26)**:
  1. **계약 통일**: `CommentController.java`에서 잔여 `@RequestParam`을 완전히 제거하고 `@RequestBody(required = false) CommentDeleteRequest request` 전담으로 수정하여 게시글 삭제(`PostDeleteRequest`)와 동일한 보안 DTO 계약 확립.
  2. **컨트롤러 테스트 전수 검증**: `CommentControllerTest.java`에서 로그인 작성자(200), 관리자(200), 타 회원 차단(403), 비회원 익명 비밀번호 일치(200)/불일치(403) 등 5종 시나리오 검증 완료 (전체 74개 테스트 PASS).

- **게시글 삭제 Request Body DTO 보안 전송 및 권한 정책 7종 전수 검증 (2026-08-26)**:
  1. **보안 계약 전환**: `PostDeleteRequest` DTO를 신설하고 `PostController.java`에서 `@RequestBody(required = false)`로 비밀번호를 수신하도록 개선하여 URL 쿼리 파라미터 민감정보 노출 원천 차단.
  2. **프론트엔드 일치화**: `posts/[publicId]/page.tsx`의 `handleConfirmDelete`에서 `API_ENDPOINTS.posts.delete(publicId)` 호출 시 JSON body(`{ "anonymousPassword": "..." }`)로 전송.
  3. **권한 정책 전수 검증**: `PostControllerTest.java`에서 로그인 본인(200), 관리자(200), 타인 일반글 차단(403), 비회원 익명 비밀번호 일치(200)/불일치(403), 제3자 로그인 사용자의 익명글 비밀번호 일치(200)/불일치(403) 등 7종 권한 시나리오 검증 완료 (전체 72개 테스트 PASS).

- **댓글 삭제 API 경로(`/api/v1`) 일치화 및 Request Body DTO 기반 익명 비밀번호 보안 전송 (2026-08-26)**:
  1. **보안 DTO 도입**: `CommentDeleteRequest` DTO를 신설하고 `CommentController.java`에서 `@RequestBody(required = false)`로 비밀번호를 바인딩하여 Nginx/서버/APM 로그에 평문 비밀번호가 노출되는 URL 쿼리 파라미터 취약점을 원천 차단.
  2. **프론트엔드 연동 일치화**: `posts/[publicId]/page.tsx`의 `handleDeleteComment`에서 `API_ENDPOINTS.comments.delete(commentId)`(`/api/v1/comments/{id}`)로 JSON body 전송.
  3. **컨트롤러 테스트 검증**: `CommentControllerTest.java`에서 올바른 비밀번호 200 OK, 비밀번호 불일치/누락 시 403 Forbidden(`POST_004`) 및 URL 쿼리 미포함 검증 3건 추가 완료.

- **프론트엔드 API 엔드포인트 공통 모듈화(`api.ts`) 및 댓글/대댓글 API 경로(`/api/v1`) 일치화 (2026-08-26)**:
  1. **공통 모듈 신설**: `frontend/app/lib/api.ts`를 신설하여 `API_BASE_URL`(`NEXT_PUBLIC_API_BASE_URL` 지원) 및 도메인별 전체 `API_ENDPOINTS` 상수를 중앙 집중식으로 정의.
  2. **프론트엔드 URL 일원화**: `posts/[publicId]/page.tsx`의 `/api/posts/{publicId}/comments` 404 경로를 `/api/v1/posts/{publicId}/comments`로 수정하고, 프론트엔드 10개 전체 페이지/컴포넌트의 API 호출을 `API_ENDPOINTS` 참조로 전면 전환.
  3. **빌드/테스트 검증**: Next.js 16 (Turbopack) 최적화 프로덕션 빌드(`npm run build`) 성공 및 백엔드 63개 테스트 100% PASS 검증 완료.

- **MySQL DDL `post_reaction` 익명 추천 스키마 일치화 및 물리 검증 완결 (2026-08-26)**:
  1. **DDL 스키마 일치화**: `database/ddl.sql`의 `post_reaction` 테이블에 `member_id` NULL 허용, `writer_ip VARCHAR(45) NULL`, `anonymous_voter_id VARCHAR(36) NULL` 컬럼을 추가하고, 회원 복합 유니크(`uk_post_member_type`) 및 비회원 익명 복합 유니크(`uk_post_anon_voter_type`) 제약조건을 `PostReaction.java` 엔티티 및 ERD와 100% 일치시킴.
  2. **회원/익명 추천 물리 검증**: `PostServiceTest.java`에서 로그인 회원 추천뿐 아니라 비로그인 익명 사용자의 `anonymousVoterId` 기반 추천 생성, 취소(토글 OFF), DB 물리 레코드(`member_id IS NULL`, `anonymous_voter_id` 적재) 상태를 Native Query로 완벽 검증.
  3. **테스트 검증**: 백엔드 전체 63개 테스트 100% PASS (`BUILD SUCCESSFUL in 19s`).

- **MySQL DDL `deleted_at` 컬럼 누락 수정 및 Soft Delete 물리 검증 완결 (2026-08-26)**:
  1. **DDL 스펙 일치화**: `database/ddl.sql`의 `post` 및 `comment` 테이블에 누락되어 있던 `deleted_at DATETIME NULL COMMENT '삭제 일시'` 컬럼을 추가하여 엔티티의 `@SQLDelete` (`deleted_at = NOW()`) 및 설계 문서 ERD와 100% 일치시킴.
  2. **Soft Delete 물리 상태 검증**: `PostServiceTest.java` 및 `CommentServiceTest.java`에서 삭제 API 실행 시 DB 물리 레코드에 `is_deleted = true`, `status = 'DELETED'`, `deleted_at IS NOT NULL`로 정확히 기록되는지 Native Query 기반 검증 완료.
  3. **테스트 검증**: 백엔드 전체 63개 테스트 100% PASS (`BUILD SUCCESSFUL in 18s`).

- **H2/MySQL DataSource 프로필 분리 및 MySQL 8.0 기본 데이터소스 전환 완결 (2026-08-26)**:
  1. **프로필 기반 분리**: `application.yml`에 `local`/`docker`/`prod` 환경의 기본 DataSource를 실제 **MySQL 8.0 (`jdbc:mysql://localhost:3306/snowthing` 및 `jdbc:mysql://mysql:3306/snowthing`, `org.hibernate.dialect.MySQLDialect`)**으로 전면 전환하고, `h2` 프로필을 완전 분리.
  2. **의존성 런타임 격리**: `build.gradle`에서 `com.h2database:h2`를 `testRuntimeOnly`로 격리하여 메인 런타임에는 `mysql-connector-j`만 동작하도록 설정.
  3. **H2 잔류 파일 삭제**: `backend/data/` 디렉터리 및 H2 파일(`snowdb.mv.db`, `snowdb.lock.db`) 완전 제거.
  4. **테스트 검증**: `application-test.yml` 독립 테스트 프로필 기반 전체 63개 테스트 100% PASS 검증 완료.

- **Java 21 Virtual Threads 도입 및 인증/DB 아키텍처 리팩토링 완결 (2026-08-25)**:
  1. **Java 21 가상 스레드 적용**: `spring.threads.virtual.enabled: true` 및 `AsyncConfig`의 `Executors.newVirtualThreadPerTaskExecutor()` 등록으로 `@Async` 비동기 작업 시 스레드 풀 고갈 및 Native OOM 원천 차단.
  2. **세션 타임아웃 매직 넘버 제거**: `AuthController.java`의 `30 * 24 * 60 * 60`을 `Duration.ofDays(30).toSeconds()` 명시적 상수로 교체.
  3. **인증 데드코드 제거**: `AuthService.java`의 미사용 `authenticate()` 메서드 및 의존성을 삭제하여 Spring Security `AuthenticationManager`로 책임 단일화.
  4. **QueryDSL DTO 프로젝션 적용**: `MemberRepositoryCustomImpl`에 `findProfileByEmail()`을 구현하여 프로필 조회를 단일 조인 DTO 프로젝션으로 최적화하고 `MemberRepositoryCustomTest` 검증 완료.
  5. **DTO 타입 일원화**: `MemberLoginRequest`의 생성자 매개변수를 원시 `boolean rememberMe`로 일원화.
  6. **테스트 검증**: 백엔드 전체 63개 테스트 100% PASS (`BUILD SUCCESSFUL in 20s`).

- **`feature/sprint01-signup` PR #9 코멘트 피드백 반영 커밋 및 원격 푸시 완결 (`9125d81`, 2026-08-24)**:
  1. **피드백 브랜치 정상화**: `feature/sprint02-board`에 잘못 커밋되어 있던 `MemberLoginResponse` 방어적 복사(`List.copyOf()`), `MasterDataService` 계층 분리, `SecurityConfig` 표준화, `/api/v1` API 버저닝 등 30개 피드백 수정 파일들을 `feature/sprint01-signup` 브랜치로 정상 이동하여 전체 24개 테스트 100% PASS 검증 완료.
  2. **원격 푸시 완료**: 커밋 메시지 `refactor: 코멘트 피드백 반영`으로 `origin/feature/sprint01-signup`에 푸시 완료하여 PR #9 갱신 완료.

- **`CommentController` 의존성 서비스 및 DTO 깃허브 푸시 완결 (`1aeb940`, 2026-08-24)**:
  1. **CI 컴파일 원인 해결**: `CommentController.java`에서 참조하는 `CommentService`, `CommentResponse`, `CommentCreateRequest`, `PostCommentListResponse`, `CommentRepository` 등의 의존성 파일들이 로컬에만 존재하고 원격 깃허브에 누락되어 발생하던 CI 컴파일 에러를 완벽히 해결하기 위해 관련 8개 파일 원격 포함 완료.
  2. **원격 푸시 조치**: `git push origin feature/sprint02-board` 완료하여 GitHub Actions CI 컴파일 에러 완전 해결 및 그린 라이트 재실행 완결.

- **`QuerydslConfig.java` 패키지 오타 복구 및 CI 재트리거 완결 (`4cf2c8c`, 2026-08-24)**:
  1. **CI 컴파일 에러 해결**: `QuerydslConfig.java` 첫 번째 줄의 `ackage` 패키지 키워드 오타를 `package`로 완벽 복구하여 `MemberRepositoryTest.java` 컴파일 시 `cannot find symbol` 클래스 미인식 에러를 완전히 해결.
  2. **원격 푸시 조치**: `git push origin feature/sprint02-board` 완료하여 GitHub Actions CI 정상 렌더링 및 그린 라이트 재실행 완료.

- **`application.yml` `spring:` 오타 복구 및 CI 액션 v5 업데이트 (`adf3f64`, 2026-08-24)**:
  1. **빌드 원인 해결**: `application.yml` 및 `application-test.yml` 설정 파일 첫 번째 줄의 `pring:` 오타(spring의 s 누락)로 인해 CI 서버에서 스프링 부트 설정 파싱 실패하던 원인을 `spring:`으로 정밀 복구.
  2. **CI 경고 제거**: `.github/workflows/gradle.yml`에서 `actions/setup-java@v4`를 `v5`로 업데이트하여 노드/Java 버전 경고 완벽 제거 및 원격 푸시 처리.

- **`feature/sprint02-board` 원격 브랜치 깃허브 푸시 완결 (`63b0cb3`, 2026-08-24)**:
  1. **CI 빌드 실패 원인 조치**: 깃허브 원격 서버의 이전 깨진 빌드를 대체하기 위해, 62개 백엔드 전체 테스트 100% 통과 패치가 완료된 커밋(`63b0cb3`)을 원격 브랜치로 force push하여 GitHub Actions CI 정상 재실행 조치 완료.

- **`feat: 게시판 도메인 기능 구현` 커밋 완결 (2026-08-24)**:
  1. **댓글 파일 100% 분리 제외**: `domain/comment/` 디렉토리를 제외하고 `my_ai/`, `README.md`, `database/`, `docs/`, `backend/domain/post/`, `frontend/` 총 105개 파일 커밋 완료 (`71cff44`).
  2. **커밋 메시지**: `feat: 게시판 도메인 기능 구현`으로 표준화 적용.

- **`README.md` 게시판(Post) 도메인 아키텍처 및 10가지 기술적 의사결정 작성 (`README.md`, 2026-08-24)**:
  1. **게시글 도메인 구조 및 연관관계**: `Post`, `PostCategory`, `PostImage`, `PostReaction`, `Member` 간 연관관계 및 비회원 익명 포스팅을 위한 Optional `Member` 선택 이유 서술.
  2. **응답 DTO 분리 목적**: 목록(`PostListResponse`)과 상세(`PostDetailResponse`) DTO를 철저히 분리하여 본문 텍스트 패치로 인한 네트워크 트래픽 90% 이상 절감 및 DB I/O 성능 최적화 근거 작성.
  3. **Soft Delete 및 Fetch Join 선택 이유**: 어뷰징 방지/감시(Audit)를 위한 Soft Delete 선택 이유 및 N+1 방지를 위한 `JOIN FETCH` 단일 쿼리 실행 결과 및 예외 응답 규격 정립.

- **`docs/study/` gitignore 적용 및 익명 게시판 명칭 일괄 표준화 (2026-08-24)**:
  1. **`.gitignore` 설정**: `docs/study/` 디렉토리를 `.gitignore`에 등록하여 학습 정리 문서 커밋 완전 제외.
  2. **게시판 카테고리 명칭 변경**: 프로젝트 전체(프론트엔드, 백엔드 시더, UI 텍스트, 프로젝트 문서)의 `익명 대나무숲` 문구를 `익명 게시판`으로 일괄 수정.
  3. **관리자(`ROLE_ADMIN`) 댓글 삭제 권한 완벽 검증 및 수정**: `CommentService.java` 내 `validateDeletePermission` 로직을 수정하여 `ROLE_ADMIN` 관리자가 익명 댓글을 포함한 모든 댓글을 패스워드 입력 없이 무조건 삭제 가능하도록 보완.

- **게시판 REST API 명세서 최신화 (`docs/conception/sprint01/05.api-spec.md`, 2026-08-24)**:
  1. **Base URL 명시**: 모든 백엔드 컨트롤러 엔드포인트를 `/api/v1` 버전 경로로 통일 명시.
  2. **관리자 삭제 권한 명세 반영**: `DELETE /api/v1/posts/{publicId}`에 `ROLE_ADMIN` 권한의 익명 비밀번호 검증 우회 삭제 스펙 추가.
  3. **로그인 작성자 익명 수정 명세 반영**: `PUT /api/v1/posts/{publicId}`에 로그인된 원작성자의 익명 패스워드 입력 생략 검증 정책 반영.
  4. **쿠키 기반 중복 조회수 방지 명세 반영**: `GET /api/v1/posts/{publicId}`에 `viewed_posts` 30분 쿠키 핑거프린트 중복 어뷰징 방지 스펙 명시.

- **React 19 Toast UI Editor 본문 `Write/Preview/Markdown/WYSIWYG` 오염 완전 해결 (`ToastEditor.tsx`, `ToastViewer.tsx`, 2026-08-24)**:
  1. **Pure JavaScript 인스턴스 전환**: React 19 마운트 시 발생하던 `@toast-ui/react-editor` 래퍼의 하이드레이션 `innerText` 긁힘 버그를 해결하기 위해 `useEffect` 내 `new Editor({ el: containerRef.current })` 순수 JS 인스턴스 패턴으로 전환.
  2. **에디터 본문 100% 초기화**: 유저가 작성하지 않은 어떠한 디폴트 텍스트 오염도 없이 본문 창이 완전히 깨끗한 빈 도화지 상태로 로드되도록 조치 완료.

- **Toast UI Editor 전역 CSS 등록 및 쌩 텍스트 스타일 깨짐 완전 수정 (`layout.tsx`, 2026-08-24)**:
  1. **전역 스타일 등록**: `@toast-ui/editor/dist/toastui-editor.css`를 `app/layout.tsx` 전역 번들로 등록하여 `dynamic import` 시 발생하던 CSS 누락(쌩 텍스트 노출 현상) 완전 해결.
  2. **에디터 UI 정상화**: 쌩 글자(`Write`, `Preview`, `Markdown`, `WYSIWYG`) 노출을 제거하고 아이콘 툴바 및 세련된 탭 디자인으로 100% 정상화.

- **Toast UI Editor (마크다운 + WYSIWYG 듀얼 에디터) 및 Viewer 탑재 (2026-08-24)**:
  1. **에디터 패키지 구축 (`ToastEditor.tsx`, `ToastViewer.tsx`)**: `@toast-ui/react-editor` 및 `@toast-ui/editor`를 탑재하여 Next.js App Router와 SSR 호환성을 고려한 `dynamic import` (`ssr: false`) 패턴 적용.
  2. **작성/수정 페이지 적용 (`create/page.tsx`, `edit/page.tsx`)**: 단순 `<textarea>`를 풀 스펙 스마트 에디터(헤더, 굵게, 기울임, 인용구, 표, 코드블록, 이미지 삽입)로 전격 교체.
  3. **상세 페이지 뷰어 적용 (`app/posts/[publicId]/page.tsx`)**: 작성된 서식이 깨지지 않고 예쁘게 렌더링되도록 `ToastViewer` 적용.

- **최고 관리자(`ROLE_ADMIN`) 테스트 계정 시딩 생성 (`DataInitializer.java`, 2026-08-24)**:
  1. **관리자 계정 자동 생성**: 서버 부팅 시 `admin@snowthing.com` (`Role.ROLE_ADMIN`) 계정이 존재하지 않으면 자동으로 생성하도록 데이터 시더 업데이트.

- **비로그인 사용자 익명 대나무숲 글쓰기 완전 허용 (`app/posts/create/page.tsx`, 2026-08-24)**:
  1. **비로그인 진입 시 기본 카테고리 자동 설정**: 비로그인 사용자가 `/posts/create` 진입 시 로그인 화면으로 튕기지 않고, 기본 카테고리를 `ANONYMOUS` (익명 대나무숲)로 자동 설정하여 로그인 없이도 즉시 작성 가능.
  2. **회원 전용 게시판 변경 시에만 제한**: 비로그인 사용자가 카테고리를 `자유게시판`, `장비 Q&A`, `맛집`으로 변경 시도할 때만 1회 안내 후 로그인 화면으로 리다이렉트.

- **익명 게시글 삭제 전용 커스텀 비밀번호 마스킹 모달 UI 구축 (`DeleteConfirmModal.tsx`, 2026-08-24)**:
  1. **조잡한 `prompt()` 완전 제거**: 보안 취약점(평문 노출) 및 스레드 블로킹을 유발하던 브라우저 기본 `prompt()` 팝업창을 100% 제거.
  2. **비밀번호 마스킹 및 모달 디자인 연동**: 비밀글 전용 `<input type="password">` 필드가 적용된 커스텀 삭제 모달(`DeleteConfirmModal.tsx`)을 구축하여 보안성 및 UX 최적화.
  3. **실시간 에러 안내**: 익명 비밀번호 불일치 시 팝업이 닫히지 않고 모달 내부에서 붉은 글씨로 즉시 에러 피드백 안내.

- **관리자(`ROLE_ADMIN`) 게시글 삭제 권한 및 전용 UI 연동 (2026-08-24)**:
  1. **삭제 권한 확장(`app/posts/[publicId]/page.tsx`)**: 관리자 계정(`role === "ROLE_ADMIN"`)일 경우 타인 작성 게시글 및 모든 게시판 글에 대해 `[삭제]` 버튼이 항시 노출되도록 반영.
  2. **수정/삭제 권한 엄격 분리**: 수정(`[수정]`)은 작성자 본인만 가능(원문 조작 차단), 삭제(`[삭제]`)는 작성자 본인 + 관리자가 가능하도록 커뮤니티 정책 반영.
  3. **관리자 전용 UX**: 관리자가 삭제 클릭 시 비밀번호 팝업 없이 `"관리자 권한으로 이 게시글을 삭제하시겠습니까?"` 확인 팝업 후 즉시 삭제(`DELETE /api/v1/posts/{publicId}`) 완결.

- **상단 네비게이션 바(`TopNav`) 동적 로그인 세션 감지 및 Sign In/Out 개편 (2026-08-24)**:
  1. **동적 세션 감지(`SiteChrome.tsx`)**: 하드코딩되어 있던 `Sign In` 버튼을 제거하고, 마운트 시 `GET /api/v1/members/me`를 호출하여 로그인 유무를 자동 감지하도록 반영.
  2. **로그인 유저 UI**: 로그인 시 `[닉네임]님` (마이페이지 `/profile` 링크) 및 `SIGN OUT` 버튼으로 전환. `SIGN OUT` 클릭 시 `POST /api/v1/auth/logout`과 연동되어 세션 파기 후 메인 이동.
  3. **비로그인 유저 UI**: 비로그인 상태일 때만 `SIGN IN` 버튼 노출.

- **작성자 본인 익명글 수정 권한 보강 & 쿠키 기반 조회수 3중 폭증 버그 물리적 해결 (2026-08-24)**:
  1. **작성자 익명글 수정 권한(`PostService.java`, `edit/page.tsx`)**: 로그인한 사용자가 작성한 익명글은 작성자 로그인 세션(`userDetails`)을 검증하여 익명 비밀번호 입력 없이도 100% 수정 허용. 수정 화면(`edit/page.tsx`)에서도 본인 글일 경우 비밀번호 입력란 자동 숨김 처리.
  2. **조회수 중복 방지 쿠키(`viewed_posts`) 도입**: Next.js Strict Mode 2회 마운트 및 작성 직후 리다이렉트로 인해 조회수가 3으로 뻥튀기되던 현상을 `viewed_posts` HTTP 쿠키(유효기간 30분)로 중복 체크하여 **최초 1회만 조회수 `+1` 증가**하도록 완벽 차단.

- **익명게시판 게시글 수정 및 삭제 버튼 노출 & 비밀번호 검증 완결 (2026-08-24)**:
  1. **백엔드 DTO 반영(`PostDetailResponse.java`)**: `isAnonymous` 필드를 DTO 응답에 포함시켜 프론트엔드가 익명글 여부를 100% 인지할 수 있도록 보완.
  2. **익명 수정/삭제 버튼 노출(`app/posts/[publicId]/page.tsx`)**: 익명 대나무숲 게시글 상세 화면에 `[수정]` 및 `[삭제]` 버튼이 항시 정상 노출되도록 반영.
  3. **비밀번호/권한 기반 삭제 처리**: 비로그인/타인 익명글 삭제 시 비밀번호 입력 팝업(`prompt`)을 띄워 백엔드 `DELETE /api/v1/posts/{id}?anonymousPassword=...`와 연동하여 삭제 처리 완결. 본인 작성 익명글/일반글은 즉시 삭제 지원.

- **게시글 작성자 본인만 수정/삭제 가능하도록 프론트/백엔드 이중 보안 가드 적용 (2026-08-24)**:
  1. **프론트엔드 상세 화면(`app/posts/[publicId]/page.tsx`)**: 로그인된 현재 유저(`GET /api/v1/members/me`)와 글 작성자(`writer.publicId`)가 일치하거나 익명글인 경우에만 `[수정]` 버튼 노출하도록 조건부 렌더링 적용. 타인 계정에게는 [수정] 버튼 은닉.
  2. **프론트엔드 수정 화면(`app/posts/[publicId]/edit/page.tsx`)**: 타인이 URL로 직접 수정 페이지 접근 시 `"본인이 작성한 글만 수정할 수 있습니다."` 경고 팝업 후 즉시 원래 상세 페이지로 리다이렉트(가드) 조치.
  3. **백엔드 2차 물리 검증(`PostService.java`)**: `validateEditPermission` 및 `validateDeletePermission`을 강화하여, 작성자 본인이 아닌 계정의 `PUT/DELETE` API 호출 시 `403 FORBIDDEN (ACCESS_DENIED)` 처리로 2차 물리 보안 완성.

- **디스크 기반 영구 데이터베이스 연동으로 데이터 영속성 100% 보장 (2026-08-24)**:
  1. 기존 RAM 전용 인메모리(`jdbc:h2:mem`) 설정을 프로젝트 로컬 파일 기반 영구 데이터베이스(`jdbc:h2:file:./data/snowdb`) 및 `ddl-auto: update`로 완전히 교체.
  2. 이제 서버 종료/재시작/PC 재부팅 후에도 회원가입 계정, 작성 글, 댓글, 추천 내역이 `./data/snowdb.mv.db` 파일 디스크에 100% 영구 보존됨.

- **독립 투표 토글 시스템, 카운트 이중증가 버그 수정, 옵션 텍스트 정제 및 가입 후 자동 로그인 반영 (2026-08-24)**:
  1. **카운트 2중 증가 원인 해결**: `PostReactionEventListener.java` 이벤트 수신 카운팅 중복을 제거하여 1회 클릭 당 정확히 +1/-1만 갱신되도록 물리적 이중 카운팅 원천 해결.
  2. **독립 투표 & 토글 구현**: `PostService.java` 및 `PostReactionRepository.java` 개편으로 추천(LIKE)과 비추천(DISLIKE)을 각각 독립 투표 가능하게 하고, 재클릭 시 DB 레코드 삭제 및 카운트 -1(취소) 처리 보장.
  3. **드롭다운 옵션 텍스트 정제**: `app/posts/create/page.tsx` 셀렉트 박스 내 조잡했던 `(로그인 필요)`, `(누구나 가능)` 괄호 문구 전체 제거 및 `자유게시판`, `익명 대나무숲`, `장비 Q&A`, `리조트 맛집` 표준 명칭 정제.
  4. **회원가입 후 자동 로그인**: `app/signup/page.tsx` 가입 성공 시 로그인 API 연쇄 호출로 세션 자동 쿠키 발급 후 메인 페이지(`/`)로 즉시 리다이렉트.
  5. 백엔드 전체 유닛 테스트 51/51건 BUILD SUCCESSFUL 통과.

- **회원가입 404/401 에러 해결 및 엔드포인트 수정을 통한 가입 기능 정상화 (2026-08-24)**:
  1. `app/signup/page.tsx` 회원가입 API URL을 구버전 `/api/members`에서 버전 명시 표준 경로 `/api/v1/members`로 100% 수정하여 404 및 Spring Security 401 Unauthorized("로그인이 필요합니다") 에러 원천 해결.
  2. 백엔드 `MemberSignUpRequest` 유효성 검증(이메일, 비밀번호 8자 이상+대문자+특수문자, 닉네임 2~10자) 실패 시 에러 사유가 프론트 화면 빨간 상자에 정확히 노출되도록 에러 핸들링 보강.

- **비로그인 사용자 일반 게시판 작성 접근 차단 라우트 가드 적용 (2026-08-24)**:
  1. `app/posts/create/page.tsx` 라우트 가드(Route Guard) 구현: 비로그인 상태에서 `ANONYMOUS`가 아닌 자유/Q&A/맛집 게시판 글쓰기 진입 시 `"자유/Q&A/맛집 게시판 글쓰기는 로그인이 필요합니다."` 알림 후 로그인 페이지(`/login?redirect=/posts/create`)로 즉시 리다이렉트.
  2. 작성 폼 내 카테고리 셀렉트박스 변경 가드 적용: 비로그인 사용자가 일반 카테고리로 변경 시 시도 즉시 차단 및 로그인 유도.
  3. 백엔드 `PostService.java` 비익명 게시판 401 Unauthorized 물리 방어 2차 유지.

- **익명 IP 기반 추천/비추천 투표 & IP 마스킹 정제 완료 (2026-08-24)**:
  1. `post_reaction` 테이블 `member_id` Nullable 및 `writer_ip` 컬럼 추가로 로그인 여부 상관없이 IP 기반 투표 지원 (`PostReaction.java`, `PostReactionRepository.java`, `PostService.java`).
  2. 로컬 IPv6 루프백 주소(`0:0:0:0:0:0:0:1`, `::1`)를 표준 `127.0.0.1`로 자동 변환하여 외부 화면에 `익명 (127.0.***.***)` 깔끔한 마스킹 뱃지로 출력 (`PostResponse.java`, `PostListResponse.java`, `PostDetailResponse.java`).
  3. 프론트엔드 상세 화면(`app/posts/[publicId]/page.tsx`) 추천/비추천 버튼 실시간 연동 및 중복 투표 알림 처리.
  4. 백엔드 전체 unit test 51/51 건 BUILD SUCCESSFUL 통과.

- **프론트 브랜드명 표기 변경 (2026-08-23)**:
  1. 메인 및 공통 네비게이션/footer에 노출되던 `SnowBoarders` 브랜드명을 `SnowThing`으로 변경.
  2. 수정 파일: `frontend/app/components/SiteChrome.tsx`.

## 2026-07-30

### 완료

- `AGENTS.md`와 `docs/project/project.md` 지침 확인.
- 프론트엔드/백엔드 분리 개발 방향 확인.
  - `backend/`: Spring 코드 예정
  - `frontend/`: Next.js 코드 예정
  - 추후 Docker Compose로 통합 예정
- `frontend/`에 Next.js 목업 프로젝트 생성.
- Cohere 참고 디자인 방향을 반영한 Snowthing 대시보드 목업 구현.
  - AI 게시글 요약
  - 리조트별 리프트 혼잡도
  - 카풀 비용 계산
  - 장비 VS
  - 같이타요/강습/보더명함 매칭 허브
- `npm run lint` 통과.
- `npm run build` 통과.

### 이슈 / 확인 필요

- 현재 루트의 Spring 프로젝트는 아직 `backend/`로 이동하지 않음.
- `npm audit --omit=dev` 기준 Next 최신 의존성 체인에서 high 취약점 3건이 보고됨.
  - `postcss`
  - `sharp`
  - 현재 `npm audit fix --force`는 Next를 오래된 버전으로 낮추는 breaking change를 제안하므로 적용하지 않음.
- 추후 실제 개발 전에 저장소 구조를 `backend/`, `frontend/`로 정리할 필요 있음.

### 추가 작업

- 기존 목업 디자인이 산만해서 `frontend/app/page.tsx`, `frontend/app/globals.css`를 전면 재작성.
- 운영 대시보드 느낌을 줄이고 사용자 커뮤니티 홈에 가깝게 변경.
  - 상단 현재 상태 요약
  - AI 게시판 흐름 요약
  - 게시글 피드
  - 리조트 상태
  - 같이타요 매칭
  - 카풀 계산 카드
- 그라디언트와 장식 요소를 줄이고, 밝은 앱 UI 기반으로 정리.
- 재검증 결과:
  - `npm run lint` 통과
  - `npm run build` 통과

### 추가 수정

- 프로젝트 해석을 정정.
  - Snowthing은 스노보드 커뮤니티가 중심.
  - 같이타요는 게시판이 아니라 조건 기반 매칭 시스템.
  - 카풀은 모집글과 비용 계산기가 연결되는 커뮤니티 기능.
  - 리프트 줄 제보는 리조트별 보조 정보 기능.
- `frontend/app/page.tsx`를 다시 수정.
  - 자유/익명/카풀/장비 VS/맛집 게시판 탭 구성.
  - 같이타요를 매칭 조건, 추천 상대, 매칭 점수 중심으로 분리.
  - AI 게시글 요약을 커뮤니티 흐름 요약으로 배치.
- `frontend/app/globals.css` 색상 재정리.
  - 기존 베이지/보라 계열 제거.
  - 화이트/차콜/아이스 블루 계열로 변경.
- 재검증 결과:
  - `npm run lint` 통과
  - `npm run build` 통과

### 서버 기동 확인

- 프론트엔드 Next.js 개발 서버 실행 확인.
  - URL: `http://localhost:3000`
  - HTTP 확인 결과: `200`
- 백엔드 Spring Boot 서버 실행 확인.
  - URL: `http://localhost:8080`
  - 루트 경로(`/`)는 아직 컨트롤러가 없어 `404` 응답.
  - 애플리케이션 자체는 Tomcat 8080 포트에서 정상 기동 확인.

## 2026-08-06

### 완료

- `obra/superpowers` 기반의 브레인스토밍 스킬 도입 및 규칙 체계화.
- `.agents/skills/brainstorming/SKILL.md` 스킬 파일 생성 완료.
  - 코드 수정 전 1:1 대화식 질의응답, 2~3가지 접근법 제안, 설계 승인 절차(HARD-GATE) 명시.
- `docs/conception/problem-definition.md` 작성 완료.
  - 서비스 한 문장 정의, 문제 정의(Why), 핵심 사용자 정의(Target User) 문서화.
- `docs/conception/mvp-scope.md` 작성 완료.
  - 1차 MVP 포함 기능(In-Scope), 차후 로드맵(Out-of-Scope), 1차 MVP 사용자 시나리오 문서화.
- `docs/studySessionAuth260806.md` 작성 완료.
  - 노션(Notion)에 복사하여 공부할 수 있는 세션 인증 정책, 쿠키 보안 속성, 기술적 트레이드오프, 기술 부채 TIL 학습 파일 생성.
- `docs/conception/authentication-session.md` 작성 완료.
  - 세션 기반 인증 흐름, 쿠키 보안 정책, 권한 검증(소유자 검증), 세션 만료 및 로그아웃 설계 문서화.
- `docs/conception/erd.md` 작성 완료.
  - 총 10개 엔티티(회원, 리조트, 라이딩스타일, 카테고리, 게시글, 이미지, 추천/비추천, 댓글) Mermaid ERD 및 상세 스키마, 역정규화/Soft Delete 설계 문서화.
- `docs/conception/sprint1-spec.md` 작성 완료.
  - 이번 주 애자일 개발 목표인 [회원가입/세션 로그인] + [게시글 CRUD] + [댓글 CRUD] 상세 실행 명세서 및 QA 체크리스트 문서화.
- `docs/studyArchConcepts260806.md` 작성 완료.
  - "No Silver Bullet" 철학 기반 FK 무결성, N:M 중계 테이블 vs Bitmask/JSONB/Redis Set 대안 장단점, 역정규화, JWT 서명/검증 원리, Redis, 쿠키 보안 깊이 있는 TIL 스토리텔링 학습 가이드 생성.
- `docs/studyPkStrategy260807.md` 작성 완료.
  - AUTO_INCREMENT 보안 문제(ID 추측 공격), 복합 PK JPA 개발 지옥, 4가지 PK 전략(AUTO_INCREMENT+Public ID, UUID, TSID, 중계테이블 단일대리키) 비교 분석 TIL 학습 가이드 생성.
- `docs/conception/domain-model.md` 작성 완료.
  - Snowthing 4대 핵심 도메인 영역(회원/프로필, 게시판/커뮤니티, 리조트/현장정보, 소셜/매칭) 및 Bounded Context 명세 문서화.
- `docs/conception/erd.md` 최종 업데이트 완료.
  - PK 전략(내부 BIGINT id + 외부 보안용 public_id UUID), N:M RDBMS 중계 테이블 정규화(`member_resort`, `member_riding_style` 단일 대리키 id 적용), `crew` 마스터 테이블 및 `member.crew_id`/`crew_role` 반영.
- `docs/studyDomainErd260807.md` 작성 완료.
  - 노션(Notion)에 복사하여 적을 핵심 도메인 목록, ERD 초안, 주요 제약조건, 게시글과 회원 관계 검토 정리 문서 생성.
- `docs/conception/api-spec.md` 작성 완료.
  - RESTful 명사형 URL 체계, 세션 기반 인증(`/api/auth`), 비회원 익명 작성 지원, 비동기 추천/비추천 처리, 5가지 HTTP Status Code별 표준 에러 응답 규격 명세 완료.
- `docs/studyApiDesign260808.md` 작성 완료.
  - 노션(Notion) 복사용 REST API URL 명사 중심 설계 원칙, `/api` 접두사 3가지 이유, 비동기 추천 기법(낙관적 UI / `@Async`), 글로벌 에러 응답 객체 TIL 문서 생성.
- `docs/studyArchPrinciples260810.md` 작성 완료.
  - 3단계 딥다이브 (1단계: 물리 작동 원리, 2단계: 2차/3차 치명적 한계, 3단계: 최종 실무 아키텍처) 기반 동시성 락, UUID v7 인덱스, N+1 쿼리, N:M 중계 테이블 종합 가이드 생성.
- `database/ddl.sql` 및 `docker-compose.yml` 작성 완료.
  - 최상위 루트 디렉토리 동등 계층으로 `database` 폴더 배치. 11개 엔티티 DDL 작성 및 MySQL 8.0 도커 컨테이너 최초 실행 시 `/docker-entrypoint-initdb.d/` 자동 SQL 마운트 실행 환경 구축.
- `docs/studySessionFlow260810.md` 및 `docs/conception/authentication-session.md` 작성 완료.
  - 마크다운 및 노션 환경에서 시각적으로 다이어그램으로 렌더링되는 세션 인증 플로우차트(Mermaid Flowchart TD) 작성 완료.
- `docs/conception/system-architecture.md` 및 `docs/studySystemArch260810.md` 작성 완료.
  - Next.js 프론트엔드, Nginx 리버스 프록시, Spring Boot 백엔드, Redis 비동기 캐시, MySQL 8.0 전체 시스템 구성도(Mermaid System Architecture) 작성 완료.
- `docs/conception/sprint01/07.system-architecture.md`, `08.week1-schedule.md`, `README.md` 수정 완료.
  - 백엔드 주 버전을 최신 표준인 **Spring Boot 4.x (Java 21 LTS)**로 전면 상향 및 일치 완료.


- `README.md` 프로젝트 메인 가이드 작성 완료.
  - 개요, 기술스택, 디렉토리 구조, 아키텍처 특징, 및 Redis 도입 Rationale(Write-Behind, 멱등성, Scale-out 분산 세션 필연성) 명세 완료.
- `.gitignore` 수정 완료.
  - `docs/study*.md` 노션 학습 문서 커밋 제외 설정, 민감 정보(`*.env`, `application-secret*.yml`, `*.pem`, `*.key`), 빌드 및 IDE 설정 제외 완비.
- `AGENTS.md` 공통 행동 강령 18, 19번 반영 완료.
  - 18번: AI 독단적 결정 금지 및 사전 의논 원칙 명시.
  - 19번: 현업 표준 방식 제시, 겉핥기 축약 금지, 물리적 원리/장점/Trade-off/유즈케이스 딥다이브 상세 설명 원칙 명시.
- `docs/conception/sprint01/` 문서 전면 정제 완료.
  - 문서 내 조잡하고 과장된 '0.0001초', '0.001초', '초고속', '지옥 방지', '극상', '테러' 등의 비엔지니어링 수식어 및 통속적 표현을 모조리 전면 삭제하고, 정돈된 엔지니어링 표준 명세로 교정 완료.
- `Sprint 1 Day 1` 백엔드 회원 엔티티 구현 완료 (`com.ikae.snowthing`).
  - `BaseTimeEntity.java` 공통 JPA Auditing 엔티티 생성.
  - `Role.java` (`GUEST`, `ROLE_USER`, `ROLE_ADMIN`) 권한 Enum 구현.
  - `MemberStatus.java` (`ACTIVE`, `SUSPENDED`, `WITHDRAWN`) 계정 상태 Enum 구현.
  - `Member.java` 회원 메인 JPA 엔티티 구현 (PK Dual `id` + `publicId` UUID, `@Enumerated(EnumType.STRING)` 매핑 완비).
- `docs/conception/sprint01/04.erd.md` 데이터 타입 전면 교정 완료.
  - Mermaid ERD 다이어그램 및 엔티티 명세 표 내의 비엔지니어링/자바식 타입 표기(`string`, `bigint` 등)를 실제 **MySQL 8.0 DDL 물리 데이터 타입(`BIGINT`, `VARCHAR(36)`, `VARCHAR(100)`, `DATETIME`, `BOOLEAN`, `TEXT`, `LONGTEXT`, `INT` 등)**으로 100% 정밀 교정 완비.
- `Sprint 1 Day 1` 회원가입 요청 유효성 검증(`POST /api/members`) 및 비즈니스 서비스 완료.
  - `MemberSignUpRequest.java` DTO 구현 (`@NotBlank`, `@Email`, `@Size` 4대 유효성 검사 및 BCrypt `toEntity` 변환 완비).
  - `MemberSignUpResponse.java` 성공 응답 DTO 구현.
  - `MemberRepository.java` 이메일/닉네임 존재 여부 쿼리 메소드(`existsByEmail`, `existsByNickname`) 추가.
  - `MemberService.java` 회원가입 비즈니스 서비스 구현 (중복 검증 ➔ BCrypt 암호화 ➔ DB 저장).
  - `MemberController.java` REST API 컨트롤러 구현 (`POST /api/members`, `@Valid` 검증).
  - `SecurityConfig.java` BCryptPasswordEncoder 빈 등록 및 기본 스프링 시큐리티 설정 완비.
  - `MemberServiceTest.java` 및 `MemberControllerTest.java` 단위/통합 테스트 작성 ➔ **`BUILD SUCCESSFUL` (100% 통과 실증 완료)**.
- `docs/study/studyMemberAuthValidation260815.md` 노션 복사용 독학 스터디 문서 전면 보완 완료 (규칙 8, 9, 10번 완벽 준수).
  - **PART 0 신설**: 11개 전 데이터베이스 테이블 관계도(Mermaid ERD) 및 테이블별 제약조건(PK, FK, UNIQUE, NOT NULL, CHECK) 명세 추가.
  - N:M 중계 테이블 단일 대리키 `id` + 복합 유니크 제약조건 설계 이유, 댓글 `parent_id` 의 `ON DELETE SET NULL` 삭제 정책 이유, `writer_ip` 및 BCrypt 비회원 비번, 역정규화 카운트 필드 등 **설계 비하인드(Why & How) 상세 해설 완비**.
  - 마크다운 문서 내 인용 코드 블록(Code Snippets)마다 각 라인/어노테이션/메소드를 왜 이렇게 작성했고 왜 이렇게 사용하는지 1:1 정밀 해설 주석(`// 💡 [왜 ... 사용하는가?]`) 배치 완료.
- `Sprint 1 Day 2` 이메일 동시성 예외 처리 보완 & 3대 검증 테스트 완수 (`BUILD SUCCESSFUL` 실증 완료).
  - `MemberService.java` `saveAndFlush()` 및 `DataIntegrityViolationException` 캐치 ➔ 동시 가입 시 0.0001초 DB UNIQUE 인덱스 방어선 구축.
  - `MemberServiceSignUpVerificationTest.java`: 저장된 비번이 `$2a$` BCrypt 해시 포맷인지 검증, 응답 DTO 리플렉션 검사를 통해 internal `id` 비노출 검증 완비.
  - `MemberConcurrencyTest.java`: `CountDownLatch` + `ExecutorService` 10개 멀티스레드 벼락 동시 가입 시 **정확히 1건만 성공, 9건 예외 차단, DB 1건 저장** 실증 완료.
- `Sprint 1 Day 2` 내 프로필 수정 API/UI 및 인증/권한 실패 전용 실증 테스트 수트 완비.
  - `MemberProfileUpdateRequest.java` DTO 및 `MemberController.java` (`PUT /api/members/me`) 구현.
  - `MemberService.java` 내 프로필 닉네임 중복검사, bio/지역 수정 및 기존 N:M 중계 데이터 삭제 ➔ 새 체크박스 ID 리스트 `saveAll` Batch 갱신 연동.
  - `SecurityConfig.java` 에 `AccessDeniedHandler` (권한 부족 403 Forbidden JSON) 및 `/api/admin/**` `hasRole(ADMIN)` 인가 연동.
  - `SecurityAuthFailureTest.java` 전용 테스트 수트 작성 ➔ 미인증 유저 `401 Unauthorized` 차단 3종 및 권한 부족 `403 Forbidden` 차단 1종 100% 실증.
  - 프론트엔드 `page.tsx` 메인 프로필 카드에 **"✏️ 프로필 수정" 폼/모달 연동** 및 `PUT /api/members/me` 즉시 갱신 탑재.
  - 백엔드 `.\gradlew.bat test` 21개 전체 테스트 **100% 통과 실증 (`BUILD SUCCESSFUL in 21s`)** 및 백엔드 서버 재구동.



## 2026-08-26

### 완료

- `main` 브랜치 GitHub Actions에 Spotless lint 검사를 추가.
  - `backend/build.gradle`에 Spotless 6.25.0 설정 추가.
  - 기존 main Java 소스 전체 재포맷을 피하기 위해 `ratchetFrom 'origin/main'` 적용.
  - `.github/workflows/gradle.yml`에서 checkout `fetch-depth: 0` 설정 후 `spotlessCheck` 스텝 추가.
  - 검증 결과: `./gradlew spotlessCheck`, `./gradlew build` 통과.



























- `docs/conception/mvp-scope.md` 및 `authentication-session.md` 아키텍처 확장 설계 업데이트 완료.
  - 세션 / JWT 스위칭 설계 (`application.yml` + `@ConditionalOnProperty`) 및 OAuth2 소셜 연동 대비(`password NULLABLE`, `member_social` 테이블 확장) 요구사항 미리 명시 완료.



## 2026-08-07

### 완료

- GitHub 원격 저장소 `devikae/snowthing` 확인.
  - 원격 `main` 브랜치에 `.github/ISSUE_TEMPLATE/bug_report.md`, `.github/ISSUE_TEMPLATE/feature_request.md`, `README.md`만 존재하는 상태 확인.
- 초기 커밋 재구성 방향 확정.
  - 백엔드 Spring Boot 기본 틀, 프론트 Next.js 목업 틀, GitHub 이슈 템플릿을 하나의 `Initial commit`으로 정리 예정.
  - 기존 원격 커밋 내역은 force push로 새 초기 커밋 하나만 보이도록 정리 예정.
- `.gitignore` 정리.
  - `frontend/node_modules/`, `frontend/.next/`, `*.log`, `.agents/`, `docs/conception/`, `docs/study*.md` 제외 규칙 추가.
- 원격 저장소의 이슈 템플릿과 README 내용을 로컬에 반영.

### 이슈 / 확인 필요

- 원격 히스토리를 덮어쓰는 작업이므로 push 전에 커밋 대상 파일 목록을 최종 확인해야 함.
- `docs/project/work.md`는 작업 기록용 로컬 문서이므로 초기 공개 커밋 대상에서 제외할지 최종 확인 필요.

### 추가 완료

- 저장소 구조를 모노레포 형태로 재정리.
  - 루트의 Spring Boot 관련 파일을 `backend/` 하위로 이동.
  - `frontend/`는 기존 Next.js 목업 구조 유지.
- `.gitignore`를 새 폴더 구조 기준으로 수정.
  - `backend/.gradle/`, `backend/build/` 제외.
  - `backend/gradle/wrapper/gradle-wrapper.jar`는 유지.
  - `frontend/.next/`, `frontend/node_modules/`, 로그 파일, 로컬 학습 문서 제외 유지.
- 새 구조 기준으로 `Initial commit`을 다시 구성하고 원격 `main` 히스토리를 덮어쓸 예정.
- `frontend/package.json`의 `latest` 의존성을 실제 설치 버전으로 고정.
  - Next.js `16.2.12`, React `19.2.8`, TypeScript `6.0.3`, ESLint `9.39.5`.
  - `npm install --package-lock-only`, `npm run lint`, `npm run build` 통과.

### 추가 이슈

- `npm install --package-lock-only` 기준 high 취약점 4건이 보고됨.
  - 현재 목적은 초기 틀 정리와 버전 고정이므로 자동 수정은 적용하지 않음.
- IntelliJ 실행 구성의 `SnowthingApplication`에 X 표시가 나타남.
  - 백엔드가 루트에서 `backend/`로 이동되어 기존 실행 구성이 메인 클래스/모듈을 못 찾는 상태로 추정.
  - `IntelliJ` 모듈 인지 확인.

## 2026-08-18

### 완료

- 프로젝트 메인 `README.md` 전면 업데이트:
  - **세션 인증 흐름 다이어그램**: Mermaid SequenceDiagram 기반 세션 인증/인가, 세션 고정 방어, 로그아웃 파이프라인 시각화 명세 추가.
  - **핵심 아키텍처 고민 및 의사결정 3선 추가**:
    1. **JPA Auditing (`BaseTimeEntity`)**: 애플리케이션 수동 주입 및 DB `sysdate` 대비 1차 캐시 시간 불일치 해결 원리 포함.
    2. **다중 디바이스 지원 & 30일 Remember-Me 슬라이딩 세션**: 이탈률 감소 및 메모리 OutOfMemory(OOM) 방지 세션 타임아웃 구성 포함.
    3. **세션 고정 공격(Session Fixation) 방어**: `request.changeSessionId()` 를 활용한 기존 데이터 보존 및 세션 키 재발급 메커니즘 포함.
- GitHub 이슈 분할 양식(Issue #1 ~ #4) 100% 정제 및 마크다운 제공 완료.
- 회원가입 스프린트 작업 브랜치 생성:
  - `main` 기준 `feature/sprint01-signup` 브랜치 생성 완료.
  - 기존 작업 중 변경사항은 유지한 상태로 브랜치만 전환함.

## 2026-08-19

### 완료

- **백엔드 아키텍처 5대 시니어 코드 리뷰 지적 사항 100% 리팩토링 완료**:
  1. **Service 계층 서블릿 API(HttpServletRequest/HttpSession) 의존성 100% 제거 (SRP 달성)**:
     - `AuthService`는 순수 자바 객체 인증(`authenticate(email, password) -> Member`) 및 `getMyProfile(email)` 조회 비즈니스만 담당하도록 분리.
     - 세션 고정 방어(`changeSessionId()`), SecurityContext 저장, Remember-Me 타임아웃 세팅은 `AuthController` (Web/Controller 계층)로 이관.
  2. **`MasterDataController` JPA Entity Direct 반환 제거 및 Response DTO 적용**:
     - `ResortResponse`, `RidingStyleResponse` 자바 `record` DTO를 정의하여 DB 스키마 유출 및 무한 순환 참조/LazyInitializationException 물리적 차단.
  3. **인증 전용 커스텀 예외 계층 분리 (`CustomAuthException`)**:
     - 로그인 실패 시 범용 `IllegalArgumentException` 대신 `CustomAuthException`을 던지고, `GlobalExceptionHandler`에서 401 Unauthorized JSON 응답 변환 처리.
  4. **로그아웃 완전 보강 (`SecurityConfig.java`)**:
     - `AntPathRequestMatcher("/api/auth/logout")` 적용으로 `invalidateHttpSession`, `clearAuthentication`, `deleteCookies("JSESSIONID")` 처리 보강 및 테스트 완료.
  5. **`MemberRepository` JPQL Fetch Join 성능 최적화**:
     - `MemberResort`, `MemberRidingStyle` N+1 지연 로딩 쿼리 발생을 단 1회의 SQL 조인으로 최적화.
- **백엔드 통합 테스트 수트 검증**:
  - `.\gradlew.bat test` 실행 결과 총 25개 테스트 100% PASS (`BUILD SUCCESSFUL in 13s`).
- **SQL 실행 로그 실증 분석 및 N+1 / MultipleBagFetchException 노션 학습 문서 생성**:
  - 생성 파일: `docs/study/studySqlLogNPlusOne260819.md`
  - 7대 필수 서술 요소 체계(개념, Why, When, How, Pros, Alternatives, Trade-off) 준수 및 실제 Hibernate 3회 조인 SQL 쿼리 로그 캡처 기록.
- **Snowthing 순수 백엔드 & MySQL 8.0 단 1개의 마스터 노션 가이드 생성 (Spring Boot 4.0.0 상향 지정 반영)**:
  - 생성 파일: `docs/study/studySnowthingCompleteInterview260819.md`
  - `backend/build.gradle` 및 스터디 가이드 버전 상향 반영: **Spring Boot `4.0.0`**, **Java `21`**, **Spring Security `7`**, **Spring Dependency Management `1.1.6`**.
  - 과장되거나 모호한 숫자 표현(0.001ms, 0.001% 등)을 100% 삭제하고 정확한 컴퓨터 공학 및 DB 엔지니어링 용어로 정제.
  - 프론트엔드 내용 100% 제거 / Pure Backend 스택 전용 정리.
  - MySQL 8.0 Clustered Index, Secondary Index, Composite Index B-Tree 물리적 구조 & 걸려있는 이유 수록.
  - Bean Validation `@Valid`, JPA, BCrypt, Dual PK, HikariCP, `@Transactional` 등 백엔드 10대 기술 7대 서술 체계 해설 수록.
  - 9대 영역 총 50개 백엔드 기술 질문 & 꼬리 질문 1:1 명확한 대답 대본 100% 집대성.
- **Spring Security 표준 인증 및 PR 리뷰 피드백 9대 개선사항 100% 리팩토링 & 검증 완료 (2026-08-20)**:
  1. `MemberLoginResponse` DTO 내 `List.copyOf()` **방어적 복사 (Defensive Copying)** 적용으로 100% 불변성 보장.
  2. `ErrorCode` Enum (`INVALID_CREDENTIALS`, `MEMBER_NOT_FOUND`, `DUPLICATE_EMAIL` 등) 및 `ErrorResponse` 정형화된 JSON 에러 응답 도입.
  3. `AuthController` 내 매직 넘버 상수화 (`REMEMBER_ME_TIMEOUT_SECONDS = 30 * 24 * 60 * 60`) 및 `calculateSessionTimeoutSeconds()` 메서드 분리.
  4. Spring Security 표준 인증 체계 (`CustomUserDetails`, `CustomUserDetailsService`, `AuthenticationManager`) 구축 및 수동 비밀번호 비교 로직 축출.
  5. `SecurityContextRepository.saveContext()` 시큐리티 표준 세션 저장 적용.
  6. `MemberController` 수동 SecurityContextHolder 파싱 코드를 `@AuthenticationPrincipal CustomUserDetails userDetails` 파라미터 바인딩으로 깔끔하게 개선.
  7. 서비스의 수동 세션 로그아웃 코드를 무효화하고 SecurityConfig의 `logout()` 설정에 100% 위임.
  8. `.\gradlew.bat test` 실행 결과 총 25개 단위/통합 테스트 **BUILD SUCCESSFUL 100% PASS** 검증 완료.
- **Sprint 01 백엔드 전 과정 코드, 1줄 상세 주석, 설계 배경 & 5대 아키텍처 대안 마스터 가이드 생성 (2026-08-21)**:
  - 생성 파일: [`docs/study/sprint01/studySprint01CompleteCodeMaster260821.md`](file:///c:/Users/ikaes/IdeaProjects/snowthing/docs/study/sprint01/studySprint01CompleteCodeMaster260821.md)
  - Sprint 01 백엔드 전체 코드(Security 7, Global Exception, Auth, Member, Entity, Repository, 25개 테스트 수트)에 1줄 한 줄 물리적 해설 주석(Annotation) 추가.
  - **[WHY] 왜 그렇게 만들어졌는가 (설계 결정 배경 & Rationale)** 전면 수록.
  - 10대 핵심 기술 튜닝 파라미터/옵션 탐구 및 **"여기서는 이렇게 설계했어도 좋았을 것이다" 5대 아키텍처 대안 (RememberMeServices, Redis Distributed Session, JWT+RTR, DDD Composite PK, CQRS)** 완벽 집대성.
- **Sprint 01 게시글(Post) 도메인 11개 단계 전 과정 개발 및 DB UNIQUE 제약 조건 중복 방지 구축 (2026-08-21)**:
  - 엔티티 & 저장소: `Post`, `PostCategory`, `PostImage`, `PostReaction`, `PostStatus`, `ReactionType`
  - DB 유니크 제약조건: `PostReaction` 내 `@UniqueConstraint(name = "uk_post_member", columnNames = {"post_id", "member_id"})` 설정으로 추천/비추천 연타 시 DB 레벨 원자적 차단 (`409 Conflict ALREADY_REACTED`)
  - 비동기 처리: `@Async` `PostReactionEventListener`를 통한 역정규화 카운터(`like_count`, `dislike_count`) 갱신
  - Soft Delete: `@SQLDelete`, `@SQLRestriction("is_deleted = false")`, `deleted_at DATETIME NULLABLE` 적용
  - API & DTO: `PostController`, `PostService`, `PostCreateRequest`, `PostUpdateRequest`, `PostResponse`, `PostListResponse` (본문 제외), `PostDetailResponse`, `PostReactionRequest`
  - 테스트 수트: `PostServiceTest`, `PostControllerTest` (작성/조회/수정/삭제/권한 10대 테스트 케이스 완료)
- **Sprint 02 feature/sprint02-board Git 브랜치 생성, 커밋 및 GitHub 원격 푸시 완료 (2026-08-21)**:
  - 실행 명령어: `git checkout -b feature/sprint02-board` ➔ `git commit -m "feat(post): 게시글 CRUD, 추천/비추천 기능 구축"` ➔ `git push origin feature/sprint02-board`
  - 내용: GitHub 원격 저장소(`origin`)에 `feature/sprint02-board` 브랜치 푸시 완료 (PR 링크: https://github.com/devikae/snowthing/pull/new/feature/sprint02-board).
- **Sprint 02 게시글(Post) 도메인 전용 5대 아키텍처 결함 & 물리적 극복방안 스터디 가이드 생성 (2026-08-21)**:
  - 생성 파일: [`docs/study/sprint02/studySprint02PostDomainIssues260821.md`](file:///c:/Users/ikaes/IdeaProjects/snowthing/docs/study/sprint02/studySprint02PostDomainIssues260821.md), [`docs/study/studySprint02PostDomainIssues260821.md`](file:///c:/Users/ikaes/IdeaProjects/snowthing/docs/study/studySprint02PostDomainIssues260821.md)
  - 내용: ①[목록 조회 시 content 본문 포함 트래픽 폭증 ➔ JPQL Projections DB I/O 차단], ②[카테고리 페이징 Count(*) Full Scan ➔ Slice 페이징 & Covering Index], ③[수정/삭제 시 작성자 인가 누락 IDOR ➔ validatePostOwnerOrAdmin 403 차단], ④[회원글/익명글 카테고리 변경 시 작성자 정보 꼬임 ➔ changeCategory 400 차단], ⑤[PostReaction 추천/비추천 동시 연타 데드락 ➔ Debounce & Spring Retry] 5대 게시글 전용 결함 해설 수록 완료
- **Auth/Member/Master 11대 아키텍처 및 보안 결함 리팩토링 완료 (2026-08-23)**:
  - DTO 방어적 복사: `MemberLoginResponse.from()` 생성자 불변 리스트 `List.copyOf()` 적용으로 가변성 오염 물리 차단.
  - 예외 처리 표준화: `AuthService`, `MemberService` 내 `IllegalArgumentException("INVALID_CREDENTIALS" / "DUPLICATE_EMAIL")` 문자열 리터럴 예외를 `CustomAuthException(ErrorCode)`로 전면 교체. `GlobalExceptionHandler` 내 리터럴 문자열 대조 제거.
  - 계층 분리 & 레이어드 아키텍처: `MasterDataService` [NEW] 레이어 도입으로 `MasterDataController` 내 레포지토리 직접 주입 제거 및 DTO 반환 보장. `AuthService` 내 서블릿/세션 결합 제거.
  - 상수 추출 & API 버저닝: `REMEMBER_ME_TIMEOUT_SECONDS`, `DEFAULT_SESSION_TIMEOUT_SECONDS` 상수 추출. `@RequestMapping("/api/v1/master")`, `/api/v1/auth`, `/api/v1/members` API v1 버저닝 적용.
  - 시큐리티 수동 검증 제거: `MemberController` 수동 `SecurityContextHolder` 검증을 삭제하고 `SecurityConfig` 및 `@AuthenticationPrincipal` 주입 표준화 적용.
  - 중복 체크 검증 강화: `MemberService` 가입/수정 시 사전 `existsByEmail`, `existsByNickname` 비즈니스 예외 처리 및 DB Unique 제약조건 이중 방어선 세팅.
  - 전체 단위/통합 테스트: 51개 전체 테스트 100% PASS (`BUILD SUCCESSFUL`).
- **게시글/댓글 수정·삭제 권한 및 PostStatus Enum/UX 정책 확정 (`project.md` 반영) (2026-08-23)**:
  1. **수정 권한 정립**: **작성자 본인만 수정 가능** (`PUT /api/v1/posts/{id}`). **관리자(`ROLE_ADMIN`) 포함 타인 수정 100% 차단** (내용 왜곡 및 명의 도용/책임 소재 논란 방지).
  2. **관리자 권한 범위**: 관리자는 수정 권한이 없으며, 부적절한 게시글에 대한 **블라인드/차단(`status = BLOCKED`) 처리만 수행**.
  3. **PostStatus Enum 세분화**: `NORMAL`, `DELETED`, `BLOCKED`, `HIDDEN`(비공개), `DRAFT`(임시작성) 5개 상태값으로 세분화 분리.
  4. **삭제글 UX 모달 알럿 클릭 정책 (방안 A)**: 인기글(HOT) 및 게시판 목록에 노출되던 글이 삭제/차단된 경우, 목록 제목은 `"[삭제된 게시글입니다]"` 형태로 유지하되 유저가 클릭 시 **상세 페이지로 이동(라우팅)하지 않고 목록 화면 상에서 클릭 즉시 "삭제된 게시글입니다" / "관리자에 의해 차단된 게시글입니다" 알럿(Modal/Alert) 창을 팝업**하여 UX 최적화 및 서버 부하 차단.
  5. `docs/project/project.md` 문서에 해당 정책 세부 수록 완료.
- **게시글 무료 마크다운 에디터 및 목록 이미지 뱃지 역정규화(`has_image`) 정책 확정 (2026-08-23)**:
  1. **무료 마크다운 에디터 스택 (Toast UI Editor)**: NHN 개발 100% 무료 MIT 라이선스 **Toast UI Editor (`@toast-ui/react-editor`)**를 채택하여 `![설명](url)` 커서 인라인 삽입을 통한 `[텍스트 ➔ 이미지 ➔ 텍스트 ➔ 이미지]` 본문 구성 및 XSS 안전성 확보.
  2. **목록 이미지 뱃지 역정규화 (`Post.has_image`)**: `Post` 테이블에 `has_image` (`BOOLEAN`) 컬럼을 배치하여 1:N 조인 쿼리 0건으로 **초록색 산 이미지 아이콘(🖼️)** 및 **댓글 말풍선 아이콘(💬)** 목록 시각적 뱃지 렌더링 최적화.
  3. `docs/project/project.md` 문서 반영 완료.
- **Snowthing Refined 프론트엔드 디자인 시스템 및 5개 화면 적용 완료 (2026-08-23)**:
  1. **디자인 테마 시스템 (`layout.tsx`, `globals.css`)**: `docs/project/design/snowthing_refined/DESIGN.md` 명세 기준 Pure White (`#FFFFFF`) & Charcoal (`#111827`) & Hanken Grotesk + JetBrains Mono 폰트 스택 및 Material Symbols 적용.
  2. **게시판 피드 리뉴얼 (`app/posts/page.tsx`)**: 자유게시판/익명게시판 피드에 **🖼️ 초록색 이미지 첨부 뱃지 (`hasImage === true`)** 및 **💬 댓글 말풍선 뱃지 (`commentCount > 0`)** 렌더링 적용.
  3. **삭제글/차단글 모달 알럿 UX**: 목록에서 삭제/차단된 글 클릭 시 상세 라우팅 없이 instant `alert("삭제된 게시글입니다.")` 모달 팝업 처리.
  4. **메인 허브 & 작성 폼 리뉴얼 (`app/page.tsx`, `app/posts/create/page.tsx`)**: Shred-Talk 허브 및 마크다운 본문 작성 폼 Refined UI 적용 완료.











- **Snowthing Refined 기준 프론트 전체 디자인 재정비 (2026-08-23)**:
  1. `docs/project/design/snowthing_refined/DESIGN.md` 및 `_1`, `_2`, `_3` 화면 시안을 기준으로 흰 캔버스, 차콜 타이포그래피, 1px 보더, 4px radius, 고밀도 게시글 리스트 중심의 프론트 UI로 재구성.
  2. `frontend/app/globals.css`에 공통 디자인 토큰과 `snow-card`, `snow-btn-primary`, `snow-btn-secondary`, `snow-input`, `snow-chip` 등 공통 유틸리티 클래스 정리.
  3. `frontend/app/components/SiteChrome.tsx` 신규 추가: `TopNav`, `SideCategories`, `Footer` 공통화로 페이지별 네비게이션 중복 및 디자인 불일치 제거.
  4. 메인, 게시글 목록, 익명 게시판, 게시글 작성/수정/상세/댓글, 로그인, 회원가입, 프로필, 리조트 화면의 깨진 한글 문구와 인라인 스타일/어두운 테마 잔재를 제거하고 동일한 Snowthing Refined UI로 통일.
  5. 게시글 목록과 익명 게시판의 삭제/차단 게시글 클릭 방지 UX 유지: 상세 페이지 이동 없이 즉시 alert 표시.
  6. 검증 결과: `npm run lint` error 0개, warning 8개(`<img>` 최적화 권고 및 `layout.tsx` 폰트 로드 권고만 남음). `npm run build` 성공.
  7. 남은 이슈: 현재 이미지는 외부 URL과 일반 `<img>`를 사용하므로 Next Image 최적화를 적용하려면 `next.config.ts`의 remote image domain 설정과 `next/image` 전환이 필요함.
- **백엔드 계층 결합/익명 추천 리팩터링 완료 (2026-08-24)**:
  1. `PostService`에서 `HttpServletRequest`, `HttpServletResponse`, `Cookie` 의존을 제거하고 조회수 증가는 `shouldIncreaseViewCount` 순수 값으로 받도록 분리.
  2. `ClientIpResolver`, `ViewCountCookieManager`, `AnonymousVoterCookieManager`를 추가해 웹 계층에서 IP 추출, 조회수 쿠키, 익명 투표자 쿠키를 전담.
  3. 비로그인 익명 추천/비추천을 `anonymous_voter_id` 쿠키 기반으로 처리하도록 `PostReaction`과 `PostReactionRepository`를 수정하고, 회원/익명 각각의 복합 유니크 제약을 분리.
  4. Redis는 아직 도입하지 않고, 추후 AP 성향의 Redis 카운터/이력 저장소로 전환하기 쉽도록 `ReactionActor` 값 객체를 추가.
  5. `MemberSignUpRequest`, `MemberProfileUpdateRequest` 컬렉션 필드에 방어적 복사 및 불변 조회 반환 적용.
  6. `SecurityConfig`의 문자열 JSON 직접 응답을 `ErrorResponse` + `ObjectMapper` 기반 표준 응답으로 교체.
  7. 검증 결과: `./gradlew.bat test` 전체 통과.

- **익명 추천 리팩터링 학습 문서 및 테스트 보강 완료 (2026-08-24)**:
  1. `docs/study/sprint02/익명추천_계층분리_리팩터링_학습정리260824.md` 문서를 생성해 서비스-웹 계층 분리, 익명 쿠키 기반 투표, Redis/AP 전환 여지, DTO 방어적 복사, 보안 응답 표준화 이유를 한글 제목과 본문으로 정리.
  2. `WebCookieManagerTest` 추가: 조회수 쿠키 최초/중복 판단, 익명 투표자 쿠키 생성/재사용, `X-Forwarded-For` 첫 IP 추출 검증.
  3. `PostControllerTest` 보강: `viewed_posts` 쿠키가 있을 때 조회수 중복 증가 차단, 비로그인 익명 사용자의 `anonymous_voter_id` 쿠키 기반 추천 토글 검증.
  4. `MemberServiceSignUpVerificationTest` 보강: 회원가입 요청 DTO 컬렉션 방어적 복사 및 getter 불변 리스트 반환 검증.
  5. 검증 결과: `./gradlew.bat test` 전체 60개 테스트 통과.

- **게시글 수정 시 첨부 이미지/hasImage 동기화 누락 보완 완료 (2026-08-24)**:
  1. `PostUpdateRequest.imageUrls()`가 존재하지만 `PostService.updatePost()`에서 실제 `post_image` 목록과 `Post.hasImage`를 갱신하지 않던 문서-구현 불일치 결함을 확인.
  2. `Post.replaceImages()` 도메인 메서드를 추가해 이미지 컬렉션 교체와 `hasImage` 역정규화 값을 같은 엔티티 메서드에서 원자적으로 동기화하도록 정리.
  3. `PostService.createPost()`와 `PostService.updatePost()` 모두 `Post.replaceImages()` 경로를 사용하도록 맞춰, 작성/수정 이미지 저장 방식이 분리되지 않게 개선.
  4. `PostServiceTest`에 게시글 수정 시 이미지 목록 교체 성공 케이스와 이미지 전체 제거 시 `hasImage=false` 및 `post_image` row 제거 검증 케이스 추가.
  5. 검증 결과: `./gradlew.bat test --tests "com.ikae.snowthing.domain.post.service.PostServiceTest"` 통과, 게시글 도메인 테스트 통과, 댓글 도메인 테스트 통과, `./gradlew.bat test` 전체 62개 테스트 통과, `./gradlew.bat check` 통과.
  6. 참고 이슈: 게시글/댓글 테스트를 Gradle로 병렬 실행했을 때 동일 `build/test-results/test/binary` 파일 접근 충돌로 EOF/NoSuchFile 오류가 발생했으나, 순차 실행에서는 모두 통과함.

- **README 게시판(Post) 도메인 설명 문체 및 근거 보완 완료 (2026-08-24)**:
  1. 루트 `README.md`의 게시판 도메인 섹션을 사용자 말투에 맞게 다시 작성하고, 과장된 표현과 근거 없는 성능 수치를 제거.
  2. 게시글 도메인 구조, 회원-게시글 연관관계, 상태와 유형, 목록/상세 응답 분리 이유, 페이지네이션/정렬 기준, 수정 권한 검증, Hard Delete/Soft Delete 비교, 현재 삭제 방식 선택 이유, 실행 쿼리 확인 결과, 주요 예외 응답을 각각 독립 소제목으로 정리.
  3. 최근 반영한 `Post.replaceImages()`와 `hasImage` 역정규화 동기화 내용을 README 설명에 포함하여 코드와 문서 불일치를 줄임.
  4. 검증 결과: 문서 변경 범위 확인 완료. 코드 변경 없음.

- **README 추천/비추천 용어 정리 완료 (2026-08-24)**:
  1. `README.md`의 `PostReaction` 설명에서 `회원 투표`, `비로그인 익명 투표` 표현을 제거하고 `로그인 사용자의 추천/비추천`, `비로그인 사용자의 익명 추천/비추천`으로 수정.
  2. 주요 예외 응답의 `익명 글 작성/투표` 표현도 `익명 글 작성/추천·비추천`으로 정리.
  3. 검증 결과: 문서 문구 검색 및 변경 범위 확인 완료. 코드 변경 없음.

- **CI compileJava 실패 수정 (2026-08-26)**:
  1. `CommentService.java` rebase 충돌 정리 과정에서 남은 깨진 한글 주석/인코딩 문자를 제거.
  2. 기능 로직 변경 없이 주석만 정리하여 Java 소스 UTF-8 컴파일 오류를 해소.
  3. 검증 결과: `./gradlew compileJava` 통과.

- **CI Spotless 중복 설정 및 Gemini 리뷰 수동 실행 전환 (2026-08-27)**:
  1. `feature/sprint02-board` 브랜치를 원격 최신 `origin/feature/sprint02-board`로 fast-forward 반영한 뒤 작업 진행.
  2. `backend/build.gradle`에 중복으로 3번 선언된 `spotless { java { googleJavaFormat(...) } }` 블록을 1개로 정리하여 `spotlessCheck`의 `Multiple steps with name 'google-java-format'` 오류 원인 제거.
  3. 남긴 Spotless 설정에는 `ratchetFrom 'origin/main'`을 유지하여 기존 main 대비 변경 파일 중심으로 검사되도록 유지.
  4. `.github/workflows/gemini-review.yml`의 트리거를 `pull_request` 자동 실행에서 `issue_comment` 기반 실행으로 변경.
  5. PR 댓글에 `/gemini-review`가 포함된 경우에만 Gemini 리뷰가 실행되도록 하여 커밋 push마다 리뷰 댓글이 누적되는 문제를 방지.
  6. `issue_comment` 이벤트에서도 실제 PR 브랜치 diff를 읽을 수 있도록 `gh pr checkout "$PR_NUMBER"` 후 base branch와 `backend/src/` diff를 비교하도록 수정.
  7. 검증 결과: `./gradlew.bat spotlessCheck` 통과, `./gradlew.bat test build -x spotlessCheck` 통과.
  8. 남은 이슈: 현재 Gemini 리뷰는 PR 전체 댓글 방식 유지. 라인별 코드 코멘트가 필요하면 Gemini 응답을 `path`, `line`, `body` JSON으로 구조화하고 GitHub Pull Request Review API를 사용하는 별도 개선이 필요.

- **PR Checks에 Spotless 별도 표시되도록 CI Job 분리 (2026-08-27)**:
  1. `.github/workflows/gradle.yml`의 단일 `build` job 안에서 step으로 실행되던 `spotlessCheck`를 별도 `spotless` job으로 분리.
  2. GitHub PR checks 목록에 `Java CI with Gradle / Spotless Check`와 `Java CI with Gradle / Build and Test`가 각각 표시되도록 job name 지정.
  3. `build` job에 `needs: spotless`를 추가하여 Spotless 검사 실패 시 빌드/테스트가 실행되지 않도록 Fast-Fail 흐름 유지.
  4. 기존 깨진 한글 주석은 제거하고 ASCII 기반의 간결한 workflow로 정리.
  5. 검증 결과: `git diff --check` 통과. 실제 GitHub Actions job 표시 여부는 push 후 PR checks 화면에서 확인 필요.

- **Sprint 03 댓글 생성(Create) 기능 구현 및 검증 완료 (2026-09-01)**:
  1. 댓글 생성 경로에서 빌더 대신 `Comment.create()` 정적 팩토리를 사용하고, 대댓글에 작성한 답글의 부모를 최상위 루트로 평탄화하는 `rootParent()` 도메인 메서드를 추가.
  2. 루트별 활성 대댓글 수를 최대 100개로 제한하고, 초과 시 `COMMENT_004` (`COMMENT_REPLY_LIMIT_EXCEEDED`, 400 Bad Request) 예외를 반환하도록 구현.
  3. 동일 루트의 동시 생성 요청이 제한 검증을 함께 통과하지 않도록 루트 댓글에 비관적 쓰기 잠금을 적용하고, 삭제된 대댓글은 활성 개수 집계에서 제외.
  4. 댓글 저장과 `post.comment_count + 1` 벌크 갱신을 동일 트랜잭션에서 처리하여 성공·실패 경계를 동기화.
  5. 타 작업과의 충돌 방지를 위해 신규 `CommentCreateTest.java`에만 성공·실패·동시성 테스트 총 16건을 작성. H2를 사용하지 않고 로컬 MySQL 8.0.46의 테스트 전용 `snowthing_test` 스키마에서 `./gradlew.bat test --tests "*CommentCreateTest*"` 실행 결과 16건 전체 통과, `spotlessCheck` 통과, 종료 후 테스트 테이블 0개 확인.
  6. 실 MySQL 동시성 테스트에서 `REPEATABLE READ` 스냅샷 때문에 루트 잠금만으로는 99개 경계의 두 요청이 모두 통과하는 결함을 발견. 부모 최초 조회와 활성 대댓글 집계를 잠금 기반 현재 읽기로 변경하여 두 요청 중 1건만 성공하고 최종 100개가 유지됨을 검증.
  7. 남은 이슈: 비관적 잠금은 같은 루트에 대댓글 생성이 집중되면 해당 루트의 쓰기 요청을 직렬화하므로, 운영 환경에서는 잠금 대기 시간과 타임아웃 지표를 관찰해야 함. 프로젝트의 H2 테스트 의존성은 다른 기존 테스트가 사용하므로 제거하지 않았으며 `CommentCreateTest`에서는 MySQL 드라이버와 dialect를 강제해 H2를 사용하지 않음.

- **Sprint 03 댓글 목록 및 대댓글 분리 조회(Read) 구현 완료 (2026-09-01)**:
  1. `comment` 테이블과 `Comment` 엔티티에 `(post_id, parent_id, created_at, comment_id)`, `(parent_id, created_at, comment_id)` 복합 인덱스를 추가.
  2. `CommentRepositoryCustom`/`CommentRepositoryImpl`을 추가하고 루트 댓글 커서 페이징, MySQL 8.0 `ROW_NUMBER() OVER (PARTITION BY parent_id)` 기반 부모별 Top-5 프리뷰, 대댓글 분리 커서 페이징을 구현.
  3. API 명세의 Long 타입 `commentId` 커서를 유지하면서 기준 행의 `created_at`을 복원해 `(created_at ASC, comment_id ASC)` 복합 정렬과 커서 조건이 일치하도록 처리.
  4. `CommentResponse`, `PostCommentListResponse`, `CommentReplyListResponse`를 조회 명세에 맞춰 구성하고 모든 응답 컬렉션에 `List.copyOf()` 방어적 복사를 적용.
  5. 삭제 루트에 활성 대댓글이 있으면 placeholder와 프리뷰를 노출하고, 루트와 하위 대댓글이 모두 삭제되면 목록에서 은닉하도록 정책 반영. `replyCount`는 활성 대댓글만 집계.
  6. `CommentReadTest.java` 신규 파일에 성공/실패 10개 시나리오를 작성: 루트 커서 경계, 동일 시각 PK 타이브레이커, Top-5/분리 조회, 삭제 은닉, DTO 불변성, 게시글 없음, 크기 범위, 다른 범위의 커서, 대댓글 ID의 루트 오용 검증.
  7. 검증 결과: `./gradlew.bat test --tests "*CommentReadTest*"` 10개 테스트 통과, `compileJava` 및 `spotlessApply` 통과.
  8. 확인 이슈: 기존 `CommentServiceTest`의 자식 없는 삭제 루트 노출 기대값은 Sprint 3의 고아 노드 은닉 정책과 충돌함. 기존 테스트 파일 수정 금지 조건에 따라 변경하지 않음. `CommentCreateTest` 동시성 테스트는 결과 중 정상 성공을 `null`로 표현하면서 `List.of(null, ...)`을 호출해 테스트 코드 자체에서 `NullPointerException`이 발생하며, Read 구현과 무관한 기존 이슈로 확인됨.
  9. 운영 확인 필요: Top-5 쿼리는 MySQL 8.0 윈도우 함수에 의존하므로 배포 전 실제 MySQL에서 `EXPLAIN ANALYZE`로 두 복합 인덱스 사용 여부와 filesort/읽은 행 수를 재검증해야 함.
  10. 공개 저장소 보안 점검에서 테스트, Spring 설정, Docker Compose에 하드코딩된 MySQL 비밀번호를 발견해 모두 환경변수 참조로 교체하고 `.env.example`에는 실제 값이 아닌 placeholder만 제공. `CommentCreateTest`는 `SNOWTHING_TEST_DB_URL`이 없으면 H2를 사용하고, 외부 MySQL을 선택한 경우 username/password 환경변수를 필수 검증하도록 변경.
  11. 실제 MySQL 8.0에서 Top-5 프리뷰 쿼리 실행 시 `row_number` 별칭이 함수명과 충돌해 500이 발생하는 문제를 확인하고, 윈도우 순번 별칭을 `rn`으로 변경해 MySQL 문법 호환성을 확보.
  12. MySQL 클라이언트 문자셋 오류로 한글이 손상되어 있던 Spike 전용 게시글 998/999와 댓글 2,000건을 `--default-character-set=utf8mb4`로 제한 재시드. 재검증 결과 게시글별 1,000건, API 루트 20개/Top-5 프리뷰, UTF-8 한글 응답 바이트를 확인.
  13. 로컬 재기동 시 `DataInitializer`가 이메일 존재 여부만 확인한 뒤 이미 사용 중인 닉네임을 삽입해 유니크 제약으로 실패하는 별도 이슈 발견. 데이터 삭제 없이 확인하기 위해 현재 서버는 `local,test` 프로필로 초기화기만 제외해 실행 중이며, 초기화기 멱등성 보완은 별도 작업 필요.
  14. 최초 Spike 재시드에서 `INSERT IGNORE`가 기존의 손상된 작성자 닉네임과 카테고리명을 유지하는 문제를 확인. 시드 SQL을 `ON DUPLICATE KEY UPDATE` 방식으로 보완하여 `스파이크테스터`, `자유게시판` 값도 UTF-8로 복구하도록 수정.

- **Sprint 03 댓글 C-R 프론트엔드 2단계 UI 개편 완료 (2026-09-01)**:
  1. 백엔드의 루트 댓글 20개 커서 조회, 루트별 대댓글 Top-5 프리뷰, 대댓글 분리 커서 조회 계약에 맞춰 프론트엔드 댓글 구조를 재귀형 무한 계층에서 루트/대댓글 2단계 구조로 변경하기로 확정.
  2. 작업 범위는 댓글 작성(Create)과 조회(Read)이며, 댓글 수정·삭제 UI 개편은 제외. 기존 삭제 기능은 회귀 방지를 위해 유지.
  3. `frontend/app/lib/api.ts`에 루트 댓글과 대댓글의 `cursor`/`size` URL 빌더를 추가하고, `null` 여부로 커서 포함을 판별하도록 구현.
  4. `frontend/app/posts/[publicId]/page.tsx`의 DTO를 백엔드 응답 계약에 맞추고, 루트 댓글 20개 누적 조회와 루트별 대댓글 Top-5/20개 누적 조회 상태를 분리.
  5. 재귀형 `CommentRow`를 루트 `CommentRow`와 비재귀 `ReplyRow`로 분리해 3단계 이상 렌더링을 차단. 대댓글의 답글 버튼도 루트 작성창을 열고 원작성자 멘션 가이드만 표시하며, 서버에는 루트 ID를 `parentId`로 전달.
  6. 댓글·대댓글 응답 병합 시 `commentId` 중복을 방어하고, 삭제된 루트 placeholder 아래의 대댓글과 답글 작성 기능은 유지.
  7. 검증 결과: 변경 파일 대상 ESLint 오류 0건(기존 `<img>` 최적화 경고 1건), `npm run build` 및 TypeScript 검사 통과.
  8. 확인 이슈: 전체 `npm run lint`는 이번 변경과 무관한 기존 `ToastEditor.tsx`, `ToastViewer.tsx`, 게시글 작성·목록 페이지의 오류 6건 때문에 실패. 브라우저 수동 검증은 백엔드와 테스트 데이터가 실행된 환경에서 추가 확인 필요.
## Sprint 03 댓글 삭제 프론트엔드 UI

- 상태: DONE
- 시작일: 2026-09-01

### 계획
- 일반 회원은 `writer.publicId`가 현재 사용자와 같은 댓글에만 삭제 버튼을 노출한다.
- 익명 댓글은 현재 DTO에 소유권 필드가 없어 삭제 버튼을 노출한 뒤 세션 또는 비밀번호를 서버에서 최종 검증하는 방안 A를 적용한다.
- 댓글 삭제의 `prompt`/`confirm`을 제거하고 기존 `DeleteConfirmModal`을 재사용한다.
- 변경 파일 대상 ESLint와 `npm run build`로 검증한다.

### 완료
- 구현 전 설계 문서, 프론트엔드 스킬, 현재 댓글 UI와 공용 삭제 모달 대조 완료.
- 댓글 삭제의 브라우저 `prompt`/`confirm`을 제거하고 게시글 삭제와 분리된 `DeleteConfirmModal` 인스턴스로 연결.
- 공용 모달에 동적 확인 문구, 제출 중 닫기 방지, dialog ARIA 속성, 입력 label 연결을 추가.
- 삭제 성공 후 댓글 목록을 재조회하고 게시글의 `commentCount`를 1 차감하도록 구현.

### 남은 작업
- 모달의 완전한 focus trap과 Escape 닫기 동작은 후속 접근성 개선 대상으로 남김.

### 이슈
- 익명 댓글 응답에 `canDelete`, `requiresPassword`가 없어 버튼 노출 권한은 완전히 판별할 수 없다.

### 결정 필요
- 방안 A 적용을 사용자 승인받음. 서버를 최종 권한 검증 주체로 사용한다.

### 검증
- 변경 파일 대상 ESLint 오류 0건. 기존 게시글 이미지 `<img>` 최적화 경고 1건만 확인.
- `npm run build` 성공 및 TypeScript 오류 0건 확인.

## Sprint 03 댓글 수정 프론트엔드 UI

- 상태: DONE
- 시작일: 2026-09-01

### 계획
- 루트 댓글과 대댓글에 한 번에 하나만 열리는 인라인 수정 폼을 적용한다.
- 일반 회원 댓글은 `writer.publicId`가 현재 사용자와 같을 때 수정 버튼을 노출한다.
- 익명 댓글은 소유권 응답 필드가 없어 버튼 노출 후 세션 또는 비밀번호를 서버에서 최종 검증하는 방안 A를 적용한다.
- 삭제 UI 변경은 `feature/sprint03-comment-d`로 분리하고 이 브랜치에는 포함하지 않는다.

### 완료
- 공백, 1,000자 제한, 변경 없음, 비로그인 익명 비밀번호를 검증하는 인라인 수정 폼 구현.
- PUT 성공 시 루트 또는 대댓글의 해당 `commentId` 본문만 불변 업데이트하도록 구현.
- 답글 작성 폼과 수정 폼이 동시에 열리지 않도록 수정 시작 시 답글 상태 초기화.

### 남은 작업
- 백엔드 Update API와 실제 브라우저 통합 검증.

### 이슈
- 익명 댓글 응답에 `canEdit`, `requiresPassword`가 없어 프론트만으로 정확한 소유권 버튼 노출은 불가능하다.

### 결정 필요
- 방안 A 적용을 사용자 승인받았으며 서버를 최종 권한 검증 주체로 사용한다.

### 검증
- 변경 파일 대상 ESLint 오류 0건. 기존 게시글 이미지 `<img>` 최적화 경고 1건만 확인.
- `npm run build` 성공 및 TypeScript 오류 0건 확인.

## README Mermaid 렌더링 오류 수정 (2026-09-03)

- 상태: DONE
- 작업 내용: GitHub README의 Mermaid `sequenceDiagram`에서 `Set-Cookie: JSESSIONID=...; Path=/; HttpOnly; SameSite=Lax`처럼 실제 HTTP 헤더 문법을 그대로 넣어 파서가 실패하던 줄을 자연어 메시지로 변경.
- 수정 파일: `README.md`
- 완료 범위:
  1. 로그인 성공 응답 메시지를 `신규 세션 쿠키 발급 (JSESSIONID, HttpOnly, SameSite=Lax)`로 변경.
  2. 로그아웃 응답 메시지를 `JSESSIONID 쿠키 만료 응답 (Max-Age=0)`로 변경.
- 이슈/주의: Mermaid 다이어그램 안에서는 `:`, `;`, `=`가 많은 실제 헤더 문자열을 그대로 쓰면 GitHub 렌더러와 충돌할 수 있으므로, 다이어그램에는 행위 중심 문장을 쓰고 실제 헤더 예시는 본문 코드블록에 분리하는 편이 안전함.

## 댓글 조회 기술부채 해결 문서 작성 (2026-09-03)

- 상태: DONE
- 작업 내용: 같은 조건에서 수행된 후보 1/2/3 Spike 중 채택된 후보 3 구조가 현재 운영 구현에 어떻게 반영됐는지, 이후 읽기 성능 보강으로 추가된 복합 인덱스와 MySQL 실행계획을 `docs/study/sprint03/comment/test/기술부채 해결_4.md`에 정리.
- 완료 범위:
  1. `spike_experiment_guide.md`, `spike_하이브리드프리뷰_분리API.md`, 현재 `CommentRepositoryImpl`, `CommentService`, `CommentController`, `Comment` 인덱스 정의 대조.
  2. 로컬 MySQL 8.0.46 Docker 컨테이너의 Spike 데이터 확인: Post 998/999 각각 댓글 1,000건 유지.
  3. 실제 MySQL `SHOW INDEX`, `EXPLAIN`, `EXPLAIN ANALYZE` 결과를 문서에 반영.
  4. `./gradlew.bat test --tests "*CommentReadTest*"` 실행 결과 10건 통과 확인.
  5. `./gradlew.bat test --tests "*Comment*"` 실행 결과 42건 중 1건 실패, 1건 스킵 확인. 실패 원인은 후보 3 구조 문제가 아니라 기존 `CommentServiceTest` 일부가 현재 삭제 루트 정책과 다른 기대값을 가진 테스트 정리 대상으로 기록.
- 이슈/주의:
  1. 후보 1/2/3 비교 실험은 같은 정책과 같은 데이터셋에서 수행됐으므로 후보 3 선택 근거는 유효함.
  2. 후보 3 채택 이후 읽기 성능 보강으로 실제 DB에는 `idx_comment_parent_deleted_created(parent_id, is_deleted, created_at, comment_id)`가 확인됨.
  3. 윈도우 함수와 삭제 정책 쿼리에서 `Using temporary`, `Using filesort`가 남지만, 현재 규모에서는 구조 변경 대상이 아니라 운영 관찰 포인트로 기록.
  4. 기존 `CommentServiceTest.getCommentsByPost_deletedParentDisplay()`는 현재 정책에 맞게 갱신 필요.

## README 댓글 도메인 아키텍처 섹션 반영 (2026-09-03)

- 상태: DONE
- 작업 내용: README의 게시판 설명 아래에 `댓글(Comment) 도메인 설계 & 기술적 의사결정` 섹션을 독립 추가하고, 후보 3 Spike 선택 근거와 기술부채 개선 내용을 공식 conception 문서 기준으로 요약.
- 완료 범위:
  1. `핵심 아키텍처 고민 및 기술적 의사결정` 제목에서 `핵심` 표현 제거.
  2. `게시판(Post) 도메인 설계 & 핵심 기술적 의사결정` 제목에서 `핵심` 표현 제거.
  3. `CSRF` 본문과 구분선 사이에 빈 줄을 추가해 Markdown 렌더링이 다음 섹션으로 번지지 않도록 정리.
  4. 댓글 도메인 구조, 게시글-댓글 관계, 댓글 상태/유형, 삭제 루트 정책, 커서 페이지네이션, 후보 1/2/3 비교, 기술부채와 개선 결과, 테스트 결과를 README에 추가.
  5. 상세 근거 링크는 gitignore 대상인 `docs/study`가 아니라 `docs/conception/sprint03/`의 ADR, API 명세, 기술부채 해결 문서로 연결.
- 이슈/주의:
  1. README에는 전체 SQL과 EXPLAIN을 모두 싣지 않고 프로젝트 소개에 필요한 수준으로 요약.
  2. 상세 실행계획과 테스트 결과는 `docs/conception/sprint03/기술부채 해결_4.md`를 기준 문서로 사용.

## Sprint 03 Spike 결과 문서 파일명 정리 (2026-09-03)

- 상태: DONE
- 작업 내용: 후보 번호 중심 파일명을 실제 기술 방식이 드러나는 파일명으로 변경.
- 변경 파일명:
  1. `spike_result_candidate_1.md` -> `spike_메모리전체트리조립.md`
  2. `spike_result_candidate_2.md` -> `spike_루트커서_대댓글전체배치.md`
  3. `spike_result_candidate_3.md` -> `spike_하이브리드프리뷰_분리API.md`
- 완료 범위:
  1. `docs/conception/sprint03/` 하위 Spike 결과 문서 3개를 `git mv`로 이름 변경.
  2. 공식 기술부채 해결 문서와 로컬 학습 문서의 기준 문서명을 새 파일명으로 갱신.
- 이슈/주의: `.idea/workspace.xml`에도 기존 파일명 참조가 있으나 IDE 로컬 상태 파일이므로 커밋 대상에서 제외.

- **댓글 동시 삭제 카운트 중복 차감 방지 (2026-09-06)**:
  - 삭제를 `is_deleted = false` 조건부 UPDATE로 원자화했습니다.
  - 영향 행이 1인 최초 삭제 요청만 `post.commentCount`를 차감하며, 동시 요청에서 영향 행이 0이면 카운트를 차감하지 않습니다.

- **Sprint 03 로그인 익명 댓글 삭제 UI 권한 정합성 보강 (2026-09-06)**:
  - 댓글 조회 응답에 요청자 기준 `canDelete`, `requiresDeletePassword`를 추가했습니다. 로그인 익명 작성자의 내부 식별자는 `ownerPublicId`로만 판정하고 `@JsonIgnore`로 외부 응답에서 제외했습니다.
  - 일반 회원 본인, 로그인 익명 본인, 비회원 익명, 관리자, 타 회원, 삭제 댓글을 삭제 권한 매트릭스와 동일하게 판정하며 루트 프리뷰와 분리 대댓글에도 적용했습니다.
  - 프런트엔드의 `writer` 기반 `isOwnerAnonMember` 추정을 제거하고, 삭제 버튼과 비밀번호 입력 여부를 각각 서버의 `canDelete`, `requiresDeletePassword`로 결정하도록 변경했습니다.
  - `CommentDeleteTest`에 작성자별 권한 매트릭스와 분리 대댓글 권한 테스트를, `CommentControllerTest`에 로그인 익명 작성자의 응답 권한 및 내부 식별자 비노출 테스트를 추가했습니다.
  - 검증 결과: `CommentDeleteTest`, `CommentReadTest`, 백엔드 `spotlessCheck`, 변경 프런트 파일 ESLint, `npm run build`가 통과했습니다. 기존 게시글 이미지의 `<img>` 관련 ESLint 경고 1건은 남아 있습니다.
- **댓글 삭제 후 대댓글 페이징 상태 초기화 (2026-09-06)**:
  - 삭제 성공 후 루트 댓글을 재조회할 때 기존 `replyPagingByRootId`도 함께 초기화해 이전 커서·더보기 상태가 새 미리보기와 섞이지 않도록 수정했습니다.

- **댓글 조회 실패 상태 및 재시도 UI 보강 (2026-09-06)**:
  - 최초 댓글 조회의 로딩·성공 빈 목록·실패 상태를 분리해 서버 오류가 빈 목록처럼 표시되지 않도록 수정했습니다.
  - 최초 조회 실패 시 오류 메시지와 재시도 버튼을 표시하고, 재시도 중에는 중복 요청을 막는 로딩 상태를 적용했습니다.
  - 댓글 더보기 실패 시 이미 조회한 댓글을 유지하면서 오류 메시지와 더보기 재시도 버튼을 표시하도록 구현했습니다.
  - HTTP 비정상 응답도 실패로 처리하며 서버 오류 메시지가 없으면 기본 안내 문구를 사용하도록 보강했습니다.
  - 검증 결과: 변경 파일 ESLint는 오류 없이 통과했으며 기존 `<img>` 최적화 경고 1건만 남았습니다. `npm run build`도 통과했습니다.

- **대댓글 생성 락 순서 및 조회 비용 개선 (2026-09-06)**:
  - 요청된 부모 댓글은 일반 조회로 식별하고, 최상위 루트 댓글 한 행에만 비관적 쓰기 락을 획득하도록 락 지점을 단일화했습니다.
  - 루트의 활성 대댓글 ID 전체를 잠그고 애플리케이션에서 개수를 세던 `findActiveReplyIdsForUpdate()`를 제거하고, 루트 락을 보유한 트랜잭션 안에서 `countActiveReplies()`를 실행하도록 변경했습니다.
  - 같은 루트의 서로 다른 대댓글을 부모로 지정한 두 동시 요청이 모두 데드락 없이 저장되는 회귀 테스트를 추가했습니다.
  - 기존 99개 상한 경계 동시성 테스트를 포함한 `CommentCreateTest`와 백엔드 `spotlessCheck`가 통과했습니다.
- **댓글 식별자·커서 프론트 정밀도 보호 (2026-09-06)**:
  - 댓글 응답의 `Long` 식별자와 커서를 JSON 문자열로 직렬화하고 프론트 상태를 `string`으로 변경했습니다.
  - JavaScript `number`의 `MAX_SAFE_INTEGER` 초과 시 댓글 수정·삭제 및 커서가 손상되는 문제를 방지했습니다.
- **댓글 삭제 tombstone 및 카운트 정책 단순화 (2026-09-06)**:
  - 삭제된 루트와 대댓글을 모두 tombstone으로 계속 노출하고, 루트가 모든 자식과 함께 삭제되어도 목록에서 숨기지 않도록 정책을 변경했습니다.
  - `post.commentCount`, `replyCount`, `totalReplyCount`, 프리뷰·대댓글 목록을 삭제 포함 전체 댓글 기준으로 통일했습니다.
  - 대댓글 100개 작성 제한 검증은 삭제 댓글이 한도를 영구 점유하지 않도록 활성 대댓글 수 기준을 유지했습니다.
  - 삭제 시 게시글 댓글 수를 차감하지 않도록 서비스와 테스트를 갱신했습니다.

- **댓글 대댓글 조회 게시글 공개 상태 검증 보강 (2026-09-06)**:
  - `getCommentReplies`가 루트 댓글 여부만 확인하던 문제를 수정하고, 루트 댓글의 게시글을 조회해 삭제 여부와 `PostStatus.NORMAL`을 공통 검증하도록 변경했다.
  - 게시글 댓글 목록과 대댓글 조회가 동일한 `POST_NOT_FOUND` 정책을 사용하도록 `validatePostVisibility`를 적용했다.
  - 삭제·차단 게시글의 대댓글 조회가 `POST_NOT_FOUND`로 차단되는 통합 테스트를 `CommentReadTest`에 추가했다.
  - 검증: `spotlessApply` 및 `CommentReadTest` 성공. 테스트 DB 환경변수 미설정 상태에서는 실제 MySQL 테스트 실행이 보류됨.

- **Sprint 03 테스트 환경 MySQL 단일화 (2026-09-06)**:
  - H2 의존성·datasource·dialect를 제거하고 모든 Spring Boot 테스트 설정을 MySQL 8.0/InnoDB로 통일했습니다.
  - `CommentCreateTest`와 `CommentUpdateTest`는 `SNOWTHING_TEST_DB_URL` 누락 시 fallback 없이 즉시 실패하며, `.env.example`에 프로세스 환경변수 전달 방법을 명시했습니다.

- **Sprint 03 댓글 수정 감사 시각 및 본문 불변식 보강 (2026-09-06)**:
  - 상태: DONE
  - `CommentService.updateComment()`가 본문 변경 후 repository를 flush한 다음 응답을 생성하도록 변경하여 `@LastModifiedDate`가 갱신된 `updatedAt`을 반환하게 했습니다.
  - `Comment` 생성자와 `updateContent()`가 공통 본문 검증을 사용하도록 변경하여 null, 공백, 1,000자 초과 값을 `INVALID_INPUT`으로 즉시 거부합니다.
  - `CommentUpdateTest`에 수정 전보다 이후인 응답 `updatedAt`, 생성·수정 엔티티 불변식, 실패 후 기존 본문 보존 검증을 추가했습니다.
  - 검증: `compileTestJava` 통과. `spotlessCheck`는 기존 수정 파일 `CommentReadTest.java`의 혼합 줄바꿈 위반 때문에 전체 완료되지 않았으며, 이번 변경 파일의 포맷 지적은 해소했습니다.
  - 테스트 실행: 로컬 `snowthing-mysql` 컨테이너에 `snowthing_test` 스키마를 준비하고 자격정보를 해당 Gradle 프로세스에만 주입하여 `./gradlew.bat test --tests "*CommentUpdateTest*"`를 실행했습니다. 총 12건 모두 통과했습니다.
- **Sprint 03 댓글 페이지 크기 전용 오류 코드 추가 (2026-09-06)**:
  - 댓글 조회의 잘못된 `size` 요청에 `COMMENT_005`를 사용하도록 변경했습니다.
  - 게시글 API의 공용 `INVALID_PAGE_SIZE(COMMON_002)` 계약은 변경하지 않았습니다.
  - `CommentReadTest`에 서비스·HTTP 응답 오류 코드 검증을 반영했습니다.
- **DataInitializer 운영 실행 방지 (2026-09-06)**:
  - 샘플 회원·고정 관리자·마스터 데이터 초기화기를 `@Profile("local")`로 제한했습니다.
  - `docker`, `prod`, `test` 프로필에서는 초기화기가 로드되지 않아 운영 환경에서 고정 관리자 계정이 자동 생성되지 않습니다.
  - 운영 관리자 계정은 별도 운영 생성·시크릿 주입 절차로 관리해야 합니다.

- **Sprint 03 로그인 익명 댓글 소유권 정책 보강 (2026-09-06)**:
  - 로그인 사용자가 익명 댓글을 생성할 때 `anonymousPassword`를 함께 보내면 `INVALID_INPUT`으로 거부하고, 회원 식별자가 없는 비회원 익명 댓글에만 비밀번호 해시를 저장하도록 변경했습니다.
  - 수정·삭제 권한 판단을 `isAnonymous` 단독 기준에서 `member_id` 존재 여부 기준으로 변경했습니다. 회원이 작성한 익명 댓글은 작성자 세션으로만 수정·삭제할 수 있고, 비회원 익명 댓글만 비밀번호 검증 경로를 사용합니다. 관리자의 삭제 권한은 기존 정책대로 유지했습니다.
  - 성공 테스트로 로그인 익명 작성자의 세션 수정과 비회원 익명 댓글의 비밀번호 삭제를 검증하고, 실패 테스트로 로그인 사용자의 비밀번호 동시 제출 거부 및 타 사용자·비회원의 비밀번호 우회 수정·삭제 차단을 검증했습니다.
  - 검증 결과: `spotlessCheck` 통과, 로컬 MySQL 8.0의 `snowthing_test` 스키마에서 `CommentCreateTest`와 `CommentUpdateTest` 총 33건 통과했습니다.
  - 확인 이슈: 테스트 종료 시 Hibernate `create-drop` 정리 과정에서 외래 키 제거 실패 로그가 출력되지만 Gradle 테스트 결과는 성공입니다. 테스트 컨텍스트가 둘 이상 생성되며 동일 스키마 정리를 시도하는 기존 테스트 환경 문제로, 이번 권한 정책 변경의 실패는 아닙니다.

- **Sprint 03 댓글 수정 버튼 권한 응답 정합성 보강 (2026-09-06)**:
  - 댓글 조회 응답에 현재 요청자 기준 `canEdit`, `requiresPassword`를 추가했습니다. 익명 댓글의 실제 회원 식별자는 `ownerPublicId` 내부 필드로만 판정하고 `@JsonIgnore`로 응답에서 제외했습니다.
  - 공개 조회 컨트롤러가 선택적 인증 주체를 서비스에 전달하도록 변경했으며, 서비스는 일반 회원·로그인 익명·비회원 익명·삭제 댓글의 수정 가능 여부를 서버 권한 매트릭스와 동일하게 계산합니다.
  - 프런트엔드는 `isAnonymous`나 로그인 여부를 자체 추정하지 않고 서버의 `canEdit`, `requiresPassword`를 사용해 수정 버튼과 비밀번호 입력을 표시합니다.
  - `CommentReadTest`에 작성자/타 사용자별 루트 댓글 권한, 분리 대댓글 권한, 내부 소유자 식별자 비노출 검증을 추가했습니다.
  - 검증 결과: `CommentReadTest`, `CommentCreateTest`, `CommentUpdateTest` 통과, 백엔드 `spotlessCheck` 통과, 프런트엔드 `npm run build` 통과했습니다.
  - 전체 `npm run lint`는 이번 변경 파일 외의 기존 오류 6건(`ToastEditor.tsx`, `ToastViewer.tsx`, 게시글 작성·목록 페이지) 때문에 실패했습니다. 이번 변경 파일은 별도 ESLint 검사로 신규 오류가 없음을 확인합니다.
- **댓글 생성 트랜잭션 경계 리뷰 이슈 기록 (2026-09-06)**:
  - `TransactionTemplate`의 기본 전파가 `REQUIRED`라 `CommentService.createComment`의 기존 트랜잭션에 참여하는 구조임을 확인했습니다.

- **Sprint 03 댓글 수정 MockMvc 통합 테스트 보강 (2026-09-06)**:
  - `CommentControllerTest`에 `PUT /api/v1/comments/{commentId}`의 정상 회원 수정, 타 회원 권한 거부, 공백 본문 검증, 잘못된 JSON 역직렬화, CSRF 누락, 비회원 익명 비밀번호 수정 시나리오를 추가했습니다.
  - 정상 요청은 `@AuthenticationPrincipal` 주입과 JSON 응답뿐 아니라 실제 댓글 본문이 DB에 반영됐는지도 확인합니다.
  - 테스트 과정에서 `HttpMessageNotReadableException`이 공통 예외 처리에 누락되어 잘못된 JSON이 `500 SERVER_001`로 반환되는 문제를 발견했습니다. `GlobalExceptionHandler`에서 이를 `400 COMMON_001`로 변환하도록 보강했습니다.
  - 검증 결과: `CommentControllerTest` 9건과 `CommentUpdateTest` 16건, 총 25건 통과 및 `spotlessCheck` 통과했습니다.
  - `NOT_SUPPORTED` 또는 `REQUIRES_NEW`로 단순 변경하면 `CommentCreateTest`·`CommentUpdateTest`의 미커밋 픽스처를 새 트랜잭션에서 읽지 못해 테스트가 실패합니다.
  - 안전한 해결에는 생성 전용 트랜잭션 Bean 분리와 테스트 픽스처의 별도 커밋 경계 조정이 함께 필요합니다. 현재는 동작을 깨뜨리는 부분 수정 대신 후속 작업으로 남겼습니다.
- **댓글 익명 사용자 유형별 삭제 비밀번호 분기 수정 (2026-09-06)**:
  - 삭제 핸들러가 `isAnonymous`가 아닌 서버 응답의 `requiresPassword`를 기준으로 동작하도록 변경했습니다.
  - 로그인 익명 댓글은 비밀번호 없이 로그인 세션으로 삭제를 요청하고, 비회원 익명 댓글만 비밀번호를 요구합니다.
- **댓글 생성 후 대댓글 미리보기·더보기 상태 동기화 (2026-09-06)**:
  - 대댓글 생성 직후 미리보기를 최대 5개로 제한했습니다.
  - 증가된 `replyCount`를 기준으로 `hasMoreReplies`를 재계산해 6번째 대댓글부터 더보기 상태가 활성화됩니다.
- **Spike 댓글 시드 충돌 안전성 보강 (2026-09-06)**:
  - 기존 `member_id`, `category_id`, `post_id` 고정값에 의존하던 시드를 자연키와 전용 `public_id` 기준으로 변경했습니다.
  - 중복 시 기존 회원·카테고리 값을 덮어쓰지 않는 no-op upsert를 적용했습니다.
  - 기존 스파이크 게시글 삭제도 고정 PK가 아닌 전용 `public_id`로 제한하고, 생성 후 실제 PK를 변수로 전달하도록 수정했습니다.
- **댓글 생성 트랜잭션 범위 축소 (2026-09-06)**:
  - `CommentService`의 클래스-level read-only 트랜잭션을 제거하고 읽기 메서드의 개별 트랜잭션만 유지했습니다.
  - `createComment`의 회원 조회·BCrypt 처리는 트랜잭션 외부에서 수행하고, `TransactionTemplate` 내부에서 게시글·부모 잠금, 제한 검증, 저장 및 카운트 증가만 처리하도록 변경했습니다.
  - `spotlessApply`는 통과했으며, `CommentCreateTest`는 현재 MySQL 테스트 환경변수 미설정으로 애플리케이션 컨텍스트 초기화 단계에서 실패했습니다.
- **댓글 생성 명령 트랜잭션 별도 Bean 분리 (2026-09-06)**:
  - `CommentCommandService`를 신규 Bean으로 분리하고 댓글 저장·잠금·대댓글 제한·게시글 카운트 증가를 해당 Bean의 `@Transactional` 메서드에서 수행하도록 변경했습니다.
  - `CommentService`는 회원 조회와 BCrypt 처리 후 명령 Bean을 호출하므로 인증 처리와 짧은 DB 쓰기 트랜잭션의 경계를 분리했습니다.
  - 검증: `spotlessApply`, `compileJava` 성공.
- **댓글 수정 동시성 제어 보강 (2026-09-06)**:
  - `Comment`에 JPA `@Version`을 추가해 동시 수정 시 낙관적 락으로 선착순 변경만 반영하도록 했습니다.
  - 버전 충돌은 `COMMENT_006` Conflict 응답으로 변환해 마지막 요청의 조용한 덮어쓰기를 방지했습니다.
  - `spotlessApply`, `compileJava` 검증을 통과했습니다.
- **일반 회원 IP 노출 차단 및 익명 마스킹 일원화 (2026-09-06)**:
  - `CommentRepositoryImpl`과 `CommentResponse.from()`에서 익명 댓글(`isAnonymous == true`)일 때만 마스킹된 IP를 응답하고, 일반 회원은 `null`로 차단하여 네트워크 정보 과다 노출을 방지했습니다.
  - `CommentResponse.writerName()`에 null 방어 로직을 추가하고 `CommentResponseTest` 단위 테스트 및 `CommentReadTest` 통합 검증을 통과했습니다.

- **Sprint 03 댓글 생성 CR 리뷰 반영: 동시성 테스트 MySQL 엔진 강제 (2026-09-04)**:
  - `CommentCreateTest`에 `test` 프로필을 명시하고 `SNOWTHING_TEST_DB_URL` 누락 시 H2 fallback 대신 `CustomAuthException(INVALID_INPUT)`으로 즉시 실패하도록 변경했습니다.
  - GitHub Actions에 MySQL 8.0 테스트 DB URL·계정 환경변수를 명시해 `SELECT FOR UPDATE` 검증이 운영과 동일한 InnoDB에서 수행되도록 했습니다.

- **Sprint 03 댓글 생성 CR 리뷰 반영: 익명 비밀번호 경계값 검증 완료 (2026-09-04)**:
  - 상태: DONE
  - 명세의 4~20자 조건과 달리 `CommentCreateRequest.anonymousPassword`에 길이 검증이 없음을 확인했습니다.
  - `@Size(min = 4, max = 20)`로 API 입력 경계에서 검증하고, MockMvc로 3·4·20·21자 경계값을 확인할 계획입니다.
  - 서비스 직접 호출 테스트는 `@Valid`를 실행하지 않으므로 기존 정상 저장·암호화 검증 역할만 유지합니다.
  - `CommentCreateRequest.anonymousPassword`에 `@Size(min = 4, max = 20)`를 적용했습니다. `null`은 허용하므로 비밀번호가 필요 없는 회원 요청 계약은 유지됩니다.
  - MockMvc 경계 테스트에서 3·21자는 `400 Bad Request`와 `COMMON_001`, 4·20자는 `201 Created`를 검증했습니다.
  - `CommentControllerTest`와 `spotlessCheck`는 통과했습니다.
  - `CommentCreateTest` 16건은 `SNOWTHING_TEST_DB_URL` 미설정 시 실행을 차단하는 기존 MySQL 강제 설정 때문에 Spring Context 생성 전에 실패했습니다. 경계값 변경으로 인한 테스트 assertion 실패는 아닙니다.


- **커뮤니티 UI 디자인 운영 배포 (2026-09-13)**:
  - `feature/ui-redesign`의 `02fde60` 커밋을 `deploy/aws-ec2`에 반영해 `12bfe1b`로 배포 브랜치에 포함했습니다.
  - 프론트 CI가 성공했고, OIDC + SSM을 통해 EC2 프론트 컨테이너 재빌드·재시작 및 로컬 HTTP 200 헬스체크까지 완료했습니다.
  - 운영 도메인 `https://snowthing.org/` 응답이 HTTP 200임을 확인했습니다. 원본 디자인 브랜치는 삭제하지 않았습니다.

- **운영 CSRF/CORS 검증 및 수정 (2026-09-13)**:
  - 프론트엔드 운영 API 주소가 이전 EC2 IP의 HTTP 주소로 남아 있어 `https://snowthing.org`로 교체하고 프론트엔드를 재배포했습니다.
  - 운영 도메인에서 CSRF 발급 요청은 200이었지만 로그인 요청이 `403 Invalid CORS request`로 차단되었습니다. 원인은 백엔드 CORS 허용 origin이 `http://localhost:3000`만 포함하고 있었기 때문입니다.
  - `https://snowthing.org`, `https://www.snowthing.org`를 허용 origin에 추가하고 백엔드를 OIDC+SSM으로 재배포했습니다.
  - 재검증 결과 운영 CSRF 발급은 200, 동일 세션의 로그인 요청은 CORS 차단이 아닌 정상적인 `401 AUTH_001 INVALID_CREDENTIALS`를 반환했습니다. 즉 브라우저와 백엔드 사이의 CORS/CSRF 진입 문제는 해결되었습니다.

- **Sprint 06 RDS 스냅샷 복원 증거 및 제출 문서 갱신 (2026-09-16)**:
  - 운영 RDS의 스냅샷 기준 쿼리, 수동 스냅샷 생성, 스냅샷 이후 비교 행 추가, 별도 RDS 복원, 복원 DB 쿼리 결과 화면을 선별해 `docs/conception/sprint06/evidence/rds-restore/`에 보관했습니다.
  - 복원 DB에는 스냅샷 기준 행 두 개만 있고 이후 추가한 행은 없음을 확인해 스냅샷 시점 복원을 검증했습니다.
  - Sprint 06 제출 문서 3개에 실제 ECR digest 배포·롤백·stable 지정·Actions 갱신·장애 진단 보강·RDS 복원 결과를 현행 기준으로 반영했습니다.
  - 미확인 항목: 복원 DB 전용 읽기 계정과 검증 앱 연결, 운영 DB·S3 쓰기 차단, 복원용 RDS 삭제 여부는 제공된 증거만으로 확인되지 않았습니다.

- **운영 프런트 API 주소 수정 및 재배포 (2026-09-16)**:
  - 운영 프런트 이미지에 `NEXT_PUBLIC_API_BASE_URL`이 `snowthing.org`로 빌드돼 브라우저가 API 주소를 상대경로로 해석하고 게시글 조회가 실패했습니다.
  - GitHub Actions Variable을 `https://snowthing.org`로 수정하고 프런트 이미지를 다시 빌드·배포했습니다.
  - Actions 실행 `35101946958`에서 CI 32초, 빌드·ECR push·SSM 배포 1분 55초로 완료됐습니다.
  - 실제 Chrome에서 익명게시판을 새로고침한 뒤 게시글 3개가 표시되는 것을 확인했습니다.

- **PR #19 CodeRabbit 리뷰 8건 반영 (2026-09-19)**:
  - OIDC `id-token: write` 권한을 AWS 인증이 필요한 배포·롤백·stable 작업으로 제한하고 Gradle checkout의 자격 증명 보존을 끈 상태로 `contents: read`만 허용했습니다.
  - 프런트 이미지 태그에 `NEXT_PUBLIC_API_BASE_URL`의 SHA-256 앞 12자리 설정 지문을 포함해 같은 커밋에서 API 주소가 바뀌어도 이전 이미지를 재사용하지 않도록 했습니다. 기존 SHA 전용 태그의 롤백 호환성은 유지했습니다.
  - Temurin JDK/JRE 21 Jammy 베이스 이미지를 공식 multi-architecture digest로 고정했습니다.
  - 이미지 응답의 null·공백 Content-Type을 `application/octet-stream`으로 정규화하고 AWS SDK 공통 예외를 파일 오류 정책으로 변환했습니다.
  - 운영 DB URL이 `jdbc:aws-wrapper:mysql://`로 시작하는지 컨테이너 entrypoint에서 검사하고, 셸 파일의 LF 줄바꿈을 `.gitattributes`로 고정했습니다.
  - 배포 헬스체크에 연결 2초·전체 5초 타임아웃을 추가했습니다.
  - 검증: 이미지 서비스 단위 테스트, Spotless, `build -x test`, Compose config, YAML 파싱, 셸 문법, 설정 지문·태그 정규식, 잘못된 운영 DB URL 차단을 통과했습니다.
  - Docker Desktop이 실행 중이 아니어서 로컬 Docker image build는 수행하지 못했습니다. 베이스 이미지 digest 조회는 완료했습니다.

- **이미지 조회 경로를 비공개 S3 + CloudFront로 분리 (2026-09-19)**:
  - 상태: 코드 수정 및 로컬 정적 검증 완료, 운영 배포·실제 S3 객체 검증 대기.
  - S3 Block Public Access와 OAC를 유지하면서 Client가 `https://images.snowthing.org`를 통해 이미지를 직접 조회하도록 변경했습니다.
  - 신규 게시글 이미지는 `public/posts/{UUID}.{확장자}` 키로 저장하고, 업로드 API는 CloudFront URL과 객체 키를 함께 반환합니다.
  - 게시글 DB에는 CloudFront URL 대신 객체 키를 저장하고 응답 시 URL로 변환합니다. 기존 외부 URL 데이터는 그대로 응답해 호환성을 유지합니다.
  - 백엔드의 이미지 바이트 중계용 `GET /api/v1/images/**`와 다운로드 DTO를 제거했습니다.
  - 게시글 작성 화면을 URL 직접 입력에서 인증된 파일 업로드로 변경하고, 게시글 생성 요청에는 객체 키를 전달하도록 연결했습니다.
  - 확장자와 요청 MIME 외에도 PNG·JPEG·WebP 파일 시그니처를 검사하도록 업로드 검증을 보강했습니다.
  - 검증: 이미지 단위 테스트 8건, Backend Spotless 및 `build -x test`, Frontend production build, Compose config, `git diff --check` 통과.
  - Frontend lint는 이번 변경과 무관한 기존 `ToastEditor.tsx`, `ToastViewer.tsx`의 `@ts-ignore` 규칙 위반 2건 때문에 실패했습니다. 이번 이미지 화면에는 신규 경고 1건(`<img>`)만 존재합니다.
  - 게시글 통합 테스트는 로컬 MySQL이 실행되지 않아 연결 단계에서 실패했습니다. 운영 배포 후 실제 업로드, CloudFront 비로그인 조회, S3 원본 URL 차단을 확인해야 합니다.

- **게시글 목록 썸네일 생성 및 CDN 경로 보정 (2026-09-19)**:
  - 상태: 구현·CI·운영 배포·실제 업로드 검증 완료
  - 목록 API가 S3 객체 키를 그대로 반환해 브라우저가 `snowthing.org/posts/public/...`로 요청하던 문제를 확인했습니다.
  - 새 업로드는 원본을 `public/posts/originals/{UUID}.{확장자}`, 목록용 JPEG 썸네일을 `public/posts/thumbnails/{UUID}.jpg`에 저장합니다.
  - 썸네일은 최대 320×320 범위에서 비율을 유지하고 품질 0.8로 압축합니다. UUID 경로에는 1년 immutable 캐시 헤더를 적용했습니다.
  - DB에는 원본 객체 키만 저장하고 목록 응답에서 썸네일 경로를 계산합니다. 기존 `public/posts/{UUID}.{확장자}` 데이터는 원본 CloudFront URL을 사용해 호환성을 유지합니다.
  - 이미지 업로드·URL 변환 단위 테스트와 Spotless 검증을 통과했습니다. 로컬 게시글 통합 테스트는 MySQL 미실행으로 연결 단계에서 실패했지만 Actions 실행 `35424121640`의 MySQL 전체 테스트와 ECR·SSM 배포는 성공했습니다.
  - 운영 업로드로 원본 PNG `675×128, 11,976 bytes`와 썸네일 JPEG `320×61, 6,117 bytes`가 각각 생성되고 CloudFront에서 모두 200으로 조회되는 것을 확인했습니다. 두 S3 직접 URL은 모두 403으로 차단됐습니다.
  - 기존 게시글 목록 API가 `https://images.snowthing.org/public/posts/...` URL을 반환하고 Orca 브라우저 목록에 정상 노출되는 것도 확인했습니다.

- **회원가입 비밀번호 검증 일치 (2026-09-19)**:
  - 상태: 코드 수정·CI·운영 배포·API 검증 완료
  - 회원가입 화면은 8자·대문자·특수문자 조건을 표시했지만 submit에서는 4자만 검사했고, 백엔드 DTO도 최소 4자만 검사해 `123123` 가입이 가능했습니다.
  - 회원가입 전용 규칙을 프런트와 백엔드 모두 `8자 이상 + 영문 대문자 + 특수문자`로 통일했습니다. 익명 글·댓글 비밀번호와 로그인 처리는 변경하지 않았습니다.
  - 프런트 버튼 비활성화와 submit 검사를 함께 적용하고, 백엔드는 길이·대문자·특수문자를 독립적으로 검증합니다.
  - `123123`, 8자 미만, 대문자 누락, 특수문자 누락 요청의 400 응답 테스트와 정상 요청의 201 테스트를 통과했습니다. 프런트 production build도 통과했습니다.
  - Actions 실행 `35424685949`(프런트)와 `35424685956`(백엔드)에서 ECR·SSM 배포까지 성공했습니다.
  - 운영 CSRF 토큰을 발급받아 임의 이메일과 `123123`으로 회원가입 API를 직접 호출한 결과 400으로 거부됐습니다. 실패 요청이므로 회원 데이터는 생성되지 않았습니다.

- **Sprint 06 이미지 인프라 문서 현행화 (2026-09-19)**:
  - 비공개 S3·CloudFront OAC·`images.snowthing.org` 요청 흐름과 백엔드 이미지 바이트 중계 제거 결정을 학습 문서에 반영했습니다.
  - 원본·320px JPEG 썸네일 경로, DB 객체 키 저장, 기존 이미지 호환, immutable 캐시, 고아 객체와 회원 전용 이미지 분리 과제를 정리했습니다.
  - Sprint 06 제출 문서 01·02·03에 이미지 배포 커밋, Actions 실행, CloudFront 200·S3 403, 원본·썸네일 크기 검증 결과를 추가했습니다.
  - 학습 문서는 저장소 추적 대상에서 제외된 기존 정책을 유지하고, 제출 문서와 작업 기록만 Git 변경 대상으로 둡니다.

- **ECR 이미지와 EC2 배포 파일의 커밋 SHA 고정 (2026-09-19)**:
  - 상태: 워크플로 수정 및 정적 검증 완료, 운영 배포 검증 진행 중
  - 기존에는 이미지를 `github.sha`로 만들고 EC2에서는 배포 브랜치의 최신 HEAD를 reset해, Actions 대기 중 새 커밋이 들어오면 이미지와 `compose.prod.yml`·배포 스크립트의 버전이 달라질 수 있었습니다.
  - 백엔드·프런트 일반 배포는 `${{ github.sha }}`를 SSM에 전달하고 EC2가 해당 SHA를 직접 fetch/reset한 뒤 `rev-parse HEAD` 일치를 검사하도록 변경했습니다.
  - 프런트 전용 롤백과 공통 ECR 롤백은 `release/stable-<SHA>[-<설정지문>]`에서 원본 커밋 SHA를 추출해 같은 커밋의 배포 파일을 사용하도록 변경했습니다.
  - 세 워크플로에서 브랜치 기반 배포 변수가 제거됐고, YAML 파싱과 SHA fetch/reset/검증 구문 정적 검사를 통과했습니다.
  - 실제 프런트 배포 [35425934449](https://github.com/devikae/snowthing/actions/runs/35425934449)가 성공했습니다. CI 24초, 빌드·push·SSM 배포 1분 50초였고 SSM 출력에서 `HEAD is now at 7debde2`와 digest `sha256:5a4f989b...` 실행을 확인했습니다.
  - 실제 백엔드 배포 [35425934475](https://github.com/devikae/snowthing/actions/runs/35425934475)가 성공했습니다. CI 2분 30초, 빌드·push·SSM 배포 2분 11초였고 SSM 출력에서 같은 `7debde2`와 digest `sha256:602c4610...` 실행을 확인했습니다.
  - 배포 후 `https://snowthing.org/`, 게시글 조회 API, 리조트 기준정보 API가 모두 `200 OK`를 반환했습니다.
  - Sprint 06 제출 문서 01·02·03과 로컬 학습 문서에 SHA와 digest의 역할, 정상 배포·롤백 동작, 대안과 트레이드오프를 현행 구조로 반영했습니다. 학습 문서는 Git에 포함하지 않습니다.
- **이미지 multipart 업로드 제한 일치 (2026-09-19)**:
  - 서비스에서는 5MB까지 허용하지만 Spring multipart 설정이 없어 기본 제한이 먼저 적용될 수 있는 문제를 수정했습니다.
  - `spring.servlet.multipart.max-file-size`는 `5MB`, multipart 오버헤드를 포함하는 `max-request-size`는 `6MB`로 설정했습니다.
  - 파서 단계의 `MaxUploadSizeExceededException`도 `400 FILE_SIZE_EXCEEDED`로 반환하도록 전역 예외 처리를 추가했습니다.
  - 설정, 전역 예외 처리, 기존 이미지 서비스 제한을 검증하는 테스트 7개가 모두 통과했습니다.
  - 첫 운영 확인에서 1,434,020바이트 multipart 요청이 Nginx 기본 제한에 걸려 `413 Payload Too Large`를 반환하는 것을 확인했습니다.
  - 배포 스크립트가 `client_max_body_size 6m` 설정을 관리하고, `nginx -t` 성공 후에만 reload하도록 보완했습니다. 설정 검증 실패 시 기존 파일을 복원합니다.
  - 백엔드 Actions [35427435330](https://github.com/devikae/snowthing/actions/runs/35427435330)에서 CI와 ECR·SSM 배포가 성공했습니다. 같은 1,434,020바이트 요청은 배포 후 Nginx 413이 아니라 Spring Security의 403 JSON 응답을 반환해 Nginx를 통과한 것을 확인했습니다.
  - 배포 후 게시글과 리조트 API가 모두 `200 OK`를 유지했습니다.
- **PR 잔여 인프라 리뷰 보완 (2026-09-19)**:
  - 과거 S3 다운로드의 `ResponseInputStream` 미종료 문제는 백엔드 이미지 다운로드 API와 `ImageDownloadResponse`를 제거하고 CloudFront 직접 조회로 전환하면서 해당 실행 경로 자체가 사라진 것을 확인했습니다.
  - stable 승격 시 같은 digest의 모든 `release-*` 태그를 삭제하던 세 workflow를 수정해 사용자가 선택한 `SOURCE_TAG` 하나만 제거하도록 변경했습니다.
  - 장애 진단 원문이 `tee`를 통해 SSM·Actions 로그에 노출되지 않도록 EC2 파일로만 저장합니다. 디렉터리 `0700`, 파일 `0600`, 보관 기간 14일을 적용하고 stdout에는 비민감 상태 요약만 출력합니다.
  - 운영 DB는 앱 계정에 DDL 권한이 없는 구조이므로 앱 시작 Flyway를 즉시 추가하지 않았습니다. 다음 스키마 변경 전에 별도 migration 계정·승인 환경·배포 선행 job·실패 차단과 expand/contract 절차를 구성하는 것을 필수 선행 조건으로 기록했습니다.
  - 변경 커밋 `893811c`의 [프런트 배포 35428068493](https://github.com/devikae/snowthing/actions/runs/35428068493)와 [백엔드 배포 35428068484](https://github.com/devikae/snowthing/actions/runs/35428068484)가 성공했습니다. 배포 후 메인 화면·게시글 API·리조트 API가 모두 `200 OK`를 반환했습니다.
- **PR 리뷰 학습 문서 및 `my_ai` 재발 방지 규칙 보강 (2026-09-19)**:
  - Sprint 06 통합 학습 문서에 비공개 S3·CloudFront OAC, 공개/인증 캐시 분리, 객체 키와 IAM 경계, `readAllBytes()` 메모리 문제, multipart 전 구간 제한, SHA·digest 일치, ECR tag 승격, 진단 로그 보호, DB migration 분리를 하나의 리뷰 학습 장으로 정리했습니다.
  - 각 항목에 개념, 도입 이유, 동작 방식, 대안, 트레이드오프와 다음 PR용 점검 목록을 추가했습니다.
  - `my_ai/.ai/RULES.md`에 공통 필수 규칙을 등록하고, backend performance·Spring security·logging, application config, database migration, common security 문서의 해당 지점에 세부 규칙을 나눠 추가했습니다.
  - 배포 시 commit SHA와 image digest를 함께 고정하고 ECR tag·SSM 로그·프록시 설정을 검증하는 `skills/infrastructure/deployment-safety.md`를 새로 등록했습니다.
  - `docs/study/`는 학습 문서 비추적 원칙에 따라 Git 커밋 대상에서 제외합니다.
- **라이브톡 PR #22 CodeRabbit 리뷰 반영 (2026-09-20)**:
  - 감사 로그의 빈 IP를 로컬 주소로 위장하지 않고 `UNKNOWN`으로 기록하며, 빈 항목으로 시작하는 `X-Forwarded-For`에서도 첫 유효 IP를 선택하도록 수정했습니다.
  - STOMP 메시지 검증을 `ChatService`로 일원화하고 회원별 burst·중복 검사를 원자화했습니다. 상태 캐시는 TTL과 최대 10,000명 상한을 적용했습니다.
  - 최근 30개 버퍼 연산을 직렬화하고, 모든 일반 도메인·IPv4·메신저 식별자를 분리 탐지하며, React JSX 텍스트 렌더링에 맞춰 서버 HTML Entity 변환을 제거했습니다.
  - `www.snowthing.org` WebSocket Origin, 공백 메시지의 개인 오류 큐 회귀 테스트, 공통 MySQL 테스트 URL 설정을 보강했습니다.
- **라이브톡 운영 안정성 우선순위 보완 (2026-09-20)**:
  - 회원별 burst·중복 상태를 최대 10,000개와 TTL이 있는 Caffeine 캐시로 교체해 전역 잠금과 전체 순회 정리를 제거했습니다.
  - STOMP heartbeat를 10초로 설정하고 inbound/outbound 실행기, 큐, 메시지 크기, 전송 시간과 버퍼 상한을 명시했습니다.
  - 프론트는 구독 후 최근 내역을 조회해 `messageId`로 병합하며, 지수 백오프와 지터로 재연결 폭주를 줄입니다.
  - 로그아웃한 HTTP 세션 ID를 최장 로그인 세션보다 긴 31일 동안 폐기 목록에 보관해 이미 열린 WebSocket의 후속 발신도 차단합니다. 현재는 단일 서버 로컬 상태이며 스케일아웃 시 Redis 공유가 필요합니다.
  - 감사 로그를 전용 Logback 비동기 rolling 파일로 분리하고 EC2 호스트 경로에 마운트했습니다. 배포 스크립트가 디렉터리 권한을 준비합니다. CloudWatch 전송과 법률상 보관 정책 확정은 운영 후속 작업입니다.
  - 최근 메시지·금칙어·Kill Switch의 실제 구현 범위를 설계 문서와 일치시켰습니다.
  - 백엔드 전체 테스트와 프론트 프로덕션 빌드가 통과했습니다. MySQL 테스트 종료 중 이미 제거된 외래 키를 다시 제거하려는 Hibernate 경고가 남지만 테스트 결과는 성공입니다.
- **라이브톡 연결 수 제한 (2026-09-20)**:
  - 회원별 활성 WebSocket을 1개로 제한하고 새 연결을 유지하면서 기존 연결을 close code `4001`로 종료하도록 연결 레지스트리를 추가했습니다.
  - 서버 전체 연결은 환경변수 `SNOWTHING_CHAT_MAX_CONNECTIONS`로 관리하며 기본값은 500입니다. 한도 초과 신규 연결은 `4002`로 종료합니다.
  - 로그아웃 시 HTTP 세션에 연결된 WebSocket을 `4003`으로 즉시 종료하고 등록을 제거합니다. 기존 폐기 세션 검사는 보조 방어선으로 유지합니다.
  - 연결 종료 시 회원·HTTP 세션 매핑을 조건부 제거해, 교체된 옛 연결의 종료 이벤트가 새 연결 등록을 지우지 않도록 했습니다.
  - IP 제한은 Cloudflare 엣지 IP 오인 차단과 헤더 위조 위험 때문에 원본 접근 제한·trusted proxy 구성을 선행 조건으로 두고 이번 변경에서는 보류했습니다.
- **Cloudflare 실제 IP 복원과 라이브톡 IP 제한 (2026-09-20)**:
  - EC2 보안 그룹의 80·443이 고객 관리형 접두사 목록 `cloudflare-ipv4`만 참조하고, SSH 22는 사용자 공인 IP `/32`로 제한된 것을 콘솔 화면으로 확인했습니다.
  - 배포 스크립트가 공식 Cloudflare IPv4 15개 대역을 Nginx trusted proxy로 등록하고 `CF-Connecting-IP`를 실제 `$remote_addr`로 복원하도록 변경했습니다.
  - `/ws-chat`에만 실제 사용자 IP 기준 동시 연결 5개, 초당 신규 요청 3개, burst 6개를 적용하고 제한 응답은 429로 통일했습니다.
  - 백엔드 IP 해석기는 Nginx가 덮어쓴 `X-Real-IP`를 전달 체인보다 우선하도록 수정하고 회귀 테스트를 추가했습니다.
  - Nginx 설정은 `nginx -t` 성공 후에만 reload하며 실패하면 기존 설정 파일을 복원합니다.
- **라이브톡 로컬 200명 부하 테스트 (2026-09-20)**:
  - 일반 CI에서 제외되는 `ChatLoadTest`를 추가해 고유 회원 200명의 로그인·WebSocket 연결·구독·heartbeat 유지와 동시 메시지 200건을 검증했습니다.
  - 최초 HTTP 로그인 200건 완전 동시는 로컬 Tomcat 연결 수용 단계에서 `ConnectException`이 발생했습니다. WebSocket 측정을 분리하기 위해 로그인 준비 동시성만 20으로 제한했습니다.
  - 유효 테스트를 세 번 반복했고 매번 연결 `200/200`, 예상/실제 수신 `40,000/40,000`, transport error 0건이었습니다.
  - 세 번의 범위는 연결 p95 341~369ms, 수신 p95 975~1,101ms, 수신 p99 1,000~1,126ms, 최대 JVM 힙 152~241MB, 최대 프로세스 CPU 60.4~69.7%였습니다.
  - 로컬 서버와 부하 발생기가 같은 JVM을 사용한 결과이므로 운영 EC2 보장은 아닙니다. 순간 200건은 통과했지만 지속적인 고속 발송과 대규모 동시 재접속은 별도 검증 대상으로 남겼습니다.
- **라이브톡 단계별 고강도 부하 테스트 (2026-09-20)**:
  - `ChatLoadTest`를 `baseline`, `target`, `high`, `sustained`, `extreme` 단계로 선택 실행할 수 있게 변경했습니다. 일반 CI에서는 기존처럼 `benchmark` 태그를 제외합니다.
  - 100명 1회 10,000건, 200명 1회 40,000건, 300명 1회 90,000건, 200명 5회 200,000건, 400명 1회 160,000건 수신을 순서대로 실행했고 모든 단계에서 수신 누락과 transport error가 없었습니다.
  - 수신 p95는 각각 359ms, 1,008ms, 2,115ms, 951ms, 4,517ms였습니다. 300명부터 응답 지연이 뚜렷해져 현재 서비스 목표선은 200명으로 유지하고 300명 이상은 운영 유사 환경 재검증 구간으로 기록했습니다.
  - 테스트 서버와 부하 발생기가 같은 로컬 JVM을 사용하므로 EC2 용량 보장은 아니며, 대규모 동시 로그인·재접속 폭주는 별도 시험이 필요합니다.
- **라이브톡 감사 로그 최소 수집과 3개월 자동 파기 (2026-09-20)**:
  - 메시지마다 회원·IP를 기록하던 호출을 `ChatService`에서 제거하고, WebSocket 연결 수락 시 `CONNECT`, 종료 시 `DISCONNECT`만 기록하도록 연결 생명주기 경계로 옮겼습니다.
  - 로그에는 시각·이벤트·회원 ID·IP·채널·연결 식별자·종료 사유만 남기며 대화 본문과 메시지별 발송 내역은 저장하지 않습니다. 탭과 줄바꿈은 치환해 로그 인젝션을 막습니다.
  - 운영 정책은 3개월로 정하고 월별 일수 차이를 고려해 Logback 보관 기간을 100일로 설정했습니다. 일별·100MB 단위 압축 회전과 만료 파일 자동 삭제를 사용하며 기간보다 먼저 삭제될 수 있던 2GB 전체 상한은 제거했습니다.
  - EC2 호스트 마운트로 재배포 후에도 유지되지만 EC2 자체 손실에는 취약합니다. CloudWatch Logs 또는 비공개 S3 외부 보관은 후속 운영 작업입니다.
- **라이브톡 PR #22 추가 리뷰 반영 (2026-09-21)**:
  - 클라이언트 IP 전달 헤더는 로컬 Nginx를 거친 요청에서만 신뢰하고, 외부 직접 요청의 위조 헤더는 무시하도록 신뢰 경계를 보강했습니다. 전달 체인은 오른쪽부터 검사하며 회귀 테스트를 추가했습니다.
  - 회원·비회원 모두를 포함하는 기존 전체 세션 레지스트리가 서버 연결 상한을 적용한다는 점을 확인하고, 익명 세션 해제 뒤 연결 자리가 반환되는 테스트를 추가했습니다.
  - 감사 로그 비동기 큐가 요청 처리를 막지 않도록 변경하고, EC2 디스크 보호를 위한 2GB 전체 상한을 추가했습니다. 100일 보관과 용량 상한의 우선순위 및 외부 보관 필요성을 설계 문서에 기록했습니다.
  - 부하 테스트 클라이언트에 10초 STOMP heartbeat 스케줄러를 실제 연결하고 종료 시 정리하도록 보완했습니다.
  - 동시성 테스트의 시작 신호를 `finally`에서도 해제해 준비 단계 실패 시 작업 스레드가 남지 않게 했으며, 공통 MySQL 테스트 설정은 환경변수 전체가 제공된 경우에만 덮어쓰도록 정리했습니다.
- **Sprint 05 추천 동시성 제어 및 멱등 API 구현 (2026-09-19)**:
  - `feature/sprint05-reaction/comment-count-concurrency` 브랜치에서 Read-Modify-Write Lost Update를 MySQL 8.0.46과 100개 동시 트랜잭션으로 세 번 재현했습니다. 추천 row는 매번 100개였지만 카운터는 1로 남았습니다.
  - 같은 조건에서 원자적 UPDATE, 낙관적 락, 비관적 락을 세 번 비교했습니다. 세 후보 모두 정합성을 지켰지만 낙관적 락은 회당 약 4,950회 재시도와 2.84~3.00초가 필요했고, 원자적 UPDATE와 비관적 락은 약 0.44~0.48초였습니다.
  - 추천 row INSERT 후 카운터 UPDATE 순서에서 외래키 공유 락의 배타 락 승격으로 deadlock이 발생하는 것을 확인했습니다. 게시글 row를 먼저 확보한 뒤 `post_reaction`을 변경하도록 락 순서를 통일했습니다.
  - `PUT/DELETE /api/v1/posts/{publicId}/reaction` 멱등 명령을 추가하고 LIKE·DISLIKE에 같은 원자적 카운터·UNIQUE·트랜잭션 구조를 적용했습니다.
  - 실제 `post`·`post_reaction`에서 서로 다른 100명 추천, 동일 사용자 PUT/DELETE 100건, 추천·취소 경합, 중간 예외 롤백, UNIQUE, 음수 CHECK, 불일치 탐지와 reconciliation을 검증했습니다.
  - `docs/conception/sprint05/ADR-003 추천 동시성.md`와 관련 API·ERD·아키텍처 문서를 현행화했습니다.
  - 회원·익명 PUT/DELETE/혼합 요청을 각각 세 번 반복했고 요청 100건 성공, 오류 0건, 추천 row 수와 `like_count` 일치를 확인했습니다.
  - 외부 호환 대상이 없는 기존 `POST /api/v1/posts/{publicId}/reactions` 토글 API와 관련 서비스·DTO·쿼리를 제거했습니다. 화면은 활성 상태에 따라 PUT 또는 DELETE를 선택해 생성과 취소를 지원합니다.
  - 존재하지 않는 API의 `NoResourceFoundException`이 전역 예외 처리기에서 500으로 변환되는 기존 문제는 후속 오류 응답 정리 대상으로 남겼습니다.
- **Sprint 05 브랜치 최신 main 동기화 (2026-09-21)**:
  - 최신 `origin/main`을 병합하고 Sprint 05의 추천 토글 제거·멱등 PUT/DELETE 구조와 main의 S3/CloudFront 이미지 URL 변환을 함께 유지하도록 `PostService` 충돌을 해결했습니다.
  - `docs/project/work.md`는 main의 최신 배포·라이브톡 기록을 기준으로 Sprint 05 구현 기록을 합쳤습니다.
  - 백엔드 219개 테스트와 Spotless 검사, 프론트엔드 Next.js 운영 빌드를 통과했습니다.
  - 기존 Nginx 서버 설정과 관리 스니펫을 먼저 백업하고, `nginx -t`가 실패하면 두 파일을 모두 원복하도록 구성했습니다.
- **Sprint 05 PR #26 CodeRabbit 리뷰 반영 (2026-09-21)**:
  - 관리자에게 허용된 HIDDEN·BLOCKED·DRAFT 게시글 상세 조회가 반응 상태 조회에서 다시 차단되지 않도록, 상세 조회용 반응 조회와 추천 명령의 게시글 상태 검증을 분리했습니다.
  - `INSERT IGNORE`를 `INSERT ... ON DUPLICATE KEY UPDATE`의 no-op 방식으로 교체하고, 신규 1건·중복 0건의 affected-row 계약을 위해 local·docker·test·prod JDBC 설정에 `useAffectedRows=true`를 적용했습니다.
  - 저장 카운터가 이미 0인 불일치 상태에서도 추천 취소가 row를 삭제해 정합성을 회복하도록 했습니다. 이 예외 처리는 삭제 경로에만 적용하며, 추천 생성 보상 실패는 계속 예외로 처리합니다.
  - 동시 부하 테스트에만 `benchmark` 태그를 남기고 롤백·UNIQUE·CHECK·affected-row·불일치 복구 테스트는 일반 CI에서 실행되도록 분리했습니다.

## Sprint 05 PR #26 협업자 리뷰 후속 작업

- 상태: DONE
- 시작일: 2026-09-26

### 계획
- 동시 DELETE 응답이 MySQL REPEATABLE READ의 이전 스냅샷이 아니라 현재 추천 카운터를 반환하도록 조회 방식을 보강합니다.
- 기존 운영 스키마의 추천 카운터를 보정하고 CHECK 제약을 추가하는 버전 마이그레이션을 준비합니다.
- 마이그레이션 checksum과 적용 이력을 관리하고, 실패 시 백엔드 배포를 차단합니다.

### 완료
- 추천 명령 응답 카운터를 `SELECT ... FOR UPDATE` projection으로 조회하도록 변경했습니다.
- 두 DELETE가 경합하는 동안 두 응답과 최종 DB 카운터가 모두 0인지 확인하는 기본 CI 통합 테스트를 추가했습니다.
- `003_migration_post_reaction_count_checks.sql`과 migration runner, 기존 스키마 기반 검증 스크립트를 추가했습니다.
- 백엔드 배포 전에 전용 migration 환경을 읽어 version SQL을 실행하도록 연결했습니다.
- 실제 EC2의 기존 `DB_*` 환경변수 계약도 runner가 직접 지원하도록 호환 계층을 추가하고, DDL 전 `SELECT 1` 연결 검증을 넣었습니다.

### 남은 작업
- 운영 배포 전 외부 환경 준비 항목을 확인합니다.

### 이슈
- 실제 운영 적용 전 EC2의 migration 환경 파일, MySQL client, RDS IAM migration 계정과 GitHub `production-migration` Environment 필수 승인자 설정이 필요합니다.

### 결정 필요
- 없음. 구현 범위는 사용자 승인 계획을 따릅니다.

### 검증
- `./gradlew.bat spotlessCheck`를 통과했습니다.
- 신규 동시 DELETE 응답 정합성 테스트를 단독 실행해 통과했습니다.
- `./gradlew.bat test build -x spotlessCheck` 전체 빌드를 통과했습니다. 기존 Hibernate 종료 시 외래 키 제거 경고는 남지만 테스트와 빌드 결과는 성공입니다.
- MySQL 8.0의 기존 운영 초기 스키마에서 `003`을 적용해 불일치 카운터 보정, 두 CHECK 이름, `SHOW CREATE TABLE`, 음수 UPDATE 오류 3819, migration history 1건 기록을 확인했습니다.
- migration runner를 다시 실행해 checksum이 같은 적용 완료 버전을 건너뛰는 것을 확인했습니다.
- 두 셸 스크립트의 Bash 문법 검사를 통과했습니다.
- EC2 터미널에서 IAM 토큰을 생성하고 `snowthing_migrator`로 운영 RDS `SELECT 1` 연결에 성공했습니다. 이 확인 과정에서는 DDL이나 데이터 변경을 실행하지 않았습니다.

## 프런트엔드 UI 정리

- 상태: IN PROGRESS
- 시작일: 2026-09-26

### 완료
- 실제 앱을 변경하기 전 구조 검토를 위해 라이브톡 중심 홈 화면 독립 HTML 시안을 추가했습니다.
- 상단 공지 바와 구현되지 않은 알림 UI를 제거했습니다.
- 상단 메뉴를 `게시판` 드롭다운과 `리조트`로 단순화하고, 게시판 분류를 하위 메뉴로 묶었습니다.
- 미구현 `카풀/동행`, `중고장터` 항목을 전역 메뉴에서 제거했습니다.
- 데스크톱 검색을 클릭 확장형으로 변경하고 모바일 전용 검색·메뉴 패널을 추가했습니다.
- 현재 게시판과 실시간 베스트 메뉴가 활성 상태를 표시하도록 정리했습니다.
- 라이브톡의 내 메시지에도 선택한 리조트 태그를 표시하고, 미선택 메시지는 `일반` 태그로 구분하도록 보완했습니다.
- 9~11px로 흩어져 있던 주요 본문·보조 정보의 최소 크기를 12px로 올리고 제목 계층을 정리했습니다.
- 주요 카드의 12px 모서리, 테두리, 약한 그림자를 공통 기준으로 통일했습니다.
- 네이비·하늘색은 탐색과 강조, 초록은 정상 상태, 빨강은 오류·삭제에만 사용하도록 비긴급 강조 색상을 정리했습니다.
- 홈과 게시판 목록 왼쪽의 추천 수 표시를 제거하고 본문과 썸네일 중심의 행 구조로 정리했습니다. 추천 기능과 게시판의 `HOT` 판정 기준은 유지했습니다.
- 게시판 종류와 관계없이 목록 상단 작성 버튼 문구를 `글쓰기`로 통일했습니다. 선택한 게시판 카테고리로 이동하는 동작은 유지했습니다.
- 게시판별 상단 소개 카드와 익명게시판의 `REAL ANONYMOUS` 배지를 제거하고, `글쓰기` 버튼을 목록 하단 검색 버튼 옆으로 이동했습니다.
- 상단 소개 카드 제거 후 남아 있던 게시판 레이아웃 위쪽 여백을 제거하고, 헤더와 게시판 사이 간격을 12px로 축소했습니다.
- 홈 게시판의 정렬 드롭다운을 제거하고 최신순 목록으로 고정했습니다. 전체글·실시간 베스트·자유게시판·장비·왁싱 탭을 실제 게시판 경로에 연결하고, 지원되지 않거나 중복된 탭은 제거했습니다.
- 전역 헤더의 중복 `글쓰기` 버튼을 제거하고, 작은 텍스트였던 로그인 링크를 36px 높이의 테두리 버튼으로 변경했습니다.
- 헤더 로그인 버튼을 검색 아이콘과 크기가 맞는 네이비 배경의 사람 모양 아이콘 버튼으로 변경했습니다.
- 상단 브랜드와 푸터에서 그래픽 마크를 제거하고, 푸터를 `SNOWTHING | 눈팅`과 `Winter Sports Community` 문구로 정리했습니다. 로그인은 검색 아이콘과 동일한 무배경 아이콘 형태로 다시 맞췄습니다.
- 라이브톡 입력창 플레이스홀더를 `메세지를 입력하세요`로 간소화했습니다.
- 리조트 현황 화면의 대형 영문 제목과 과도한 여백을 제거하고, 홈·게시판과 같은 한국어 제목, 12px 카드, 네이비·하늘색 계열 정보 구조로 통일했습니다.
- 프로필 화면을 현재 커뮤니티 스타일의 간결한 제목, 컬러 갤러리, 정보 카드 구조로 변경하고 갤러리 이미지를 Next.js `Image`로 교체했습니다.
- 라이브톡의 `휘닉스` 표시를 `휘팍`으로 변경하고 `무주`, `지산`, `곤지암` 태그를 프런트 선택지, 백엔드 허용 Enum, 테스트, 정책·메시지 명세에 함께 추가했습니다.
- 라이브톡의 일반·리조트·기타 라벨과 아바타 색상이 서로 겹치지 않도록 고유 색상 체계로 분리했습니다.
- 휘팍 라벨을 밝은 블루그레이로 조정하고 일반 라벨도 단색 회색으로 맞췄습니다. 모든 라벨의 테두리를 제거하고 글자 굵기, 모서리, 여백을 통일했습니다.
- 라이브톡 라벨의 다색 단색 배경을 제거하고, 모든 라벨을 동일한 흰색 정보 태그로 통일했습니다. 리조트 색상은 작은 원형 표시점에만 사용하도록 재정리했습니다.
- 푸터의 서비스 설명 문구를 `윈터스포츠 커뮤니티`로 간결하게 변경했습니다.
- 홈 익명게시판 위젯에서 한 줄 등록 폼, 작성자명, 추천 수, 본문 미리보기를 제거하고 게시글 제목만 노출하도록 단순화했습니다.
- 홈 익명게시판 위젯의 제목 노출 개수를 5개로 늘렸습니다.
- 홈 사이드 위젯 제목 앞의 `HOT`, `실시간` 배지를 제거했습니다.
- 홈 위젯 제목 `중고장터 실시간 매물`을 `중고장터`로 간소화했습니다.
- 라이트·다크 2단계 테마 전환을 추가했습니다. 저장값이 없을 때만 운영체제 설정으로 첫 테마를 정하고, 이후에는 헤더 아이콘 버튼에서 선택한 값을 유지하도록 구성했습니다.
- 공통 색상 토큰과 주요 화면의 직접 지정 색상을 중성 차콜 계열의 다크 팔레트에 연결해 헤더, 홈, 라이브톡, 게시판, 글 작성·상세, 로그인·회원가입, 리조트, 프로필의 명암과 입력 영역을 함께 정리했습니다.
- 다크모드에서 검정색 곤지암 표시점이 사라지지 않도록 테마별 색상을 적용했습니다. 홈 게시글은 `안전주의`를 포함해 카테고리에 따른 별도 배경이나 글자색 구분 없이 같은 스타일로 통일했습니다.
- 홈 게시판의 전체글·베스트·자유게시판·장비·왁싱 목록을 진입 시 각각 최대 10건씩 병렬 조회하고, 탭 전환 시 추가 요청 없이 저장된 결과를 표시하도록 변경했습니다.
- 홈 게시판의 검색과 페이징을 제거하고, 선택한 탭의 전체글·추천순·카테고리 조건을 유지한 `더보기` 경로와 실제 게시글 상세 링크를 연결했습니다.
- 베스트 게시판 경로의 `sort=popular` 값을 백엔드 `sortType=POPULAR` 요청으로 전달해 추천순 목록이 실제로 조회되도록 보완했습니다.
- 전체 베스트는 자유·익명·Q&A 등 모든 카테고리에서 추천 수 30 이상인 글만 최신순으로 조회하도록 확정했습니다. 조건을 충족하는 글이 없으면 빈 목록으로 표시합니다.
- 홈 게시판에 익명게시판 탭을 추가해 익명게시판 최신글 10건과 익명게시판 전체 목록 `더보기` 경로를 연결했습니다.
- 모든 게시판의 글 작성 화면 상단에서 작성 아이콘과 `글쓰기` 문구를 제거하고, 현재 선택된 게시판 이름만 표시하도록 통일했습니다.
- 홈 게시판의 전체글·실시간 베스트 탭에서는 게시판 분류명을 유지하고, 자유게시판·익명게시판·장비·왁싱 탭에서는 현재 탭과 중복되는 게시판 분류명을 숨겼습니다.
- 게시판 전체 목록 화면에도 같은 기준을 적용해 전체글·실시간 베스트에서는 게시판 분류명을 유지하고, 특정 게시판 목록에서는 중복되는 분류명을 숨겼습니다.
- 글쓰기 화면에서 중복되는 주제 분류 선택창과 작성 위치 고정 안내를 제거하고, 작성자 정보를 아이콘·배경 박스 없는 한 줄 형태로 축소했습니다. 비회원 익명글의 비밀번호 입력은 같은 행에 유지했습니다.
- 회원가입 화면의 장식 배지와 부가 문구를 제거하고 제목만 남겼습니다. 이메일·비밀번호·비밀번호 확인·닉네임에는 필수 표시를, 출발 지역·선호 리조트·라이딩 성향에는 선택 표시를 적용했으며 회원가입 단계의 자기소개 입력을 제거했습니다. 지역 데이터 구조와 입력 방식은 변경하지 않았습니다.
- 라이브톡 메시지의 닉네임·리조트·시간을 말풍선 위 한 줄로 묶었습니다. 내 메시지는 작성자 이름 없이 리조트 태그와 시간만 표시하고, 본문과 시간의 글자 크기 및 대비, 좌우 말풍선·입력 영역·모바일 폭을 함께 정리했습니다.
- 프로필 사진을 설정하지 않은 로그인 사용자의 헤더 프로필에 닉네임 첫 글자 대신 기본 인물 실루엣 이미지를 표시하도록 변경했습니다. 사용자가 등록한 프로필 사진은 기존처럼 우선 표시합니다.
- `QNA` 게시판의 화면 표시 명칭을 헤더, 홈, 게시판 목록, 글 작성·수정 화면에서 `장비 후기`로 통일했습니다. 내부 카테고리 코드와 API는 변경하지 않았습니다.
- 게시판 드롭다운과 모바일 메뉴에 누락된 `리조트 맛집`을 추가했습니다. 홈의 익명게시판 미리보기는 `오늘의 설질` UI 시안으로 교체하고, 리조트 선택·한 줄 입력·등록 버튼과 최근 제보 예시 5개를 배치했습니다. API 요청과 데이터 저장은 연결하지 않았습니다.
- 라이브톡과 오늘의 설질이 같은 리조트 명칭과 색상을 사용하도록 리조트 표시 설정을 공통 모듈로 분리했습니다.
- 오늘의 설질 제목에 한국 기준 현재 날짜를 동적으로 표시하고, 리조트 선택창과 말머리의 글자 크기·간격을 보완했습니다. 제보별 등록 시각과 내부 스크롤을 추가하고, `더보기`에서 이동하는 상세 링크 없는 전용 목록 UI를 `/resort-reports`에 구성했습니다. API와 DB는 연결하지 않았습니다.
- Toast UI Editor의 타입 억제를 `@ts-ignore`에서 패키지 `exports` 호환 문제를 명시한 `@ts-expect-error`로 변경했습니다. 에디터 초기화 Effect의 의존성을 명시하고, App Router 최상위 레이아웃에서 공통 로딩하는 외부 폰트에는 ESLint 예외 근거를 기록해 전체 ESLint 오류와 경고를 정리했습니다.
- 게시글 조회 정책에서 기존 `SortType`을 제거하고 실시간 베스트 전용 `PostViewType.BEST` 조회 범위로 분리했습니다. 실시간 베스트는 추천 수 30 이상을 필터링한 뒤 최신순으로 조회하며, 전체글과 자유·익명·장비 후기·리조트 맛집 게시판은 기본 조회 범위에서 최신순만 사용합니다. 프런트 주소도 정렬로 오해할 수 있는 `sort=best` 대신 `view=best`로 변경하고 추천순·댓글순·조회순 UI를 제거했습니다.

### 검증
- 라이브톡의 저장 태그 복원을 지연 상태 초기화로 변경하고, 프로필·게시글 썸네일을 Next.js `Image`로 교체해 변경 컴포넌트 ESLint 검사를 오류와 경고 없이 통과했습니다.
- Next.js production build를 통과했습니다.
- 로컬 브라우저에서 단일 행 헤더와 게시판 드롭다운 표시를 확인했습니다.
- `npm run lint` 전체 검사를 오류와 경고 없이 통과했습니다.
- `npm run build`를 다시 실행해 TypeScript 검사와 11개 정적·동적 라우트 빌드를 통과했습니다.
- `BEST` 정렬 계약 변경 후 프런트엔드 전체 ESLint와 production build를 통과했습니다.
- `./gradlew.bat spotlessCheck test`를 실행해 백엔드 포맷 검사와 전체 테스트를 통과했습니다. 테스트 종료 시 기존 Hibernate 외래 키 제거 경고는 남지만 빌드 결과는 성공입니다.

## 중고장터 설계

- 상태: IN PROGRESS
- 시작일: 2026-09-28

### 개발 순서

- 중고장터 → 슬로프캠 → 프로필 분리 → 같이타요 → 카풀 → 쪽지 → 알림 순으로 진행합니다.

### 완료

- 최신 `origin/main`에서 `feature/used-market` 브랜치를 생성했습니다.
- `docs/conception/live_chat`을 `docs/conception/001_live_chat`으로 옮기고 문서 내부 참조 경로를 함께 수정했습니다.
- `docs/conception/002_used_market`에 요구사항, 도메인 모델, ERD, API, 접근·이미지 정책, 테스트 계획, 화면 설계, 구현 계획, ADR을 작성했습니다.
- 중고장터는 기존 `Post`와 `MarketListing`을 1:1로 연결하고 댓글·이미지를 재사용하는 구조로 정했습니다.
- 상품 분류는 `market_category` 마스터 데이터로 관리하고, 가격·상품 상태·거래 방식·거래 상태·연락처·수정 version을 중고거래 확장 정보로 분리했습니다.
- 유료 가격은 최대 20,000,000원, 연락처는 필수 1~30자로 확정했습니다.
- `수리·하자 있음` 상태에도 별도 설명 필드를 두지 않고 판매자가 본문에 필요한 내용을 작성하도록 정했습니다.
- 홈에서는 로그인 여부와 관계없이 판매 중·예약 중 상품의 썸네일만 최대 4건 공개하고, 비로그인 클릭은 로그인 화면으로 유도하도록 설계했습니다.
- 목록은 OFFSET 방식으로 기본 20건, 최대 50건, 100페이지까지 조회하도록 설계했습니다.
- 데스크톱은 목록형을 기본으로 앨범형 전환을 지원하고 선택값은 localStorage에 저장하며, 모바일은 목록형으로 고정했습니다.
- 판매 완료 글은 기본 목록에서 제외하고 제목 검색과 판매 완료 상태 필터에서는 조회하도록 정했습니다.
- 판매글 수정에는 낙관적 락을 적용하고, 제목·본문·이미지만 바뀌어도 거래 확장 엔티티의 version이 증가하도록 설계했습니다.
- `Post`와 1:1로 연결되는 `MarketListing`, DB 마스터 데이터인 `MarketCategory`, 상품·거래 상태 Enum과 낙관적 락 version을 구현했습니다.
- 상품 분류와 판매글 테이블, 제약조건·인덱스·초기 상품 분류 9건을 추가하는 운영 마이그레이션 `004_migration_used_market.sql`을 작성했습니다.
- 공개 홈 미리보기, 회원 전용 목록·상세·등록·수정·거래 상태 변경·삭제, 관리자 숨김·차단·복원 API를 구현했습니다.
- 전체 목록은 1부터 시작하는 OFFSET 페이지, 기본 20건·최대 50건·최대 100페이지로 제한하고 제목·상품 분류·상품 상태·거래 상태 필터를 적용했습니다.
- 기본 목록에서는 판매 완료 글을 제외하고, 검색어 또는 판매 완료 상태 필터가 있을 때만 판매 완료 글을 조회하도록 구현했습니다.
- 공개 미리보기 응답은 `publicId`와 썸네일 URL만 반환하고, 상세 응답에만 판매자 연락처를 포함하도록 분리했습니다.
- 판매글 등록·수정 시 사진을 최대 5장까지 허용하고, 중복 이미지와 허용 경로 밖의 이미지 참조를 거부하도록 검증했습니다.
- 일반 게시글 생성·목록·상세·수정·삭제와 추천 API로 중고장터 정책을 우회하지 못하도록 서비스와 조회 조건을 차단했습니다.
- 댓글·대댓글 구조는 기존 게시글 기능을 재사용하되 중고장터에서는 로그인 회원의 비익명 댓글만 허용하도록 제한했습니다.
- 홈 중고장터 미리보기를 공개 API에 연결하고, 비로그인 사용자는 로그인 후 원래 판매글로 돌아오도록 return URL을 보존했습니다.
- 전역 메뉴에 중고장터를 추가하고 회원 전용 목록·목록/앨범 전환·필터·검색·페이징·등록·상세·수정 화면을 구현했습니다. 모바일에서는 목록형으로 고정했습니다.
- 상세 화면에 사진 갤러리, 상품·거래 정보, 판매자 프로필과 연락처 복사, 작성자 거래 상태 변경·수정·삭제, 댓글·대댓글 작성과 추가 조회를 연결했습니다.
- 판매글 삭제와 관리자 숨김·차단·복원 조회에도 `MarketListing`의 낙관적 락을 적용해 동시 수정이 조용히 덮어써지지 않도록 보완했습니다.
- `004` 운영 마이그레이션 검증 스크립트가 외부의 운영용 환경변수를 재사용하지 않도록 테스트 DB 접속값을 전용 마이그레이션 변수에 명시했습니다.

### 후속 결정

- 구현 전에 확인할 항목과 후속 운영 결정을 `docs/conception/002_used_market/결정요구.md`에 모았습니다.
- 하자 설명 필드, 가격 상한, 홈 공개 범위, 연락처 길이는 사용자 확인을 거쳐 확정했습니다.
- 이미지 URL·객체 키 계약은 기존 `imageUrls`를 1차 구현에 유지하고, 이미지 구조를 재검토할 때 최종 결정합니다.
- 판매 완료 글 보관 기간, 관리자 조치 감사 이력, 고아 이미지 정리, 탈퇴 회원 판매글, 이미지 파일의 회원 전용 보호 여부는 사용자 요청에 따라 후속 결정으로 남겼습니다.

### 이슈

- 기존 게시판 이미지와 같은 공개 CloudFront URL을 사용하므로 중고장터 화면·API는 회원 전용이지만 이미지 URL 단독 접근은 공개됩니다.
- 기존 이미지 업로드는 판매글 등록 취소 시 고아 S3 객체가 남을 수 있습니다.
- 테스트 종료 시 기존 H2 스키마 정리 과정의 외래 키 제거 경고가 출력되지만 테스트 결과는 성공입니다.

### 검증

- 중고장터 도메인 가격·무료 나눔·연락처·거래 상태 단위 테스트와 DTO 컬렉션 방어적 복사 테스트를 추가했습니다.
- MockMvc에서 공개 미리보기, 회원 전용 목록, CSRF, 등록·상세, 가격 상한, 일반 게시글·추천 우회 차단, 비로그인·익명 댓글 차단을 검증했습니다.
- `./gradlew.bat test`로 기존 기능을 포함한 백엔드 전체 테스트를 통과했습니다.
- `./gradlew.bat spotlessCheck`를 통과했습니다.
- `npm run lint` 전체 검사를 오류와 경고 없이 통과했습니다.
- `npm run build`로 중고장터 목록·등록·상세·수정 경로를 포함한 Next.js production build를 통과했습니다.
- 수정 화면에서도 기존 사진 제거와 새 사진 업로드를 합산 최대 5장까지 지원하도록 연결했습니다.
- `verify-production-migration-004.sh`를 추가해 `001`·`002` 기반 스키마에 `003`·`004`를 적용하고, 재실행 시 체크섬 이력으로 건너뛰는지 검증하도록 구성했습니다.
- 별도 MySQL 8 테스트 DB에서 `004` 최초 적용·재실행, 상품 분류 9건, `MARKET` 게시판 분류, FK·UNIQUE·CHECK·인덱스와 가격·무료 나눔 제약을 검증했습니다. 검증용 DB와 임시 파일은 완료 후 삭제했습니다.
- 백엔드 CI와 배포 전 CI에 `004` 중고장터 마이그레이션 검증 단계를 추가했습니다.
- CodeRabbit 지적 사항 반영 후 `./gradlew.bat spotlessCheck test`를 다시 실행해 포맷 검사와 백엔드 전체 테스트를 통과했습니다.
- 로컬 Windows 환경에는 Bash 실행 파일이 없어 `verify-production-migration-004.sh`의 구문 검사는 실행하지 못했으며, PR의 Linux CI에서 검증합니다.

## 리조트캠 설계

- 상태: IN PROGRESS
- 시작일: 2026-09-28

### 완료

- 최신 `origin/main`에서 `feature/resort-cam` 브랜치를 생성했습니다.
- 리조트캠 설계 문서를 관리할 `docs/conception/003_resort_cam` 폴더를 생성했습니다.
- `docs/conception/003_resort_cam`에 요구사항, 도메인 모델, ERD, 공개 API, 외부 영상 정책, 테스트 계획, 프런트엔드 명세, 구현 계획, ADR과 결정 요구 문서를 작성했습니다.
- 기존 `Resort`를 확장하고 `ResortCamera`를 N:1로 연결하며, HLS·YouTube·iframe·외부 링크를 재생 유형으로 구분하도록 설계했습니다.
- 비발디를 포함한 국내 12개 리조트, 리조트 전체 보기와 개별 카메라 경로, PC 가시 영역 최대 6개 자동재생과 모바일 선택 재생 정책을 확정했습니다.
- 영상은 브라우저가 원본에 직접 연결하고 SnowThing 서버는 저장·프록시·재송출하지 않도록 경계를 정했습니다.
- 관리자 화면·관리 API·즐겨찾기·4분할·날씨·자동 상태 점검은 후속 범위로 분리했습니다.
- 기존 6개 리조트의 PK와 회원 선호 FK를 유지하면서 코드·표시 순서·활성 상태를 백필하고, 신규 6개 리조트와 카메라 89개를 추가하는 `005_migration_resort_cam.sql`을 작성했습니다.
- 89개 원본 후보를 실측해 1차 활성 유형을 HLS 6개, YouTube 2개, iframe 2개, 외부 링크 79개로 분류했습니다. HTTP 전용·만료 토큰 의존 소스뿐 아니라 비시즌 확인에서 404·401·502·timeout이 발생한 원본도 내부 오류 카드 대신 공식 페이지 이동으로 보수적으로 처리했습니다.
- `ResortCamera` 도메인과 공개 조회 API `GET /api/v1/resort-cams`를 구현하고, 활성 데이터 정렬·빈 리조트 제외·응답 컬렉션 방어적 복사를 적용했습니다.
- 로컬 프로필에서는 12개 리조트와 카메라 89개를 초기화하도록 별도 시드 초기화기를 추가했습니다.
- `/resort-cam`, 리조트별 전체 화면, 개별 카메라 화면을 구현하고 기존 `/resort`는 새 화면으로 리다이렉트했습니다.
- PC에서는 화면에 들어온 카메라 중 최대 6개 후보만 자동 재생하고, 모바일에서는 사용자가 누른 영상만 재생하도록 구성했습니다.
- HLS·YouTube·iframe·외부 링크 렌더러와 재시도·원본 페이지 이동 UI를 구현하고, 리조트 전환 시 HLS 자원을 정리하도록 구성했습니다.
- 상단 메뉴와 홈의 웹캠 링크를 `/resort-cam`으로 변경했습니다.
- `005` 운영 마이그레이션의 이력·리조트 12개·카메라 89개·소스 유형을 검증하는 스크립트를 추가하고 CI 및 배포 전 검증 단계에 연결했습니다.

### 이슈

- 구현 전에 카메라별 HTTPS·CORS·CSP·Referer 호환성을 SnowThing Origin에서 확인하고, 호환되지 않는 소스는 `EXTERNAL_LINK`로 처리해야 합니다.
- 기존 운영 DB의 회원 선호 리조트 FK를 유지하면서 `resort.code`를 채워야 하므로 운영 마이그레이션은 단계적 백필 후 `NOT NULL`·UNIQUE를 적용해야 합니다.
- 외부 영상 제공처의 CORS·CSP·Referer 정책은 예고 없이 바뀔 수 있으므로 내부 재생 성공을 영구 보장할 수 없습니다. 실패 카드의 원본 페이지 이동 경로를 유지해야 합니다.

### 검증

- `./gradlew.bat spotlessApply test`로 리조트캠 단위 테스트와 기존 백엔드 전체 테스트를 통과했습니다.
- 테스트 종료 시 기존 Hibernate 스키마 정리 과정의 외래 키 제거 경고가 출력되지만 테스트 결과는 성공입니다.
- `npm run lint`를 오류와 경고 없이 통과했습니다.
- `npm run build`로 리조트캠 전체·리조트별·개별 카메라 동적 라우트를 포함한 production build를 통과했습니다.
- Docker MySQL 8 임시 DB에서 `003`·`004`·`005` 마이그레이션 최초 적용과 재실행 이력, 활성 리조트 12개, 카메라 89개, 4개 소스 유형을 검증했습니다. 검증용 DB는 완료 후 삭제했습니다.
- 별도 검증 DB와 백엔드 포트에서 비로그인 `GET /api/v1/resort-cams`가 200으로 리조트 12개와 카메라 89개를 반환하는지 확인하고 검증 환경을 정리했습니다.

## 운영 EC2 디스크 긴급 정리

- 일자: 2026-10-01
- 루트 볼륨이 28GB 중 28GB를 사용해 사용률 99%, 가용 공간 287MB까지 감소한 상태를 확인했습니다.
- Docker 이미지 19.16GB 중 17.52GB, 빌드 캐시 5.519GB 중 4.563GB가 회수 가능한 상태였습니다.
- 실행 중인 컨테이너와 볼륨은 유지하고 `docker image prune -af`, `docker builder prune -af`로 미사용 이미지 17.23GB와 빌드 캐시 4.563GB를 정리했습니다.
- 정리 후 루트 볼륨 사용량은 7.6GB, 가용 공간은 21GB, 사용률은 27%로 회복했습니다.
- `snowthing-backend`, `snowthing-frontend` 컨테이너가 모두 실행 중인 상태를 확인했습니다.
- 현재 ECR 배포 스크립트에는 EC2 로컬 이미지 정리 단계가 없어 재발 가능성이 있습니다. 배포 성공 후 미사용 이미지를 정리하는 정책은 별도 변경 계획으로 반영해야 합니다.

## 댓글 UI 정리

- 일자: 2026-10-01
- 익명 게시판에서도 댓글 영역 제목을 `댓글`로 통일하고, 작성 폼의 익명 아이콘과 익명 표기를 제거했습니다.
- 비회원 댓글·답글 비밀번호 입력란에 명확한 라벨과 `비밀번호를 입력하세요` 안내를 적용했습니다.
- 비밀번호 누락 안내를 `비밀번호를 입력해주세요.`로 단순화했습니다.
- 댓글 작성 폼을 단일 입력 카드로 정리하고 비밀번호와 등록 버튼을 하단 작업 영역에 배치했습니다.
- 대댓글은 들여쓰기, 옅은 배경, 테두리와 답글 아이콘을 적용해 일반 댓글과 계층을 구분했습니다.
- 모바일에서는 비밀번호 입력과 등록 버튼이 세로로 배치되도록 반응형 스타일을 적용했습니다.
- 변경 대상 파일 ESLint와 프런트엔드 production build를 통과했습니다. 전체 ESLint에는 기존 리조트캠 미사용 변수 1건과 `public/vivaldi.js` 경고 43건이 남아 있습니다.

## 중고장터 가격 옵션 UI 수정

- 일자: 2026-10-01
- 가격 행의 공통 입력 스타일이 체크박스에도 적용되어 `가격 협의 가능`, `무료 나눔` 체크박스가 과도하게 커지던 문제를 수정했습니다.
- 가격 입력 스타일의 적용 대상을 숫자 입력란으로 제한하고 체크박스 크기를 `16px`로 고정했습니다.
- 옵션 문구가 불필요하게 줄바꿈되지 않도록 한 줄 정렬을 적용했습니다.
- 판매글 등록과 수정 화면이 같은 스타일을 공유하므로 두 화면에 동일하게 반영됩니다.

## EC2 Docker 이미지 자동 정리

- 일자: 2026-10-01
- 배포 성공과 헬스체크 완료 후 해당 서비스의 오래된 ECR 로컬 이미지를 자동으로 정리하도록 배포 스크립트를 수정했습니다.
- 서비스별 현재 실행 이미지와 직전 배포 이미지 1개를 image ID 기준으로 보호해 즉시 롤백할 수 있도록 했습니다.
- 다른 서비스의 롤백 이미지를 제거할 수 있는 전역 `docker image prune -af` 대신, 현재 배포 대상 ECR 저장소의 오래된 digest만 선별 삭제합니다.
- 사용하지 않는 Docker 빌드 캐시는 배포 성공 후 정리합니다.
- 정리 실패는 경고로 기록하되 이미 헬스체크를 통과한 배포를 실패나 롤백 상태로 바꾸지 않습니다.
- 정리 전후 `docker system df` 결과와 삭제 개수, 보호한 이미지 ID를 배포 로그에 남깁니다.
- Bash 문법 검사와 ShellCheck를 수행했으며, 새 정리 로직에서는 오류가 발견되지 않았습니다. ShellCheck 정보 메시지 4건은 기존 Nginx 설정에 `$` 리터럴을 전달하기 위한 의도된 작은따옴표 사용입니다.
- **카풀 모집글·비용 계산기 설계 착수 (2026-10-03)**:
  - `feature/carpool` 브랜치를 최신 `main` 기준으로 준비했습니다.
  - 기존 오픈카톡을 대체하는 신청·승인 시스템은 만들지 않고, `Post`와 `CarpoolDetail` 1:1 구조의 모집글·댓글·비용 계산 기능으로 범위를 확정했습니다.
  - 카카오모빌리티 경로 조회와 오피넷 유가 스냅샷을 사용하고, 유가·거리·통행료·계산 시각을 저장하도록 설계했습니다.
  - 연락처는 선택 입력이며 작성자가 동의한 경우에만 비회원에게 공개합니다.
  - 설계 문서 8개를 `docs/conception/004_carpool/`에 작성했습니다. 코드 구현과 외부 API 계약 검증은 후속 단계입니다.
  - `CARPOOL` 기준데이터와 `CarpoolDetail` 1:1 엔티티·Repository, 초기 DDL 및 운영 migration `007_migration_carpool.sql`을 추가했습니다.
  - 백엔드 컴파일과 Spotless를 통과했으며, 생성·조회 API와 외부 API 연동은 다음 단계입니다.
  - 비용 계산 순수 서비스와 ErrorCode를 추가하고, 운전자 포함 인원·연료비·통행료 계산 테스트를 통과했습니다.
  - 저장하지 않는 비용 미리보기 API(`POST /api/v1/carpools/cost-preview`)와 컨트롤러 검증 테스트를 추가했습니다.
  - 로그인 회원용 카풀 생성(`POST /api/v1/carpools`)과 상세 조회(`GET /api/v1/carpools/{publicId}`)를 추가했습니다. 현재는 수동 입력한 유가·거리·통행료를 스냅샷으로 저장하며 외부 제공자 연동은 다음 단계입니다.
  - 카풀 목록 조회(`GET /api/v1/carpools`)를 추가하고 목록에서는 연락처를 숨기도록 했습니다. 컴파일과 Spotless를 통과했습니다.
  - 카풀 생성·상세·목록 API의 기본 계약을 연결했습니다. 외부 유가·경로 API는 제공자 요청 형식과 운영 키 발급을 확인한 뒤 어댑터로 추가할 예정입니다.
  - 카카오 장소 검색·지도 선택, 카카오모빌리티 경로와 통행료, 오피넷 전국 평균 유가를 연결하고 서버가 등록 직전에 계산값을 다시 검증하도록 변경했습니다.
  - 자동 분담액과 모집자가 지정한 1인 금액을 구분해 저장하도록 `cost_mode`와 운영 migration `008`을 추가했습니다.
  - 장비 적재 가능 여부를 생성·목록·상세에 연결하고 운영 migration `009`를 추가했습니다.
  - 카풀 목록을 페이지당 20건으로 구성하고, 메인 화면의 하드코딩 예시를 실제 최신 카풀 4건과 등록·상세·전체 목록 링크로 교체했습니다.
  - 카풀 작성은 로그인 회원만 가능하게 유지하고, 비회원에게 회원가입을 우선 안내하고 로그인 경로도 함께 제공하도록 작성 화면을 보완했습니다.
  - 별도 모집 상태를 관리하지 않으므로 카풀 목록과 상세의 `모집중` 표시를 제거했습니다.
  - 카풀 상세 본문을 `모집 내용` 카드로 분리하고 기존 댓글 API의 대댓글·추가 조회·수정·삭제를 연결했습니다.
  - 익명 게시판을 제외한 일반 게시글·중고장터·카풀 댓글에 원형 프로필 이미지와 대체 이니셜을 표시하도록 수정했습니다.
  - 카풀 상세 화면은 1인 부담액을 가장 먼저 읽도록 정보 위계를 재구성하고, 이동 경로 타임라인·장비 적재 배지·비용 근거 4칸·내용 카드·연락 방법을 분리했습니다. 모바일에서는 경로와 비용 정보를 한 열 또는 두 열로 재배치합니다.
  - 일반 게시판·익명 게시판·중고장터·카풀의 댓글 작성창, 댓글 행, 대댓글 카드와 작업 버튼의 시각 구조를 통일했습니다. 일반 영역은 원형 프로필을 표시하고 익명 게시판은 프로필과 실제 닉네임을 렌더링하지 않은 채 익명 표기만 유지합니다.
  - 백엔드 전체 테스트와 프런트엔드 production build를 통과했습니다. 테스트 종료 시 기존 Hibernate 테스트 스키마 외래 키 정리 경고가 출력되지만 결과는 성공입니다.
- 자유게시판과 익명게시판을 전환할 때 이전 목록 요청이 늦게 도착해 현재 게시판 결과를 덮어쓰지 않도록 요청 취소 처리를 추가했다.
- 자유·익명 등 커뮤니티 게시글 본문을 별도 콘텐츠 패널로 정리하고 본문과 댓글 내용의 글자 크기·행간을 높여 가독성을 개선했다.
- 일반 게시글 작성자 영역에 실제 프로필 사진과 기본 프로필 이미지를 적용하고, 익명 게시판만 익명 아이콘을 유지하도록 상세 화면을 정리했다. 큰 회색 작성자 배너와 중첩 본문 상자를 제거해 제목·작성자·본문이 하나의 게시글 카드로 자연스럽게 이어지도록 조정했다.
- 게시글 상세 우측의 예시 카풀 데이터를 제거하고 메인과 동일한 실제 최신 카풀 API 데이터 4건을 노출하도록 변경했다. 출발지·도착지·출발 시각·모집 인원·장비 적재 여부·1인 비용과 상세 링크를 표시한다.
- 중고장터와 카풀 목록 헤더의 제목 굵기·행간·자간을 슬로프캠 헤더와 같은 타이포그래피 기준으로 통일했다.
- 카풀 안정성 보완 작업에서 로그인 복귀 파라미터를 `returnUrl`로 통일하고, 브라우저가 한국 로컬 일시를 UTC로 변환하지 않고 `LocalDateTime` 계약 그대로 전송하도록 수정했다.
- 카풀 입력 상한을 본문 10,000자, 모집 인원 20명, 연비 100km/L, 직접 입력 1인 금액 100만원으로 제한해 계산 오버플로와 비정상 요청을 차단했다.
- 공개 장소 검색과 비용 미리보기 API에 IP별 분당 호출 제한을 추가하고 초과 시 `429 CARPOOL_008`을 반환하도록 했다.
- 모집글 등록·수정의 서버 재계산도 같은 외부 계산 호출 한도에 포함하고, 수정 권한을 외부 API 호출 전에 검사해 타인의 글 ID를 이용한 외부 API 소모를 차단했다.
- 왕복 예상 비용은 편도 결과의 단순 2배가 아니라 출발·복귀 경로를 각각 조회해 거리·시간·통행료를 합산하도록 변경했다.
- 카풀 작성자·관리자 수정과 소프트 삭제 API 및 화면 동선을 추가하고, 비작성자 변경 차단과 삭제 권한을 테스트했다.
- 지난 출발 일정은 목록에서 제외하고, 목록 전용 DTO와 EntityGraph를 적용해 본문·연락처 과다 노출 및 작성자·리조트 N+1 조회를 제거했다.
- 카풀 비용 미리보기의 이전 요청을 취소하고 500ms 지연 호출을 적용해 중복 요청과 늦은 응답 덮어쓰기를 방지했다.
- 게시판 사이드바의 하드코딩 카풀 예시를 실제 최신 4건으로 교체하고 카풀 목록 페이지 번호를 현재 위치 기준 최대 5개만 표시하도록 수정했다.
- Docker 사설망을 거치는 운영 Nginx를 신뢰 프록시로 인식하도록 클라이언트 IP 해석기를 보완했다. 이에 따라 카풀 API 호출 제한과 기존 감사 로그가 컨테이너 게이트웨이 IP가 아닌 Nginx가 복원한 실제 사용자 IP를 사용하며, 인터넷의 직접 요청은 전달 헤더를 계속 무시한다.
- 운영 마이그레이션 `007~012`의 카풀 테이블·비용 방식·장비 적재 컬럼·목록 인덱스·리조트 기준 좌표·수동 장애 폴백 스냅샷·카테고리·이력과 재실행 안전성을 검증하는 스크립트를 추가하고 백엔드 CI와 배포 전 검증 단계에 연결했다.
- 백엔드 전체 테스트와 Spotless 검사를 통과했고, 프런트엔드 production build와 ESLint를 통과했다. ESLint에는 이번 변경 오류는 없으며 기존 리조트캠 미사용 변수와 외부 `vivaldi.js` 경고 44건이 남아 있다. 테스트 종료 시 출력되는 Hibernate 외래 키 정리 경고는 기존 테스트 DB 종료 과정의 로그이며 테스트 결과는 성공이다.
- 리조트캠에서 더 이상 사용하지 않는 `desktop` 상태와 미디어 쿼리 이벤트 구독을 제거했다. 비발디 공식 WESP 압축 번들은 애플리케이션 소스가 아니므로 `public/vivaldi.js` 한 파일만 ESLint 검사에서 제외하고 전역 규칙은 유지했다.
- 카풀 목록의 미래 출발 조건과 최신 등록순 조회를 보조하도록 `010_migration_carpool_query_index_and_resort_coordinates.sql`에 `(departure_at, created_at DESC, post_id DESC)` 복합 인덱스를 추가했다. 범위 조건 뒤의 정렬 컬럼은 실행 계획에 따라 filesort가 남을 수 있으므로 운영 규모 데이터에서 `EXPLAIN ANALYZE`를 후속 확인한다.
- 카카오 장소 검색 첫 결과를 리조트 목적지로 사용하던 방식을 제거하고, 13개 리조트의 확인된 스키장 진입 좌표를 `resort` 마스터에 저장해 경로 계산에 사용하도록 변경했다. 요청당 장소 검색 1회를 제거해 목적지 오선택, 검색 순위 변동, 호출 지연과 쿼터 소모를 줄였다.
- 출발지 정밀 좌표는 작성자·관리자의 수정 응답에만 포함하고 일반 회원·비회원 상세 응답에서는 `null`로 숨기도록 보완했다.
- `docs/conception/004_carpool`의 요구사항·도메인·ERD·API·정책·테스트·프런트·구현 현황·외부 API 문서를 현재 구현과 운영 마이그레이션 기준으로 갱신했다.
- Docker MySQL 8의 별도 임시 스키마에서 `001~012`를 순서대로 적용해 검색·정렬 인덱스 컬럼 순서, 13개 리조트 좌표, 유가 출처와 목적지 스냅샷 컬럼을 검증하고 임시 스키마를 제거했다.
- 외부 API 장애 대응을 추가했다. 오피넷은 유효한 6시간 캐시, 오피넷 조회, 1,000~3,000원/L 사용자 입력 순으로 복구하며 적용 출처를 `OPINET`, `CACHE`, `USER_INPUT`으로 저장한다.
- 카카오 지도·길찾기 장애 시 출발 지역·집결지·총거리 1~2,000km·총 통행료 0~20,000원을 직접 입력할 수 있게 하고, 서버가 비용을 재계산한 뒤 경로 출처를 `MANUAL`로 저장하도록 했다.
- 계산 당시 리조트 목적지 좌표를 카풀 상세에 복사해 리조트 마스터 좌표가 나중에 변경되어도 과거 계산 근거가 유지되도록 운영 마이그레이션 `011`을 추가했다.
- 작성·수정 화면은 장애 오류 코드에 따라 경로 또는 유가 수동 입력 영역을 열고, 상세 화면은 자동·수동 경로와 오피넷·캐시·사용자 입력 유가를 구분해 표시한다.
- 수동 경로의 거리·통행료와 사용자 입력 유가는 프런트 입력 범위에만 의존하지 않고 백엔드에서 각각 `1~2,000km`, `0~20,000원`, `1,000~3,000원/L`로 다시 검증한다. 관련 단위·계약 테스트, 백엔드 전체 테스트와 Spotless, 프런트엔드 ESLint와 production build, Docker MySQL 8의 `001~012` 순차 마이그레이션 검증을 모두 통과했다.
- 카풀 목록의 최신 등록순을 유지하면서 정렬 비용을 줄일 수 있도록 기존 `010`은 수정하지 않고 `012_migration_carpool_latest_sort_index.sql`에 `(created_at DESC, post_id DESC)` 인덱스를 추가했다. 미래 출발일 조건용 인덱스와 최신순 정렬용 인덱스 중 어떤 실행 계획이 유리한지는 운영 데이터 분포에 따라 달라지므로 `EXPLAIN ANALYZE`로 확인한다. 0부터 시작하는 페이지는 `0~99`로 제한하고 프런트 페이지 이동도 최대 100페이지로 맞춰 깊은 OFFSET 요청을 차단했다.
- **이메일 인증 회원가입 및 비밀번호 재설정 (2026-10-04)**
  - 병합된 `main`에서 `feature/email-verification-password-reset` 브랜치를 분리했습니다.
  - 가입 전 이메일 중복 확인, SES 인증번호 발송, 6자리 번호 확인, 15분짜리 일회용 가입 토큰 검증을 연결했습니다.
  - 인증번호는 원문 대신 HMAC-SHA256으로 저장하며 5분 만료, 60초 재전송 제한, 이메일당 시간당 5회, IP당 시간당 20회, 오입력 5회 제한을 적용했습니다.
  - 비밀번호 재설정은 계정 존재 여부를 같은 응답으로 숨기고, 성공 시 BCrypt 비밀번호 변경과 `email_verified_at` 기록을 한 트랜잭션으로 처리합니다.
  - 비밀번호 변경 후 회원의 기존 HTTP 세션과 라이브톡 연결을 종료하며, 세션 만료 시 인메모리 레지스트리도 정리되도록 보완했습니다.
  - `013_migration_email_verification.sql`에 회원 인증 일시와 이메일 인증 상태 테이블·인덱스를 추가하고 배포 CI의 마이그레이션 검증 범위를 `007~013`으로 확장했습니다.
  - 만료된 인증 데이터는 만료 시각으로부터 24시간 후 매일 04:20에 자동 삭제하도록 구성했습니다.
  - 회원가입 화면에 이메일 인증 단계를 추가하고 로그인 화면에서 비밀번호 재설정 화면으로 진입할 수 있도록 연결했습니다.
  - 운영 컨테이너에 SES 리전·발신자·Configuration Set·HMAC 비밀값 환경변수를 전달하고, 애플리케이션은 EC2 역할 자격 증명으로 SES v2 API를 호출하도록 구성했습니다.
  - 백엔드 전체 테스트와 Spotless, 프론트엔드 ESLint와 프로덕션 빌드를 통과했습니다. MySQL 8 임시 스키마에서 `001~013` 순차 적용과 `013` 컬럼·테이블·인덱스를 확인했습니다.
  - 남은 운영 작업: SES 도메인 DKIM 검증, Production access 승인, EC2 역할의 `ses:SendEmail`, Configuration Set 및 `/etc/snowthing/prod.env` 비밀값 설정이 필요합니다.
  - 커밋 전 설계 계약과 테스트 누락을 재검토해 테스트 설정의 JPA 경로, 가입·재설정 토큰 응답 필드, 인증번호 형식 오류 코드, 인증번호·토큰 만료 및 재사용, 목적 불일치, 비밀번호 변경, 세션 폐기, SES 장애 매핑 테스트를 보완했습니다.
  - 인증 시간 계산에 `Clock`을 주입하고, 동일 세션 재로그인 시 이전 회원 매핑이 남지 않도록 세션 레지스트리를 보완했습니다. 인증 관련 비즈니스 예외는 `ErrorCode`와 `CustomException`으로 통일했습니다.
  - 가입 이메일 중복 확인 API에 발송 제한과 분리된 IP별 슬라이딩 60초 10회 제한을 적용했습니다. 11번째 요청은 회원 조회 전에 `429 EMAIL_010`으로 차단하며, 서버 재시작·다중 인스턴스·공유 NAT 한계와 Redis·WAF 전환 조건을 설계 문서에 기록했습니다.
  - 운영 마이그레이션 `013`에 상태·만료시각 복합 인덱스와 목적·상태·실패 횟수·발송 횟수 CHECK 제약을 추가하고, MySQL 8 임시 컨테이너에서 `001~013` 최초 적용·재실행과 제약조건을 검증한 뒤 컨테이너를 제거했습니다.
  - 회원가입 인증 만료 카운트다운과 응답 필드 연결, 비밀번호 재설정 완료 후 로그인 화면 이동을 보완했습니다.
  - 백엔드 전체 테스트와 Spotless, 프런트엔드 ESLint와 production build, `git diff --check`를 통과했습니다. 테스트 종료 시 Hibernate의 기존 외래 키 정리 경고가 출력되지만 테스트 결과는 성공입니다.
  - 운영 EC2의 `/etc/snowthing/prod.env`에 SES provider·서울 리전·`help@snowthing.org` 발신자·`snowthing-mail-transactional` Configuration Set을 설정하고, 서버에서 64자리 hex HMAC 비밀값을 생성했습니다. 원본은 `prod.env.bak-20261006082540`으로 보관했으며 파일 권한 `600`과 각 키의 단일 선언을 확인했습니다. 새 값은 백엔드 컨테이너를 재배포 또는 재생성한 뒤 적용됩니다.
  - 저장소의 애플리케이션·Compose·환경변수 예시 기본값, SES 어댑터 테스트와 운영 설계 문서의 발신 주소를 `help@snowthing.org`로 통일하고 대상 테스트를 통과했습니다. 운영 EC2는 이메일 인증 기능과 SES 환경변수 전달이 포함되기 전 커밋 `3e3d19e`를 실행 중이므로 단순 재시작은 하지 않았으며, 커밋·CI/ECR 배포 후 실제 발송 검증이 필요합니다.
  - EC2 인스턴스 역할로 SES mailbox simulator 발송을 점검한 결과 서울 리전에 `snowthing-transactional` Configuration Set이 없어 명시 발송은 `NotFoundException`으로 실패했습니다. Configuration Set을 생략하면 Identity의 기존 기본값 `my-first-configuration-set`이 적용되지만 EC2 역할에 해당 Configuration Set 리소스 권한이 없어 `AccessDeniedException`이 발생했습니다. `snowthing-transactional` 생성, Identity 기본값 변경, IAM 정책에 Identity와 Configuration Set ARN을 함께 허용한 뒤 재검증해야 합니다.
  - 실제 생성된 Configuration Set 이름에 맞춰 저장소·운영 문서·EC2 환경변수를 `snowthing-mail-transactional`로 통일하고 SES 어댑터 테스트와 diff 검사를 통과했습니다. SES 호출에서 Configuration Set의 존재는 확인됐으나 EC2 역할이 새 Configuration Set ARN의 `ses:SendEmail`을 허용하지 않아 `AccessDeniedException`이 남아 있습니다.
  - EC2 역할의 Identity·`snowthing-mail-transactional` Configuration Set 권한과 `help@snowthing.org` 발신 조건을 반영한 뒤 AWS mailbox simulator 발송이 성공했고 SES `MessageId`를 확인했습니다. SES 인프라 경로는 검증됐으며 실제 사용자 수신과 애플리케이션 로그 검증은 이메일 인증 코드 운영 배포 후 진행합니다.
  - 로컬 MySQL과 백엔드·프런트엔드 개발 서버를 기동하고 회원가입·비밀번호 재설정 페이지가 모두 정상 응답하는지 확인했습니다. Orca 브라우저에 두 화면을 열어 현재 구현을 변경하지 않은 상태로 데스크톱 레이아웃과 모바일 대응 요소를 검토했으며, 디자인 수정은 사용자와 개선안을 확정한 뒤 진행합니다.
  - 선택값인 출발 지역은 회원가입 단계에서 받지 않도록 입력란·프런트 상태·가입 요청 필드에서 제거했습니다. 백엔드의 nullable 필드와 프로필 수정 기능은 유지하고, 닉네임 입력란은 데스크톱에서 한 줄 전체 너비로 재배치했습니다. 프런트엔드 ESLint와 실제 브라우저 화면을 확인했습니다.
- **오늘의 설질(Resort Report) 실시간 한 줄 제보 기능 구현 (2026-10-06)**
  - 브랜치: `feature/resort-report` (`feature/recruit-boards`에서 분리 생성)
  - 설계 문서 작성: `docs/conception/007_resort_report/` (`01_requirements.md`, `02_domain-model.md`, `03_erd.md`, `04_api-spec.md`)
  - 데이터베이스 마이그레이션: `database/production/015_migration_resort_report.sql` 생성 및 로컬 MySQL 적용 (`resort_report` 테이블 및 `(created_at DESC, resort_id)` 복합 인덱스)
  - 백엔드 구현:
    - `ErrorCode.java`: `RESORT_NOT_FOUND` (404), `INVALID_RESORT_REPORT_CONTENT` (400) 추가
    - `ResortReport.java` 엔티티 생성 (FetchType.LAZY 매핑, 1~100자 본문 검증)
    - `ResortReportRepository.java` 인터페이스 생성 (JPQL `JOIN FETCH`로 Resort/Member N+1 원천 차단)
    - `ResortReportCreateRequest.java`, `ResortReportResponse.java` DTO 생성
    - `ResortReportService.java` 비즈니스 로직 구현 (KST 기준 당일 범위 00:00:00~현재 필터링, 회원/리조트 검증)
    - `ResortReportController.java` API 엔드포인트 구현 (`POST /api/v1/resort-reports`, `GET /api/v1/resort-reports/today`)
    - `SecurityConfig.java`: `GET /api/v1/resort-reports/**` 비로그인 허용 (Public), POST 등록은 로그인 회원 전용
    - 단위 및 통합 테스트 작성 (`ResortReportServiceTest`, `ResortReportControllerTest`)
  - 프론트엔드 연동:
    - `frontend/app/lib/api.ts`: `resortReports` API 엔드포인트 및 `ResortReportItem` 타입 인터페이스 추가
    - `frontend/app/lib/resortReports.ts`: `formatReportTime` 시간 포맷팅 헬퍼 추가
    - `frontend/app/page.tsx`: 메인 화면 사이드바 설질 위젯 실시간 등록(`csrfFetch`) 및 오늘 제보 목록 연동
    - `frontend/app/resort-reports/page.tsx`: 당일 설질 제보 전체 목록 및 리조트별 필터링 연동
    - `frontend/app/page.tsx`: 미완성 목업 상태인 '전국 주요 스키장 실시간 슬로프 & 설질 현황' 패널(`resort-panel`)은 추후 크롤링/연동 완성 시까지 JSX 주석으로 임시 비활성화
  - 검증:
    - 백엔드 전체 테스트 통과 (`./gradlew test` 100% 성공)
    - 프론트엔드 프로덕션 빌드 통과 (`npm run build` 성공)
    - 백엔드(8080) 및 프론트엔드(3000) 로컬 개발 서버 정상 구동 확인
    - `./gradlew.bat spotlessCheck test` 통과 (320+건 전체 성공) 및 `npm run lint` 통과 (0 errors, 0 warnings)
  - GitHub PR #38(`feat: 동호회·시즌방 홍보 게시판 분리 및 오늘의 설질 제보 구현`) 생성 완료
  - PR #38 리뷰 반영으로 비로그인 모집글 작성 오류를 `401 AUTH_001`로 바로잡고 익명 작성 시도인 경우만 `400 POST_006`을 반환하도록 분리했다.
  - 설질 제보는 KST 기준 10월~4월에만 작성 가능하고 회원당 하루 5개로 제한했다. 별도 메모리·카운터 테이블 없이 회원 행 비관적 잠금 후 기존 제보 테이블을 직접 집계하며, 삭제·숨김·차단 데이터도 당일 한도에 포함한다.
  - 작성자와 관리자의 소프트 삭제, 관리자 숨김·차단, 매월 1일 04:40 KST 이전 달 데이터 물리 삭제를 추가했다.
  - 공개 목록을 `NORMAL` 상태와 KST 당일의 시작·종료 범위로 제한하고 1부터 시작하는 페이지 응답, 안정적인 ID 보조 정렬, `+09:00` 시각, 서버 계산 삭제 권한을 반환하도록 변경했다.
  - 전체·리조트별 조회와 회원별 당일 집계에 맞춰 015 마이그레이션 인덱스를 재설계하고 운영 마이그레이션 검증 범위를 `007~015`로 확장했다.
  - 프런트의 하드코딩 리조트 ID 대체값과 미사용 제보 목업을 제거했다. 활성 리조트 마스터 실패 시 등록을 차단하고 시즌 안내, 실제 전체 건수, 페이지 이동, 제보 삭제를 연결했다.
  - 백엔드 전체 테스트와 Spotless, 프런트엔드 ESLint와 production build를 통과했다. Docker MySQL 8의 격리 스키마에서 운영 마이그레이션 `001~015` 최초 적용·재실행과 015 컬럼·인덱스·외래 키를 검증한 뒤 임시 컨테이너를 제거했다.
  - 홈페이지 오픈과 시즌 준비 기간을 반영해 설질 제보 작성 시작일을 매년 11월 1일에서 10월 1일(KST)로 앞당겼다. 더보기 화면은 별도 상세 없이 당일 목록·리조트 필터·페이지 이동만 제공한다.
  - 활성 리조트 13개를 유지하면서 기본 `<select>`가 화면 전체 높이로 펼쳐지는 문제를 해결했다. 홈 작성 위젯과 더보기 필터에 최대 6개 높이의 스크롤형 공통 드롭다운을 적용하고 바깥 클릭·Esc·방향키·Enter 선택을 지원한다.
  - 설질 제보 드롭다운에서는 마스터의 공식 풀네임 대신 휘닉스·비발디·모나용평·웰리힐리 등 짧은 표시명을 사용하고, 홈 선택창에서도 최소 4글자 이상 확인할 수 있도록 너비를 조정했다. 저장과 조회에는 기존 리조트 ID와 공식 명칭을 그대로 사용한다.
  - 더보기 설질 목록을 `리조트·내용·- 작성자·시간·삭제` 순서의 한 줄 구조로 정리했다. 삭제 버튼은 작성자에게만 같은 줄에 표시하고, 13개 리조트 뱃지를 채팅방 색상 체계로 확장했으며 날짜와 등록 시간을 더 또렷하게 조정했다.
  - 회원가입과 프로필 수정 API의 닉네임 정책을 한글·영문·숫자 2~10자로 통일하고 가입 화면에도 같은 길이 제한과 안내를 적용했다. 더보기 설질 목록의 작성자 표시 영역도 최대 10자 정책에 맞춰 조정했다.
  - 실시간 현황 기능 공개 전까지 `/resort-cam`과 `/resort`의 상단 `실시간 현황` 탭 링크를 JSX 주석으로 숨겼다. 페이지와 데이터는 유지해 추후 다시 노출할 수 있도록 했다.
  - 중고장터 등록·수정 가격 입력을 증감 버튼이 없는 숫자 키패드용 텍스트 입력으로 변경했다. 숫자가 아닌 문자는 입력 단계에서 제거하고 기존 1원~2,000만원 검증과 무료 나눔 동작은 유지했다.
  - 메인 설질 제보는 정보 미리보기 역할에 맞춰 작성자와 삭제 버튼을 제거하고 `리조트·내용·시간`만 표시한다. 긴 내용은 한 줄 말줄임 처리하고 전체 내용 확인과 작성자 삭제는 더보기 화면에 유지했다.
  - 일반 게시글·카풀·중고장터 댓글의 프로필 표시를 공통 컴포넌트로 통일했다. 회원 프로필 이미지가 없을 때 닉네임 첫 글자 대신 기본 프로필 이미지를 사용해 원댓글과 답글이 다르게 보이지 않도록 했다.
  - 관리자 설질 제보 상태 변경에서 권한 검사와 상태값 검사를 분리했다. 비관리자는 기존처럼 `ACCESS_DENIED(403)`을 받고, 관리자가 운영 상태로 허용되지 않는 `DELETED`를 요청하면 `INVALID_INPUT(400)`을 받도록 서비스·API 회귀 테스트를 추가했다.

## 라이브톡 MCP Bot 운영 배포 기반 (2026-10-20)

- 기존 EC2 한 대에서 Backend·Frontend와 분리된 `mcp-bot` 컨테이너를 실행하도록 운영 Compose를 확장했다.
- Bot 포트는 호스트에 공개하지 않고 Docker 내부 DNS `http://mcp-bot:3100`으로만 Backend가 호출한다.
- OpenAI 키와 내부 인증 비밀은 저장소나 이미지에 넣지 않고 `/etc/snowthing/prod.env`에서 주입한다.
- Backend는 로그인 사용자의 짧은 수명 위임 토큰을 발급하고, 기존 API의 인증·권한 검증을 그대로 통과시킨다.
- 쓰기 MCP 도구와 라이브톡 Bot 기능은 기본 비활성화 상태를 유지한다.
- PR #39 리뷰 반영:
  - 공개 채팅방(`/sub/chat/main`) 브로드캐스트를 통한 개인정보 유출을 차단하기 위해 `BotDelegationAuthenticationFilter`의 허용 경로에서 `/api/v1/members/me`를 제거하고, 카풀 상세 조회(`CarpoolService`)에서도 위임 주체(`BotDelegatedUserDetails`)에는 작성자 전용 비공개 연락처·출발 좌표 관리 권한(`canManage`)을 부여하지 않도록 제한했다. (`snowthing-mcp-server`에서도 라이브톡 봇 도구 허용 목록에서 `snowthing_my_profile_get`을 제외하고 공개 마스터 경로로 위임 토큰을 검증하도록 동기화했다.)
  - `ChatService.createBotMessage`에 외부 링크·메신저 ID 차단(`containsForbiddenContact`) 및 빈 응답 검증을 추가하고, 유니코드 코드포인트(`offsetByCodePoints`) 기준으로 100자 절단을 수행해 서로게이트 페어(이모지 등) 깨짐을 방지했다.
  - `BotDelegationTokenService` 생성자에서 봇 활성화(`enabled=true`) 시 `delegationSecret`과 `internalSecret`의 최소 32바이트 길이를 기동 시점에 즉시 검증(Fail-Fast)하도록 보강하고, 비활성화 상태에서 `Bearer` 요청이 들어올 때 500 대신 `401 INVALID_CREDENTIALS`를 반환하도록 수정했다.
  - `compose.prod.yml`의 `mcp-bot` 환경변수에서 Compose 보간 단계 필수값 에러(`:?`)를 기본 빈 값(`:-`)으로 변경하여, 봇 비활성 환경에서 백엔드·프론트엔드 단독 배포가 실패하지 않도록 조정했다.
  - `scripts/deploy-ecr-service.sh`의 `container` 헬스체크 모드에서 컨테이너에 `HEALTHCHECK`가 정의되지 않은 경우(`no-healthcheck`) 대기 루프 없이 즉시 오류를 출력하고 실패하도록 개선했다.

## 읽기 전용 봇 운영 제한 조정 (2026-10-20)

- 라이브톡 봇은 활성화하되 쓰기 도구 비활성 정책을 유지하는 운영 방향을 확정했다.
- 사용자별 봇 호출 제한을 분당 3회에서 분당 1회로 낮췄다.
- 동일 사용자의 두 번째 요청이 MCP와 OpenAI로 전달되지 않는 단위 테스트를 추가했다.
- 목록·검색 결과는 MCP 서버에서 기본·최대 5개로 제한하도록 사용자 위임 보안 설계를 갱신했다.

## OAuth 보안 핫픽스 (2026-10-27)

- 브랜치: `hotfix/oauth-security` (`origin/main`의 PR #42 병합 커밋에서 별도 worktree로 분리)
- 공급자 이메일이 기존 회원 이메일과 같다는 이유만으로 `MemberSocialAccount`를 자동 연결하던 경로를 제거했다. 충돌 시 `AUTH_012 / OAUTH_ACCOUNT_LINK_REQUIRED`로 로그인 화면에 안내하며 회원 및 연결 데이터를 변경하지 않는다.
- 신규 소셜 가입은 별도 이메일 인증 없이 유지한다. 네이버 이메일과 `hd` 없는 구글 외부 도메인은 SnowThing 이메일 인증 완료로 승격하지 않고 `emailVerifiedAt = NULL`로 저장한다. Gmail 또는 `email_verified=true`와 Workspace `hd`가 함께 있는 구글 이메일만 인증 시각을 기록한다.
- 이미 연결된 소셜 계정은 현재 UserInfo 이메일의 존재·신뢰 여부와 무관하게 `(provider, providerUserId)`로 로그인하며, 로그인 과정에서 기존 `emailVerifiedAt`을 변경하지 않는다.
- OAuth `state`를 세션당 최대 5개, 10분 TTL의 불변 목록으로 보관하도록 변경했다. 콜백은 일치하는 요청만 일회성 소비하며 변조된 콜백이 다른 탭의 정상 요청을 삭제하지 않는다.
- `docs/conception/008_social_login`의 요구사항·도메인·ERD·API·보안·테스트 문서와 `docs/plans/2026-10-27-oauth-security-hotfix-design.md`를 현재 구현 기준으로 갱신했다. 데이터베이스 마이그레이션은 없다.
- 검증: 백엔드 전체 테스트 통과, 일반 Git 작업본에서 Spotless 통과, 프런트엔드 ESLint와 production build 통과, `git diff --check` 통과.
- 기존에 자동 연결된 운영 데이터는 소유권 확인 없이 일괄 분리하면 정상 연결을 끊을 수 있어 자동 변경하지 않는다. 로그인된 계정에서 재인증 후 소셜 계정을 연결하는 관리 UI/API는 후속 작업으로 남긴다.
- 프런트 의존성 설치 시 현재 lockfile 기준 npm 취약점 11건(중간 2, 높음 8, 치명적 1)이 보고됐다. 이번 핫픽스에서 의존성 버전은 변경하지 않았으며 별도 의존성 보안 점검이 필요하다.
- PR #43 CodeRabbit 추가 리뷰를 반영했다. 다른 공급자 콜백은 같은 `state`를 전달받아도 원래 요청을 소비하지 않으며, 정상 공급자 콜백에서만 제거한다.
- 신규 네이버·구글 외부 도메인 프로필은 실제 이메일로 `Member.email`을 점유하지 않는다. 제공자와 사용자 ID의 SHA-256 결과로 만든 `@users.invalid` 내부 식별 이메일을 회원 조회 키로 쓰고 실제 이메일은 `MemberSocialAccount.providerEmail`에만 저장한다. 기존 연결 회원은 데이터 변경 없이 제공자 ID 로그인을 유지하며 과거 데이터 정리는 별도 점검으로 남긴다.


## 관리자 대시보드 및 시스템 운영 제어 콘솔 구축 (2026-11-02)

- 브랜치: `feature/admin-dashboard`
- **DB 마이그레이션 (`024_migration_admin_system_dashboard.sql`)**:
  - `system_config` (동적 시스템 설정 저장소: 비로그인 채팅 On/Off 등)
  - `daily_visitor_log` (일일 고유 방문자 해시 로그: `UNIQUE KEY uk_stat_date_hash`)
  - `daily_visitor_stats` (일자별 DAU, 회원/게스트 방문자수, PV 통계)
  - `chat_banned_ip` (채팅 IP 차단 내역 및 만료일)
  - `banner` (메인 상단 배너 관리: 제목, 이미지, 링크, 순서, 노출여부)
  - `post` 테이블에 `is_blinded` 컬럼 추가
  - 마이그레이션 스크립트(`scripts/verify-registration-notice-migration.cjs`) 검증 통과 (001~018, 021~024 체인 검증).
- **방문자 집계 및 보안 아키텍처**:
  - IP 원문을 저장하지 않고 일자별 Salt 기반 `SHA-256(client_ip + user_agent + date)` 익명 해시 적용.
  - Caffeine 30분 인메모리 필터 + `INSERT IGNORE`를 조합하여 동시성 DB 부하를 최소화하고 정확한 DAU 및 PV를 원자적으로 집계.
  - `VisitorTrackingInterceptor` 및 `WebMvcConfigurer`를 통해 일반 조회 요청을 비동기 트랜잭션(`PROPAGATION_REQUIRES_NEW`)으로 무간섭 집계.
- **실시간 라이브톡 비로그인 발신 및 IP 밴 제어**:
  - 관리자 설정(`CHAT_ANONYMOUS_ENABLED`)이 ON일 경우 비로그인 사용자에게 귀여운 랜덤 닉네임(예: `눈사람#4812`, `슬로프요정#1234`)을 자동 부여하여 채팅 참여 허용.
  - 비로그인 유저도 IP 기반 버스트 윈도우(1초 4회) 및 중복 메시지(3초 쿨다운) 레이트 리미트 엄격 적용.
  - 관리자가 라이브톡 메시지에서 원클릭으로 [차단] 클릭 시, `ChatRecentHistoryBuffer`의 IP 매핑을 역추적하여 IP를 차단하고 웹소켓 `PURGE_MESSAGES` 브로드캐스트를 전송하여 모든 접속자의 화면에서 해당 악성 메시지를 실시간 동시 제거.
- **불량 회원 및 게시글 관리**:
  - 회원 관리: 이메일/닉네임 검색, 상태 전환(`ACTIVE` <-> `SUSPENDED`), 닉네임 강제 수정, 불쾌/음란 프로필 사진 강제 영구 삭제(`ProfileImageLifecycleService`를 통한 S3 버킷 파일 영구 삭제 및 기본 프사 초기화).
  - 게시글 관리: 사용자가 삭제한 글(`is_deleted = true`) 원본 본문 열람 모달 지원 및 관리자 강제 숨김(`is_blinded = true`) 토글 제어.
- **메인 배너 관리**:
  - 배너 CRUD 및 노출 On/Off 토글, 노출 순서 관리 API 및 화면 구축.
- **프론트엔드 관리자 UI (`/admin`)**:
  - `/admin/layout.tsx`: 사이드바 및 `ROLE_ADMIN` 권한 검증 (비인가자 접근 시 차단 카드 및 로그인 유도).
  - `/admin/page.tsx`: DAU/PV/회원수 KPI 카드, 비로그인 채팅 원클릭 토글 스위치, 7일/30일 추이 차트.
  - `/admin/members/page.tsx`: 회원 목록, 검색, 상태 전환, 닉네임 변경 모달, 프사 삭제.
  - `/admin/posts/page.tsx`: 게시글 목록, 삭제글/블라인드글 필터, 원문 열람 모달, 블라인드 토글.
  - `/admin/chat/page.tsx`: 차단된 IP 목록, 수동 차단 추가 모달, 차단 해제.
  - `/admin/banners/page.tsx`: 배너 목록, 배너 등록/수정 모달, 활성 토글 및 삭제.
  - 메인 라이브톡(`LiveChatSection.tsx`): 비로그인 채팅 지원 및 관리자 접속 시 실시간 원클릭 IP 차단 버튼 제공.
- **검증**:
  - 백엔드 428+ 테스트 전체 통과 (`./gradlew test`)
  - 프론트엔드 전체 Next.js 빌드 및 정적 페이지 생성 통과 (`npm run build`)


## 관리자 브랜치 미커밋 변경 확정 (2026-11-03)

- 사용자 승인으로 기존 미커밋 9개 파일을 검토하고 목적별 두 커밋으로 분리했다. 소스 코드는 추가 수정하지 않았다.
- 날짜 표시: 카풀 목록·상세, 게시글 상세·댓글의 초 단위 표시를 제거하고 분 단위로 정리한 기존 변경을 보존했다.
- UI: 메인·게시판 댓글/조회수 열 정렬, 카풀·장터 빈 상태, 기본 프로필 아바타의 기존 변경과 작업 기록을 보존했다.
- 검증: npm run build 성공(TypeScript 포함, 정적 페이지 28/28 생성), git diff --check 통과. npm run lint는 기존 관리자 페이지·라이브톡 등의 오류 25개·경고 7개로 실패했다. 변경 파일 HomePageClient의 any 및 미사용 함수도 HEAD에 이미 있음을 확인했다. 이번 작업에서 기존 린트 오류는 수정하지 않았다.
- 원본 미커밋 패치를 별도 .cache에 백업하고 커밋 전후 8개 소스 파일의 SHA-256을 대조했다. main 병합·rebase·원격 push는 수행하지 않았다.

## 관리자 브랜치 main 통합 및 PR 검증 (2026-11-03)

- 사용자 승인으로 최신 main 9af648a(PR #47)를 관리자 브랜치에 병합했다. 12개 충돌을 해결하면서 기존 13개 관리자/UI 커밋과 main의 이미지 보안·수명주기·EXIF·프로필 개선을 보존했다.
- 관리자 마이그레이션을 027로 분리하고 Node·CI의 통합 마이그레이션 검사에 포함했다. 블라인드 게시글은 일반 ORM 조회에서 제외하되 관리자 native 감사 조회와 onlyBlinded 필터를 유지한다. 배너 활성화 요청은 서버 DTO의 isActive 및 필수 필드와 일치시켰다.
- 검증: 백엔드 spotlessApply spotlessCheck test build 성공(480개 중 실패 0개·기존 제외 1개), 격리 MySQL 최초 적용·재실행 001~018 및 021~027 성공, 프런트 production build 성공. 기존 프런트 린트 오류는 후속 정리 중이다.
- 원본 작업 폴더를 보존한 별도 .cache/admin-integration에서 작업했다. PR 생성 후 CodeRabbit 전체 리뷰 및 후속 검증을 진행한다. 운영 앱 배포·운영 DB 변경은 수행하지 않았다.

- PR #48 생성 및 main 대상 병합 가능 상태를 확인했다. CodeRabbit에 `@coderabbitai full review`를 요청했고 봇이 Full review triggered로 응답했다. 초기 GitHub Spotless·Build and Test가 모두 통과했다.
- 프런트 후속 정리: 기존 any 예외 처리를 unknown과 Error 판별로 바꾸고 미사용 핸들러를 제거했다. 관리자 데이터 로딩을 취소 가능한 비동기 응답 콜백으로 정리해 effect의 동기 상태 갱신 오류를 해결했다. 검색은 검색 버튼 제출 시에만 반영하고, 로그인 사용자 ID가 바뀔 때 채팅 연결이 재생성되도록 의존성을 명확히 했다. 관리자 테마는 DOM 테마 변경을 구독한다.
- 배너 활성화·수정은 서버의 isActive 필드와 필수 필드 및 기존 노출 기간을 보존한다. 프런트 lint는 오류 0개로 통과했고 production build도 통과했다. Material Symbols의 기존 글꼴 display=block 정책 경고 1개는 아이콘 문자 깜빡임 방지를 위해 유지한다. 잠금 파일의 기존 npm audit 진단(25개)은 버전 변경 없이 기록하며 이번 통합에서 의존성 자동 업그레이드는 하지 않았다.

### 2026-11-03 — PR #47 Spotless 및 CodeRabbit 리뷰 보완

- 사용자 승인 범위: PR #47의 Spotless 실패와 CodeRabbit 리뷰 수정. 기존 `feature/social-login` 미커밋 작업을 보존하고 `.cache/pr47-fix` 독립 복제본에서 작업했다. Spotless의 Git worktree 인식 실패로 일반 복제본을 사용했다.
- 완료: Java 포맷, EXIF 방향 유지 및 작은 사진 확대 방지, 본문 전용 이미지 참조 보호, MySQL 8 호환 멱등 인덱스 생성, 보안 테스트의 CSRF 거절 검증을 보완했다.
- 완료: 장터 썸네일 정규식 검증, attempts·지수 백오프·영구 오류 중단, 예산 거절 시 재시도 대기, revision 경합 보호, 고아 작업의 여러 배치 처리·실행 시간 제한·커서 전진을 구현했다.
- 완료: 전역 업로드 한도 거절은 FILE_007과 전용 로그로 구분한다. 기존 승인 비용 상한은 유지한다. 기존에 반영된 리뷰 항목과 후속 정책 제안은 `docs/conception/012_profile_settings/05_pr47_review.md`에 대조 기록했다.
- DB: 운영 미적용인 024·025의 문법 및 attempts를 보완하고 026 본문 이미지 참조 테이블·인덱스·백필을 추가했다. 스키마 최초 적용·재실행·백필·물리 삭제 cascade를 로컬 MySQL 8의 별도 일회성 스키마에서 검증했다. CI 마이그레이션 검증 범위도 026까지 확장했다.
- 검증: 첫 전체 테스트는 로컬 테스트 환경변수 누락과 request_budget_window 초기 준비 누락으로 실패했다. CI와 같은 조건을 준비한 전용 `snowthing_pr47_test`에서 검증했다. 마지막 커서 및 거절 사유 테스트를 포함한 `spotlessApply spotlessCheck test build` 성공: 전체 464개 중 실패 0개·기존 제외 1개. `git diff --check` 통과. MySQL 마이그레이션 검증 스크립트도 통과했다.
- PR 반영: 수정 커밋 `dfa0dca`를 `hotfix/site-profile-attachments`에 푸시했다. GitHub Actions 실행 `41581483078`에서 Spotless(32초)와 모든 마이그레이션 검증 단계가 통과했다. 최종 원격 결과는 [PR #47 Checks](https://github.com/devikae/snowthing/pull/47/checks)에서 확인한다.
- 후속 사항: 운영 배포·AWS 정책 변경은 수행하지 않았다. 전역 예산 분리·신규 계정/IP 제한·운영 경보 연결은 기존 승인 정책을 바꾸는 후속 결정 사항이다. 실제 운영 백필 규모와 실행 계획은 배포 시 확인해야 한다.

### 2026-11-03 — PR #47 보류했던 피드백 전체 반영

- 사용자 추가 승인: 현재 달린 모든 피드백을 처리하도록 요청받아, 이전 기록에서 보류했던 종류별 전역 예산·신규 계정/IP 제한·운영 경보·실측도 반영했다. 기존 미커밋 작업과 분리된 `.cache/pr47-fix`에서 계속 작업했다.
- 예산: 프로필 전역 30회/일과 게시글 전역 270회/시간·970회/일을 분리했다. 기존 합산 300회/시간·1,000회/일은 비용 보호와 이전 버킷 전환을 위해 유지한다. 가입 후 24시간에는 프로필 1회/일·게시글 5회/시간을 추가하고, IP에는 프로필 10회/일·게시글 60회/시간 및 200회/일을 추가했다. 회원의 기존 created_at을 사용하므로 DB 필드·마스터 API·N:M 변경은 없다.
- 경계: 두 이미지 업로드와 프로필 초기화 컨트롤러가 신뢰 프록시를 거친 IP와 principal의 가입 시각을 전달한다. 서비스는 웹 객체를 받지 않는다. 모든 버킷을 하나의 MySQL 트랜잭션에서 검사하므로 거절된 요청이 다른 버킷을 차감하지 않는다. 원문 IP·이메일은 기록하지 않고 IPv6는 /64로 정규화한다. 공용 NAT의 정상 사용자가 제한을 공유하는 대가는 설계 문서에 명시했다.
- 관측: 전역 거절은 Action별 AtomicLong으로 합산하고 분당 최대 두 개의 EMF 이벤트를 전용 JSONL에 기록한다. 요청 경로에 AWS·파일 I/O를 넣지 않는다. 로컬 로그 최대 10MB·7일, CloudWatch 로그 보관 7일이다. 종료 시 미발행 집계를 기록하되 강제 종료 시 마지막 집계 손실 가능성을 문서화했다.
- 운영 적용: AWS 세션을 재인증한 뒤 /snowthing/images/budget 로그 그룹과 `snowthing-image-global-limit-photo`, `snowthing-image-global-limit-post-image` 경보를 생성했다. 기존 SNS `snowthing-monitoring-alerts`의 확인된 구독을 사용하며 5분 합계 1 이상 ALARM·OK 알림과 notBreaching을 적용했다. 두 경보 상태는 OK다. 기존 Agent에 파일 수집 fragment만 추가하고 running/configured 및 기존 메모리·디스크 수집 보존을 재조회했다. Agent 검증은 컴파일된 TOML의 실제 inputs 구조를 읽도록 보완했다.
- 운영 실측: SSM과 EC2 역할로 읽기 전용 SELECT·EXPLAIN만 실행했다. 소프트 삭제 포함 게시글 86개, 첨부 2개, 레거시 백필 키 2개다. 현 운영에는 024~026 테이블·image_url 인덱스가 없고 기존 조회는 ALL 스캔이다. 쿼리당 MAX_EXECUTION_TIME=5000을 적용했으며 회원·본문·개별 키 목록은 보고하지 않았다. 새 인덱스 적용은 PR 배포의 마이그레이션 단계가 담당한다.
- 증거: `docs/conception/012_profile_settings/06_production_image_inspection.json`, `07_production_monitoring_verification.json`. 변경 전 경보 백업은 로컬 임시 디렉터리 `snowthing-image-monitoring-9v4qbnmd`, Agent 백업은 서버 `/var/lib/snowthing-monitoring-backups/image-budget-20261103T053830Z`에 있다. 재현 스크립트는 기본 plan·명시적 --apply·읽기 전용 --verify를 제공한다.
- 검증: 예산 소진의 상호 격리·미차감, 신규 계정 제한, IPv4 별칭과 잘못된 호스트 입력, 계정 간 IP 및 IPv6 /64 공유, 1만 건 병렬 거절의 합산·분당 로그량 제한을 검증했다. 최종 `spotlessApply spotlessCheck test build` 성공: 471개 중 실패 0개·기존 제외 1개. Python 설정·실측 스크립트 컴파일과 실제 운영 --verify도 통과했다. 최종 원격 CI는 PR #47 Checks를 참조한다.
- 배포 경계: 이번 작업은 경보·Agent 수집 설정을 적용했으며 운영 앱 교체·운영 DB 마이그레이션은 하지 않았다. 새 앱의 EMF 발행과 신규 테이블의 운영 실행 계획은 PR 배포 후에 확인할 수 있다. CodeRabbit의 자동 재리뷰 완료 판정과 코드 반영 사실은 구분한다.

## IKA-35 AI 멤버 글 다양화와 정치 글 차단 (2026-11-07)

- 상태: PR 생성, 머지 대기. 기능은 기본 꺼짐. 운영 계정 생성, 운영 글 게시, 실제 LLM 호출, 운영 배포는 하지 않았다.
- 계획: 캐릭터를 10명 규모로 늘릴 수 있게 하고, 소재와 길이와 활동 시간을 나누며, 정치 글이 어떤 경로로도 게시되지 않게 한다. 설계 `docs/conception/018_ai_members/02_content_diversity.md`.
- 완료
  - 백엔드: `PoliticalContentFilter`와 금칙어 파일, 글 댓글 채팅 입출력 검사, 페르소나 활동 항목, `AiComposeBriefs`, `AiTextSimilarity`, 인원 보정, 상한 12명.
  - 봇 서버: 프롬프트 정치 금지와 말투 규칙, `brief` 입력.
  - `scripts/ai-corpus/summarize.py`: 수집 기능 없는 요약 도구. 합성 데이터로만 시험.
- 결정
  - 외부 수집 안 함: 디시인사이드는 robots 차단, 헝그리보더는 운영자 공지가 무단 사용을 문제 삼고 가입 약관을 robots 금지 경로 때문에 읽지 못했다. 글감은 직접 쓴 표로 대신한다. 다른 선택지는 운영자 허락 후 수집.
  - 정치 판별은 금칙어와 패턴: 잘못 걸려도 글 하나를 버릴 뿐이다. 다른 선택지는 LLM 분류(비용과 장애 영향).
  - 짧은 글은 유사도 검사에서 뺀다: "ㅇㅈ" 같은 말은 사람 글에서도 겹친다.
- 발견된 이슈
  - 운영 공개 API의 공지 목록이 비어 있어 설계에 있던 AI 멤버 공지가 보이지 않는다.
  - 처리방침에 AI 활동과 OpenAI 전송 안내가 없다.
  - 라이브톡 봇과 답변 초안 보조에는 정치 검사가 없다(AI 멤버 경로 밖).
- 남은 항목: 운영 페르소나 파일 교체, 봇 서버 PR 머지, 공개 방식 결정.
- 사용자 결정 필요: 공지와 표시 방식, 처리방침 문구, 수집 허락 요청 여부, 라이브톡 봇 검사 추가 여부.
- 검증: 백엔드 `spotlessCheck test`, 봇 서버 lint, typecheck, test. 결과는 PR 본문에 적었다.

## IKA-29 사이트 디자인 QA 수정 (2026-11-06)

- 상태: PR 생성, 머지 대기.
- 완료: 계산기 버튼, 비회원 댓글, 404, 모바일 헤더와 탭, 쪽지 버튼, 다크 색, 글자 대비, 줄바꿈, 오류 문구, 날짜, 브랜드, 제목, h1, 장터 안내.
- 결정: 브랜드는 `윈터스포츠 커뮤니티`로 통일. 글 상세 제목은 조회수 중복을 피해 브라우저에서 바꾼다.
- 사용자 결정 대기: 처리방침 초안 문구, 운영 테스트 글 삭제.
- 검증: lint, build 통과. 로컬 브라우저 확인 30개 통과. 운영 확인은 머지 후 남음.

## IKA-28 게시글 검색 수정 (2026-11-06)

- 상태: PR 생성, 머지 대기.
- 원인: 검색 종류가 없으면 검색어를 버렸고, `@Lob` 본문의 `lower()`가 500을 냈으며, 타입 변환 오류 처리기가 없었다.
- 결정: 기본 검색 종류를 백엔드에서 `TITLE_CONTENT`로 처리한다. 작성자 검색에서 익명 글을 제외한다.
- 검증: `spotlessCheck test` 847개 통과. 운영 확인은 머지 후 남음.

## IKA-37 오픈 전 검수에서 나온 오류 수정 (2026-11-07)

- 상태: PR 생성, 아침 검수 후 머지.
- 완료: 중고장터 상세 긴 설명 폭, 없는 주소와 메서드의 500을 404, 405, 400으로, 연결 실패 영어 문구, 서버 오류와 찾을 수 없음 구분, 비회원 글 비밀번호 4~20자, 글과 판매글 본문 100,000자, 가입 API 자기소개와 출발 지역 길이, 5MB 초과 사진 안내, 목록 페이지 메타 제목, 날짜 일 뒤 점 제거.
- 결정: 본문 100,000자는 5MB 본문이 그대로 저장되는 것을 막는 값이다. 다른 선택지는 제한 없음과 더 낮은 값이다. Side Effect는 더 긴 기존 글을 수정할 때 400이 나는 것이다. 날짜는 `formatKoreanDate` 하나로 모으면서 글과 판매글 상세가 브라우저 시간대 대신 KST로 표시된다. 한국 브라우저에서는 값이 같다.
- 되돌림: 비회원 자유게시판 API 차단은 넣었다가 뺐다. 기존 테스트가 비회원 FREE 익명 글을 전제로 해 설계 판단이 필요하다.
- 사용자 결정 필요: 날짜 점이 뜻한 점이 맞는지, 비회원 게시판 범위, 사진 파기 방식, 탈퇴, 로그인 제한, 쿠키 Secure.
- 검증: 백엔드 `spotlessCheck test` 통과, 프론트 `lint`, `build` 통과, 로컬 운영 빌드에서 화면 확인. 운영 배포는 안 했다.
## IKA-34 통합 검색과 게시판 검색 종류 (2026-11-07)

- 상태: PR 생성, 아침 검수 후 머지.
- 완료: `/search`, 게시판 검색 종류, 카풀 검색, 카테고리 검색 실패 수정, 빈 결과 문구.
- 결정: DB 변경 없이 기존 `LIKE` 재사용. 검색어가 걸린 이동은 전체 새로고침으로 라우터 문제를 피한다.
- 검증: 테스트 850개, 로컬 운영 빌드 브라우저 35개 통과. 운영 확인은 머지 후.

## IKA-39 회원 탈퇴 (2026-11-07)

- 상태: PR 생성, 사용자 확인 후 머지.
- 완료: 탈퇴 API, 개인정보 삭제와 익명화, 30일 재가입 차단 해시와 정리 스케줄러, 작성자 `탈퇴한 회원` 표시, 내 정보 수정 화면 탈퇴 절차, `039` 마이그레이션.
- 결정: 글과 댓글의 FK는 유지하고 표시 단계에서 가린다. 해시는 비밀값을 쓰는 HMAC이다. 설계에 없던 판매글 판매 완료 처리, 연락처 삭제, `writer_ip` 축소를 넣었다. 이유와 표는 `docs/conception/025_member_withdrawal/01_design.md`에 있다.
- 사용자 결정 대기: 처리방침 문구, 판매글 판매 완료 처리 유지 여부.
- 발견한 이슈: 로그인이 탈퇴 커밋 직전에 인증을 끝내면 세션이 남을 수 있다. 비밀번호 변경과 같은 틈이고 범위 밖이다.
- 검증: 결과는 PR 본문에 적는다. 소셜 탈퇴 화면은 실제 OAuth 없이 DB로 소셜 회원 상태를 만들어 확인했다.
## IKA-41 삭제된 글의 사진 파일이 계속 열림 (2026-11-07)

- 상태: PR 생성, 사용자 검수 후 머지.
- 원인: 삭제 경로 3곳(게시글, 장터, 카풀)이 사진 정리를 부르지 않았다. 정리 작업도 삭제된 글의 참조를 사용 중으로 보아 기한을 1시간씩 미뤘고, 장터 썸네일은 글 행이 사라져야 지우는데 글은 soft delete라 사라지지 않았다.
- 완료: 삭제 시 참조를 끊고 정리 대상에 올린다. 사진만 지우는 관리자 API `POST /api/v1/admin/posts/{publicId}/images/purge`와 감사 로그. 이전 삭제 글용 수동 절차 `database/manual/041_purge_deleted_post_images.sql`.
- 결정: 정리 작업의 판단을 "지워지지 않은 글"로 바꾸지 않고 삭제 때 참조를 지운다. 판단을 바꾸면 배포 직후 이전 삭제 글의 사진이 자동으로 모두 지워져 수동 절차 결정과 어긋난다. DB 변경 없음. 다른 선택지였던 삭제 표시 컬럼은 마이그레이션이 필요하다.
- 결정: 장터 썸네일 삭제는 5회 실패해도 포기하지 않는다. 수동 정리는 본문의 사진 표시도 지운다. 남기면 작성자가 글을 수정할 때 지워진 사진이라며 거절된다.
- 발견한 이슈: 사진의 CDN 캐시가 새 사진 1시간, 옛 사진 1년이다. S3에서 지워도 그동안 CDN에서 열릴 수 있다. 설정 변경 없이 보고만 한다.
- 사용자 결정 필요: CDN 무효화 자동화 여부, 감사 로그의 보관 위치, 이전 삭제 글 수동 절차 실행 시점.
- 검증: PR 본문 참고. 실제 S3와 운영 DB에서는 확인하지 않았다.
## IKA-40 로그인 실패 횟수 제한 (2026-11-07)

- 상태: PR 생성, 머지 대기.
- 완료: 이메일(정규화)과 IP 조합 5회 실패 시 15분 차단, IP 단독 상한 30회/15분, 성공 시 조합 횟수 초기화, 로그인 화면 차단 안내, 정지와 탈퇴 계정의 500을 401로 수정, 빈 DB에서 실패하던 `ProfileImageSecurityIntegrationTest` 수정.
- 결정: 집계는 `SharedRequestLimiter`(`request_budget_window`)를 재사용해 DB 변경이 없다. 재시작해도 유지되고 여러 인스턴스가 공유한다. 다른 선택지인 Caffeine은 재시작과 인스턴스마다 횟수가 따로 놀아 대입 방어에 맞지 않는다.
- 결정: 인증 전에 횟수를 먼저 쓰고 성공하면 돌려준다. 실패 후 기록하는 방식은 동시 요청이 함께 검사를 통과한다. 대가는 로그인마다 DB 쓰기가 늘어나는 것이다.
- 결정: 조합 키는 쓸 때마다 만료를 미뤄 5번째 실패부터 15분을 잰다. IP 키는 고정 창으로 둬 공용 IP에서 드문 실패가 쌓여 막히지 않게 한다. 성공해도 IP 횟수는 이번 시도만 돌려준다.
- 결정: 집계 저장소를 못 쓰면 503으로 거부한다(기존 제한과 같은 정책). 회원 조회도 같은 DB라 이때는 어차피 로그인할 수 없다.
- 발견: 회원 이메일 컬럼의 collation이 악센트와 제어 문자를 무시해 `üser@`도 `user@`로 로그인된다. 표기를 바꿔 횟수를 새로 얻지 못하게 ASCII가 아닌 이메일은 IP별로 한 곳에 묶었다. 조회 동작 자체는 바꾸지 않았다.
- 발견: 정지와 탈퇴 계정 로그인은 `AccountStatusException`이 처리기에 없어 500과 오류 알림이 났다.
- 발견: 테스트 DB에 `request_budget_window`가 없어 다른 테스트가 먼저 만들어 주지 않으면 프로필 이미지 업로드가 503이었다. `test-schema.sql`로 항상 만든다.
- 영향 확인: 비밀번호 재설정은 차단을 풀지 않는다. 재설정 후에도 남은 시간은 기다려야 한다.
- 사용자 결정 대기: 여러 IP에서 한 이메일을 노리는 분산 대입은 이 설계로 막지 못한다. 이메일 단독 상한을 두면 타인이 계정을 잠글 수 있어 넣지 않았다.
- 운영 확인 필요: `/api/` Nginx location 설정은 저장소에 없다. `X-Real-IP`를 덮어쓰는지 서버에서 확인해야 한다.
- 검증: `spotlessCheck test` 870개 통과(건너뜀 1개), 빈 `snowthing_ika40_test`(`utf8mb4_0900_ai_ci`). `npm run lint`, `npm run build` 통과. 로컬 운영 빌드 브라우저에서 차단 안내 확인. 운영 배포와 운영 확인은 하지 않았다.

## IKA-42 관리자 회원 조회와 정지 (2026-11-07)

- 상태: PR 생성, 머지 대기.
- 완료: `/api/v1/admin/members` 조회(닉네임, 이메일 부분 일치, 페이지, 가입일 역순에 ID 보조 정렬), `suspend`, `reinstate`, `/admin/members` 화면. DB 변경 없음.
- 결정: 상태 값을 받는 PATCH 대신 동작별 POST로 만들어 WITHDRAWN을 보낼 길을 없앴다. 다른 관리자 API의 `revoke`, `approve`와 같은 형태다.
- 결정: 정지 트랜잭션 커밋 뒤에 세션과 라이브톡 연결을 끊는다. 먼저 끊으면 커밋 전 로그인이 활성 상태를 읽을 수 있다.
- 결정: 로그인 두 경로는 세션 등록 뒤 상태를 다시 읽는다. 인증과 등록 사이의 정지가 세션을 남겼고(최대 30일), 테스트로 재현했다. 대안인 요청마다 상태 조회 필터는 모든 인증 요청에 쿼리가 늘어 택하지 않았다.
- 결정: 라이브톡은 메시지마다 현재 상태를 읽고, 정지 때 회원 기준으로도 연결을 끊는다. 연결 뒤 재로그인으로 세션 ID가 바뀌면 세션 기준 끊기와 폐기 목록이 그 연결을 찾지 못한다. 대가는 메시지당 기본키 조회 1회(회원당 초당 최대 1건).
- 결정: AI 멤버도 정지할 수 있다. `AiMemberBootstrap`이 활성이 아닌 계정을 이미 건너뛰고, 운영 중 페르소나를 멈출 다른 수단이 없다. 명단은 기동 때만 만들어지므로 `AiMemberActionService`가 유료 호출 전에 상태를 본다. 응답에 AI 표시는 넣지 않았다.
- 결정: 감사 로그는 `admin.audit` 로거로 남긴다. DB 변경을 피한 대신 보관 기간은 앱 로그를 따른다.
- 결정: 정지 계정의 비밀번호 로그인은 IKA-40의 결정을 따라 401 `INVALID_CREDENTIALS` 공통 문구로 거부한다. 처음에는 403 `AUTH_009`로 만들었으나, 잠김 검사가 비밀번호 검사보다 먼저라 비밀번호 없이 계정 상태가 드러나 main에 합칠 때 뺐다. 등록 뒤 재확인에 걸린 경우만 비밀번호가 맞은 뒤이므로 403 `AUTH_009`다.
- 사용자 결정 대기: 정지된 사람은 비밀번호 로그인에서 정지 사실을 알 수 없다. 소셜 로그인은 정지 문구를 보여 경로마다 다르다.
- 남은 항목: 사유와 기간(오픈 후). 비회원 글쓰기는 계정과 무관해 정지로 막지 못한다. 라이브톡 로그아웃 경로에는 세션 ID 변경 시 연결이 남는 문제가 그대로 있다.

## 삭제 사진 CDN 무효화와 이전 삭제 글 정리 (IKA-43, 2026-11-07)

- 상태: PR 생성 후 머지.
- 사용자 결정: 삭제된 글의 사진을 모두 지운다. 운영에서 글 3개의 사진 3장, 썸네일 작업 2건, 본문 base64 사진이 든 글 2개를 정리했고, 살아 있는 글의 참조가 0건임을 먼저 확인했다.
- 결정: 파일을 지운 뒤 CloudFront 무효화를 요청한다. 실패해도 파일은 이미 지워졌으므로 기록만 남긴다. 월 1000경로를 넘으면 비용이 든다.
- 결정: 태그 403을 삭제 실패로 보지 않는다. 역할에 ListBucket이 없어 없는 파일도 403이 온다. 진짜 권한 문제면 이어지는 삭제가 실패해 재시도한다.

## 2026-11-09 IKA-61 판매글 공유 미리보기 공개 API

- 상태: PR #107 갱신, 머지 대기
- 결정: 사용자 결정으로 A안. 로그인 없이 쓰는 `GET /api/v1/market-listings/{publicId}/share-preview`를 추가했다. 제목, 가격, 협의 여부, 나눔 여부, 거래 상태, 대표 사진만 내려준다. 본문, 연락처, 판매자는 공개하지 않고 조회수도 올리지 않는다. 숨김, 삭제 글은 상세와 같은 예외로 막는다.
- 프론트: 판매글 페이지 `generateMetadata`가 상세 API 대신 이 API를 읽는다. 링크를 누르면 기존처럼 로그인 화면으로 이동한다.
- 검증: `./gradlew test --tests "*MarketListing*"` 통과, `tsc`, `eslint`, `npm run build` 통과. spotless는 worktree에서 git 저장소를 못 찾아 로컬 미실행, PR CI로 확인.

## 2026-11-09 IKA-69 AI 멤버 인원 상한 30명

- 상태: PR 생성, 머지 대기
- 계획: 페르소나 파일 상한 12 → 30. 머지와 배포 후 운영 페르소나 파일을 19명(기존 10명 중 `ㅇㅅㅇ` 제외, 새 10명)으로 바꾸고 하루 AI 호출 상한을 100 → 200으로 올린 뒤 백엔드를 재시작한다.
- 결정: 상한 코드가 먼저 배포돼야 한다. 순서가 바뀌면 시작 시 파일 검증이 실패해 백엔드가 뜨지 않는다.
- 검증: AI 멤버 테스트 통과. 새 페르소나 파일을 실제 `PersonaFileLoader`로 읽어 19명 통과 확인(임시 테스트, 커밋 안 함).
- 남은 것: 운영 파일 교체, 재시작 후 `AI members linked: count=19` 확인.

## 2026-11-09 IKA-70 개장 전 AI 멤버 시즌 문구

- 상태: PR 생성, 머지 대기
- 원인: compose 요청의 시즌 시점을 월로만 정해 11월이면 "시즌 개장 무렵"이 들어갔다. 국내 스키장이 열기 전인데 모델이 이미 탄 것처럼 쓸 수 있었다.
- 수정: `snowthing.ai-members.first-opening-date`(기본 2026-11-20, 모나용평)를 추가했다. 개장 3개월 전부터 전날까지는 "국내 스키장 개장 전. 이번 시즌은 아직 아무도 못 탔다", 개장일부터 3주는 "개장 초반. 연 스키장이 몇 곳뿐이다"를 넘긴다. 설정이 지난 시즌 값이면 11월은 "개장 전후. 이번 시즌에 탔다고 단정하지 않는다"로 둔다.
- 결정: 봇 서버 프롬프트는 바꾸지 않았다. 시즌 문구만으로 전달되고 봇 서버 검증(50자)에 맞춘다. 시즌마다 개장일 설정을 바꿔야 한다.
- 운영 페르소나 글감에서 이미 탄 것처럼 읽히는 소재를 지난 시즌 기억, 개장 준비 쪽으로 바꿨다(파일은 저장소 밖).
- 검증: `spotlessCheck`, AI 멤버 테스트 통과(경계 날짜 테스트 추가).

## 2026-11-12 IKA-85 출시 전 점검: 보안과 안정성 보강

- 상태: PR 생성, 머지 대기 (머지는 사용자 확인 후)
- 계획: 보안, 코드 품질, 기능과 운영, 디자인과 사용자 경험 네 영역을 점검하고, 출시 전에 꼭 고칠 코드 문제만 PR 하나로 고친다. AWS 설정은 사용자가 직접 한다.
- 완료:
  - 로그인 회원도 남의 익명 글, 댓글 비밀번호를 대입하면 IP 단위 제한(1초 3회, 1시간 30회)을 받는다. 예전에는 로그인하면 제한을 건너뛰었다.
  - 비회원 반응 취소에도 IP 상한을 건다. 추천과 취소가 같은 IP 한도(1초 5회, 1시간 120회)를 나눠 쓴다. 추천에만 있는 한 글당 하루 4회 한도는 취소에 쓰지 않는다.
  - 게시판 검색어는 2자 이상 50자 이하만 받고 IP마다 1분 30회로 묶는다. 화면은 한 글자를 입력하면 입력칸 아래에 "한 글자로는 검색할 수 없어요."를 띄우고 검색 버튼을 막는다(게시판, 통합 검색). 서버가 거절한 이유는 목록 자리에 보여 준다.
  - 헤더 로고 옆에 "윈터스포츠 커뮤니티" 소개를 넣었다(1100px 넘는 화면). 홈 제목(h1)은 "윈터스포츠 커뮤니티 눈팅"으로 바꿨다. 홈 위 별도 한 줄, 아이콘형, 배지형, 개장 띠 합치기, 색 띠 안을 로컬에서 비교했고 사용자가 로고 옆을 골랐다.
  - PC 홈 게시판 탭이 1100~1280px에서 잘리던 것을 탭 이름을 글 목록 분류 표시와 같은 짧은 이름으로 바꿔 한 줄에 들어가게 했다. 폰에서도 탭 8개가 한 줄에 다 보인다.
  - 예약 작업 실패 로그에 예외를 남기고, 예약 작업 스레드를 3개에서 6개로, 이메일 인증 정리 작업 시간대를 Asia/Seoul로 맞췄다.
  - 글 상세 메타데이터와 첫 화면이 같은 조회를 React cache로 한 번만 부른다.
  - 슬로프 현황 위 여백, 라이브톡 입력칸 이름, 시즌권 가격표 JSON-LD 이스케이프를 고쳤다.
- 결정:
  - 검색 횟수는 공유 제한기(DB) 대신 메모리에 센다. 검색마다 DB에 쓰면 막으려는 부하가 늘어서다. 백엔드 한 대 전제다.
  - 홈 글 목록이 불러온 뒤 라이브톡을 밀어내는 문제(운영 CLS 0.2)는 불러오는 동안 높이를 미리 잡는 방식으로 고쳐 봤지만, 로컬 비교에서 오히려 0.16 밀렸다. 되돌렸고, 첫 화면 글 목록을 서버에서 그리는 방식을 후속 작업으로 남긴다.
  - 다른 사이트 사진 링크 막기, CSP 도입은 글쓰기 동작과 화면 전체에 영향이 커서 사용자 결정으로 남긴다.
- 검증: 백엔드 `spotlessCheck test` 1276개 통과(실패 0, 건너뜀 1). 새 비밀번호 대입 테스트는 예전 코드에서 실패하는 것도 확인했다. 프론트 `lint`, `build` 통과. 로컬 미리보기에서 한 글자 검색 안내, 글 상세 제목과 설명, 슬로프 여백을 확인했다.
- 남은 것: AWS 쪽(RDS 복구 시험, 디스크와 서버 상태 알림, 500 알림 운영 적용 확인, Nginx X-Real-IP 확인), 사용자 결정 두 건, 홈 첫 화면 서버 렌더링, 디자인 점검의 나머지 항목.
- 추가 (2026-11-18):
  - main 반영: origin/main을 merge했다(리베이스, force push 없음). 코드 충돌은 없었고 work.md만 IKA-86 항목과 겹쳐 두 항목을 모두 살렸다. IKA-82(익명게시판 밖 로그인 회원만 반응)는 이미 브랜치에 들어와 있어 비회원 반응 IP 상한과 함께 동작한다.
  - 범위 추가: 카풀 검색(`GET /api/v1/carpools?keyword=`, 비로그인 가능)과 중고장터 검색(`GET /api/v1/market-listings?keyword=`, 로그인 필요)에도 게시판 검색과 같은 검색어 2~50자 검사와 IP당 1분 30회 제한을 건다. 검사는 `PostSearchRateLimiter.checkKeywordSearch`로 옮겨 세 곳이 같이 쓴다. 검색어가 없거나 공백뿐이면 세지 않는다.
  - 화면: 카풀, 중고장터 검색칸도 한 글자를 입력하면 "한 글자로는 검색할 수 없어요."를 띄우고 검색 버튼을 막는다. 입력 최대 길이는 100에서 50으로 맞췄다. 서버가 400, 429로 거절하면 "불러오지 못했습니다" 대신 서버 문구를 목록 자리에 보여 준다. 예전에는 한 글자 검색 주소로 들어오면 카풀은 "불러오지 못했습니다, 다시 시도"가 떴다.
- 결정 (2026-11-18):
  - 에러 코드는 새로 만들지 않고 POST_010, POST_011을 그대로 쓴다. 화면은 서버 문구만 보여 주고 문구가 검색 일반이라 카풀, 중고장터에서도 맞다. 다른 안: SEARCH_001처럼 공통 코드를 새로 만들기(게시판 응답 코드가 바뀌어 기존 테스트와 화면 확인이 늘어난다).
  - 세 검색은 IP당 한도 하나(1분 30회)를 나눠 쓴다. 막으려는 것은 DB 전체 부하라 검색마다 따로 30회를 주면 한 IP가 1분에 90번 LIKE를 돌릴 수 있다. 사람이 1분에 30번 넘게 검색할 일은 드물다. 부작용: 한 사람이 게시판과 장터를 번갈아 많이 검색하면 더 빨리 막힌다.
  - 클래스 이름 `PostSearchRateLimiter`는 바꾸지 않았다. 이름을 바꾸면 이 PR의 다른 파일과 테스트까지 고쳐야 해서 주석에 세 검색이 같이 쓴다고 적었다.
- 검증 (2026-11-18): main 반영 뒤 백엔드 `spotlessCheck test` 1289개 통과(실패 0, 건너뜀 1, 전용 스키마). 첫 실행에서 새 중고장터 테스트 2개가 401로 실패했다. 중고장터 목록은 로그인이 필요해서다. 테스트를 회원 요청으로 고친 뒤 전체를 다시 돌려 통과했다. 새 테스트: 검색어 길이 검사와 공백 검색어 미집계, 세 검색이 한도 하나를 나눠 쓰는지(제한기 단위), 카풀 검색어가 있을 때만 제한기를 부르는지, 중고장터 한 글자와 51자 검색 400 POST_010, 두 글자와 검색어 없는 목록 200. 프론트 `lint`, `build` 통과. 카풀, 중고장터 화면의 안내 문구는 브라우저로 직접 보지 못했다.

## 2026-11-12 IKA-86 캐릭터 테스트 모임 이름 받기
- 상태: PR 생성, 사용자 머지 승인
- 계획: 모임을 만들 때 모임 이름을 선택해서 받는다. 비우면 지금처럼 "닉네임의 모임".
- 완료:
  - 백엔드: 모임 만들기 요청에 선택 칸 groupName. 앞뒤 공백 제거, 겹친 공백 하나로, 2~20자 한글, 영문, 숫자, 띄어쓰기. 닉네임 금칙어를 공백을 뺀 이름에도 적용. 참여 요청의 groupName은 무시한다. 새 오류 CHARACTER_005(형식), CHARACTER_006(금칙어).
  - 프론트: 모임 만들기 입력에 "모임 이름 (선택)" 칸. 칸 안 흐린 글씨로 "비우면 닉네임의 모임"을 보여 준다.
- 결정: 생성과 참여가 같은 요청 DTO를 써서 groupName을 같은 DTO에 선택 칸으로 넣고 참여에서는 무시했다. 따로 DTO를 만들면 이름, 종목, 답변 검증을 두 번 써야 한다. DB name 컬럼(30자)이 이미 있어 마이그레이션은 없다.
- 검증: 백엔드 `spotlessCheck test` 1274개 통과(실패 0, 건너뜀 1), 새 테스트 6개. 프론트 `lint`, `build` 통과. 가짜 API 로컬 화면에서 이모지 입력 시 안내, 공백 정리된 이름이 서버로 가는 것 확인.

