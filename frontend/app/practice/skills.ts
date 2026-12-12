import { API_V1_URL } from "../lib/api";
import type { PracticeSkill } from "./types";

const SKILLS_REVALIDATE_SECONDS = 60;
const SKILLS_FETCH_TIMEOUT_MS = 3000;

// 기술 목록은 누구에게나 같다. 게시판 목록(boards.ts)처럼 프론트 서버가 60초 캐시로 받는다.
// 관리자가 기술을 닫으면 1분 안에 사라지고, 그 사이 도장은 서버가 막는다.
export async function fetchPracticeSkills(): Promise<PracticeSkill[]> {
  try {
    const response = await fetch(`${API_V1_URL}/practice/skills`, {
      next: { revalidate: SKILLS_REVALIDATE_SECONDS },
      signal: AbortSignal.timeout(SKILLS_FETCH_TIMEOUT_MS),
    });
    if (!response.ok) return [];
    const skills = (await response.json()) as PracticeSkill[];
    return Array.isArray(skills) ? skills : [];
  } catch {
    return [];
  }
}
