-- IKA-150 Apple 로그인. member_social_account.provider에 APPLE을 허용하고, 탈퇴 때 철회할 제공자 리프레시 토큰 칸을 더한다.
-- provider_refresh_token은 애플리케이션이 AES-GCM으로 암호화한 값이다(평문을 두지 않는다). Apple 외 제공자는 NULL이다.
-- 실행 순서: 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다. 허용 값과 NULL 칸을 늘리기만 하므로 이전 애플리케이션과도 호환된다.
-- 번호: 다른 작업이 같은 번호를 먼저 머지하면 다음 번호로 바꾼다.
-- 여러 번 실행해도 안전하다 (CHECK는 지운 뒤 같은 정의로 다시 만들고, 컬럼은 있는지 확인한 뒤 더한다).

ALTER TABLE `member_social_account`
    DROP CHECK `chk_member_social_provider`,
    MODIFY COLUMN `provider` VARCHAR(20) NOT NULL COMMENT '소셜 제공자 (GOOGLE, NAVER, KAKAO, APPLE)',
    ADD CONSTRAINT `chk_member_social_provider` CHECK (`provider` IN ('GOOGLE', 'NAVER', 'KAKAO', 'APPLE'));

DELIMITER $$

DROP PROCEDURE IF EXISTS `apply_076_social_token_column`$$
CREATE PROCEDURE `apply_076_social_token_column`()
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'member_social_account'
          AND column_name = 'provider_refresh_token'
    ) THEN
        ALTER TABLE `member_social_account`
            ADD COLUMN `provider_refresh_token` VARCHAR(512) NULL
                COMMENT '탈퇴 때 철회할 제공자 리프레시 토큰(암호화, Apple)',
            ALGORITHM=INSTANT;
    END IF;
END$$

DELIMITER ;

CALL `apply_076_social_token_column`();
DROP PROCEDURE IF EXISTS `apply_076_social_token_column`;
