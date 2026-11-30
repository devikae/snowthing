-- ====================================================================
-- Snowthing Production Migration: 071_migration_practice_stickerbook.sql
-- Version: 071
-- Description: IKA-124 연습 스티커북. 보드 기술 목록, 기술별 하루 한 번 도장, 회원의 대표 칭호와 공유 토큰을 담는다.
--              설계: docs/conception/040_practice_stickerbook/01_design.md
-- 표
--   practice_skill: 기술과 팁 3줄. 관리자가 /admin/practice에서 고친다. code는 만든 뒤 바꾸지 않는다.
--                   status는 게시판(064)과 같은 OPEN, HIDDEN. 닫거나 소프트 삭제한 기술은 새 도장을 받지 않고 기존 도장은 남긴다.
--   practice_stamp: (회원, 기술, KST 날짜) 유니크. 같은 날 여러 번 눌러도 하루로 센다. 단계는 저장하지 않고 도장 수로 계산한다.
--   practice_profile: 회원당 한 줄. 대표 칭호 기술과 공유 토큰. 공유를 끄면 토큰을 NULL로 지워 예전 링크가 죽는다.
-- 인덱스: practice_stamp의 유니크 (member_id, practice_skill_id, practiced_on)가 본인 조회와 기술별 날 수 세기를 받친다.
--         practice_skill은 30줄 안쪽 표라 정렬용 인덱스를 두지 않는다.
-- 실행 순서: 070 다음. 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다. 새 표만 만들어 이전 애플리케이션과도 호환된다.
-- 여러 번 실행해도 안전하다. 표는 없을 때만 만들고, 초기 기술은 code가 이미 있으면 건너뛰어 관리자가 고친 값을 덮지 않는다.
-- ====================================================================
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `practice_skill` (
    `practice_skill_id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `category` VARCHAR(20) NOT NULL COMMENT '갈래 (RIDING, TRICK)',
    `code` VARCHAR(60) NOT NULL COMMENT '영문 대문자 코드. 만든 뒤 바꾸지 않는다',
    `name` VARCHAR(40) NOT NULL COMMENT '기술 이름이자 칭호',
    `tip_1` VARCHAR(200) NOT NULL COMMENT '팁 첫 줄',
    `tip_2` VARCHAR(200) NULL COMMENT '팁 둘째 줄',
    `tip_3` VARCHAR(200) NULL COMMENT '팁 셋째 줄',
    `sticker_image_url` VARCHAR(500) NULL COMMENT '스티커 그림 주소. 비면 임시 배지',
    `sort_order` INT NOT NULL COMMENT '갈래 안 순서, 작을수록 앞 (같으면 ID 순)',
    `status` VARCHAR(10) NOT NULL COMMENT '공개 상태 (OPEN, HIDDEN)',
    `deleted_at` DATETIME(6) NULL COMMENT '소프트 삭제 시각',
    `created_at` DATETIME(6) NOT NULL,
    `updated_at` DATETIME(6) NOT NULL,
    CONSTRAINT `uk_practice_skill_code` UNIQUE (`code`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='연습 스티커북 기술';

CREATE TABLE IF NOT EXISTS `practice_stamp` (
    `practice_stamp_id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `member_id` BIGINT NOT NULL,
    `practice_skill_id` BIGINT NOT NULL,
    `practiced_on` DATE NOT NULL COMMENT 'KST 날짜',
    `created_at` DATETIME(6) NOT NULL,
    CONSTRAINT `uk_practice_stamp_member_skill_day` UNIQUE (`member_id`, `practice_skill_id`, `practiced_on`),
    INDEX `idx_practice_stamp_skill` (`practice_skill_id`),
    CONSTRAINT `fk_practice_stamp_member` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE,
    CONSTRAINT `fk_practice_stamp_skill` FOREIGN KEY (`practice_skill_id`) REFERENCES `practice_skill` (`practice_skill_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='연습 스티커북 도장';

CREATE TABLE IF NOT EXISTS `practice_profile` (
    `member_id` BIGINT NOT NULL PRIMARY KEY,
    `title_skill_id` BIGINT NULL COMMENT '대표 칭호 기술. NULL이면 칭호 없음',
    `share_token` CHAR(36) NULL COMMENT '공유 링크용 무작위 UUID. NULL이면 공유 꺼짐',
    `created_at` DATETIME(6) NOT NULL,
    `updated_at` DATETIME(6) NOT NULL,
    CONSTRAINT `uk_practice_profile_share_token` UNIQUE (`share_token`),
    INDEX `idx_practice_profile_title_skill` (`title_skill_id`),
    CONSTRAINT `fk_practice_profile_member` FOREIGN KEY (`member_id`) REFERENCES `member` (`member_id`) ON DELETE CASCADE,
    CONSTRAINT `fk_practice_profile_title_skill` FOREIGN KEY (`title_skill_id`) REFERENCES `practice_skill` (`practice_skill_id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='연습 스티커북 회원 설정';

-- 초기 기술. 목록과 출처: docs/conception/040_practice_stickerbook/02_skills_draft.md
-- code가 이미 있으면 아무것도 바꾸지 않는다(code = code). 이후 수정은 어드민에서 한다.
INSERT INTO `practice_skill`
    (`category`, `code`, `name`, `tip_1`, `tip_2`, `tip_3`, `sort_order`, `status`, `created_at`, `updated_at`)
VALUES
    ('RIDING', 'HEELSIDE_SLIP', '힐사이드 슬립', '발목을 굽혀 체중을 뒤꿈치 엣지에 싣는다.', '토 엣지를 아주 천천히 내리면서 미끄러지는 속도를 조절한다.', '무릎은 운동할 때처럼 살짝 굽힌 채로 둔다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'TOESIDE_SLIP', '토사이드 슬립', '발목을 굽혀 체중을 발끝 엣지에 싣는다.', '두 발에 체중을 고르게 나눠 싣는다.', '멈출 때는 산 위쪽을 보고 어깨를 경사와 나란히 맞춘다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'FALLING_LEAF', '낙엽', '가려는 쪽 아래에 목표물을 하나 정하고 그쪽을 본다.', '가려는 쪽 발로 체중을 천천히 옮겨 그 방향으로 미끄러진다.', '속도가 붙기 전에 체중을 가운데로 되돌려 슬립으로 멈춘다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'PENDULUM', '펜듈럼', '상체를 돌려 가려는 쪽 어깨가 산 아래를 향하게 한다.', '엣지를 바꾸지 않고 처음 엣지에 계속 힘을 준다.', '속도를 줄일 때는 상체를 경사 정면으로 되돌리고 두 발 힘을 고르게 한다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'BEGINNER_TURN', '비기너 턴', '턴을 시작할 때 체중을 앞발에 싣는다.', '머리, 어깨, 골반을 함께 돌려 앞손이 반대편을 가리킬 때까지 돈다.', '뒤로 기대면 보드가 잘 안 돌아가니 체중을 앞쪽에 둔다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'PROGRESSIVE_TURN', '프로그레시브 S턴', '보드가 향하는 방향과 몸이 내려가는 방향이 같아질 때 엣지를 바꾼다.', '엣지를 바꾸기 전에 미끄러짐을 잡아 보드를 경사 가로로 보낸다.', '시선은 앞어깨 너머로 두고, 어깨와 골반은 보드와 나란히 둔다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'SLIDING_TURN', '슬라이딩 턴', '완만한 곳에서 골반을 보드 가운데에 두고 시작한다.', '두 다리를 고르게 굽혀 한 발에만 체중이 실리지 않게 한다.', '턴이 깊어질수록 체중을 뒷발로 옮겨 보드가 산 위쪽으로 돌아오게 한다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'CARVING_TURN', '카빙 턴', '토 턴은 골반을 앞으로 밀면서 무릎을 굽힌다.', '힐 턴은 골반을 바인딩 하이백 쪽으로 낮춘다.', '지나간 자리에 넓게 긁힌 자국 대신 가는 선이 남았는지 확인한다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'SHORT_TURN', '숏턴', '머리와 어깨는 가만히 두고 다리로 방향을 바꾼다.', '가파른 곳에서는 앞다리를 굽혀 몸을 경사 각도에 맞춘다.', '턴과 턴 사이에 멈칫하지 말고 바로 다음 턴으로 들어간다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'SWITCH_RIDING', '스위치 라이딩', '넓고 완만한 슬로프에서 연습한다.', '토 엣지로 산 위를 보고 선 자세에서 힐 턴부터 시작한다.', '무릎은 가볍게 굽히고 몸을 보드 한가운데에 둔다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'MOGUL', '모글', '발목, 무릎, 골반을 굽히고 등은 곧게 편다.', '처음에는 토 엣지로 모글 사이를 가로질러 지나가는 것부터 한다.', '범프 위로 넘지 말고 범프 사이로 돌아가는 길을 고른다.', 110, 'OPEN', NOW(6), NOW(6)),
    ('RIDING', 'POWDER', '파우더', '체중의 60~70%를 뒷발에 실어 노즈를 띄운다.', '가라앉지 않게 평소보다 조금 빠르게 탄다.', '팔을 휘두르지 말고 다리로 턴을 시작한다.', 120, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'TAIL_PRESS', '테일 프레스', '체중을 뒷다리 위로 옮기고 상체는 세운다.', '체중이 뒷바인딩보다 뒤로 넘어가면 미끄러지니 바인딩 위에 둔다.', '앞다리 힘을 천천히 빼서 노즈를 들어 올린다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'NOSE_PRESS', '노즈 프레스', '골반을 노즈 쪽 위로 옮겨 체중을 싣는다.', '평지나 완만한 곳에서 먼저 연습한다.', '빠져나올 때는 체중을 보드 가운데로 되돌린다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'TRIPOD', '트라이포드', '평지에서 노즈 쪽으로 숙여 두 손을 어깨너비로 짚는다.', '눈에 닿은 보드 바닥은 평평하게 두고 엣지가 서지 않게 한다.', '손으로 눈을 밀어 상체를 세우고 체중을 다리로 되돌린다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'OLLIE', '알리', '체중을 뒷발로 옮겨 테일을 눌러 힘을 모은다.', '뜨면 무릎을 가슴 쪽으로 당긴다.', '두 발로 동시에 착지하고 무릎을 굽혀 충격을 받는다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'NOLLIE', '놀리', '무릎을 굽히고 체중을 노즈 쪽으로 옮긴다.', '보드를 튕겨 올리면서 무릎을 가슴 쪽으로 당긴다.', '착지는 뒷발로, 테일 프레스 자세로 내린다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'FRONTSIDE_180', '프론트사이드 180', '완만한 경사에서 힐 엣지로 미끄러지며 도는 것부터 연습한다.', '상체를 반대로 감았다가 팔과 어깨를 도는 쪽으로 휘두른다.', '뜰 때 다리를 쭉 펴서 높이 뜨면 덜 돌려도 된다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'BACKSIDE_180', '백사이드 180', '넓고 완만하며 눈이 부드러운 곳에서 하고, 빙판과 붐비는 곳은 피한다.', '돌면서 산 위쪽, 보드 뒤쪽을 보며 착지 지점을 찾는다.', '착지할 때 무릎을 굽힌 채로 충격을 받는다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'BUTTER_180', '버터 180', '평지에서 산 위를 보고 선 자세로 시작한다.', '도는 반대쪽으로 몸을 감았다가 상체가 먼저 돈다.', '도는 동안 가려는 쪽을 계속 본다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'BOX_50_50', '박스 50-50', '박스 3m쯤 앞에서 보드를 똑바로 두고 바닥을 평평하게 한다.', '박스 바로 앞에서 엣지를 세우거나 방향을 틀지 않는다.', '옆으로 빠지면 버티지 말고 그대로 미끄러지거나 뛰어내린다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'STRAIGHT_AIR', '킥커 스트레이트 에어', '헬멧을 쓰고, 다른 사람이 뛰는 것을 먼저 보며 속도를 가늠한다.', '립에 오르기 전에 보드를 평평하게 펴서 똑바로 향한다.', '착지 지점을 보며 보드 바닥을 평평하게, 무릎을 굽혀 내린다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'RAIL_50_50', '레일 50-50', '파크에 들어가기 전에 헬멧을 썼는지 확인한다.', '체중을 레일 바로 위에 두어 보드 바닥이 평평하게 미끄러지게 한다.', '두 발에 체중을 똑같이 나눠 균형을 잡는다.', 110, 'OPEN', NOW(6), NOW(6)),
    ('TRICK', 'INDY_GRAB', '인디 그랩', '너클을 넘길 만큼만, 적당한 속도로 킥커에 들어간다.', '먼저 높이 뜨고, 무릎을 끌어올려 보드를 몸 쪽으로 가져온 뒤 잡는다.', '뒷손으로 두 무릎 사이에 올라온 보드를 잡고, 발 사이를 내려다보지 않는다.', 120, 'OPEN', NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE `code` = `code`;
