# 파우더스 연동: 오늘의 설질과 슬로프 상세 (IKA-234, 2026-12-22)

## 목표

- 파우더스 스키장 화면의 "오늘의 설질"이 눈팅 설질 제보를 보여 준다. 파우더스에서 입력한 설질은 눈팅에도 같은 제보로 남는다(같은 데이터, 양방향).
- 파우더스에서 코스(예: 용평 "메가그린")를 누르면 눈팅 슬로프맵에 있는 그 슬로프 정보를 보여 준다.
- 리프트와 슬로프 운행 상태(`/api/v1/public/resort-operations`, IKA-233)와 같은 식별자를 쓴다.

## 조사 결과

| 무엇 | 있던 것 | 이번 |
|---|---|---|
| 설질 제보 | `resort_report`(리조트, 작성 회원, 100자 글, KST 시각, 상태). 사진 없음. 회원 하루 5건, 10월부터 4월까지, 웹 쓰기 한도(`ContentWriteRateLimiter`), 자동 검수(`ModerationEnqueuer`) | 그대로 쓴다. 새 표 없음 |
| 설질 조회 | `GET /api/v1/resort-reports/today?resortId=`(공개, 쪽 번호, `canDelete` 포함) | 다른 앱용으로 리조트 코드와 요약을 붙인 공개 조회를 더한다 |
| 슬로프 제원 | `slope`(이름, 현지 이름, 공식 난이도, 길이, 평균과 최대 경사, 폭, 리프트, OSM way ID, 출처). `GET /api/v1/slopes/resorts/{code}`, `GET /api/v1/slopes/{id}` 공개, 5분 캐시 | 그대로 쓰고 응답에 별칭과 대표 좌표를 더한다 |
| 슬로프 설명, 사진 | 없음. 웹캠은 리조트 단위(`resort_camera`)라 슬로프에 묶이지 않는다 | 만들지 않는다 |
| 파우더스 계정 연결 | `partner_connection`(079). OAuth2 인가 코드와 PKCE. 파우더스 서버가 `/api/v1/auth/partner/token`으로 가명 ID(`snowthingUserId`)와 닉네임만 받는다. 눈팅 토큰은 주지 않는다 | 가명 ID와 클라이언트 비밀값으로 회원을 찾는다 |
| 파우더스 "눈팅에 올리기" | API가 아니다. 요약 카드를 만들어 사진에 저장, 글 복사한 뒤 `https://snowthing.org/posts/create`를 앱 안 브라우저로 연다. 회원은 눈팅 웹 로그인으로 직접 쓴다 | 연결하지 않은 사용자의 길로 그대로 쓴다 |
| 파우더스 설질 | 파우더스 서버에 따로 있다(`/v1/resorts/{id}/snow-conditions`, 종류 5개와 80자 메모, 사진) | 파우더스가 눈팅에 보낼 때 글로 바꾼다 |

## 결정 사항

