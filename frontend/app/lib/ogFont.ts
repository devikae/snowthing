/** 링크 미리보기 카드(시즌 결산, 리조트 오늘 카드) 공통 색. */
export const OG_NAVY = "#0f2942";
export const OG_SKY = "#38bdf8";

const FONT_TIMEOUT_MS = 3000;

// ImageResponse의 기본 글꼴에는 한글이 없다. Google Fonts에서 카드에 쓰는 글자만 담은 부분 글꼴(text=)을 받는다.
// User-Agent 없이 요청하면 ImageResponse가 읽을 수 있는 TTF 주소를 준다. 실패하면 null을 돌려 한글 없는 카드로 그린다.
export async function loadKoreanFont(text: string): Promise<ArrayBuffer | null> {
  try {
    const cssUrl = `https://fonts.googleapis.com/css2?family=Noto+Sans+KR:wght@700&text=${encodeURIComponent(text)}`;
    const css = await (await fetch(cssUrl, { signal: AbortSignal.timeout(FONT_TIMEOUT_MS) })).text();
    const fontUrl = css.match(/src: url\((.+?)\) format\('(opentype|truetype)'\)/)?.[1];
    if (!fontUrl) return null;
    const font = await fetch(fontUrl, { signal: AbortSignal.timeout(FONT_TIMEOUT_MS) });
    return font.ok ? await font.arrayBuffer() : null;
  } catch {
    return null;
  }
}
