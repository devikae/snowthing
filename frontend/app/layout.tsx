import type { Metadata, Viewport } from "next";
import { SITE_URL, SITE_NAME, SITE_TITLE, SITE_DESCRIPTION, DEFAULT_OG_IMAGE } from "./lib/siteMetadata";
import "./globals.css";
import "./detailForms.css";
import "./motion.css";
import { SupportCoffeeButton } from "./components/SupportCoffeeButton";
import { BoardsProvider } from "./components/BoardsProvider";
import { FeedbackHost } from "./components/FeedbackHost";
import { Analytics } from "./components/Analytics";
import { AppBridgeHost } from "./components/AppBridgeHost";
import { APP_USER_AGENT_MARKER } from "./lib/appBridge";
import { fetchBoards } from "./lib/boards";

/* eslint-disable @next/next/no-page-custom-font -- App Router의 최상위 레이아웃에서 모든 화면에 공통 폰트를 로드합니다. */

const themeBootScript = `
(() => {
  try {
    const saved = localStorage.getItem("snowthing-theme");
    const theme = saved === "light" || saved === "dark"
      ? saved
      : (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");
    document.documentElement.dataset.theme = theme;
  } catch {
    document.documentElement.dataset.theme = matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light";
  }
})();`;

// 앱 웹뷰(IKA-147)면 첫 화면을 그리기 전에 html[data-app]을 달아 헤더, 푸터, 설치 안내를 CSS로 숨긴다.
// 노치와 홈 인디케이터 영역에 화면을 깔고 safe-area 여백을 쓰도록 앱에서만 viewport-fit=cover를 붙인다.
// 일반 브라우저는 viewport를 바꾸지 않는다. 서버에서 User-Agent를 읽으면 모든 화면이 동적 렌더가 되어 여기서 판별한다.
const appBootScript = `
(() => {
  if (!navigator.userAgent.includes(${JSON.stringify(APP_USER_AGENT_MARKER)})) return;
  const root = document.documentElement;
  root.dataset.app = "1";
  const cover = () => {
    const meta = document.querySelector('meta[name="viewport"]');
    if (meta && !/viewport-fit/.test(meta.content)) meta.content += ", viewport-fit=cover";
    return !!meta;
  };
  if (!cover()) document.addEventListener("DOMContentLoaded", cover, { once: true });
})();`;

export const metadata: Metadata = {
  metadataBase: new URL(SITE_URL),
  title: SITE_TITLE,
  description: SITE_DESCRIPTION,
  applicationName: "눈팅 SnowThing",
  openGraph: { type: "website", title: SITE_TITLE, description: SITE_DESCRIPTION, siteName: SITE_NAME, locale: "ko_KR", images: [DEFAULT_OG_IMAGE] },
  twitter: { card: "summary_large_image", title: SITE_TITLE, description: SITE_DESCRIPTION, images: [DEFAULT_OG_IMAGE.url] },
  verification: {
    google: process.env.GOOGLE_SITE_VERIFICATION || undefined,
    other: process.env.NAVER_SITE_VERIFICATION ? { "naver-site-verification": process.env.NAVER_SITE_VERIFICATION } : {},
  },
};

export const viewport: Viewport = {
  themeColor: [
    { media: "(prefers-color-scheme: light)", color: "#ffffff" },
    { media: "(prefers-color-scheme: dark)", color: "#09090b" },
  ],
};

export default async function RootLayout({
  children,
}: Readonly<{
  children: React.ReactNode;
}>) {
  // 메뉴, 홈 탭, 글쓰기가 쓰는 게시판 목록 (IKA-114). 60초 캐시라 정적 페이지도 60초마다 다시 만들어진다.
  const boards = await fetchBoards();
  return (
    <html lang="ko" suppressHydrationWarning>
      <head>
        <script dangerouslySetInnerHTML={{ __html: themeBootScript }} />
        <script dangerouslySetInnerHTML={{ __html: appBootScript }} />
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="anonymous" />
        <link
          href="https://fonts.googleapis.com/css2?family=Geist+Mono:wght@400;500;600;700&family=Plus+Jakarta+Sans:wght@600;700;800&display=swap"
          rel="stylesheet"
        />
        {/* 가변 폰트를 글자 범위별로 나눠, 화면에 쓰인 글자 조각만 받는다. 굵기별 정적 파일(각 약 770KB)을 받지 않는다. */}
        <link
          href="https://cdn.jsdelivr.net/gh/orioncactus/pretendard@v1.3.9/dist/web/variable/pretendardvariable-dynamic-subset.min.css"
          rel="stylesheet"
          crossOrigin="anonymous"
        />
        {/* 굵기와 채움 축을 쓰지 않아 기본 인스턴스만 받는다(1.1MB에서 0.3MB). */}
        {/* eslint-disable-next-line @next/next/google-font-display -- 아이콘 폰트는 받기 전에 아이콘 이름이 글자로 보이면 안 되어 block을 쓴다. */}
        <link
          href="https://fonts.googleapis.com/css2?family=Material+Symbols+Outlined&display=block"
          rel="stylesheet"
        />
      </head>
      <body suppressHydrationWarning>
        <BoardsProvider boards={boards}>{children}</BoardsProvider>
        <SupportCoffeeButton />
        <FeedbackHost />
        <Analytics />
        <AppBridgeHost />
      </body>
    </html>
  );
}
