"use client";

import { GoogleAnalytics } from "@next/third-parties/google";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { GA_ID, SOCIAL_LOGIN_KEY, track } from "../lib/analytics";
import { fetchViewer, isAdminViewer } from "../lib/viewer";

// 운영자 본인의 방문이 통계에 섞이지 않게 관리자 화면과 관리자 계정은 측정하지 않는다.
// 회원 여부를 확인한 뒤에 GA를 불러와 첫 페이지 보기부터 걸러낸다. GA 공식 차단 플래그(ga-disable-ID)도 함께 건다.
export function Analytics() {
  const pathname = usePathname();
  const [enabled, setEnabled] = useState(false);

  useEffect(() => {
    if (!GA_ID) return;
    let cancelled = false;
    void fetchViewer().then((viewer) => {
      if (cancelled) return;
      const excluded = pathname.startsWith("/admin") || isAdminViewer(viewer);
      (window as unknown as Record<string, boolean>)[`ga-disable-${GA_ID}`] = excluded;
      if (!excluded) setEnabled(true);
    });
    return () => { cancelled = true; };
  }, [pathname]);

  useEffect(() => {
    if (!enabled) return;
    let method: string | null = null;
    try {
      method = sessionStorage.getItem(SOCIAL_LOGIN_KEY);
      sessionStorage.removeItem(SOCIAL_LOGIN_KEY);
    } catch { /* 저장소가 막히면 소셜 로그인 이벤트만 빠진다. */ }
    if (!method) return;
    // 소셜 가입 화면으로 넘어간 경우는 아직 로그인 전이라 보내지 않는다. 가입 이벤트는 가입 화면이 보낸다.
    void fetchViewer().then((viewer) => { if (viewer) track("login", { method }); });
  }, [enabled]);

  return enabled ? <GoogleAnalytics gaId={GA_ID} /> : null;
}
