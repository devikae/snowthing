"""도트 아바타 에셋 생성기 (IKA-97, C 스티커 마스코트 그림체).

모양은 art/*.py에 글자 격자로 한 칸씩 직접 찍어 두었고, 여기서는 격자마다 색 조합(역할 글자 -> 색)을 넣어
shared/avatar의 부위 PNG와 items.json을 만든다. 색만 바꾼 변형은 같은 격자에 다른 색 조합을 넣은 것이다.
데크만 실제 상품 사진을 도트로 줄여 데크 틀(art/outfit.DECK) 안에 넣는다(tools/avatar/deck_refs, 커밋하지 않음).

실행: python tools/avatar/build_items.py
  deck_refs가 없으면 이미 있는 데크 PNG를 그대로 둔다.
"""
from __future__ import annotations

import json
import shutil
import sys
from pathlib import Path

from PIL import Image

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))
import stamp  # noqa: E402
from art import background, body, hair, outfit  # noqa: E402

ROOT = HERE.parents[1]
OUT = ROOT / "shared" / "avatar"
DECK_REFS = HERE / "deck_refs"
CATALOG_VERSION = 6

# 캐릭터 40x46을 48x48 배경의 (4, 1)에 놓고 6배로 키운다(전신 288x288). 아이콘은 머리 32x32를 잘라 192x192.
CANVAS = {"character": [stamp.W, stamp.H], "background": [48, 48], "anchor": [4, 1], "scale": 6,
          "iconCrop": [4, 2, 32, 32], "iconBackground": "#cfe6f5"}
# 데크와 바인딩은 몸 뒤에 세워 둔다. 머리는 비니 아래, 고글은 비니(또는 이마) 위, 바지 밑단은 부츠 위, 장갑은 자켓 소매 위.
LAYER_ORDER = ["BACKGROUND", "BOARD", "BINDING", "BODY", "FACE", "HAIR", "BEANIE", "GOGGLES", "BOOTS", "PANTS", "JACKET", "GLOVES"]

# ---------------------------------------------------------------- 피부와 얼굴
# 피부톤은 기준색 4개(외곽선, 피부, 그림자, 볼)를 같은 순서의 톤별 색으로 바꿔 끼운다.
SKIN_ROLES = ["x", "s", "S", "b"]
SKIN_TONES = [
    ("skin/1", "밝은 톤", ["#7a3b34", "#ffdcc2", "#f2a990", "#ff8a8a"]),
    ("skin/2", "웜 톤", ["#763a2c", "#f5c5a0", "#e09578", "#f47c74"]),
    ("skin/3", "구릿빛", ["#5f2f22", "#d69e72", "#b67552", "#df6f5c"]),
    ("skin/4", "짙은 톤", ["#3e2119", "#9a6646", "#7a4b32", "#c25a4c"]),
]
BASE_SKIN = dict(zip(SKIN_ROLES, SKIN_TONES[0][2]))
BODY_COLORS = {**BASE_SKIN, "e": "#2b1f3a", "y": "#6a4a50", "w": "#ffffff", "n": "#8370a0", "g": "#c8cce6", "q": "#1d2244", "p": "#3f4f8c"}
FACES = [("simple", "기본"), ("smile", "웃는 얼굴"), ("wink", "윙크"), ("cool", "시크한 얼굴")]

# ---------------------------------------------------------------- 머리 (모양 6 x 색 3)
HAIR_SHAPES = [("messy", "덮은 머리"), ("part", "쉼표 가르마"), ("buzz", "투블럭"),
               ("bob", "일자 단발"), ("long", "긴 생머리"), ("bun", "똥머리")]
HAIR_COLORS = [
    ("black", "검정", {"k": "#2a2138", "d": "#3a2e4e", "K": "#4b3d60", "n": "#8370a0"}),
    ("brown", "갈색", {"k": "#4a2618", "d": "#62391f", "K": "#7d4a2c", "n": "#b9794a"}),
    ("ash", "애쉬", {"k": "#4c4752", "d": "#6e6776", "K": "#8f8796", "n": "#c9c1cc"}),
]


