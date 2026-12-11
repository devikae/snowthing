# 앱 심사 요건 점검표 (IKA-151)

- 티켓: IKA-151 (부모 IKA-145 앱 1차 출시)
- 기준일: 2026-12-12 (KST)
- 전제: 아래 PR이 모두 머지된 상태를 기준으로 점검했다.
  - 웹 #251 (IKA-147 앱 웹뷰 화면 정리와 앱 브리지)
  - 백엔드 #253 (IKA-148 앱 소셜 로그인) → #254 (IKA-150 Apple 로그인) → #252 (IKA-149 앱 푸시)
  - 앱 devikae/snowthing-mobile #1 (IKA-146 Expo 셸과 웹뷰)
- 이 작업의 PR: snowthing `ika-151-app-review-requirements`(웹, 백엔드), snowthing-mobile `ika-151-app-review-requirements`(앱 로그인 화면 링크)
- 기준 문서: App Store Review Guidelines 1.2, 3.1.1, 4.2, 4.8, 5.1.1, App Privacy, Google Play 사용자 제작 콘텐츠 정책, 계정 삭제 요구사항, 데이터 보안 양식, 콘텐츠 등급(IARC)

상태 표기

- 충족: 이미 있던 기능이나 전제 PR로 요건을 채운다.
- 보완함: 이 작업에서 고치거나 더했다.
- 주인 몫: 스토어 콘솔 입력, 운영 계정 생성처럼 코드 밖에서 주인이 해야 한다.

## 1. 점검표

