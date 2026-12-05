-- 포인트 스키마(snowthing_point) 첫 마이그레이션. MSA 전환 P4(IKA-129), 설계는 docs/conception/040_msa_transition/01_point_sqs.md 2장.
-- 메인 DB와 번호 체계가 따로다. 같은 러너(scripts/run-production-migrations.sh)를 이 폴더와 포인트 스키마로 한 번 더 부른다(결정 D-4).
-- 메인 스키마의 표를 참조하지 않으므로 외래 키가 없다. member_id는 메인 DB member.member_id 값을 그대로 쓴다.
-- 여러 번 실행해도 안전하다 (CREATE TABLE IF NOT EXISTS만 쓴다).
SET NAMES utf8mb4;

-- 회원별 잔액. 내역 합계의 캐시다. 조회마다 합계를 내지 않으려고 따로 둔다.
CREATE TABLE IF NOT EXISTS point_account (
    member_id BIGINT NOT NULL PRIMARY KEY COMMENT '메인 DB member.member_id',
    balance BIGINT NOT NULL DEFAULT 0,
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT chk_point_account_balance CHECK (balance >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='회원별 포인트 잔액';

-- 적립 내역. event_id UNIQUE가 중복 적립 방지의 근거다. 하루 상한에 걸린 이벤트도 amount 0으로 남긴다.
CREATE TABLE IF NOT EXISTS point_history (
    history_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    event_id CHAR(36) NOT NULL COMMENT '메시지 eventId. 중복 적립 방지의 근거',
    member_id BIGINT NOT NULL,
    reason VARCHAR(30) NOT NULL COMMENT 'COMMENT_CREATED 등',
    amount INT NOT NULL COMMENT '실제 반영한 점수. 하루 상한에 걸리면 0',
    source_type VARCHAR(20) NOT NULL COMMENT 'COMMENT',
    source_id BIGINT NOT NULL COMMENT 'comment_id',
    accrual_date DATE NOT NULL COMMENT 'occurredAt의 KST 날짜. 하루 상한 기준',
    occurred_at DATETIME(6) NOT NULL COMMENT '백엔드에서 사건이 일어난 시각(KST)',
    created_at DATETIME(6) NOT NULL COMMENT '포인트 서비스가 처리한 시각(KST)',
    CONSTRAINT uk_point_history_event UNIQUE (event_id),
    INDEX idx_point_history_member (member_id, history_id),
    INDEX idx_point_history_member_date (member_id, accrual_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='포인트 적립 내역';

-- 회원별 하루 적립 합계. 하루 상한을 조건부 UPDATE의 영향 행 수로 판정하려고 둔다(설계 3장 동시성).
CREATE TABLE IF NOT EXISTS point_daily_accrual (
    member_id BIGINT NOT NULL,
    accrual_date DATE NOT NULL COMMENT 'occurredAt의 KST 날짜',
    earned INT NOT NULL DEFAULT 0 COMMENT '그날 실제로 적립한 점수 합계',
    PRIMARY KEY (member_id, accrual_date)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='회원별 하루 적립 합계';
