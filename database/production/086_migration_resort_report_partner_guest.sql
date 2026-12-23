-- IKA-234 후속. 파우더스에서 눈팅 계정을 연결하지 않은 사용자의 설질 제보도 남긴다(주인 결정 2026-12-23).
-- 이 제보는 눈팅 회원이 아니므로 member_id가 NULL이고, 화면에는 "파우더스 사용자"로 보인다.
--   source: 제보 출처. SNOWTHING(눈팅 회원, 웹이나 연결 회원의 파트너 쓰기), POWDERS(파우더스 미연결 사용자).
--   partner_user_key: 파트너가 보낸 사용자 키(파트너 쪽 사용자 ID의 해시). 원래 ID는 받지 않는다. 대소문자를 구분한다(utf8mb4_bin).
--   resort_report_guest_quota: 키별 하루 제보 수. (출처, 키, KST 날짜) 한 행을 조건부 UPDATE로 올려 같은 키의 동시 요청을 줄 세운다.
--   content_moderation.partner_author_key: 회원이 없는 제보의 작성자(출처:키). 자동 검수 중복 규칙이 같은 사용자를 묶는다.
--   chk_resort_report_partner_key: SNOWTHING은 키가 없고 POWDERS는 키가 있다. member_id는 ON DELETE CASCADE 외래 키라
--   MySQL CHECK에 넣을 수 없어(오류 3823) 회원 유무는 애플리케이션(ResortReport 생성자)이 지킨다.
-- 실행 순서: 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다.
--   이전 애플리케이션은 member_id NULL 행을 만들지 않고, 새 컬럼은 기본값이 있어 이전 애플리케이션과도 호환된다.
--   단, POWDERS 행이 생긴 뒤 이전 애플리케이션으로 되돌리면 그 행을 읽는 조회(JOIN FETCH)에서 빠진다(오류는 아님).
-- 번호: 다른 작업이 같은 번호를 먼저 머지하면 다음 번호로 바꾼다.
-- 여러 번 실행해도 안전하다 (표는 IF NOT EXISTS, 컬럼, 인덱스, CHECK는 있는지 확인한 뒤 더한다).
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `resort_report_guest_quota` (
    `source` VARCHAR(20) NOT NULL COMMENT '제보 출처 (POWDERS)',
    `partner_user_key` VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '파트너 사용자 키',
    `quota_date` DATE NOT NULL COMMENT 'KST 날짜',
    `report_count` INT NOT NULL COMMENT '그날 잡은 제보 수',
    PRIMARY KEY (`source`, `partner_user_key`, `quota_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='파트너 미연결 사용자 하루 제보 수';

DELIMITER $$

DROP PROCEDURE IF EXISTS `apply_086_resort_report_partner_guest`$$
CREATE PROCEDURE `apply_086_resort_report_partner_guest`()
BEGIN
    IF EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'resort_report'
          AND column_name = 'member_id'
          AND is_nullable = 'NO'
    ) THEN
        ALTER TABLE `resort_report`
            MODIFY COLUMN `member_id` BIGINT NULL COMMENT '작성 회원. 파트너 미연결 사용자(source가 POWDERS)면 NULL';
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'resort_report'
          AND column_name = 'source'
    ) THEN
        ALTER TABLE `resort_report`
            ADD COLUMN `source` VARCHAR(20) NOT NULL DEFAULT 'SNOWTHING'
                COMMENT '제보 출처 (SNOWTHING, POWDERS)',
            ADD COLUMN `partner_user_key` VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL
                COMMENT '파트너 사용자 키(파트너 쪽 사용자 ID의 해시). source가 POWDERS일 때만',
            ALGORITHM=INSTANT;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.statistics
        WHERE table_schema = DATABASE()
          AND table_name = 'resort_report'
          AND index_name = 'idx_resort_report_partner_key_created'
    ) THEN
        CREATE INDEX `idx_resort_report_partner_key_created`
            ON `resort_report` (`partner_user_key`, `created_at`);
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'content_moderation'
          AND column_name = 'partner_author_key'
    ) THEN
        ALTER TABLE `content_moderation`
            ADD COLUMN `partner_author_key` VARCHAR(90) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NULL
                COMMENT '회원이 없는 파트너 사용자 제보의 작성자(출처:키)',
            ALGORITHM=INSTANT;
    END IF;

    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.table_constraints
        WHERE table_schema = DATABASE()
          AND table_name = 'resort_report'
          AND constraint_name = 'chk_resort_report_partner_key'
    ) THEN
        ALTER TABLE `resort_report`
            ADD CONSTRAINT `chk_resort_report_partner_key` CHECK (
                (`source` = 'SNOWTHING' AND `partner_user_key` IS NULL)
                OR (`source` = 'POWDERS' AND `partner_user_key` IS NOT NULL)
            );
    END IF;
END$$

DELIMITER ;

CALL `apply_086_resort_report_partner_guest`();
DROP PROCEDURE IF EXISTS `apply_086_resort_report_partner_guest`;
