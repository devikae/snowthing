"use client";

import { useCallback, useEffect, useMemo, useState } from "react";
import { createPortal } from "react-dom";
import Link from "next/link";
import { PageHeading } from "../components/PageHeading";
import { API_ENDPOINTS } from "../lib/api";
import { csrfFetch } from "../lib/csrfFetch";
import { confirm } from "../lib/feedback";
import { readErrorMessage } from "../lib/http";
import { fetchViewer, type Viewer } from "../lib/viewer";
import { ResortPrompt, type ResortQuestion } from "./ResortPrompt";
import { ShareSection } from "./ShareSection";
import { Sticker } from "./Sticker";
import {
  CATEGORIES,
  SPORTS,
  bookLabel,
  inBook,
  daysToNextLevel,
  datesBetween,
  inSeason,
  koreanDate,
  progressMap,
  type MyPractice,
  type PracticeBook,
  type PracticeCategory,
  type PracticeSkill,
  type PracticeSport,
} from "./types";

interface SeasonLogLite {
  visits: { visitDate: string; resortId: number }[];
  summary: { topResort: { resortId: number } | null };
}

const NO_SKILLS = "기술 목록을 불러오지 못했어요. 잠시 후 새로고침해 주세요.";

// 비로그인도 스티커북과 팁을 본다. 도장을 누르면 로그인으로 보내고, 돌아오면 ?skill= 로 그 기술 카드를 다시 연다.
export function PracticeApp({ skills }: { skills: PracticeSkill[] }) {
  const [viewer, setViewer] = useState<Viewer | null | undefined>(undefined);
  const [sport, setSport] = useState<PracticeSport>("BOARD");
  const [tab, setTab] = useState<PracticeCategory>("RIDING");
  const [openCode, setOpenCode] = useState<string | null>(null);
  const [mine, setMine] = useState<MyPractice | null>(null);
  const [loadError, setLoadError] = useState("");
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState("");
  const [leveledUp, setLeveledUp] = useState<string | null>(null);
  const [question, setQuestion] = useState<ResortQuestion | null>(null);

  const byCode = useMemo(() => new Map(skills.map((skill) => [skill.code, skill])), [skills]);
  const progress = useMemo(() => progressMap(mine?.progress ?? []), [mine]);

  // 로그인에서 돌아온 경우 그 기술의 종목, 갈래와 카드를 연다. ?sport=SKI&tab=PARK 로 스티커북 한 권을 바로 열 수도 있다.
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const code = params.get("skill");
    const skill = code ? byCode.get(code) : undefined;
    // 주소에서 처음 한 번만 읽는다. 서버가 그린 화면은 기본 갈래로 시작하므로 효과 안에서 바꾼다.
    // eslint-disable-next-line react-hooks/set-state-in-effect
    if (skill) { setSport(skill.sport); setTab(skill.category); setOpenCode(skill.code); return; }
    const sportParam = SPORTS.find((item) => item.value === params.get("sport"));
    const tabParam = CATEGORIES.find((item) => item.value === params.get("tab"));
    if (sportParam) setSport(sportParam.value);
    if (tabParam) setTab(tabParam.value);
  }, [byCode]);

  useEffect(() => {
    void fetchViewer().then(setViewer);
  }, []);

  const load = useCallback(async () => {
    const response = await fetch(API_ENDPOINTS.practice.me, { credentials: "include", cache: "no-store" });
    if (!response.ok) throw new Error(await readErrorMessage(response, "내 스티커북을 불러오지 못했어요."));
    return (await response.json()) as MyPractice;
  }, []);

  useEffect(() => {
    if (!viewer) return;
    let cancelled = false;
    load()
      .then((data) => { if (!cancelled) { setMine(data); setLoadError(""); } })
      .catch((error: unknown) => { if (!cancelled) setLoadError(error instanceof Error && !(error instanceof TypeError) ? error.message : "내 스티커북을 불러오지 못했어요."); });
    return () => { cancelled = true; };
  }, [viewer, load]);

  const book: PracticeBook = { sport, category: tab };
  const tabSkills = skills.filter((skill) => inBook(skill, book));
  const bookSize = (category: PracticeCategory) => skills.filter((skill) => inBook(skill, { sport, category })).length;
  const openSkill = openCode ? byCode.get(openCode) ?? null : null;
  const totalDays = (mine?.progress ?? []).reduce((sum, item) => sum + item.days, 0);
  const filledCount = (category: PracticeCategory) => skills.filter((skill) => inBook(skill, { sport, category }) && (progress.get(skill.code)?.level ?? 0) > 0).length;

  // 도장이 찍힌 날 시즌 방문 기록이 없으면 리조트를 한 번 묻는다. 방문 기록 저장이 실패해도 도장은 남는다.
  const askResortIfNeeded = async (date: string) => {
    if (!inSeason(date)) return;
    try {
      const response = await fetch(API_ENDPOINTS.seasonLogs.me(), { credentials: "include", cache: "no-store" });
      if (!response.ok) return;
      const log = (await response.json()) as SeasonLogLite;
      if (log.visits.some((visit) => visit.visitDate === date)) return;
      const latest = [...log.visits].sort((a, b) => b.visitDate.localeCompare(a.visitDate))[0];
      setQuestion({ date, resortId: latest?.resortId ?? log.summary.topResort?.resortId ?? null });
    } catch {
      // 묻지 못해도 도장에는 영향이 없다.
    }
  };

  const stamp = async (skill: PracticeSkill, date: string) => {
    setBusy(true);
    setNotice("");
    const before = progress.get(skill.code)?.level ?? 0;
    try {
      const response = await csrfFetch(API_ENDPOINTS.practice.stamps, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ skillCode: skill.code, date }),
      });
      if (!response.ok) {
        setNotice(await readErrorMessage(response, "도장을 찍지 못했어요."));
        return;
      }
      const next = (await response.json()) as MyPractice;
      setMine(next);
      const after = next.progress.find((item) => item.code === skill.code)?.level ?? 0;
      if (after > before) {
        setLeveledUp(skill.code);
        window.setTimeout(() => setLeveledUp(null), 1600);
        setNotice(after === 1 ? `${skill.name} 스티커를 붙였어요.` : `${skill.name} 스티커가 ${after}단계가 됐어요.`);
      } else {
        setNotice(`${koreanDate(date)} 도장을 찍었어요.`);
      }
      await askResortIfNeeded(date);
    } catch {
      setNotice("도장을 찍지 못했어요. 잠시 후 다시 시도해 주세요.");
    } finally {
      setBusy(false);
    }
  };

  const cancel = async (skill: PracticeSkill, date: string) => {
    if (!(await confirm({ title: `${koreanDate(date)} ${skill.name} 도장을 취소할까요?`, confirmLabel: "취소하기", danger: true }))) return;
    setBusy(true);
    setNotice("");
    try {
      const response = await csrfFetch(API_ENDPOINTS.practice.stamp(skill.code, date), { method: "DELETE" });
      if (!response.ok) {
        setNotice(await readErrorMessage(response, "도장을 취소하지 못했어요."));
        return;
      }
      setMine((await response.json()) as MyPractice);
      setNotice(`${koreanDate(date)} 도장을 취소했어요.`);
    } catch {
      setNotice("도장을 취소하지 못했어요. 잠시 후 다시 시도해 주세요.");
    } finally {
      setBusy(false);
    }
  };

  return <>
    <PageHeading title="연습 스티커북" description="보드와 스키 기술을 연습한 날마다 도장을 찍어요. 1, 3, 7, 15, 30일에 스티커가 한 칸씩 칠해져요." />

    {skills.length === 0 && <p className="tool-error" role="alert">{NO_SKILLS}</p>}
    {loadError && <p className="tool-error" role="alert">{loadError}</p>}

    <div className="practice-sports" role="group" aria-label="종목">
      {SPORTS.map((item) => <button key={item.value} type="button" aria-pressed={sport === item.value} className={sport === item.value ? "active" : ""} onClick={() => setSport(item.value)}>{item.label}</button>)}
    </div>

    <div className="practice-tabs" role="tablist" aria-label="갈래">
      {CATEGORIES.filter((category) => bookSize(category.value) > 0).map((category) => <button key={category.value} type="button" role="tab" aria-selected={tab === category.value} className={tab === category.value ? "active" : ""} onClick={() => setTab(category.value)}>
        {category.label}
        {mine && <small>{filledCount(category.value)}/{bookSize(category.value)}</small>}
      </button>)}
    </div>

    {skills.length > 0 && tabSkills.length === 0 && <p className="practice-hint">이 스티커북은 준비 중이에요.</p>}
    <ul className="practice-grid" role="tabpanel" aria-label={`${bookLabel(book)} 스티커북`}>
      {tabSkills.map((skill) => {
        const item = progress.get(skill.code);
        return <li key={skill.code}>
          <button type="button" className="practice-cell" onClick={() => setOpenCode(skill.code)} aria-label={`${skill.name}${item ? `, ${item.days}일 연습, ${item.level}단계` : ""}`}>
            <Sticker skill={skill} level={item?.level ?? 0} leveledUp={leveledUp === skill.code} />
            <strong>{skill.name}</strong>
            <small>{item ? `${item.days}일` : " "}</small>
          </button>
        </li>;
      })}
    </ul>

    {viewer === null && <section className="practice-login">
      <p>로그인하면 연습한 날을 도장으로 남기고 스티커북을 자랑할 수 있어요.</p>
      <div><Link href={`/login?returnUrl=${encodeURIComponent("/practice")}`} className="snow-btn-primary">로그인</Link><Link href="/signup" className="snow-btn-secondary">회원가입</Link></div>
    </section>}

    {viewer && mine && <ShareSection
      skills={skills}
      mine={mine}
      viewer={viewer}
      totalDays={totalDays}
      book={book}
      busy={busy}
      setBusy={setBusy}
      onChange={setMine}
    />}

    {openSkill && <SkillSheet
      skill={openSkill}
      mine={mine}
      loggedIn={viewer ? true : viewer === null ? false : null}
      busy={busy}
      notice={notice}
      onStamp={(date) => void stamp(openSkill, date)}
      onCancel={(date) => void cancel(openSkill, date)}
      onClose={() => { setOpenCode(null); setNotice(""); }}
    />}

    {question && <ResortPrompt question={question} onDone={(message) => { setQuestion(null); if (message) setNotice(message); }} />}
  </>;
}

