"use client";

import { useEffect, useState } from "react";
import { API_ENDPOINTS } from "./api";

// 서버에 켜진 소셜 로그인 수단 (IKA-150). 키가 없는 Apple 같은 버튼을 숨긴다. 실패하면 빈 목록이라 선택 버튼만 숨는다.
let cached: Promise<string[]> | null = null;

function loadProviders(): Promise<string[]> {
  if (!cached) {
    cached = fetch(API_ENDPOINTS.auth.providers, { credentials: "omit" })
      .then((response) => (response.ok ? response.json() : { providers: [] }))
      .then((body) => (Array.isArray(body?.providers) ? body.providers : []))
      .catch(() => {
        cached = null;
        return [];
      });
  }
  return cached;
}

export function useProviderEnabled(provider: string): boolean {
  const [enabled, setEnabled] = useState(false);
  useEffect(() => {
    let active = true;
    void loadProviders().then((providers) => { if (active) setEnabled(providers.includes(provider)); });
    return () => { active = false; };
  }, [provider]);
  return enabled;
}
