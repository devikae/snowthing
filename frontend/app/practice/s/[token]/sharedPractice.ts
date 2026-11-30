import { fetchPreview } from "../../../lib/sharePreview";
import type { SharedPractice } from "../../types";

// 공유 페이지, 링크 미리보기 문구, 미리보기 이미지가 같은 값을 쓴다. fetchPreview가 서버 메모리에 60초 보관해서
// 크롤러가 페이지와 이미지를 연달아 받아도 백엔드는 한 번만 부른다. 공유를 끄면 1분 안에 사라진다.
export function fetchSharedPractice(token: string) {
  if (!/^[0-9a-f-]{36}$/i.test(token)) return Promise.resolve(null);
  return fetchPreview<SharedPractice, SharedPractice>(`/practice-shares/${encodeURIComponent(token)}`, (data) => data);
}

export function totalDays(shared: SharedPractice) {
  return shared.progress.reduce((sum, item) => sum + item.days, 0);
}
