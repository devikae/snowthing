import type { Metadata } from "next";
import { publicPageMetadata } from "../lib/siteMetadata";
import { PracticeApp } from "./PracticeApp";
import { fetchPracticeSkills } from "./skills";

export const metadata: Metadata = publicPageMetadata(
  "연습 스티커북",
  "보드와 스키 기술마다 연습한 날을 도장으로 쌓아 스티커북을 채워 보세요. 기술별 팁 3줄도 볼 수 있어요.",
  "/practice",
);

export default async function PracticePage() {
  const skills = await fetchPracticeSkills();
  return <PracticeApp skills={skills} />;
}
