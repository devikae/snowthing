"use client";

import { useState } from "react";
import Link from "next/link";
import { useParams } from "next/navigation";
import { PageHeading } from "../../../components/PageHeading";
import { API_ENDPOINTS } from "../../../lib/api";
import { csrfFetch } from "../../../lib/csrfFetch";
import { confirm } from "../../../lib/feedback";
import {
  STATUS_LABELS,
  formatUpdatedAt,
  type FacilityOperation,
  type FacilityStatus,
  type FacilityType,
  type OperationStatus,
  type ResortOperation,
} from "../../../lib/resortOperation";
import { ask } from "../../adminConfirm";
import { readErrorMessage } from "../../adminTypes";
import { useAdminFetch } from "../../useAdminFetch";

const STATUSES: OperationStatus[] = ["OPEN", "PREPARING", "CLOSED"];

interface Change {
  facilityType: FacilityType;
  facilityId: number;
  dayStatus: OperationStatus;
  nightStatus: OperationStatus | null;
  reason: string | null;
}

/** 저장 요청 한 줄. 미입력 주간은 운휴로 보지 않고 바꾸는 값으로만 채운다. */
function changeOf(type: FacilityType, facility: FacilityOperation, patch: Partial<Change>): Change {
  const night = facility.nightStatus === "UNKNOWN" ? null : facility.nightStatus;
  return {
    facilityType: type,
    facilityId: facility.id,
    dayStatus: facility.dayStatus === "UNKNOWN" ? "CLOSED" : facility.dayStatus,
    nightStatus: night,
    reason: facility.reason,
    ...patch,
  };
}

/**
 * 리조트 한 곳의 리프트와 슬로프 운행 상태 (IKA-233). 버튼을 누르면 그 시설만 바로 저장한다.
 * 사유는 입력칸을 벗어날 때 저장한다. 전체 운행, 전체 운휴는 주간 상태만 모두 바꾸고 야간과 사유는 그대로 둔다.
 */
export default function AdminResortOperationPage() {
  const params = useParams<{ resortCode: string }>();
  const code = params.resortCode;
  const loaded = useAdminFetch<ResortOperation>(code ? API_ENDPOINTS.admin.resortOperation(code) : null, "운행 상태를 불러오지 못했습니다.");
  const [saved, setSaved] = useState<ResortOperation | null>(null);
  const [saving, setSaving] = useState(false);
  const [error, setError] = useState<string | null>(null);
  // 저장 응답은 그 리조트 것만 쓴다. 같은 화면 안에서 다른 리조트로 옮겨 가도 이전 리조트 값이 남지 않게 한다.
  const resort = (saved?.resortCode === code ? saved : null) ?? loaded.data;

  async function save(changes: Change[]) {
    if (!code || changes.length === 0) return;
    setSaving(true);
    setError(null);
    try {
      const response = await csrfFetch(API_ENDPOINTS.admin.resortOperation(code), {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        credentials: "include",
        body: JSON.stringify({ changes }),
      });
      if (!response.ok) throw new Error(await readErrorMessage(response, "저장하지 못했습니다."));
      setSaved((await response.json()) as ResortOperation);
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : "저장하지 못했습니다.");
    } finally {
      setSaving(false);
    }
  }

  async function bulk(status: OperationStatus) {
    if (!resort) return;
    const label = STATUS_LABELS[status];
    const ok = await confirm(
      ask(`${resort.resortName} 리프트와 슬로프를 모두 주간 ${label}으로 바꿀까요? 야간 상태와 사유는 그대로 둡니다.`, `전체 ${label}`, status === "CLOSED"),
    );
    if (!ok) return;
    await save([
      ...resort.lifts.map((lift) => changeOf("LIFT", lift, { dayStatus: status })),
      ...resort.slopes.map((slope) => changeOf("SLOPE", slope, { dayStatus: status })),
    ]);
  }

  const section = (type: FacilityType, title: string, items: FacilityOperation[]) => (
    <section className="panel admin-section" aria-label={title}>
      <h2>
        {title} {items.filter((item) => item.dayStatus === "OPEN" || item.nightStatus === "OPEN").length}/{items.length}
      </h2>
      {items.length === 0 && <p className="admin-meta">등록된 {title}가 없습니다.</p>}
      <div className="admin-list">
        {items.map((item) => (
          <FacilityRow key={item.id} type={type} item={item} disabled={saving} onSave={(patch) => save([changeOf(type, item, patch)])} />
        ))}
      </div>
    </section>
  );

  return (
    <>
      <PageHeading
        title={resort ? `${resort.resortName} 운행 상태` : "운행 상태"}
        description="버튼을 누르면 바로 저장됩니다. 공개 API와 사용자 화면에는 1~2분 안에 보입니다."
        breadcrumb={<Link href="/admin/resort-operations">리조트 목록</Link>}
      />
      {loaded.error && (
        <p className="admin-error" role="alert">
          {loaded.error}
        </p>
      )}
      {loaded.loading && !resort && <p className="admin-meta">불러오는 중...</p>}
      {resort && (
        <>
          <section className="panel admin-section" aria-label="전체 바꾸기">
            <div className="admin-toolbar">
              <span className={resort.stale ? "admin-op-stale" : "admin-meta"}>
                {resort.lastUpdatedAt ? `마지막 수정 ${formatUpdatedAt(resort.lastUpdatedAt)}` : "아직 입력하지 않았습니다"}
                {resort.stale && resort.lastUpdatedAt ? ", 오늘 수정 없음" : ""}
              </span>
              <span className="admin-op-bulk">
                <button className="admin-button primary" type="button" disabled={saving} onClick={() => bulk("OPEN")}>
                  전체 운행
                </button>
                <button className="admin-button danger" type="button" disabled={saving} onClick={() => bulk("CLOSED")}>
                  전체 운휴
                </button>
              </span>
            </div>
            {error && (
              <p className="admin-error" role="alert">
                {error}
              </p>
            )}
          </section>
          {section("SLOPE", "슬로프", resort.slopes)}
          {section("LIFT", "리프트", resort.lifts)}
        </>
      )}
    </>
  );
}

