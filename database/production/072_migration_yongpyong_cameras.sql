-- 모나용평 웹캠을 공식 웹캠 페이지(7개)와 맞춘다.
-- 빠져 있던 핑크 슬로프(cam10), 메가그린 슬로프(cam04)를 CAM_06, CAM_07로 넣는다.
-- 기존 CAM_01~05 코드는 그대로 둔다. /resort-cam/YONGPYONG/CAM_01 같은 링크가 깨지지 않게 하기 위해서다.
-- 표시 순서만 공식 페이지 번호(01~07)대로 바꿔 슬로프 캠이 앞에 오게 한다.
-- 출처: https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do (2026-12-09 확인)
-- 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 안전하다.
SET NAMES utf8mb4;

INSERT IGNORE INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_06', '핑크 슬로프', 'HLS', 'https://live.yongpyong.co.kr/cam10/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 2, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG' UNION ALL
SELECT r.resort_id, 'CAM_07', '메가그린 슬로프', 'HLS', 'https://live.yongpyong.co.kr/cam04/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 4, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG';

UPDATE `resort_camera` rc
JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.display_order = CASE rc.code
        WHEN 'CAM_04' THEN 1
        WHEN 'CAM_06' THEN 2
        WHEN 'CAM_03' THEN 3
        WHEN 'CAM_07' THEN 4
        WHEN 'CAM_01' THEN 5
        WHEN 'CAM_02' THEN 6
        WHEN 'CAM_05' THEN 7
    END
WHERE r.code = 'YONGPYONG'
  AND rc.code IN ('CAM_01', 'CAM_02', 'CAM_03', 'CAM_04', 'CAM_05', 'CAM_06', 'CAM_07');
