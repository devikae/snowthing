-- IKA-233 국내 리프트와 슬로프 운행 상태(관리자 입력). 설계: docs/conception/047_lift_slope_operation/01_design.md
-- 1) lift: 리조트별 리프트 목록. 지금까지 리프트는 slope.lift_name(쉼표 구분 문자열)에만 있었다.
--    국내 리조트의 slope.lift_name을 쪼개 처음 나온 슬로프 순서대로 넣는다. 리프트 추가와 삭제는 화면에서 하지 않고 마이그레이션으로 한다.
-- 2) facility_operation: 리프트, 슬로프 한 개당 현재 운행 상태 한 줄. 관리자가 처음 바꿀 때 생긴다. 줄이 없으면 미입력(UNKNOWN)이다.
--    facility_type + facility_id로 lift_id 또는 slope_id를 가리킨다. 두 표를 가리켜 FK는 두지 않고 애플리케이션이 리조트 소속을 확인한다.
--    상태: OPEN(운행), PREPARING(준비 중), CLOSED(운휴). night_status가 NULL이면 야간 정보를 넣지 않은 것이다.
-- 3) facility_operation_history: 바뀔 때마다 바뀐 뒤 값을 한 줄씩 쌓는다. 지우지 않는다.
-- 시각은 KST DATETIME(6)이다. 수정한 관리자는 member_id로 둔다(공개 API로 내보내지 않는다).
-- 실행 순서: 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다(ddl-auto validate). 새 표만 만들어 이전 애플리케이션과 호환된다.
-- 여러 번 실행해도 안전하다 (IF NOT EXISTS, INSERT IGNORE). MySQL 8의 JSON_TABLE을 쓴다.
SET NAMES utf8mb4;


CREATE TABLE IF NOT EXISTS `lift` (
    `lift_id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `resort_id` BIGINT NOT NULL COMMENT '리조트 ID',
    `name` VARCHAR(100) NOT NULL COMMENT '리프트 이름 (slope.lift_name과 같은 표기)',
    `display_order` INT NOT NULL COMMENT '리조트 안 표시 순서',
    `created_at` DATETIME(6) NOT NULL,
    `updated_at` DATETIME(6) NOT NULL,
    UNIQUE KEY `uk_lift_resort_name` (`resort_id`, `name`),
    KEY `idx_lift_resort_order` (`resort_id`, `display_order`, `lift_id`),
    CONSTRAINT `fk_lift_resort` FOREIGN KEY (`resort_id`) REFERENCES `resort` (`resort_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='리조트 리프트 목록';

CREATE TABLE IF NOT EXISTS `facility_operation` (
    `facility_operation_id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `resort_id` BIGINT NOT NULL COMMENT '리조트 ID',
    `facility_type` VARCHAR(10) NOT NULL COMMENT 'LIFT, SLOPE',
    `facility_id` BIGINT NOT NULL COMMENT 'lift_id 또는 slope_id',
    `day_status` VARCHAR(20) NOT NULL COMMENT '주간 상태 (OPEN, PREPARING, CLOSED)',
    `night_status` VARCHAR(20) NULL COMMENT '야간 상태. NULL이면 넣지 않음',
    `reason` VARCHAR(100) NULL COMMENT '사유 (바람, 정비 등). 선택',
    `updated_at` DATETIME(6) NOT NULL COMMENT '마지막 수정 시각 (KST)',
    `updated_by_member_id` BIGINT NULL COMMENT '마지막으로 바꾼 관리자',
    UNIQUE KEY `uk_facility_operation_target` (`facility_type`, `facility_id`),
    KEY `idx_facility_operation_resort` (`resort_id`),
    CONSTRAINT `fk_facility_operation_resort` FOREIGN KEY (`resort_id`) REFERENCES `resort` (`resort_id`),
    CONSTRAINT `chk_facility_operation_type` CHECK (`facility_type` IN ('LIFT', 'SLOPE')),
    CONSTRAINT `chk_facility_operation_day` CHECK (`day_status` IN ('OPEN', 'PREPARING', 'CLOSED')),
    CONSTRAINT `chk_facility_operation_night` CHECK (`night_status` IS NULL OR `night_status` IN ('OPEN', 'PREPARING', 'CLOSED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='리프트와 슬로프 현재 운행 상태 (관리자 입력)';

CREATE TABLE IF NOT EXISTS `facility_operation_history` (
    `facility_operation_history_id` BIGINT AUTO_INCREMENT PRIMARY KEY,
    `resort_id` BIGINT NOT NULL COMMENT '리조트 ID',
    `facility_type` VARCHAR(10) NOT NULL COMMENT 'LIFT, SLOPE',
    `facility_id` BIGINT NOT NULL COMMENT 'lift_id 또는 slope_id',
    `day_status` VARCHAR(20) NOT NULL COMMENT '바뀐 뒤 주간 상태',
    `night_status` VARCHAR(20) NULL COMMENT '바뀐 뒤 야간 상태',
    `reason` VARCHAR(100) NULL COMMENT '바뀐 뒤 사유',
    `changed_at` DATETIME(6) NOT NULL COMMENT '바꾼 시각 (KST)',
    `changed_by_member_id` BIGINT NULL COMMENT '바꾼 관리자',
    KEY `idx_facility_operation_history_resort` (`resort_id`, `changed_at`, `facility_operation_history_id`),
    KEY `idx_facility_operation_history_target` (`facility_type`, `facility_id`, `facility_operation_history_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='리프트와 슬로프 운행 상태 변경 이력';

-- 국내 리조트 리프트: slope.lift_name을 ", "로 쪼갠다. 표시 순서는 그 리프트가 처음 나온 슬로프 순서, 같은 슬로프 안에서는 적힌 순서다.
INSERT IGNORE INTO `lift` (`resort_id`, `name`, `display_order`, `created_at`, `updated_at`)
SELECT firsts.`resort_id`, firsts.`name`,
       ROW_NUMBER() OVER (PARTITION BY firsts.`resort_id` ORDER BY firsts.`slope_order`, firsts.`position`, firsts.`name`),
       NOW(6), NOW(6)
FROM (
    -- 리프트마다 처음 나온 (슬로프 순서, 적힌 순서) 한 쌍을 고른다. 두 값을 따로 MIN하면 다른 슬로프의 값이 섞인다.
    SELECT occurrences.*,
           ROW_NUMBER() OVER (
               PARTITION BY occurrences.`resort_id`, occurrences.`name`
               ORDER BY occurrences.`slope_order`, occurrences.`slope_id`, occurrences.`position`
           ) AS `occurrence_rank`
    FROM (
        SELECT s.`resort_id`, s.`slope_id`, s.`display_order` AS `slope_order`, j.`position`, TRIM(j.`name`) AS `name`
        FROM `slope` s
        JOIN `resort` r ON r.`resort_id` = s.`resort_id` AND r.`country` = 'KR'
        JOIN JSON_TABLE(
            CONCAT('["', REPLACE(REPLACE(s.`lift_name`, '"', ''), ',', '","'), '"]'),
            '$[*]' COLUMNS (`position` FOR ORDINALITY, `name` VARCHAR(100) PATH '$')
        ) j
        WHERE s.`lift_name` IS NOT NULL AND TRIM(s.`lift_name`) <> '' AND TRIM(j.`name`) <> ''
    ) occurrences
) firsts
WHERE firsts.`occurrence_rank` = 1;
