import type { WeatherGlyphKind } from "../lib/weeklyWeather";

const CLOUD = "M7.2 19h10.3a4.3 4.3 0 0 0 .7-8.55A6.2 6.2 0 0 0 6.3 9.6 4.7 4.7 0 0 0 7.2 19z";
const MOON = "M15.5 3.5a8.5 8.5 0 1 0 5 15.4A7 7 0 0 1 15.5 3.5z";
const SMALL_MOON = "M11 2.6a5.6 5.6 0 1 0 3.3 10.1A4.6 4.6 0 0 1 11 2.6z";
const SMALL_CLOUD = "M8.6 20h8.6a3.6 3.6 0 0 0 .6-7.15 5.2 5.2 0 0 0-10-1.2A3.95 3.95 0 0 0 8.6 20z";

/**
 * 면을 채운 날씨 아이콘. 선 아이콘은 흐림과 눈이 색으로 갈리지 않아 직접 그린다.
 * 색은 CSS 클래스(wx-sun, wx-cloud, wx-snow 등)로 주어 다크 모드에서 바꿀 수 있게 한다.
 * night이면 맑음과 구름 조금의 해를 달로 바꾼다(오늘 카드가 밤일 때).
 */
export function WeatherGlyph({ kind, size = 28, night = false }: { kind: WeatherGlyphKind; size?: number; night?: boolean }) {
  return (
    <svg className="weather-glyph" width={size} height={size} viewBox="0 0 24 24" aria-hidden="true" focusable="false">
      {kind === "sun" && night && <path className="wx-moon" d={MOON} />}
      {kind === "partly" && night && (
        <>
          <path className="wx-moon" d={SMALL_MOON} />
          <path className="wx-cloud" d={SMALL_CLOUD} />
        </>
      )}
      {kind === "sun" && !night && (
        <g className="wx-sun">
          <circle cx="12" cy="12" r="4.6" />
          {[0, 45, 90, 135, 180, 225, 270, 315].map((angle) => (
            <rect key={angle} x="11.1" y="1.6" width="1.8" height="3.2" rx="0.9" transform={`rotate(${angle} 12 12)`} />
          ))}
        </g>
      )}
      {kind === "partly" && !night && (
        <>
          <g className="wx-sun">
            <circle cx="8.6" cy="8.4" r="3.6" />
            {[0, 60, 120, 180, 240, 300].map((angle) => (
              <rect key={angle} x="7.9" y="1.6" width="1.4" height="2.4" rx="0.7" transform={`rotate(${angle} 8.6 8.4)`} />
            ))}
          </g>
          <path className="wx-cloud" d={SMALL_CLOUD} />
        </>
      )}
      {kind === "cloud" && <path className="wx-cloud" d={CLOUD} />}
      {kind === "fog" && (
        <>
          <path className="wx-cloud" d="M7.2 15h10.3a4.3 4.3 0 0 0 .7-8.55A6.2 6.2 0 0 0 6.3 5.6 4.7 4.7 0 0 0 7.2 15z" />
          <rect className="wx-fog" x="4" y="17" width="16" height="1.6" rx="0.8" />
          <rect className="wx-fog" x="6" y="20" width="12" height="1.6" rx="0.8" />
        </>
      )}
      {(kind === "rain" || kind === "drizzle") && (
        <>
          <path className="wx-cloud" d="M7.2 14.5h10.3a4.3 4.3 0 0 0 .7-8.55A6.2 6.2 0 0 0 6.3 5.1 4.7 4.7 0 0 0 7.2 14.5z" />
          {(kind === "rain" ? [7.5, 11.5, 15.5] : [9.5, 14]).map((x) => (
            <rect key={x} className="wx-rain" x={x} y="16.2" width="1.6" height="4.6" rx="0.8" transform={`rotate(15 ${x} 18.5)`} />
          ))}
        </>
      )}
      {kind === "snow" && (
        <>
          <path className="wx-cloud" d="M7.2 14.5h10.3a4.3 4.3 0 0 0 .7-8.55A6.2 6.2 0 0 0 6.3 5.1 4.7 4.7 0 0 0 7.2 14.5z" />
          {[
            [7.6, 18],
            [12, 20.4],
            [16.4, 18],
          ].map(([cx, cy]) => (
            <circle key={cx} className="wx-snow" cx={cx} cy={cy} r="1.7" />
          ))}
        </>
      )}
      {kind === "storm" && (
        <>
          <path className="wx-cloud" d="M7.2 14.5h10.3a4.3 4.3 0 0 0 .7-8.55A6.2 6.2 0 0 0 6.3 5.1 4.7 4.7 0 0 0 7.2 14.5z" />
          <path className="wx-sun" d="M12.6 14l-3 5h2.4l-1.2 4.2 4.4-6h-2.6l1.6-3.2z" />
        </>
      )}
    </svg>
  );
}
