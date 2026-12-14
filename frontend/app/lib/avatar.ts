// 도트 아바타 목록과 브라우저 미리보기 합성. 서버(AvatarComposer)와 같은 규칙을 쓴다.
// 저장된 이미지는 서버가 만들고, 여기서는 옷을 고르는 동안의 미리보기만 그린다.
import catalog from "../../../shared/avatar/items.json";

export const AVATAR_SLOTS = ["SKIN", "HAIR", "FACE", "BEANIE", "GOGGLES", "JACKET", "PANTS", "GLOVES", "BOOTS", "BOARD", "BINDING", "BACKGROUND"] as const;
export type AvatarSlot = (typeof AVATAR_SLOTS)[number];
export type AvatarOutfit = Partial<Record<AvatarSlot, string | null>>;
export type UnlockType = "POST_WRITTEN" | "COMMENT_WRITTEN" | "CARPOOL_POSTED" | "MARKET_TRADE_COMPLETED" | "RESORT_REPORT_WRITTEN";

export interface AvatarItem {
  code: string;
  slot: AvatarSlot;
  name: string;
  unlock: { type: UnlockType; count: number } | null;
  hidden?: boolean;
  // 비니를 썼을 때 쓰는 헤어 변형(.hat.png)이 있으면 true
  hat?: boolean;
}

export const OPTIONAL_SLOTS: AvatarSlot[] = ["BEANIE", "GOGGLES"];

export const SLOT_LABELS: Record<AvatarSlot, string> = {
  SKIN: "피부", HAIR: "헤어", FACE: "얼굴", BEANIE: "비니", GOGGLES: "고글", JACKET: "자켓",
  PANTS: "바지", GLOVES: "장갑", BOOTS: "부츠", BOARD: "데크", BINDING: "바인딩", BACKGROUND: "배경",
};

const UNLOCK_TEXT: Record<UnlockType, (count: number) => string> = {
  POST_WRITTEN: count => `글을 ${count}개 쓰면 열려요`,
  COMMENT_WRITTEN: count => `댓글을 ${count}개 달면 열려요`,
  CARPOOL_POSTED: count => `카풀을 ${count}번 모집하면 열려요`,
  MARKET_TRADE_COMPLETED: count => `중고장터 거래를 ${count}번 완료하면 열려요`,
  RESORT_REPORT_WRITTEN: count => `설질 제보를 ${count}번 하면 열려요`,
};

export const unlockText = (item: AvatarItem) => (item.unlock ? UNLOCK_TEXT[item.unlock.type](item.unlock.count) : "");

const SKIN_ITEMS: AvatarItem[] = catalog.skinTones.map(tone => ({ code: tone.code, slot: "SKIN", name: tone.name, unlock: null }));
export const AVATAR_ITEMS: AvatarItem[] = [...SKIN_ITEMS, ...(catalog.items as AvatarItem[])].filter(item => !item.hidden);
export const DEFAULT_OUTFIT = catalog.defaults as AvatarOutfit;

/** 고를 게 없는 칸은 탭을 숨긴다(필수 칸은 선택지가 2개 이상, 선택 칸은 1개 이상일 때만 보여준다). */
export const VISIBLE_SLOTS = AVATAR_SLOTS.filter(slot => {
  const count = AVATAR_ITEMS.filter(item => item.slot === slot).length;
  return OPTIONAL_SLOTS.includes(slot) ? count > 0 : count > 1;
});

const CHAR_W = catalog.canvas.character[0];
const CHAR_H = catalog.canvas.character[1];
const BG_W = catalog.canvas.background[0];
const BG_H = catalog.canvas.background[1];
const [ANCHOR_X, ANCHOR_Y] = catalog.canvas.anchor;
const [CROP_X, CROP_Y, CROP_W, CROP_H] = catalog.canvas.iconCrop;

const imageCache = new Map<string, Promise<HTMLImageElement>>();
// 목록 버전을 붙여 에셋을 바꾸면 브라우저가 예전 그림을 캐시에서 섞어 쓰지 않게 한다.
export const assetUrl = (code: string) => `/avatar/${code}.png?v=${catalog.version}`;

function loadImage(src: string) {
  let cached = imageCache.get(src);
  if (!cached) {
    cached = new Promise<HTMLImageElement>((resolve, reject) => {
      const image = new Image();
      image.onload = () => resolve(image);
      image.onerror = () => reject(new Error(`아바타 이미지를 불러오지 못했습니다: ${src}`));
      image.src = src;
    });
    imageCache.set(src, cached);
  }
  return cached;
}

const hex = (value: string) => parseInt(value.slice(1), 16);

function recolorSkin(image: HTMLImageElement, skinCode: string) {
  if (catalog.baseSkin.length === 0) return image;
  const tone = catalog.skinTones.find(t => t.code === skinCode) ?? catalog.skinTones[0];
  // 기준 피부색 목록과 톤별 색 목록은 같은 순서다(서버 AvatarComposer와 같은 규칙).
  const swap = new Map(catalog.baseSkin.map((color, i) => [hex(color), hex(tone.colors[i])]));
  const canvas = document.createElement("canvas");
  canvas.width = image.width; canvas.height = image.height;
  const context = canvas.getContext("2d")!;
  context.drawImage(image, 0, 0);
  const data = context.getImageData(0, 0, canvas.width, canvas.height);
  for (let i = 0; i < data.data.length; i += 4) {
    if (data.data[i + 3] === 0) continue;
    const next = swap.get((data.data[i] << 16) | (data.data[i + 1] << 8) | data.data[i + 2]);
    if (next === undefined) continue;
    data.data[i] = next >> 16; data.data[i + 1] = (next >> 8) & 255; data.data[i + 2] = next & 255;
  }
  context.putImageData(data, 0, 0);
  return canvas;
}

