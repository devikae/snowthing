-- 하이원: 1번 웹캠(ch=1)은 공식 웹캠 목록에서 제우스2번 슬로프 입구다. (2026-12-23 공식 슬로프 안내 페이지 확인)
-- 005에서 제우스1 입구로 잘못 넣은 이름을 바로잡는다. 데이터만 바꾸므로 앱 배포 전후 어느 때 적용해도 된다. 두 번 실행해도 결과가 같다.
SET NAMES utf8mb4;

UPDATE `resort_camera` rc JOIN `resort` r ON rc.resort_id = r.resort_id
SET rc.`name` = '하이원탑 (제우스2 입구)'
WHERE r.code = 'HIGH1' AND rc.code = 'CAM_01';