| 요건 | 내용 | 상태 | 근거 파일 |
|---|---|---|---|
| 1.2 필터링 | 글을 올리기 전에 걸러 낸다. 금칙어 보류, 새 회원과 비회원의 연락처 글 보류(IKA-122), 스팸 필터, AI 자동 검열(켜져 있을 때), 라이브톡 금칙어 보류와 도배 제한 | 충족 | `backend/.../contentfilter/`, `backend/.../moderation/`, `docs/conception/031_ai_moderation/01_design.md`, `docs/conception/035_spam_filter/01_design.md`, `docs/conception/038_live_chat_ops/` |
| 1.2 신고 (글, 댓글, 쪽지) | 글, 댓글, 받은 쪽지마다 신고 버튼. 비회원도 글과 댓글을 신고할 수 있다 | 충족 | `frontend/app/components/ReportButton.tsx`, `backend/.../contentreport/service/ContentReportService.java` |
| 1.2 신고 (라이브톡) | 라이브톡은 하단 탭인데 신고 수단이 없었다. 메시지마다 신고 버튼을 두고, 서버 최근 대화에 남은 메시지면 운영자에게 Discord로 바로 알린다 | 보완함 | `backend/.../chat/report/ChatMessageReportController.java`, `ChatMessageReportService.java`, `frontend/app/components/LiveChatSection.tsx` |
| 1.2 신고 처리 기준과 시간 | 신고 창, 약관 v2, 고객지원 화면에 "24시간 안에 확인"을 적었다. 새 신고가 들어오면 운영자에게 Discord #이벤트로 바로 알린다 | 보완함 | `frontend/app/lib/reportPolicy.ts`, `ContentReportService.notifyOperatorsAfterCommit`, `shared/registration-policies/terms-2026-12-20-v2.json` |
| 1.2 사용자 차단 | 차단은 쪽지에만 걸려 있었다. 차단한 회원의 실명 글은 게시판 목록에서 빠지고, 댓글은 "차단한 회원의 댓글입니다."로 가리고, 라이브톡 메시지는 화면에서 숨기고, 그 회원이 단 댓글 알림(과 푸시)도 보내지 않는다 | 보완함 | `PostRepositoryCustomImpl.notBlockedBy`, `CommentResponse.hideBlockedWriters`, `NotificationWriter`, `LiveChatSection.tsx`, `AuthorMenu.tsx` |
| 1.2 운영자 조치 | 관리자 신고 화면에서 가리기, 임시조치, 삭제, 이용 정지(기간과 사유). 라이브톡은 관리자 가리기와 IP 차단, 비상 닫기 | 충족 | `frontend/app/admin/reports/`, `backend/.../contentreport/service/ContentModerationService.java`, `docs/conception/038_live_chat_ops/` |
| 1.2 약관 동의 | 이메일 가입과 소셜 가입(앱 시스템 브라우저, Apple 네이티브 포함) 모두 가입 화면에서 약관과 처리방침 동의를 받는다. 약관 v2에 불쾌한 콘텐츠와 이를 반복하는 이용자를 허용하지 않는다는 문장을 더했다 | 보완함 | `frontend/app/signup/`, `AppleNativeController`(#254, 처음 온 사용자는 `/signup/social`), `terms-2026-12-20-v2.json` 제3조 |
| 1.2 연락처 공개 | 고객지원 화면을 만들고 앱 로그인 화면과 마이 탭 맨 위에서 연다 | 보완함 | `frontend/app/support/page.tsx`, `frontend/app/profile/page.tsx`, snowthing-mobile `src/app/login.tsx` |
| 4.2 최소 기능 | 웹뷰만 감싼 앱으로 보이지 않게 네이티브 하단 탭, 앱 푸시와 알림 탭 이동, 딥링크, 네이티브 Apple 로그인, 시스템 공유 시트, 오프라인과 오류 화면, 안드로이드 뒤로 가기를 둔다. 웹 헤더와 푸터는 앱에서 숨긴다 | 충족 (위험 남음) | snowthing-mobile `src/app/(tabs)/`, `src/lib/push.ts`, `src/components/StatusViews.tsx`, 웹 #251 `AppBridgeHost.tsx` |
| 4.8 로그인 옵션 | 카카오, 네이버, 구글 로그인을 쓰므로 Sign in with Apple을 같은 화면에 둔다. iOS는 네이티브 버튼 | 충족 (#254 전제) | #254 `AppleNativeController.java`, snowthing-mobile `src/app/login.tsx` |
| 5.1.1(v) 앱 안 계정 삭제 | 마이 탭(내 정보 수정) 맨 아래 회원 탈퇴. 마이 탭 맨 위 "도움말과 정책"에 회원 탈퇴 바로가기를 두었다. Apple 로그인 회원은 탈퇴 때 Apple 토큰을 철회한다(#254) | 보완함 | `frontend/app/profile/page.tsx`, #254 `AppleTokenRevoker.java`, `docs/conception/025_member_withdrawal/01_design.md` |
| Play 계정 삭제 URL | 앱을 지운 사람도 웹에서 삭제 방법을 볼 수 있어야 한다. `https://snowthing.org/support#delete-account` | 보완함 | `frontend/app/support/page.tsx` |
| 개인정보처리방침 링크 | 스토어에 넣을 주소 `https://snowthing.org/privacy`. 앱 안에서는 로그인 화면과 마이 탭에서 연다. 앱 푸시 기기 정보, Apple 로그인, Expo 국외 이전, 차단, 신고 알림을 넣은 v4를 개정 예정으로 올렸다 | 보완함 | `shared/registration-policies/2026-12-20-v4.json`, `current.json`의 `upcomingVersion` |
| 권한 문구 | iOS: 카메라, 사진 보관함, 사진 저장 문구가 있다. 알림 권한은 로그인 뒤에 묻는다. 위치, 연락처, 마이크, 추적(ATT)은 쓰지 않는다. 안드로이드: CAMERA, 알림(POST_NOTIFICATIONS는 expo-notifications가 넣는다) | 충족 | snowthing-mobile `app.config.ts`, `src/lib/push.ts` |
| 데이터 수집 신고 | 아래 3절 표대로 입력한다 | 주인 몫 | 이 문서 3절 |
| 연령 등급 | 아래 4절 답안대로 입력한다. 약관상 만 14세 미만은 가입할 수 없다 | 주인 몫 | 이 문서 4절 |
| 고객지원 URL | `https://snowthing.org/support` | 보완함 | `frontend/app/support/page.tsx` |
| 3.1.1 외부 결제, 후원 링크 | 앱 안 디지털 판매가 없다. 커피 후원 버튼은 주소가 비어 있어 그리지 않고, 앱 웹뷰에서는 CSS로도 숨긴다(#251). 중고장터와 카풀은 앱 밖에서 오가는 실물 거래와 서비스라 3.1.3(e), 3.1.5 대상이다. 시즌권 계산기는 가격 비교만 한다 | 충족 | `frontend/app/components/SupportCoffeeButton.tsx`, `frontend/app/globals.css`의 `html[data-app] .support-coffee` |
| 심사용 데모 계정 | 이메일 가입 계정을 운영에 만들고 글, 댓글, 쪽지, 알림이 보이게 준비한다. 계정 정보는 스토어 콘솔 심사 메모에만 적는다 | 주인 몫 | 이 문서 5절 |

## 2. 이번에 정한 것

- 차단한 회원의 익명 글과 익명 댓글은 가리지 않는다. 익명 글만 목록에서 빠지면 그 글을 차단한 회원이 썼다는 사실이 드러나서다. 익명 글은 신고로 대응한다.
- 차단한 회원의 글 상세는 주소로 직접 열면 보인다. 목록과 알림에서 빠지므로 우연히 마주칠 길은 막혔다고 봤다.
- 차단한 회원의 댓글은 지우지 않고 자리만 남겨 가린다. 답글 흐름이 끊기지 않게 하려는 선택이다. 응답에 `blockedWriter: true`를 붙인다.
- 라이브톡 신고는 DB에 저장하지 않는다. 라이브톡은 본문을 저장하지 않는 정책(`docs/conception/038_live_chat_ops/`)이라 신고 테이블에 넣지 않고 운영자에게 Discord #이벤트로 닉네임, 메시지, 사유를 보낸다. 같은 사람의 같은 메시지 신고는 서버 메모리에서 두 시간 막는다. Discord 이벤트 웹훅이 꺼져 있으면 신고가 운영자에게 닿지 않으므로 운영 환경에서 켜져 있어야 한다.
- 라이브톡 차단은 화면에서만 숨긴다. 서버는 회원별로 방송을 나누지 않는다. 차단 목록은 로그인한 화면이 처음 열릴 때 한 번 읽는다.
- 신고 처리 시간은 24시간으로 적었다. App Store 1.2가 말하는 "적시 대응"을 숫자로 보이게 하려는 것이고, 운영자가 지킬 수 있는지 주인이 확인해야 한다.
- 처리방침 v4와 약관 v2는 바로 시행하지 않고 "개정 예정"으로 올렸다. 약관 제1조의 7일 전 공지를 지키기 위해서다. 시행일은 2026-12-20으로 적었다. 머지가 늦어지면 날짜를 미뤄야 한다.
- 새 문서의 연락처는 사이트 푸터와 같은 `manager@snowthing.org`로 바꿨다(IKA-75). 지난 버전은 그대로 둔다.
- 앱 로그인 화면에 약관, 처리방침, 고객지원 링크를 둔다. 로그아웃 상태에서 마이 탭은 로그인 화면으로 가므로, 로그인하지 않은 사람이 앱 안에서 처리방침을 볼 길이 이것뿐이다.

## 3. 데이터 수집 신고 입력안

앱 화면은 웹(snowthing.org)을 웹뷰로 보여 주므로 웹이 모으는 정보도 앱이 모으는 것으로 신고한다. 추적(Tracking)은 하지 않는다. 광고 SDK와 광고 식별자가 없고, 다른 회사 데이터와 엮지 않는다.

### App Store App Privacy

| 데이터 유형 | 수집 | 이용자와 연결 | 목적 | 근거 |
|---|---|---|---|---|
| 연락처 정보: 이메일 주소 | 예 | 예 | 앱 기능(로그인, 인증), 고객지원 | 회원 가입, 소셜 로그인 |
| 연락처 정보: 이름 | 예 | 예 | 앱 기능 | 소셜 계정 이름이 첫 닉네임이 된다 |
| 연락처 정보: 전화번호 | 예 | 예 | 앱 기능 | 판매글, 카풀 글 연락처(입력한 경우만) |
| 사용자 콘텐츠: 사진 | 예 | 예 | 앱 기능 | 글 사진, 프로필 사진 |
| 사용자 콘텐츠: 기타 사용자 콘텐츠 | 예 | 예 | 앱 기능 | 글, 댓글, 라이브톡, 리조트 제보 |
| 사용자 콘텐츠: 이메일 또는 문자 메시지 | 예 | 예 | 앱 기능 | 회원 간 쪽지 |
| 사용자 콘텐츠: 고객지원 | 예 | 예 | 고객지원 | 1:1 문의 |
| 식별자: 사용자 ID | 예 | 예 | 앱 기능 | 회원 publicId |
| 식별자: 기기 ID | 예 | 아니요 | 분석 | Google Analytics 쿠키 식별자 |
| 사용 데이터: 제품 상호작용 | 예 | 아니요 | 분석 | Google Analytics 기능 이용 기록 |
| 위치: 대략적인 위치 | 예 | 아니요 | 분석 | Google Analytics가 IP로 국가와 도시를 추정 |
| 진단 | 아니요 | | | 앱에 충돌 수집 SDK가 없다 |
| 그 밖의 데이터: 푸시 토큰 | 예 | 예 | 앱 기능 | Expo 푸시 토큰, 운영체제, 앱 버전 |

### Google Play 데이터 보안

| 항목 | 답 |
|---|---|
| 수집하거나 공유하는가 | 수집함. 제3자 공유 없음(처리 위탁과 국외 이전은 "공유"가 아닌 서비스 제공자 처리로 본다) |
| 전송 중 암호화 | 예 (HTTPS) |
| 데이터 삭제 요청 방법 | 앱 안 탈퇴, 웹 `https://snowthing.org/support#delete-account` |
| 개인 정보 | 이름, 이메일 주소, 사용자 ID, 전화번호(선택) |
| 사진 및 동영상 | 사진(선택) |
| 메시지 | 기타 인앱 메시지(쪽지, 라이브톡) |
| 앱 활동 | 앱 상호작용(분석), 기타 사용자 제작 콘텐츠(글, 댓글) |
| 위치 | 대략적인 위치(분석) |
| 기기 또는 기타 ID | 예 (푸시 토큰, 분석 식별자) |
| 앱 정보 및 성능 | 수집 안 함 |

## 4. 연령 등급 답안

- 사용자 제작 콘텐츠: 있음. 사용자 간 메시지(쪽지)와 공개 채팅(라이브톡): 있음.
- 제한 없는 웹 접근: 없음. 앱은 snowthing.org만 웹뷰로 열고 바깥 주소는 시스템 브라우저로 넘긴다.
- 폭력, 성적 콘텐츠, 도박, 약물: 앱이 직접 제공하지 않는다. 사용자 글에 드물게 섞일 수 있어 "드물게, 경미하게"로 답한다.
- 구매: 없음. 광고: 없음.
- 약관상 만 14세 미만은 가입할 수 없으므로 App Store 결과가 그보다 낮게 나오면 13+ 이상으로 올려 두는 것을 권한다. Google Play는 IARC 설문 결과를 따른다.

## 5. 심사용 데모 계정 준비

1. 운영 사이트에서 심사 전용 이메일로 가입한다(이메일 인증 필요). 실제 주소와 비밀번호는 저장소, 티켓, PR에 적지 않는다.
2. 그 계정으로 글 1개, 댓글 1개를 쓰고, 다른 계정에서 쪽지 1통과 댓글 1개를 보내 알림과 쪽지함이 비어 있지 않게 한다.
3. App Store Connect 심사 정보와 Play Console 앱 액세스에 이메일, 비밀번호, 아래 안내를 적는다.
   - 이메일 로그인: 로그인 화면 "이메일로 로그인"
   - 신고: 글, 댓글, 라이브톡 메시지의 "신고"
   - 차단: 다른 회원 닉네임을 눌러 "차단"
   - 계정 삭제: 마이 탭 맨 위 "회원 탈퇴" 또는 맨 아래 회원 탈퇴
   - 고객지원과 신고 처리 기준: `https://snowthing.org/support`
4. 심사 중에는 그 계정을 정지하거나 비밀번호를 바꾸지 않는다.

## 6. 남은 위험

- 4.2: 웹뷰 중심 앱이라 심사에서 "웹사이트를 감싼 앱"으로 거절될 수 있다. 거절되면 네이티브 화면(알림 목록, 마이)부터 옮기는 것을 다음 단계로 둔다.
- 라이브톡 신고는 Discord 알림이 유일한 전달 경로다. 웹훅 장애 때는 WARN 로그만 남고 신고가 운영자에게 닿지 않는다. 신고가 늘면 신고 스냅숏 저장을 따로 설계한다.
- AI 자동 검열은 기능 플래그(`snowthing.moderation.enabled`)로 켜고 끈다. 운영에서 켜져 있는지 주인이 확인한다. 꺼져 있어도 금칙어와 연락처 보류, 신고로 1.2는 채운다.
- 차단은 게시판 목록(검색어 검색 포함), 댓글, 라이브톡, 댓글 알림에 걸린다. AI 검색 답변과 장터, 카풀 목록에는 아직 걸지 않았다.