| 항목 | 결정 | 고려한 다른 선택지 |
|---|---|---|
| 슬로프 조회 | 기존 `/api/v1/slopes/**`를 그대로 쓰고 필드만 더한다 | `/api/v1/public/` 아래 새 경로(같은 데이터를 두 곳에서 내보내 바뀔 때 둘 다 고쳐야 함) |
| OSM 짝 맞추기 | OSM way ID(이미 있음)가 첫째, 이름과 별칭이 둘째, 대표 좌표가 셋째 | 좌표만(코스가 붙어 있는 리조트에서 틀림), 별칭 표를 사람이 채움(500개라 오래 걸림) |
| 별칭과 좌표 출처 | 빌드 스크립트가 저장소의 OSM 응답에서 뽑아 마이그레이션(083)으로 넣는다 | 애플리케이션이 시작할 때 계산(백엔드가 스크립트 파일을 읽어야 함) |
| 설질 조회 | `/api/v1/public/resorts/{resortCode}/snow-reports`, 60초 공개 캐시 | 기존 `/resort-reports/today` 재사용(리조트 ID를 알아야 하고 `canDelete`가 섞임) |
| 쓰기 인증 | 서버끼리. HTTP Basic(클라이언트 ID와 비밀값) + 몸통의 가명 ID | 눈팅 토큰을 파우더스에 발급(토큰 보관과 갱신이 파우더스에 생기고, 연결 설계의 "토큰을 주지 않는다"를 깸) |
| 동의 | 동의 항목에 `resort_report`를 더하고 동의 화면에 한 줄 더한다. 동의 요청은 화면이 보여 준 항목을 함께 보내고, 새 항목이 없으면(배포 전에 연 탭) 예전 항목만 남긴다. 이 항목 없이 연결한 회원은 403 `AUTH_039`로 다시 연결하게 한다 | 기존 동의로 바로 허용(회원이 동의하지 않은 쓰기가 생김) |
| 연결 안 한 사용자 | (2026-12-23 주인 결정으로 바뀜) 눈팅에 "파우더스 사용자"로 남긴다. 회원 없이 `source=POWDERS`와 파트너 사용자 키(`partnerUserKey`)로 기록하고, 키별로 하루 5건과 분당 6회를 센다. 처음 결정은 눈팅에 쓰지 않고 연결을 권하는 것이었다 | 파우더스 공용 회원 계정(회원 한 명의 하루 5건에 모든 사용자가 묶이고 탈퇴, 정지 같은 회원 규칙이 섞임), 연결 회원만(처음 결정) |
| 남용 방지 | 웹과 같은 회원 예산(하루 5건, 쓰기 연타 한도)에 더해 파트너 한도: 회원 분당 6회, 파트너 전체 분당 120회 | 파트너 한도만(웹과 앱을 오가며 한도를 두 배로 쓸 수 있음) |
| 재전송 | `Idempotency-Key`(UUID)를 받으면 같은 키는 처음 응답을 돌려준다(웹과 같은 처리기) | 재전송 금지(네트워크가 끊기면 쓰였는지 알 수 없음) |
| 사진 | 이번에는 없음. 눈팅 설질 제보에 사진이 없다 | 사진 칸 추가(이미지 검수, 저장소 비용, 웹 화면까지 바뀜) |

## API 계약

### 식별자

- 리조트: `resortCode`(대문자와 밑줄, 바뀌지 않음). 운행 상태, 슬로프캠, 개장일과 같은 코드.
- 슬로프: `slope_id`(숫자). 운행 상태 응답의 슬로프 `id`와 같은 값이다. 같은 슬로프면 바뀌지 않는다.
- OSM way ID: 양수는 OSM 선. 음수는 두 가지다. `-10^12`보다 크면(예: `-213573381`) OSM 면 슬로프이고 절댓값이 OSM way ID. `-10^12` 이하는 눈팅이 공식 맵을 보고 그린 선이라 OSM에 없다.
- 제보: `reportId`(숫자).
- 웹 주소: 리조트 `https://snowthing.org/resorts/{slug}`, 슬로프 `https://snowthing.org/slopes/{slug}/{slopeId}`. slug는 `resortCode`를 소문자로 바꾸고 `_`를 `-`로 바꾼 값(`NISEKO_HIRAFU` → `niseko-hirafu`).

### 오늘의 설질 (공개)

`GET /api/v1/public/resorts/{resortCode}/snow-reports?limit=5`

- 인증 없음. `Cache-Control: max-age=60, public, stale-while-revalidate=60`.
- `limit` 1~20(기본 5). 범위 밖은 400 `REPORT_007`. 국내 서비스 대상이 아닌 리조트는 404 `RESORT_001`.
- 오늘은 KST 날짜. 숨김과 삭제된 제보는 빠진다. 최신순, 같은 시각이면 ID 큰 순.

```json
{
  "resortCode": "YONGPYONG",
  "resortName": "용평리조트",
  "date": "2026-12-22",
  "todayCount": 3,
  "latestReportedAt": "2026-12-22T10:41:00+09:00",
  "reports": [
    { "reportId": 1201, "content": "압설, 레드 오전 상태 좋아요", "authorNickname": "보드타는곰", "createdAt": "2026-12-22T10:41:00+09:00" }
  ]
}
```

### 설질 쓰기 (파트너 서버만)

`POST /api/v1/partner/resort-reports`

