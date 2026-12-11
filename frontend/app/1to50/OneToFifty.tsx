"use client";

import { useEffect, useRef, useState } from "react";
import { API_BASE_URL } from "../lib/api";
import { csrfFetch } from "../lib/csrfFetch";
import { readErrorMessage } from "../lib/http";
import { readLocal, writeLocal } from "../lib/safeStorage";

const RECORDS_URL = `${API_BASE_URL}/api/v1/public/one-to-fifty/records`;
const NAME_KEY = "otf-name";
const NAME_PATTERN = /^[a-zA-Z0-9가-힣ㄱ-ㅎㅏ-ㅣ]{2,10}$/;

interface Entry { name: string; timeMs: number }
interface Ranking { rank: number | null; records: Entry[] }
type Phase = "ready" | "playing" | "done";

function shuffled(from: number): number[] {
  const list = Array.from({ length: 25 }, (_, i) => from + i);
  for (let i = list.length - 1; i > 0; i--) {
    const j = Math.floor(Math.random() * (i + 1));
    [list[i], list[j]] = [list[j], list[i]];
  }
  return list;
}

// 이벤트 핸들러에서만 부른다. 렌더 중 호출로 오인되지 않게 컴포넌트 밖에 둔다.
function now() {
  return performance.now();
}

export function formatTime(ms: number) {
  return `${(ms / 1000).toFixed(3)}초`;
}

export function OneToFifty() {
  const [phase, setPhase] = useState<Phase>("ready");
  const [cells, setCells] = useState<(number | null)[]>(() => Array(25).fill(null));
  const [next, setNext] = useState(1);
  const [elapsed, setElapsed] = useState(0);
  const [wrong, setWrong] = useState<number | null>(null);
  const [ranking, setRanking] = useState<Ranking | null>(null);
  const [name, setName] = useState("");
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [error, setError] = useState("");
  const startRef = useRef(0);
  const secondRef = useRef<number[]>([]);
  const frameRef = useRef(0);

  useEffect(() => {
    // 순위를 못 불러와도 게임은 할 수 있다.
    fetch(RECORDS_URL, { cache: "no-store" })
      .then((response) => (response.ok ? response.json() : null))
      .then((data: Ranking | null) => data && setRanking(data))
      .catch(() => undefined);
  }, []);

  useEffect(() => () => cancelAnimationFrame(frameRef.current), []);

  const tick = () => {
    setElapsed(Math.round(now() - startRef.current));
    frameRef.current = requestAnimationFrame(tick);
  };

  const start = () => {
    cancelAnimationFrame(frameRef.current);
    setCells(shuffled(1));
    secondRef.current = shuffled(26);
    setNext(1);
    setElapsed(0);
    setSaved(false);
    setError("");
    setPhase("playing");
    startRef.current = now();
    frameRef.current = requestAnimationFrame(tick);
  };

  const press = (index: number) => {
    if (phase !== "playing" || cells[index] === null) return;
    if (cells[index] !== next) {
      setWrong(index);
      setTimeout(() => setWrong((w) => (w === index ? null : w)), 250);
      return;
    }
    const nextCells = [...cells];
    nextCells[index] = next <= 25 ? secondRef.current[index] : null;
    setCells(nextCells);
    if (next === 50) {
      cancelAnimationFrame(frameRef.current);
      setElapsed(Math.round(now() - startRef.current));
      setName((prev) => prev || readLocal(NAME_KEY) || "");
      setPhase("done");
      return;
    }
    setNext(next + 1);
  };

  const save = async (event: React.FormEvent) => {
    event.preventDefault();
    const trimmed = name.trim();
    if (!NAME_PATTERN.test(trimmed)) {
      setError("이름은 2자 이상 10자 이하의 한글, 영문, 숫자로 입력해 주세요.");
      return;
    }
    setSaving(true);
    setError("");
    try {
      const response = await csrfFetch(RECORDS_URL, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ name: trimmed, timeMs: elapsed }),
      });
      if (!response.ok) throw new Error(await readErrorMessage(response, "기록을 남기지 못했어요. 다시 시도해 주세요."));
      setRanking(await response.json());
      writeLocal(NAME_KEY, trimmed);
      setSaved(true);
    } catch (e) {
      setError(e instanceof Error ? e.message : "기록을 남기지 못했어요. 다시 시도해 주세요.");
    } finally {
      setSaving(false);
    }
  };

  return (
    <div className="otf-game">
      <div className="otf-status">
        <span>다음 <strong>{phase === "playing" ? next : "-"}</strong></span>
        <span className="otf-time">{formatTime(elapsed)}</span>
      </div>

      <div className="otf-board">
        {cells.map((value, index) => (
          <button
            key={index}
            type="button"
            className={`otf-cell${value === null ? " is-empty" : value > 25 ? " is-second" : ""}${wrong === index ? " is-wrong" : ""}`}
            onPointerDown={() => press(index)}
            disabled={value === null}
            aria-label={value === null ? "빈 칸" : String(value)}
          >
            {value}
          </button>
        ))}
        {phase !== "playing" && (
          <div className="otf-overlay">
            {phase === "done" && <p className="otf-result">{formatTime(elapsed)}</p>}
            <button type="button" className="otf-start" onClick={start}>{phase === "ready" ? "시작" : "다시 하기"}</button>
          </div>
        )}
      </div>

      {phase === "done" && !saved && (
        <form className="otf-save" onSubmit={save}>
          <input value={name} onChange={(e) => setName(e.target.value)} maxLength={10} placeholder="이름 (2~10자)" aria-label="이름" />
          <button type="submit" disabled={saving}>{saving ? "남기는 중" : "기록하기"}</button>
        </form>
      )}
      {error && <p className="otf-error" role="alert">{error}</p>}
      {saved && ranking?.rank && <p className="otf-rank">오늘 {ranking.rank}등이에요.</p>}

      <section className="otf-ranking">
        <h2>오늘 순위</h2>
        {ranking && ranking.records.length > 0 ? (
          <ol>
            {ranking.records.map((entry, index) => (
              <li key={index}><span className="otf-no">{index + 1}</span><span className="otf-name">{entry.name}</span><span className="otf-ms">{formatTime(entry.timeMs)}</span></li>
            ))}
          </ol>
        ) : (
          <p className="otf-empty">아직 오늘 기록이 없어요.</p>
        )}
      </section>
    </div>
  );
}
