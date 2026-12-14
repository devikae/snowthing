"use client";

import Link from "next/link";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { useRouter } from "next/navigation";
import { Footer, TopNav } from "../../components/SiteChrome";
import { API_ENDPOINTS } from "../../lib/api";
import { csrfFetch } from "../../lib/csrfFetch";
import { confirm } from "../../lib/feedback";
import {
  AVATAR_ITEMS, AVATAR_SLOTS, DEFAULT_OUTFIT, VISIBLE_SLOTS, OPTIONAL_SLOTS, SLOT_LABELS,
  buildShareCard, drawAvatarScene, drawItemThumb, unlockText,
  type AvatarItem, type AvatarOutfit, type AvatarSlot, type UnlockType,
} from "../../lib/avatar";
import "./avatar.css";

interface Wardrobe {
  saved: boolean;
  usingAvatar: boolean;
  iconUrl: string | null;
  fullUrl: string | null;
  wearing: AvatarOutfit;
  ownedCodes: string[];
  newCodes: string[];
  progress: Partial<Record<UnlockType, number>>;
}

async function errorMessage(response: Response, fallback: string) {
  const data = await response.json().catch(() => null);
  return data?.message ?? fallback;
}

const sameOutfit = (a: AvatarOutfit, b: AvatarOutfit) => AVATAR_SLOTS.every(slot => (a[slot] ?? null) === (b[slot] ?? null));

function ItemThumb({ base, item }: { base: AvatarOutfit; item: AvatarItem }) {
  const ref = useRef<HTMLCanvasElement>(null);
  useEffect(() => {
    if (ref.current) void drawItemThumb(ref.current, base, item).catch(() => undefined);
  }, [base, item]);
  return <canvas ref={ref} className="avatar-thumb" aria-hidden="true" />;
}