- 헤더: `Authorization: Basic base64(client_id:client_secret)`(스킴은 대소문자 무관, ID와 비밀값은 RFC 6749 2.3.1대로 폼 인코딩해도 된다), `Content-Type: application/json`, 선택 `Idempotency-Key: <UUID>`.
- 몸통: 작성자는 둘 중 하나만 준다.
  - 연결한 사용자: `snowthingUserId`(계정 연결 때 받은 가명 ID). 그 회원 닉네임으로 남는다.
  - 연결하지 않은 사용자: `partnerUserKey`(32~64자, 영문 대소문자, 숫자, `-`, `_`). 파우더스 사용자 ID 원문은 보내지 않는다. "파우더스 사용자"로 남는다. 권장: HMAC-SHA256(파우더스만 아는 비밀값, 파우더스 사용자 ID)의 16진수 64자. 그냥 SHA-256이면 ID를 하나씩 넣어 보는 방법으로 되돌릴 수 있다.
  - 그 밖에 `resortCode`, `content`(1~100자, 앞뒤 공백은 지움).
- 성공 201. 웹 제보와 같은 모양이고 `source`(SNOWTHING 또는 POWDERS)가 붙는다.

```json
{ "snowthingUserId": "Qm9v...43자", "resortCode": "YONGPYONG", "content": "압설, 레드 오전 상태 좋아요" }
```

```json
{ "reportId": 1201, "resortId": 3, "resortName": "용평리조트", "resortCode": "YONGPYONG", "authorNickname": "보드타는곰", "source": "SNOWTHING", "content": "압설, 레드 오전 상태 좋아요", "createdAt": "2026-12-22T10:41:00+09:00", "canDelete": true }
```

연결하지 않은 사용자:

```json
{ "partnerUserKey": "9f2c...64자 16진수", "resortCode": "YONGPYONG", "content": "슬러시, 오후부터 무거워요" }
```

```json
{ "reportId": 1202, "resortId": 3, "resortName": "용평리조트", "resortCode": "YONGPYONG", "authorNickname": "파우더스 사용자", "source": "POWDERS", "content": "슬러시, 오후부터 무거워요", "createdAt": "2026-12-23T14:05:00+09:00", "canDelete": false }
```

| 상태 | 코드 | 뜻 | 파우더스가 할 일 |
|---|---|---|---|
| 401 | AUTH_031 | 클라이언트 ID나 비밀값이 틀림, 헤더 형식 틀림 | 설정 확인. 사용자에게는 일시 오류 |
| 403 | AUTH_038 | 연결 없음, 끊김, 탈퇴, 정지 | 연결 해제로 표시하고 연결을 권한다 |
| 403 | AUTH_039 | 설질 제보 동의 전 연결 | 다시 연결을 권한다 |
| 400 | COMMON_001 | 빈 내용, 100자 넘음, `partnerUserKey` 형식 틀림 | 입력 확인 |
| 400 | AUTH_040 | `snowthingUserId`와 `partnerUserKey`를 둘 다 줬거나 둘 다 안 줬다 | 하나만 보낸다 |
| 403 | AUTH_041 | 연결하지 않은 사용자 제보를 받지 않는 앱(지금은 파우더스만 받는다) | 설정 확인 |
| 403 | REPORT_004 | 5월부터 9월(제보 시즌 밖) | 눈팅에 보내지 않음 |
| 404 | RESORT_001 | 국내 서비스 대상이 아닌 리조트 | 눈팅에 보내지 않음 |
| 429 | REPORT_003 | 회원이나 파트너 사용자 키 하루 5건 넘음 | 파우더스에만 남김 |
| 429 | AUTH_037, COMMON_003 | 파트너 한도, 쓰기 연타 한도 | 나중에 다시 |

### 슬로프 목록과 상세 (공개, 기존)

- `GET /api/v1/slopes/resorts/{resortCode}`: 리조트와 슬로프 전체, 슬로프 사이 관계. 5분 공개 캐시.
- `GET /api/v1/slopes/{slopeId}`: 슬로프 하나와 이웃, 경사가 비슷한 국내와 일본 슬로프.
- 슬로프 항목에 더한 필드: `aliases`(OSM 이름 태그 가운데 눈팅 이름과 다른 값, 없으면 빈 목록), `centerLat`, `centerLon`(가장 긴 선의 길이 중간, 선이 없으면 null).

```json
{
  "id": 41, "name": "메가그린", "nameLocal": null, "officialDifficulty": "초중급", "difficulty": "INTERMEDIATE",
  "lengthM": 1000, "avgGradient": 8.5, "maxGradient": 15.6, "widthM": null, "liftName": "메가그린",
  "osmWayIds": [533401532], "aliases": ["Mega Green"], "centerLat": 37.638831, "centerLon": 128.675501,
  "sourceUrl": "https://www.yongpyong.co.kr/kor/skiNboard/slope/introduce.do", "checkedAt": "2026-11-20"
}
```

