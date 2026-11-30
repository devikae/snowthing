"use client";

import { useEffect, useState } from "react";
import { createPortal } from "react-dom";
import { API_ENDPOINTS } from "../lib/api";
import { csrfFetch } from "../lib/csrfFetch";
import { readErrorMessage } from "../lib/http";
import { koreanDate } from "./types";

export interface ResortQuestion {
  date: string;
  resortId: number | null;
}

interface ResortMaster {
  id: number;
  name: string;
}

// 도장과 시즌 방문 기록은 따로 저장한다. 여기서는 기존 방문 기록 API를 부르기만 한다.
// 최근 간 리조트를 미리 고르고, 건너뛰어도 도장은 그대로다.
export function ResortPrompt({ question, onDone }: { question: ResortQuestion; onDone: (message?: string) => void }) {
  const [resorts, setResorts] = useState<ResortMaster[]>([]);
  const [resortId, setResortId] = useState(question.resortId ? String(question.resortId) : "");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    void fetch(API_ENDPOINTS.master.resorts, { credentials: "include" })
      .then((response) => (response.ok ? response.json() : Promise.reject()))
      .then((data: ResortMaster[]) => setResorts(Array.isArray(data) ? data : []))
      .catch(() => setResorts([]));
  }, []);

  const save = async () => {
    if (!resortId) {
      setError("리조트를 골라 주세요.");
      return;
    }
    setBusy(true);
    setError("");
    try {
      const response = await csrfFetch(API_ENDPOINTS.seasonLogs.visits, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ visitDate: question.date, resortId: Number(resortId) }),
      });
      // 그 사이 다른 화면에서 같은 날을 먼저 기록했으면(409) 이미 남은 것이니 조용히 닫는다.
      if (!response.ok && response.status !== 409) {
        setError(await readErrorMessage(response, "시즌 기록에 남기지 못했어요."));
        return;
      }
      onDone(`${koreanDate(question.date)} 시즌 기록에도 남겼어요.`);
    } catch {
      setError("시즌 기록에 남기지 못했어요. 잠시 후 다시 시도해 주세요.");
    } finally {
      setBusy(false);
    }
  };

  return createPortal(<dialog
    ref={(element) => { if (element && !element.open) element.showModal(); }}
    onClose={() => onDone()}
    aria-labelledby="practice-resort-title"
    className="practice-sheet practice-resort"
  >
    <div className="practice-sheet-body">
      <h2 id="practice-resort-title">{koreanDate(question.date)} 어디서 탔어요?</h2>
      <p className="practice-hint">시즌 기록에도 남겨 둘게요. 실내 연습이었으면 건너뛰어 주세요.</p>
      <label>리조트
        <select value={resortId} onChange={(event) => setResortId(event.target.value)} disabled={busy}>
          <option value="">리조트 선택</option>
          {resorts.map((resort) => <option key={resort.id} value={resort.id}>{resort.name}</option>)}
        </select>
      </label>
      {error && <p className="tool-error" role="alert">{error}</p>}
      <div className="practice-resort-actions">
        <button type="button" className="tool-primary" disabled={busy} onClick={() => void save()}>시즌 기록에 남기기</button>
        <button type="button" disabled={busy} onClick={(event) => event.currentTarget.closest("dialog")?.close()}>건너뛰기</button>
      </div>
    </div>
  </dialog>, document.body);
}
