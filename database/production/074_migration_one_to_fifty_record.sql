-- 링크로만 여는 1to50 게임의 기록. 오늘(KST) 기록만 보여 주고 지난 기록은 매일 새벽에 지운다.
-- 새 테이블만 만들므로 앱 배포 전에 적용한다. 두 번 실행해도 안전하다.
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `one_to_fifty_record` (
    `one_to_fifty_record_id` BIGINT NOT NULL AUTO_INCREMENT,
    `name` VARCHAR(10) NOT NULL,
    `time_ms` INT NOT NULL,
    `created_at` DATETIME(6) NOT NULL,
    PRIMARY KEY (`one_to_fifty_record_id`),
    KEY `idx_one_to_fifty_record_created_time` (`created_at`, `time_ms`)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_unicode_ci;
