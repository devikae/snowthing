-- IKA-149 앱 푸시 기기 토큰.
-- app_push_device: 앱이 설치된 기기 하나가 한 행이다. 회원 한 명이 여러 기기에서 쓸 수 있다.
--   token은 Expo가 준 푸시 토큰(ExponentPushToken[...])이다. 서버는 FCM, APNs 키를 직접 갖지 않고 Expo Push API로 보낸다.
--   토큰은 대소문자를 구분하므로 utf8mb4_bin으로 비교한다. 토큰에 유니크를 건다. 같은 기기에서 다른 계정으로 다시 등록하면 그 행의 회원이 바뀐다(INSERT ... ON DUPLICATE KEY UPDATE).
--   platform은 ios 또는 android, app_version은 앱이 알려 준 버전이다(없으면 NULL).
--   last_used_at은 마지막으로 등록을 갱신했거나 푸시를 보낸 시각이다. 회원당 최근 10개만 남긴다.
--   Expo가 DeviceNotRegistered로 답하면 그 토큰을 지운다. 로그아웃(앱이 삭제 API 호출)과 회원 탈퇴 때도 지운다.
-- 시각은 KST DATETIME(6)이다.
-- 새 테이블이라 이전 앱 이미지에는 영향이 없다. 앱 배포(ddl-auto validate) 전에 적용한다. 두 번 실행해도 안전하다.
-- 설계: docs/conception/044_app_push/01_design.md

CREATE TABLE IF NOT EXISTS app_push_device (
    app_push_device_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    member_id BIGINT NOT NULL COMMENT '기기를 등록한 회원',
    token VARCHAR(255) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT 'Expo 푸시 토큰(대소문자 구분)',
    platform VARCHAR(10) NOT NULL COMMENT 'ios 또는 android',
    app_version VARCHAR(32) NULL COMMENT '앱 버전',
    created_at DATETIME(6) NOT NULL,
    last_used_at DATETIME(6) NOT NULL COMMENT '마지막 등록 갱신 또는 발송 성공 시각',
    CONSTRAINT uk_app_push_device_token UNIQUE (token),
    CONSTRAINT fk_app_push_device_member FOREIGN KEY (member_id) REFERENCES member (member_id),
    INDEX idx_app_push_device_member (member_id, last_used_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='앱 푸시 기기';
