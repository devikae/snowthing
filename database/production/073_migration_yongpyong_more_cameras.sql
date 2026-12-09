-- 모나용평 웹캠 4개를 더 넣는다. 골드, 레인보우 쪽 캠이다.
-- 공식 웹캠 페이지 목록에는 없지만 같은 공식 스트림 서버(live.yongpyong.co.kr)에서 나온다.
-- 2026-12-09 확인: cam09, cam03, cam07, cam06 모두 응답 200, 실제 영상 재생 목록.
-- 목록에 없는 캠이라 용평이 예고 없이 끌 수 있다. 그때는 is_active를 FALSE로 바꾼다.
-- 기존 코드는 그대로 두고 표시 순서를 슬로프 캠, 골드와 레인보우 캠, 발왕산 관광 캠, 진입로 순으로 바꾼다.
-- 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 안전하다.
SET NAMES utf8mb4;

INSERT IGNORE INTO `resort_camera` (`resort_id`, `code`, `name`, `source_type`, `source_url`, `external_page_url`, `display_order`, `is_active`)
SELECT r.resort_id, 'CAM_08', '골드 베이스', 'HLS', 'https://live.yongpyong.co.kr/cam09/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 5, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG' UNION ALL
SELECT r.resort_id, 'CAM_09', '골드 정상', 'HLS', 'https://live.yongpyong.co.kr/cam03/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 6, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG' UNION ALL
SELECT r.resort_id, 'CAM_10', '레인보우 전경', 'HLS', 'https://live.yongpyong.co.kr/cam07/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 7, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG' UNION ALL
SELECT r.resort_id, 'CAM_11', '레인보우 파라다이스 입구', 'HLS', 'https://live.yongpyong.co.kr/cam06/index.m3u8', 'https://www.yongpyong.co.kr/kor/guide/realTimeNews/ypResortWebcam.do', 8, TRUE FROM `resort` r WHERE r.code = 'YONGPYONG';

UPDATE `resort_camera` rc
JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.display_order = CASE rc.code
        WHEN 'CAM_04' THEN 1
        WHEN 'CAM_06' THEN 2
        WHEN 'CAM_03' THEN 3
        WHEN 'CAM_07' THEN 4
        WHEN 'CAM_08' THEN 5
        WHEN 'CAM_09' THEN 6
        WHEN 'CAM_10' THEN 7
        WHEN 'CAM_11' THEN 8
        WHEN 'CAM_01' THEN 9
        WHEN 'CAM_02' THEN 10
        WHEN 'CAM_05' THEN 11
    END
WHERE r.code = 'YONGPYONG'
  AND rc.code IN ('CAM_01', 'CAM_02', 'CAM_03', 'CAM_04', 'CAM_05', 'CAM_06', 'CAM_07', 'CAM_08', 'CAM_09', 'CAM_10', 'CAM_11');