## 데이터 (083)

- `slope.center_lat`, `slope.center_lon`(DECIMAL(9,6)), `slope.osm_aliases`(VARCHAR(300), " | "로 구분). 모두 NULL 허용이라 이전 애플리케이션과 호환된다.
- 값은 `scripts/slope-data/build_slope_geo.py`가 만든다. 입력은 운영과 같은 마이그레이션을 적용한 DB의 슬로프 목록이다. 502개 가운데 478개에 값이 들어간다(좌표 478, 별칭 279). 나머지 24개는 OSM 선이 없다.
- UPDATE는 (리조트 코드, 슬로프 이름)으로 찾는다. 두 번 실행해도 같다.

## 보안

- 쓰기 경로는 쿠키로 인증하지 않아 CSRF를 건너뛴다. 클라이언트 비밀값은 상수 시간 비교, 32바이트 이상.
- 가명 ID는 클라이언트마다 다르다. 다른 앱의 가명 ID로는 쓸 수 없다(`client_id`와 `subject`를 함께 찾는다).
- 회원이 연결을 끊거나 탈퇴하면 바로 쓸 수 없다. 기존 웹훅으로 파우더스도 연결을 끊는다.
- 파우더스 서버의 비밀값이 새면 연결한 회원 이름으로 제보를 쓸 수 있다. 하루 5건과 자동 검수로 피해를 줄이고, 비밀값을 바꾸면 바로 막힌다.
- 연결하지 않은 사용자 제보(086): `resort_report.member_id`를 NULL로 두고 `source=POWDERS`, `partner_user_key`를 남긴다. 키는 파우더스가 만든 해시라 눈팅은 원래 사용자를 알 수 없다. 키를 바꿔 가며 보내면 키별 한도는 피할 수 있으므로 파트너 전체 분당 120회와 자동 검수, 관리자 숨김과 삭제가 마지막 방어선이다.
- 키별 하루 5건은 `resort_report_guest_quota`(출처, 키, KST 날짜) 한 행을 `INSERT ... ON DUPLICATE KEY UPDATE`로 올리고 같은 트랜잭션에서 읽어 지킨다. 회원 제보처럼 잠글 회원 행이 없어서다. 같은 키로 동시에 보내도 5건을 넘지 않는다.
- 키는 대소문자를 구분한다(utf8mb4_bin). 자동 검수는 회원이 없는 제보를 `content_moderation.partner_author_key`(출처:키)로 묶어 같은 사용자의 같은 내용 중복 규칙을 회원 제보처럼 적용한다.

## 파우더스 쪽 할 일 (다른 작업자)

- 서버: 스키장 화면 설질을 눈팅 공개 조회로 받아 60초 캐시한다. 파우더스 자체 제보와 합칠 때 눈팅에 보낸 제보는 돌려받은 `reportId`로 중복을 뺀다. 응답을 잃은 뒤 연결이 끊겨 `reportId`를 못 받았으면 같은 닉네임과 내용으로 거른다(연결이 끊긴 회원에게는 재전송 결과를 돌려주지 않는다).
- 서버: 사용자가 설질을 쓰고 리조트가 눈팅 국내 리조트면 `POST /api/v1/partner/resort-reports`를 부른다. 눈팅 계정이 연결되어 있으면 `snowthingUserId`, 아니면 `partnerUserKey`(HMAC-SHA256 권장, 위 계약 참고)로 보낸다. 내용은 "{종류 한글}, {메모}"(100자 이내). `Idempotency-Key`는 파우더스 제보 ID로 만든 UUID. 403 AUTH_038, AUTH_039를 받으면 앱에 다시 연결을 알린다.
- 서버: 파우더스 스키장 ID와 눈팅 `resortCode` 대응표(운행 상태 연동에 이미 있는 것을 쓴다).
- 앱: 코스를 누르면 OSM way ID로 눈팅 슬로프를 찾고(없으면 이름, 별칭, 좌표), 제원과 "눈팅에서 보기" 링크를 보여 준다.
- 앱: 연결하지 않은 사용자의 제보는 눈팅에 "파우더스 사용자"로 보인다는 안내를 입력 화면에 둔다. 연결하면 내 닉네임으로 올라간다는 안내도 함께. 다시 연결이 필요한 사용자(AUTH_039)는 연결을 권한다.
