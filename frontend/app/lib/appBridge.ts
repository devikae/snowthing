// 눈팅 앱(Expo 셸)의 웹뷰와 웹 사이의 통로 (IKA-147).
// 앱 웹뷰는 User-Agent 끝에 " SnowThingApp/<버전>"을 붙인다. 일반 브라우저에서는 이 파일의 함수가 아무 일도 하지 않는다.
//
// 순서: 웹은 앱 메시지를 받을 준비가 되면 { type: "ready", payload: { nonce } }를 보낸다. 앱은 ready를 받은 뒤에만
// 웹으로 메시지를 보내고, 모든 메시지에 그 nonce를 붙인다. 새 문서가 뜨면(새로 고침 포함) ready와 nonce가 다시 온다.
// nonce가 맞지 않는 메시지는 버린다. 페이지 안 다른 스크립트가 CustomEvent로 session을 흉내 내지 못하게 하려는 것이다.

export const APP_USER_AGENT_MARKER = "SnowThingApp/";

/** 앱 웹뷰에서 온 User-Agent인지. 서버(요청 헤더)와 브라우저(navigator) 양쪽에서 쓴다. */
export function isAppUserAgent(userAgent: string | null | undefined): boolean {
  return !!userAgent && userAgent.includes(APP_USER_AGENT_MARKER);
}

/** 지금 화면이 앱 웹뷰 안인지. 서버 렌더 중에는 false다. 첫 화면 깜빡임 없이 숨겨야 하는 것은 CSS의 html[data-app]을 쓴다. */
export function isAppWebView(): boolean {
  return typeof navigator !== "undefined" && isAppUserAgent(navigator.userAgent);
}

/** 웹 → 앱 메시지. 앱이 이 타입대로 처리한다. */
export type WebToAppMessage =
  // 앱 메시지를 받을 준비가 됐다. 앱은 이후 메시지에 nonce를 붙인다.
  | { type: "ready"; payload: { nonce: string } }
  // 앱이 맡은 화면(다른 탭 등)으로 보내 달라는 요청. url은 사이트 안 경로(/notifications 등)다.
  | { type: "navigate"; payload: { url: string } }
  // 기기 공유 시트를 열어 달라는 요청.
  | { type: "share"; payload: { url: string; title?: string; text?: string } }
  // 웹에서 로그아웃했다. 앱은 토큰, 푸시 기기 등록, 웹뷰 쿠키를 지운다. 앱 → 웹 logout을 되돌려 보내지 않는다.
  | { type: "logout"; payload: Record<string, never> }
  // 로그인이 필요하다. 앱은 앱 로그인 화면을 띄우고, 로그인 뒤 session을 보내고 returnUrl을 다시 연다.
  | { type: "login-required"; payload: { returnUrl: string } }
  // 웹뷰에서 이메일로 로그인했다. 앱은 code를 POST /api/v1/auth/app/exchange로 보내 앱 토큰을 받는다.
  | { type: "app-login"; payload: { code: string } }
  // 바깥 사이트 주소. 앱은 http(s)만 시스템 브라우저로 연다.
  | { type: "open-external"; payload: { url: string } };

/** 앱 → 웹 메시지. window의 "snowthing-app" CustomEvent detail로 오며, 모두 ready의 nonce를 붙인다. */
export type AppToWebMessage =
  // 앱 액세스 토큰. 웹뷰가 아직 로그인 전이면 웹 로그인 쿠키를 만든다.
  | { type: "session"; payload: { accessToken: string } }
  // 앱에서 로그아웃했다. 웹 쿠키도 지운다.
  | { type: "logout"; payload?: Record<string, never> }
  // 푸시 알림을 누르는 등으로 웹뷰 안에서 열 경로.
  | { type: "navigate"; payload: { url: string } };

export const APP_EVENT_NAME = "snowthing-app";

interface ReactNativeWebViewWindow {
  ReactNativeWebView?: { postMessage: (message: string) => void };
}

/** 앱에 메시지를 보낸다. 앱 웹뷰가 아니거나 브리지가 없으면 보내지 않고 false를 돌려준다. */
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

function newNonce(): string {
  const bytes = new Uint8Array(16);
  crypto.getRandomValues(bytes);
  return Array.from(bytes, (byte) => byte.toString(16).padStart(2, "0")).join("");
}

function safeParse(value: string): unknown {
  try {
    return JSON.parse(value);
  } catch {
    return null;
  }
}

function toAppMessage(value: unknown, nonce: string): AppToWebMessage | null {
  const detail = typeof value === "string" ? safeParse(value) : value;
  if (!detail || typeof detail !== "object") return null;
  const { type, payload, nonce: received } = detail as { type?: unknown; payload?: unknown; nonce?: unknown };
  if (received !== nonce) return null;
  const data = (payload ?? {}) as Record<string, unknown>;
  if (type === "session" && typeof data.accessToken === "string") return { type, payload: { accessToken: data.accessToken } };
  if (type === "logout") return { type };
  if (type === "navigate" && typeof data.url === "string") return { type, payload: { url: data.url } };
  return null;
}

/**
 * 앱이 보낸 메시지를 받기 시작하고 앱에 ready를 보낸다. 해제 함수를 돌려준다.
 * 앱 웹뷰가 아니거나 브리지가 없으면 아무것도 하지 않는다.
 */
export function startAppMessages(handler: (message: AppToWebMessage) => void): () => void {
  if (typeof window === "undefined" || !isAppWebView()) return () => {};
  const nonce = newNonce();
  const listener = (event: Event) => {
    const message = toAppMessage((event as CustomEvent<unknown>).detail, nonce);
    if (message) handler(message);
  };
  window.addEventListener(APP_EVENT_NAME, listener);
  if (!postToApp({ type: "ready", payload: { nonce } })) {
    window.removeEventListener(APP_EVENT_NAME, listener);
    return () => {};
  }
  return () => window.removeEventListener(APP_EVENT_NAME, listener);
}

/** 앱이면 앱 공유 시트로 넘기고 true. 아니면 false라 부른 쪽이 원래 공유(navigator.share, 복사)를 한다. */
export function shareInApp(data: { url: string; title?: string; text?: string }): boolean {
  return postToApp({ type: "share", payload: data });
}

/** 앱이면 앱 로그인 화면을 띄우게 하고 true. returnUrl은 사이트 안 경로다. */
export function requestAppLogin(returnUrl: string): boolean {
  return postToApp({ type: "login-required", payload: { returnUrl } });
}
