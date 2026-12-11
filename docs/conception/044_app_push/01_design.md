# 앱 푸시 기기 토큰과 알림 발송

티켓: IKA-149 (부모 IKA-145 앱 1차 출시)

## 목표

- iOS, 안드로이드 앱(Expo, 웹뷰)에서 웹 알림(댓글, 답글, 문의 답변, 운영 안내)과 쪽지 도착을 푸시로 받는다.
- 알림을 누르면 앱이 푸시 data의 `url`을 웹뷰로 연다.
- 서버는 FCM, APNs 키를 갖지 않는다. Expo Push API(exp.host)로 보내고, APNs와 FCM 자격증명은 EAS에 올린다.
- 기능 플래그로 발송을 끄고 켠다. 꺼져 있어도 알림 저장, 댓글, 쪽지에는 영향이 없다.

범위 밖: 마케팅, 전체 공지 푸시, 알림 설정 화면 개편, 앱 쪽 구현(권한 요청, 토큰 발급, 알림 탭 이동).

## 검토한 문서

- `029_web_push/01_design.md`: 같은 `NotificationsCreatedEvent`를 AFTER_COMMIT + 전용 풀에서 받아 보낸다. 본문 규칙(`PushMessages`)과 회원당 10개 제한, 계정 이동 upsert를 그대로 따른다.
- `022_notification`, `025_content_report`: 알림을 만드는 곳은 댓글(`NotificationWriter`)과 운영 조치(`ContentModerationService`) 두 곳이다. 둘 다 같은 이벤트를 낸다.
- `022_direct_message`, `032_dm_email_notification`: 쪽지는 `notification`을 만들지 않는다. 메일 설정(`member_notification_setting.dm_email_enabled`)은 메일에만 쓴다.
- `025_member_withdrawal`: 탈퇴 때 `MemberWithdrawalRepository`에서 회원 행을 SQL로 지운다.
- 카풀 요청, 확정은 지금 알림을 만들지 않는다. 카풀 글의 댓글은 댓글 알림으로 이미 온다(이동 경로 `/carpool/...`).
- 새 N:M 관계는 없다. 회원 1 : 기기 N이다.

## 흐름

```
댓글 커밋 → NotificationWriter(REQUIRES_NEW) 알림 저장 → NotificationsCreatedEvent
운영 조치 → 알림 저장 → NotificationsCreatedEvent
쪽지 저장(DirectMessageService.send) → DirectMessageSentEvent
        ↓ 각 트랜잭션 커밋 후 (AFTER_COMMIT)
AppPushListener (@Async appPushTaskExecutor, core 1, max 2, 대기열 500)
    플래그 꺼짐이면 끝
    받는 사람들의 기기 조회 → 기기마다 메시지 한 건 → ExpoPushSender
        100건씩 POST /--/api/v2/push/send
        연결 실패, 429, 5xx: 최대 3번(1초, 2초 간격). 그 밖의 4xx: 포기
        요청마다 본문까지 포함한 마감(timeout x 2). 넘으면 취소하고 연결 실패로 본다
        ticket ok: last_used_at 갱신, ticket id 보관
        ticket DeviceNotRegistered: 기기 삭제
    15분 뒤(taskScheduler에 예약, 실행은 앱 푸시 풀) receipt 확인
        POST /--/api/v2/push/getReceipts (1000개씩)
        receipt DeviceNotRegistered: 기기 삭제
```

- 웹 푸시 리스너(`NotificationPushListener`)와 따로 돈다. 한쪽이 느리거나 실패해도 다른 쪽에 영향이 없다.
- receipt 예약은 메모리에만 있다. 그사이 서버가 다시 뜨면 그 확인은 건너뛴다. 지워졌어야 할 기기는 다음 발송 ticket에서 다시 걸러진다.
- 발송 실패는 경고 로그만 남긴다. 알림은 DB에 있어 앱 안 알림 목록에서 보인다.

## 데이터

`database/production/077_migration_app_push_device.sql`

| 칼럼 | 설명 |
|---|---|
| app_push_device_id | PK |
| member_id | 회원 FK |
| token | Expo 푸시 토큰, VARCHAR(255), 유니크 |
| platform | `ios` 또는 `android` |
| app_version | 앱 버전(선택) |
| created_at, last_used_at | KST |

- 등록은 `INSERT ... ON DUPLICATE KEY UPDATE` 한 문장이다. 같은 기기를 다른 계정이 등록하면 그 행이 지금 계정으로 옮겨진다.
- 토큰은 대소문자를 구분하므로 `utf8mb4_bin`으로 비교한다.
- 등록은 회원 행을 `FOR UPDATE`로 잠근 트랜잭션에서 탈퇴 상태가 아닐 때만 넣는다. 탈퇴도 같은 행을 먼저 잠가 둘이 겹쳐도 탈퇴 뒤에 기기가 남지 않는다.
- DeviceNotRegistered 삭제는 `last_used_at`이 그 발송 시각 이하인 행만 지운다. 그사이 앱을 다시 설치해 같은 토큰으로 등록한 기기(iOS는 재설치해도 토큰이 같다)는 남는다.
- 회원당 최근 10개 기기만 남긴다.
- 삭제 시점: 로그아웃(앱이 삭제 API 호출), DeviceNotRegistered(ticket, receipt), 회원 탈퇴.

