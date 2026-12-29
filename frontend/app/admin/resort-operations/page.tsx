"use client";

import Link from "next/link";
import { PageHeading } from "../../components/PageHeading";
import { API_ENDPOINTS } from "../../lib/api";
import { formatUpdatedAt, type ResortOperationBoard } from "../../lib/resortOperation";
import { useAdminFetch } from "../useAdminFetch";

/** 리프트와 슬로프 운행 상태 (IKA-233). 리조트를 고르면 시설별로 바로 바꾸는 화면으로 간다. */
export default function AdminResortOperationsPage() {
  const board = useAdminFetch<ResortOperationBoard>(API_ENDPOINTS.admin.resortOperations, "운행 상태를 불러오지 못했습니다.");

  return (
    <>
      <PageHeading
        title="리프트, 슬로프 운행"
        description="리조트 공식 안내를 확인해 운행 상태를 넣습니다. 오늘 바꾼 적이 없는 리조트는 사용자 화면과 공개 API에 오래된 정보로 보입니다."
      />
      <section className="panel admin-section" aria-label="리조트 목록">
        {board.error && (
          <p className="admin-error" role="alert">
            {board.error}
          </p>
        )}
        {board.loading && !board.data && <p className="admin-meta">불러오는 중...</p>}
        {board.data && (
          <div className="admin-list">
            {board.data.resorts.map((resort) => {
              const updated = formatUpdatedAt(resort.lastUpdatedAt);
              return (
                <Link className="admin-row admin-op-resort" key={resort.resortCode} href={`/admin/resort-operations/${resort.resortCode}`}>
                  <span>
                    <p>{resort.resortName}</p>
                    <small className="admin-meta">{resort.regionName}</small>
                  </span>
                  <span className="admin-meta">
                    슬로프 {resort.openSlopeCount}/{resort.totalSlopeCount}, 리프트 {resort.openLiftCount}/{resort.totalLiftCount}
                  </span>
                  <span className={resort.stale ? "admin-op-stale" : "admin-meta"}>
                    {resort.stale ? (updated ? `오늘 수정 없음 (${updated})` : "입력 전") : updated}
                  </span>
                </Link>
              );
            })}
          </div>
        )}
      </section>
    </>
  );
}