async function drawCharacter(outfit: AvatarOutfit) {
  const canvas = document.createElement("canvas");
  canvas.width = CHAR_W; canvas.height = CHAR_H;
  const context = canvas.getContext("2d")!;
  for (const layer of catalog.layers) {
    if (layer === "BACKGROUND") continue;
    if (layer === "BODY") {
      context.drawImage(recolorSkin(await loadImage(assetUrl("body/base")), outfit.SKIN ?? "skin/1"), 0, 0);
      continue;
    }
    let code = outfit[layer as AvatarSlot];
    if (!code) continue;
    if (layer === "HAIR" && outfit.BEANIE && AVATAR_ITEMS.some(item => item.code === code && item.hat)) code += ".hat";
    const image = await loadImage(assetUrl(code));
    context.drawImage(layer === "FACE" ? recolorSkin(image, outfit.SKIN ?? "skin/1") : image, 0, 0);
  }
  return canvas;
}

/** 전신(배경 포함) 미리보기를 target canvas에 정수배로 그린다. */
export async function drawAvatarScene(target: HTMLCanvasElement, outfit: AvatarOutfit) {
  const scene = document.createElement("canvas");
  scene.width = BG_W; scene.height = BG_H;
  const context = scene.getContext("2d")!;
  if (outfit.BACKGROUND) context.drawImage(await loadImage(assetUrl(outfit.BACKGROUND)), 0, 0);
  context.drawImage(await drawCharacter(outfit), ANCHOR_X, ANCHOR_Y);
  target.width = BG_W; target.height = BG_H;
  const out = target.getContext("2d")!;
  out.imageSmoothingEnabled = false;
  out.clearRect(0, 0, BG_W, BG_H);
  out.drawImage(scene, 0, 0);
}

/** 옷 고르기 그리드의 작은 썸네일. 해당 부위를 기본 조합 위에 입혀서 보여준다. */
export async function drawItemThumb(target: HTMLCanvasElement, base: AvatarOutfit, item: AvatarItem) {
  const outfit: AvatarOutfit = { ...base, [item.slot]: item.code };
  // 헤어는 비니에 가려 차이가 안 보이므로 썸네일에서는 비니와 고글을 벗긴다.
  if (item.slot === "HAIR") { outfit.BEANIE = null; outfit.GOGGLES = null; }
  if (item.slot === "BACKGROUND") {
    await drawAvatarScene(target, outfit);
    return;
  }
  const character = await drawCharacter(outfit);
  // 부위가 잘 보이는 영역을 캔버스 비율로 정한다(캔버스 크기가 바뀌어도 그대로 맞는다).
  const region = (x: number, y: number, w: number, h: number) => [x * CHAR_W, y * CHAR_H, w * CHAR_W, h * CHAR_H].map(Math.round);
  // 40x46 격자 기준: 데크는 몸 뒤 왼쪽(x 0..8, y 15..45)에 서 있고, 자켓은 y 29..40, 바지는 y 38..43, 부츠는 y 40..45.
  const focus = item.slot === "PANTS" ? region(0.15, 0.6, 0.7, 0.4)
    : item.slot === "BOOTS" ? region(0.15, 0.74, 0.7, 0.26)
    : item.slot === "BOARD" || item.slot === "BINDING" ? region(0, 0.3, 0.42, 0.7)
    : item.slot === "JACKET" || item.slot === "GLOVES" ? region(0.1, 0.6, 0.8, 0.32)
    // 헤어는 정수리 위 묶음(똥머리)까지 보이게 맨 윗줄부터 자른다.
    : item.slot === "HAIR" ? [CROP_X, 0, CROP_W, CROP_H]
    : [CROP_X, CROP_Y, CROP_W, CROP_H];
  target.width = focus[2]; target.height = focus[3];
  const context = target.getContext("2d")!;
  context.imageSmoothingEnabled = false;
  context.fillStyle = catalog.canvas.iconBackground;
  context.fillRect(0, 0, focus[2], focus[3]);
  context.drawImage(character, -focus[0], -focus[1]);
}

/**
 * 공유 카드: 미리보기 canvas와 닉네임으로 세로 카드 PNG를 만든다. 서버 이미지(CDN)를 canvas에 그리면
 * 교차 출처라 내보낼 수 없어서, 같은 출처의 부위 PNG로 그린 미리보기를 쓴다.
 */
export async function buildShareCard(fullImage: HTMLCanvasElement, nickname: string) {
  const W = 1080, H = 1350;
  const canvas = document.createElement("canvas");
  canvas.width = W; canvas.height = H;
  const context = canvas.getContext("2d")!;
  context.imageSmoothingEnabled = false;
  context.fillStyle = "#0f2942";
  context.fillRect(0, 0, W, H);
  const size = 936;
  context.drawImage(fullImage, (W - size) / 2, 72, size, size);
  context.fillStyle = "#ffffff";
  context.textAlign = "center";
  context.font = "700 64px Pretendard, sans-serif";
  context.fillText(nickname, W / 2, 1128);
  context.font = "500 36px Pretendard, sans-serif";
  context.fillStyle = "#bae6fd";
  context.fillText("눈팅에서 꾸민 내 스키장 아바타", W / 2, 1196);
  context.font = "600 32px Pretendard, sans-serif";
  context.fillStyle = "#94a3b8";
  context.fillText("snowthing", W / 2, 1272);
  return new Promise<Blob>((resolve, reject) => canvas.toBlob(blob => (blob ? resolve(blob) : reject(new Error("카드 이미지를 만들지 못했습니다."))), "image/png"));
}
