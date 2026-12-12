"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { API_ENDPOINTS } from "../lib/api";
import { isAppWebView, postToApp, startAppMessages } from "../lib/appBridge";
import { csrfFetch } from "../lib/csrfFetch";
import { readLocal, writeLocal } from "../lib/safeStorage";
import { clearViewerCache, fetchViewer } from "../lib/viewer";

// 사이트 안 경로만 받는다. "//다른곳"이나 javascript: 같은 주소로 보내지 않는다.
function isSitePath(url: unknown): url is string {
  return typeof url === "string" && url.startsWith("/") && !url.startsWith("//") && !url.startsWith("/\\");
}

const SESSION_RELOAD_KEY = "snowthing-app-session-reload";
const SESSION_RELOAD_GUARD_MS = 30_000;

/**
 * 앱 토큰으로 이 웹뷰의 쿠키 저장소에 웹 로그인 쿠키를 만든다. 웹뷰 안에서 불러야 쿠키가 웹뷰에 남는다.
 * 이미 로그인돼 있으면 아무것도 하지 않는다. 앱이 로드마다 session을 보내도 새로 고침이 반복되지 않게,
 * 새로 고침은 30초에 한 번만 한다.
 */
async function openWebSession(accessToken: string) {
  try {
    if (await fetchViewer()) return;
    const response = await csrfFetch(API_ENDPOINTS.auth.appWebSession, {
      method: "POST",
      headers: { Authorization: `Bearer ${accessToken}` },
    });
    if (!response.ok) return;
    clearViewerCache();
    const lastReload = Number(readLocal(SESSION_RELOAD_KEY) ?? 0);
    if (Date.now() - lastReload < SESSION_RELOAD_GUARD_MS) {
      window.dispatchEvent(new Event("snowthing-profile-updated"));
      return;
    }
    writeLocal(SESSION_RELOAD_KEY, String(Date.now()));
    window.location.reload();
  } catch {
    // 네트워크 오류면 다음 session을 기다린다.
  }
}

/** 앱 웹뷰에서만 동작한다. 앱이 보낸 메시지를 처리하고, 바깥 사이트 링크는 앱이 시스템 브라우저로 열게 넘긴다. */
export function AppBridgeHost() {
  const router = useRouter();

  useEffect(() => {
    if (!isAppWebView()) return;

    const stopListening = startAppMessages((message) => {
      if (message.type === "session") {
        void openWebSession(message.payload.accessToken);
        return;
      }
      if (message.type === "logout") {
        void csrfFetch(API_ENDPOINTS.auth.logout, { method: "POST" })
          .catch(() => {})
          .finally(() => {
            clearViewerCache();
            window.location.href = "/";
          });
        return;
      }
      if (message.type === "navigate" && isSitePath(message.payload.url)) {
        router.push(message.payload.url);
      }
    });

    // 바깥 사이트 링크를 웹뷰 안에서 열면 앱 화면을 벗어난다. 앱이 시스템 브라우저로 열게 넘긴다.
    // 보조 장치다. window.location, window.open으로 나가는 경로는 앱의 onShouldStartLoadWithRequest가 막는다(브리지 약속).
    const handleClick = (event: MouseEvent) => {
      if (event.defaultPrevented || event.button !== 0) return;
      const anchor = (event.target as Element | null)?.closest?.("a[href]") as HTMLAnchorElement | null;
      if (!anchor) return;
      let url: URL;
      try {
        url = new URL(anchor.href, window.location.href);
      } catch {
        return;
      }
      if ((url.protocol !== "http:" && url.protocol !== "https:") || url.origin === window.location.origin) return;
      if (postToApp({ type: "open-external", payload: { url: url.toString() } })) event.preventDefault();
    };
    document.addEventListener("click", handleClick);

    return () => {
      stopListening();
      document.removeEventListener("click", handleClick);
    };
  }, [router]);

  return null;
}
