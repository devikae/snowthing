import { formatUpdatedAt, isOpen, statusText, type FacilityOperation, type ResortOperation } from "../lib/resortOperation";
import styles from "./resorts.module.css";

/**
 * 리조트 화면의 오늘 운행 카드 (IKA-233). 관리자가 리조트 공식 안내를 보고 넣은 값이다.
 * 그날 수정이 없으면 예전 값임을 알리고, 한 번도 넣지 않았으면 목록 없이 안내만 둔다.
 */
export function OperationCard({ resortName, operation }: { resortName: string; operation: ResortOperation | null | undefined }) {
  const hasFacilities = !!operation && operation.totalSlopeCount + operation.totalLiftCount > 0;
  const entered = hasFacilities && operation.lastUpdatedAt !== null;
  return (
    <section className={`${styles.card} ${styles.wide}`} aria-labelledby="operation-title">
      <h2 id="operation-title">오늘 운행</h2>
      {operation === null ? (
        <p className={styles.empty}>운행 정보를 불러오지 못했습니다. 잠시 후 다시 확인해 주세요.</p>
      ) : !entered ? (
        <p className={styles.empty}>{resortName} 리프트와 슬로프 운행 정보가 아직 없습니다.</p>
      ) : (
        <>
          <dl className={styles.facts}>
            <div>
              <dt>운행 슬로프</dt>
              <dd>
                {operation.openSlopeCount}/{operation.totalSlopeCount}
              </dd>
            </div>
            <div>
              <dt>운행 리프트</dt>
              <dd>
                {operation.openLiftCount}/{operation.totalLiftCount}
              </dd>
            </div>
            <div>
              <dt>마지막 수정</dt>
              <dd>{formatUpdatedAt(operation.lastUpdatedAt)}</dd>
            </div>
          </dl>
          {operation.stale && (
            <p className={styles.staleNote} role="note">
              오늘 들어온 정보가 아닙니다. 지금 운행 여부는 리조트 공지를 확인해 주세요.
            </p>
          )}
          <div className={styles.opColumns}>
            <FacilityList title="슬로프" items={operation.slopes} />
            <FacilityList title="리프트" items={operation.lifts} />
          </div>
          <p className={styles.note}>눈팅 운영진이 리조트 공식 안내를 보고 넣은 정보입니다. 날씨와 현장 사정으로 바로 바뀔 수 있습니다.</p>
        </>
      )}
    </section>
  );
}

function FacilityList({ title, items }: { title: string; items: FacilityOperation[] }) {
  if (items.length === 0) return null;
  return (
    <div>
      <h3 className={styles.opTitle}>{title}</h3>
      <ul className={styles.opList}>
        {items.map((item) => (
          <li key={item.id}>
            <span className={styles.opName}>{item.name}</span>
            <span className={styles.opStatus} data-open={isOpen(item)} data-unknown={item.dayStatus === "UNKNOWN"}>
              {statusText(item)}
              {item.reason && <small>{item.reason}</small>}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
