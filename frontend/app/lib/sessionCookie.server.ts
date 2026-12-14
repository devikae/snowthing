import { cookies } from "next/headers";

// 서버의 비로그인 조회가 404여도 로그인한 사람에게는 보일 수 있는 글이 있다(1:1 문의, 관리자가 가린 글).
// 액세스 쿠키가 있으면 404 페이지로 끊지 않고 브라우저가 다시 부르게 둔다.
// 액세스 쿠키는 JWT가 만료돼도 리프레시 수명만큼 남는다(IKA-137). 남아 있으면 브라우저가 재발급 뒤 다시 부를 수 있다.
// IKA-139 세션(JSESSIONID)과 로그인 유지 쿠키는 없어져 보지 않는다.
export async function hasSessionCookie() {
  const store = await cookies();
  return store.has("SNOWTHING_ACCESS");
}
