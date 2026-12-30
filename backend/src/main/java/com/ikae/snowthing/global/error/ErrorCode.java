package com.ikae.snowthing.global.error;

import org.springframework.http.HttpStatus;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

@Getter
@RequiredArgsConstructor
public enum ErrorCode {
    INVALID_CREDENTIALS(HttpStatus.UNAUTHORIZED, "AUTH_001", "이메일 또는 비밀번호가 일치하지 않습니다."),
    // 로그인하지 않은 채 회원 전용 기능을 부를 때. 로그인 실패(AUTH_001)와 문구를 나눈다.
    LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "AUTH_020", "로그인이 필요합니다."),
    ACCESS_DENIED(HttpStatus.FORBIDDEN, "AUTH_002", "해당 작업을 수행할 권한이 없습니다."),
    OAUTH_PROVIDER_UNSUPPORTED(HttpStatus.BAD_REQUEST, "AUTH_003", "지원하지 않는 소셜 로그인 제공자입니다."),
    OAUTH_PROVIDER_NOT_CONFIGURED(
            HttpStatus.SERVICE_UNAVAILABLE, "AUTH_004", "소셜 로그인 설정이 완료되지 않았습니다."),
    OAUTH_STATE_INVALID(
            HttpStatus.BAD_REQUEST, "AUTH_005", "소셜 로그인 인증 상태가 만료되었거나 유효하지 않습니다. 다시 시도해 주세요."),
    OAUTH_AUTHENTICATION_FAILED(
            HttpStatus.UNAUTHORIZED, "AUTH_006", "소셜 로그인 인증에 실패했습니다. 잠시 후 다시 시도해 주세요."),
    OAUTH_EMAIL_REQUIRED(HttpStatus.BAD_REQUEST, "AUTH_007", "소셜 계정의 이메일 제공 동의가 필요합니다."),
    OAUTH_EMAIL_NOT_VERIFIED(
            HttpStatus.BAD_REQUEST, "AUTH_008", "인증되지 않은 소셜 이메일 계정으로는 로그인할 수 없습니다."),
    ACCOUNT_SUSPENDED(HttpStatus.FORBIDDEN, "AUTH_009", "이용이 정지된 계정입니다."),
    ACCOUNT_WITHDRAWN(HttpStatus.FORBIDDEN, "AUTH_010", "탈퇴 처리된 계정입니다."),
    OAUTH_RATE_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "AUTH_011", "소셜 로그인 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    OAUTH_ACCOUNT_LINK_REQUIRED(
            HttpStatus.CONFLICT, "AUTH_012", "이미 가입된 이메일입니다. 기존 로그인 방법을 이용해 주세요."),
    LOGIN_ATTEMPT_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "AUTH_013", "로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    OAUTH_SIGNUP_EXPIRED(HttpStatus.GONE, "AUTH_014", "소셜 가입 유효 시간이 지났습니다. 다시 로그인해 주세요."),
    SOCIAL_ACCOUNT_IN_USE(
            HttpStatus.CONFLICT,
            "AUTH_015",
            "이미 다른 눈팅 계정에서 쓰고 있는 소셜 계정입니다. 이 계정에 연결하려면 그 계정을 먼저 탈퇴해 주세요."),
    SOCIAL_PROVIDER_ALREADY_LINKED(
            HttpStatus.CONFLICT, "AUTH_016", "이미 연결된 로그인 방법입니다. 다른 계정으로 바꾸려면 먼저 연결을 해제해 주세요."),
    SOCIAL_ACCOUNT_NOT_LINKED(HttpStatus.NOT_FOUND, "AUTH_017", "연결되지 않은 소셜 계정입니다."),
    SOCIAL_LAST_LOGIN_METHOD(
            HttpStatus.CONFLICT, "AUTH_018", "마지막 남은 로그인 방법은 해제할 수 없습니다. 다른 로그인 방법을 먼저 연결해 주세요."),
    SOCIAL_LINK_SESSION_MISMATCH(
            HttpStatus.UNAUTHORIZED,
            "AUTH_019",
            "연결을 시작한 계정과 지금 로그인한 계정이 다릅니다. 다시 로그인한 뒤 시도해 주세요."),
    // 비밀번호가 없는 소셜 전용 회원이 로그인한 지 오래되어 소셜 연결 전에 다시 로그인해야 할 때.
    SOCIAL_LINK_REAUTH_REQUIRED(HttpStatus.FORBIDDEN, "AUTH_021", "보안을 위해 다시 로그인한 뒤 연결해 주세요."),
    // IKA-134 서명은 맞지만 만료된 액세스 토큰만 있는 요청. 프론트(T5)는 이 코드일 때만 재발급을 시도한다.
    TOKEN_EXPIRED(HttpStatus.UNAUTHORIZED, "AUTH_022", "로그인 시간이 지났습니다. 다시 로그인해 주세요."),
    // IKA-136 리프레시 토큰 저장소(Redis)에 닿지 못해 재발급이나 비밀번호 변경을 할 수 없을 때.
    TOKEN_STORE_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE, "AUTH_023", "요청을 일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    // IKA-148 앱 로그인. 1회용 코드가 없거나 만료됐거나 이미 쓰였다.
    APP_LOGIN_CODE_INVALID(
            HttpStatus.UNAUTHORIZED, "AUTH_024", "로그인 코드가 만료되었거나 이미 사용되었습니다. 다시 로그인해 주세요."),
    APP_REDIRECT_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "AUTH_025", "허용되지 않은 앱 주소입니다."),
    // 토큰 인증 플래그가 꺼져 있으면 앱에 토큰을 줄 수 없다.
    APP_LOGIN_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AUTH_026", "앱 로그인을 일시적으로 사용할 수 없습니다."),
    APP_WEBVIEW_REQUIRED(HttpStatus.FORBIDDEN, "AUTH_027", "앱에서만 사용할 수 있는 주소입니다."),
    APP_RATE_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "AUTH_030", "로그인 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    // PKCE: 교환 때 code_verifier가 없거나 로그인 시작 때 낸 code_challenge와 맞지 않다.
    APP_PKCE_INVALID(HttpStatus.BAD_REQUEST, "AUTH_028", "로그인 확인 값이 맞지 않습니다. 다시 로그인해 주세요."),
    // PKCE: 앱 로그인을 시작하거나 코드를 받을 때 S256 code_challenge가 없다.
    APP_PKCE_REQUIRED(HttpStatus.BAD_REQUEST, "AUTH_029", "로그인 확인 값이 필요합니다. 앱을 최신으로 업데이트해 주세요."),
    // 다른 앱(파트너) 계정 연결. 클라이언트 ID가 없거나 꺼졌거나 비밀값이 틀렸다.
    PARTNER_CLIENT_INVALID(HttpStatus.UNAUTHORIZED, "AUTH_031", "등록되지 않은 앱이거나 앱 인증 정보가 맞지 않습니다."),
    PARTNER_REDIRECT_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "AUTH_032", "허용되지 않은 앱 주소입니다."),
    // PKCE challenge, state 같은 시작 값이 빠졌거나 형식이 틀렸다.
    PARTNER_REQUEST_INVALID(
            HttpStatus.BAD_REQUEST, "AUTH_033", "연결 요청 값이 올바르지 않습니다. 앱에서 다시 시도해 주세요."),
    PARTNER_REQUEST_EXPIRED(HttpStatus.BAD_REQUEST, "AUTH_034", "연결 요청 시간이 지났습니다. 앱에서 다시 시도해 주세요."),
    // 1회용 코드가 없거나 만료됐거나 이미 쓰였거나, 다른 앱의 코드이거나, code_verifier가 맞지 않다. 이유를 나누지 않는다.
    PARTNER_CODE_INVALID(HttpStatus.BAD_REQUEST, "AUTH_035", "연결 코드가 만료되었거나 이미 사용되었습니다."),
    PARTNER_CONNECTION_NOT_FOUND(HttpStatus.NOT_FOUND, "AUTH_036", "연결된 앱이 아닙니다."),
    PARTNER_RATE_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "AUTH_037", "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    // IKA-234 파트너가 회원 대신 쓰는 API. 연결이 없거나 끊겼거나 탈퇴, 정지한 회원이다. 이유를 나누지 않는다.
    PARTNER_MEMBER_NOT_CONNECTED(
            HttpStatus.FORBIDDEN, "AUTH_038", "눈팅 계정이 연결되어 있지 않습니다. 앱에서 눈팅 계정을 연결해 주세요."),
    // 연결은 있지만 이 기능 동의 전에 연결했다. 다시 연결하면 새 동의 항목으로 바뀐다.
    // IKA-234 후속. 작성자를 가명 ID와 파트너 사용자 키 중 하나만 주지 않았다.
    PARTNER_AUTHOR_INVALID(
            HttpStatus.BAD_REQUEST, "AUTH_040", "snowthingUserId와 partnerUserKey 중 하나만 보내 주세요."),
    // 미연결 사용자 제보를 받지 않는 파트너다(지금은 파우더스만 받는다).
    PARTNER_GUEST_NOT_ALLOWED(HttpStatus.FORBIDDEN, "AUTH_041", "이 앱은 계정을 연결한 사용자만 올릴 수 있습니다."),
    PARTNER_SCOPE_REQUIRED(
            HttpStatus.FORBIDDEN, "AUTH_039", "눈팅 계정 연결을 다시 해 주세요. 설질 제보 올리기 동의가 필요합니다."),
    MEMBER_NOT_FOUND(HttpStatus.NOT_FOUND, "MEMBER_001", "존재하지 않는 회원입니다."),
    MEMBER_SELF_SUSPEND_NOT_ALLOWED(HttpStatus.FORBIDDEN, "MEMBER_010", "자신의 계정은 정지할 수 없습니다."),
    MEMBER_ADMIN_SUSPEND_NOT_ALLOWED(HttpStatus.FORBIDDEN, "MEMBER_011", "관리자 계정은 정지할 수 없습니다."),
    MEMBER_WITHDRAWN_STATUS_LOCKED(HttpStatus.CONFLICT, "MEMBER_012", "탈퇴한 회원의 상태는 바꿀 수 없습니다."),
    ADMIN_ROLE_SELF_REVOKE_NOT_ALLOWED(
            HttpStatus.FORBIDDEN, "MEMBER_013", "자신의 관리자 권한은 해제할 수 없습니다."),
    ADMIN_ROLE_LAST_ADMIN(HttpStatus.CONFLICT, "MEMBER_014", "마지막 남은 관리자는 해제할 수 없습니다."),
    ADMIN_ROLE_INELIGIBLE_MEMBER(
            HttpStatus.CONFLICT, "MEMBER_015", "활동 중인 일반 회원만 관리자로 지정할 수 있습니다."),
    PROFILE_LIMIT_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE, "MEMBER_007", "요청을 일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    PROFILE_CDN_NOT_CONFIGURED(
            HttpStatus.SERVICE_UNAVAILABLE, "FILE_006", "프로필 이미지 캐시 정리 설정이 필요합니다."),
    REGISTRATION_POLICY_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE, "MEMBER_008", "가입 동의 문서를 불러올 수 없습니다."),
    WITHDRAWN_EMAIL_RESTRICTED(
            HttpStatus.CONFLICT, "MEMBER_010", "탈퇴 후 30일이 지나지 않은 이메일은 다시 가입할 수 없습니다."),
    WITHDRAWAL_CONFIRMATION_MISMATCH(HttpStatus.BAD_REQUEST, "MEMBER_011", "확인 문구가 일치하지 않습니다."),
    REGISTRATION_POLICY_CHANGED(
            HttpStatus.CONFLICT, "MEMBER_009", "가입 동의 문서가 변경되었습니다. 새로고침 후 다시 확인해 주세요."),
    CHAT_BOT_BUDGET_EXCEEDED(HttpStatus.TOO_MANY_REQUESTS, "CHAT_010", "봇의 전체 호출 한도에 도달했습니다."),
    CHAT_BOT_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "CHAT_011", "봇 호출 한도를 확인할 수 없습니다."),
    CHAT_BOT_BUSY(HttpStatus.SERVICE_UNAVAILABLE, "CHAT_012", "봇의 대기 요청이 많습니다."),
    CHAT_BOT_REJECTED(HttpStatus.UNPROCESSABLE_ENTITY, "CHAT_013", "봇이 답할 수 없는 질문입니다."),
    CHAT_BOT_FAILED(
            HttpStatus.BAD_GATEWAY, "CHAT_014", "지금은 봇이 답하지 못했고 비슷한 글도 찾지 못했습니다. 잠시 뒤 다시 물어봐 주세요."),
    DUPLICATE_EMAIL(HttpStatus.BAD_REQUEST, "MEMBER_002", "이미 사용 중인 이메일입니다."),
    DUPLICATE_NICKNAME(HttpStatus.BAD_REQUEST, "MEMBER_003", "이미 사용 중인 닉네임입니다."),
    RESERVED_NICKNAME(HttpStatus.BAD_REQUEST, "MEMBER_020", "사용할 수 없는 닉네임입니다."),
    CURRENT_PASSWORD_MISMATCH(HttpStatus.BAD_REQUEST, "MEMBER_004", "현재 비밀번호가 일치하지 않습니다."),
    PASSWORD_CHANGE_UNAVAILABLE(
            HttpStatus.BAD_REQUEST, "MEMBER_005", "소셜 로그인 계정의 비밀번호는 로그인 제공자에서 변경해 주세요."),
    PROFILE_ACTION_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "MEMBER_006", "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    // 횟수 초과(429)가 아니라 서버가 잠시 바쁜 것이라 503이다. 프로필 화면은 429를 "변경 횟수 초과"로 보여 주므로 코드도 나눈다.
    IMAGE_PROCESSING_BUSY(
            HttpStatus.SERVICE_UNAVAILABLE, "FILE_009", "사진 처리 요청이 몰리고 있습니다. 잠시 뒤 다시 시도해 주세요."),
    IMAGE_GLOBAL_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS,
            "FILE_007",
            "전체 업로드 한도에 도달하여 이미지 업로드가 일시적으로 제한됩니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_ALREADY_REGISTERED(HttpStatus.CONFLICT, "EMAIL_001", "이미 가입된 이메일입니다."),
    EMAIL_CODE_FORMAT_INVALID(HttpStatus.BAD_REQUEST, "EMAIL_002", "인증번호는 숫자 6자리여야 합니다."),
    EMAIL_CODE_INVALID(HttpStatus.BAD_REQUEST, "EMAIL_003", "인증번호가 일치하지 않습니다."),
    EMAIL_CODE_EXPIRED(HttpStatus.GONE, "EMAIL_004", "인증번호가 만료되었습니다. 다시 요청해 주세요."),
    EMAIL_ATTEMPT_LIMIT(HttpStatus.TOO_MANY_REQUESTS, "EMAIL_005", "인증번호 입력 횟수를 초과했습니다."),
    EMAIL_SEND_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "EMAIL_006", "인증 메일 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_DELIVERY_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE, "EMAIL_007", "인증 메일을 보내지 못했습니다. 잠시 후 다시 시도해 주세요."),
    EMAIL_TOKEN_INVALID(HttpStatus.BAD_REQUEST, "EMAIL_008", "이메일 인증 정보가 유효하지 않습니다."),
    EMAIL_TOKEN_EXPIRED(HttpStatus.GONE, "EMAIL_009", "이메일 인증이 만료되었거나 이미 사용되었습니다."),
    EMAIL_AVAILABILITY_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "EMAIL_010", "이메일 중복 확인 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    POST_NOT_FOUND(HttpStatus.NOT_FOUND, "POST_001", "존재하지 않거나 삭제된 게시글입니다."),
    POST_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "POST_002", "존재하지 않는 게시판 카테고리입니다."),
    ALREADY_REACTED(HttpStatus.CONFLICT, "POST_003", "이미 추천 또는 비추천 투표를 완료한 게시글입니다."),
    INVALID_ANON_PASSWORD(HttpStatus.FORBIDDEN, "POST_004", "비회원 익명 비밀번호가 일치하지 않습니다."),
    INVALID_PAGE_LIMIT(
            HttpStatus.BAD_REQUEST,
            "POST_005",
            "게시판 조회의 최대 한계선은 100페이지(2,000개 글)까지입니다. 더 이전 글은 검색 기능을 이용해 주세요."),
    ANONYMOUS_POST_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "POST_006", "해당 게시판은 익명 작성을 지원하지 않습니다."),
    INQUIRY_LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "POST_007", "로그인 후 1:1 문의를 이용할 수 있습니다."),
    INQUIRY_CATEGORY_CHANGE_NOT_ALLOWED(
            HttpStatus.BAD_REQUEST, "POST_008", "1:1 문의와 다른 게시판 사이에서는 카테고리를 바꿀 수 없습니다."),
    BOARD_CLOSED(HttpStatus.BAD_REQUEST, "POST_012", "지금은 이 게시판에 글을 쓸 수 없습니다."),
    COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMENT_001", "존재하지 않거나 이미 삭제된 댓글입니다."),
    PARENT_COMMENT_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMENT_002", "존재하지 않는 부모 댓글입니다."),
    INVALID_COMMENT_PARENT(HttpStatus.BAD_REQUEST, "COMMENT_003", "동일한 게시글의 댓글에만 대댓글을 달 수 있습니다."),
    COMMENT_REPLY_LIMIT_EXCEEDED(
            HttpStatus.BAD_REQUEST, "COMMENT_004", "루트 댓글 1개당 작성 가능한 대댓글 수는 최대 100개입니다."),
    NOTIFICATION_NOT_FOUND(HttpStatus.NOT_FOUND, "NOTIFICATION_001", "존재하지 않는 알림입니다."),
    CONTENT_TEMPORARILY_HELD(
            HttpStatus.FORBIDDEN,
            "POST_009",
            "신고 또는 운영 정책에 따라 임시조치된 게시물입니다. 이의가 있으면 manager@snowthing.org로 문의해 주세요."),
    POST_SEARCH_KEYWORD_INVALID(HttpStatus.BAD_REQUEST, "POST_010", "검색어는 2자 이상 50자 이하로 입력해 주세요."),
    POST_SEARCH_RATE_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "POST_011", "검색이 너무 잦습니다. 잠시 후 다시 시도해 주세요."),
    CONTENT_REPORT_TARGET_NOT_FOUND(
            HttpStatus.NOT_FOUND, "CONTENT_REPORT_001", "신고할 대상을 찾을 수 없습니다."),
    CONTENT_REPORT_DUPLICATE(HttpStatus.CONFLICT, "CONTENT_REPORT_002", "이미 신고했습니다."),
    CONTENT_REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "CONTENT_REPORT_003", "존재하지 않는 신고입니다."),
    CONTENT_REPORT_ACTION_INVALID(
            HttpStatus.CONFLICT, "CONTENT_REPORT_004", "현재 상태에서는 할 수 없는 조치입니다."),
    NOTIFICATION_LOGIN_REQUIRED(
            HttpStatus.UNAUTHORIZED, "NOTIFICATION_002", "로그인 후 알림을 확인할 수 있습니다."),
    PUSH_DISABLED(HttpStatus.SERVICE_UNAVAILABLE, "PUSH_001", "휴대폰 알림을 지금은 사용할 수 없습니다."),
    PUSH_SUBSCRIPTION_INVALID(HttpStatus.BAD_REQUEST, "PUSH_002", "지원하지 않는 알림 구독 정보입니다."),
    PUSH_DEVICE_INVALID(HttpStatus.BAD_REQUEST, "PUSH_003", "지원하지 않는 앱 알림 토큰입니다."),
    SCRAP_LOGIN_REQUIRED(HttpStatus.UNAUTHORIZED, "SCRAP_001", "로그인 후 글을 스크랩할 수 있습니다."),
    SCRAP_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "SCRAP_002", "판매글과 카풀 글은 스크랩할 수 없습니다."),
    INVALID_INPUT(HttpStatus.BAD_REQUEST, "COMMON_001", "잘못된 입력값입니다."),
    RESOURCE_NOT_FOUND(HttpStatus.NOT_FOUND, "COMMON_005", "요청한 주소를 찾을 수 없습니다."),
    METHOD_NOT_ALLOWED(HttpStatus.METHOD_NOT_ALLOWED, "COMMON_006", "지원하지 않는 요청 방식입니다."),
    INVALID_PAGE_SIZE(HttpStatus.BAD_REQUEST, "COMMON_002", "페이지 크기는 1 이상 100 이하이어야 합니다."),
    CONTENT_WRITE_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "COMMON_003", "요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    CONTENT_WRITE_LIMIT_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE, "COMMON_004", "요청을 일시적으로 처리할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    MARKET_LISTING_NOT_FOUND(HttpStatus.NOT_FOUND, "MARKET_001", "존재하지 않거나 조회할 수 없는 중고장터 판매글입니다."),
    MARKET_CATEGORY_NOT_FOUND(HttpStatus.NOT_FOUND, "MARKET_002", "존재하지 않는 중고장터 상품 분류입니다."),
    MARKET_CATEGORY_INACTIVE(HttpStatus.BAD_REQUEST, "MARKET_003", "현재 선택할 수 없는 중고장터 상품 분류입니다."),
    MARKET_INVALID_PRICE(HttpStatus.BAD_REQUEST, "MARKET_004", "중고장터 가격과 무료 나눔 설정을 확인해 주세요."),
    MARKET_IMAGE_LIMIT_EXCEEDED(
            HttpStatus.BAD_REQUEST, "MARKET_005", "중고장터 이미지는 최대 10장까지 등록할 수 있습니다."),
    MARKET_LISTING_UPDATE_CONFLICT(
            HttpStatus.CONFLICT, "MARKET_006", "다른 화면에서 판매글이 먼저 수정됐습니다. 최신 내용을 다시 확인해 주세요."),
    MARKET_REACTION_NOT_ALLOWED(
            HttpStatus.BAD_REQUEST, "MARKET_007", "중고장터 판매글은 추천과 비추천을 지원하지 않습니다."),
    MARKET_ANONYMOUS_COMMENT_NOT_ALLOWED(
            HttpStatus.BAD_REQUEST, "MARKET_008", "중고장터 댓글은 익명으로 작성할 수 없습니다."),
    MARKET_INVALID_TRADE_STATUS(HttpStatus.BAD_REQUEST, "MARKET_009", "지원하지 않는 중고장터 거래 상태입니다."),
    MARKET_INVALID_PAGE_SIZE(
            HttpStatus.BAD_REQUEST, "MARKET_010", "중고장터 페이지 크기는 1 이상 50 이하이어야 합니다."),
    MARKET_PAGE_LIMIT_EXCEEDED(
            HttpStatus.BAD_REQUEST, "MARKET_011", "중고장터는 최대 100페이지까지 조회할 수 있습니다."),
    MESSAGE_NOT_FOUND(HttpStatus.NOT_FOUND, "MESSAGE_001", "존재하지 않거나 삭제된 쪽지입니다."),
    MESSAGE_RECEIVER_UNAVAILABLE(HttpStatus.BAD_REQUEST, "MESSAGE_002", "보낼 수 없는 회원입니다."),
    MESSAGE_RECEIVER_BLOCKED(HttpStatus.BAD_REQUEST, "MESSAGE_003", "차단한 회원에게는 보낼 수 없습니다."),
    MESSAGE_SELF_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "MESSAGE_004", "자기 자신에게는 쪽지를 보낼 수 없습니다."),
    MESSAGE_MARKET_RECEIVER_MISMATCH(
            HttpStatus.BAD_REQUEST, "MESSAGE_005", "판매글 작성자에게만 쪽지를 보낼 수 있습니다."),
    MESSAGE_INVALID_PAGE_SIZE(
            HttpStatus.BAD_REQUEST, "MESSAGE_006", "쪽지 페이지 크기는 1 이상 50 이하이어야 합니다."),
    MEMBER_BLOCK_SELF_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "BLOCK_001", "자기 자신은 차단할 수 없습니다."),
    INVALID_CARPOOL_SCHEDULE(HttpStatus.BAD_REQUEST, "CARPOOL_001", "카풀 출발·복귀 일정을 확인해 주세요."),
    INVALID_CARPOOL_VALUE(HttpStatus.BAD_REQUEST, "CARPOOL_002", "카풀 인원·연비·거리·통행료 값을 확인해 주세요."),
    CARPOOL_DETAIL_REQUIRED(HttpStatus.BAD_REQUEST, "CARPOOL_003", "카풀 상세 정보가 필요합니다."),
    ROUTE_CALCULATION_FAILED(
            HttpStatus.BAD_REQUEST, "CARPOOL_004", "경로를 자동 계산하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    FUEL_PRICE_PROVIDER_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
            "CARPOOL_005",
            "현재 유가 정보를 조회할 수 없습니다. 잠시 후 다시 시도해 주세요."),
    ROUTE_PROVIDER_NOT_CONFIGURED(
            HttpStatus.SERVICE_UNAVAILABLE, "CARPOOL_006", "카카오 길찾기 API 설정이 완료되지 않았습니다."),
    FUEL_PRICE_PROVIDER_NOT_CONFIGURED(
            HttpStatus.SERVICE_UNAVAILABLE, "CARPOOL_007", "오피넷 유가 API 설정이 완료되지 않았습니다."),
    CARPOOL_EXTERNAL_API_RATE_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "CARPOOL_008", "경로·장소 조회 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요."),
    FUEL_PRICE_INPUT_REQUIRED(
            HttpStatus.SERVICE_UNAVAILABLE,
            "CARPOOL_009",
            "현재 유가를 조회할 수 없습니다. 리터당 유가를 직접 입력해 주세요."),
    CARPOOL_PAGE_LIMIT_EXCEEDED(
            HttpStatus.BAD_REQUEST, "CARPOOL_010", "카풀 목록은 최대 100페이지까지 조회할 수 있습니다."),
    // 카풀 탑승 확인과 후기 (043)
    CARPOOL_NOT_DEPARTED(HttpStatus.BAD_REQUEST, "CARPOOL_011", "출발 시각이 지난 뒤에 할 수 있습니다."),
    CARPOOL_REVIEW_PERIOD_ENDED(
            HttpStatus.BAD_REQUEST, "CARPOOL_012", "출발 후 30일이 지나 더 이상 남길 수 없습니다."),
    CARPOOL_RIDE_DRIVER_NOT_ALLOWED(
            HttpStatus.BAD_REQUEST, "CARPOOL_013", "모집한 회원은 탑승 확인을 요청할 수 없습니다."),
    CARPOOL_RIDE_ALREADY_REQUESTED(HttpStatus.CONFLICT, "CARPOOL_014", "이미 탑승 확인을 요청했습니다."),
    CARPOOL_RIDE_NOT_FOUND(HttpStatus.NOT_FOUND, "CARPOOL_015", "탑승 확인 요청을 찾을 수 없습니다."),
    CARPOOL_RIDE_CAPACITY_FULL(HttpStatus.CONFLICT, "CARPOOL_016", "모집 인원만큼 이미 탑승을 확정했습니다."),
    CARPOOL_REVIEW_NOT_PARTICIPANT(
            HttpStatus.FORBIDDEN, "CARPOOL_017", "이 카풀을 함께 탄 회원끼리만 후기를 남길 수 있습니다."),
    CARPOOL_REVIEW_SELF_NOT_ALLOWED(HttpStatus.BAD_REQUEST, "CARPOOL_018", "자신에게는 후기를 남길 수 없습니다."),
    CARPOOL_REVIEW_DUPLICATED(HttpStatus.CONFLICT, "CARPOOL_019", "이 회원에게는 이미 후기를 남겼습니다."),
    CARPOOL_REVIEW_INVALID_TAG(HttpStatus.BAD_REQUEST, "CARPOOL_020", "후기에서 고른 좋았던 점을 확인해 주세요."),
    CARPOOL_RIDE_ALREADY_DECIDED(HttpStatus.CONFLICT, "CARPOOL_021", "이미 처리한 탑승 확인 요청입니다."),
    COMMENT_INVALID_PAGE_SIZE(
            HttpStatus.BAD_REQUEST, "COMMENT_005", "댓글 페이지 크기는 1 이상 50 이하이어야 합니다."),
    COMMENT_UPDATE_CONFLICT(
            HttpStatus.CONFLICT, "COMMENT_006", "다른 요청에서 댓글을 먼저 수정했습니다. 최신 댓글을 다시 확인해 주세요."),
    CHAT_EXTERNAL_LINK_FORBIDDEN(
            HttpStatus.BAD_REQUEST, "CHAT_001", "외부 링크 및 메신저 연락처는 전송할 수 없습니다."),
    CHAT_DUPLICATE_MESSAGE(
            HttpStatus.TOO_MANY_REQUESTS, "CHAT_002", "같은 메시지를 짧은 시간에 반복해서 보낼 수 없습니다."),
    CHAT_BURST_RATE_LIMIT(
            HttpStatus.TOO_MANY_REQUESTS, "CHAT_003", "메시지 전송 속도가 너무 빠릅니다. 잠시 후 다시 시도해 주세요."),
    CHAT_MESSAGE_EMPTY(HttpStatus.BAD_REQUEST, "CHAT_004", "공백 메시지는 전송할 수 없습니다."),
    CHAT_MESSAGE_TOO_LONG(HttpStatus.BAD_REQUEST, "CHAT_005", "메시지는 최대 100자까지 작성할 수 있습니다."),
    CHAT_UNAUTHORIZED(HttpStatus.UNAUTHORIZED, "CHAT_006", "로그인 후 라이브톡에 참여할 수 있습니다."),
    CHAT_KILL_SWITCH_ACTIVE(HttpStatus.SERVICE_UNAVAILABLE, "CHAT_007", "현재 라이브톡 점검 중입니다."),
    INVALID_FILE_TYPE(
            HttpStatus.BAD_REQUEST, "FILE_001", "지원하지 않는 파일 형식입니다. JPG, PNG, WEBP 이미지만 업로드 가능합니다."),
    FILE_SIZE_EXCEEDED(HttpStatus.BAD_REQUEST, "FILE_002", "파일 크기는 최대 5MB까지 업로드 가능합니다."),
    FILE_NOT_FOUND(HttpStatus.NOT_FOUND, "FILE_003", "존재하지 않는 파일입니다."),
    FILE_UPLOAD_FAILED(HttpStatus.INTERNAL_SERVER_ERROR, "FILE_004", "파일 업로드에 실패했습니다."),
    INLINE_IMAGE_NOT_ALLOWED(
            HttpStatus.BAD_REQUEST, "FILE_008", "본문에 사진을 직접 넣을 수 없습니다. 사진은 로그인 후 올려 주세요."),
    IMAGE_DIMENSIONS_EXCEEDED(
            HttpStatus.BAD_REQUEST, "FILE_005", "이미지는 한 변 10,000px, 총 2,500만 화소 이하로 줄여 주세요."),
    RESORT_NOT_FOUND(HttpStatus.NOT_FOUND, "RESORT_001", "존재하지 않거나 비활성화된 리조트입니다."),
    SLOPE_NOT_FOUND(HttpStatus.NOT_FOUND, "SLOPE_001", "존재하지 않는 슬로프입니다."),
    INVALID_RESORT_REPORT_CONTENT(
            HttpStatus.BAD_REQUEST, "REPORT_001", "설질 제보 내용은 1자 이상 100자 이하여야 합니다."),
    RESORT_REPORT_NOT_FOUND(HttpStatus.NOT_FOUND, "REPORT_002", "존재하지 않거나 확인할 수 없는 설질 제보입니다."),
    RESORT_REPORT_DAILY_LIMIT_EXCEEDED(
            HttpStatus.TOO_MANY_REQUESTS, "REPORT_003", "설질 제보는 하루에 최대 5개까지 작성할 수 있습니다."),
    RESORT_REPORT_SEASON_CLOSED(
            HttpStatus.FORBIDDEN, "REPORT_004", "설질 제보는 10월부터 다음 해 4월까지만 작성할 수 있습니다."),
    RESORT_REPORT_PAGE_LIMIT_EXCEEDED(
            HttpStatus.BAD_REQUEST, "REPORT_005", "설질 제보는 최대 100페이지까지 조회할 수 있습니다."),
    RESORT_REPORT_INVALID_PUBLIC_LIMIT(
            HttpStatus.BAD_REQUEST, "REPORT_007", "설질 제보 공개 조회 개수는 1 이상 20 이하이어야 합니다."),
    RESORT_REPORT_INVALID_PAGE_SIZE(
            HttpStatus.BAD_REQUEST, "REPORT_006", "설질 제보 페이지 크기는 1 이상 100 이하이어야 합니다."),
    SEARCH_INVALID_REQUEST(
            HttpStatus.BAD_REQUEST,
            "SEARCH_001",
            "검색어는 2자 이상 100자 이하, 결과 수는 1 이상 20 이하, 근거 ID와 해시는 정해진 형식이어야 합니다."),
    SEARCH_MODE_UNAVAILABLE(
            HttpStatus.CONFLICT, "SEARCH_002", "요청한 검색 방식(의미 검색 또는 재정렬)이 이 서버에서 꺼져 있습니다."),
    SEARCH_PROVIDER_FAILED(
            HttpStatus.SERVICE_UNAVAILABLE,
            "SEARCH_003",
            "의미 검색 제공자를 호출하지 못했습니다. 잠시 후 다시 시도해 주세요."),
    EVIDENCE_NOT_FOUND(HttpStatus.NOT_FOUND, "EVIDENCE_001", "존재하지 않거나 볼 수 없는 근거입니다."),
    EVIDENCE_HASH_MISMATCH(HttpStatus.CONFLICT, "EVIDENCE_002", "근거 원문이 검색 이후 바뀌었습니다. 다시 검색해 주세요."),
    API_TOKEN_INVALID(HttpStatus.UNAUTHORIZED, "API_TOKEN_001", "유효하지 않거나 만료되었거나 폐기된 API 토큰입니다."),
    API_TOKEN_NOT_FOUND(HttpStatus.NOT_FOUND, "API_TOKEN_002", "존재하지 않는 API 토큰입니다."),
    API_TOKEN_INVALID_REQUEST(
            HttpStatus.BAD_REQUEST,
            "API_TOKEN_003",
            "토큰 이름은 1자 이상 50자 이하, 범위는 READ 또는 DRAFT, 만료 기간은 1일 이상 30일 이하여야 합니다."),
    API_TOKEN_LIMIT_EXCEEDED(
            HttpStatus.CONFLICT, "API_TOKEN_004", "사용 중인 API 토큰은 최대 10개까지 만들 수 있습니다."),
    ANSWER_DRAFT_NOT_FOUND(HttpStatus.NOT_FOUND, "DRAFT_001", "존재하지 않는 답변 초안입니다."),
    ANSWER_DRAFT_INVALID_REQUEST(
            HttpStatus.BAD_REQUEST,
            "DRAFT_002",
            "대상 게시글 ID, 본문(1자 이상 1,000자 이하), 근거(1개 이상 20개 이하, 중복 없음, 해시 필수), 멱등성 키 형식을 확인해 주세요."),
    ANSWER_DRAFT_TARGET_NOT_FOUND(HttpStatus.NOT_FOUND, "DRAFT_003", "답변 대상 게시글이 없거나 볼 수 없습니다."),
    ANSWER_DRAFT_IDEMPOTENCY_CONFLICT(
            HttpStatus.CONFLICT, "DRAFT_004", "같은 멱등성 키로 다른 내용의 초안이 이미 저장되어 있습니다."),
    ANSWER_DRAFT_INVALID_STATUS(HttpStatus.CONFLICT, "DRAFT_005", "현재 초안 상태에서는 할 수 없는 작업입니다."),
    ANSWER_DRAFT_PUBLISH_DISABLED(HttpStatus.FORBIDDEN, "DRAFT_006", "답변 게시 기능이 꺼져 있습니다."),
    ANSWER_DRAFT_TARGET_UNAVAILABLE(
            HttpStatus.CONFLICT, "DRAFT_007", "대상 게시글이 삭제되었거나 볼 수 없게 되어 게시할 수 없습니다."),
    ANSWER_DRAFT_TARGET_CHANGED(
            HttpStatus.CONFLICT, "DRAFT_008", "승인 이후 대상 게시글이 수정되었습니다. 다시 검토해 주세요."),
    ANSWER_DRAFT_EVIDENCE_CHANGED(
            HttpStatus.CONFLICT, "DRAFT_009", "초안 저장 이후 근거 원문이 바뀌었거나 볼 수 없게 되었습니다."),
    ANSWER_DRAFT_APPROVER_INVALID(
            HttpStatus.CONFLICT, "DRAFT_010", "승인한 회원이 더 이상 활성 관리자가 아니어서 게시할 수 없습니다."),
    ANSWER_DRAFT_UPDATE_CONFLICT(
            HttpStatus.CONFLICT, "DRAFT_011", "다른 요청이 초안을 먼저 바꿨습니다. 새로고침 후 다시 시도해 주세요."),
    ANSWER_DRAFT_TOO_MANY_PENDING(
            HttpStatus.TOO_MANY_REQUESTS,
            "DRAFT_012",
            "검토 대기 초안이 너무 많습니다. 기존 초안을 처리한 뒤 다시 저장해 주세요."),

    // 스키장 캐릭터 테스트 (036)
    CHARACTER_GROUP_NOT_FOUND(HttpStatus.NOT_FOUND, "CHARACTER_001", "존재하지 않는 모임이거나 볼 수 없습니다."),
    CHARACTER_GROUP_FULL(HttpStatus.CONFLICT, "CHARACTER_002", "모임 인원이 가득 찼습니다."),
    CHARACTER_NICKNAME_DUPLICATED(
            HttpStatus.CONFLICT, "CHARACTER_003", "이 모임에서 이미 쓰는 이름입니다. 다른 이름을 입력해 주세요."),
    CHARACTER_NICKNAME_FORBIDDEN(HttpStatus.BAD_REQUEST, "CHARACTER_004", "쓸 수 없는 이름입니다."),
    CHARACTER_GROUP_NAME_INVALID(
            HttpStatus.BAD_REQUEST,
            "CHARACTER_005",
            "모임 이름은 2자 이상 20자 이하의 한글, 영문, 숫자, 띄어쓰기로 입력해 주세요."),
    CHARACTER_GROUP_NAME_FORBIDDEN(HttpStatus.BAD_REQUEST, "CHARACTER_006", "쓸 수 없는 모임 이름입니다."),

    // 시즌 방문 기록과 결산 공유 (044)
    SEASON_VISIT_DUPLICATED(
            HttpStatus.CONFLICT, "SEASON_001", "이 날짜에는 이미 기록이 있습니다. 기존 기록을 지운 뒤 다시 남겨 주세요."),
    SEASON_VISIT_FUTURE_DATE(HttpStatus.BAD_REQUEST, "SEASON_002", "오늘 이후 날짜는 기록할 수 없습니다."),
    SEASON_VISIT_OUT_OF_SEASON(
            HttpStatus.BAD_REQUEST, "SEASON_003", "시즌 기간(11월 1일부터 4월 30일까지)의 날짜만 기록할 수 있습니다."),
    SEASON_VISIT_TOO_OLD(HttpStatus.BAD_REQUEST, "SEASON_004", "지난 시즌까지만 기록할 수 있습니다."),
    SEASON_VISIT_NOT_FOUND(HttpStatus.NOT_FOUND, "SEASON_005", "이 날짜에 남긴 기록이 없습니다."),
    SEASON_INVALID(HttpStatus.BAD_REQUEST, "SEASON_006", "볼 수 없는 시즌입니다."),
    SEASON_SHARE_NOT_FOUND(HttpStatus.NOT_FOUND, "SEASON_007", "공유가 꺼져 있거나 없는 시즌 결산입니다."),

    // 작성 API Idempotency-Key (032)
    IDEMPOTENCY_KEY_INVALID(
            HttpStatus.BAD_REQUEST, "IDEMPOTENCY_001", "Idempotency-Key 헤더는 UUID 형식이어야 합니다."),
    IDEMPOTENCY_KEY_REUSED(
            HttpStatus.CONFLICT,
            "IDEMPOTENCY_002",
            "같은 요청 키로 다른 내용이 이미 등록됐습니다. 새로고침 후 다시 작성해 주세요."),

    // 관리자 운영 제어 (047)
    CHAT_IP_BANNED(HttpStatus.FORBIDDEN, "CHAT_008", "차단된 IP입니다. 라이브톡에 참여할 수 없습니다."),
    CHAT_ANONYMOUS_DISABLED(HttpStatus.FORBIDDEN, "CHAT_009", "현재 비로그인 사용자의 라이브톡 발신이 제한되어 있습니다."),
    CONFIG_NOT_FOUND(HttpStatus.NOT_FOUND, "ADMIN_001", "존재하지 않는 시스템 설정입니다."),
    BANNER_NOT_FOUND(HttpStatus.NOT_FOUND, "ADMIN_002", "존재하지 않는 배너입니다."),

    // 개장일 관리 (052)
    SEASON_OPENING_RESORT_MISMATCH(
            HttpStatus.BAD_REQUEST, "ADMIN_003", "리조트 목록이 저장된 목록과 다릅니다. 새로고침한 뒤 다시 저장해 주세요."),
    SEASON_OPENING_ORDER_DUPLICATED(HttpStatus.BAD_REQUEST, "ADMIN_004", "배너 순서가 겹칩니다."),
    SEASON_OPENING_DATE_REQUIRED(HttpStatus.BAD_REQUEST, "ADMIN_005", "배너에 넣을 리조트는 개장일이 있어야 합니다."),
    SEASON_OPENING_DATE_OUT_OF_RANGE(
            HttpStatus.BAD_REQUEST, "ADMIN_006", "개장일은 2020년부터 2100년 사이로 입력해 주세요."),

    // 금칙어 보류와 IP 대역 차단 (060, IKA-96). 차단된 작성은 차단 여부나 대역을 알려 주지 않는다.
    WRITE_NOT_ALLOWED(HttpStatus.FORBIDDEN, "COMMON_007", "지금은 글을 쓸 수 없습니다. 잠시 후 다시 시도해 주세요."),
    IP_BAN_INVALID_RANGE(
            HttpStatus.BAD_REQUEST,
            "ADMIN_007",
            "IP 주소나 대역 형식이 맞지 않습니다. 예: 1.2.3.4, 1.2.3.0/24, 2001:db8:1:2::/64"),
    IP_BAN_RANGE_TOO_WIDE(
            HttpStatus.BAD_REQUEST,
            "ADMIN_008",
            "대역이 너무 넓습니다. IPv4는 /16 이상, IPv6은 /32 이상으로 입력해 주세요."),
    BANNED_WORD_INVALID(
            HttpStatus.BAD_REQUEST, "ADMIN_009", "금칙어는 기호와 공백을 뺀 글자가 2자 이상 50자 이하여야 합니다."),
    BANNED_WORD_DUPLICATED(HttpStatus.CONFLICT, "ADMIN_010", "이미 등록된 금칙어입니다."),
    BANNED_WORD_NOT_FOUND(HttpStatus.NOT_FOUND, "ADMIN_011", "존재하지 않는 금칙어입니다."),
    FILTER_HOLD_NOT_FOUND(HttpStatus.NOT_FOUND, "ADMIN_012", "이미 처리했거나 존재하지 않는 보류 항목입니다."),
    MODERATION_NOT_FOUND(HttpStatus.NOT_FOUND, "ADMIN_013", "이미 처리했거나 존재하지 않는 검토 항목입니다."),

    // 게시판 관리 (064, IKA-114)
    BOARD_CODE_INVALID(
            HttpStatus.BAD_REQUEST, "ADMIN_014", "게시판 코드는 영문 대문자로 시작하는 영문 대문자, 숫자, 밑줄 2~20자입니다."),
    BOARD_CODE_DUPLICATED(HttpStatus.CONFLICT, "ADMIN_015", "이미 쓰였거나 쓸 수 없는 게시판 코드입니다."),
    BOARD_RULE_INVALID(HttpStatus.BAD_REQUEST, "ADMIN_016", "비회원도 쓰는 게시판은 항상 익명이어야 합니다."),
    BOARD_NOT_MANAGED(HttpStatus.NOT_FOUND, "ADMIN_017", "관리할 수 없는 게시판입니다."),
    // 도트 아바타 (080)
    AVATAR_ITEM_INVALID(HttpStatus.BAD_REQUEST, "AVATAR_001", "선택할 수 없는 아바타 아이템이 있습니다."),
    AVATAR_ITEM_LOCKED(HttpStatus.BAD_REQUEST, "AVATAR_002", "아직 해금하지 않은 아바타 아이템이 있습니다."),
    AVATAR_NOT_FOUND(HttpStatus.NOT_FOUND, "AVATAR_003", "저장된 아바타가 없습니다."),

    // 리프트와 슬로프 운행 상태 (082, IKA-233)
    RESORT_OPERATION_TARGET_INVALID(
            HttpStatus.BAD_REQUEST,
            "ADMIN_018",
            "이 리조트에 없는 리프트나 슬로프가 있거나 같은 대상이 두 번 들어 있습니다. 새로고침한 뒤 다시 저장해 주세요."),

    // 선착순 이벤트 (IKA-231)
    FIRST_COME_EVENT_NOT_FOUND(HttpStatus.NOT_FOUND, "FIRST_COME_001", "존재하지 않는 선착순 이벤트입니다."),
    FIRST_COME_NOT_OPEN(HttpStatus.CONFLICT, "FIRST_COME_002", "아직 신청을 받지 않는 이벤트입니다."),
    FIRST_COME_CLOSED(HttpStatus.CONFLICT, "FIRST_COME_003", "신청이 끝난 이벤트입니다."),
    FIRST_COME_UNAVAILABLE(
            HttpStatus.SERVICE_UNAVAILABLE,
            "FIRST_COME_004",
            "지금은 선착순 신청을 받을 수 없습니다. 잠시 후 다시 시도해 주세요."),
    FIRST_COME_INVALID(
            HttpStatus.BAD_REQUEST,
            "FIRST_COME_005",
            "정원은 1~10000명, 시작은 마감보다 앞서고, 가입 기준 시각은 시작보다 늦을 수 없습니다."),
    FIRST_COME_NOT_ELIGIBLE(
            HttpStatus.FORBIDDEN, "FIRST_COME_006", "이벤트 공지 뒤에 가입한 계정은 신청할 수 없습니다."),

    // AI 답변 (IKA-236)
    AI_ANSWER_INVALID_REQUEST(
            HttpStatus.BAD_REQUEST,
            "AI_ANSWER_001",
            "질문은 2자 이상 100자 이하, 범위는 PUBLIC 또는 MINE이어야 합니다."),
    AI_ANSWER_FORBIDDEN(HttpStatus.FORBIDDEN, "AI_ANSWER_002", "지금은 AI 답변을 쓸 수 없는 계정입니다."),
    AI_ANSWER_LIMIT_EXCEEDED(
            HttpStatus.TOO_MANY_REQUESTS, "AI_ANSWER_003", "오늘 쓸 수 있는 AI 질문을 모두 썼습니다."),
    AI_ANSWER_UNAVAILABLE(HttpStatus.SERVICE_UNAVAILABLE, "AI_ANSWER_004", "지금은 AI 답변을 쓸 수 없습니다."),

    INTERNAL_SERVER_ERROR(HttpStatus.INTERNAL_SERVER_ERROR, "SERVER_001", "서버 내부 오류가 발생했습니다.");

    private final HttpStatus status;
    private final String code;
    private final String message;
}
