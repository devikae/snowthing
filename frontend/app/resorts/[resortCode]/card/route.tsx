import { ImageResponse } from "next/og";
import { DEFAULT_OG_IMAGE } from "../../../lib/siteMetadata";
import { OG_NAVY as NAVY, OG_SKY as SKY, loadKoreanFont } from "../../../lib/ogFont";
import { isResortReportSeason } from "../../../lib/resortReports";
import { kstDateKey } from "../../../lib/seasonOpening";
import { hasLiveResortList } from "../../../resort-cam/data";
import { resortSlug } from "../../../resort-cam/types";
import { CARD_SIZE, cardVersion } from "../../card";
import { findResort, getOpenings, getSlopeSpecs, getTodayReports, getWeather } from "../../data";
import { WEATHER_SOURCE, formatKstTime, formatMonthDay, openingView, type OpeningView } from "../../format";

// IKA-142 리조트 오늘 카드. 링크 미리보기(og:image)와 카카오톡 공유 이미지로 쓴다.
// 설계: docs/conception/042_resort_share_card/01_design.md
export const dynamic = "force-dynamic";

const MUTED = "#94a3b8";
const SOFT = "#e2e8f0";
const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];

// 같은 시간대(v 값)의 카드는 다시 그리지 않는다. 미리보기 수집기가 몰려도 글꼴 요청과 렌더는 리조트당 한 시간에 한 번이다.
// 빠진 값이 있는 카드도 1분은 보관해 백엔드 장애 중에 요청마다 조회, 글꼴, 렌더가 반복되지 않게 한다.
// 그리는 중인 카드도 Promise로 보관해 같은 시간대 첫 요청이 동시에 와도 한 번만 그린다.
// 지난 시간대 카드는 새 카드를 넣을 때 덮어쓴다(리조트 13곳이라 많아야 13개).
const INCOMPLETE_TTL_MS = 60 * 1000;
type RenderedCard = { png: ArrayBuffer; complete: boolean } | null;
const rendered = new Map<string, { version: string; expiresAt: number; card: Promise<RenderedCard> }>();

// 단위(개, 건)는 value와 나눠 둔다. 한글 글꼴이 없을 때는 숫자만 그린다.
type Fact = { label: string; value: string; unit?: string; sub?: string };

function openingLine(view: OpeningView): { main: string; tag?: string } | null {
  switch (view.kind) {
    case "upcoming":
      return { main: view.dday === "D-DAY" ? "오늘 개장" : `개장 ${view.dday}`, tag: view.confirmed ? "확정" : "예상" };
    case "opened":
      return { main: `${formatMonthDay(view.date)} 개장` };
    case "passedEstimate":
      return { main: `개장 예상일 ${formatMonthDay(view.date)}`, tag: "공지 확인" };
    default:
      return null;
  }
}

function todayLabel(today: string): string {
  const [year, month, day] = today.split("-").map(Number);
  const weekday = WEEKDAYS[new Date(Date.UTC(year, month - 1, day)).getUTCDay()];
  return `${month}월 ${day}일 (${weekday})`;
}

