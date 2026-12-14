import { headers } from "next/headers";
import { isAppUserAgent } from "./appBridge";

/**
 * 서버 컴포넌트에서 요청이 앱 웹뷰에서 왔는지 본다. headers()를 읽으면 그 화면은 동적 렌더가 되므로
 * 정적 화면(공통 레이아웃 등)에서는 쓰지 않는다. 헤더와 푸터 숨김은 html[data-app] CSS가 맡는다.
 */
export async function isAppWebViewRequest(): Promise<boolean> {
  const store = await headers();
  return isAppUserAgent(store.get("user-agent"));
}
