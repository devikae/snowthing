"""도트 아바타 스타터 키트를 shared/avatar로 가져온다.

키트(512x512 RGBA 레이어, 도트 1칸 = 3x3px, 모든 레이어 같은 좌표계)의 파일을 칸별 코드로 복사하고,
같은 도트 밀도의 배경을 만들고, items.json과 기본 아이콘을 쓴다.

실행: python tools/avatar/import_kit.py "<키트 폴더>"
"""

from __future__ import annotations

import json
import math
import shutil
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "shared" / "avatar"
CATALOG_VERSION = 3
SIZE = 512
DOT = 3  # 키트 도트 1칸 크기(px)

CANVAS = {
    "character": [SIZE, SIZE],
    "background": [SIZE, SIZE],
    "anchor": [0, 0],
    "scale": 1,
    "iconCrop": [150, 40, 240, 240],
    "iconBackground": "#cfe6f5",
}
# 키트 README의 겹치는 순서(아래에서 위). 데크와 바인딩이 캐릭터 앞에 온다.
LAYER_ORDER = ["BACKGROUND", "BODY", "FACE", "HAIR", "BEANIE", "PANTS", "BOOTS", "JACKET", "GLOVES", "BOARD", "BINDING"]

# 키트 폴더 -> (칸, 코드 접두어, 파일 접두어)
FOLDERS = {
    "02_face": ("FACE", "face", "face_"),
    "03_hair": ("HAIR", "hair", "hair_"),
    "04_headgear": ("BEANIE", "beanie", "hat_"),
    "05_top": ("JACKET", "jacket", "top_"),
    "06_bottom": ("PANTS", "pants", "bot_"),
    "07_gloves": ("GLOVES", "gloves", "glove_"),
    "08_boots": ("BOOTS", "boots", "boot_"),
    "09_deck": ("BOARD", "board", "deck_"),
    "10_binding": ("BINDING", "binding", "bind_"),
}

NAMES = {
    "face/cool": "시크", "face/simple": "기본", "face/sleepy": "졸림", "face/wink": "윙크",
    "hair/bob-ash": "애쉬 단발", "hair/long-black": "검정 긴 머리", "hair/brown": "갈색 머리", "hair/messy-black": "검정 덮은 머리",
    "beanie/686-kanji-limestone": "686 라임스톤 비니", "beanie/burton-olive-beanie": "버튼 올리브 비니",
    "beanie/coal-black-beanie": "콜 블랙 비니", "beanie/goggles-beanie": "고글 비니",
    "jacket/686-limestone": "686 라임스톤 자켓", "jacket/burton-ak-olive": "버튼 AK 올리브 자켓",
    "jacket/dimito-navy": "디미토 네이비 아노락", "jacket/volcom-orange": "볼컴 오렌지 자켓",
    "pants/686-limestone-bib": "686 라임스톤 빕", "pants/burton-khaki": "버튼 카키 팬츠",
    "pants/dimito-black-cargo": "디미토 블랙 카고", "pants/romp-cream-wide": "롬프 크림 와이드",
    "gloves/686-limestone-mitt": "686 라임스톤 미튼", "gloves/burton-black-mitt": "버튼 블랙 미튼",
    "gloves/hellow-cream-mitt": "헬로우 크림 미튼",
    "boots/burton-blue-black": "버튼 블루 블랙 부츠", "boots/deeluxe-cream-tan": "디럭스 크림 탄 부츠",
    "boots/k2-black-white": "K2 블랙 화이트 부츠",
    "board/burton-custom": "버튼 커스텀", "board/capita-doa": "캐피타 DOA", "board/jones-mountain": "존스 마운틴",
    "board/sg-force": "SG 포스",
    "binding/black": "블랙 바인딩", "binding/blue": "블루 바인딩", "binding/white": "화이트 바인딩",
}

