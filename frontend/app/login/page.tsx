"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { safeReturnUrl } from "../lib/safeReturnUrl";
import { useRouter } from "next/navigation";
import { Footer, TopNav } from "../components/SiteChrome";
import { API_ENDPOINTS, SocialLoginProvider } from "../lib/api";
import { csrfFetch } from "../lib/csrfFetch";
import { clearViewerCache } from "../lib/viewer";
import styles from "./login.module.css";
import { errorText } from "../lib/errorText";
import { toast } from "../lib/feedback";
import { readApiError } from "../lib/http";
import { detectInAppBrowser, externalBrowserUrl, type InAppBrowser } from "../lib/inAppBrowser";
import { rememberSocialLogin, track } from "../lib/analytics";
import { isAppWebView, postToApp, requestAppLogin } from "../lib/appBridge";
import { useProviderEnabled } from "../lib/enabledProviders";

const EMAIL_REGEX = /^[a-zA-Z0-9._%+-]+@[a-zA-Z0-9.-]+\.[a-zA-Z]{2,6}$/;

const OAUTH_ERROR_MESSAGES: Record<string, string> = {
  OAUTH_PROVIDER_UNSUPPORTED: "지원하지 않는 소셜 로그인 방식입니다.",
  OAUTH_PROVIDER_NOT_CONFIGURED: "현재 해당 소셜 로그인 설정이 준비되지 않았습니다.",
  OAUTH_STATE_INVALID: "소셜 로그인 인증 유효 시간이 만료되었습니다. 다시 시도해 주세요.",
  OAUTH_AUTHENTICATION_FAILED: "소셜 로그인 인증에 실패했습니다. 잠시 후 다시 시도해 주세요.",
  OAUTH_EMAIL_REQUIRED: "소셜 계정의 이메일 제공에 동의해야 로그인할 수 있습니다.",
  OAUTH_EMAIL_NOT_VERIFIED: "인증되지 않은 소셜 이메일 계정으로는 로그인할 수 없습니다.",
  ACCOUNT_SUSPENDED: "이용이 정지된 계정입니다.",
  ACCOUNT_WITHDRAWN: "탈퇴 처리된 계정입니다.",
  WITHDRAWN_EMAIL_RESTRICTED: "탈퇴 후 30일이 지나지 않은 이메일은 다시 가입할 수 없습니다.",
  OAUTH_RATE_LIMIT: "소셜 로그인 요청이 너무 많습니다. 잠시 후 다시 시도해 주세요.",
  OAUTH_ACCOUNT_LINK_REQUIRED:
    "이미 가입된 이메일입니다. 기존 방법으로 로그인한 뒤 내 정보 수정에서 소셜 계정을 연결해 주세요.",
  OAUTH_SIGNUP_EXPIRED: "소셜 가입 유효 시간이 지났습니다. 다시 로그인해 주세요.",
};

/** 정지 계정 안내 (IKA-115). 서버가 넘긴 해제 시각(KST, 예: 2026-12-01T15:00)이 있으면 함께 보여 준다. */
function suspendedMessage(until: string | null): string {
  const match = until?.match(/^\d{4}-(\d{2})-(\d{2})T(\d{2}):(\d{2})/);
  if (!match) return OAUTH_ERROR_MESSAGES.ACCOUNT_SUSPENDED;
  return `${OAUTH_ERROR_MESSAGES.ACCOUNT_SUSPENDED} ${Number(match[1])}월 ${Number(match[2])}일 ${match[3]}:${match[4]}에 풀립니다.`;
}

const LOGIN_FAILURE_MESSAGES: Record<number, string> = {
  401: "이메일 또는 비밀번호가 올바르지 않습니다.",
  429: "로그인 시도가 너무 많습니다. 잠시 후 다시 시도해 주세요.",
};

function getErrorMessage(error: unknown) {
  return errorText(error, "요청을 처리하지 못했습니다.");
}

// PKCE S256 code_challenge는 SHA-256 결과의 base64url(패딩 없음)이라 항상 43자다.
const CODE_CHALLENGE_PATTERN = /^[A-Za-z0-9_-]{43}$/;

/**
 * 웹뷰 로그인 쿠키로 1회용 교환 코드를 받아 앱에 app-login으로 넘긴다. 실패해도 웹뷰 로그인은 그대로 둔다.
 * 앱은 /login?email=1&code_challenge=<c>로 열고, 코드는 그 challenge에 묶인다. 앱은 exchange 때 code_verifier를 함께 보낸다.
 * challenge가 없거나 형식이 틀리면 교환할 수 없는 코드라 받지 않는다.
 */