def mix(c1, c2, t):
    """두 색을 t 비율로 섞은 색. 밝은 면, 니트 그림자 색을 고를 때만 쓴다(모양은 격자가 정한다)."""
    a, b = stamp.hexrgb(c1), stamp.hexrgb(c2)
    return "#%02x%02x%02x" % tuple(round(x + (y - x) * t) for x, y in zip(a, b))


def wear(m, d, o, a=None, A=None, z=None, l=None):
    """옷 색 조합. 포인트색과 지퍼색이 없는 옷은 본색을 쓰고, 밝은 면은 본색을 흰색 쪽으로 30% 섞는다."""
    return {"m": m, "d": d, "o": o, "a": a or m, "A": A or d, "z": z or m, "l": l or mix(m, "#ffffff", 0.3)}


# ---------------------------------------------------------------- 자켓 (틀, 코드, 이름, 색)
JACKETS = [
    ("puffer", "coral", "코랄 패딩 자켓", wear("#ff7a66", "#d9504a", "#8c2638", z="#ffffff")),
    ("puffer", "navy", "네이비 패딩 자켓", wear("#3d4f8f", "#2b3a6e", "#141c3d", z="#e9ecf5")),
    ("puffer", "mustard", "머스터드 패딩 자켓", wear("#f2b43c", "#cf8a22", "#7a4a12", z="#fff4d6")),
    ("puffer", "black", "블랙 패딩 자켓", wear("#3a3a44", "#26262e", "#101014", z="#c8c8d0")),
    ("anorak", "olive", "올리브 아노락", wear("#7c8a4a", "#5c6834", "#2e3418", "#e8dcb8", "#c2b48c", "#e8dcb8")),
    ("anorak", "lavender", "라벤더 아노락", wear("#b9a2e0", "#957cc4", "#4a3a72", "#fff1c9", "#e0cfa0", "#fff1c9")),
    ("anorak", "orange", "오렌지 아노락", wear("#ff8a3d", "#e06420", "#7a2e0c", "#2f3f7a", "#1f2a55", "#2f3f7a")),
    ("long", "charcoal", "차콜 롱 자켓", wear("#4a4f5a", "#363a44", "#16181e", z="#9aa0ac")),
    ("long", "beige", "베이지 롱 자켓", wear("#c9b48c", "#a8936a", "#5a4a2c", z="#f2ead6")),
    ("long", "sky", "스카이 롱 자켓", wear("#8cc4ec", "#64a2d4", "#24527a", z="#ffffff")),
    ("ski", "red", "레드 스키 자켓", wear("#e2343c", "#b31f2a", "#5c0c14", "#ffffff", "#d6d8e0", "#8c1822")),
    ("ski", "white", "화이트 스키 자켓", wear("#f2f4f8", "#c9cfdc", "#4a5068", "#2f6fd8", "#1f4ea6", "#aab2c4")),
    ("ski", "black", "블랙 스키 자켓", wear("#2a2a32", "#1a1a20", "#0a0a0e", "#e0b040", "#b88a20", "#4a4a56")),
]

PANTS = [
    ("straight", "navy", "네이비 일자 팬츠", wear("#3f4f8c", "#2f3c6e", "#1d2244")),
    ("straight", "black", "블랙 일자 팬츠", wear("#33333b", "#24242a", "#101014")),
    ("straight", "cream", "크림 일자 팬츠", wear("#e8dfc8", "#cbbf9f", "#6a5c40")),
    ("wide", "khaki", "카키 와이드 팬츠", wear("#a89a6c", "#8a7c50", "#3e3620")),
    ("wide", "charcoal", "차콜 와이드 팬츠", wear("#555a64", "#40444c", "#1a1c22")),
    ("wide", "denim", "데님 와이드 팬츠", wear("#8fa6c4", "#6f86a6", "#2e3e58")),
    ("cargo", "olive", "올리브 카고 팬츠", wear("#6f7a45", "#555e32", "#252a12")),
    ("cargo", "beige", "베이지 카고 팬츠", wear("#d2bf98", "#b4a076", "#5a4a2c")),
    ("cargo", "black", "블랙 카고 팬츠", wear("#2e2e34", "#202026", "#0c0c10")),
    ("ski", "black", "블랙 스키 팬츠", wear("#2a2a32", "#1c1c22", "#0a0a0e", "#e2343c")),
    ("ski", "navy", "네이비 스키 팬츠", wear("#25305e", "#1a2246", "#0a0e22", "#ffffff")),
    ("ski", "white", "화이트 스키 팬츠", wear("#eef0f6", "#c8cedc", "#4a5068", "#2f6fd8")),
]

