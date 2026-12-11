import { API_ENDPOINTS } from "./api";
import { postToApp } from "./appBridge";
import { csrfFetch } from "./csrfFetch";
import { disablePushBeforeLogout } from "./push";
import { clearViewerCache } from "./viewer";

/** 로그아웃하고 홈으로 간다. 앱 웹뷰면 앱에도 알려 앱 토큰과 푸시 기기 등록을 지우게 한다. */
export async function logoutAndGoHome() {
  try {
    await disablePushBeforeLogout();
    await csrfFetch(API_ENDPOINTS.auth.logout, { method: "POST" });
  } finally {
    clearViewerCache();
    postToApp({ type: "logout", payload: {} });
    window.location.href = "/";
  }
}
