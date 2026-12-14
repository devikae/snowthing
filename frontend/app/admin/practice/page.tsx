"use client";

import { FormEvent, useState } from "react";
import { PageHeading } from "../../components/PageHeading";
import { API_ENDPOINTS } from "../../lib/api";
import { csrfFetch } from "../../lib/csrfFetch";
import { confirm } from "../../lib/feedback";
import { CATEGORIES, SPORTS, bookLabel, type PracticeCategory, type PracticeSport } from "../../practice/types";
import { ask } from "../adminConfirm";
import { readErrorMessage } from "../adminTypes";
import { useAdminFetch } from "../useAdminFetch";

/**
 * 연습 스티커북 기술 관리 (IKA-124). 설계: docs/conception/040_practice_stickerbook/01_design.md
 * 게시판 관리(037)와 같은 모양이다. 바꾼 내용은 사이트에 1분 안에 보인다(프론트 60초 캐시).
 * 닫기와 삭제는 사이트 목록에서 빼고 새 도장을 막는다. 기존 도장은 남는다. 스티커 그림은 배너처럼 주소를 넣는다.
 */

interface AdminSkill {
  code: string;
  sport: PracticeSport;
  category: PracticeCategory;
  name: string;
  tip1: string;
  tip2: string | null;
  tip3: string | null;
  stickerImageUrl: string | null;
  sortOrder: number;
  status: "OPEN" | "HIDDEN";
  deletedAt: string | null;
}

interface SkillForm {
  code: string;
  sport: PracticeSport;
  category: PracticeCategory;
  name: string;
  tip1: string;
  tip2: string;
  tip3: string;
  stickerImageUrl: string;
}

const EMPTY_FORM: SkillForm = { code: "", sport: "BOARD", category: "RIDING", name: "", tip1: "", tip2: "", tip3: "", stickerImageUrl: "" };
const CHANGED_NOTICE = "반영했습니다. 사이트에는 1분 안에 보입니다.";

function toForm(skill: AdminSkill): SkillForm {
  return {
    code: skill.code,
    sport: skill.sport,
    category: skill.category,
    name: skill.name,
    tip1: skill.tip1,
    tip2: skill.tip2 ?? "",
    tip3: skill.tip3 ?? "",
    stickerImageUrl: skill.stickerImageUrl ?? "",
  };
}

function SkillFields({ form, onChange }: { form: SkillForm; onChange: (next: SkillForm) => void }) {
  return (
    <>
      <label>
        종목
        <select value={form.sport} onChange={(event) => onChange({ ...form, sport: event.target.value as PracticeSport })}>
          {SPORTS.map((sport) => <option key={sport.value} value={sport.value}>{sport.label}</option>)}
        </select>
      </label>
      <label>
        갈래
        <select value={form.category} onChange={(event) => onChange({ ...form, category: event.target.value as PracticeCategory })}>
          {CATEGORIES.map((category) => <option key={category.value} value={category.value}>{category.label}</option>)}
        </select>
      </label>
      <label>
        이름 <small className="admin-meta">칭호로도 쓰임</small>
        <input value={form.name} maxLength={40} required placeholder="예: 알리" onChange={(event) => onChange({ ...form, name: event.target.value })} />
      </label>
      {(["tip1", "tip2", "tip3"] as const).map((key, index) => (
        <label key={key} className="admin-board-wide">
          팁 {index + 1}{index > 0 && <small className="admin-meta"> 선택</small>}
          <input value={form[key]} maxLength={200} required={index === 0} onChange={(event) => onChange({ ...form, [key]: event.target.value })} />
        </label>
      ))}
      <label className="admin-board-wide">
        스티커 그림 주소 <small className="admin-meta">비우면 기술 이름이 들어간 임시 배지</small>
        <input value={form.stickerImageUrl} maxLength={500} placeholder="https://... 또는 /images/..." onChange={(event) => onChange({ ...form, stickerImageUrl: event.target.value })} />
      </label>
    </>
  );
}

