// 리프트와 슬로프 운행 상태 (IKA-233, docs/conception/047_lift_slope_operation).
// 관리자가 /admin/resort-operations에서 넣고 공개 API(/api/v1/public/resort-operations)로 읽는다.

export type OperationStatus = "OPEN" | "PREPARING" | "CLOSED";
export type FacilityStatus = OperationStatus | "UNKNOWN";
export type FacilityType = "LIFT" | "SLOPE";

export interface FacilityOperation {
  id: number;
  name: string;
  difficulty: "BEGINNER" | "INTERMEDIATE" | "ADVANCED" | "EXPERT" | null;
  dayStatus: FacilityStatus;
  nightStatus: FacilityStatus;
  reason: string | null;
  updatedAt: string | null;
  stale: boolean;
  /** 관리자 API에서만 온다. */
  updatedBy?: string;
}

export interface ResortOperation {
  resortCode: string;
  resortName: string;
  regionName: string;
  latitude: number | null;
  longitude: number | null;
  lastUpdatedAt: string | null;
  stale: boolean;
  openSlopeCount: number;
  totalSlopeCount: number;
  openLiftCount: number;
  totalLiftCount: number;
  lifts: FacilityOperation[];
  slopes: FacilityOperation[];
}

export interface ResortOperationBoard {
  generatedAt: string;
  resorts: ResortOperation[];
}

export const STATUS_LABELS: Record<FacilityStatus, string> = {
  OPEN: "운행",
  PREPARING: "준비 중",
  CLOSED: "운휴",
  UNKNOWN: "미입력",
};

/** 주간이나 야간 중 하나라도 운행이면 열린 시설이다. 서버의 열린 수 계산과 같다. */
export const isOpen = (facility: FacilityOperation) =>
  facility.dayStatus === "OPEN" || facility.nightStatus === "OPEN";

const KST_DATE = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Seoul", year: "numeric", month: "2-digit", day: "2-digit" });
const KST_TIME = new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", hour: "2-digit", minute: "2-digit", hour12: false });
const KST_MONTH_DAY = new Intl.DateTimeFormat("ko-KR", { timeZone: "Asia/Seoul", month: "numeric", day: "numeric" });

/** 오늘(KST)이면 "오늘 08:10", 아니면 "12. 21. 08:10". 값이 없으면 null. */
export function formatUpdatedAt(value: string | null, now: Date = new Date()): string | null {
  if (!value) return null;
  const time = new Date(value);
  if (Number.isNaN(time.getTime())) return null;
  const clock = KST_TIME.format(time);
  return KST_DATE.format(time) === KST_DATE.format(now) ? `오늘 ${clock}` : `${KST_MONTH_DAY.format(time)} ${clock}`;
}

/** 사용자 화면 한 줄 상태. 야간을 넣었으면 "주간 운행, 야간 운휴"처럼 둘 다 적는다. */
export function statusText(facility: FacilityOperation): string {
  if (facility.nightStatus === "UNKNOWN") return STATUS_LABELS[facility.dayStatus];
  return `주간 ${STATUS_LABELS[facility.dayStatus]}, 야간 ${STATUS_LABELS[facility.nightStatus]}`;
}

/** 전국 목록 한 줄 요약. 넣은 적 없으면 null. */
export function operationSummary(resort: ResortOperation | undefined): string | null {
  if (!resort || !resort.lastUpdatedAt || resort.totalSlopeCount + resort.totalLiftCount === 0) return null;
  const counts = `슬로프 ${resort.openSlopeCount}/${resort.totalSlopeCount}, 리프트 ${resort.openLiftCount}/${resort.totalLiftCount} 운행`;
  return resort.stale ? `${counts} (오늘 정보 아님)` : counts;
}
