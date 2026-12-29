# 리프트와 슬로프 운행 상태 (IKA-233, 2026-12-22)

## 목표

- 국내 리조트의 리프트와 슬로프 운행 상태를 관리자가 직접 넣는다. 공식 사이트 형식이 제각각이라 자동 수집(030 운영 현황판)은 네 곳만 된다.
- 넣은 값을 공개 읽기 API로 내보낸다. 파우더스 서버가 서버 대 서버로 받아 쓴다.
- 그날 수정이 없으면 응답에서 오래된 값(stale)임을 알 수 있다.

## 범위

PR을 셋으로 나눈다.

1. 백엔드: 리프트 표, 현재 상태와 이력 표(082), 관리자 API, 공개 API.
2. 관리자 화면: 리조트를 골라 리프트와 슬로프 상태를 바꾸는 화면.
3. 사용자 화면: 리조트별 열림 표시와 전국 목록의 열린 슬로프 수.

제외: 해외 리조트, 자동 수집기(030) 변경, 리프트 추가와 삭제 화면.

## 기존 구조 재사용

| 무엇 | 있던 것 | 이번 |
|---|---|---|
| 리조트 | `resort` (code, 이름, 지역, route 좌표, country) | 그대로. 대상은 활성 국내 리조트(`Resort.isServiceTarget`) |
| 슬로프 목록 | `slope` (054, 제원) | 그대로. slope_id로 상태를 붙인다 |
| 리프트 | `slope.lift_name` 문자열(쉼표 구분)만 있음 | `lift` 표를 새로 두고 lift_name을 쪼개 채운다 |
| 운영 현황(자동 수집) | `resort_slope_status` (리조트당 JSON 스냅샷) | 손대지 않는다. 출처와 성격(자동, 공식 사이트 원문)이 달라 섞지 않는다 |
| 관리자 권한 | `/api/v1/admin/**`는 ROLE_ADMIN, 조치 기록 `admin_action_log` | 그대로 쓴다 |
| 공개 경로 | `/api/v1/public/**` permitAll | 그대로 쓴다 |

## 데이터 모델 (082)

### lift

| 열 | 형식 | 설명 |
|---|---|---|
| lift_id | BIGINT PK | 응답의 리프트 id |
| resort_id | BIGINT FK resort | |
| name | VARCHAR(100) | UNIQUE(resort_id, name) |
| display_order | INT | 처음 나온 슬로프 순서, 같은 슬로프 안에서는 적힌 순서 |

- 국내 slope.lift_name을 `JSON_TABLE`로 쪼개 넣는다(INSERT IGNORE). 로컬 복사본 기준 11개 리조트 73개.
- 슬로프 제원이 없는 리조트(비발디파크)는 리프트도 없다. 필요하면 후속 마이그레이션으로 넣는다.

### facility_operation (현재 값)

시설 하나당 한 줄. 관리자가 처음 바꿀 때 생긴다. 줄이 없으면 미입력(UNKNOWN).

| 열 | 설명 |
|---|---|
| resort_id | 리조트별 조회용 |
| facility_type, facility_id | LIFT + lift_id 또는 SLOPE + slope_id. UNIQUE |
| day_status | OPEN(운행), PREPARING(준비 중), CLOSED(운휴) |
| night_status | 같은 값 또는 NULL(야간 정보 없음) |
| reason | 사유, 선택, 100자 |
| updated_at, updated_by_member_id | 마지막 수정 시각(KST)과 관리자 |

### facility_operation_history (이력)

바뀔 때마다 바뀐 뒤 값을 한 줄씩 쌓는다. 같은 값을 다시 저장하면 쌓지 않는다. 지우지 않는다.

## 결정과 대안

