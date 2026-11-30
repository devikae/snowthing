"use client";

import { useState } from "react";
import Link from "next/link";
import KakaoShareButton from "../components/KakaoShareButton";
import { InAppSaveSheet } from "../character-test/InAppSaveSheet";
import { SAVED_NOTICE, blobToDataUrl, shareLink, shareOrSaveImage } from "../character-test/shareFile";
import { API_ENDPOINTS } from "../lib/api";
import { csrfFetch } from "../lib/csrfFetch";
import { confirm } from "../lib/feedback";
import { readErrorMessage } from "../lib/http";
import type { Viewer } from "../lib/viewer";
import { renderPracticeCard } from "./cardImage";
import { CATEGORIES, progressMap, sharePath, type MyPractice, type PracticeCategory, type PracticeSkill } from "./types";

// 대표 칭호, 공유 링크, 공유 카드. 공유는 기본 꺼짐이고 켜야 링크와 닉네임 메뉴 요약이 보인다.
export function ShareSection({ skills, mine, viewer, totalDays, tab, busy, setBusy, onChange }: {
  skills: PracticeSkill[];
  mine: MyPractice;
  viewer: Viewer;
  totalDays: number;
  tab: PracticeCategory;
  busy: boolean;
  setBusy: (busy: boolean) => void;
  onChange: (next: MyPractice) => void;
}) {
  const [notice, setNotice] = useState("");
  const [sheetImage, setSheetImage] = useState("");
  const byCode = new Map(skills.map((skill) => [skill.code, skill]));
  const practiced = mine.progress.filter((item) => byCode.has(item.code));
  const titleName = mine.titleSkillCode ? byCode.get(mine.titleSkillCode)?.name ?? null : null;
  const tabLabel = CATEGORIES.find((category) => category.value === tab)?.label ?? "";

  const run = async (action: () => Promise<void>, failure: string) => {
    setBusy(true);
    setNotice("");
    try {
      await action();
    } catch (error) {
      setNotice(error instanceof Error && !(error instanceof TypeError) ? error.message : failure);
    } finally {
      setBusy(false);
    }
  };

  const chooseTitle = (skillCode: string) => run(async () => {
    const response = await csrfFetch(API_ENDPOINTS.practice.title, {
      method: "PUT",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ skillCode: skillCode || null }),
    });
    if (!response.ok) throw new Error(await readErrorMessage(response, "칭호를 바꾸지 못했어요."));
    onChange((await response.json()) as MyPractice);
    setNotice(skillCode ? "대표 칭호를 바꿨어요. 내 글 닉네임 앞에 붙어요." : "대표 칭호를 뗐어요.");
  }, "칭호를 바꾸지 못했어요.");

  const reload = async () => {
    const response = await fetch(API_ENDPOINTS.practice.me, { credentials: "include", cache: "no-store" });
    if (response.ok) onChange((await response.json()) as MyPractice);
  };

  const setShare = async (enabled: boolean) => {
    if (!enabled && !(await confirm({ title: "공유를 끌까요?", description: "지금 링크는 다시 열리지 않고, 닉네임 메뉴의 스티커북 요약도 사라져요.", confirmLabel: "끄기", danger: true }))) return;
    await run(async () => {
      const response = await csrfFetch(API_ENDPOINTS.practice.share, { method: enabled ? "PUT" : "DELETE" });
      if (!response.ok) throw new Error(await readErrorMessage(response, "공유 설정을 바꾸지 못했어요."));
      await reload();
      setNotice(enabled ? "공유 링크를 만들었어요." : "공유를 껐어요.");
    }, "공유 설정을 바꾸지 못했어요.");
  };

  const copyLink = async () => {
    if (!mine.shareToken) return;
    const url = new URL(sharePath(mine.shareToken), window.location.origin).toString();
    const outcome = await shareLink(url, "연습 스티커북", `${viewer.nickname} 님의 연습 스티커북`);
    if (outcome === "copied") setNotice("링크를 복사했어요.");
    if (outcome === "failed") setNotice("아래 링크를 선택해서 복사해 주세요.");
  };

  const shareCard = () => run(async () => {
    const blob = await renderPracticeCard({
      category: tab,
      skills,
      progress: progressMap(mine.progress),
      nickname: viewer.nickname,
      profileImageUrl: viewer.profileImageUrl,
      totalDays,
      titleName,
      titleCount: practiced.length,
    });
    const url = mine.shareToken ? new URL(sharePath(mine.shareToken), window.location.origin).toString() : new URL("/practice", window.location.origin).toString();
    const outcome = await shareOrSaveImage(blob, `snowthing-practice-${tab.toLowerCase()}.png`, "연습 스티커북", { text: "나도 연습 스티커북 채우는 중", url });
    if (outcome === "inapp") {
      setSheetImage(await blobToDataUrl(blob));
      return;
    }
    setNotice(outcome === "shared" ? "공유 창을 열었어요." : outcome === "saved" ? SAVED_NOTICE : "공유를 취소했어요.");
  }, "카드를 만들지 못했어요. 다시 시도해 주세요.");

  return <section className="practice-mine" aria-labelledby="practice-mine-title">
    {sheetImage && <InAppSaveSheet imageUrl={sheetImage} alt={`${viewer.nickname} 님의 ${tabLabel} 스티커북 카드`} externalUrl={new URL("/practice", window.location.origin).toString()} onClose={() => setSheetImage("")} />}
    <h2 id="practice-mine-title">내 스티커북</h2>
    <div className="tool-key-result"><span>연습한 날 합계</span><strong>{totalDays}일</strong></div>

    <label className="practice-title-select">대표 칭호
      <select value={mine.titleSkillCode ?? ""} disabled={busy || practiced.length === 0} onChange={(event) => void chooseTitle(event.target.value)}>
        <option value="">{practiced.length === 0 ? "도장을 찍으면 고를 수 있어요" : "칭호 안 붙이기"}</option>
        {practiced.map((item) => <option key={item.code} value={item.code}>{byCode.get(item.code)?.name} ({item.days}일)</option>)}
      </select>
    </label>
    <p className="practice-hint">고른 칭호는 내 글 닉네임 앞에 붙어요. 익명 글에는 붙지 않아요.</p>

    <div className="practice-share">
      <h3>자랑하기</h3>
      <button type="button" className="tool-primary" disabled={busy} onClick={() => void shareCard()}>{tabLabel} 스티커북 카드 만들기</button>
      {mine.shareToken ? <>
        <p>링크를 받은 사람은 닉네임, 기술별 단계와 연습한 날 수, 칭호를 볼 수 있어요. 날짜는 보이지 않아요.</p>
        <input readOnly aria-label="공유 링크" value={new URL(sharePath(mine.shareToken), window.location.origin).toString()} onFocus={(event) => event.target.select()} />
        <div className="practice-share-actions">
          <button type="button" disabled={busy} onClick={() => void copyLink()}>링크 공유</button>
          <KakaoShareButton
            title={`${viewer.nickname} 님의 연습 스티커북`}
            description="나도 연습 시작하기"
            url={sharePath(mine.shareToken)}
            imageUrl={`${sharePath(mine.shareToken)}/opengraph-image`}
            imageWidth={1200}
            imageHeight={630}
            buttonTitle="스티커북 보기"
            onFallback={copyLink}
          />
          <Link href={sharePath(mine.shareToken)}>공유 화면 보기</Link>
          <button type="button" disabled={busy} onClick={() => void setShare(false)}>공유 끄기</button>
        </div>
      </> : <>
        <p>공유는 꺼져 있어요. 켜면 링크와 닉네임 메뉴에 스티커북이 보여요. 날짜는 공개하지 않아요.</p>
        <button type="button" disabled={busy} onClick={() => void setShare(true)}>공유 링크 만들기</button>
      </>}
    </div>
    {notice && <p role="status" className="practice-notice">{notice}</p>}
  </section>;
}
