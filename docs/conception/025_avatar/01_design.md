# 도트 아바타 꾸미기 (2026-11-19)

## 목표

회원이 도트 캐릭터를 직접 꾸며 프로필로 쓴다. 실제 자기가 입는 스키복처럼 비니, 고글, 자켓, 바지, 장갑, 부츠, 보드를 고르고, 국내 슬로프 명소와 시간대 배경을 고른다. 꾸민 아바타는 글, 댓글, 채팅 옆 아이콘, 프로필 전신, 공유 카드 세 곳에서 쓴다.

## 사용자 결정 (고정)

1. 쓰임새: 프로필 사진 대체 아이콘, 전신 아바타, 공유 카드 모두 지원한다.
2. 캐릭터: 2.5등신, 48x64 캔버스. 보드는 캐릭터 옆에 세워 둔다.
3. 꾸미기 칸 11개: 피부톤, 헤어, 얼굴, 비니, 고글, 자켓, 바지, 장갑, 부츠, 보드, 배경. 스키는 이번 범위가 아니다.
4. 에셋은 예시 파일과 이 문서의 규격서를 주고 외부 작업(사람 또는 AI)으로 만든다. 결과물은 부위별 PNG다.
5. 의상 획득: 일부는 무료, 일부는 활동으로 해금한다. 포인트 구매는 없다.
6. 합성 위치: 저장할 때 서버가 합성한다. 옷장 미리보기만 브라우저에서 합성한다.
7. 사진도 아바타도 없는 회원은 기본 아바타 아이콘을 보여준다.
8. 닉네임을 누르면 전신 아바타 카드 팝업을 띄운다. 이번 범위에 포함한다.
9. 아바타 이미지는 옷 조합 해시를 파일 이름으로 쓴다. 기존 프로필 사진 비용 한도와 분리한다.

시안: `02_base_sketch.html` (브라우저로 열어 확인). 코드로 찍은 방향 확인용이며 실제 에셋의 기준 세트로 쪼개 쓴다.

## 에셋 규격서

> 2026-12-14 확정: 그림체를 C 스티커 마스코트(40x46 격자, 1.6등신, 바깥 외곽선 2칸, 평면 색과 그림자 1단계)로 바꾼다. 스타터 키트와 키트 기반 생성기는 모두 지웠다. 배경 48x48의 (4, 1)에 캐릭터를 놓고 6배로 키워 전신 288x288, 아이콘은 머리 32x32 크롭을 6배 한 192x192다. 데크와 바인딩은 몸 뒤 왼쪽에 세워 두고 왼손으로 잡는다(겹치는 순서: 배경, 데크, 바인딩, 몸, 얼굴, 헤어, 비니, 부츠, 바지, 자켓, 장갑). 피부 기준색은 외곽선, 피부, 그림자, 볼 4색이다. 목록 version은 6이다(12-14 2차 그림 수정). 고글은 비니 위 레이어(GOGGLES)로 따로 고른다. 상세는 `03_art_brief.md`.
>
> 2026-11-20 확정(이전): 사용자 스타터 키트(512x512, 도트 3px)를 쓴다. 칸은 바인딩이 추가돼 12칸이고(`member_avatar.binding_code`), 데크와 바인딩이 캐릭터 앞에 그려진다. 순서와 크기는 `items.json`이 정한다. 상세는 `03_art_brief.md`.
>
> 2026-11-20 변경(이전): 화풍을 고해상도 도트 치비(3/4 각도)로 정했다. 캐릭터 캔버스 80x100, 배경 120x120으로 바뀌고, 피부톤은 기준색 여러 개를 톤별 색 목록으로 바꿔 끼운다. 아래 48x64 수치는 임시 에셋 기준이며, 최신 기준은 `03_art_brief.md`를 따른다. 코드는 캔버스 크기와 피부 기준색을 `items.json`에서 읽는다.

### 캔버스와 기준점

- 캐릭터 부위 PNG: 48x64, 투명 배경, 1배 크기.
- 배경 PNG: 72x72, 불투명.
- 캐릭터를 배경에 놓는 기준점: (12, 6). 발바닥은 캐릭터 캔버스 y=62에 맞춘다.
- 확대는 서버와 브라우저가 최근접 보간(nearest neighbor)으로 정수배만 한다.

