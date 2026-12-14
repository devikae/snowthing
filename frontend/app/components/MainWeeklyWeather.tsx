"use client";

import Link from "next/link";
import { useEffect, useId, useRef, useState } from "react";
import { API_ENDPOINTS } from "../lib/api";
import { apiFetch } from "../lib/csrfFetch";
import { useKstMinute } from "../lib/useKstMinute";
import { resortSlug } from "../resort-cam/types";
import { readLocal, writeLocal } from "../lib/safeStorage";
import { useKstToday } from "../lib/useKstToday";
import {
  dayLabel,
  dayLook,
  formatSnowfall,
  formatTemperature,
  isSnowDay,
  snowSummary,
  timeOfDay,
  weeklySnowfall,
  type DailyForecast,
  type DailyTemperature,
  type ResortForecast,
  type WeeklyWeather,
} from "../lib/weeklyWeather";
import { WeatherSky } from "./WeatherSky";
import { WeatherGlyph } from "./WeatherGlyph";

const SELECTED_RESORT_KEY = "snowthing.weeklyWeather.resort";

type LoadState = { status: "loading" } | { status: "failed" } | { status: "ready"; data: WeeklyWeather };

function formatFetchedAt(value: string): string {
  return new Intl.DateTimeFormat("ko-KR", {
    timeZone: "Asia/Seoul",
    hour: "2-digit",
    minute: "2-digit",
    hour12: false,
  }).format(new Date(value));
}

function elevation(value: number): string {
  return `${value.toLocaleString("ko-KR")}m`;
}

function Temperature({ value }: { value: DailyTemperature }) {
  return (
    <span className="weekly-weather-temp">
      <b>{formatTemperature(value.max)}</b>
      <small>{formatTemperature(value.min)}</small>
    </span>
  );
}

function DayName({ day, today }: { day: DailyForecast; today: string | null }) {
  const { weekday, monthDay, weekend } = dayLabel(day.date, today);
  return (
    <span className={`weekly-weather-day${weekend ? ` is-${weekend}` : ""}`}>
      <b>{weekday}</b>
      <small>{monthDay}</small>
    </span>
  );
}

function DayGlyph({ day, size }: { day: DailyForecast; size?: number }) {
  const look = dayLook(day);
  return (
    <span className="weekly-weather-glyph" title={look.label}>
      <WeatherGlyph kind={look.glyph} size={size} />
      <span className="sr-only">{look.label}</span>
    </span>
  );
}

function Chance({ day }: { day: DailyForecast }) {
  return (
    <span className={`weekly-weather-chance${chanceLevel(day.precipitationProbability)}`}>
      {day.precipitationProbability === null ? "-" : `${day.precipitationProbability}%`}
    </span>
  );
}

function Snowfall({ day }: { day: DailyForecast }) {
  const snowfall = formatSnowfall(day.snowfallCm);
  return snowfall ? <span className="weekly-weather-snow">{snowfall}</span> : <span className="weekly-weather-none">-</span>;
}

/** 강수 확률 단계. 70% 미만은 회색 그대로 두고, 70%부터 10%p마다 한 단계씩 진하게 보인다. */
function chanceLevel(probability: number | null): string {
  if (probability === null || probability < 70) return "";
  if (probability >= 90) return " is-level-3";
  if (probability >= 80) return " is-level-2";
  return " is-level-1";
}

/** 주간 날씨 응답을 기다리는 최대 시간. 넘으면 불러오지 못했다는 안내를 보여 준다. */
const WEATHER_WAIT_MS = 8000;

/** 기간 중 하루라도 적설이 있는지. 없으면 적설 줄을 통째로 숨겨 "-"만 늘어선 빈 줄을 만들지 않는다. */
function hasSnowfall(days: DailyForecast[]): boolean {
  return days.some((day) => formatSnowfall(day.snowfallCm) !== null);
}

/**
 * 오늘 카드. 첫날을 크게 보여 기준점을 잡는다. 하늘은 지금 한국 시간을 리조트 일출, 일몰로 나눈 시간대를 따른다.
 * compact(메인)이면 한 줄로 눕히고 날짜를 보조 문구로 옮기며, 7일 예보가 있는 슬로프캠으로 가는 링크를 단다.
 */
