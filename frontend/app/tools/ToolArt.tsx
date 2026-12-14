import type { ReactNode } from "react";
import { SLOPE_ART } from "./toolArtPaths";

export type ToolArtKind = "season-pass" | "prices" | "deck" | "ski" | "slopes-kr" | "slopes-jp" | "season-log" | "practice" | "character";

/**
 * 라이더 도구 카드 뒤에 까는 그림. 카드가 늘어 제목만으로는 무엇을 하는 도구인지 알기 어려워,
 * 도구가 보여 주는 화면을 단순하게 그려 둔다(시즌권은 다녀온 날 달력, 슬로프맵은 실제 등고선과 코스).
 * 장식이라 스크린 리더에서 숨긴다. 색은 tools.css의 --tool-art-* 토큰을 따라 다크 모드에서도 바뀐다.
 */
export function ToolArt({ kind }: { kind: ToolArtKind }) {
  return (
    <span className="tool-art" data-art={kind} aria-hidden="true">
      {kind === "slopes-kr" || kind === "slopes-jp" ? <SlopeArt map={kind === "slopes-kr" ? "kr" : "jp"} /> : SCENES[kind]}
    </span>
  );
}

function SlopeArt({ map }: { map: "kr" | "jp" }) {
  const art = SLOPE_ART[map];
  const pistes = art.pistes as Partial<Record<string, string>>;
  return (
    <svg viewBox={`0 0 ${art.w} ${art.h}`} preserveAspectRatio="xMidYMid slice">
      <path className="tool-art-contour" d={art.contours} />
      <path className="tool-art-lift" d={art.lifts} />
      {(["beginner", "intermediate", "advanced", "expert"] as const).map((diff) =>
        pistes[diff] ? <path key={diff} className={`tool-art-piste is-${diff}`} d={pistes[diff]} /> : null,
      )}
    </svg>
  );
}

/** 0~1 값을 인덱스로 고정해 다시 그려도 모양이 같다. */
function spread(index: number, salt: number): number {
  const x = Math.sin(index * 12.9898 + salt * 78.233) * 43758.5453;
  return x - Math.floor(x);
}

// 시즌권 본전: 다녀온 날이 채워지는 달력과 본전까지 차오르는 막대.
const seasonPass = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {Array.from({ length: 28 }, (_, i) => (
      <rect
        key={i}
        className={i < 17 ? "tool-art-fill" : "tool-art-soft"}
        x={120 + (i % 7) * 30}
        y={36 + Math.floor(i / 7) * 30}
        width="22"
        height="22"
        rx="5"
      />
    ))}
    <rect className="tool-art-soft" x="120" y="172" width="202" height="10" rx="5" />
    <rect className="tool-art-strong" x="120" y="172" width="124" height="10" rx="5" />
    <path className="tool-art-line" d="M262 160V194" />
  </svg>
);

// 가격 비교: 리조트마다 시즌권 막대와 리프트권 막대를 나란히.
const prices = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {[0.92, 0.7, 0.84, 0.58, 0.76, 0.64].map((v, i) => (
      <g key={i}>
        <rect className="tool-art-strong" x="130" y={38 + i * 30} width={190 * v} height="9" rx="4.5" />
        <rect className="tool-art-fill" x="130" y={49 + i * 30} width={190 * v * (0.35 + spread(i, 1) * 0.2)} height="7" rx="3.5" />
      </g>
    ))}
  </svg>
);

