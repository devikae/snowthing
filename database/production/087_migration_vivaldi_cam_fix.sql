-- 비발디파크 웹캠을 실제 화면에 맞춘다. (2026-12-24 공식 온라인캠 목록과 송출 확인, 이용자 제보)
-- 슬로프 전경: 옛 채널(TW0014A15451 8번)은 송출이 멈췄다. 공식 "스키장 전경"(XU0121A37907 1번)으로 바꾼다.
-- 재즈 상단으로 올린 카메라(XU0121A37907 4번)는 곤돌라 탑승장 화면이다.
-- 레게로 올린 카메라(TD0314A17496 10번)는 스노위랜드 화면이다.
-- 공식 "스키장 정상"(XU0121A37907 2번)이 빠져 있어 CAM_18로 더하고, 스노위랜드1~3 앞에 둔다.
-- 기존 캠 코드는 그대로 두어 링크가 깨지지 않게 한다. 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 결과가 같다.
SET NAMES utf8mb4;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`source_url` = '/vivaldi.html?channel=1&serial=XU0121A37907&autoplay=true', rc.`external_page_url` = 'https://www.sonohotelsresorts.com/skiboard'
WHERE r.code = 'VIVALDI' AND rc.code = 'CAM_01';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`name` = '곤돌라 탑승장'
WHERE r.code = 'VIVALDI' AND rc.code = 'CAM_04';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`name` = '스노위랜드'
WHERE r.code = 'VIVALDI' AND rc.code = 'CAM_10';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`display_order` = CASE rc.code WHEN 'CAM_15' THEN 16 WHEN 'CAM_16' THEN 17 WHEN 'CAM_17' THEN 18 END
WHERE r.code = 'VIVALDI' AND rc.code IN ('CAM_15', 'CAM_16', 'CAM_17');

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_18', '스키장 정상', 'IFRAME', '/vivaldi.html?channel=2&serial=XU0121A37907&autoplay=true', 'https://www.sonohotelsresorts.com/skiboard', 15, TRUE FROM `resort` r WHERE r.code = 'VIVALDI'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;