function StatusButtons({
  label,
  value,
  allowEmpty,
  disabled,
  onPick,
}: {
  label: string;
  value: FacilityStatus;
  allowEmpty: boolean;
  disabled: boolean;
  onPick: (status: OperationStatus | null) => void;
}) {
  return (
    <span className="admin-filter admin-op-buttons" role="group" aria-label={label}>
      <span className="admin-op-label">{label}</span>
      {STATUSES.map((status) => (
        <button
          key={status}
          type="button"
          className={`admin-op-${status.toLowerCase()}`}
          aria-pressed={value === status}
          disabled={disabled}
          onClick={() => value !== status && onPick(status)}
        >
          {STATUS_LABELS[status]}
        </button>
      ))}
      {allowEmpty && (
        <button type="button" className="admin-op-none" aria-pressed={value === "UNKNOWN"} disabled={disabled} onClick={() => value !== "UNKNOWN" && onPick(null)}>
          없음
        </button>
      )}
    </span>
  );
}

function FacilityRow({
  type,
  item,
  disabled,
  onSave,
}: {
  type: FacilityType;
  item: FacilityOperation;
  disabled: boolean;
  onSave: (patch: Partial<Change>) => void;
}) {
  const [reason, setReason] = useState(item.reason ?? "");
  const updated = formatUpdatedAt(item.updatedAt);
  const saveReason = () => {
    const next = reason.trim() || null;
    if (next !== (item.reason ?? null)) onSave({ reason: next });
  };
  return (
    <div className="admin-row admin-op-row">
      <span>
        <p>{item.name}</p>
        <small className={item.stale ? "admin-op-stale" : "admin-meta"}>
          {updated ? `${updated}${item.updatedBy ? ` ${item.updatedBy}` : ""}` : "미입력"}
        </small>
      </span>
      <span className="admin-op-fields">
        <StatusButtons
          label="주간"
          value={item.dayStatus}
          allowEmpty={false}
          disabled={disabled}
          onPick={(status) => status && onSave({ dayStatus: status })}
        />
        <StatusButtons
          label="야간"
          value={item.nightStatus}
          allowEmpty
          disabled={disabled || item.dayStatus === "UNKNOWN"}
          onPick={(status) => onSave({ nightStatus: status })}
        />
        <input
          className="admin-op-reason"
          type="text"
          value={reason}
          maxLength={100}
          placeholder={type === "LIFT" ? "사유 (강풍, 정비 등)" : "사유 (정설, 적설 부족 등)"}
          aria-label={`${item.name} 사유`}
          disabled={disabled || item.dayStatus === "UNKNOWN"}
          onChange={(event) => setReason(event.target.value)}
          onBlur={saveReason}
          onKeyDown={(event) => event.key === "Enter" && event.currentTarget.blur()}
        />
      </span>
    </div>
  );
}
