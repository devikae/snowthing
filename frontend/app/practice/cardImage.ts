import { canvasToBlob, pageFontFamily } from "../character-test/shareFile";
import { SITE_URL } from "../lib/siteMetadata";
import { CATEGORIES, MAX_LEVEL, type PracticeCategory, type PracticeProgress, type PracticeSkill } from "./types";

const WIDTH = 1080;
const HEIGHT = 1920;
const COLUMNS = 3;
const CELL = 260;
const GAP = 40;
const GRID_TOP = 520;
const STICKER = 170;
// 한 줄 높이. 4줄(12칸)이 아래 합계 글자(1580)보다 위에서 끝나게 한다.
const ROW = 250;
const NAVY = "#0f2942";
const COLORS: Record<PracticeCategory, string> = { RIDING: "#38bdf8", TRICK: "#fb923c" };

export interface PracticeCardInput {
  category: PracticeCategory;
  skills: PracticeSkill[];
  progress: Map<string, PracticeProgress>;
  nickname: string;
  profileImageUrl: string | null;
  totalDays: number;
  titleName: string | null;
  titleCount: number;
}

// 다른 출처 그림은 CORS 허용이 없으면 캔버스를 더럽혀 저장이 막힌다. 못 불러오면 그 그림만 빼고 그린다.
async function tryLoad(src: string | null) {
  if (!src) return null;
  try {
    const image = new Image();
    image.crossOrigin = "anonymous";
    const loaded = new Promise<HTMLImageElement>((resolve, reject) => {
      image.onload = () => resolve(image);
      image.onerror = reject;
    });
    image.src = src;
    return await loaded;
  } catch {
    return null;
  }
}

function fitText(ctx: CanvasRenderingContext2D, text: string, maxWidth: number, size: number, family: string) {
  let current = size;
  ctx.font = `700 ${current}px ${family}`;
  while (current > 18 && ctx.measureText(text).width > maxWidth) {
    current -= 2;
    ctx.font = `700 ${current}px ${family}`;
  }
}

/** 인스타 스토리 비율(9:16) 카드. 갈래 하나의 스티커 격자를 그린다. 위아래 250px은 스토리 화면 요소에 가려질 수 있어 핵심 내용을 안쪽에 둔다. */
export async function renderPracticeCard(input: PracticeCardInput): Promise<Blob> {
  const canvas = document.createElement("canvas");
  canvas.width = WIDTH;
  canvas.height = HEIGHT;
  const ctx = canvas.getContext("2d");
  if (!ctx) throw new Error("이 브라우저에서는 이미지를 만들 수 없어요.");
  const family = await pageFontFamily();
  const accent = COLORS[input.category];
  const label = CATEGORIES.find((category) => category.value === input.category)?.label ?? "";

  const background = ctx.createLinearGradient(0, 0, 0, HEIGHT);
  background.addColorStop(0, NAVY);
  background.addColorStop(1, "#1e4b77");
  ctx.fillStyle = background;
  ctx.fillRect(0, 0, WIDTH, HEIGHT);

  const avatar = await tryLoad(input.profileImageUrl);
  const headerX = avatar ? 260 : 60;
  if (avatar) {
    ctx.save();
    ctx.beginPath();
    ctx.arc(150, 330, 90, 0, Math.PI * 2);
    ctx.clip();
    ctx.drawImage(avatar, 60, 240, 180, 180);
    ctx.restore();
  }
  ctx.textBaseline = "alphabetic";
  ctx.fillStyle = "#cbd5e1";
  ctx.font = `700 40px ${family}`;
  ctx.fillText(`${label} 스티커북`, headerX, 300);
  ctx.fillStyle = "#ffffff";
  fitText(ctx, `${input.nickname} 님`, WIDTH - headerX - 60, 72, family);
  ctx.fillText(`${input.nickname} 님`, headerX, 390);
  if (input.titleName) {
    ctx.fillStyle = accent;
    fitText(ctx, `대표 칭호 ${input.titleName}`, WIDTH - headerX - 60, 36, family);
    ctx.fillText(`대표 칭호 ${input.titleName}`, headerX, 450);
  }

  const skills = input.skills.filter((skill) => skill.category === input.category).slice(0, 12);
  const stickerImages = await Promise.all(skills.map((skill) => tryLoad(skill.stickerImageUrl)));
  const left = (WIDTH - (COLUMNS * CELL + (COLUMNS - 1) * GAP)) / 2;
  skills.forEach((skill, index) => {
    const level = input.progress.get(skill.code)?.level ?? 0;
    const x = left + (index % COLUMNS) * (CELL + GAP);
    const y = GRID_TOP + Math.floor(index / COLUMNS) * ROW;
    const sx = x + (CELL - STICKER) / 2;
    ctx.globalAlpha = level > 0 ? 1 : 0.28;
    const image = stickerImages[index];
    if (image) {
      ctx.drawImage(image, sx, y, STICKER, STICKER);
    } else {
      // 임시 도트 배지. 모서리를 계단처럼 깎은 사각형에 기술 이름을 넣는다.
      ctx.fillStyle = level > 0 ? accent : "#94a3b8";
      const step = 16;
      ctx.fillRect(sx + step, y, STICKER - step * 2, STICKER);
      ctx.fillRect(sx, y + step, STICKER, STICKER - step * 2);
      ctx.fillStyle = NAVY;
      ctx.textAlign = "center";
      fitText(ctx, skill.name, STICKER - 20, 30, family);
      ctx.fillText(skill.name, x + CELL / 2, y + STICKER / 2 + 10);
      ctx.textAlign = "left";
    }
    ctx.globalAlpha = 1;
    for (let pip = 0; pip < MAX_LEVEL; pip += 1) {
      ctx.fillStyle = pip < level ? accent : "rgba(255,255,255,.2)";
      ctx.fillRect(x + CELL / 2 - 76 + pip * 32, y + STICKER + 14, 24, 12);
    }
  });

  ctx.fillStyle = "#ffffff";
  ctx.font = `700 120px ${family}`;
  ctx.fillText(`${input.totalDays}`, 60, 1600);
  const daysWidth = ctx.measureText(`${input.totalDays}`).width;
  ctx.font = `700 44px ${family}`;
  ctx.fillText("일 연습", 60 + daysWidth + 12, 1600);
  ctx.fillStyle = "#cbd5e1";
  ctx.font = `700 34px ${family}`;
  ctx.fillText(input.titleCount > 0 ? `칭호 ${input.titleCount}개` : "첫 스티커를 모으는 중", 60, 1660);
  ctx.textAlign = "right";
  ctx.fillText(`${new URL(SITE_URL).host}/practice`, WIDTH - 60, 1660);
  ctx.textAlign = "left";

  return canvasToBlob(canvas);
}