# 해금 조건 초안. 나머지는 무료.
UNLOCKS = {
    "beanie/goggles-beanie": {"type": "POST_WRITTEN", "count": 1},
    "gloves/hellow-cream-mitt": {"type": "COMMENT_WRITTEN", "count": 10},
    "jacket/volcom-orange": {"type": "CARPOOL_POSTED", "count": 3},
    "board/capita-doa": {"type": "MARKET_TRADE_COMPLETED", "count": 1},
}

DEFAULTS = {
    "SKIN": "skin/1", "HAIR": "hair/messy-black", "FACE": "face/simple", "BEANIE": "beanie/686-kanji-limestone",
    "JACKET": "jacket/686-limestone", "PANTS": "pants/686-limestone-bib", "GLOVES": "gloves/686-limestone-mitt",
    "BOOTS": "boots/burton-blue-black", "BOARD": "board/burton-custom", "BINDING": "binding/black",
    "BACKGROUND": "background/solid-sky",
}


def hexrgb(color: str):
    color = color.lstrip("#")
    return int(color[0:2], 16), int(color[2:4], 16), int(color[4:6], 16), 255


# ---------------------------------------------------------------- 배경 (도트 3px 밀도)

BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]
N = math.ceil(SIZE / DOT)  # 171칸


def upscale(small: Image.Image) -> Image.Image:
    return small.resize((N * DOT, N * DOT), Image.NEAREST).crop((0, 0, SIZE, SIZE))


