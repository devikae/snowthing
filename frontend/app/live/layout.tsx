import type { Metadata } from "next";
import { sectionOpenGraph } from "../lib/siteMetadata";

export const metadata: Metadata = sectionOpenGraph(
  "라이브톡 | 눈팅 SnowThing",
  "실시간 슬로프 현황과 오늘의 라이딩 잡담을 나눠 보세요.",
);

export default function LiveLayout({ children }: { children: React.ReactNode }) {
  return children;
}
