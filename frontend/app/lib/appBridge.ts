// 눈팅 앱(Expo 셸)의 웹뷰와 웹 사이의 통로 (IKA-147).
// 앱 웹뷰는 User-Agent 끝에 " SnowThingApp/<버전>"을 붙인다. 일반 브라우저에서는 이 파일의 함수가 아무 일도 하지 않는다.

export const APP_USER_AGENT_MARKER = "SnowThingApp/";

/** 앱 웹뷰에서 온 User-Agent인지. 서버(요청 헤더)와 브라우저(navigator) 양쪽에서 쓴다. */
export function isAppUserAgent(userAgent: string | null | undefined): boolean {
  return !!userAgent && userAgent.includes(APP_USER_AGENT_MARKER);
}

/** User-Agent의 앱 버전. 앱이 아니면 null. */
export function appVersionFromUserAgent(userAgent: string | null | undefined): string | null {
  if (!userAgent) return null;
  const match = userAgent.match(/SnowThingApp\/(\S+)/);
  return match ? match[1] : null;
}

/** 지금 화면이 앱 웹뷰 안인지. 서버 렌더 중에는 false다. 첫 화면 깜빡임 없이 숨겨야 하는 것은 CSS의 html[data-app]을 쓴다. */
export function isAppWebView(): boolean {
  return typeof navigator !== "undefined" && isAppUserAgent(navigator.userAgent);
}

/** 웹 → 앱 메시지. 앱이 이 타입대로 처리한다. */
export type WebToAppMessage =
  // 앱이 맡은 화면(다른 탭 등)으로 보내 달라는 요청. url은 사이트 안 경로(/notifications 등)다.
  | { type: "navigate"; payload: { url: string } }
  // 기기 공유 시트를 열어 달라는 요청.
  | { type: "share"; payload: { url: string; title?: string; text?: string } }
  // 웹에서 로그아웃했다. 앱은 토큰과 푸시 기기 등록을 지운다.
  | { type: "logout"; payload: Record<string, never> }
  // 로그인이 필요하다. 앱은 앱 로그인 화면을 띄우고, 로그인 뒤 returnUrl을 다시 연다.
  | { type: "login-required"; payload: { returnUrl: string } }
  // 바깥 사이트 주소. 앱은 시스템 브라우저로 연다.
  | { type: "open-external"; payload: { url: string } };

/** 앱 → 웹 메시지. window의 "snowthing-app" CustomEvent detail로 온다. */
export type AppToWebMessage =
  // 앱이 웹뷰에 로그인 세션을 만들어 달라고 넘기는 앱 액세스 토큰.
  | { type: "session"; payload: { accessToken: string } }
  // 앱에서 로그아웃했다. 웹 쿠키도 지운다.
  | { type: "logout"; payload?: unknown }
  // 푸시 알림을 누르는 등으로 웹뷰 안에서 열 경로.
  | { type: "navigate"; payload: { url: string } }
  // 아직 웹이 처리하지 않는 타입(푸시 토큰 등)도 받을 수 있게 열어 둔다.
  | { type: string; payload?: unknown };

export const APP_EVENT_NAME = "snowthing-app";

interface ReactNativeWebViewWindow {
  ReactNativeWebView?: { postMessage: (message: string) => void };
}

/** 앱에 메시지를 보낸다. 앱 웹뷰가 아니면 보내지 않고 false를 돌려준다. */
export function postToApp(message: WebToAppMessage): boolean {
  if (typeof window === "undefined" || !isAppWebView()) return false;
  const bridge = (window as unknown as ReactNativeWebViewWindow).ReactNativeWebView;
  if (!bridge) return false;
  try {
    bridge.postMessage(JSON.stringify(message));
    return true;
  } catch {
    return false;
  }
}

/** 앱이 보낸 메시지를 받는다. 해제 함수를 돌려준다. 앱이 아니면 아무것도 등록하지 않는다. */
export function onAppMessage(handler: (message: AppToWebMessage) => void): () => void {
  if (typeof window === "undefined" || !isAppWebView()) return () => {};
  const listener = (event: Event) => {
    const detail = (event as CustomEvent<unknown>).detail;
    // 앱이 JSON 문자열로 넘겨도 받는다.
    const message = typeof detail === "string" ? safeParse(detail) : detail;
    if (message && typeof message === "object" && typeof (message as { type?: unknown }).type === "string") {
      handler(message as AppToWebMessage);
    }
  };
  window.addEventListener(APP_EVENT_NAME, listener);
  return () => window.removeEventListener(APP_EVENT_NAME, listener);
}

function safeParse(value: string): unknown {
  try {
    return JSON.parse(value);
  } catch {
    return null;
  }
}

/** 앱이면 앱 공유 시트로 넘기고 true. 아니면 false라 부른 쪽이 원래 공유(navigator.share, 복사)를 한다. */
export function shareInApp(data: { url: string; title?: string; text?: string }): boolean {
  return postToApp({ type: "share", payload: data });
}

/** 앱이면 앱 로그인 화면을 띄우게 하고 true. returnUrl은 사이트 안 경로다. */
export function requestAppLogin(returnUrl: string): boolean {
  return postToApp({ type: "login-required", payload: { returnUrl } });
}
