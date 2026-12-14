import { useId, type CSSProperties } from "react";
import type { TimeOfDay, WeatherGlyphKind } from "../lib/weeklyWeather";

/** 렌더마다 위치가 바뀌지 않게 인덱스로 정하는 0~1 값. Math.random을 쓰면 다시 그릴 때마다 빗줄기가 튄다. */
function spread(index: number, salt: number): number {
  const x = Math.sin(index * 12.9898 + salt * 78.233) * 43758.5453;
  return x - Math.floor(x);
}

function between(index: number, salt: number, min: number, max: number): number {
  return min + spread(index, salt) * (max - min);
}

function Drops({ count, className }: { count: number; className: string }) {
  return Array.from({ length: count }, (_, i) => {
    const duration = between(i, 2, 0.6, 1);
    const style: CSSProperties = {
      left: `${between(i, 1, 0, 112)}%`,
      opacity: between(i, 4, 0.5, 1),
      animationDuration: `${duration}s`,
      animationDelay: `-${between(i, 3, 0, duration)}s`,
    };
    return <i key={i} className={className} style={style} />;
  });
}

function Flakes({ count }: { count: number }) {
  return Array.from({ length: count }, (_, i) => {
    const size = between(i, 5, 2.5, 5.5);
    const duration = between(i, 2, 5, 9);
    const style: CSSProperties = {
      left: `${between(i, 1, 0, 100)}%`,
      width: `${size}px`,
      height: `${size}px`,
      opacity: between(i, 4, 0.55, 1),
      animationDuration: `${duration}s`,
      animationDelay: `-${between(i, 3, 0, duration)}s`,
    };
    return <i key={i} className="weather-sky-flake" style={style} />;
  });
}

/** 구름 진하기. 구름 조금은 옅게, 뇌우는 가장 짙게 둔다. 맑음과 안개는 구름 층이 없다. */
const CLOUD_OPACITY: Partial<Record<WeatherGlyphKind, number>> = {
  partly: 0.5,
  cloud: 0.9,
  drizzle: 0.8,
  rain: 0.9,
  snow: 0.7,
  storm: 1,
};

/**
 * 오늘 카드 뒤에 까는 움직이는 하늘. 시간대(time)에 따라 배경색은 CSS가 정하고, 맑은 밤에는 별을 띄운다. 구름은 그린 모양이 아니라 프랙털 노이즈(feTurbulence)로 만들어 실제 하늘처럼 보이게 한다.
 * 구름 두 겹이 다른 속도로 흐르고, 그 아래로 비와 눈이 내린다. 장식이라 스크린 리더에서 숨기고, 동작 줄이기 설정이면 CSS에서 멈춘다.
 */
function Stars({ count }: { count: number }) {
  return Array.from({ length: count }, (_, i) => {
    const duration = between(i, 2, 2, 5);
    const style: CSSProperties = {
      left: `${between(i, 1, 0, 100)}%`,
      top: `${between(i, 6, 0, 70)}%`,
      animationDuration: `${duration}s`,
      animationDelay: `-${between(i, 3, 0, duration)}s`,
    };
    return <i key={i} className="weather-sky-star" style={style} />;
  });
}

export function WeatherSky({ kind, time = "day" }: { kind: WeatherGlyphKind; time?: TimeOfDay }) {
  const night = time === "night";
  // 필터 id가 페이지에서 겹치지 않게 컴포넌트마다 따로 만든다.
  const id = useId().replace(/:/g, "");
  const cloud = CLOUD_OPACITY[kind];
  return (
    <div className="weather-sky" aria-hidden="true">
      <svg className="weather-sky-defs" width="0" height="0" focusable="false">
        <defs>
          <filter id={`${id}-c1`} x="0" y="0" width="100%" height="100%">
            <feTurbulence type="fractalNoise" baseFrequency="0.006 0.014" numOctaves={5} seed={7} stitchTiles="stitch" />
            <feColorMatrix type="matrix" values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 2.6 -1.05" />
            <feGaussianBlur stdDeviation="1.2" />
          </filter>
          <filter id={`${id}-c2`} x="0" y="0" width="100%" height="100%">
            <feTurbulence type="fractalNoise" baseFrequency="0.009 0.02" numOctaves={4} seed={21} stitchTiles="stitch" />
            <feColorMatrix type="matrix" values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 2.4 -1.0" />
          </filter>
          <filter id={`${id}-fog`} x="0" y="0" width="100%" height="100%">
            <feTurbulence type="fractalNoise" baseFrequency="0.003 0.04" numOctaves={3} seed={3} stitchTiles="stitch" />
            <feColorMatrix type="matrix" values="0 0 0 0 1  0 0 0 0 1  0 0 0 0 1  0 0 0 2.2 -0.7" />
            <feGaussianBlur stdDeviation="4" />
          </filter>
        </defs>
      </svg>
      {/* 해와 달은 왼쪽 아이콘이 맡는다. 하늘에도 그리면 두 개로 보인다. 맑은 밤에는 별만 반짝인다. */}
      {kind === "sun" && night && <Stars count={26} />}
      {cloud !== undefined && (
        <>
          <div className="weather-sky-clouds is-back">
            <svg width="100%" height="100%" opacity={cloud}>
              <rect width="100%" height="100%" filter={`url(#${id}-c1)`} />
            </svg>
          </div>
          <div className="weather-sky-clouds is-front">
            <svg width="100%" height="100%" opacity={cloud * 0.75}>
              <rect width="100%" height="100%" filter={`url(#${id}-c2)`} />
            </svg>
          </div>
        </>
      )}
      {kind === "fog" && (
        <div className="weather-sky-fog">
          <svg width="100%" height="100%">
            <rect width="100%" height="100%" filter={`url(#${id}-fog)`} />
          </svg>
        </div>
      )}
      {(kind === "rain" || kind === "storm") && <Drops count={30} className="weather-sky-drop" />}
      {kind === "drizzle" && <Drops count={16} className="weather-sky-drop is-thin" />}
      {kind === "snow" && <Flakes count={26} />}
      {kind === "storm" && <i className="weather-sky-flash" />}
    </div>
  );
}
