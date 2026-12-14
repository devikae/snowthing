-- IKA-97 도트 아바타 꾸미기.
-- 1) member_avatar: 회원당 한 줄. 12칸 아이템 코드와 합성 이미지 S3 키를 저장한다.
--    아이템 코드는 shared/avatar/items.json 기준이라 외래 키가 없다. 서버가 저장 전에 목록과 보유 여부를 검증한다.
--    비니와 고글만 NULL(안 씀)을 허용한다.
--    이미지 키는 옷 조합 해시 파일(public/avatars/i-*.png, f-*.png)이라 같은 조합의 회원끼리 파일을 같이 쓴다.
--    두 키 인덱스는 정리 작업이 "아직 쓰는 파일인지" 확인할 때 쓴다.
-- 2) member_avatar_item: 활동으로 해금한 아이템. 무료 아이템은 넣지 않는다.
--    (member_id, item_code) 기본 키라 옷장 조회가 동시에 와도 INSERT IGNORE로 한 번만 들어간다.
-- 모두 새 테이블이라 이전 앱 이미지에는 영향이 없다. 앱 배포(ddl-auto validate) 전에 적용한다. 두 번 실행해도 안전하다.
-- 설계: docs/conception/025_avatar/01_design.md

CREATE TABLE IF NOT EXISTS member_avatar (
    member_id BIGINT NOT NULL PRIMARY KEY,
    skin_code VARCHAR(60) NOT NULL,
    hair_code VARCHAR(60) NOT NULL,
    face_code VARCHAR(60) NOT NULL,
    beanie_code VARCHAR(60) NULL COMMENT 'NULL이면 안 씀',
    goggles_code VARCHAR(60) NULL COMMENT 'NULL이면 안 씀',
    jacket_code VARCHAR(60) NOT NULL,
    pants_code VARCHAR(60) NOT NULL,
    gloves_code VARCHAR(60) NOT NULL,
    boots_code VARCHAR(60) NOT NULL,
    board_code VARCHAR(60) NOT NULL,
    binding_code VARCHAR(60) NOT NULL,
    background_code VARCHAR(60) NOT NULL,
    icon_image_key VARCHAR(200) NOT NULL COMMENT '얼굴 아이콘 S3 키',
    full_image_key VARCHAR(200) NOT NULL COMMENT '전신 S3 키',
    wardrobe_seen_at DATETIME(6) NULL COMMENT '새 아이템 표시 기준',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    INDEX idx_member_avatar_icon_key (icon_image_key),
    INDEX idx_member_avatar_full_key (full_image_key),
    CONSTRAINT fk_member_avatar_member FOREIGN KEY (member_id) REFERENCES member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='회원 아바타 착용 상태';

CREATE TABLE IF NOT EXISTS member_avatar_item (
    member_id BIGINT NOT NULL,
    item_code VARCHAR(60) NOT NULL,
    acquired_at DATETIME(6) NOT NULL,
    source VARCHAR(40) NOT NULL COMMENT '해금 조건 타입',
    PRIMARY KEY (member_id, item_code),
    CONSTRAINT fk_member_avatar_item_member FOREIGN KEY (member_id) REFERENCES member (member_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='해금으로 얻은 아바타 아이템. 무료 아이템은 넣지 않는다';
