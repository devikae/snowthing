import { MAX_LEVEL, type PracticeSkill } from "./types";

// 스티커 한 칸. 그림이 없으면 기술 이름이 들어간 임시 도트 배지를 그린다(완성 그림은 어드민에서 차례로 넣는다).
// 단계 0은 흐리게, 단계가 오를수록 테두리 칸이 하나씩 칠해진다. leveledUp이면 칠해지는 연출을 한 번 보여 준다.
export function Sticker({ skill, level, leveledUp = false }: { skill: PracticeSkill; level: number; leveledUp?: boolean }) {
  const className = `practice-sticker practice-sticker-${skill.category.toLowerCase()}${level === 0 ? " empty" : ""}${leveledUp ? " leveled-up" : ""}`;
  return (
    <span className={className} data-level={level}>
      {skill.stickerImageUrl
        // eslint-disable-next-line @next/next/no-img-element -- 관리자가 입력한 외부 주소일 수 있어 이미지 최적화를 거치지 않는다.
        ? <img src={skill.stickerImageUrl} alt="" width={96} height={96} loading="lazy" />
        : <span className="practice-badge" aria-hidden="true"><span>{skill.name}</span></span>}
      <span className="practice-pips" aria-hidden="true">
        {Array.from({ length: MAX_LEVEL }, (_, index) => <i key={index} className={index < level ? "on" : ""} />)}
      </span>
    </span>
  );
}
