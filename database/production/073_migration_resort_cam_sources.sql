-- 슬로프캠 원본 점검(2026-12-11)에 맞춰 카메라를 더하고 바뀐 주소를 고친다.
-- 모든 원본은 재생 목록과 실제 영상 조각까지 받아 확인했다.
-- 비발디: 스노위랜드3(TD0314A17496 2번 채널)을 더한다.
-- 하이원: 빠져 있던 3, 9, 10번 채널을 CAM_16~18로 더하고, 표시 순서를 원본 채널 번호대로 맞춘다.
-- 모나용평: 원본이 송출 중인 골드 베이스(cam09), 골드 정상(cam03), 레인보우 전경(cam07), 레인보우 파라다이스 입구(cam06)를 더한다.
--   공식 웹캠 페이지에는 7개만 있지만 같은 서버에서 이 4개도 송출된다. 슬로프 캠 뒤, 발왕산 캠 앞에 둔다.
-- 엘리시안: 끝난 유튜브 대신 리조트 웹캠 서버의 HLS 8대로 바꾼다. 주소의 토큰은 2027-10-30까지 유효하다.
-- 오크밸리: 원본 주소가 /cctv/chN/chunklist에서 /chN.stream/playlist로 바뀌었고 채널 번호도 바뀌었다(옛 주소는 모두 404).
-- 알펜시아: 공식 유튜브 라이브 영상 ID가 kE62d_yM-t8로 바뀌었다.
-- 기존 캠 코드는 그대로 두어 /resort-cam/.../cam-01 같은 링크가 깨지지 않게 한다.
-- 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 결과가 같다.
SET NAMES utf8mb4;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_17', '스노위랜드3', 'IFRAME', '/vivaldi.html?channel=2&serial=TD0314A17496&autoplay=true', 'https://www.sonohotelsresorts.com/skiboard', 17, TRUE FROM `resort` r WHERE r.code = 'VIVALDI'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_16', '하이원탑 (아폴로1 입구)', 'HLS', '/stream-proxy/high1/3/playlist.m3u8', 'https://www.high1.com/webcam/pop_webcam.do?ch=3', 3, TRUE FROM `resort` r WHERE r.code = 'HIGH1'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_17', '밸리탑 (빅토리아1 입구)', 'HLS', '/stream-proxy/high1/9/playlist.m3u8', 'https://www.high1.com/webcam/pop_webcam.do?ch=9', 9, TRUE FROM `resort` r WHERE r.code = 'HIGH1'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_18', '제우스2 합류구간', 'HLS', '/stream-proxy/high1/10/playlist.m3u8', 'https://www.high1.com/webcam/pop_webcam.do?ch=10', 10, TRUE FROM `resort` r WHERE r.code = 'HIGH1'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 4 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_03';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 5 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_04';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 6 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_05';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 7 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_06';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 8 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_07';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 11 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_08';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 12 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_09';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 13 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_10';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 14 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_11';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 15 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_12';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 16 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_13';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 17 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_14';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 18 WHERE r.code = 'HIGH1' AND rc.code = 'CAM_15';

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_11', '골드 베이스', 'HLS', 'https://live.yongpyong.co.kr/cam09/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 5, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_08', '골드 정상', 'HLS', 'https://live.yongpyong.co.kr/cam03/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 6, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_10', '레인보우 전경', 'HLS', 'https://live.yongpyong.co.kr/cam07/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 7, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_09', '레인보우 파라다이스 입구', 'HLS', 'https://live.yongpyong.co.kr/cam06/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 8, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 9 WHERE r.code = 'YONGPYONG' AND rc.code = 'CAM_01';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 10 WHERE r.code = 'YONGPYONG' AND rc.code = 'CAM_02';

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`display_order` = 11 WHERE r.code = 'YONGPYONG' AND rc.code = 'CAM_05';

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_01', '챌린지하우스 광장', 'HLS', 'https://webcam01.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 1, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_02', '페가수스 슬로프', 'HLS', 'https://webcam02.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 2, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_03', '디어 슬로프', 'HLS', 'https://webcam03.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 3, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_04', '래빗 슬로프', 'HLS', 'https://webcam04.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 4, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_05', '드래곤 슬로프', 'HLS', 'https://webcam05.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 5, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_06', '알프하우스 광장', 'HLS', 'https://webcam06.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 6, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_07', '스키하우스 광장', 'HLS', 'https://webcam07.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 7, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_08', '눈썰매장', 'HLS', 'https://webcam08.elysian.co.kr/main.stream/playlist.m3u8?token=eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJwYXRoIjoiL21haW4uc3RyZWFtIiwiZXhwIjoxODI0ODcyNDAwfQ.ZQxQ30C3ZxdlaA88LHJTN1dhdMhxxjPUAEI1ymZnB1g', 'https://elysian.co.kr/about-gangchon/ski', 8, TRUE FROM `resort` r WHERE r.code = 'ELYSIAN'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_01', '스노우파크 옥탑', 'HLS', 'https://cctv-oak9.ktcdn.co.kr/ch1.stream/playlist.m3u8', 'https://oakvalley.co.kr/ski/introduction/realtime', 1, TRUE FROM `resort` r WHERE r.code = 'OAK_VALLEY'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_02', 'I 슬로프 전경', 'HLS', 'https://cctv-oak9.ktcdn.co.kr/ch5.stream/playlist.m3u8', 'https://oakvalley.co.kr/ski/introduction/realtime', 2, TRUE FROM `resort` r WHERE r.code = 'OAK_VALLEY'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_03', 'G 슬로프 전경', 'HLS', 'https://cctv-oak9.ktcdn.co.kr/ch4.stream/playlist.m3u8', 'https://oakvalley.co.kr/ski/introduction/realtime', 3, TRUE FROM `resort` r WHERE r.code = 'OAK_VALLEY'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_04', 'F 슬로프 전경', 'HLS', 'https://cctv-oak9.ktcdn.co.kr/ch3.stream/playlist.m3u8', 'https://oakvalley.co.kr/ski/introduction/realtime', 4, TRUE FROM `resort` r WHERE r.code = 'OAK_VALLEY'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

INSERT INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_05', '플라워 정상', 'HLS', 'https://cctv-oak9.ktcdn.co.kr/ch2.stream/playlist.m3u8', 'https://oakvalley.co.kr/ski/introduction/realtime', 5, TRUE FROM `resort` r WHERE r.code = 'OAK_VALLEY'
ON DUPLICATE KEY UPDATE `name` = VALUES(`name`), `source_type` = VALUES(`source_type`), `source_url` = VALUES(`source_url`), `external_page_url` = VALUES(`external_page_url`), `display_order` = VALUES(`display_order`), `is_active` = TRUE;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id SET rc.`source_url` = 'https://www.youtube.com/embed/kE62d_yM-t8' WHERE r.code = 'ALPENSIA' AND rc.code = 'CAM_01';