def solid(base: str, flake: str, shade: str) -> Image.Image:
    img = Image.new("RGBA", (N, N), hexrgb(base))
    px = img.load()
    for y in range(6, N, 16):
        for x in range(4 if (y // 16) % 2 else 12, N, 18):
            for dx, dy in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
                px[x + dx, y + dy] = hexrgb(flake)
    for x in range(N):
        d = abs(x - 88) / 50
        if d < 1:
            px[x, 158] = hexrgb(shade)
            if d < 0.7:
                px[x, 157] = hexrgb(shade)
    return upscale(img)


def slope(sky: list[str], sun: str, far: str, cap: str, near: str, snow: str, snow_s: str, shade: str, moon=False) -> Image.Image:
    img = Image.new("RGBA", (N, N))
    px = img.load()
    top = 100
    for y in range(top):
        t = y / top * (len(sky) - 1)
        i = min(int(t), len(sky) - 2)
        f = t - i
        for x in range(N):
            px[x, y] = hexrgb(sky[i + 1] if f * 16 > BAYER[y % 4][x % 4] else sky[i])
    cx, cy, r = 138, 26, 10
    for y in range(cy - r, cy + r + 1):
        for x in range(cx - r, cx + r + 1):
            if (x - cx) ** 2 + (y - cy) ** 2 <= r * r:
                inside_cut = moon and (x - cx - 4) ** 2 + (y - cy + 3) ** 2 <= (r - 2) ** 2
                if not inside_cut:
                    px[x, y] = hexrgb(sun)
    peaks = [(20, 56), (70, 40), (128, 52), (170, 46)]
    for x in range(N):
        h = min(py + abs(x - pk) * 0.9 for pk, py in peaks)
        h = int(h)
        for y in range(h, top + 30):
            px[x, y] = hexrgb(cap if y < h + 4 and y < 64 else far)
    for x in range(N):
        h = int(92 + math.sin(x * 0.06) * 4)
        for y in range(h, top + 30):
            px[x, y] = hexrgb(near)
    for y in range(110, N):
        for x in range(N):
            px[x, y] = hexrgb(snow_s if y % 4 == 0 and (x + y) % 6 else snow)
    for x in range(N):
        d = abs(x - 88) / 50
        if d < 1:
            px[x, 158] = hexrgb(shade)
            if d < 0.7:
                px[x, 157] = hexrgb(shade)
    return upscale(img)


BACKGROUNDS = {
    "background/solid-sky": ("단색 하늘", lambda: solid("#cfe6f5", "#e8f4fb", "#b2d3e8")),
    "background/solid-mint": ("단색 민트", lambda: solid("#cdeee2", "#e6f8f1", "#acd9c8")),
    "background/solid-peach": ("단색 피치", lambda: solid("#fbe0d2", "#fff0e8", "#eec2ad")),
    "background/morning-slope": ("아침 슬로프", lambda: slope(
        ["#8fcaf0", "#b3dbf6", "#d6ecfa", "#f3e6f0", "#fde3cc"], "#fff6d6", "#a9bfdf", "#f4f8fd", "#7f9cc6", "#f8fbff", "#e6eef8", "#d6e3f0")),
    "background/sunset-slope": ("저녁 노을 슬로프", lambda: slope(
        ["#3b2f6b", "#6c4489", "#c4628a", "#f0907e", "#ffc98e"], "#ffb36b", "#6a5694", "#e6bfd4", "#43386d", "#f8e3e6", "#e8cbd6", "#dcbccb")),
    "background/night-slope": ("야간 슬로프", lambda: slope(
        ["#0c1029", "#141b42", "#1f2a5c", "#2c3a72", "#3a4884"], "#f3f0d8", "#232c58", "#55659a", "#18203f", "#bccbf0", "#a3b5e2", "#8fa2d4", moon=True)),
}


def main(kit: Path):
    if not (kit / "01_base" / "base_body.png").exists():
        sys.exit(f"키트 폴더가 아닙니다: {kit}")
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)
    items = []

    (OUT / "body").mkdir()
    shutil.copyfile(kit / "01_base" / "base_body.png", OUT / "body" / "base.png")

    for folder, (slot, prefix, file_prefix) in FOLDERS.items():
        for src in sorted((kit / folder).glob("*.png")):
            key = src.stem.removeprefix(file_prefix).replace("_", "-")
            if slot == "HAIR":
                key = key.removeprefix("m-").removeprefix("f-")
            code = f"{prefix}/{key}"
            dest = OUT / f"{code}.png"
            dest.parent.mkdir(parents=True, exist_ok=True)
            shutil.copyfile(src, dest)
            items.append({"code": code, "slot": slot, "name": NAMES.get(code, key), "unlock": UNLOCKS.get(code)})

    for code, (name, make) in BACKGROUNDS.items():
        dest = OUT / f"{code}.png"
        dest.parent.mkdir(parents=True, exist_ok=True)
        make().save(dest, optimize=True)
        items.append({"code": code, "slot": "BACKGROUND", "name": name, "unlock": None})

    codes = {item["code"] for item in items}
    missing = [c for c in [*DEFAULTS.values(), *UNLOCKS] if c not in codes and not c.startswith("skin/")]
    if missing:
        sys.exit(f"목록에 없는 코드: {missing}")

    catalog = {
        "version": CATALOG_VERSION,
        "canvas": CANVAS,
        "layers": LAYER_ORDER,
        # 키트는 피부톤 변형이 없어 기준색 치환을 쓰지 않는다.
        "baseSkin": [],
        "skinTones": [{"code": "skin/1", "name": "기본", "colors": []}],
        "defaults": DEFAULTS,
        "items": items,
    }
    (OUT / "items.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    write_default_icon()
    print(f"{len(items)} items -> {OUT}")


def write_default_icon():
    """기본 착용 조합의 얼굴 아이콘. 사진도 아바타도 없는 회원에게 보여준다."""
    char = Image.new("RGBA", (SIZE, SIZE), (0, 0, 0, 0))
    for slot in LAYER_ORDER:
        if slot == "BACKGROUND":
            continue
        path = OUT / "body" / "base.png" if slot == "BODY" else OUT / f"{DEFAULTS[slot]}.png"
        char.alpha_composite(Image.open(path).convert("RGBA"))
    x, y, w, h = CANVAS["iconCrop"]
    icon = Image.new("RGBA", (w, h), hexrgb(CANVAS["iconBackground"]))
    icon.alpha_composite(char.crop((x, y, x + w, y + h)))
    icon.save(OUT / "default-icon.png", optimize=True)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        sys.exit("사용법: python tools/avatar/import_kit.py <키트 폴더>")
    main(Path(sys.argv[1]))
