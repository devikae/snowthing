import { APP_USER_AGENT_MARKER } from "./appBridge";

// 첫 화면을 그리기 전에 도는 인라인 스크립트. layout.tsx가 <head>에 넣고, proxy.ts가 같은 글자로 CSP 해시를 만든다.
// 글자가 한 자라도 바뀌면 해시가 달라지므로 두 곳이 이 파일 하나만 본다.

export const themeBootScript = `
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
export const appBootScript = `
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
