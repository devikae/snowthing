import { Footer, TopNav } from "../components/SiteChrome";
import type { termsDocument } from "../lib/registrationPolicy";

export default function PrivacyDocument({policy,upcoming,kind="privacy"}:{policy:typeof termsDocument;upcoming?:typeof termsDocument;kind?:"privacy"|"terms"}) {
  const name=kind==="terms"?"약관":"처리방침";
  return <div className="min-h-screen bg-[var(--snow-background)] text-[var(--snow-ink)]">
    <TopNav />
    <main className="mx-auto w-full max-w-3xl px-5 py-10">
      <article className="snow-card grid grid-cols-1 gap-6 p-6 leading-7 [overflow-wrap:anywhere] md:p-8">
        <h1 className="text-2xl font-bold">{policy.title}</h1>
        <p className="text-sm text-[var(--snow-muted)]">문서 버전: {policy.version}</p>
        {upcoming&&<p className="rounded-lg border border-[var(--alpine-sky)] p-4 text-sm">바뀔 {name}이 있습니다({upcoming.notice}). <a className="text-[var(--alpine-sky)] underline" href={`/${kind}/${upcoming.version}`}>바뀌는 {name} 보기</a></p>}
        <p>{policy.intro}</p>
        {policy.sections.map(section=><section key={section.title}>
          <h2 className="text-lg font-bold">{section.title}</h2>
          {section.paragraphs.map(text=><p key={text}>{text}</p>)}
        </section>)}
        <a className="text-[var(--alpine-sky)] underline" href={`mailto:${policy.contact}`}>{policy.contact}</a>
        <p className="text-sm text-[var(--snow-muted)]">{policy.notice}</p>
      </article>
    </main><Footer />
  </div>;
}
