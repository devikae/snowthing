export interface DailyTemperature {
  min: number | null;
  max: number | null;
}

export interface DailyForecast {
  date: string;
  weatherCode: number | null;
  precipitationProbability: number | null;
  base: DailyTemperature;
  summit: DailyTemperature;
  snowfallCm: number | null;
  /** 베이스 일출과 일몰, KST "2026-12-11T07:27:00". 예전 응답이나 빈 날은 없다. */
  sunrise?: string | null;
  sunset?: string | null;
}

export interface ResortForecast {
  resortCode: string;
  name: string;
  baseElevation: number;
  summitElevation: number;
  /** 베이스의 지금 습도(%). 서버가 1시간마다 받아 두므로 그만큼 늦을 수 있다. */
  humidity?: number | null;
  days: DailyForecast[];
}

export interface WeeklyWeather {
  fetchedAt: string;
  stale: boolean;
  resorts: ResortForecast[];
}

export type WeatherGlyphKind = "sun" | "partly" | "cloud" | "fog" | "drizzle" | "rain" | "snow" | "storm";

export interface WeatherLook {
  label: string;
  glyph: WeatherGlyphKind;
}

/** Open-Meteo가 주는 WMO 날씨 코드를 화면 문구와 아이콘 종류로 바꾼다. */
export function weatherLook(code: number | null): WeatherLook {
  if (code === null) return { label: "정보 없음", glyph: "cloud" };
  if (code === 0) return { label: "맑음", glyph: "sun" };
  if (code <= 2) return { label: "구름 조금", glyph: "partly" };
  if (code === 3) return { label: "흐림", glyph: "cloud" };
  if (code === 45 || code === 48) return { label: "안개", glyph: "fog" };
  if (code >= 51 && code <= 57) return { label: "이슬비", glyph: "drizzle" };
  if ((code >= 61 && code <= 67) || (code >= 80 && code <= 82)) return { label: "비", glyph: "rain" };
  if (isSnowCode(code)) return { label: "눈", glyph: "snow" };
  if (code >= 95) return { label: "뇌우", glyph: "storm" };
  return { label: "흐림", glyph: "cloud" };
}

/** 정상 적설이 있으면 코드가 흐림이어도 눈으로 보여 준다. */
export function dayLook(day: DailyForecast): WeatherLook {
  const look = weatherLook(day.weatherCode);
  return isSnowDay(day) && look.glyph !== "snow" ? { label: "눈", glyph: "snow" } : look;
}

function isSnowCode(code: number): boolean {
  return (code >= 71 && code <= 77) || code === 85 || code === 86;
}

/** 눈 예보가 있는 날. 날씨 코드가 눈이거나 정상 적설이 0.5cm 이상이면 눈으로 본다. 강수 확률 옆 아이콘을 고른다. */
export function isSnowDay(day: DailyForecast): boolean {
  const snowCode = day.weatherCode !== null && isSnowCode(day.weatherCode);
  return snowCode || (day.snowfallCm !== null && day.snowfallCm >= 0.5);
}

/** 기온은 정수로 보여 준다. -0은 0으로 쓴다. */
export function formatTemperature(value: number | null): string {
  if (value === null) return "-";
  const rounded = Math.round(value);
  return `${rounded === 0 ? 0 : rounded}°`;
}

/** 0.5cm 미만은 화면에 쓰지 않는다. */
export function formatSnowfall(value: number | null): string | null {
  if (value === null || value < 0.5) return null;
  return `${Math.round(value)}cm`;
}

const WEEKDAYS = ["일", "월", "화", "수", "목", "금", "토"];

function dayOfWeek(date: string): number {
  const [year, month, day] = date.split("-").map(Number);
  return new Date(Date.UTC(year, month - 1, day)).getUTCDay();
}

/**
 * "YYYY-MM-DD"를 요일과 "M.D"로. 오늘이면 "오늘". 주말은 글자 색을 바꾸려고 표시를 따로 준다.
 * 날짜 문자열만 쓰므로 브라우저 시간대와 무관하다.
 */
export function dayLabel(
  date: string,
  today: string | null,
): { weekday: string; monthDay: string; weekend: "sat" | "sun" | null } {
  const [, month, day] = date.split("-").map(Number);
  const dow = dayOfWeek(date);
  return {
    weekday: date === today ? "오늘" : WEEKDAYS[dow],
    monthDay: `${month}.${day}`,
    weekend: dow === 6 ? "sat" : dow === 0 ? "sun" : null,
  };
}

/** 기간 동안 정상 적설 합계(cm). */
export function weeklySnowfall(days: DailyForecast[]): number {
  return days.reduce((sum, day) => sum + (day.snowfallCm ?? 0), 0);
}

/** 7일 눈 소식 한 줄. 첫 눈 날짜와 정상 적설 합계를 쓴다. */
export function snowSummary(days: DailyForecast[], today: string | null): string {
  const snowDays = days.filter(isSnowDay);
  if (snowDays.length === 0) return `${days.length}일간 눈 소식 없음`;
  const first = snowDays[0];
  const when = first.date === today ? "오늘" : `${WEEKDAYS[dayOfWeek(first.date)]}요일`;
  const total = weeklySnowfall(days);
  const amount = total >= 0.5 ? `, ${days.length}일간 정상 ${Math.round(total)}cm` : "";
  return `${when}부터 눈 소식${amount}`;
}

/** 오늘 카드 하늘의 시간대. */
export type TimeOfDay = "day" | "dusk" | "night";

/** 일출이나 일몰이 없을 때 쓰는 시각(분). 한겨울 강원 산간 기준이다. */
const FALLBACK_SUNRISE = 7 * 60 + 30;
const FALLBACK_SUNSET = 17 * 60 + 20;

function minuteOf(value: string | null | undefined, fallback: number): number {
  const match = value ? /T(\d{2}):(\d{2})/.exec(value) : null;
  return match ? Number(match[1]) * 60 + Number(match[2]) : fallback;
}

/**
 * 지금 시각(KST 분)을 리조트의 일출과 일몰로 나눈다.
 * 일출 30분 전부터 해질녘 전까지는 낮(아침도 낮과 같은 하늘), 일몰 1시간 30분 전부터 30분 뒤까지는 해질녘, 나머지는 밤이다.
 */
export function timeOfDay(minute: number, sunrise?: string | null, sunset?: string | null): TimeOfDay {
  const rise = minuteOf(sunrise, FALLBACK_SUNRISE);
  const set = minuteOf(sunset, FALLBACK_SUNSET);
  if (minute >= set - 90 && minute < set + 30) return "dusk";
  if (minute >= rise - 30 && minute < set - 90) return "day";
  return "night";
}
