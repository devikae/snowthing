// IKA-142 리조트 오늘 카드. 설계: docs/conception/042_resort_share_card/01_design.md

export const CARD_SIZE = { width: 1200, height: 630 } as const;

const KST_HOUR = new Intl.DateTimeFormat("en-CA", {
  timeZone: "Asia/Seoul",
  year: "numeric",
  month: "2-digit",
  day: "2-digit",
  hour: "2-digit",
  hourCycle: "h23",
});

/**
 * KST 기준 "YYYYMMDDHH". 카드 이미지 주소의 v 값이다.
 * 카카오는 미리보기 썸네일을 이미지 주소 기준으로 오래(공지상 100일) 보관한다. 주소가 같으면 어제 카드가 계속 보이므로 한 시간마다 주소를 바꾼다.
 */
export function cardVersion(now: Date): string {
  const parts = Object.fromEntries(KST_HOUR.formatToParts(now).map((part) => [part.type, part.value]));
  return `${parts.year}${parts.month}${parts.day}${parts.hour}`;
}

export function cardPath(slug: string, now: Date): string {
  return `/resorts/${slug}/card?v=${cardVersion(now)}`;
}

/** 공유 버튼이 보내는 링크. GA4가 유입 경로를 공유 카드로 구분하도록 utm 값을 붙인다. 검색용 대표 주소(canonical)는 그대로다. */
export function sharePath(slug: string): string {
  return `/resorts/${slug}?utm_source=share&utm_medium=social&utm_campaign=resort_card`;
}
