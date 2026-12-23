-- 알펜시아: 공식 유튜브 라이브 영상 ID가 kE62d_yM-t8에서 mNElgJ0XYTU로 바뀌었다. (2026-12-21 공식 웹캠 페이지 확인)
-- 옛 영상은 재생할 수 없다. 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 결과가 같다.
SET NAMES utf8mb4;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`source_url` = 'https://www.youtube.com/embed/mNElgJ0XYTU'
WHERE r.code = 'ALPENSIA' AND rc.code = 'CAM_01';
