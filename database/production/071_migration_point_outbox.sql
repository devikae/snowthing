-- IKA-130 댓글 포인트 적립 요청 outbox (MSA 전환 040의 P6).
-- point_outbox: 적립 대상 댓글이 공개될 때 댓글 변경과 같은 트랜잭션에서 한 행을 쓴다(Transactional Outbox).
--   공개 경로는 세 개다. 새 댓글(보류 아님), 관리자 보류 공개, 작성자가 고쳐서 보류 해제. 비회원 댓글은 쓰지 않는다.
--   event_id는 사건에서 정해지는 이름 기반 UUID(UUID.nameUUIDFromBytes("COMMENT_CREATED:" + comment_id))다.
--   같은 댓글이 공개, 재보류, 재공개를 거쳐도 같은 값이라 uk_point_outbox_event가 두 번째 행을 막는다.
--   메시지 본문(JSON)은 저장하지 않고 컬럼에서 만든다. 댓글 본문, 닉네임, 이메일, IP는 두지 않는다.
--   status: PENDING, PROCESSING, SENT, FAILED. claim_token과 lease_until은 릴레이(P7)의 선점 소유권이다.
--   member 외래 키는 걸지 않는다. 회원 행은 지우지 않고 관련 행을 지우는 탈퇴 방식이라 정합성이 깨지지 않는다.
-- 시각은 KST DATETIME(6)이다.
-- 새 테이블만 만들어 이전 앱 이미지에는 영향이 없다. 앱 배포(ddl-auto validate) 전에 적용한다. 두 번 실행해도 안전하다.
-- 설계: docs/conception/040_msa_transition/01_point_sqs.md 5장
-- 접속 클라이언트의 기본 문자셋과 관계없이 한글 COMMENT가 깨지지 않게 한다.
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS point_outbox (
    outbox_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL COMMENT '메시지 eventId. 사건에서 정해지는 이름 기반 UUID',
    event_type VARCHAR(30) NOT NULL COMMENT 'COMMENT_CREATED',
    member_id BIGINT NOT NULL COMMENT '적립받을 회원',
    comment_id BIGINT NOT NULL COMMENT '적립 근거 댓글',
    occurred_at DATETIME(6) NOT NULL COMMENT '공개된 시각. 하루 상한의 날짜 기준',
    payload_version INT NOT NULL COMMENT '메시지 형식 버전',
    status VARCHAR(20) NOT NULL COMMENT 'PENDING, PROCESSING, SENT, FAILED',
    attempts INT NOT NULL DEFAULT 0,
    due_at DATETIME(6) NOT NULL COMMENT '이 시각부터 선점 대상',
    lease_until DATETIME(6) NULL COMMENT 'PROCESSING 소유 만료 시각',
    claim_token CHAR(36) NULL COMMENT '선점 토큰(UUID)',
    sqs_message_id VARCHAR(100) NULL COMMENT 'SendMessage 응답의 MessageId',
    last_error_code VARCHAR(100) NULL COMMENT '예외 종류 같은 짧은 코드. 본문을 넣지 않는다',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT uk_point_outbox_event UNIQUE (event_id),
    INDEX idx_point_outbox_due (status, due_at, outbox_id),
    CONSTRAINT chk_point_outbox_status CHECK (status IN ('PENDING', 'PROCESSING', 'SENT', 'FAILED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='포인트 이벤트 outbox';
