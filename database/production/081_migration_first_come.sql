-- IKA-231 레디스 선착순 이벤트.
-- first_come_event: 관리자가 만든 선착순 이벤트. 정원(capacity)과 신청 받는 시간(opens_at ~ closes_at, KST)을 둔다.
--   만든 뒤에는 바꾸지 않는다. 신청 중에 정원이 바뀌면 레디스의 당첨 수와 어긋나기 때문이다.
-- joined_before: 이 시각 전에 가입한 회원만 신청한다. 관리자가 정하지 않으면 이벤트를 만든(공지한) 시각이다.
--   공지를 보고 계정을 새로 만들어 자리를 더 가져가는 것을 막는다. 관리자가 정할 때는 시작 시각보다 늦을 수 없다.
-- first_come_winner: 당첨 기록. 신청은 레디스 Lua 스크립트가 정원과 중복을 한 번에 확인하고 레디스 스트림(first-come:wins)에 당첨을 쌓는다.
--   소비자 그룹이 스트림을 읽어 이 표에 쓴다. 같은 당첨이 두 번 전달돼도 (이벤트, 회원) 유니크가 한 행만 남긴다.
--   (이벤트, 순번) 유니크는 레디스가 순번을 다시 내준 이상한 경우(데이터 유실 뒤 재시작)를 표에서 막는다.
--   stream_entry_id는 어느 스트림 항목에서 왔는지 추적용이다.
--   회원 FK는 두지 않는다. 기록은 남기고, 회원 정리와 묶이지 않게 point_outbox와 같은 방식으로 둔다.
-- 시각은 KST DATETIME(6)이다.
-- 새 테이블만 만들어 이전 앱 이미지에는 영향이 없다. 앱 배포(ddl-auto validate) 전에 적용한다. 두 번 실행해도 안전하다.
SET NAMES utf8mb4;

CREATE TABLE IF NOT EXISTS first_come_event (
    first_come_event_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    title VARCHAR(100) NOT NULL COMMENT '이벤트 이름',
    capacity INT NOT NULL COMMENT '정원(당첨 인원)',
    opens_at DATETIME(6) NOT NULL COMMENT '신청 시작 시각(이 시각부터)',
    closes_at DATETIME(6) NOT NULL COMMENT '신청 마감 시각(이 시각 전까지)',
    joined_before DATETIME(6) NOT NULL COMMENT '이 시각 전에 가입한 회원만 신청(공지 뒤 새로 만든 계정 막기)',
    created_by_member_id BIGINT NULL COMMENT '만든 관리자',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    CONSTRAINT ck_first_come_event_capacity CHECK (capacity BETWEEN 1 AND 10000),
    CONSTRAINT ck_first_come_event_period CHECK (opens_at < closes_at),
    INDEX idx_first_come_event_opens (opens_at, first_come_event_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='선착순 이벤트';

CREATE TABLE IF NOT EXISTS first_come_winner (
    first_come_winner_id BIGINT NOT NULL AUTO_INCREMENT PRIMARY KEY,
    first_come_event_id BIGINT NOT NULL COMMENT '이벤트',
    member_id BIGINT NOT NULL COMMENT '당첨 회원',
    win_rank INT NOT NULL COMMENT '당첨 순번(1부터)',
    won_at DATETIME(6) NOT NULL COMMENT '레디스가 당첨을 정한 시각',
    stream_entry_id VARCHAR(40) NOT NULL COMMENT '레디스 스트림 항목 ID',
    recorded_at DATETIME(6) NOT NULL COMMENT '이 표에 쓴 시각',
    CONSTRAINT uk_first_come_winner_member UNIQUE (first_come_event_id, member_id),
    CONSTRAINT uk_first_come_winner_rank UNIQUE (first_come_event_id, win_rank),
    CONSTRAINT fk_first_come_winner_event FOREIGN KEY (first_come_event_id)
        REFERENCES first_come_event (first_come_event_id),
    INDEX idx_first_come_winner_member (member_id, first_come_winner_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci COMMENT='선착순 당첨 기록';
