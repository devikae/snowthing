import type { Metadata } from "next";
import Link from "next/link";
import { notFound } from "next/navigation";
import { SITE_NAME } from "../../../lib/siteMetadata";
import { Sticker } from "../../Sticker";
import { fetchPracticeSkills } from "../../skills";
import { CATEGORIES, SPORTS, bookLabel, inBook, progressMap } from "../../types";
import { fetchSharedPractice, totalDays } from "./sharedPractice";

// 공유 스티커북은 검색에 나오지 않게 한다. 링크 미리보기 문구만 만든다. 이미지는 같은 폴더의 opengraph-image가 만든다.
export async function generateMetadata({ params }: { params: Promise<{ token: string }> }): Promise<Metadata> {
  const { token } = await params;
  const shared = await fetchSharedPractice(token);
  if (!shared) return { title: "연습 스티커북 | 눈팅 SnowThing", robots: { index: false, follow: false } };
  const title = `${shared.nickname} 님의 연습 스티커북 | 눈팅 SnowThing`;
  const description = `기술 ${shared.titles.length}개를 ${totalDays(shared)}일 연습했어요. 나도 연습 시작하기.`;
  return {
    title,
    description,
    robots: { index: false, follow: false },
    openGraph: { type: "website", title, description, siteName: SITE_NAME, locale: "ko_KR" },
    twitter: { card: "summary_large_image", title, description },
  };
}

export default async function SharedPracticePage({ params }: { params: Promise<{ token: string }> }) {
  const { token } = await params;
  const [shared, skills] = await Promise.all([fetchSharedPractice(token), fetchPracticeSkills()]);
  if (!shared) notFound();
  const progress = progressMap(shared.progress);
  const titleName = shared.titles.find((title) => title.code === shared.titleSkillCode)?.name;

  return <section className="practice-shared" aria-label="공유한 연습 스티커북">
    <header className="practice-shared-head">
      <span>연습 스티커북</span>
      <h2>{shared.nickname} 님</h2>
      {titleName && <p className="practice-title-pill">{titleName}</p>}
      <strong>{totalDays(shared)}일 연습</strong>
    </header>

    {SPORTS.flatMap((sport) => CATEGORIES.map((category) => ({ sport: sport.value, category: category.value }))).map((book) => {
      const list = skills.filter((skill) => inBook(skill, book));
      const filled = list.filter((skill) => (progress.get(skill.code)?.level ?? 0) > 0).length;
      // 한 칸도 칠하지 않은 스티커북은 접는다. 보드만 타는 사람의 공유 화면에 빈 스키 칸이 길게 늘어서지 않게 한다.
      if (list.length === 0 || filled === 0) return null;
      const label = bookLabel(book);
      return <section key={label} aria-label={`${label} 스티커북`}>
        <h3>{label} <small>{filled}/{list.length}</small></h3>
        <ul className="practice-grid">
          {list.map((skill) => {
            const item = progress.get(skill.code);
            return <li key={skill.code}><div className="practice-cell">
              <Sticker skill={skill} level={item?.level ?? 0} />
              <strong>{skill.name}</strong>
              <small>{item ? `${item.days}일` : " "}</small>
            </div></li>;
          })}
        </ul>
      </section>;
    })}

    {shared.titles.length > 0 && <section aria-label="칭호">
      <h3>칭호 {shared.titles.length}개</h3>
      <ul className="practice-title-list">
        {shared.titles.map((title) => <li key={title.code}><span>{title.name}</span><span>{title.days}일, {title.level}단계</span></li>)}
      </ul>
    </section>}

    <div className="practice-shared-cta">
      <Link href="/practice" className="snow-btn-primary">나도 연습 시작하기</Link>
    </div>
  </section>;
}