BOOTS = [
    ("snowboard", "white", "화이트 스노보드 부츠", wear("#f4f4f6", "#cfd2dc", "#3a3e52", "#3a7ad8")),
    ("snowboard", "black", "블랙 스노보드 부츠", wear("#33333a", "#22222a", "#0c0c10", "#e0b040")),
    ("snowboard", "tan", "탄 스노보드 부츠", wear("#c99a62", "#a67a48", "#4a3018", "#2a2a2a")),
    ("snowboard", "gray", "그레이 스노보드 부츠", wear("#9aa0ac", "#7a808c", "#2e323c", "#f2f2f2")),
    ("ski", "white", "화이트 스키 부츠", wear("#f4f4f6", "#cfd2dc", "#3a3e52", "#2f6fd8")),
    ("ski", "black", "블랙 스키 부츠", wear("#2e2e36", "#1e1e24", "#0a0a0e", "#e2343c")),
    ("ski", "red", "레드 스키 부츠", wear("#e2343c", "#b31f2a", "#5c0c14", "#2a2a32")),
]

GLOVES = [
    ("mitt", "mint", "민트 벙어리 장갑", wear("#86e3c8", "#5cc2a6", "#2a6e66", "#2f8f86")),
    ("mitt", "mustard", "머스터드 벙어리 장갑", wear("#f2b43c", "#cf8a22", "#7a4a12", "#a8681a")),
    ("mitt", "black", "블랙 벙어리 장갑", wear("#3a3a44", "#26262e", "#101014", "#6a6a78")),
    ("mitt", "pink", "핑크 벙어리 장갑", wear("#f6a0c0", "#e07aa0", "#8a3058", "#ffffff")),
    ("glove", "brown", "브라운 가죽 장갑", wear("#b07a44", "#8c5a2c", "#44280e", "#2a2018")),
    ("glove", "black", "블랙 장갑", wear("#2e2e34", "#1e1e22", "#0a0a0e", "#e2343c")),
    ("glove", "gray", "그레이 장갑", wear("#a0a6b2", "#80868f", "#33373e", "#2f6fd8")),
    ("glove", "white", "화이트 장갑", wear("#f2f2f4", "#cfd2dc", "#4a5068", "#9aa0ac")),
]


def knit(m, o, h, **extra):
    return {"m": m, "o": o, "h": h, "d": mix(m, o, 0.45), **extra}


BEANIES = [
    ("cuff", "mint", "민트 비니", knit("#86e3c8", "#2f8f86", "#ffffff")),
    ("cuff", "mustard", "머스터드 비니", knit("#f2b43c", "#a8681a", "#fff2c2")),
    ("cuff", "burgundy", "버건디 비니", knit("#a83a4a", "#5c1622", "#e08a96")),
    ("cuff", "black", "블랙 비니", knit("#3a3a44", "#16161c", "#7a7a88")),
    ("pompom", "cream", "크림 방울 비니", knit("#efe6d2", "#8a7a5a", "#ffffff", c="#ffffff", C="#b0a890")),
    ("pompom", "red", "레드 방울 비니", knit("#e2343c", "#7a1018", "#ff9a9a", c="#ffffff", C="#b8b8c4")),
    ("pompom", "navy", "네이비 방울 비니", knit("#3d4f8f", "#18204a", "#8a9ad8", c="#f2b43c", C="#a8681a")),
    ("fisherman", "orange", "오렌지 피셔맨 비니", knit("#ff8a3d", "#a84a10", "#ffd0a8")),
    ("fisherman", "gray", "그레이 피셔맨 비니", knit("#9aa0ac", "#4a4e58", "#e0e4ea")),
    ("fisherman", "green", "그린 피셔맨 비니", knit("#4a8a5a", "#1e4a2a", "#9ad0a8")),
    ("cuff", "white", "화이트 비니", knit("#f2f2f4", "#6a7088", "#ffffff")),
]

