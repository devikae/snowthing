"use client";

import { useEffect, useState } from "react";
import { Footer, TopNav } from "../../components/SiteChrome";
import { API_ENDPOINTS } from "../../lib/api";
import { apiFetch, csrfFetch } from "../../lib/csrfFetch";
import { readErrorMessage } from "../../lib/http";
import { errorText } from "../../lib/errorText";

interface ConsentScreen { clientId: string; clientName: string; scope: string; alreadyConnected: boolean; }

// 서버가 시작 단계에서 막은 이유. 반환 주소를 믿을 수 없어 앱으로 돌려보내지 않고 이 화면에 보인다.
const START_ERRORS: Record<string, string> = {
  PARTNER_CLIENT_INVALID: "등록되지 않은 앱입니다.",
  PARTNER_REDIRECT_NOT_ALLOWED: "허용되지 않은 앱 주소입니다.",
};

/** 다른 앱(파우더스)에 눈팅 계정을 연결하는 동의 화면. 로그인하지 않았으면 로그인 화면을 거쳐 이 주소로 돌아온다. */
export default function PartnerAuthorizePage() {
  const [requestId, setRequestId] = useState<string | null>(null);
  const [screen, setScreen] = useState<ConsentScreen | null>(null);
  const [errorMsg, setErrorMsg] = useState("");
  const [busy, setBusy] = useState(false);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const startError = params.get("error");
    const id = params.get("request");
    if (startError || !id) {
      const timer = window.setTimeout(() => setErrorMsg(START_ERRORS[startError ?? ""] ?? "연결 요청이 올바르지 않습니다. 앱에서 다시 시도해 주세요."), 0);
      return () => window.clearTimeout(timer);
    }
    let cancelled = false;
    void apiFetch(API_ENDPOINTS.auth.partnerRequest(id), { credentials: "include", cache: "no-store" })
      .then(async (response) => {
        if (cancelled) return;
        if (response.status === 401) {
          window.location.replace(`/login?returnUrl=${encodeURIComponent(`/partner/authorize?request=${id}`)}`);
          return;
        }
        if (!response.ok) throw new Error(await readErrorMessage(response, "연결 요청을 불러오지 못했습니다."));
        setRequestId(id);
        setScreen(await response.json());
      })
      .catch((error) => { if (!cancelled) setErrorMsg(errorText(error, "연결 요청을 불러오지 못했습니다.")); });
    return () => { cancelled = true; };
  }, []);

  const decide = async (approve: boolean) => {
    if (!requestId || busy) return;
    setBusy(true);
    setErrorMsg("");
    try {
      const url = approve ? API_ENDPOINTS.auth.partnerApprove(requestId) : API_ENDPOINTS.auth.partnerDeny(requestId);
      // 동의는 이 화면이 보여 준 항목으로 남는다. 배포 전에 연 화면이 새 항목을 허용하지 않게 한다.
      const response = approve
        ? await csrfFetch(url, { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify({ scope: screen?.scope }) })
        : await csrfFetch(url, { method: "POST" });
      if (!response.ok) throw new Error(await readErrorMessage(response, "요청을 처리하지 못했습니다."));
      const body = await response.json();
      // 서버가 허용 목록에서 고른 앱 주소다. 앱이 열리면 시스템 브라우저가 닫힌다.
      window.location.assign(body.redirectUrl);
    } catch (error) {
      setErrorMsg(errorText(error, "요청을 처리하지 못했습니다."));
      setBusy(false);
    }
  };

  const name = screen?.clientName ?? "";

  return (
    <div className="min-h-screen bg-[var(--snow-background)]">
      <TopNav />
      <main className="snow-container px-5 py-10 lg:px-8">
        <section className="mx-auto max-w-md">
          <h1 className="mb-6 text-center text-3xl font-extrabold text-[var(--snow-ink)]">앱 연결</h1>
          <div className="snow-card grid gap-5 p-6 md:p-8">
            {errorMsg && <div role="alert" className="rounded border border-rose-200 bg-rose-50 p-4 text-sm font-semibold text-rose-700">{errorMsg}</div>}
            {screen ? (
              <>
                <h2 className="text-lg font-bold text-[var(--snow-ink)]">{name}에 아래 항목을 허용합니다</h2>
                <ul className="grid gap-2 text-sm text-[var(--snow-ink-soft)]">
                  <li>눈팅 닉네임: {name}에서 처음 이름으로 씁니다. 이후 따로 바꿀 수 있습니다.</li>
                  <li>회원 식별자: {name} 전용 번호입니다. 눈팅 회원 번호, 이메일, 글은 넘어가지 않습니다.</li>
                  <li>설질 제보 올리기: {name}에서 남긴 오늘의 설질을 내 닉네임으로 눈팅에 올립니다. 올린 제보는 눈팅에서 지울 수 있습니다.</li>
                </ul>
                <p className="text-sm text-[var(--snow-muted)]">
                  {screen.alreadyConnected ? "이미 연결된 앱입니다. 다시 연결해도 같은 계정으로 이어집니다. " : ""}
                  연결은 설정 화면의 연결된 앱에서 언제든 끊을 수 있습니다.
                </p>
                <div className="grid gap-2">
                  <button type="button" className="snow-btn-primary w-full" disabled={busy} onClick={() => void decide(true)}>{busy ? "처리 중" : "동의하고 연결"}</button>
                  <button type="button" className="snow-btn-secondary w-full" disabled={busy} onClick={() => void decide(false)}>취소</button>
                </div>
              </>
            ) : (
              !errorMsg && <p className="text-sm text-[var(--snow-muted)]">연결 요청을 불러오는 중입니다.</p>
            )}
          </div>
        </section>
      </main>
      <Footer />
    </div>
  );
}