### 레이어 순서 (아래에서 위)

배경 → 보드 → 바지 → 부츠 → 자켓 → 장갑 → 몸(머리와 얼굴 피부) → 얼굴 → 헤어 → 비니 → 고글

몸 레이어는 머리와 얼굴 피부만 담는다. 자켓 후드가 턱을 가리지 않도록 자켓 위에 그린다.

### 칸별 규칙

| 칸 | 파일 | 비우기 | 비고 |
|---|---|---|---|
| 피부톤 | 없음 | 불가 | 몸, 얼굴 PNG의 기준 피부색 3단계를 선택한 톤으로 치환한다 |
| 헤어 | `hair/{code}.png`, `hair/{code}.hat.png` | 불가 | 비니를 쓰면 `.hat` 파일(옆머리만)을 쓴다 |
| 얼굴 | `face/{code}.png` | 불가 | 눈, 입, 볼 |
| 비니 | `beanie/{code}.png` | 가능 | |
| 고글 | `goggles/{code}.png` | 가능 | 비니 위에 걸친 위치 기준 |
| 자켓 | `jacket/{code}.png` | 불가 | 팔과 소매 포함 |
| 바지 | `pants/{code}.png` | 불가 | |
| 장갑 | `gloves/{code}.png` | 불가 | |
| 부츠 | `boots/{code}.png` | 불가 | |
| 보드 | `board/{code}.png` | 불가 | 캐릭터 오른쪽에 세운 모습, 바인딩 포함 |
| 배경 | `background/{code}.png` | 불가 | 단색, 아침, 저녁 노을, 야간, 리조트 명소 |

몸(`body/base.png`)은 칸이 아니라 공통 레이어다.

### 팔레트