function TodayCard({
  resort,
  day,
  today,
  compact = false,
}: {
  resort: ResortForecast;
  day: DailyForecast;
  today: string | null;
  compact?: boolean;
}) {
  const { weekday, monthDay } = dayLabel(day.date, today);
  const look = dayLook(day);
  const snowfall = formatSnowfall(day.snowfallCm);
  const minute = useKstMinute();
  const time = minute === null ? "day" : timeOfDay(minute, day.sunrise, day.sunset);
  const conditions = [
    `강수 ${day.precipitationProbability === null ? "-" : `${day.precipitationProbability}%`}`,
    resort.humidity == null ? null : `습도 ${resort.humidity}%`,
  ]
    .filter(Boolean)
    .join(", ");
  return (
    <div className={`weekly-weather-today sky-${look.glyph} time-${time}${compact ? " is-compact" : ""}`}>
      <WeatherSky kind={look.glyph} time={time} />
      {!compact && (
        <p className="weekly-weather-today-date">
          {weekday} <span>{monthDay}</span>
        </p>
      )}
      <div className="weekly-weather-today-main">
        <WeatherGlyph kind={look.glyph} size={compact ? 44 : 56} night={time === "night"} />
        <div>
          <strong>{look.label}</strong>
          {compact && (
            <span>
              {weekday} {monthDay}
            </span>
          )}
          <span>{conditions}</span>
        </div>
      </div>
      <dl className={`weekly-weather-today-stats${snowfall ? " has-snow" : ""}`}>
        <div className="is-main">
          <dt>정상 {elevation(resort.summitElevation)}</dt>
          <dd>
            <Temperature value={day.summit} />
          </dd>
        </div>
        <div>
          <dt>베이스 {elevation(resort.baseElevation)}</dt>
          <dd>
            <Temperature value={day.base} />
          </dd>
        </div>
        {/* 적설이 없는 날은 칸을 비워 두지 않고 뺀다. */}
        {snowfall && (
          <div>
            <dt>적설</dt>
            <dd className="weekly-weather-snow">{snowfall}</dd>
          </div>
        )}
      </dl>
      {compact && (
        <Link className="weekly-weather-more" href={`/resort-cam/${resortSlug(resort.resortCode)}`}>
          주간 예보 보기 →
        </Link>
      )}
    </div>
  );
}

/** PC: 나머지 날을 열로 놓는다. 정상 기온과 적설이 주인공이고 베이스, 강수는 한 단계 낮춘다. */
function WideTable({ resort, days, today }: { resort: ResortForecast; days: DailyForecast[]; today: string | null }) {
  return (
    <table className="weekly-weather-table is-wide">
      <caption className="sr-only">{resort.name} 이후 {days.length}일 예보</caption>
      <thead>
        <tr>
          <th scope="col" className="weekly-weather-rowhead">
            <span className="sr-only">항목</span>
          </th>
          {days.map((day) => (
            <th key={day.date} scope="col">
              <DayName day={day} today={today} />
              <DayGlyph day={day} />
            </th>
          ))}
        </tr>
      </thead>
      <tbody>
        <tr className="is-main">
          <th scope="row" className="weekly-weather-rowhead">
            정상 <small>{elevation(resort.summitElevation)}</small>
          </th>
          {days.map((day) => (
            <td key={day.date}>
              <Temperature value={day.summit} />
            </td>
          ))}
        </tr>
        <tr className="is-sub">
          <th scope="row" className="weekly-weather-rowhead">
            베이스 <small>{elevation(resort.baseElevation)}</small>
          </th>
          {days.map((day) => (
            <td key={day.date}>
              <Temperature value={day.base} />
            </td>
          ))}
        </tr>
        <tr className="is-sub">
          <th scope="row" className="weekly-weather-rowhead">강수</th>
          {days.map((day) => (
            <td key={day.date}>
              <Chance day={day} />
            </td>
          ))}
        </tr>
        {hasSnowfall(days) && (
          <tr className="is-main">
            <th scope="row" className="weekly-weather-rowhead">적설</th>
            {days.map((day) => (
              <td key={day.date}>
                <Snowfall day={day} />
              </td>
            ))}
          </tr>
        )}
      </tbody>
    </table>
  );
}

