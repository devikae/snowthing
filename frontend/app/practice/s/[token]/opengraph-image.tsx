import { ImageResponse } from "next/og";
import { fetchSharedPractice, totalDays } from "./sharedPractice";

export const alt = "눈팅 연습 스티커북";
export const size = { width: 1200, height: 630 };
export const contentType = "image/png";

const FONT_TIMEOUT_MS = 3000;
const NAVY = "#0f2942";
const SKY = "#38bdf8";

// ImageResponse의 기본 글꼴에는 한글이 없다. 시즌 결산 미리보기처럼 카드에 쓰는 글자만 담은 부분 글꼴을 받는다.
// 실패하면 null을 돌려 한글 없는 카드로 그린다.
async function loadKoreanFont(text: string): Promise<ArrayBuffer | null> {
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

export default async function Image({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  const shared = await fetchSharedPractice(token);
  const headline = shared ? `${shared.nickname} 님의 연습 스티커북` : "공유가 꺼진 스티커북이에요";
  const days = shared ? `${totalDays(shared)}` : "-";
  const titleLines = (shared?.titles ?? []).slice(0, 3).map((title) => `${title.name} ${title.days}일`);
  const countLine = shared ? `칭호 ${shared.titles.length}개` : "";
  const brand = "눈팅 SnowThing 연습 스티커북";

  const font = await loadKoreanFont([headline, ...titleLines, countLine, brand, "일 연습"].join(""));
  const korean = font != null;

  return new ImageResponse(
    (
      <div style={{ width: "100%", height: "100%", display: "flex", flexDirection: "column", justifyContent: "space-between", background: NAVY, color: "#fff", padding: "64px 72px", fontFamily: korean ? "NotoSansKR" : undefined }}>
        <div style={{ display: "flex", fontSize: 52, lineHeight: 1.25 }}>{korean ? headline : "PRACTICE STICKERBOOK"}</div>
        <div style={{ display: "flex", alignItems: "flex-end", justifyContent: "space-between" }}>
          <div style={{ display: "flex", alignItems: "flex-end" }}>
            <div style={{ display: "flex", fontSize: 180, lineHeight: 1, color: SKY }}>{days}</div>
            <div style={{ display: "flex", fontSize: 56, marginLeft: 12, marginBottom: 22 }}>{korean ? "일 연습" : "DAYS"}</div>
          </div>
          {korean && titleLines.length > 0 && <div style={{ display: "flex", flexDirection: "column", alignItems: "flex-end", fontSize: 30, color: "#e2e8f0" }}>
            {titleLines.map((line) => <div key={line} style={{ display: "flex", marginTop: 8 }}>{line}</div>)}
          </div>}
        </div>
        <div style={{ display: "flex", justifyContent: "space-between", fontSize: 26, color: "#94a3b8" }}>
          <div style={{ display: "flex" }}>{korean ? countLine : ""}</div>
          <div style={{ display: "flex" }}>{korean ? brand : "snowthing.org"}</div>
        </div>
      </div>
    ),
    { ...size, fonts: font ? [{ name: "NotoSansKR", data: font, weight: 700, style: "normal" }] : undefined },
  );
}