# 고글은 비니를 썼으면 접단 위에, 안 썼으면 이마 위 앞머리에 걸친다.
GOGGLES = [
    ("goggle", "orange", "오렌지 미러 고글", {"f": "#f2f2f4", "l": "#ff8a3d", "L": "#ffd27a", "D": "#c2501c", "s": "#e2343c"}),
    ("goggle", "purple", "퍼플 미러 고글", {"f": "#2a2a32", "l": "#8a5fd8", "L": "#d0b8ff", "D": "#4a2a9a", "s": "#2a2a32"}),
    ("goggle", "blue", "블루 미러 고글", {"f": "#1f2a55", "l": "#3f8fe0", "L": "#b8e0ff", "D": "#1f4ea6", "s": "#f2f2f4"}),
    ("goggle", "clear", "클리어 렌즈 고글", {"f": "#3a3a44", "l": "#cfe3f0", "L": "#ffffff", "D": "#8fa8bc", "s": "#3a3a44"}),
]

# 활동으로 여는 아이템. 나머지는 처음부터 고를 수 있다.
UNLOCKS = {
    "goggles/goggle-orange": {"type": "POST_WRITTEN", "count": 1},
    "goggles/goggle-purple": {"type": "RESORT_REPORT_WRITTEN", "count": 3},
    "jacket/long-sky": {"type": "CARPOOL_POSTED", "count": 3},
    "gloves/mitt-pink": {"type": "COMMENT_WRITTEN", "count": 10},
    "board/capita-doa": {"type": "MARKET_TRADE_COMPLETED", "count": 1},
}

# ---------------------------------------------------------------- 데크 16 (사진에서 줄임), 바인딩 3
DECKS = [
    ("burton-custom-camber", "버튼 커스텀 캠버"), ("burton-custom-x", "버튼 커스텀 X"),
    ("burton-process", "버튼 프로세스"), ("burton-hometown-hero", "버튼 홈타운 히어로"),
    ("burton-feelgood", "버튼 필굿"), ("capita-doa", "캐피타 DOA"), ("capita-super-doa", "캐피타 슈퍼 DOA"),
    ("capita-mercury", "캐피타 머큐리"), ("capita-black-snowboard-of-death", "캐피타 블랙 스노보드 오브 데스"),
    ("jones-mountain-twin", "존스 마운틴 트윈"), ("jones-stratos", "존스 스트라토스"), ("bc-stream-r4", "BC 스트림 R-4"),
    ("gray-desperado-ti-type-r", "그레이 데스페라도 Ti 타입R"), ("lib-tech-orca", "립텍 오르카 II"),
    ("lib-tech-skate-banana", "립텍 스케이트 바나나 20Y"), ("sg-force", "SG 포스"),
]
BINDINGS = [
    ("black", "블랙 바인딩", {"m": "#2e2e36", "d": "#1a1a20", "o": "#0a0a0e"}),
    ("white", "화이트 바인딩", {"m": "#f2f2f4", "d": "#c9cdd8", "o": "#4a5068"}),
    ("blue", "블루 바인딩", {"m": "#3a7ad8", "d": "#2a58a8", "o": "#12285a"}),
]

