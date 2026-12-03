-- ====================================================================
-- Snowthing Production Migration: 071_migration_practice_stickerbook.sql
-- Version: 071
-- Description: IKA-124 연습 스티커북. 보드 기술 목록, 기술별 하루 한 번 도장, 회원의 대표 칭호와 공유 토큰을 담는다.
--              설계: docs/conception/040_practice_stickerbook/01_design.md
-- 표
--   practice_skill: 기술과 팁 3줄. 관리자가 /admin/practice에서 고친다. code는 만든 뒤 바꾸지 않는다.
--                   종목(BOARD, SKI)마다 라이딩, 트릭, 파크 세 권의 스티커북이 있다.
--                   status는 게시판(064)과 같은 OPEN, HIDDEN. 닫거나 소프트 삭제한 기술은 새 도장을 받지 않고 기존 도장은 남긴다.
--   practice_stamp: (회원, 기술, KST 날짜) 유니크. 같은 날 여러 번 눌러도 하루로 센다. 단계는 저장하지 않고 도장 수로 계산한다.
--   practice_profile: 회원당 한 줄. 대표 칭호 기술과 공유 토큰. 공유를 끄면 토큰을 NULL로 지워 예전 링크가 죽는다.
-- 인덱스: practice_stamp의 유니크 (member_id, practice_skill_id, practiced_on)가 본인 조회와 기술별 날 수 세기를 받친다.
--         practice_skill은 100줄 안쪽 표라 정렬용 인덱스를 두지 않는다.
-- 실행 순서: 070 다음. 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다. 새 표만 만들어 이전 애플리케이션과도 호환된다.
-- 여러 번 실행해도 안전하다. 표는 없을 때만 만들고, 초기 기술은 code가 이미 있으면 건너뛰어 관리자가 고친 값을 덮지 않는다.
-- ====================================================================
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS `practice_skill` (
    `practice_skill_id` BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    `sport` VARCHAR(10) NOT NULL COMMENT '종목 (BOARD, SKI)',
    `category` VARCHAR(20) NOT NULL COMMENT '갈래 (RIDING, TRICK, PARK)',
    `code` VARCHAR(60) NOT NULL COMMENT '영문 대문자 코드. 만든 뒤 바꾸지 않는다',
    `name` VARCHAR(40) NOT NULL COMMENT '기술 이름이자 칭호',
    `tip_1` VARCHAR(200) NOT NULL COMMENT '팁 첫 줄',
    `tip_2` VARCHAR(200) NULL COMMENT '팁 둘째 줄',
    `tip_3` VARCHAR(200) NULL COMMENT '팁 셋째 줄',
    `sticker_image_url` VARCHAR(500) NULL COMMENT '스티커 그림 주소. 비면 임시 배지',
    `sort_order` INT NOT NULL COMMENT '종목과 갈래(스티커북 한 권) 안 순서, 작을수록 앞 (같으면 ID 순)',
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
    (`sport`, `category`, `code`, `name`, `tip_1`, `tip_2`, `tip_3`, `sort_order`, `status`, `created_at`, `updated_at`)
VALUES
    ('BOARD', 'RIDING', 'HEELSIDE_SLIP', '힐사이드 슬립', '발목을 굽혀 체중을 뒤꿈치 엣지에 싣는다.', '토 엣지를 아주 천천히 내리면서 미끄러지는 속도를 조절한다.', '무릎은 운동할 때처럼 살짝 굽힌 채로 둔다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'TOESIDE_SLIP', '토사이드 슬립', '발목을 굽혀 체중을 발끝 엣지에 싣는다.', '두 발에 체중을 고르게 나눠 싣는다.', '멈출 때는 산 위쪽을 보고 어깨를 경사와 나란히 맞춘다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'FALLING_LEAF', '낙엽', '가려는 쪽 아래에 목표물을 하나 정하고 그쪽을 본다.', '가려는 쪽 발로 체중을 천천히 옮겨 그 방향으로 미끄러진다.', '속도가 붙기 전에 체중을 가운데로 되돌려 슬립으로 멈춘다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'PENDULUM', '펜듈럼', '상체를 돌려 가려는 쪽 어깨가 산 아래를 향하게 한다.', '엣지를 바꾸지 않고 처음 엣지에 계속 힘을 준다.', '속도를 줄일 때는 상체를 경사 정면으로 되돌리고 두 발 힘을 고르게 한다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'BEGINNER_TURN', '비기너 턴', '턴을 시작할 때 체중을 앞발에 싣는다.', '머리, 어깨, 골반을 함께 돌려 앞손이 반대편을 가리킬 때까지 돈다.', '뒤로 기대면 보드가 잘 안 돌아가니 체중을 앞쪽에 둔다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'PROGRESSIVE_TURN', '프로그레시브 S턴', '보드가 향하는 방향과 몸이 내려가는 방향이 같아질 때 엣지를 바꾼다.', '엣지를 바꾸기 전에 미끄러짐을 잡아 보드를 경사 가로로 보낸다.', '시선은 앞어깨 너머로 두고, 어깨와 골반은 보드와 나란히 둔다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'SLIDING_TURN', '슬라이딩 턴', '완만한 곳에서 골반을 보드 가운데에 두고 시작한다.', '두 다리를 고르게 굽혀 한 발에만 체중이 실리지 않게 한다.', '턴이 깊어질수록 체중을 뒷발로 옮겨 보드가 산 위쪽으로 돌아오게 한다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'CARVING_TURN', '카빙 턴', '토 턴은 골반을 앞으로 밀면서 무릎을 굽힌다.', '힐 턴은 골반을 바인딩 하이백 쪽으로 낮춘다.', '지나간 자리에 넓게 긁힌 자국 대신 가는 선이 남았는지 확인한다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'SHORT_TURN', '숏턴', '머리와 어깨는 가만히 두고 다리로 방향을 바꾼다.', '가파른 곳에서는 앞다리를 굽혀 몸을 경사 각도에 맞춘다.', '턴과 턴 사이에 멈칫하지 말고 바로 다음 턴으로 들어간다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'SWITCH_RIDING', '스위치 라이딩', '넓고 완만한 슬로프에서 연습한다.', '토 엣지로 산 위를 보고 선 자세에서 힐 턴부터 시작한다.', '무릎은 가볍게 굽히고 몸을 보드 한가운데에 둔다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'MOGUL', '모글', '발목, 무릎, 골반을 굽히고 등은 곧게 편다.', '처음에는 토 엣지로 모글 사이를 가로질러 지나가는 것부터 한다.', '범프 위로 넘지 말고 범프 사이로 돌아가는 길을 고른다.', 110, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'RIDING', 'POWDER', '파우더', '체중의 60~70%를 뒷발에 실어 노즈를 띄운다.', '가라앉지 않게 평소보다 조금 빠르게 탄다.', '팔을 휘두르지 말고 다리로 턴을 시작한다.', 120, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'TAIL_PRESS', '테일 프레스', '체중을 뒷다리 위로 옮기고 상체는 세운다.', '체중이 뒷바인딩보다 뒤로 넘어가면 미끄러지니 바인딩 위에 둔다.', '앞다리 힘을 천천히 빼서 노즈를 들어 올린다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'NOSE_PRESS', '노즈 프레스', '골반을 노즈 쪽 위로 옮겨 체중을 싣는다.', '평지나 완만한 곳에서 먼저 연습한다.', '빠져나올 때는 체중을 보드 가운데로 되돌린다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'TRIPOD', '트라이포드', '평지에서 노즈 쪽으로 숙여 두 손을 어깨너비로 짚는다.', '눈에 닿은 보드 바닥은 평평하게 두고 엣지가 서지 않게 한다.', '손으로 눈을 밀어 상체를 세우고 체중을 다리로 되돌린다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'OLLIE', '알리', '체중을 뒷발로 옮겨 테일을 눌러 힘을 모은다.', '뜨면 무릎을 가슴 쪽으로 당긴다.', '두 발로 동시에 착지하고 무릎을 굽혀 충격을 받는다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'NOLLIE', '놀리', '무릎을 굽히고 체중을 노즈 쪽으로 옮긴다.', '보드를 튕겨 올리면서 무릎을 가슴 쪽으로 당긴다.', '착지는 뒷발로, 테일 프레스 자세로 내린다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'SHIFTY', '쉬프티', '완만한 슬로프에서 곧게 내려가며 연습한다.', '뛸 때는 어깨를 테일 쪽에 둔 채로 뜨고, 공중에서 비튼다.', '상체와 하체를 서로 반대로 비틀고, 착지 전에 풀어 곧게 내린다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'FRONTSIDE_180', '프론트사이드 180', '완만한 경사에서 힐 엣지로 미끄러지며 도는 것부터 연습한다.', '상체를 반대로 감았다가 팔과 어깨를 도는 쪽으로 휘두른다.', '뜰 때 다리를 쭉 펴서 높이 뜨면 덜 돌려도 된다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'BACKSIDE_180', '백사이드 180', '넓고 완만하며 눈이 부드러운 곳에서 하고, 빙판과 붐비는 곳은 피한다.', '돌면서 산 위쪽, 보드 뒤쪽을 보며 착지 지점을 찾는다.', '착지할 때 무릎을 굽힌 채로 충격을 받는다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'BUTTER_180', '버터 180', '평지에서 산 위를 보고 선 자세로 시작한다.', '도는 반대쪽으로 몸을 감았다가 상체가 먼저 돈다.', '도는 동안 가려는 쪽을 계속 본다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'TRICK', 'NOSE_ROLL_180', '노즈롤 180', '백사이드 180으로 스위치 착지하는 것을 먼저 익힌다.', '180 점프와 같은 만큼 돌되 보드를 띄우지 않고 노즈 위로 굴린다.', '도는 동안 노즈를 눈에 가볍게 붙인 채로 둔다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'BOX_50_50', '박스 50-50', '박스 3m쯤 앞에서 보드를 똑바로 두고 바닥을 평평하게 한다.', '박스 바로 앞에서 엣지를 세우거나 방향을 틀지 않는다.', '옆으로 빠지면 버티지 말고 그대로 미끄러지거나 뛰어내린다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'STRAIGHT_AIR', '킥커 스트레이트 에어', '헬멧을 쓰고, 다른 사람이 뛰는 것을 먼저 보며 속도를 가늠한다.', '립에 오르기 전에 보드를 평평하게 펴서 똑바로 향한다.', '착지 지점을 보며 보드 바닥을 평평하게, 무릎을 굽혀 내린다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'INDY_GRAB', '인디 그랩', '너클을 넘길 만큼만, 적당한 속도로 킥커에 들어간다.', '먼저 높이 뜨고, 무릎을 끌어올려 보드를 몸 쪽으로 가져온 뒤 잡는다.', '뒷손으로 두 무릎 사이에 올라온 보드를 잡고, 발 사이를 내려다보지 않는다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'MUTE_GRAB', '뮤트 그랩', '앞손으로 두 발 사이의 토 엣지를 잡는다.', '잡는 동안 어깨는 착지 쪽을 향해 반듯하게 둔다.', '킥커를 완전히 떠난 뒤에 손을 뻗어야 균형을 잃지 않는다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'TAIL_GRAB', '테일 그랩', '뒷다리를 당겨 올리고 앞다리는 편다.', '상체를 숙여 손을 뻗지 말고, 시선은 뒤가 아니라 앞에 둔다.', '처음에는 잠깐 건드리는 것부터 하고 오래 잡는 것은 나중에 한다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'NOSE_GRAB', '노즈 그랩', '립은 평소 점프와 똑같이 떠나야 공중에서 균형이 맞는다.', '앞무릎을 당겨 올리고 뒷다리는 아래로 편다.', '상체는 그대로 두고 노즈를 앞손 쪽으로 끌어올려 잡는다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'MELON_GRAB', '멜론 그랩', '곧게 뜬 뒤 무릎을 접는다.', '앞손을 앞다리 뒤로 넣어 두 바인딩 사이의 힐 엣지를 잡는다.', '너무 일찍 잡지 말고 먼저 높이 뜬 다음 잡는다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'RAIL_50_50', '레일 50-50', '파크에 들어가기 전에 헬멧을 썼는지 확인한다.', '체중을 레일 바로 위에 두어 보드 바닥이 평평하게 미끄러지게 한다.', '두 발에 체중을 똑같이 나눠 균형을 잡는다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'BACKSIDE_BOARDSLIDE', '백사이드 보드슬라이드', '박스 앞쪽 절반은 50-50으로 타고 뒤쪽 절반에서 보드를 옆으로 돌린다.', '상체와 팔은 진행 방향을 보고 하체만 돌린다.', '힐 엣지로 미끄러져 넘어지지 않게 체중을 낮게, 앞쪽에 둔다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'FRONTSIDE_BOARDSLIDE', '프론트사이드 보드슬라이드', '50-50으로 들어가면서 상체와 팔을 테일 쪽으로 비틀어 둔다.', '뒤로 미끄러지면서도 시선은 진행 방향 앞에 둔다.', '속도가 너무 느리면 잘 미끄러지지 않으니 충분히 붙여 들어간다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'STALEFISH_GRAB', '스테일피시 그랩', '뒷손으로 두 발 사이의 힐 엣지를 잡는다.', '뒷무릎이 뒷손 아래를 지난 뒤에 다리를 끌어올린다.', '킥커를 완전히 떠난 뒤에 손을 뻗어야 착지가 흔들리지 않는다.', 110, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'KICKER_BACKSIDE_180', '킥커 백사이드 180', '스트레이트 에어가 편한 작은 킥커에서 시작한다.', '토 엣지를 세게 파고들지 말고, 보드를 평평하게 두고 토 엣지에 살짝 힘을 준다.', '공중에서는 몸을 가만히 두고 너클을 보며 토 엣지부터 내린다.', 120, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'METHOD_GRAB', '메소드 그랩', '멜론 그랩을 먼저 익히고, 같은 자리인 바인딩 사이 힐 엣지를 앞손으로 잡는다.', '엄지를 보드 윗면에 걸어 단단히 잡는다.', '잡은 채로 백사이드 쉬프티를 더해 보드를 뒤로 비튼다.', 130, 'OPEN', NOW(6), NOW(6)),
    ('BOARD', 'PARK', 'KICKER_FRONTSIDE_360', '킥커 프론트사이드 360', '눈 위에 오르기 전에 트램펄린에서 회전 타이밍을 먼저 익힌다.', '뜨기 전에 몸을 반대로 감고, 머리와 어깨부터 돌린다.', '고개를 들고 어깨 너머로 착지 지점을 찾고, 아래를 내려다보지 않는다.', 140, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_WEDGE_STOP', 'A자 제동', '뒤꿈치를 바깥으로 밀어 스키 뒤쪽을 벌린다.', '스키 앞끝은 조금 떨어뜨려 서로 겹치지 않게 한다.', '무릎을 굽힌 운동 자세를 유지한다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_PLUG_BOGEN', '플루그 보겐', 'A자를 유지한 채 도는 쪽 반대편 바깥 스키에 체중을 더 싣는다.', '상체와 팔은 움직이지 않고 가만히 둔다.', '처음에는 폴 없이 두 손을 바깥 스키 쪽 무릎에 얹고 연습한다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_SIDESLIP', '사이드 슬립', '스키를 경사 가로로 두고 산 위쪽 엣지를 세운 채 선다.', '다리를 펴서 스키를 평평하게 하면 옆으로 미끄러진다.', '멈출 때는 무릎을 산 위쪽으로 굽혀 엣지를 다시 세운다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_STEM_TURN', '슈템 턴', '경사 가로로 선 자세에서 발목, 무릎, 허리를 살짝 굽힌다.', '산 위쪽 스키의 뒤꿈치를 밀어 앞끝이 가려는 쪽을 향하게 한다.', '새 바깥 스키로 체중을 옮기고 안쪽 스키를 끌어와 나란히 맞춘다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_PARALLEL_TURN', '패러렐 턴', '무릎을 살짝 굽히고 상체는 산 아래를 향한다.', '턴을 시작할 때 바깥 다리에 체중을 싣는다.', '안쪽 스키는 들어 올리지 말고 눈 위에서 끌어와 나란히 맞춘다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_HOCKEY_STOP', '하키 스톱', 'A자 제동과 턴으로 멈출 수 있게 된 뒤 연습한다.', '무릎을 굽힌 채 산 아래로 내려가다가 골반과 어깨를 경사 가로로 돌린다.', '멈추는 동안 체중은 산 아래쪽 스키에 싣는다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_CARVING_TURN', '카빙 턴', '골반과 어깨가 아니라 발목과 무릎을 기울여 엣지를 세운다.', '상체와 골반은 흔들리지 않게 가만히 둔다.', '지나간 자리에 긁힌 자국 대신 가는 선이 남았는지 확인한다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_SHORT_TURN', '숏턴', '상체는 산 아래를 향한 채 다리와 스키만 좌우로 돌린다.', '폴은 산 아래쪽으로 곧게 뻗어 찍어 다음 턴을 시작한다.', '한 턴의 끝이 다음 턴의 시작이 되게 일정한 리듬으로 잇는다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_MOGUL', '모글', '다리로 범프를 받아 내고 머리와 어깨 높이는 그대로 둔다.', '시선은 적어도 범프 하나 앞에 두고 길을 미리 정한다.', '턴이 끝날 때마다 폴을 앞쪽 산 아래로 뻗어 찍는다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'RIDING', 'SKI_POWDER', '파우더', '두 스키에 체중을 고르게 나눠 싣는다.', '두 스키가 거의 닿을 만큼 붙여서 탄다.', '가라앉지 않게 스키 앞끝을 산 아래로 두고 속도를 유지한다.', 100, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_SWITCH', '스위치 스키', '속도가 거의 붙지 않는 완만한 곳에서 시작한다.', '볼 어깨를 하나 정하고 그 어깨 너머로 진행 방향을 본다.', '무릎과 발목을 굽히고 턴 바깥 스키에 체중을 싣는다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_OLLIE', '알리', '스키를 모으고 서서 앞으로 기댔다가 골반을 테일 위로 옮긴다.', '팔만 휘두르지 말고 무릎을 다 펴며 스키가 휜 힘으로 뜬다.', '스키가 눈에서 떨어지면 골반을 앞으로 민다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_TAIL_BUTTER', '테일 버터', '평지나 아주 완만한 곳에서 연습한다.', '두 스키를 모은 채 체중을 테일 쪽으로 옮겨 앞끝을 띄운다.', '테일에 체중을 실은 채 두 스키를 함께 돌린다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_NOSE_BUTTER', '노즈 버터', '처음에는 제자리에서 앞으로 체중을 실어 테일을 띄워 본다.', '두 스키를 모은 채 앞끝에 체중을 싣는다.', '상체만 숙이지 말고 골반째 앞으로 옮긴다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_GROUND_180', '그라운드 180', '살짝 웅크렸다가 몸을 들어 올리며 뜬다.', '회전하는 힘은 주로 어깨에서 낸다.', '스키를 나란히, 평평하게 두어 엣지가 걸리지 않게 한다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'TRICK', 'SKI_SHIFTY', '쉬프티', '눈 밖에서 하체와 상체를 서로 반대로 비트는 동작부터 연습한다.', '작은 롤러와 낮은 점프에서 시작한다.', '착지 전에 비튼 몸을 풀어 스키와 상체가 함께 앞을 향하게 한다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_BOX_50_50', '박스 50-50', '낮고 넓어서 뛰지 않고 올라가는 박스부터 시작한다.', '두 스키를 앞으로 향하게, 바닥은 평평하게 두고 미끄러진다.', '시선은 발밑이 아니라 박스 끝에 둔다.', 10, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_STRAIGHT_AIR', '스트레이트 에어', '헬멧을 쓰고 작은 롤러와 작은 점프부터 시작한다.', '발끝이 킥커를 떠날 때 다리를 끝까지 편다.', '살짝 앞으로 기울여 스키 전체가 동시에 닿게 착지한다.', 20, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_SAFETY_GRAB', '세이프티 그랩', '파크 점프를 충분한 속도로 편하게 뛸 수 있을 때 그랩을 시작한다.', '같은 쪽 손으로 부츠 근처 스키 바깥 엣지를 잡는다.', '손을 아래로 뻗지 말고 무릎을 몸 쪽으로 끌어올린다.', 30, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_MUTE_GRAB', '뮤트 그랩', '립에서 무릎을 끝까지 펴서 떠야 몸이 기울지 않는다.', '반대쪽 손으로 반대편 스키의 바인딩 근처 바깥 엣지를 잡는다.', '손을 내리지 말고 무릎을 올리며, 처음에는 잡는 것에만 집중한다.', 40, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_TAIL_GRAB', '테일 그랩', '점프 전에 눈 위에 누워 잡는 동작을 먼저 연습한다.', '두 발을 모으고 무릎을 굽힌 채 뒤로 손을 뻗어 테일 끝을 잡는다.', '테일 끝에서 몇 cm 안쪽의 바깥 엣지를 잡아도 된다.', 50, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_JAPAN_GRAB', '재팬 그랩', '리조트 파크나 트램펄린에서 충분히 익힌 뒤 큰 점프에 쓴다.', '오른손을 오른 무릎 아래로 넣어 왼쪽 스키 부츠 아래 안쪽 엣지를 잡는다.', '뛰기 전에 무릎을 굽히고 손으로 스키를 잡는 동작을 그려 본다.', 60, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_BOX_SLIDE', '박스 슬라이드', '낮은 박스에서 시작한다.', '박스에 오르며 90도 돌아 스키가 박스를 가로지르게 하고 상체는 앞을 본다.', '박스를 떠날 때 몸을 반대로 돌려 스키를 경사와 나란히 해서 착지한다.', 70, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_RAIL_50_50', '레일 50-50', '헬멧을 쓰고, 넓은 박스에 익숙해진 뒤 레일로 넘어간다.', '스키 바닥을 평평하게 두어 엣지가 걸리지 않게 한다.', '미끄러져 넘어질 때 손으로 짚지 말고 넘어지는 쪽으로 몸을 맡긴다.', 80, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_KICKER_180', '킥커 180', '뜨기 전에 상체를 도는 반대쪽으로 살짝 감는다.', '스키를 모아 평평하게 두어 엣지가 걸리지 않게 한다.', '어깨 너머로 착지 지점을 보고 무릎을 부드럽게 굽혀 내린다.', 90, 'OPEN', NOW(6), NOW(6)),
    ('SKI', 'PARK', 'SKI_KICKER_360', '킥커 360', '킥커 180이 확실해진 뒤에 시도한다.', '도는 반대쪽으로 몸을 감았다가 풀면서 돈다.', '회전을 풀자마자 착지 지점을 찾고 몸을 살짝 앞으로 숙여 내린다.', 100, 'OPEN', NOW(6), NOW(6))
ON DUPLICATE KEY UPDATE `code` = `code`;