/** 모바일: 하루가 한 줄. 가로 스크롤 없이 남은 날이 한 화면에 들어온다. */
function NarrowTable({ resort, days, today }: { resort: ResortForecast; days: DailyForecast[]; today: string | null }) {
  const showSnow = hasSnowfall(days);
  return (
    <table className="weekly-weather-table is-narrow">
      <caption className="sr-only">{resort.name} 이후 {days.length}일 예보</caption>
      <thead>
        <tr>
          <th scope="col" colSpan={2}>
            <span className="sr-only">날짜와 날씨</span>
          </th>
          <th scope="col">정상</th>
          <th scope="col">베이스</th>
          <th scope="col">강수</th>
          {showSnow && <th scope="col">적설</th>}
        </tr>
      </thead>
      <tbody>
        {days.map((day) => (
          <tr key={day.date}>
            <th scope="row">
              <DayName day={day} today={today} />
            </th>
            <td>
              <DayGlyph day={day} size={24} />
            </td>
            <td className="is-main">
              <Temperature value={day.summit} />
            </td>
            <td className="is-sub">
              <Temperature value={day.base} />
            </td>
            <td className="is-sub">
              <Chance day={day} />
            </td>
            {showSnow && (
              <td className="is-main">
                <Snowfall day={day} />
              </td>
            )}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

/**
 * 리조트 고르기. 이름을 누르면 카드 안에 리조트 버튼을 바둑판으로 펼친다. 이번 주 눈 소식이 있는 리조트는 적설을 같이 보여 준다.
 * 네이티브 select는 목록 모양을 OS가 정해 사이트 디자인과 맞지 않아 직접 그린다.
 */
function ResortPicker({
  resorts,
  selected,
  onChoose,
}: {
  resorts: ResortForecast[];
  selected: ResortForecast;
  onChoose: (code: string) => void;
}) {
  const panelId = useId();
  const rootRef = useRef<HTMLDivElement>(null);
  const triggerRef = useRef<HTMLButtonElement>(null);
  const [open, setOpen] = useState(false);

  // 패널 버튼은 닫히면서 사라진다. 포커스가 body로 튀지 않게 이름 버튼으로 돌려준다.
  const close = () => {
    setOpen(false);
    triggerRef.current?.focus();
  };

  useEffect(() => {
    if (!open) return;
    const closeOnOutside = (event: PointerEvent) => {
      if (!rootRef.current?.contains(event.target as Node)) setOpen(false);
    };
    const closeOnEscape = (event: KeyboardEvent) => {
      if (event.key === "Escape") {
        setOpen(false);
        triggerRef.current?.focus();
      }
    };
    document.addEventListener("pointerdown", closeOnOutside);
    document.addEventListener("keydown", closeOnEscape);
    return () => {
      document.removeEventListener("pointerdown", closeOnOutside);
      document.removeEventListener("keydown", closeOnEscape);
    };
  }, [open]);

  return (
    <div ref={rootRef} className="weekly-weather-picker">
      <button
        ref={triggerRef}
        type="button"
        className="weekly-weather-trigger"
        aria-expanded={open}
        aria-controls={panelId}
        onClick={() => setOpen((value) => !value)}
      >
        <span className="sr-only">리조트 선택, 지금 </span>
        {selected.name}
        <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
          {open ? "expand_less" : "expand_more"}
        </span>
      </button>
      {open && (
        <div id={panelId} className="weekly-weather-panel">
          {resorts.map((item) => {
            const snow = weeklySnowfall(item.days);
            const active = item.resortCode === selected.resortCode;
            return (
              <button
                key={item.resortCode}
                type="button"
                className={active ? "active" : undefined}
                aria-pressed={active}
                onClick={() => {
                  onChoose(item.resortCode);
                  close();
                }}
              >
                <span className="weekly-weather-panel-name">{item.name}</span>
                {snow >= 1 && (
                  <span className="weekly-weather-panel-snow">
                    {Math.round(snow)}cm
                  </span>
                )}
              </button>
            );
          })}
        </div>
      )}
    </div>
  );
}

/**
 * 메인 주간 날씨. 리조트 전체 7일 예보를 한 번에 받아 두고, 리조트를 바꿀 때는 다시 요청하지 않는다.
 * 왼쪽에 오늘 카드, 오른쪽에 나머지 6일. 6일은 PC에서 날짜가 열인 표, 모바일에서 하루가 한 줄인 표를 CSS로 골라 보여 준다.
 * 외부 날씨 API는 서버만 부른다. 받지 못하면 안내 문구만 보여 주고 메인의 다른 영역은 그대로 둔다.
 * resortCode를 주면 그 리조트로 고정한다(슬로프캠 화면). 리조트는 바깥 탭으로 바꾸므로 고르는 칸과 화살표를 숨기고,
 * 그 리조트 예보가 없거나 받지 못하면 아무것도 그리지 않아 웹캠을 가리지 않는다.
 * compact(메인)이면 오늘만 한 줄로 보이고, 7일 예보는 슬로프캠 화면에서 본다(IKA-144).
 */
export function MainWeeklyWeather({ resortCode, compact = false }: { resortCode?: string; compact?: boolean } = {}) {
  const today = useKstToday();
  const [state, setState] = useState<LoadState>({ status: "loading" });
  const [selected, setSelected] = useState<string | null>(null);

  useEffect(() => {
    let alive = true;
    // 서버가 Cache-Control(10분, stale-while-revalidate 30분)을 주므로 브라우저 캐시를 그대로 쓴다.
    // 응답이 매달리면 로딩 자리만 남으므로 일정 시간이 지나면 요청을 끊고 안내 문구를 보여 준다.
    apiFetch(API_ENDPOINTS.public.weeklyWeather, { signal: AbortSignal.timeout(WEATHER_WAIT_MS) })
      .then(async (response) => (response.status === 200 ? ((await response.json()) as WeeklyWeather) : null))
      .catch(() => null)
      .then((data) => {
        if (!alive) return;
        // 날짜가 하나도 없는 리조트는 오늘 카드를 그릴 수 없어 뺀다.
        const resorts = data?.resorts.filter((resort) => resort.days.length > 0) ?? [];
        if (!data || resorts.length === 0) {
          setState({ status: "failed" });
          return;
        }
        const saved = readLocal(SELECTED_RESORT_KEY);
        setSelected(resorts.some((resort) => resort.resortCode === saved) ? saved : resorts[0].resortCode);
        setState({ status: "ready", data: { ...data, resorts } });
      });
    return () => {
      alive = false;
    };
  }, []);

  if (state.status === "loading") {
    return <section className="weekly-weather is-loading" aria-label="리조트 주간 날씨" aria-busy="true" />;
  }

  if (resortCode && (state.status === "failed" || !state.data.resorts.some((item) => item.resortCode === resortCode))) {
    return null;
  }

  if (state.status === "failed") {
    return (
      <section className="weekly-weather" aria-label="리조트 주간 날씨">
        <p className="weekly-weather-empty">날씨를 불러오지 못했어요. 잠시 후 다시 확인해 주세요.</p>
      </section>
    );
  }

  const { resorts } = state.data;
  const index = Math.max(0, resorts.findIndex((resort) => resort.resortCode === (resortCode ?? selected)));
  const resort = resorts[index];

  const choose = (code: string) => {
    setSelected(code);
    writeLocal(SELECTED_RESORT_KEY, code);
  };
  const step = (delta: number) => choose(resorts[(index + delta + resorts.length) % resorts.length].resortCode);

  return (
    <section className={`weekly-weather${compact ? " is-compact" : ""}`} aria-label="리조트 주간 날씨">
      {/* 화살표는 오른쪽 끝에 붙여 둔다. 리조트 이름 길이가 바뀌어도 누르는 자리가 그대로다. */}
      <div className="weekly-weather-head">
        <div className="weekly-weather-title">
          {resortCode ? (
            <strong className="weekly-weather-fixed-name">{resort.name} 주간 날씨</strong>
          ) : (
            <ResortPicker resorts={resorts} selected={resort} onChoose={choose} />
          )}
          <span className={`weekly-weather-summary${resort.days.some(isSnowDay) ? " is-snow" : ""}`}>
            {snowSummary(resort.days, today)}
          </span>
        </div>
        {!resortCode && (
        <div className="weekly-weather-arrows">
          <button type="button" className="weekly-weather-arrow" aria-label="이전 리조트" onClick={() => step(-1)}>
            <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">chevron_left</span>
          </button>
          <button type="button" className="weekly-weather-arrow" aria-label="다음 리조트" onClick={() => step(1)}>
            <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">chevron_right</span>
          </button>
        </div>
        )}
      </div>

      <div className="weekly-weather-body">
        <TodayCard resort={resort} day={resort.days[0]} today={today} compact={compact} />
        {/* 오늘 뒤로 남은 날이 없으면 머리 칸만 있는 빈 표를 그리지 않는다. */}
        {!compact && resort.days.length > 1 && (
          <div className="weekly-weather-week">
            <WideTable resort={resort} days={resort.days.slice(1)} today={today} />
            <NarrowTable resort={resort} days={resort.days.slice(1)} today={today} />
          </div>
        )}
      </div>

      <p className="weekly-weather-meta">
        <span>
          기온 <b>최고</b> / 최저
        </span>
        <span>
          {formatFetchedAt(state.data.fetchedAt)} 업데이트{state.data.stale ? " (갱신 지연)" : ""}
          {" "}
          <a href="https://open-meteo.com/" target="_blank" rel="noopener noreferrer">
            Open-Meteo
          </a>
        </span>
      </p>
    </section>
  );
}