export default function AvatarStudioPage() {
  const router = useRouter();
  const preview = useRef<HTMLCanvasElement>(null);
  const [wardrobe, setWardrobe] = useState<Wardrobe | null>(null);
  const [outfit, setOutfit] = useState<AvatarOutfit>(DEFAULT_OUTFIT);
  const [tab, setTab] = useState<AvatarSlot>("JACKET");
  const [nickname, setNickname] = useState("");
  const [loading, setLoading] = useState(true);
  const [busy, setBusy] = useState<"save" | "profile" | "share" | null>(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");

  // 처음 진입과 다시 불러오기에서 쓴다. 로딩 표시는 호출하는 쪽이 켠다(effect 안에서 바로 setState 하지 않기 위해).
  const load = useCallback(async () => {
    try {
      const [wardrobeResponse, meResponse] = await Promise.all([
        fetch(API_ENDPOINTS.members.avatarWardrobe, { credentials: "include" }),
        fetch(API_ENDPOINTS.members.me, { credentials: "include" }),
      ]);
      if (wardrobeResponse.status === 401) { router.replace("/login?returnUrl=/profile/avatar"); return; }
      if (!wardrobeResponse.ok) throw new Error(await errorMessage(wardrobeResponse, "옷장을 불러오지 못했습니다."));
      const data: Wardrobe = await wardrobeResponse.json();
      setWardrobe(data); setOutfit(data.wearing);
      if (meResponse.ok) setNickname((await meResponse.json()).nickname ?? "");
    } catch (e) { setError(e instanceof Error ? e.message : "옷장을 불러오지 못했습니다."); }
    finally { setLoading(false); }
  }, [router]);

  useEffect(() => {
    const timer = window.setTimeout(() => { void load(); }, 0);
    return () => window.clearTimeout(timer);
  }, [load]);

  useEffect(() => {
    if (preview.current) void drawAvatarScene(preview.current, outfit).catch(() => setError("아바타 이미지를 불러오지 못했습니다."));
  }, [outfit, loading]);

  const dirty = !!wardrobe && !sameOutfit(outfit, wardrobe.wearing);
  useEffect(() => {
    if (!dirty) return;
    const warn = (event: BeforeUnloadEvent) => { event.preventDefault(); };
    window.addEventListener("beforeunload", warn);
    return () => window.removeEventListener("beforeunload", warn);
  }, [dirty]);

  const owned = useMemo(() => new Set(wardrobe?.ownedCodes ?? []), [wardrobe]);
  const fresh = useMemo(() => new Set(wardrobe?.newCodes ?? []), [wardrobe]);
  const items = AVATAR_ITEMS.filter(item => item.slot === tab);
  const isLocked = (item: AvatarItem) => !!item.unlock && !owned.has(item.code);

  const pick = (slot: AvatarSlot, code: string | null) => { setOutfit(current => ({ ...current, [slot]: code })); setNotice(""); };

  const save = async () => {
    if (!wardrobe || busy) return;
    setBusy("save"); setError(""); setNotice("");
    try {
      const response = await csrfFetch(API_ENDPOINTS.members.avatar, {
        method: "PUT", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ items: outfit }),
      });
      if (!response.ok) throw new Error(await errorMessage(response, "아바타를 저장하지 못했습니다."));
      const urls: { iconUrl: string; fullUrl: string } = await response.json();
      setWardrobe({ ...wardrobe, saved: true, usingAvatar: true, wearing: outfit, ...urls });
      setNotice("저장했어요. 글과 댓글의 프로필 아이콘도 아바타로 바뀌었어요.");
    } catch (e) { setError(e instanceof Error ? e.message : "아바타를 저장하지 못했습니다."); }
    finally { setBusy(null); }
  };

  const switchToAvatar = async () => {
    if (!wardrobe || busy) return;
    setBusy("profile"); setError(""); setNotice("");
    try {
      const response = await csrfFetch(API_ENDPOINTS.members.avatarAsProfile, { method: "PUT" });
      if (!response.ok) throw new Error(await errorMessage(response, "프로필을 바꾸지 못했습니다."));
      setWardrobe({ ...wardrobe, usingAvatar: true });
      setNotice("프로필 아이콘을 아바타로 바꿨어요.");
    } catch (e) { setError(e instanceof Error ? e.message : "프로필을 바꾸지 못했습니다."); }
    finally { setBusy(null); }
  };

  const share = async () => {
    if (!preview.current || busy) return;
    setBusy("share"); setError(""); setNotice("");
    try {
      const blob = await buildShareCard(preview.current, nickname || "나의 아바타");
      const file = new File([blob], "snowthing-avatar.png", { type: "image/png" });
      if (navigator.canShare?.({ files: [file] })) {
        await navigator.share({ files: [file], title: "눈팅 아바타" });
      } else {
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url; link.download = file.name; link.click();
        URL.revokeObjectURL(url);
        setNotice("카드 이미지를 저장했어요.");
      }
    } catch (e) {
      if (!(e instanceof DOMException && e.name === "AbortError")) setError("공유 카드를 만들지 못했습니다.");
    } finally { setBusy(null); }
  };

  return <div className="community-page"><TopNav active="profile" /><main className="community-container avatar-studio">
    <header className="avatar-studio-heading">
      <div><h1>아바타 꾸미기</h1><p>실제로 입는 옷처럼 골라 보세요. 저장하면 프로필 아이콘이 바뀌어요.</p></div>
      <Link href="/profile" onClick={event => { if (!dirty) return; event.preventDefault(); void confirm({ title: "저장하지 않은 변경이 있어요. 나갈까요?", confirmLabel: "나가기" }).then(ok => { if (ok) router.push("/profile"); }); }}>내 정보로</Link>
    </header>
    {error && <p className="avatar-feedback error" role="alert">{error}</p>}
    {notice && <p className="avatar-feedback" role="status">{notice}</p>}
    {loading ? <div className="avatar-loading" aria-busy="true">옷장을 여는 중이에요.</div> : !wardrobe ? <button type="button" className="avatar-button primary" onClick={() => { setLoading(true); setError(""); void load(); }}>다시 불러오기</button> :
      <div className="avatar-studio-body">
        <section className="avatar-preview" aria-label="미리보기">
          <canvas ref={preview} role="img" aria-label="꾸민 아바타 미리보기" />
          <div className="avatar-preview-actions">
            <button type="button" className="avatar-button primary" disabled={!!busy || (!dirty && wardrobe.saved)} onClick={() => void save()}>{busy === "save" ? "저장 중" : dirty || !wardrobe.saved ? "저장" : "저장됨"}</button>
            <button type="button" className="avatar-button" disabled={!!busy} onClick={() => void share()}>{busy === "share" ? "만드는 중" : "공유 카드"}</button>
            {dirty && <button type="button" className="avatar-button ghost" disabled={!!busy} onClick={() => setOutfit(wardrobe.wearing)}>되돌리기</button>}
          </div>
          {wardrobe.saved && !wardrobe.usingAvatar && <button type="button" className="avatar-button wide" disabled={!!busy} onClick={() => void switchToAvatar()}>{busy === "profile" ? "바꾸는 중" : "프로필을 아바타로 바꾸기"}</button>}
          <p className="avatar-note">아바타 저장은 하루 30번까지 할 수 있어요.</p>
        </section>

        <section className="avatar-closet" aria-label="옷장">
          <div className="avatar-tabs" role="tablist" aria-label="꾸밀 부위">
            {VISIBLE_SLOTS.map(slot => {
              const hasNew = AVATAR_ITEMS.some(item => item.slot === slot && fresh.has(item.code));
              return <button key={slot} type="button" role="tab" aria-selected={tab === slot} className={tab === slot ? "active" : ""} onClick={() => setTab(slot)}>
                {SLOT_LABELS[slot]}{hasNew && <span className="avatar-dot" aria-label="새 아이템" />}
              </button>;
            })}
          </div>
          <div className="avatar-items" role="tabpanel" aria-label={`${SLOT_LABELS[tab]} 고르기`}>
            {OPTIONAL_SLOTS.includes(tab) && <button type="button" className={`avatar-item${!outfit[tab] ? " selected" : ""}`} aria-pressed={!outfit[tab]} onClick={() => pick(tab, null)}>
              <span className="avatar-thumb avatar-thumb-empty" aria-hidden="true">✕</span><span className="avatar-item-name">안 씀</span>
            </button>}
            {items.map(item => {
              const locked = isLocked(item);
              const selected = outfit[tab] === item.code;
              const progress = item.unlock ? wardrobe.progress[item.unlock.type] ?? 0 : 0;
              return <button key={item.code} type="button" className={`avatar-item${selected ? " selected" : ""}${locked ? " locked" : ""}`} aria-pressed={selected} disabled={locked}
                title={locked ? unlockText(item) : item.name} onClick={() => pick(tab, item.code)}>
                <ItemThumb base={outfit} item={item} />
                <span className="avatar-item-name">{item.name}</span>
                {fresh.has(item.code) && <span className="avatar-badge">새로 얻음</span>}
                {locked && <span className="avatar-lock"><span aria-hidden="true">🔒</span>{unlockText(item)}<small>{Math.min(progress, item.unlock!.count)} / {item.unlock!.count}</small></span>}
              </button>;
            })}
          </div>
        </section>
      </div>}
  </main><Footer /></div>;
}