## API

모두 로그인 필수. 위임 토큰과 API 토큰은 401(웹 푸시와 같은 규칙). 앱이 Expo 토큰을 받아 웹뷰 브리지로 넘기면 웹이 로그인 세션으로 부른다.

| API | 설명 |
|---|---|
| `POST /api/v1/push/devices` | `{ token, platform: ios\|android, appVersion }`. 204. 토큰이 `ExponentPushToken[...]`, `ExpoPushToken[...]` 모양이 아니면 400 `PUSH_003`. 플래그가 꺼져 있어도 받는다 |
| `DELETE /api/v1/push/devices/{token}` | 내 기기만 지운다. 없어도 204. 대괄호는 URL 인코딩(`%5B`, `%5D`) |

## 푸시 본문

잠금 화면에 그대로 보이므로 작성자 이름, 댓글과 쪽지 내용은 넣지 않는다. 제목은 "눈팅".

| 종류 | 본문 | data.url |
|---|---|---|
| 댓글, 답글, 문의 답변, 운영 안내 | 웹 푸시와 같음(`PushMessages`) | 웹 푸시와 같음 |
| 쪽지 | 새 쪽지가 도착했어요 | `/messages/{쪽지 ID}` |

- `sound: default`, `priority: high`.

## 결정과 대안

### 발송: Expo Push API (FCM, APNs 직접 연동 대신)

- 서버에 두 플랫폼 키와 두 프로토콜을 둘 필요가 없다. 앱이 Expo라 토큰도 Expo 토큰이다.
- 대가: Expo 서비스에 의존하고, 실패 원인이 ticket과 receipt 두 단계로 나뉜다. 둘 다 확인한다.

### 수신 거부

- 지금 있는 알림 설정은 쪽지 메일(`dm_email_enabled`) 하나뿐이고 메일 채널 설정이다. 앱 푸시에는 쓰지 않는다.
- 앱 푸시를 원하지 않으면 기기 설정에서 알림 권한을 끈다(OS가 막는다). 종류별 끄기와 설정 화면은 범위 밖(티켓)이라 후속으로 둔다.

### 쪽지도 보낸다

- 웹 푸시는 쪽지를 보내지 않는다(029 범위 밖). 앱은 쪽지가 주된 알림 대상이라 이번에 이벤트를 하나 추가했다. 웹 푸시까지 넓히는 것은 웹 화면 문구 확인이 필요해 하지 않았다.

### 재시도

- 요청 단위로 3번까지. 같은 스레드에서 기다리므로 Expo가 오래 죽어 있으면 그동안 다음 발송이 밀린다. 대기열이 차면 버리고 로그만 남긴다.
- ticket 단위 오류(MessageRateExceeded 등)는 다시 보내지 않는다. 같은 알림이 늦게 두 번 오는 것보다 한 번 놓치는 쪽을 택했다.

## 운영 설정

| 환경 변수 | 값 |
|---|---|
| `SNOWTHING_APP_PUSH_ENABLED` | `true`면 발송. 기본 `false` |
| `EXPO_ACCESS_TOKEN` | 선택. Expo 프로젝트에서 향상된 푸시 보안을 켰을 때만. 비밀값 |

- 두 변수 모두 `compose.prod.yml`에 전달 줄을 넣었다. 값은 운영 `prod.env`에 사용자가 넣는다.

## 검증

- 단위(`ExpoPushSenderTest`): 100건 묶음, 메시지 모양, ticket DeviceNotRegistered, 503과 연결 실패 재시도, 429 상한, 400 재시도 없음, receipt 판정.
- 통합(`AppPushIntegrationTest`, MySQL): 등록과 비로그인 401, 400 검증, 계정 이동, 10개 제한, 인코딩된 토큰으로 내 기기만 삭제, 댓글 알림 후 Expo 발송과 본문에 댓글 내용 없음, 쪽지 후 `/messages/{id}` 발송, ticket과 receipt의 DeviceNotRegistered 삭제, Expo 503에서 기기와 알림 유지, 탈퇴 시 삭제.

## 후속

- 앱: 권한 요청 시점, 토큰 발급 뒤 브리지로 웹에 전달, 웹이 등록 API 호출, 로그아웃 때 삭제 API 호출, 알림 탭 시 `data.url`로 웹뷰 이동.
- 종류별 푸시 끄기(설정 화면 개편 때).
- 실기기 도착 확인(EAS에 APNs 키, FCM 서비스 계정 등록 뒤).
