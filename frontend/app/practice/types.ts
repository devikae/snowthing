// 연습 스티커북 (IKA-124). 설계: docs/conception/040_practice_stickerbook/01_design.md

export type PracticeSport = "BOARD" | "SKI";
export type PracticeCategory = "RIDING" | "TRICK" | "PARK";

export const SPORTS: { value: PracticeSport; label: string }[] = [
  { value: "BOARD", label: "보드" },
  { value: "SKI", label: "스키" },
];

export const CATEGORIES: { value: PracticeCategory; label: string }[] = [
  { value: "RIDING", label: "라이딩" },
  { value: "TRICK", label: "트릭" },
  { value: "PARK", label: "파크" },
];

/** 스티커북 한 권. 종목과 갈래로 정한다. */
export interface PracticeBook {
  sport: PracticeSport;
  category: PracticeCategory;
}

export function bookLabel(book: PracticeBook) {
  const sport = SPORTS.find((item) => item.value === book.sport)?.label ?? "";
  const category = CATEGORIES.find((item) => item.value === book.category)?.label ?? "";
  return `${sport} ${category}`;
}

export function inBook(skill: PracticeSkill, book: PracticeBook) {
  return skill.sport === book.sport && skill.category === book.category;
}

export interface PracticeSkill {
  code: string;
  sport: PracticeSport;
  category: PracticeCategory;
  name: string;
  tips: string[];
  stickerImageUrl: string | null;
}

export interface PracticeProgress {
  code: string;
  days: number;
  level: number;
}

export interface MyPractice {
  today: string;
  recordableFrom: string;
  /** 연습한 서로 다른 날 수 */
  practicedDays: number;
  progress: PracticeProgress[];
  recentStamps: { skillCode: string; date: string }[];
  titleSkillCode: string | null;
  shareToken: string | null;
}

export interface PracticeTitleItem {
  code: string;
  name: string;
  days: number;
  level: number;
}

// 공개 스티커북. 도장 날짜는 백엔드가 보내지 않는다.
export interface SharedPractice {
  nickname: string;
  profileImageUrl: string | null;
  /** 연습한 서로 다른 날 수 */
  practicedDays: number;
  progress: PracticeProgress[];
  titles: PracticeTitleItem[];
  titleSkillCode: string | null;
}

export interface PracticeSummary {
  shareToken: string;
  boardFilled: number;
  boardTotal: number;
  skiFilled: number;
  skiTotal: number;
  topSkillName: string | null;
  topSkillDays: number;
}

// 단계는 연습한 날 1, 3, 7, 15, 30일. 백엔드 PracticeLevel과 같은 기준이다.
export const LEVEL_DAYS = [1, 3, 7, 15, 30];
export const MAX_LEVEL = LEVEL_DAYS.length;

/** 다음 단계까지 남은 날. 마지막 단계면 null. */
export function daysToNextLevel(days: number): number | null {
  const next = LEVEL_DAYS.find((threshold) => threshold > days);
  return next == null ? null : next - days;
}

export function progressMap(progress: PracticeProgress[]) {
  return new Map(progress.map((item) => [item.code, item]));
}

export function sharePath(shareToken: string) {
  return `/practice/s/${encodeURIComponent(shareToken)}`;
}

export function koreanDate(date: string) {
  const [, month, day] = date.split("-").map(Number);
  return `${month}월 ${day}일`;
}

/** 오늘(포함)부터 from까지 날짜 키 목록. 날짜 키는 YYYY-MM-DD 문자열이고 계산은 UTC로 해서 기기 시간대와 무관하다. */
export function datesBetween(from: string, today: string) {
  const dates: string[] = [];
  const cursor = new Date(`${today}T00:00:00Z`);
  const end = new Date(`${from}T00:00:00Z`);
  while (cursor >= end) {
    dates.push(cursor.toISOString().slice(0, 10));
    cursor.setUTCDate(cursor.getUTCDate() - 1);
  }
  return dates;
}

/** 시즌 방문 기록이 받는 날짜(11월 1일부터 4월 30일까지)인지. 비시즌이면 리조트를 묻지 않는다. */
export function inSeason(date: string) {
  const month = Number(date.slice(5, 7));
  return month >= 11 || month <= 4;
}
