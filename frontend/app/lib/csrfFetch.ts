import { API_ENDPOINTS } from "./api";
import { clearViewerCache } from "./viewer";

// 브라우저에서 우리 API를 부르는 공통 함수(IKA-137, 설계 02_token.md T5).
// 1. 쓰기 요청에 CSRF 헤더를 붙이고, 캐시한 CSRF 토큰이 거절되면 한 번 새 토큰으로 다시 보낸다.
// 2. 액세스 토큰이 만료돼 401 AUTH_022가 오면 재발급(POST /auth/refresh)을 한 번 하고 원래 요청을 한 번 다시 보낸다.
//    동시에 여러 요청이 만료를 만나도 재발급은 하나만 나간다(single-flight). 재시도는 한 번뿐이라 되풀이되지 않는다.
// 3. 재발급이 401이면 원래 401을 돌려줘 화면의 기존 "로그인 필요" 처리가 돈다. 재발급이 5xx나 네트워크 오류면
//    로그인은 그대로 두고 그 오류를 돌려준다(잠시 후 다시 시도 안내).
// 4. IKA-139 공개 API 응답에 만료 표시 헤더가 붙어 오면 같은 재발급을 한다(아래 apiFetch 설명).

const CSRF_HEADER_NAME = "X-XSRF-TOKEN";
// Spring Security가 CSRF 검사에서 거절하면 accessDeniedHandler가 이 코드로 답한다.
// 서비스의 권한 검사(남의 글 수정 등)도 같은 코드를 쓴다. 이 경우는 쓰기 전에 트랜잭션 안에서 거절되어
// 다시 보내도 두 번 처리되지 않고, 같은 403을 한 번 더 받을 뿐이다.
const ACCESS_DENIED_CODE = "AUTH_002";

let cachedCsrfToken: string | null = null;

function isUnsafeMethod(method: string) {
  return !["GET", "HEAD", "OPTIONS", "TRACE"].includes(method.toUpperCase());
}

async function getCsrfToken() {
  if (cachedCsrfToken) {
    return cachedCsrfToken;
  }

  const response = await fetch(API_ENDPOINTS.csrf, {
    credentials: "include",
  });

  if (!response.ok) {
    throw new Error("CSRF 토큰을 발급받지 못했습니다.");
  }

  const data: { token: string } = await response.json();
  cachedCsrfToken = data.token;
  return cachedCsrfToken;
}

async function isCsrfRejection(response: Response) {
  if (response.status !== 403) return false;
  const body = await response.clone().json().catch(() => null);
  return body?.code === ACCESS_DENIED_CODE;
}

async function sendWithCsrf(input: RequestInfo | URL, init: RequestInit = {}) {
  const method = (init.method ?? "GET").toUpperCase();
  const send = async () => {
    const headers = new Headers(init.headers);
    if (isUnsafeMethod(method)) {
      headers.set(CSRF_HEADER_NAME, await getCsrfToken());
    }
    return fetch(input, {
      ...init,
      method,
      headers,
      credentials: init.credentials ?? "include",
    });
  };

  const response = await send();
  // 다른 탭의 로그아웃이나 로그인으로 토큰이 바뀌면 캐시한 토큰이 거절된다. 한 번만 새 토큰으로 다시 보낸다.
  if (isUnsafeMethod(method) && cachedCsrfToken && (await isCsrfRejection(response))) {
    cachedCsrfToken = null;
    return send();
  }
  return response;
}

// 서명은 맞고 만료만 된 액세스 토큰. 토큰이 없거나 틀리면 AUTH_020이라 재발급하지 않는다.
const TOKEN_EXPIRED_CODE = "AUTH_022";

// 재발급 결과. rejected(401)는 다시 로그인해야 한다는 뜻이고, unavailable(5xx, 네트워크 오류)은 리프레시 토큰이
// 아직 살아 있는데 서버가 잠시 답하지 못한 것이다. 둘을 나눠야 Redis 순단이 로그아웃처럼 보이지 않는다.
type RefreshOutcome =
  | { kind: "ok" }
  | { kind: "rejected" }
  | { kind: "unavailable"; response?: Response; error?: unknown };
let refreshing: Promise<RefreshOutcome> | null = null;

async function isTokenExpired(response: Response) {
  if (response.status !== 401) return false;
  const body = await response.clone().json().catch(() => null);
  return body?.code === TOKEN_EXPIRED_CODE;
}