- 주간과 야간: 기존 현황판이 주간, 야간을 나눠 두어 그 구분을 따랐다. 백야(lateNight)는 국내 일부만 있어 넣지 않았다.
- 상태 셋(운행, 준비 중, 운휴): 개장 전 정설 중인 슬로프를 운휴와 구분하려고 준비 중을 둔다.
- 다형 참조(facility_type + facility_id): 리프트와 슬로프 상태를 한 표에 두어 리조트 단위 조회가 쿼리 하나로 끝난다. FK를 걸 수 없어서 서비스가 저장 전에 리조트 소속을 확인한다. 대안은 lift_operation, slope_operation 두 표. 컬럼이 같아 하나로 뒀다.
- slope 표에 상태 열을 붙이지 않은 이유: slope는 스크립트로 만드는 제원 표라 손으로 바꾸는 값과 섞으면 다시 만들 때 덮인다.
- 동시 저장: 저장할 때 resort 줄을 `SELECT ... FOR UPDATE`로 잠근다. 두 관리자가 같은 시설의 첫 줄을 동시에 만들 때 UNIQUE 충돌로 500이 나지 않는다. 저장은 하루 몇 번이라 잠금 경합은 없다.
- 공개 인증: 공식 안내를 옮긴 공개 정보라 서비스 키 없이 공개 읽기로 했다. 관리자 닉네임은 공개 응답에 넣지 않는다. 남용이 보이면 기존 API 토큰(`ApiTokenScope`) 방식으로 바꾼다.
- stale 기준: KST 오늘 날짜에 수정이 없으면 stale. 리조트 단위(시설 중 가장 최근 수정)와 시설 단위 둘 다 준다. 시간 단위 기준(예: 3시간)은 리조트마다 운영 시간이 달라 쓰지 않았다.
- 캐시: `Cache-Control: public, max-age=60, stale-while-revalidate=60`. 관리자가 바꾼 값이 1~2분 안에 보인다. 서버 캐시는 두지 않는다(쿼리 4번, 국내 리조트 10여 곳).

## API

### 공개 (로그인 없음)

- `GET /api/v1/public/resort-operations`: 활성 국내 리조트 전체, 표시 순서(display_order, id)대로.
- `GET /api/v1/public/resort-operations/{resortCode}`: 한 곳. 없거나 해외, 비활성이면 404 `RESORT_001`.

```json
{
  "generatedAt": "2026-12-22T09:00:00.123+09:00",
  "resorts": [
    {
      "resortCode": "YONGPYONG",
      "resortName": "모나용평",
      "regionName": "강원 평창",
      "latitude": 37.6450000,
      "longitude": 128.6800000,
      "lastUpdatedAt": "2026-12-22T08:10:00.000+09:00",
      "stale": false,
      "openSlopeCount": 12,
      "totalSlopeCount": 21,
      "openLiftCount": 8,
      "totalLiftCount": 12,
      "lifts": [
        { "id": 31, "name": "옐로우", "difficulty": null, "dayStatus": "OPEN", "nightStatus": "UNKNOWN", "reason": null, "updatedAt": "2026-12-22T08:10:00.000+09:00", "stale": false }
      ],
      "slopes": [
        { "id": 512, "name": "레드", "difficulty": "INTERMEDIATE", "dayStatus": "CLOSED", "nightStatus": "CLOSED", "reason": "강풍", "updatedAt": "2026-12-22T08:10:00.000+09:00", "stale": false }
      ]
    }
  ]
}
```

- 상태 값: `OPEN`, `PREPARING`, `CLOSED`, `UNKNOWN`(넣은 적 없음).
- 열린 수: 주간이나 야간 중 하나라도 OPEN.
- 식별자: 리조트는 `resortCode`(대문자와 밑줄, 바꾸지 않음. 슬로프캠, 개장일과 같은 코드). 리프트와 슬로프는 DB id(`lift_id`, `slope_id`)이고 이름도 함께 준다. 좌표는 리조트 대표 좌표(카풀 길찾기 도착점)이며 없으면 null.

### 관리자 (ROLE_ADMIN)

- `GET /api/v1/admin/resort-operations`: 공개 목록과 같은 모양(캐시 없음).
- `GET /api/v1/admin/resort-operations/{resortCode}`: 시설마다 `updatedBy`(관리자 닉네임)가 더 있다.
- `PUT /api/v1/admin/resort-operations/{resortCode}`: 바꿀 시설만 보낸다. "전체 운행"은 화면이 모든 시설을 담아 보낸다.

```json
{ "changes": [ { "facilityType": "SLOPE", "facilityId": 512, "dayStatus": "CLOSED", "nightStatus": null, "reason": "강풍" } ] }
```

- 다른 리조트 시설이나 같은 대상 두 번은 400 `ADMIN_018`이고 아무것도 저장하지 않는다.
- 바뀐 시설이 있으면 조치 기록 `RESORT_OPERATION_UPDATE` 한 줄(대상 `RESORT_OPERATION`, 리조트 코드).

## 테스트

- 통합(실제 DB, SecurityConfig, 로그인 세션): 공개 조회 비로그인 200과 Cache-Control, 미입력 UNKNOWN과 stale, 일반 회원 403과 비로그인 401(값 그대로), 저장 후 공개 반영, 이력과 조치 기록, 공개 응답에 관리자 닉네임 없음, 같은 값 재저장 시 이력 그대로, 전체 운행, 다른 리조트 시설과 중복 400, 없는 리조트와 해외 리조트 404, 어제 값 stale.
- 마이그레이션: 로컬 복사본에 두 번 적용해 리프트 73개, 두 번째 실행에 늘지 않음을 확인.