async function renderCard(code: string): Promise<{ png: ArrayBuffer; complete: boolean } | null> {
  const { resort } = await findResort(code);
  if (!resort) return null;
  const now = new Date();
  const today = kstDateKey(now);
  const reportSeason = isResortReportSeason(now);
  const [openings, weather, specs, reports] = await Promise.all([
    getOpenings(),
    getWeather(resort.code),
    getSlopeSpecs(),
    reportSeason ? getTodayReports() : Promise.resolve(null),
  ]);

  const opening = openingLine(openingView(openings?.resorts.find((item) => item.resortCode === resort.code), today));
  const spec = specs?.find((item) => item.code === resort.code);
  const reportCount = reports?.filter((item) => item.resortCode === resort.code).length ?? 0;

  // 받지 못한 값은 칸을 빼고 그린다. "불러오지 못했습니다"를 이미지로 남기면 메신저가 그 그림을 오래 보관한다.
  const facts: Fact[] = [];
  if (weather) {
    facts.push({
      label: "기온",
      value: `${weather.temperature.toFixed(1)}°C`,
      sub: `${formatKstTime(weather.observedAt)} ${WEATHER_SOURCE[weather.source] ?? "관측"}`,
    });
  }
  if (spec) facts.push({ label: "슬로프", value: `${spec.slopeCount}`, unit: "개" });
  if (resort.cameras.length > 0) facts.push({ label: "슬로프캠", value: `${resort.cameras.length}`, unit: "개" });
  if (reportCount > 0) facts.push({ label: "오늘 설질 제보", value: `${reportCount}`, unit: "건" });
  const shown = facts.slice(0, 3);

  const dateLabel = `${todayLabel(today)} 기준`;
  const brand = "눈팅 SnowThing";
  const address = `snowthing.org/resorts/${resortSlug(resort.code)}`;
  const texts = [resort.regionName, resort.name, dateLabel, brand, address, opening?.main ?? "", opening?.tag ?? "", ...shown.flatMap((fact) => [fact.label, fact.value, fact.unit ?? "", fact.sub ?? ""])];
  const font = await loadKoreanFont(texts.join(""));
  // 한글 글꼴을 못 받으면 한글 줄을 빼고 주소와 숫자만 그린다. 네모 글자가 찍힌 카드보다 낫다.
  const korean = font != null;

  const image = new ImageResponse(
    (
      <div style={{ width: "100%", height: "100%", display: "flex", flexDirection: "column", justifyContent: "space-between", background: NAVY, color: "#fff", padding: "56px 72px", fontFamily: korean ? "NotoSansKR" : undefined }}>
        <div style={{ display: "flex", justifyContent: "space-between", fontSize: 30, color: "#cbd5e1" }}>
          <div style={{ display: "flex" }}>{korean ? resort.regionName : ""}</div>
          <div style={{ display: "flex" }}>{korean ? dateLabel : today}</div>
        </div>
        <div style={{ display: "flex", flexDirection: "column" }}>
          <div style={{ display: "flex", fontSize: 92, lineHeight: 1.1 }}>{korean ? resort.name : resortSlug(resort.code).toUpperCase()}</div>
          {korean && opening && (
            <div style={{ display: "flex", alignItems: "center", marginTop: 20 }}>
              <div style={{ display: "flex", fontSize: 56, color: SKY }}>{opening.main}</div>
              {opening.tag && (
                <div style={{ display: "flex", marginLeft: 18, border: `2px solid ${SKY}`, borderRadius: 999, padding: "4px 18px", fontSize: 28, color: SKY }}>{opening.tag}</div>
              )}
            </div>
          )}
        </div>
        <div style={{ display: "flex" }}>
          {shown.map((fact) => (
            <div key={fact.label} style={{ display: "flex", flexDirection: "column", marginRight: 64 }}>
              {korean && <div style={{ display: "flex", fontSize: 26, color: MUTED }}>{fact.label}</div>}
              <div style={{ display: "flex", fontSize: 54, color: SOFT, marginTop: 4 }}>{korean ? `${fact.value}${fact.unit ?? ""}` : fact.value}</div>
              {korean && fact.sub && <div style={{ display: "flex", fontSize: 22, color: MUTED, marginTop: 2 }}>{fact.sub}</div>}
            </div>
          ))}
        </div>
        <div style={{ display: "flex", justifyContent: "space-between", fontSize: 26, color: MUTED }}>
          <div style={{ display: "flex" }}>{korean ? brand : "SnowThing"}</div>
          <div style={{ display: "flex" }}>{address}</div>
        </div>
      </div>
    ),
    { ...CARD_SIZE, fonts: font ? [{ name: "NotoSansKR", data: font, weight: 700, style: "normal" }] : undefined },
  );
  // 개장일, 기온, 제원, 글꼴, 실제 리조트 목록(슬로프캠 수), 제보 시즌이면 제보까지 모두 받았을 때만 완성본이다.
  // 하나라도 빠지면 1분 뒤 다시 그린다.
  const complete =
    korean && openings !== null && weather !== null && specs !== null && hasLiveResortList() && (!reportSeason || reports !== null);
  return { png: await image.arrayBuffer(), complete };
}

function cardFor(resortCode: string, version: string): Promise<RenderedCard> {
  const now = Date.now();
  const cached = rendered.get(resortCode);
  if (cached?.version === version && now < cached.expiresAt) return cached.card;
  const card = renderCard(resortCode);
  // 그리는 동안에는 같은 시간대 안에서 계속 공유한다. 다 그린 뒤 완성 여부에 따라 만료 시각을 정한다.
  const entry = { version, expiresAt: Number.POSITIVE_INFINITY, card };
  rendered.set(resortCode, entry);
  card.then(
    (result) => {
      if (!result?.complete) entry.expiresAt = Date.now() + INCOMPLETE_TTL_MS;
    },
    () => {
      // 실패한 렌더는 보관하지 않는다. 다음 요청이 다시 그린다.
      if (rendered.get(resortCode) === entry) rendered.delete(resortCode);
    },
  );
  return card;
}

export async function GET(_request: Request, { params }: { params: Promise<{ resortCode: string }> }) {
  const { resortCode } = await params;
  let card: RenderedCard;
  try {
    card = await cardFor(resortCode, cardVersion(new Date()));
  } catch (error) {
    // 렌더가 실패하면 500 대신 사이트 기본 미리보기 이미지로 보낸다. 미리보기 수집기가 깨진 응답을 보관하지 않게 한다.
    console.error("[resort-card] render failed", resortCode, error);
    return new Response(null, {
      status: 302,
      headers: { Location: DEFAULT_OG_IMAGE.url, "Cache-Control": "no-store" },
    });
  }
  if (!card) return new Response("Not Found", { status: 404 });
  return new Response(card.png, {
    headers: {
      "Content-Type": "image/png",
      // 주소의 v 값이 한 시간마다 바뀌므로 한 시간 보관해도 지난 카드가 남지 않는다. 빠진 값이 있는 카드는 짧게만 둔다.
      "Cache-Control": card.complete ? "public, max-age=3600" : "public, max-age=60",
    },
  });
}