function refreshTokens(): Promise<RefreshOutcome> {
  if (!refreshing) {
    refreshing = sendWithCsrf(API_ENDPOINTS.auth.refresh, { method: "POST" })
      .then((response): RefreshOutcome => {
        if (response.ok) return { kind: "ok" };
        if (response.status === 401) return { kind: "rejected" };
        return { kind: "unavailable", response };
      })
      .catch((error): RefreshOutcome => ({ kind: "unavailable", error }))
      .finally(() => {
        refreshing = null;
      });
  }
  return refreshing;
}

// 같은 요청을 두 번 보낼 수 있는지. Request 객체와 스트림 본문은 한 번 읽으면 다시 보낼 수 없다.
// 지금 호출처는 모두 주소 문자열과 문자열이나 FormData 본문이다. 다시 보낼 수 없는 요청은 재발급만 하고 원래 응답을 돌려준다.
function canReplay(input: RequestInfo | URL, init: RequestInit) {
  if (typeof Request !== "undefined" && input instanceof Request) return false;
  const body = init.body;
  return (
    body == null ||
    typeof body === "string" ||
    body instanceof FormData ||
    body instanceof URLSearchParams ||
    body instanceof Blob ||
    body instanceof ArrayBuffer ||
    ArrayBuffer.isView(body)
  );
}

// IKA-139 세션이 없어져 공개 API는 만료된 액세스 토큰이어도 비회원으로 200을 준다. 백엔드는 이때 이 헤더를 붙인다.
// 헤더를 보면 401과 같은 방법으로 재발급한다. 조회(GET 등)는 재발급 뒤 한 번 다시 보내 로그인한 화면을 받는다.
// 백엔드는 만료 토큰으로 온 쓰기를 401 AUTH_022로 끊으므로 헤더가 붙은 쓰기는 거의 없다. 혹시 오면 다시 보내지 않고 재발급만 해 둔다.
const TOKEN_EXPIRED_HEADER = "X-Snowthing-Token-Expired";

function hasExpiredHeader(response: Response) {
  return response.headers.get(TOKEN_EXPIRED_HEADER) === "1";
}

// 재시도는 브라우저 HTTP 캐시를 건너뛴다. 만료 토큰으로 받은 비회원 응답이 캐시에 남아 있으면 재발급 뒤에도 같은 응답을 받는다.
function retryInit(init: RequestInit): RequestInit {
  return { ...init, cache: "no-store" };
}

/**
 * 브라우저에서 우리 API를 부르는 공통 함수. 공개 조회도 쿠키를 싣는다(credentials 기본 include).
 * 회원 기준 응답(추천 여부 등)과 만료 코드(AUTH_022)를 받으려면 쿠키가 필요하고, 같은 출처라 예전에도 쿠키가 실렸다.
 */
export async function apiFetch(input: RequestInfo | URL, init: RequestInit = {}) {
  const response = await sendWithCsrf(input, init);
  if (!(await isTokenExpired(response))) {
    if (!hasExpiredHeader(response)) return response;
    return refreshAfterExpiredHeader(input, init, response);
  }
  const outcome = await refreshTokens();
  if (outcome.kind === "rejected") {
    // 다시 로그인해야 한다. 헤더와 화면이 들고 있는 로그인 정보를 버린다(설계 F4).
    clearViewerCache();
    return response;
  }
  if (outcome.kind === "unavailable") {
    // 로그인은 그대로 둔다. 서버 오류 응답을 돌려줘 화면이 "잠시 후 다시 시도" 안내를 띄우게 한다.
    if (outcome.response) return outcome.response.clone();
    throw outcome.error;
  }
  if (!canReplay(input, init)) return response;
  return sendWithCsrf(input, retryInit(init));
}

// 만료 표시 헤더가 붙은 성공 응답(비회원으로 처리됨). 재발급이 실패해도 받은 응답은 쓸 수 있으니 그대로 돌려준다.
async function refreshAfterExpiredHeader(
  input: RequestInfo | URL,
  init: RequestInit,
  response: Response,
) {
  const method = (init.method ?? "GET").toUpperCase();
  if (isUnsafeMethod(method)) {
    void refreshTokens().then((outcome) => {
      if (outcome.kind === "rejected") clearViewerCache();
    });
    return response;
  }
  const outcome = await refreshTokens();
  if (outcome.kind === "rejected") {
    clearViewerCache();
    return response;
  }
  if (outcome.kind === "unavailable" || !canReplay(input, init)) return response;
  return sendWithCsrf(input, retryInit(init));
}

/** 예전 이름. 쓰기 요청 화면이 이 이름으로 부른다. apiFetch와 같다. */
export const csrfFetch = apiFetch;
