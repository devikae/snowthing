import type { Metadata } from "next";
import Link from "next/link";
import { Footer, TopNav } from "../components/SiteChrome";
import { REPORT_RESPONSE_NOTICE, SUPPORT_EMAIL } from "../lib/reportPolicy";
import { publicPageMetadata } from "../lib/siteMetadata";

export const metadata: Metadata = publicPageMetadata(
  "고객지원",
  "눈팅 SnowThing 문의 방법, 신고와 차단, 신고 처리 기준, 회원 탈퇴(계정 삭제) 방법을 안내합니다.",
  "/support",
);

/**
 * 고객지원 화면 (IKA-151). App Store의 지원 URL, Google Play의 계정 삭제 URL로 쓴다.
 * 로그인 없이 열리고, 앱을 지운 사람도 웹에서 계정 삭제 방법을 볼 수 있어야 한다.
 */
export default function SupportPage() {
  return <div className="min-h-screen bg-[var(--snow-background)] text-[var(--snow-ink)]">
    <TopNav />
    <main className="mx-auto w-full max-w-3xl px-4 py-10 sm:px-5">
      <article className="snow-card grid gap-6 p-5 leading-7 md:p-8">
        <h1 className="text-2xl font-bold">고객지원</h1>
        <p>눈팅 SnowThing 이용 중 궁금한 점이나 불편한 점이 있으면 아래 방법으로 알려 주세요.</p>

        <section className="grid gap-2">
          <h2 className="text-lg font-bold">문의하기</h2>
          <p>이메일: <a className="text-[var(--alpine-sky)] underline" href={`mailto:${SUPPORT_EMAIL}`}>{SUPPORT_EMAIL}</a></p>
          <p>로그인한 회원은 <Link className="text-[var(--alpine-sky)] underline" href="/posts?category=INQUIRY">1:1 문의</Link>에 글을 남길 수 있습니다. 문의 글은 작성자와 운영자만 봅니다.</p>
        </section>

        <section className="grid gap-2">
          <h2 className="text-lg font-bold">신고와 차단</h2>
          <p>글, 댓글, 받은 쪽지, 라이브톡 메시지마다 있는 &quot;신고&quot; 버튼으로 신고할 수 있습니다. 로그인하지 않아도 글, 댓글, 라이브톡 메시지는 신고할 수 있습니다.</p>
          <p>{REPORT_RESPONSE_NOTICE} 판단이 어려운 게시물은 30일 이내로 임시조치할 수 있고, 로그인한 회원이 신고한 글과 댓글은 처리 결과를 알림으로 알려 드립니다.</p>
          <p>다른 회원의 닉네임을 누르면 &quot;차단&quot;할 수 있습니다. 차단한 회원이 실명으로 쓴 글은 게시판 목록과 검색 결과에서 빠지고(주소로 직접 연 글은 보입니다), 댓글과 라이브톡 메시지는 가려지며, 서로 쪽지를 보낼 수 없습니다. 그 회원이 내 글에 댓글을 달아도 알림이 오지 않습니다. 차단은 내 정보 수정(앱에서는 마이 탭)의 &quot;차단한 회원&quot;에서 풀 수 있습니다.</p>
          <p>욕설, 음란물, 혐오 표현, 개인정보 노출, 사기 같은 게시물과 이를 반복하는 이용자는 허용하지 않습니다. 자세한 기준은 <Link className="text-[var(--alpine-sky)] underline" href="/terms">이용약관</Link>을 따릅니다.</p>
        </section>

        <section className="grid gap-2" id="delete-account">
          <h2 className="text-lg font-bold">회원 탈퇴(계정 삭제)</h2>
          <p>앱: 마이 탭 맨 아래 &quot;회원 탈퇴&quot;. 웹: 로그인 후 내 정보 수정 맨 아래 &quot;회원 탈퇴&quot;. 이메일로 가입했으면 비밀번호를, 소셜 계정으로 가입했으면 &quot;탈퇴&quot;를 입력하면 바로 삭제됩니다.</p>
          <p>앱을 지웠거나 로그인할 수 없으면 가입한 이메일로 <a className="text-[var(--alpine-sky)] underline" href={`mailto:${SUPPORT_EMAIL}?subject=${encodeURIComponent("회원 탈퇴 요청")}`}>{SUPPORT_EMAIL}</a>에 탈퇴를 요청해 주세요. 본인 확인 후 처리합니다.</p>
          <ul className="list-disc pl-5">
            <li>바로 삭제: 이메일, 닉네임, 비밀번호, 프로필 사진과 소개, 선호 리조트, 소셜 계정 연결, 받은 알림, 앱 푸시 기기 정보.</li>
            <li>남는 것: 쓴 글과 댓글은 남고 작성자는 &quot;탈퇴한 회원&quot;으로 표시됩니다. 지우고 싶은 글과 댓글은 탈퇴 전에 직접 지우거나 이메일로 요청해 주세요.</li>
            <li>보관: 같은 이메일의 재가입을 30일 동안 막기 위해 이메일의 해시값만 30일 보관합니다. 신고 처리 기록은 처리 후 3년 보관합니다.</li>
          </ul>
        </section>

        <section className="grid gap-2">
          <h2 className="text-lg font-bold">정책</h2>
          <p><Link className="text-[var(--alpine-sky)] underline" href="/terms">이용약관</Link>, <Link className="text-[var(--alpine-sky)] underline" href="/privacy">개인정보처리방침</Link></p>
        </section>
      </article>
    </main>
    <Footer />
  </div>;
}
