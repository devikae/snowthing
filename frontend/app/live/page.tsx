"use client";

import { useEffect, useState } from "react";
import { Footer, TopNav } from "../components/SiteChrome";
import LiveChatSection, { MemberProfile } from "../components/LiveChatSection";
import { fetchViewer } from "../lib/viewer";
import "./live.css";

// 앱 하단 탭의 라이브톡 (IKA-147). 홈에 있는 라이브톡을 화면 전체로 보여 준다.
// 웹 메뉴에는 넣지 않는다. 웹에서는 홈 오른쪽(모바일은 홈 아래)에 이미 라이브톡이 있다.
export default function LivePage() {
  const [profile, setProfile] = useState<MemberProfile | null>(null);
  useEffect(() => {
    void fetchViewer().then(setProfile);
  }, []);

  return (
    <div className="community-page">
      <TopNav />
      <main className="community-container live-page">
        <h1 className="sr-only">라이브톡</h1>
        <div className="home-live-chat live-page-chat">
          <LiveChatSection currentMember={profile} />
        </div>
      </main>
      <Footer />
    </div>
  );
}