async function handOffLoginToApp() {
  const codeChallenge = new URLSearchParams(window.location.search).get("code_challenge");
  if (!codeChallenge || !CODE_CHALLENGE_PATTERN.test(codeChallenge)) return;
  try {
    const response = await csrfFetch(API_ENDPOINTS.auth.appCode, {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ codeChallenge }),
    });
    if (!response.ok) return;
    const body = (await response.json().catch(() => null)) as { code?: unknown } | null;
    if (typeof body?.code === "string") postToApp({ type: "app-login", payload: { code: body.code } });
  } catch {
    // 앱은 토큰 없이 웹뷰 로그인만 된 상태가 된다. 다음 로그인 때 다시 넘긴다.
  }
}

export default function LoginPage() {
  const router = useRouter();
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [errorMsg, setErrorMsg] = useState("");
  const [withdrawn, setWithdrawn] = useState(false);
  useEffect(() => {
    if (new URLSearchParams(window.location.search).get("withdrawn") !== "1") return;
    const timer = window.setTimeout(() => setWithdrawn(true), 0);
    return () => window.clearTimeout(timer);
  }, []);
  // 세션이 만료돼 로그인으로 온 경우 헤더가 예전 프로필을 보여 주지 않게 내 정보 캐시를 비운다.
  // 자식인 헤더의 effect가 이 페이지의 effect보다 먼저 돌기 때문에, 헤더가 그려지기 전인 첫 렌더에서 비운다.
  useState(() => clearViewerCache());
  const [fromMarket, setFromMarket] = useState(false);
  // 회원가입으로 넘어가도 원래 보던 화면으로 돌아오게 returnUrl을 그대로 넘긴다.
  const [signupHref, setSignupHref] = useState("/signup");
  useEffect(() => {
    const returnUrl = new URLSearchParams(window.location.search).get("returnUrl") ?? "";
    const safe = safeReturnUrl(returnUrl);
    const timer = window.setTimeout(() => {
      if (returnUrl.startsWith("/market")) setFromMarket(true);
      if (safe !== "/") setSignupHref(`/signup?returnUrl=${encodeURIComponent(safe)}`);
    }, 0);
    return () => window.clearTimeout(timer);
  }, []);
  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const oauthError = params.get("error");
    if (!oauthError) return;
    const timer = window.setTimeout(() => setErrorMsg(
      oauthError === "ACCOUNT_SUSPENDED"
        ? suspendedMessage(params.get("until"))
        : OAUTH_ERROR_MESSAGES[oauthError] || "소셜 로그인 중 오류가 발생했습니다. 다시 시도해 주세요.",
    ), 0);
    return () => window.clearTimeout(timer);
  }, []);
  const [loading, setLoading] = useState(false);

  // 앱 웹뷰에서는 웹 로그인 화면 대신 앱 로그인 화면을 띄운다 (IKA-147). 앱은 로그인 뒤 returnUrl을 다시 연다.
  // 브리지가 없으면(UA만 맞는 브라우저 등) 웹 로그인 폼을 그대로 쓴다. 앱에서는 판별 전까지 폼을 CSS로 가려 깜빡이지 않게 한다.
  const [appReturnUrl, setAppReturnUrl] = useState<string | null>(null);
  const [appBridgeMissing, setAppBridgeMissing] = useState(false);
  // 앱 로그인 화면의 "이메일로 로그인"은 /login?email=1을 웹뷰로 연다. 이때는 이메일 폼만 보여 준다.
  const [appEmailLogin, setAppEmailLogin] = useState(false);
  useEffect(() => {
    if (!isAppWebView()) return;
    if (new URLSearchParams(window.location.search).get("email") === "1") {
      const timer = window.setTimeout(() => setAppEmailLogin(true), 0);
      return () => window.clearTimeout(timer);
    }
    const returnUrl = safeReturnUrl(new URLSearchParams(window.location.search).get("returnUrl"));
    const sent = requestAppLogin(returnUrl);
    const timer = window.setTimeout(() => (sent ? setAppReturnUrl(returnUrl) : setAppBridgeMissing(true)), 0);
    return () => window.clearTimeout(timer);
  }, []);

  const [inAppBrowser, setInAppBrowser] = useState<InAppBrowser | null>(null);
  const [showInAppGuide, setShowInAppGuide] = useState(false);
  const [copied, setCopied] = useState(false);
  useEffect(() => {
    const detected = detectInAppBrowser(navigator.userAgent);
    if (!detected) return;
    const timer = window.setTimeout(() => setInAppBrowser(detected), 0);
    return () => window.clearTimeout(timer);
  }, []);

  const copyPageUrl = async () => {
    try {
      await navigator.clipboard.writeText(window.location.href);
      setCopied(true);
    } catch {
      toast.info("주소를 복사하지 못했습니다. 주소창의 주소를 직접 복사해 주세요.");
    }
  };

  const appleEnabled = useProviderEnabled("APPLE");

  const handleSocialLogin = (provider: SocialLoginProvider) => {
    if (provider === "google" && inAppBrowser) {
      setShowInAppGuide(true);
      const external = externalBrowserUrl(inAppBrowser, window.location.href, navigator.userAgent);
      if (external) window.location.href = external;
      return;
    }
    rememberSocialLogin(provider);
    const returnUrl = new URLSearchParams(window.location.search).get("returnUrl");
    window.location.assign(API_ENDPOINTS.auth.oauth2Authorize(provider, returnUrl));
  };

  const handleSubmit = async (event: React.FormEvent) => {
    event.preventDefault();
    setErrorMsg("");

    if (!EMAIL_REGEX.test(email)) {
      setErrorMsg("올바른 이메일 형식으로 입력해 주세요. 예: you@example.com");
      return;
    }

    setLoading(true);
    try {
      const response = await csrfFetch(API_ENDPOINTS.auth.login, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ email, password }),
      });

      if (!response.ok) {
        // 프록시가 HTML로 답해도 JSON 파싱 오류가 화면에 나오지 않게 상태 코드별 기본 문구를 둔다.
        throw new Error((await readApiError(response, "요청을 처리하지 못했습니다. 잠시 후 다시 시도해 주세요.", LOGIN_FAILURE_MESSAGES)).message);
      }

      const returnUrl = new URLSearchParams(window.location.search).get("returnUrl");
      clearViewerCache();
      track("login", { method: "email" });
      // 앱 웹뷰에서 이메일로 로그인하면 1회용 교환 코드를 받아 앱에 넘긴다. 앱은 소셜 로그인처럼 exchange로 앱 토큰을 받는다.
      if (isAppWebView()) await handOffLoginToApp();
      router.push(safeReturnUrl(returnUrl));
    } catch (error) {
      setErrorMsg(getErrorMessage(error));
    } finally {
      setLoading(false);
    }
  };

  if (appReturnUrl !== null) {
    return (
      <div className={`community-page ${styles.page}`}>
        <main className={`community-container ${styles.main}`}>
          <section className={styles.panel} aria-labelledby="login-heading">
            <header className={styles.heading}>
              <h1 id="login-heading">로그인이 필요해요</h1>
              <p>앱 로그인 화면에서 로그인하면 보던 화면으로 돌아와요.</p>
            </header>
            <button type="button" className={`${styles.button} ${styles.primary}`} onClick={() => requestAppLogin(appReturnUrl)}>
              로그인하기
            </button>
          </section>
        </main>
      </div>
    );
  }

  return (
    <div className={`community-page ${styles.page}`}>
      <TopNav />
      <main className={`community-container ${styles.main}`}>
        <section className={`${styles.panel} web-login-panel${appBridgeMissing || appEmailLogin ? " app-bridge-missing" : ""}`} aria-labelledby="login-heading">
          <header className={styles.heading}>
            <h1 id="login-heading">로그인</h1>
            <p>{fromMarket ? "중고장터는 로그인한 회원만 이용할 수 있어요." : "SnowThing 계정으로 로그인하세요."}</p>
          </header>
          {withdrawn && <div className={styles.notice} role="status">탈퇴가 완료되었습니다. 이용해 주셔서 감사합니다.</div>}
          {errorMsg && <div className={styles.error} role="alert">{errorMsg}</div>}
          <form onSubmit={handleSubmit} className={styles.form} aria-busy={loading}>
            <label className={styles.field}>이메일<input name="email" type="email" value={email} onChange={event => setEmail(event.target.value)} placeholder="you@example.com" autoComplete="email" autoCapitalize="none" required disabled={loading} /></label>
            <label className={styles.field}>비밀번호<input name="password" type="password" value={password} onChange={event => setPassword(event.target.value)} placeholder="비밀번호를 입력해 주세요" autoComplete="current-password" required disabled={loading} /></label>
            <div className={styles.options}>
              <Link href="/forgot-password">비밀번호 찾기</Link>
            </div>
            <button type="submit" className={`${styles.button} ${styles.primary}`} disabled={loading}>{loading ? "로그인 중" : "로그인"}</button>
          </form>
          {!appEmailLogin && <>
          <div className={styles.divider}>간편 로그인</div>
          <div className={styles.social}>
            <button type="button" className={`${styles.button} ${styles.kakao}`} onClick={() => handleSocialLogin("kakao")} disabled={loading}>
              <svg className={styles.providerIcon} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                <path d="M12 3C6.48 3 2 6.58 2 11c0 2.83 1.84 5.32 4.62 6.75l-.94 3.44c-.08.3.26.54.52.37l4.1-2.72c.55.07 1.12.11 1.7.11 5.52 0 10-3.58 10-8S17.52 3 12 3z" />
              </svg>
              카카오 로그인
            </button>
            <button type="button" className={styles.button} onClick={() => handleSocialLogin("naver")} disabled={loading}>
              <svg className={`${styles.providerIcon} ${styles.naver}`} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                    <path d="M16.273 12.845 7.376 0H0v24h7.727V11.155L16.624 24H24V0h-7.727v12.845z" />
                  </svg>
              네이버 로그인
            </button>
            <button type="button" className={styles.button} onClick={() => handleSocialLogin("google")} disabled={loading}>
              <svg className={styles.providerIcon} viewBox="0 0 24 24" aria-hidden="true">
                    <path fill="#4285F4" d="M23.49 12.275c0-.85-.076-1.667-.218-2.455H12v4.642h6.442c-.278 1.498-1.122 2.768-2.392 3.618v3.008h3.873c2.266-2.086 3.567-5.158 3.567-8.813z" />
                    <path fill="#34A853" d="M12 24c3.24 0 5.956-1.074 7.942-2.912l-3.873-3.008c-1.074.72-2.448 1.145-4.069 1.145-3.13 0-5.78-2.114-6.726-4.955H1.27v3.104C3.245 21.295 7.305 24 12 24z" />
                    <path fill="#FBBC05" d="M5.274 14.27A7.218 7.218 0 0 1 4.896 12c0-.79.136-1.555.378-2.27V6.626H1.27A11.996 11.996 0 0 0 0 12c0 1.936.464 3.768 1.27 5.374l4.004-3.104z" />
                    <path fill="#EA4335" d="M12 4.775c1.762 0 3.344.606 4.588 1.794l3.442-3.442C17.95 1.19 15.235 0 12 0 7.305 0 3.245 2.705 1.27 6.626L5.274 9.73C6.22 6.89 8.87 4.775 12 4.775z" />
                  </svg>
              Google 로그인
            </button>
            {appleEnabled && (
              <button type="button" className={`${styles.button} ${styles.apple}`} onClick={() => handleSocialLogin("apple")} disabled={loading}>
                <svg className={styles.providerIcon} viewBox="0 0 24 24" fill="currentColor" aria-hidden="true">
                  <path d="M16.37 12.6c-.02-2.3 1.88-3.41 1.97-3.46-1.07-1.57-2.74-1.78-3.33-1.8-1.42-.14-2.77.84-3.49.84-.72 0-1.83-.82-3.01-.8-1.55.02-2.98.9-3.77 2.28-1.61 2.79-.41 6.92 1.16 9.18.77 1.11 1.68 2.35 2.88 2.3 1.16-.05 1.6-.75 3-.75 1.4 0 1.79.75 3.01.73 1.24-.02 2.03-1.13 2.79-2.24.88-1.29 1.24-2.53 1.26-2.6-.03-.01-2.42-.93-2.47-3.68zM14.08 5.85c.64-.77 1.07-1.85.95-2.92-.92.04-2.03.61-2.69 1.38-.59.68-1.11 1.77-.97 2.82 1.03.08 2.07-.52 2.71-1.28z" />
                </svg>
                Apple로 로그인
              </button>
            )}
          </div>
          {inAppBrowser && (
            <div className={`${styles.notice} ${styles.inAppNotice}`} role={showInAppGuide ? "alert" : "note"}>
              <p>
                {inAppBrowser === "kakaotalk" || inAppBrowser === "line"
                  ? "앱 안 브라우저에서는 구글 로그인이 막혀 있어요. Google 버튼을 누르면 외부 브라우저에서 이 화면이 열려요."
                  : "앱 안 브라우저에서는 구글 로그인이 막혀 있어요. 화면 위 메뉴에서 '다른 브라우저로 열기'를 누르거나, 주소를 복사해 크롬이나 사파리에서 열어 주세요. 카카오, 네이버, 이메일 로그인은 여기서 바로 할 수 있어요."}
              </p>
              {inAppBrowser === "other" && (
                <button type="button" className={styles.button} onClick={() => void copyPageUrl()}>
                  {copied ? "주소를 복사했어요" : "주소 복사"}
                </button>
              )}
            </div>
          )}
          </>}
          <p className={styles.signup}>아직 계정이 없나요?<Link href={signupHref}>회원가입</Link></p>
          <p className={styles.keepNotice}>로그인하면 30일 동안 유지돼요. 공용 PC에서는 꼭 로그아웃해 주세요.</p>
        </section>
      </main>
      <Footer />
    </div>
  );
}