# ---------------------------------------------------------------- 배경 (격자 2개 x 색 3)
BACKGROUNDS = [
    ("solid-sky", "단색 하늘", background.SOLID, {".": "#cfe6f5", "f": "#eaf5fc", "h": "#b2d3e8"}),
    ("solid-mint", "단색 민트", background.SOLID, {".": "#cdeee2", "f": "#e6f8f1", "h": "#acd9c8"}),
    ("solid-peach", "단색 피치", background.SOLID, {".": "#fbe0d2", "f": "#fff0e8", "h": "#eec2ad"}),
    ("morning-slope", "아침 슬로프", background.SLOPE,
     {".": "#8fcaf0", "B": "#b3dbf6", "C": "#d6ecfa", "s": "#fff6d6", "S": "#fff6d6", "M": "#a9bfdf",
      "c": "#f4f8fd", "N": "#7f9cc6", "g": "#f8fbff", "t": "#e2eaf4", "h": "#d0dcea"}),
    ("sunset-slope", "저녁 노을 슬로프", background.SLOPE,
     {".": "#6c4489", "B": "#c4628a", "C": "#f0907e", "s": "#ffc98e", "S": "#ffc98e", "M": "#6a5694",
      "c": "#e6bfd4", "N": "#43386d", "g": "#f8e3e6", "t": "#ead0d8", "h": "#dcbccb"}),
    ("night-slope", "야간 슬로프", background.SLOPE,
     {".": "#0c1029", "B": "#1f2a5c", "C": "#2c3a72", "s": "#f3f0d8", "S": "#0c1029", "M": "#232c58",
      "c": "#55659a", "N": "#18203f", "g": "#bccbf0", "t": "#a8b8e2", "h": "#8fa2d4"}),
]


def paint_background(grid, palette):
    bw, bh = CANVAS["background"]
    img = Image.new("RGBA", (bw, bh), stamp.hexrgb(palette["."]) + (255,))
    img.alpha_composite(stamp.paint("background", grid, {k: v for k, v in palette.items() if k != "."}, bw, bh))
    return img


def deck(photo: Image.Image) -> Image.Image:
    """데크 틀의 m 칸에 사진을 줄여 넣는다. 사진은 칸 수로 평균을 내 줄이고 8색으로 묶는다.
    o 칸(외곽선)은 바로 안쪽 칸 색을 진하게 칠한다."""
    x0, y0, rows = outfit.DECK
    inner = [(y, [x for x, ch in enumerate(row) if ch == "m"]) for y, row in enumerate(rows)]
    inner = [(y, xs) for y, xs in inner if xs]
    width = max(len(xs) for _, xs in inner)
    inset = photo.crop((int(photo.width * 0.08), int(photo.height * 0.02), int(photo.width * 0.92), int(photo.height * 0.98)))
    small = inset.resize((width, len(inner)), Image.BOX).quantize(8, method=Image.MEDIANCUT, dither=Image.NONE).convert("RGB")
    grid = {}
    for row_index, (y, xs) in enumerate(inner):
        offset = (width - len(xs)) // 2
        for i, x in enumerate(xs):
            grid[(x, y)] = small.getpixel((offset + i, row_index))
    img = Image.new("RGBA", (stamp.W, stamp.H), (0, 0, 0, 0))
    px = img.load()
    for (x, y), rgb in grid.items():
        px[x0 + x, y0 + y] = rgb + (255,)
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != "o":
                continue
            near = next((grid[p] for p in ((x + 1, y), (x - 1, y), (x, y + 1), (x, y - 1)) if p in grid), None)
            if near is None:
                near = next(grid[p] for p in ((x + 1, y + 1), (x - 1, y + 1), (x + 1, y - 1), (x - 1, y - 1)) if p in grid)
            px[x0 + x, y0 + y] = tuple(int(c * 0.5) for c in near) + (255,)
    return img