// 데크 사이즈: 위에서 본 보드(노즈와 테일, 허리가 들어간 사이드컷, 바인딩 두 개)와 길이 치수선.
const deck = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {/* 글과 붙지 않게 오른쪽으로 조금 밀고 줄인다. */}
    <g transform="translate(36 14) scale(0.9)">
    <path className="tool-art-line" d="M118 70H342M118 62V78M342 62V78M118 70l8-4v8zM342 70l-8-4v8z" />
    <text className="tool-art-label" x="230" y="60" textAnchor="middle">154</text>
    <path
      className="tool-art-board"
      d="M152 96Q230 106 308 96C330 94 344 106 344 120C344 134 330 146 308 144Q230 134 152 144C130 146 116 134 116 120C116 106 130 94 152 96Z"
    />
    <path className="tool-art-line" d="M140 120H320" strokeDasharray="2 5" />
    {[
      { x: 196, deg: 15 },
      { x: 264, deg: -9 },
    ].map(({ x, deg }) => (
      <g key={x} transform={`rotate(${deg} ${x} 120)`}>
        <rect className="tool-art-binding" x={x - 13} y="101" width="26" height="38" rx="9" />
        <rect className="tool-art-strong" x={x - 16} y="108" width="32" height="6" rx="3" />
        <rect className="tool-art-strong" x={x - 16} y="125" width="32" height="6" rx="3" />
      </g>
    ))}
    </g>
  </svg>
);

// 스키 사이즈: 세워 둔 스키 한 쌍과 키 눈금.
const ski = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {[220, 252].map((x) => (
      <g key={x}>
        <path className="tool-art-board" d={`M${x} 28C${x} 18 ${x + 6} 12 ${x + 12} 16V222H${x}Z`} />
        <rect className="tool-art-strong" x={x - 2} y="118" width="16" height="22" rx="3" />
      </g>
    ))}
    <path className="tool-art-line" d="M300 16V222" />
    {Array.from({ length: 11 }, (_, i) => (
      <path key={i} className="tool-art-line" d={`M300 ${16 + i * 20.6}h${i % 5 === 0 ? 12 : 7}`} />
    ))}
  </svg>
);

// 시즌 기록: 다녀온 날이 진하게 찍힌 시즌 달력.
const seasonLog = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {Array.from({ length: 49 }, (_, i) => {
      const v = spread(i, 7);
      const cls = v > 0.78 ? "tool-art-strong" : v > 0.55 ? "tool-art-fill" : "tool-art-soft";
      return <rect key={i} className={cls} x={130 + (i % 7) * 27} y={28 + Math.floor(i / 7) * 27} width="20" height="20" rx="4" />;
    })}
  </svg>
);

// 연습 스티커북: 칠한 스티커와 빈 칸이 섞인 동그란 격자.
const practice = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {Array.from({ length: 16 }, (_, i) => {
      const v = spread(i, 11);
      const cls = v > 0.62 ? "tool-art-strong" : v > 0.36 ? "tool-art-fill" : "tool-art-soft";
      return <circle key={i} className={cls} cx={158 + (i % 4) * 46} cy={46 + Math.floor(i / 4) * 46} r="17" />;
    })}
  </svg>
);

// 캐릭터 테스트: 부채꼴로 펼친 캐릭터 카드.
const character = (
  <svg viewBox="0 0 360 240" preserveAspectRatio="xMaxYMid meet">
    {/* 가운데 카드가 맨 앞에 오도록 마지막에 그린다. */}
    {[-16, 16, 0].map((deg, i) => (
      <g key={deg} transform={`rotate(${deg} 250 230)`}>
        <rect className={i === 2 ? "tool-art-card is-front" : "tool-art-card"} x="206" y="44" width="88" height="124" rx="10" />
        <circle className={i === 2 ? "tool-art-strong" : "tool-art-fill"} cx="250" cy="92" r="18" />
        <rect className="tool-art-soft" x="222" y="128" width="56" height="8" rx="4" />
        <rect className="tool-art-soft" x="230" y="144" width="40" height="8" rx="4" />
      </g>
    ))}
  </svg>
);

const SCENES: Record<Exclude<ToolArtKind, "slopes-kr" | "slopes-jp">, ReactNode> = {
  "season-pass": seasonPass,
  prices,
  deck,
  ski,
  "season-log": seasonLog,
  practice,
  character,
};
