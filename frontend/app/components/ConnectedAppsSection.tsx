"use client";

import { useCallback, useEffect, useState } from "react";
import styles from "./messages.module.css";
import { API_ENDPOINTS } from "../lib/api";
import { apiFetch, csrfFetch } from "../lib/csrfFetch";
import { errorText } from "../lib/errorText";
import { readErrorMessage } from "../lib/http";
import { confirm } from "../lib/feedback";
import { formatMessageDate } from "../lib/messageApi";

interface ConnectedApp { clientId: string; name: string; connectedAt: string; }

/** 설정 화면의 연결된 앱 목록. 눈팅 계정으로 로그인한 다른 앱(파우더스)을 보여 주고 연결을 끊는다. */
export function ConnectedAppsSection() {
  const [apps, setApps] = useState<ConnectedApp[] | null>(null);
  const [error, setError] = useState("");
  const [busyId, setBusyId] = useState<string | null>(null);

  const load = useCallback(async () => {
    try {
      const response = await apiFetch(API_ENDPOINTS.auth.partnerConnections, { credentials: "include", cache: "no-store" });
      if (!response.ok) throw new Error(await readErrorMessage(response, "연결된 앱을 불러오지 못했습니다."));
      setApps(await response.json());
      setError("");
    } catch (loadError) {
      setError(errorText(loadError, "연결된 앱을 불러오지 못했습니다."));
    }
  }, []);

  useEffect(() => {
    const timer = window.setTimeout(() => void load(), 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  const disconnect = async (app: ConnectedApp) => {
    if (busyId) return;
    if (!(await confirm({ title: `${app.name} 연결을 끊을까요?`, description: `${app.name}에 남은 기록은 지워지지 않고, 눈팅 계정과의 연결만 끊깁니다.`, confirmLabel: "연결 끊기" }))) return;
    setBusyId(app.clientId);
    setError("");
    try {
      const response = await csrfFetch(API_ENDPOINTS.auth.partnerConnection(app.clientId), { method: "DELETE" });
      if (!response.ok && response.status !== 404) throw new Error(await readErrorMessage(response, "연결을 끊지 못했습니다."));
      setApps((current) => current?.filter((item) => item.clientId !== app.clientId) ?? null);
    } catch (disconnectError) {
      setError(errorText(disconnectError, "연결을 끊지 못했습니다."));
    } finally {
      setBusyId(null);
    }
  };

  return (
    <section className="profile-section">
      <div>
        <h2>연결된 앱</h2>
        <p>눈팅 계정으로 로그인한 앱입니다. 앱은 닉네임과 앱 전용 회원 식별자만 받습니다.</p>
      </div>
      <div>
        {error && <p className={styles.error} role="alert">{error}</p>}
        {apps === null ? (
          !error && <p className={styles.meta}>연결된 앱을 불러오는 중입니다.</p>
        ) : apps.length === 0 ? (
          <p className={styles.meta}>연결된 앱이 없습니다.</p>
        ) : (
          <ul className={styles.blockList}>
            {apps.map((app) => (
              <li key={app.clientId}>
                <span>
                  {app.name}
                  <small>{formatMessageDate(app.connectedAt)} 연결</small>
                </span>
                <button type="button" className={styles.button} disabled={busyId !== null} onClick={() => void disconnect(app)}>
                  {busyId === app.clientId ? "끊는 중" : "연결 끊기"}
                </button>
              </li>
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}