def main():
    decks_before = {}
    if not DECK_REFS.exists():
        # 사진이 없는 환경에서는 이미 만든 데크 PNG를 그대로 둔다.
        decks_before = {code: Image.open(OUT / "board" / f"{code}.png").copy() for code, _ in DECKS}
    if OUT.exists():
        shutil.rmtree(OUT)
    OUT.mkdir(parents=True)
    forbidden = {stamp.hexrgb(c) for c in BASE_SKIN.values()}
    items = []

    def save(code, img):
        path = OUT / f"{code}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path, optimize=True)

    def add(slot, code, name, img, skin_ok=False):
        if not skin_ok and stamp.colors(img) & forbidden:
            raise ValueError(f"{code}: 피부 기준색을 쓰면 피부톤을 바꿀 때 같이 바뀐다")
        save(code, img)
        items.append({"code": code, "slot": slot, "name": name, "unlock": UNLOCKS.get(code)})

    save("body/base", stamp.paint("body", body.BODY, BODY_COLORS))
    for kind, name in FACES:
        add("FACE", f"face/{kind}", name, stamp.paint(f"face/{kind}", body.FACES[kind], BODY_COLORS), skin_ok=True)
    for shape, shape_name in HAIR_SHAPES:
        for color, color_name, palette in HAIR_COLORS:
            add("HAIR", f"hair/{shape}-{color}", f"{shape_name} {color_name}", stamp.paint(shape, hair.HAIRS[shape], palette))
    for slot, grids, rows in (("BEANIE", outfit.BEANIES, BEANIES), ("GOGGLES", outfit.GOGGLES, GOGGLES), ("JACKET", outfit.JACKETS, JACKETS),
                              ("PANTS", outfit.PANTS, PANTS), ("GLOVES", outfit.GLOVES, GLOVES), ("BOOTS", outfit.BOOTS, BOOTS)):
        for shape, color, name, palette in rows:
            code = f"{slot.lower()}/{shape}-{color}"
            add(slot, code, name, stamp.paint(code, grids[shape], palette))
    for code, name in DECKS:
        img = deck(Image.open(DECK_REFS / f"{code}.png").convert("RGB")) if DECK_REFS.exists() else decks_before[code]
        add("BOARD", f"board/{code}", name, img)
    for code, name, palette in BINDINGS:
        add("BINDING", f"binding/{code}", name, stamp.paint(f"binding/{code}", outfit.BINDING, palette))
    for code, name, grid, palette in BACKGROUNDS:
        add("BACKGROUND", f"background/{code}", name, paint_background(grid, palette), skin_ok=True)

    defaults = {
        "SKIN": "skin/1", "HAIR": "hair/messy-black", "FACE": "face/simple", "BEANIE": "beanie/cuff-mint",
        "JACKET": "jacket/puffer-coral", "PANTS": "pants/straight-navy", "GLOVES": "gloves/mitt-mint",
        "BOOTS": "boots/snowboard-white", "BOARD": "board/burton-custom-camber", "BINDING": "binding/black",
        "BACKGROUND": "background/solid-sky",
    }
    catalog = {
        "version": CATALOG_VERSION,
        "canvas": CANVAS,
        "layers": LAYER_ORDER,
        "baseSkin": [BASE_SKIN[r] for r in SKIN_ROLES],
        "skinTones": [{"code": code, "name": name, "colors": colors} for code, name, colors in SKIN_TONES],
        "defaults": defaults,
        "items": items,
    }
    (OUT / "items.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    write_default_icon(defaults)
    print(f"{len(items)} items -> {OUT}")


def write_default_icon(defaults):
    """기본 착용 조합의 얼굴 아이콘. 사진도 아바타도 없는 회원에게 보여준다."""
    import preview
    catalog = json.loads((OUT / "items.json").read_text(encoding="utf-8"))
    x, y, w, h = CANVAS["iconCrop"]
    icon = Image.new("RGBA", (w, h), stamp.hexrgb(CANVAS["iconBackground"]) + (255,))
    icon.alpha_composite(preview.character(defaults, catalog).crop((x, y, x + w, y + h)))
    k = CANVAS["scale"]
    icon.resize((w * k, h * k), Image.NEAREST).save(OUT / "default-icon.png", optimize=True)


if __name__ == "__main__":
    main()
