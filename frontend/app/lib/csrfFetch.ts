import { API_ENDPOINTS } from "./api";

// 브라우저에서 우리 API를 부르는 공통 함수(IKA-137, 설계 02_token.md T5).
// 1. 쓰기 요청에 CSRF 헤더를 붙이고, 캐시한 CSRF 토큰이 거절되면 한 번 새 토큰으로 다시 보낸다.
// 2. 액세스 토큰이 만료돼 401 AUTH_022가 오면 재발급(POST /auth/refresh)을 한 번 하고 원래 요청을 한 번 다시 보낸다.
//    동시에 여러 요청이 만료를 만나도 재발급은 하나만 나간다(single-flight). 재발급이 실패하면 원래 401을 그대로 돌려줘
//    화면의 기존 "로그인 필요" 처리가 돈다. 재시도는 한 번뿐이라 되풀이되지 않는다.
// 3. IKA-139 공개 API 응답에 만료 표시 헤더가 붙어 오면 같은 재발급을 한다(아래 apiFetch 설명).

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
let refreshing: Promise<boolean> | null = null;

async function isTokenExpired(response: Response) {
  if (response.status !== 401) return false;
  const body = await response.clone().json().catch(() => null);
  return body?.code === TOKEN_EXPIRED_CODE;
}

function refreshTokens(): Promise<boolean> {
  if (!refreshing) {
    refreshing = sendWithCsrf(API_ENDPOINTS.auth.refresh, { method: "POST" })
      .then((response) => response.ok)
      .catch(() => false)
      .finally(() => {
        refreshing = null;
      });
  }
  return refreshing;
}

// IKA-139 세션이 없어져 공개 API는 만료된 액세스 토큰이어도 비회원으로 200을 준다. 백엔드는 이때 이 헤더를 붙인다.
// 헤더를 보면 401과 같은 방법으로 재발급한다. 조회(GET 등)는 재발급 뒤 한 번 다시 보내 로그인한 화면을 받는다.
// 쓰기는 이미 처리됐을 수 있어 다시 보내지 않고 재발급만 해 둔다. 다음 요청부터 로그인 상태로 간다.
const TOKEN_EXPIRED_HEADER = "X-Snowthing-Token-Expired";

function hasExpiredHeader(response: Response) {
  return response.headers.get(TOKEN_EXPIRED_HEADER) === "1";
}

// 재시도는 브라우저 HTTP 캐시를 건너뛴다. 만료 토큰으로 받은 비회원 응답이 캐시에 남아 있으면 재발급 뒤에도 같은 응답을 받는다.
function retryInit(init: RequestInit): RequestInit {
  return { ...init, cache: "no-store" };
}

export async function apiFetch(input: RequestInfo | URL, init: RequestInit = {}) {
  const method = (init.method ?? "GET").toUpperCase();
  const response = await sendWithCsrf(input, init);
  if (await isTokenExpired(response)) {
    if (!(await refreshTokens())) return response;
    return sendWithCsrf(input, retryInit(init));
  }
  if (!hasExpiredHeader(response)) return response;
  // 백엔드는 만료 토큰으로 온 쓰기를 401 AUTH_022로 끊으므로(위에서 처리) 여기 오는 쓰기는 거의 없다. 혹시 오면 다시 보내지 않는다.
  if (isUnsafeMethod(method)) {
    void refreshTokens();
    return response;
  }
  if (!(await refreshTokens())) return response;
  return sendWithCsrf(input, retryInit(init));
}

/** 예전 이름. 쓰기 요청 화면이 이 이름으로 부른다. apiFetch와 같다. */
export const csrfFetch = apiFetch;

