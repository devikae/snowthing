"""도트 아바타 기준 세트 생성기.

tools/avatar/layers/*.png(draft-layers.html에서 export_layers.mjs로 뽑은 80x100 기준 레이어)를 읽어
색 조합 변형을 팔레트 치환으로 만들고, shared/avatar/ 아래에 부위 PNG와 items.json, 기본 아이콘을 쓴다.
레이어는 투명 또는 불투명 픽셀만 있고 색이 정확히 고정돼 있어서 hex 단위로 바꿔 끼울 수 있다.

실행: python tools/avatar/build_base_set.py
"""

from __future__ import annotations

import json
import shutil
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
LAYERS = Path(__file__).resolve().parent / "layers"
OUT = ROOT / "shared" / "avatar"
CATALOG_VERSION = 2

CANVAS = {
    "character": [80, 100],
    "background": [120, 120],
    "anchor": [20, 16],
    "scale": 4,
    "iconCrop": [10, 2, 48, 48],
    "iconBackground": "#cfe6f5",
}
LAYER_ORDER = ["BACKGROUND", "BOARD", "PANTS", "BOOTS", "JACKET", "GLOVES", "BODY", "FACE", "HAIR", "BEANIE", "GOGGLES"]

# 몸과 얼굴 레이어의 피부 기준색. 톤별 colors는 같은 순서(밝은 면, 중간, 그림자, 볼, 코).
BASE_SKIN = ["#ffe4d6", "#f6cdbd", "#f2c2ae", "#ff9fa8", "#e3a596"]
SKIN_TONES = [
    {"code": "skin/1", "name": "밝은 톤", "colors": BASE_SKIN},
    {"code": "skin/2", "name": "웜 톤", "colors": ["#f7d0b2", "#ebb898", "#e2a98f", "#f39a92", "#d6957f"]},
    {"code": "skin/3", "name": "구릿빛", "colors": ["#e0ac86", "#cc946e", "#c4886a", "#e48a7c", "#b97a62"]},
    {"code": "skin/4", "name": "짙은 톤", "colors": ["#a8704f", "#93603f", "#8a5839", "#c0675c", "#7a4a30"]},
]


def variants(base: list[str], table: dict[str, tuple[str, list[str] | None]]):
    """{코드: (이름, 바꿀 색 목록 또는 None=원본)} -> [(코드, 이름, {원본색: 새색})]"""
    out = []
    for code, (name, colors) in table.items():
        out.append((code, name, {} if colors is None else dict(zip(base, colors))))
    return out


