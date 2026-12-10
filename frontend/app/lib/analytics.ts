// GA4 이벤트 전송. 측정 ID가 없거나(로컬), 관리자라 GA를 불러오지 않았으면 아무 일도 하지 않는다.
// 개인정보(글 내용, 닉네임, 이메일, 검색어)는 보내지 않는다. 종류와 방식 같은 분류 값만 붙인다.

export const GA_ID = process.env.NEXT_PUBLIC_GA_ID ?? "";

type EventName =
  | "sign_up"
  | "login"
  | "post_create"
  | "comment_create"
  | "vote"
  | "character_test_complete"
  | "share"
  | "carpool_create"
  | "market_create"
  | "message_send"
  | "resort_report_create"
  | "live_chat_send"
  | "search"
  | "season_log_save";

type Gtag = (command: "event", name: string, params?: Record<string, string | number | boolean>) => void;

export function track(name: EventName, params?: Record<string, string | number | boolean>) {
  if (typeof window === "undefined") return;
  const gtag = (window as unknown as { gtag?: Gtag }).gtag;
  if (typeof gtag === "function") gtag("event", name, params);
}

// 소셜 로그인은 Google, Kakao, Naver를 거쳐 서버가 돌려보내므로 성공 응답을 화면이 받지 못한다.
// 버튼을 누를 때 방식을 적어 두고, 돌아와서 로그인된 상태면 그때 login 이벤트를 보낸다.
export const SOCIAL_LOGIN_KEY = "snowthing-ga-social-login";

export function rememberSocialLogin(method: string) {
  try { sessionStorage.setItem(SOCIAL_LOGIN_KEY, method); } catch { /* 저장소가 막혀도 로그인은 그대로 진행한다. */ }
}
