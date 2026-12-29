"use client";

import Script from "next/script";
import { usePathname } from "next/navigation";
import { useEffect, useState } from "react";
import { GA_ID, SOCIAL_LOGIN_KEY, track, trackPageView } from "../lib/analytics";
import { fetchViewer, isAdminViewer, peekViewer } from "../lib/viewer";

type GaWindow = Window & { dataLayer?: unknown[]; gtag?: (...args: unknown[]) => void } & Record<string, unknown>;

// 운영자 본인의 방문이 통계에 섞이지 않게 관리자 화면과 관리자 계정은 측정하지 않는다.
// 회원 여부를 확인한 뒤에 GA를 켜서 첫 페이지 보기부터 걸러낸다. GA 공식 차단 플래그(ga-disable-ID)도 함께 건다.
// 회원 확인이 실패해 관리자인지 모르면 켜지 않고, 다음 화면 이동에서 다시 확인한다.
export function Analytics() {
  const pathname = usePathname();
  const [enabled, setEnabled] = useState(false);

  useEffect(() => {
    if (!GA_ID) return;
    let cancelled = false;
    void fetchViewer().then((viewer) => {
      if (cancelled) return;
      const win = window as unknown as GaWindow;
      const excluded = pathname.startsWith("/admin") || isAdminViewer(viewer);
      win[`ga-disable-${GA_ID}`] = excluded;
      if (excluded || peekViewer() === undefined) return;
      if (!win.gtag) {
        win.dataLayer = win.dataLayer || [];
        win.gtag = function gtag() {
          // gtag.js는 배열이 아니라 arguments 객체를 받아야 명령으로 인식한다.
          // eslint-disable-next-line prefer-rest-params
          win.dataLayer!.push(arguments);
        };
        // 자동 page_view는 화면 제목(글 제목, 닉네임)과 쿼리(검색어)를 그대로 싣는다. 끄고 trackPageView로 직접 보낸다.
        // Google 태그는 "js" 명령을 처리할 때 자동 page_view를 보낸다. config의 send_page_view만으로는 늦어서
        // 첫 화면에 page_view가 두 번 나갔다(2026-12-21 확인). 그래서 "js"보다 먼저 set으로 끈다.
        win.gtag("set", { send_page_view: false });
        win.gtag("js", new Date());
        win.gtag("config", GA_ID, { send_page_view: false });
      }
      setEnabled(true);
      trackPageView(pathname);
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

  return enabled ? <Script id="ga4" src={`https://www.googletagmanager.com/gtag/js?id=${GA_ID}`} strategy="afterInteractive" /> : null;
}
