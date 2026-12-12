import type { Metadata } from "next";
import { Footer, TopNav } from "../components/SiteChrome";
import { OneToFifty } from "./OneToFifty";
import "./oneToFifty.css";

// 메뉴에 걸지 않고 링크로만 연다. 검색에도 올리지 않는다.
export const metadata: Metadata = { title: "1to50", robots: { index: false, follow: false } };

export default function OneToFiftyPage() {
  return <div className="community-page"><TopNav /><main className="community-container otf"><h1>1to50</h1><p className="otf-help">1부터 50까지 순서대로 빠르게 누르세요. 기록은 오늘 하루만 남아요.</p><OneToFifty /></main><Footer /></div>;
}