function SkillSheet({ skill, mine, loggedIn, busy, notice, onStamp, onCancel, onClose }: {
  skill: PracticeSkill;
  mine: MyPractice | null;
  loggedIn: boolean | null;
  busy: boolean;
  notice: string;
  onStamp: (date: string) => void;
  onCancel: (date: string) => void;
  onClose: () => void;
}) {
  const item = mine?.progress.find((progress) => progress.code === skill.code);
  const days = item?.days ?? 0;
  const level = item?.level ?? 0;
  const remaining = daysToNextLevel(days);
  const stamped = new Set((mine?.recentStamps ?? []).filter((stamp) => stamp.skillCode === skill.code).map((stamp) => stamp.date));
  const dates = mine ? datesBetween(mine.recordableFrom, mine.today) : [];
  const returnUrl = `/practice?skill=${encodeURIComponent(skill.code)}`;

  return createPortal(<dialog
    ref={(element) => { if (element && !element.open) element.showModal(); }}
    onClose={onClose}
    onClick={(event) => { if (event.target === event.currentTarget) event.currentTarget.close(); }}
    aria-labelledby="practice-sheet-title"
    className="practice-sheet"
  >
    <div className="practice-sheet-body">
      <div className="practice-sheet-head">
        <Sticker skill={skill} level={level} />
        <div>
          <h2 id="practice-sheet-title">{skill.name}</h2>
          <p>{days > 0 ? `${days}일 연습, ${level}단계` : "아직 연습한 날이 없어요"}{remaining != null && days > 0 ? `. 다음 단계까지 ${remaining}일` : ""}</p>
        </div>
      </div>
      <ol className="practice-tips">
        {skill.tips.map((tip) => <li key={tip}>{tip}</li>)}
      </ol>

      {loggedIn === false && <Link className="tool-primary practice-login-cta" href={`/login?returnUrl=${encodeURIComponent(returnUrl)}`}>오늘 연습했어요 (로그인)</Link>}
      {loggedIn && mine && <div className="practice-dates" role="group" aria-label="연습한 날 고르기">
        {dates.map((date) => {
          const done = stamped.has(date);
          const label = date === mine.today ? "오늘" : koreanDate(date);
          return <button key={date} type="button" disabled={busy} className={done ? "done" : ""} aria-pressed={done} onClick={() => (done ? onCancel(date) : onStamp(date))}>
            <span>{label}</span><small>{done ? "도장 완료" : "도장 찍기"}</small>
          </button>;
        })}
      </div>}
      {loggedIn && mine && <p className="practice-hint">오늘부터 3일 전까지 찍고 취소할 수 있어요. 같은 날은 한 번만 세요.</p>}
      {notice && <p role="status" className="practice-notice">{notice}</p>}
      <button type="button" className="practice-sheet-close" onClick={(event) => event.currentTarget.closest("dialog")?.close()}>닫기</button>
    </div>
  </dialog>, document.body);
}
