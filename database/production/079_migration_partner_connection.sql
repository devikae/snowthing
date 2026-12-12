-- 다른 앱(파트너) 계정 연결. 첫 파트너는 파우더스다.
-- partner_connection: 회원이 파트너에 동의한 기록. 회원과 클라이언트 한 쌍이 한 행이다.
--   subject는 파트너에 주는 가명 ID다. HMAC-SHA256(가명 비밀값, member_id + ":" + client_id)를 base64url(43자)로 쓴다.
--   처음 동의할 때 한 번 만들어 저장하고 이후 그 값을 그대로 준다. 비밀값을 바꿔도 이미 연결된 회원의 ID는 바뀌지 않는다.
--   base64url은 대소문자를 구분하므로 utf8mb4_bin으로 비교한다.
--   scope는 동의한 항목(공백으로 나눔)이다. 지금은 'nickname member_id' 하나다.
--   연결을 끊거나 탈퇴하면 행을 지우지 않고 revoked_at, revoke_reason(USER, WITHDRAWN)을 채운다. 다시 동의하면 비운다.
-- partner_webhook_outbox: 파트너에 보낼 알림. 탈퇴, 연결 해제와 같은 트랜잭션에서 한 행을 쓴다(Transactional Outbox).
--   event_type: MEMBER_DELETED(탈퇴), CONNECTION_REVOKED(연결 해제). 둘 다 같은 주소로
--   {snowthingUserId, event, connectedAt}을 보낸다.
--   connected_at은 끊은 연결의 동의 시각(partner_connection.consented_at)이다. 파트너는 자기가 가진 연결의 connectedAt보다
--   오래된 알림을 무시해, 다시 연결한 뒤 늦게 도착한 이전 해제 알림이 새 연결을 끊지 않게 한다.
--   status: PENDING, PROCESSING, SENT, FAILED. claim_token과 lease_until은 워커의 선점 소유권이다(point_outbox와 같은 방식).
-- 시각은 KST DATETIME(6)이다.
-- 새 테이블만 만들어 이전 앱 이미지에는 영향이 없다. 앱 배포(ddl-auto validate) 전에 적용한다. 두 번 실행해도 안전하다.
-- 접속 클라이언트의 기본 문자셋과 관계없이 한글 COMMENT가 깨지지 않게 한다.
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS partner_connection (
    partner_connection_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL COMMENT '동의한 회원',
    client_id VARCHAR(50) NOT NULL COMMENT '파트너 클라이언트 ID(설정 파일)',
    subject VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '파트너별 가명 ID',
    scope VARCHAR(100) NOT NULL COMMENT '동의한 항목',
    consented_at DATETIME(6) NOT NULL COMMENT '마지막으로 동의한 시각',
    revoked_at DATETIME(6) NULL COMMENT '연결을 끊은 시각. NULL이면 연결 중',
    revoke_reason VARCHAR(20) NULL COMMENT 'USER, WITHDRAWN',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_partner_connection_member_client UNIQUE (member_id, client_id),
    CONSTRAINT uk_partner_connection_subject UNIQUE (client_id, subject),
    CONSTRAINT fk_partner_connection_member FOREIGN KEY (member_id) REFERENCES member (member_id),
    INDEX idx_partner_connection_member (member_id, revoked_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='파트너 앱 연결 동의';

CREATE TABLE IF NOT EXISTS partner_webhook_outbox (
    outbox_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL COMMENT '알림 ID(UUID). X-Snowthing-Event-Id 헤더로 보낸다',
    client_id VARCHAR(50) NOT NULL COMMENT '받을 파트너',
    event_type VARCHAR(30) NOT NULL COMMENT 'MEMBER_DELETED, CONNECTION_REVOKED',
    subject VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '파트너별 가명 ID',
    connected_at DATETIME(6) NOT NULL COMMENT '끊은 연결의 동의 시각. 알림 본문 connectedAt',
    status VARCHAR(20) NOT NULL COMMENT 'PENDING, PROCESSING, SENT, FAILED',
    attempts INT NOT NULL DEFAULT 0,
    due_at DATETIME(6) NOT NULL COMMENT '이 시각부터 선점 대상',
    lease_until DATETIME(6) NULL COMMENT 'PROCESSING 소유 만료 시각',
    claim_token CHAR(36) NULL COMMENT '선점 토큰(UUID)',
    last_error_code VARCHAR(100) NULL COMMENT 'HTTP 상태나 예외 종류 같은 짧은 코드',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_partner_webhook_outbox_event UNIQUE (event_id),
    INDEX idx_partner_webhook_outbox_due (status, due_at, outbox_id),
    CONSTRAINT chk_partner_webhook_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='파트너 알림 outbox';
