import policyManifest from "../../../shared/registration-policies/current.json";

// GA4 이벤트 전송. 측정 ID가 없거나(로컬), 관리자라 GA를 불러오지 않았으면 아무 일도 하지 않는다.
// 개인정보(글 내용, 닉네임, 이메일, 검색어)는 보내지 않는다. 종류와 방식 같은 분류 값만 붙인다.

// GA 안내가 들어간 처리방침이 시행되기 전(upcomingVersion이 남아 있는 동안)에는 측정 ID가 있어도 켜지 않는다.
// 시행일에 current.json에서 upcomingVersion을 지우면 함께 켜진다.
const policyPending = Boolean((policyManifest as { upcomingVersion?: string }).upcomingVersion);
export const GA_ID = policyPending ? "" : (process.env.NEXT_PUBLIC_GA_ID ?? "");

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

type Params = Record<string, string | number | boolean>;
type Gtag = (command: "event" | "set", nameOrParams: string | Params, params?: Params) => void;

function gtag(): Gtag | null {
  if (typeof window === "undefined") return null;
  const fn = (window as unknown as { gtag?: Gtag }).gtag;
  return typeof fn === "function" ? fn : null;
}

export function track(name: EventName, params?: Params) {
  gtag()?.("event", name, params);
}

// 화면 제목에는 글 제목, 닉네임, 모임 이름이 들어가고 주소 뒤에는 검색어가 붙는다.
// GA에는 경로 모양만 보낸다. 숫자가 섞이거나 긴 조각(글 ID, 공유 토큰, 버전)은 :id로 바꾸고 쿼리와 해시는 버린다.
export function routeTitle(pathname: string) {
  const template = pathname
    .split("/")
    .map((segment) => (/\d/.test(segment) || segment.length >= 16 ? ":id" : segment))
    .join("/");
  return template === "/" || template === "" ? "/" : template;
}

export function trackPageView(pathname: string) {
  const send = gtag();
  if (!send) return;
  const page = { page_title: routeTitle(pathname), page_location: `${window.location.origin}${pathname}` };
  // set으로 두면 이후 행동 이벤트도 같은 제목과 주소를 싣는다.
  send("set", page);
  send("event", "page_view", page);
}

// 소셜 로그인은 Google, Kakao, Naver를 거쳐 서버가 돌려보내므로 성공 응답을 화면이 받지 못한다.
// 버튼을 누를 때 방식을 적어 두고, 돌아와서 로그인된 상태면 그때 login 이벤트를 보낸다.
export const SOCIAL_LOGIN_KEY = "snowthing-ga-social-login";

export function rememberSocialLogin(method: string) {
  try { sessionStorage.setItem(SOCIAL_LOGIN_KEY, method.toLowerCase()); } catch { /* 저장소가 막혀도 로그인은 그대로 진행한다. */ }
}