HAIR_BASE = ["#33283b", "#5b4a66", "#6c5a78"]
HAIR_COLORS = {
    "black": ("검정", None),
    "brown": ("갈색", ["#5a3a2c", "#7d5646", "#9a7060"]),
    "blonde": ("금발", ["#c99a4a", "#e3bb6e", "#f2d58e"]),
    "pink": ("핑크", ["#d9789e", "#ee9dbb", "#f7c0d4"]),
}
BEANIE_BASE = ["#f4ece0", "#fffaf2", "#e1d5c3", "#e4d8c6", "#c9b9a2"]
BEANIES = {
    "beanie/cream": ("크림 골지 비니", None),
    "beanie/charcoal": ("차콜 골지 비니", ["#5c6270", "#7d8494", "#454a56", "#4d525e", "#3a3e48"]),
    "beanie/pink": ("핑크 골지 비니", ["#ffb3c9", "#ffd1de", "#e88aa8", "#f29cb8", "#c96d8a"]),
    "beanie/mustard": ("머스타드 골지 비니", ["#e8b54a", "#f5cf78", "#c9952f", "#d6a23d", "#a87a22"]),
}
GOGGLE_BASE = ["#ff9a7a", "#ffe08a", "#b57ce8"]
GOGGLES = {
    "goggles/sunset-mirror": ("선셋 미러 고글", None),
    "goggles/ice-mirror": ("아이스 미러 고글", ["#7cc8f2", "#d6f3ff", "#5a8fe6"]),
    "goggles/smoke": ("스모크 고글", ["#5e5a6b", "#8d8a99", "#45414f"]),
}
JACKET_BASE = ["#9edbcc", "#bde9de", "#79c2b2", "#fff4e2", "#f07c7c"]
JACKETS = {
    "jacket/retro-band-mint": ("레트로 밴드 자켓 민트", None),
    "jacket/retro-band-black": ("레트로 밴드 자켓 블랙", ["#3a3b44", "#55576a", "#26272d", "#ff9248", "#fff4e2"]),
    "jacket/retro-band-lavender": ("레트로 밴드 자켓 라벤더", ["#b3a6e6", "#cfc6f3", "#8f80cc", "#fff2a8", "#ff8fb1"]),
    "jacket/retro-band-red": ("레트로 밴드 자켓 레드", ["#e2545b", "#f07a7f", "#b83c44", "#f4ecd8", "#2c3e66"]),
}
PANTS_BASE = ["#3e4c7e", "#53639a", "#2b3560"]
PANTS = {
    "pants/baggy-navy": ("배기 팬츠 네이비", None),
    "pants/baggy-khaki": ("배기 팬츠 카키", ["#8a8460", "#a8a27c", "#6b6648"]),
    "pants/baggy-white": ("배기 팬츠 화이트", ["#efebe2", "#fbf9f4", "#cfc7b6"]),
    "pants/baggy-black": ("배기 팬츠 블랙", ["#34343c", "#4b4b56", "#22222a"]),
}
GLOVE_BASE = ["#f07c7c", "#ffb0a8"]
GLOVES = {
    "gloves/coral": ("코랄 장갑", None),
    "gloves/black": ("블랙 장갑", ["#2f2b3a", "#4c465a"]),
    "gloves/mustard": ("머스타드 장갑", ["#e0a93a", "#f5cf78"]),
}
BOOT_BASE = ["#f5f3f6", "#c4c0cc"]
BOOTS = {
    "boots/white": ("화이트 부츠", None),
    "boots/brown": ("브라운 부츠", ["#8a5d43", "#5e3d2c"]),
    "boots/black": ("블랙 부츠", ["#3a3a42", "#24242b"]),
}
BOARD_BASE = ["#f7efe2", "#e86a6a", "#ffd36b", "#3e4c7e", "#8fd3c4"]
BOARDS = {
    "board/sun-mountain": ("해와 산 보드", None),
    "board/night-stripe": ("나이트 스트라이프 보드", ["#2f3040", "#ffd36b", "#ff7a80", "#f4ecd8", "#ff9248"]),
    "board/mint-pink": ("민트 핑크 보드", ["#bfeee0", "#ff8fb1", "#fff2a8", "#e06b92", "#7a6bbd"]),
}
MORNING = ["#8fcaf0", "#b3dbf6", "#d6ecfa", "#f3e6f0", "#fde3cc", "#fff6d6", "#a9bfdf", "#f4f8fd", "#7f9cc6", "#e6eef8", "#f8fbff", "#d6e3f0"]
SLOPES = {
    "background/morning-slope": ("아침 슬로프", None),
    "background/sunset-slope": ("저녁 노을 슬로프", ["#3b2f6b", "#6c4489", "#c4628a", "#f0907e", "#ffc98e", "#ffb36b", "#6a5694", "#e6bfd4", "#43386d", "#e8cbd6", "#f8e3e6", "#dcbccb"]),
    "background/night-slope": ("야간 슬로프", ["#0c1029", "#141b42", "#1f2a5c", "#2c3a72", "#3a4884", "#f3f0d8", "#232c58", "#55659a", "#18203f", "#a3b5e2", "#bccbf0", "#8fa2d4"]),
}
SOLID = ["#cfe6f5", "#e8f4fb", "#b2d3e8"]
SOLIDS = {
    "background/solid-sky": ("단색 하늘", None),
    "background/solid-mint": ("단색 민트", ["#cdeee2", "#e6f8f1", "#acd9c8"]),
    "background/solid-peach": ("단색 피치", ["#fbe0d2", "#fff0e8", "#eec2ad"]),
}

# 해금 조건 초안. 나머지는 무료.
UNLOCKS = {
    "beanie/mustard": {"type": "POST_WRITTEN", "count": 1},
    "gloves/mustard": {"type": "COMMENT_WRITTEN", "count": 10},
    "jacket/retro-band-black": {"type": "CARPOOL_POSTED", "count": 3},
    "board/mint-pink": {"type": "MARKET_TRADE_COMPLETED", "count": 1},
}

