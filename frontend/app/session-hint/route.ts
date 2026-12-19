import { hasSessionCookie } from "../lib/sessionCookie.server";

// 로그인 쿠키는 HttpOnly라 브라우저 코드가 볼 수 없다. 비로그인 방문마다 /members/me가 401로 콘솔 오류를 남기지 않게
// Next 서버가 로그인 쿠키가 있는지만 알려 준다. 쿠키 값은 읽지 않는다.
export const dynamic = "force-dynamic";

export async function GET() {
  return Response.json({ signedIn: await hasSessionCookie() }, { headers: { "Cache-Control": "no-store" } });
}
