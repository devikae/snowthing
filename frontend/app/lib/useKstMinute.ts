"use client";

import { useSyncExternalStore } from "react";

const MINUTE_MS = 60_000;
const KST_OFFSET_MS = 9 * 60 * MINUTE_MS;

/** 한국 시간 0시부터 지난 분(0~1439). 한국은 서머타임이 없어 9시간을 더하면 정확하다. 기기 시간대와 상관없다. */
export function kstMinuteOfDay(now: number): number {
  return Math.floor(((now + KST_OFFSET_MS) % (24 * 60 * MINUTE_MS)) / MINUTE_MS);
}

function subscribe(onChange: () => void) {
  const timer = window.setInterval(onChange, MINUTE_MS);
  return () => window.clearInterval(timer);
}

/**
 * 지금 한국 시간(분). 카드를 켜 둔 채 시간이 지나도 하늘이 바뀌도록 1분마다 다시 읽는다.
 * 서버 렌더와 하이드레이션 중에는 null이라 서버와 브라우저 시각 차이로 불일치가 생기지 않는다.
 */
export function useKstMinute(): number | null {
  return useSyncExternalStore(
    subscribe,
    () => kstMinuteOfDay(Date.now()),
    () => null,
  );
}