DEFAULTS = {
    "SKIN": "skin/1", "HAIR": "hair/long-black", "FACE": "face/smile", "BEANIE": "beanie/cream",
    "GOGGLES": "goggles/sunset-mirror", "JACKET": "jacket/retro-band-mint", "PANTS": "pants/baggy-navy",
    "GLOVES": "gloves/coral", "BOOTS": "boots/white", "BOARD": "board/sun-mountain",
    "BACKGROUND": "background/solid-sky",
}


def rgb(color: str) -> tuple[int, int, int]:
    color = color.lstrip("#")
    return int(color[0:2], 16), int(color[2:4], 16), int(color[4:6], 16)


def recolor(source: Image.Image, mapping: dict[str, str]) -> Image.Image:
    if not mapping:
        return source.copy()
    table = {rgb(a): rgb(b) for a, b in mapping.items()}
    img = source.copy()
    px = img.load()
    for y in range(img.height):
        for x in range(img.width):
            r, g, b, a = px[x, y]
            if a and (r, g, b) in table:
                px[x, y] = (*table[(r, g, b)], a)
    return img


def layer(name: str) -> Image.Image:
    return Image.open(LAYERS / f"{name}.png").convert("RGBA")


def main():
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)
    items = []

    def save(code: str, slot: str, name: str, img: Image.Image):
        path = OUT / f"{code}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path, optimize=True)
        items.append({"code": code, "slot": slot, "name": name, "unlock": UNLOCKS.get(code)})

    (OUT / "body").mkdir()
    layer("body").save(OUT / "body" / "base.png", optimize=True)

    for code, name, source in (("face/smile", "방긋", "face"), ("face/grin", "활짝", "face_grin"), ("face/wink", "윙크", "face_wink")):
        save(code, "FACE", name, layer(source))

    for style, label, source in (("long", "긴 머리", "hair"), ("short", "짧은 머리", "hair_short")):
        for key, name, mapping in variants(HAIR_BASE, HAIR_COLORS):
            code = f"hair/{style}-{key}"
            img = recolor(layer(source), mapping)
            save(code, "HAIR", f"{label} {name}", img)
            # 비니가 머리 윗부분을 모두 덮으므로 비니 아래 변형은 같은 그림이다.
            img.save(OUT / f"{code}.hat.png", optimize=True)

    for table, base, slot, source in (
        (BEANIES, BEANIE_BASE, "BEANIE", "beanie"),
        (GOGGLES, GOGGLE_BASE, "GOGGLES", "goggles"),
        (JACKETS, JACKET_BASE, "JACKET", "jacket"),
        (PANTS, PANTS_BASE, "PANTS", "pants"),
        (GLOVES, GLOVE_BASE, "GLOVES", "gloves"),
        (BOOTS, BOOT_BASE, "BOOTS", "boots"),
        (BOARDS, BOARD_BASE, "BOARD", "board"),
        (SOLIDS, SOLID, "BACKGROUND", "bg_solid"),
        (SLOPES, MORNING, "BACKGROUND", "bg_morning"),
    ):
        for code, name, mapping in variants(base, table):
            save(code, slot, name, recolor(layer(source), mapping))

    catalog = {
        "version": CATALOG_VERSION,
        "canvas": CANVAS,
        "layers": LAYER_ORDER,
        "outline": "#2a1f2e",
        "baseSkin": BASE_SKIN,
        "skinTones": SKIN_TONES,
        "defaults": DEFAULTS,
        "items": items,
    }
    (OUT / "items.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    write_default_icon()
    print(f"{len(items)} items -> {OUT}")


def write_default_icon():
    """기본 착용 조합의 얼굴 아이콘. 사진도 아바타도 없는 회원에게 보여준다."""
    w, h = CANVAS["character"]
    char = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    for slot in LAYER_ORDER:
        if slot == "BACKGROUND":
            continue
        if slot == "BODY":
            path = OUT / "body" / "base.png"
        elif slot == "HAIR":
            path = OUT / f"{DEFAULTS['HAIR']}.hat.png"
        else:
            path = OUT / f"{DEFAULTS[slot]}.png"
        char.alpha_composite(Image.open(path).convert("RGBA"))
    x, y, cw, ch = CANVAS["iconCrop"]
    icon = Image.new("RGBA", (cw, ch), (*rgb(CANVAS["iconBackground"]), 255))
    icon.alpha_composite(char.crop((x, y, x + cw, y + ch)))
    icon.resize((cw * 4, ch * 4), Image.NEAREST).save(OUT / "default-icon.png", optimize=True)


if __name__ == "__main__":
    main()