- 외곽선은 `#2b2235` 하나만 쓴다. 검정(#000)을 쓰지 않는다.
- 재질마다 밝은 색, 기본색, 그림자색 3단계로 칠한다. 빛은 왼쪽 위에서 온다.
- 피부 기준색: 밝은 `#ffd9bf`, 그림자 `#f0b597`, 볼 `#f59a9a`. 이 세 값은 다른 부위에 쓰지 않는다(치환 대상이라서).
- 안티에일리어싱과 반투명 픽셀을 쓰지 않는다. 알파는 0 또는 255.

### 납품 검수 (서버 테스트로 자동 확인)

- 크기, 알파 값, 피부 기준색 오용 여부, 목록 파일과 실제 파일의 일치.

## 아이템 목록

아이템 목록은 DB가 아닌 `shared/avatar/items.json`으로 관리한다. 프론트와 백엔드가 같은 파일을 읽는다(`shared/registration-policies`와 같은 방식). PNG는 `frontend/public/avatar/`에 둔다. 백엔드는 빌드 시 같은 PNG를 리소스로 포함해 합성에 쓴다.

```json
{
  "version": 1,
  "items": [
    { "code": "jacket/retro-band-green", "slot": "JACKET", "name": "레트로 밴드 자켓 그린", "unlock": null },
    { "code": "jacket/night-black", "slot": "JACKET", "name": "나이트 블랙 자켓", "unlock": { "type": "CARPOOL_COMPLETED", "count": 3 } }
  ],
  "skinTones": [ { "code": "skin/1", "light": "#ffd9bf", "shade": "#f0b597", "blush": "#f59a9a" } ],
  "defaults": { "SKIN": "skin/1", "HAIR": "hair/short-brown" }
}
```

- `unlock`이 null이면 무료다.
- 옷을 추가하려면 PNG와 목록을 함께 고쳐 배포한다. 관리자 화면 추가는 범위 밖이다.
- 아이템을 삭제하지 않는다. 판매 중지가 필요하면 `hidden: true`로 목록에서만 감춘다. 이미 입은 회원의 저장값이 깨지지 않게 하기 위해서다.

## 해금

### 조건 초안 (사용자 검수 대상)

| 조건 타입 | 판단 | 예시 보상 |
|---|---|---|
| `POST_WRITTEN` | 본인 글(삭제 제외) 수 | 비니 1종 |
| `COMMENT_WRITTEN` | 본인 댓글(삭제 제외) 수 | 장갑 1종 |
| `CARPOOL_COMPLETED` | 완료된 카풀 참여 수 | 자켓 1종 |
| `RESORT_REPORT_WRITTEN` | 리조트별 리포트 작성 여부 | 해당 리조트 명소 배경 |
| `MARKET_TRADE_COMPLETED` | 거래 완료 수 | 보드 1종 |

익명 글과 익명 댓글은 회원과 연결된 경우에만 센다.

### 판단 방식: 옷장을 열 때 확인

옷장 조회 API에서 조건별 활동 수를 세고, 조건을 채웠지만 `member_avatar_item`에 없는 아이템을 넣는다. (member_id, item_code) 기본 키라 동시 요청에도 중복이 생기지 않는다(`INSERT IGNORE`).

- 글, 댓글, 카풀, 장터 코드를 건드리지 않는다.
- 해금 순간 알림은 없다. 옷장에서 새로 얻은 아이템에 표시한다(`acquired_at`이 마지막 옷장 방문보다 나중).
- 한 번 얻은 아이템은 활동을 지워도 회수하지 않는다.
- 활동 수 쿼리는 회원 ID 조건 인덱스를 쓰는지 구현 때 실행 계획으로 확인한다.

## DB

마이그레이션: `database/production/080_migration_member_avatar.sql`

```sql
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
    background_code VARCHAR(60) NOT NULL,
    icon_image_key VARCHAR(200) NOT NULL COMMENT '얼굴 아이콘 S3 키',
    full_image_key VARCHAR(200) NOT NULL COMMENT '전신 S3 키',
    wardrobe_seen_at DATETIME(6) NULL COMMENT '새 아이템 표시 기준',
    created_at DATETIME(6) NOT NULL,
    updated_at DATETIME(6) NOT NULL,
    INDEX idx_member_avatar_icon_key (icon_image_key),
    INDEX idx_member_avatar_full_key (full_image_key),
    CONSTRAINT fk_member_avatar_member FOREIGN KEY (member_id) REFERENCES member (member_id)
) COMMENT='회원 아바타 착용 상태';

CREATE TABLE IF NOT EXISTS member_avatar_item (
    member_id BIGINT NOT NULL,
    item_code VARCHAR(60) NOT NULL,
    acquired_at DATETIME(6) NOT NULL,
    source VARCHAR(40) NOT NULL COMMENT '해금 조건 타입',
    PRIMARY KEY (member_id, item_code),
    CONSTRAINT fk_member_avatar_item_member FOREIGN KEY (member_id) REFERENCES member (member_id)
) COMMENT='해금으로 얻은 아바타 아이템. 무료 아이템은 넣지 않는다';
```

- 칸이 고정이라 칸별 컬럼으로 둔다. 필수 칸은 NOT NULL로 DB가 막는다.
- 아이템 코드는 파일 목록 기준이라 외래 키가 없다. 서버가 저장 전에 목록과 보유 여부를 검증한다.
- 키 인덱스 두 개는 정리 작업이 "아직 쓰는 파일인지" 확인할 때 쓴다.
- `member.profile_image_url`은 그대로 둔다. 아바타를 저장하면 아이콘 URL을 여기에 넣는다. 사진을 다시 올리면 사진 URL로 바뀌지만 `member_avatar`는 남아 다시 아바타로 돌아올 수 있다.

## 이미지 합성과 저장

### 파일 이름

- 아이콘: `public/avatars/i-{hash}.png`, hash = SHA-256(목록 version + 배경을 뺀 10칸 코드)의 앞 32자.
- 전신: `public/avatars/f-{hash}.png`, hash = SHA-256(목록 version + 11칸 코드)의 앞 32자.
- 같은 조합은 같은 파일이다. 이미 있으면 합성과 업로드를 건너뛴다.
- 내용이 바뀌지 않으므로 `Cache-Control: public, max-age=31536000, immutable`. CDN 무효화를 하지 않는다.
- 에셋 그림을 고치면 목록 `version`을 올린다. 해시가 바뀌어 새 파일이 생긴다. 기존 회원은 다음 저장 때 새 그림이 된다.

### 출력

| 이미지 | 원본 | 확대 | 크기 | 용도 |
|---|---|---|---|---|
| 아이콘 | 캐릭터 얼굴 32x32 크롭 + 단색 배경 | 4배 | 128x128 | `profile_image_url`, 글, 댓글, 채팅 |
| 전신 | 배경 72x72 + 캐릭터 | 4배 | 288x288 | 팝업, 프로필, 공유 카드 |

실측(시안 기준): 아이콘 약 1.9KB, 전신 7~9KB. 회원 1만 명이어도 S3 약 110MB.

### 저장 순서

1. 회원 행을 잠근다(기존 프로필 변경과 같은 순서).
2. 11칸 코드를 목록과 대조한다. 슬롯 불일치, 숨김 아이템, 미보유 해금 아이템이면 400.
3. 해시를 계산하고 S3에 파일이 없으면 합성해서 올린다. 합성은 Java ImageIO로 하며 프로세스당 동시 2개로 제한한다(기존 이미지 처리 제한과 공유).
4. `member_avatar`를 쓰고 `member.profile_image_url`을 아이콘 URL로 바꾼다. 이전 프로필 사진(UUID jpg)이면 기존 수명주기의 정리 예약을 그대로 건다.
5. 이전 아바타 키가 더 이상 아무 회원도 쓰지 않으면 기존 `profile_image_cleanup`에 하루 뒤 정리를 예약한다.

S3 업로드는 DB 트랜잭션 밖에서 먼저 한다. 업로드 후 DB 저장이 실패해도 파일은 해시 키라 다음 같은 조합 저장에 재사용되거나 정리 대상이 된다.

### 정리

- 기존 `profile_image_cleanup` 테이블과 작업을 재사용한다. 키 패턴 검사에 `public/avatars/(i|f)-[0-9a-f]{32}\.png`를 추가하고, 이 패턴은 CDN 무효화를 생략한다.
- 삭제 직전에 `member_avatar`의 두 키 인덱스로 참조를 다시 확인하고, 쓰는 회원이 있으면 삭제하지 않고 작업을 끝낸다.

### 요청 한도

- 아바타 저장: 계정당 24시간 30회, 서비스 전체 24시간 3,000회. 기존 `request_budget_window`를 쓴다.
- 기존 프로필 사진 한도(계정 5회, 전체 30회)는 쓰지 않는다. 무효화 비용이 없기 때문이다.
- 이미 있는 파일을 재사용한 저장도 횟수에 넣는다(DB 쓰기 남용 방지).

## API

| 메서드 | 경로 | 인증 | 설명 |
|---|---|---|---|
| GET | `/api/v1/members/me/avatar/wardrobe` | 필요 | 현재 착용, 보유 아이템 코드, 새 아이템 코드. 해금 판단을 여기서 한다 |
| PUT | `/api/v1/members/me/avatar` | 필요, CSRF | 11칸 코드 저장, 합성, 프로필 아이콘 교체. 응답: 아이콘 URL, 전신 URL |
| PUT | `/api/v1/members/me/avatar/profile` | 필요, CSRF | 사진을 쓰던 회원이 저장된 아바타로 프로필을 되돌린다 |
| GET | `/api/v1/members/{publicId}/avatar-card` | 불필요 | 팝업용. 닉네임, 전신 URL(없으면 null), 아이콘 URL |

- 아이템 목록 자체는 API가 아니라 프론트 정적 파일(`shared/avatar/items.json` 번들)로 읽는다.
- `avatar-card`는 탈퇴 회원이면 404. 차단 관계는 팝업 표시를 막지 않는다(공개 프로필 정보라서). 쪽지 버튼은 기존 차단 규칙을 따른다.
- AI 회원도 같은 응답 형식이다. 응답에 회원 종류를 넣지 않는다.

### 팝업을 위한 기존 응답 변경 (필드 추가만)

| 응답 | 변경 |
|---|---|
| `PostListResponse`, `PostDetailResponse` | 작성자 `writerPublicId` 추가. 익명 글이면 null |
| `ResortReportResponse` | 작성자 `writerPublicId` 추가 |
| 채팅 `SenderDto` | 작성자 `publicId` 확인 후 없으면 추가 |
| `CommentResponse` | 이미 `writer.publicId` 있음. 익명 댓글이면 null인지 확인 |

필드 추가라 기존 클라이언트와 호환된다. **익명 글과 익명 댓글은 `writerPublicId`를 내려주지 않고 팝업을 띄우지 않는다.**

## 화면

### 옷장 `/profile/avatar`

- 미리보기: 부위 PNG를 canvas에 겹쳐 즉시 갱신한다. 피부톤 치환도 브라우저에서 같은 규칙으로 한다.
- 칸 탭 11개, 탭별 아이템 그리드. 잠긴 아이템은 자물쇠와 조건 문구("카풀 3번 완료하면 열려요")를 보여준다. 새로 얻은 아이템에는 표시를 단다.
- 저장: 저장 중 중복 요청을 막고, 실패 사유(한도, 미보유)를 보여준다. 저장하지 않고 나가면 확인한다.
- 공유 카드: 전신 이미지와 닉네임으로 카드 이미지를 브라우저에서 만든다. Web Share API를 쓰고, 지원하지 않으면 이미지 저장으로 대체한다(캐릭터 테스트와 같은 방식).
- `/profile` 설정 화면에 "아바타 만들기" 진입 버튼과, 사진을 쓰는 중이면 "아바타로 바꾸기" 버튼을 둔다.

### 기본 아이콘

`profile_image_url`이 null인 회원은 `frontend/public/avatar/default-icon.png`(고정 1장)를 보여준다. 서버 변경은 없다. 지금 프로필 이미지를 그리는 공용 컴포넌트에서 처리한다.

### 전신 카드 팝업

- 글 목록, 글 상세, 댓글, 채팅, 쪽지, 리조트 리포트, 카풀, 장터의 닉네임과 아이콘을 누르면 띄운다.
- 내용: 전신 이미지(없으면 아이콘 크게), 닉네임, 쪽지 보내기 버튼(로그인 시).
- 열 때 `avatar-card`를 요청하고 같은 회원은 화면 안에서 캐시한다.
- 모바일은 바텀 시트, 데스크톱은 작은 팝오버. 키보드로 열고 닫을 수 있게 한다.

## 영향 범위

- 기존 프로필 사진 업로드, 삭제 계약은 바꾸지 않는다.
- 정리 작업에 키 패턴이 하나 늘어난다. 기존 jpg 정리 동작은 그대로다.
- 응답 DTO 필드 추가로 프론트 타입이 바뀐다. 익명 처리 누락이 가장 큰 위험이라 테스트로 고정한다.
- 백엔드 이미지에 PNG 에셋이 포함되어 이미지 크기가 수백 KB 늘어난다.
- 운영 S3 버킷 정책에 `public/avatars/` 경로 쓰기와 삭제 권한이 필요하다. CloudFront 경로 캐시는 immutable이라 프로필 경로와 다른 동작이 필요한지 확인한다(운영 설정 변경은 사용자 확인 후).

## 테스트

- 에셋 검수: 목록과 파일 일치, 크기, 알파, 피부 기준색 오용.
- 합성: 같은 조합은 같은 해시, 레이어 순서, 비니 착용 시 `.hat` 헤어 사용, 피부톤 치환.
- 저장: 미보유 해금 아이템 거절, 슬롯 불일치 거절, 숨김 아이템 거절, 한도 초과, 회원 행 잠금 하의 동시 저장.
- 해금: 조건 충족 시 한 번만 지급, 동시 옷장 조회에도 중복 없음.
- 정리: 다른 회원이 쓰는 파일은 지우지 않음, 아바타 키는 무효화 생략.
- 팝업: 익명 글과 익명 댓글에 `writerPublicId`가 없음, 탈퇴 회원 404.

## 범위 밖

- 스키, 헬멧, 넥워머 등 추가 칸
- 포인트 구매, 해금 즉시 알림
- 관리자 화면에서 아이템 추가
- 애니메이션(움직이는 아바타)