export default function AdminPracticePage() {
  const loaded = useAdminFetch<AdminSkill[]>(API_ENDPOINTS.admin.practiceSkills, "기술을 불러오지 못했습니다.");
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [editing, setEditing] = useState<SkillForm | null>(null);
  const [draft, setDraft] = useState<SkillForm>(EMPTY_FORM);

  const skills = loaded.data ?? [];
  const deleted = skills.filter((skill) => skill.deletedAt);

  async function run(url: string, init: RequestInit, failure: string, after?: () => void) {
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      const response = await csrfFetch(url, { credentials: "include", ...init });
      if (!response.ok) throw new Error(await readErrorMessage(response, failure));
      after?.();
      setNotice(CHANGED_NOTICE);
      loaded.reload();
    } catch (cause) {
      setError(cause instanceof Error ? cause.message : failure);
    } finally {
      setBusy(false);
    }
  }

  const body = (form: SkillForm, method: string) => ({
    method,
    headers: { "Content-Type": "application/json" },
    body: JSON.stringify({
      ...form,
      tip2: form.tip2.trim() || null,
      tip3: form.tip3.trim() || null,
      stickerImageUrl: form.stickerImageUrl.trim() || null,
    }),
  });

  function create(event: FormEvent) {
    event.preventDefault();
    void run(API_ENDPOINTS.admin.practiceSkills, body({ ...draft, code: draft.code.trim().toUpperCase() }, "POST"), "기술을 추가하지 못했습니다.", () => setDraft({ ...EMPTY_FORM, sport: draft.sport, category: draft.category }));
  }

  function saveEdit(event: FormEvent) {
    event.preventDefault();
    if (!editing) return;
    void run(API_ENDPOINTS.admin.practiceSkill(editing.code), body(editing, "PATCH"), "기술을 수정하지 못했습니다.", () => setEditing(null));
  }

  async function toggleStatus(skill: AdminSkill) {
    const next = skill.status === "OPEN" ? "HIDDEN" : "OPEN";
    if (next === "HIDDEN" && !(await confirm(ask(`${skill.name}을(를) 닫을까요? 스티커북과 칭호에서 빠지고 새 도장을 받지 않습니다. 기존 도장은 남습니다.`, "닫기", true)))) return;
    void run(API_ENDPOINTS.admin.practiceSkillStatus(skill.code, next), { method: "PATCH" }, "상태를 바꾸지 못했습니다.");
  }

  async function remove(skill: AdminSkill) {
    if (!(await confirm(ask(`${skill.name}을(를) 삭제할까요? 아래 "삭제한 기술"에서 복구할 수 있습니다. 기존 도장은 남습니다.`, "삭제", true)))) return;
    void run(API_ENDPOINTS.admin.practiceSkill(skill.code), { method: "DELETE" }, "기술을 삭제하지 못했습니다.");
  }

  return (
    <>
      <PageHeading title="연습 스티커북" description="종목과 갈래별 기술 순서가 스티커북 칸 순서입니다. 바꾼 내용은 1분 안에 사이트에 반영됩니다." />

      {loaded.error && <p className="admin-error" role="alert">{loaded.error}</p>}
      {error && <p className="admin-error" role="alert">{error}</p>}
      {notice && <p className="admin-meta" role="status">{notice}</p>}
      {loaded.loading && !loaded.data && <p className="admin-meta">불러오는 중...</p>}

      {loaded.data && SPORTS.flatMap((sport) => CATEGORIES.map((category) => ({ sport: sport.value, category: category.value }))).map((book) => {
        const active = skills.filter((skill) => skill.sport === book.sport && skill.category === book.category && !skill.deletedAt);
        const label = bookLabel(book);
        return (
          <section key={label} className="panel admin-section" aria-label={`${label} 기술`}>
            <h2>{label} ({active.length})</h2>
            <div className="admin-board-scroll">
              <table className="admin-board-table">
                <thead>
                  <tr>
                    <th scope="col">순서</th>
                    <th scope="col">이름</th>
                    <th scope="col">코드</th>
                    <th scope="col">팁</th>
                    <th scope="col">그림</th>
                    <th scope="col">상태</th>
                    <th scope="col"><span className="sr-only">작업</span></th>
                  </tr>
                </thead>
                <tbody>
                  {active.map((skill, index) =>
                    editing?.code === skill.code ? (
                      <tr key={skill.code} className="admin-board-editing">
                        <td colSpan={7}>
                          <form className="admin-board-form" onSubmit={saveEdit}>
                            <label>
                              코드
                              <input value={editing.code} disabled />
                            </label>
                            <SkillFields form={editing} onChange={setEditing} />
                            <div className="admin-board-actions admin-board-wide">
                              <button className="admin-button" type="button" onClick={() => setEditing(null)}>취소</button>
                              <button className="admin-button primary" type="submit" disabled={busy}>저장</button>
                            </div>
                          </form>
                        </td>
                      </tr>
                    ) : (
                      <tr key={skill.code} className={skill.status === "HIDDEN" ? "admin-board-closed" : ""}>
                        <td>
                          <span className="admin-board-order">
                            <button className="admin-button" type="button" aria-label={`${skill.name} 위로`} disabled={busy || index === 0} onClick={() => void run(API_ENDPOINTS.admin.practiceSkillMove(skill.code, "UP"), { method: "POST" }, "순서를 바꾸지 못했습니다.")}>↑</button>
                            <span>{index + 1}</span>
                            <button className="admin-button" type="button" aria-label={`${skill.name} 아래로`} disabled={busy || index === active.length - 1} onClick={() => void run(API_ENDPOINTS.admin.practiceSkillMove(skill.code, "DOWN"), { method: "POST" }, "순서를 바꾸지 못했습니다.")}>↓</button>
                          </span>
                        </td>
                        <td><strong>{skill.name}</strong></td>
                        <td><code>{skill.code}</code></td>
                        <td><small className="admin-meta">{[skill.tip1, skill.tip2, skill.tip3].filter(Boolean).length}줄</small></td>
                        <td>{skill.stickerImageUrl ? "있음" : "임시 배지"}</td>
                        <td><span className="admin-status" data-status={skill.status === "OPEN" ? "APPROVED" : "HIDDEN"}>{skill.status === "OPEN" ? "열림" : "닫힘"}</span></td>
                        <td>
                          <span className="admin-board-actions">
                            <button className="admin-button" type="button" disabled={busy} onClick={() => setEditing(toForm(skill))}>수정</button>
                            <button className="admin-button" type="button" disabled={busy} onClick={() => toggleStatus(skill)}>{skill.status === "OPEN" ? "닫기" : "열기"}</button>
                            <button className="admin-button danger" type="button" disabled={busy} onClick={() => remove(skill)}>삭제</button>
                          </span>
                        </td>
                      </tr>
                    ),
                  )}
                </tbody>
              </table>
            </div>
          </section>
        );
      })}

      <section className="panel admin-section" aria-label="기술 추가">
        <h2>기술 추가</h2>
        <form className="admin-board-form" onSubmit={create}>
          <label>
            코드 <small className="admin-meta">영문 대문자, 숫자, 밑줄. 만든 뒤 못 바꿈</small>
            <input value={draft.code} maxLength={60} required pattern="[A-Za-z][A-Za-z0-9_]{1,59}" placeholder="예: FRONTSIDE_360" onChange={(event) => setDraft({ ...draft, code: event.target.value.toUpperCase() })} />
          </label>
          <SkillFields form={draft} onChange={setDraft} />
          <div className="admin-board-actions admin-board-wide">
            <button className="admin-button primary" type="submit" disabled={busy}>추가</button>
          </div>
        </form>
      </section>

      <section className="panel admin-section" aria-label="삭제한 기술">
        <details>
          <summary>삭제한 기술 ({deleted.length})</summary>
          {deleted.length === 0 ? (
            <p className="admin-meta">삭제한 기술이 없습니다.</p>
          ) : (
            <div className="admin-list">
              {deleted.map((skill) => (
                <div className="admin-row admin-board-deleted" key={skill.code}>
                  <span>
                    <p>{skill.name}</p>
                    <small className="admin-meta">{skill.code}</small>
                  </span>
                  <small className="admin-meta">{skill.deletedAt?.slice(0, 10).replaceAll("-", ".")} 삭제</small>
                  <button className="admin-button" type="button" disabled={busy} onClick={() => void run(API_ENDPOINTS.admin.practiceSkillRestore(skill.code), { method: "POST" }, "복구하지 못했습니다.")}>
                    복구
                  </button>
                </div>
              ))}
            </div>
          )}
          <p className="admin-meta">복구한 기술은 닫힌 상태로 돌아옵니다. 확인한 뒤 열어 주세요.</p>
        </details>
      </section>
    </>
  );
}
