"use client";

import { useEffect } from "react";
import { useRouter } from "next/navigation";
import { API_ENDPOINTS } from "../lib/api";
import { isAppWebView, onAppMessage, postToApp } from "../lib/appBridge";
import { csrfFetch } from "../lib/csrfFetch";
import { clearViewerCache } from "../lib/viewer";

// 사이트 안 경로만 받는다. "//다른곳"이나 javascript: 같은 주소로 보내지 않는다.
function isSitePath(url: unknown): url is string {
  return typeof url === "string" && url.startsWith("/") && !url.startsWith("//") && !url.startsWith("/\\");
}

/** 앱 웹뷰에서만 동작한다. 앱이 보낸 메시지를 처리하고, 바깥 사이트 링크는 앱이 시스템 브라우저로 열게 넘긴다. */
export function AppBridgeHost() {
  const router = useRouter();

  useEffect(() => {
    if (!isAppWebView()) return;

    const stopListening = onAppMessage((message) => {
      const payload = (message.payload ?? {}) as Record<string, unknown>;
      if (message.type === "session" && typeof payload.accessToken === "string") {
        // 앱 토큰으로 이 웹뷰의 쿠키 저장소에 웹 로그인 쿠키를 만든다. 웹뷰 안에서 불러야 쿠키가 웹뷰에 남는다.
        void csrfFetch(API_ENDPOINTS.auth.appWebSession, {
          method: "POST",
          headers: { Authorization: `Bearer ${payload.accessToken}` },
        }).then((response) => {
          if (!response.ok) return;
          clearViewerCache();
          window.location.reload();
        }).catch(() => {});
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
      if (message.type === "navigate" && isSitePath(payload.url)) {
        router.push(payload.url);
      }
    });

    // 바깥 사이트 링크를 웹뷰 안에서 열면 앱 화면을 벗어난다. 앱이 시스템 브라우저로 열게 넘긴다.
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
