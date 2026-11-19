"""도트 아바타 기준 세트 생성기.

docs/conception/025_avatar/02_base_sketch.html 시안의 점 지도를 부위별 레이어로 나눠
shared/avatar/ 아래에 PNG와 items.json을 만든다. 외부 작업자에게 넘길 예시 세트이자
첫 무료 아이템이다. 색 조합 변형은 팔레트 치환으로 만든다.

실행: python tools/avatar/build_base_set.py
"""

from __future__ import annotations

import json
import math
import re
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "shared" / "avatar"
CW, CH = 48, 64  # 캐릭터 캔버스
BW, BH = 72, 72  # 배경 캔버스
CATALOG_VERSION = 1

PAL = {
    "k": "#2b2235", "s": "#ffd9bf", "S": "#f0b597", "p": "#f59a9a", "e": "#2b2235",
    "w": "#ffffff", "M": "#a8434f", "r": "#6b4535", "R": "#4a2e25", "h": "#8a5a45",
    "b": "#e2484f", "B": "#b5333f", "c": "#ff7a80", "v": "#9c2a35", "o": "#fffaf3",
    "O": "#e6ddd0", "f": "#3a3346", "g": "#5a5368", "y": "#ffe08a", "l": "#ffa25c",
    "L": "#ff6b8b", "j": "#3f9a83", "J": "#2c7363", "i": "#68c2a6", "q": "#f4ecd8",
    "Q": "#d9cdb2", "Z": "#1f5548", "z": "#e7ecef", "d": "#f2b84b", "n": "#3b4870",
    "N": "#29324f", "m": "#55679a", "x": "#34406a", "t": "#7a5640", "T": "#553a2b",
    "G": "#2f2b3a", "H": "#4c465a", "u": "#f6efe0", "E": "#9aa3ad",
}

# ---------------------------------------------------------------- 점 지도
# 토큰: "k4" = k를 4번, ".3" = 투명 3칸, 숫자로 끝나지 않는 토큰은 글자 그대로.

HEAD = {
    0: ".16 k4", 1: ".15 k o w o2 k", 2: ".14 k o5 O k", 3: ".14 k o4 O2 k", 4: ".15 k O4 k",
    5: ".10 k16", 6: ".8 k2 c2 b12 B2 k2", 7: ".6 k2 c2 b14 B4 k2",
    8: ".5 k c b2 f18 b B2 k", 9: ".5 k b3 f w2 y14 f B3 k", 10: ".5 k g3 f l w l14 f g3 k",
    11: ".5 k g3 f l16 f g3 k", 12: ".5 k b3 f L16 f B3 k", 13: ".5 k b3 f18 B3 k",
    14: ".5 k bBbBbBbBbBbBbBbBbBbBbB vB k", 15: ".5 k vBvBvBvBvBvBvBvBvBvBvB vB k",
    16: ".6 k R r S18 r R k", 17: ".6 k R s20 R k", 18: ".6 k R s19 S R k",
    19: ".6 k R s2 e4 s8 e4 s2 R k", 20: ".6 k R s2 e w e2 s8 e w e2 s2 R k",
    21: ".6 k R s2 e4 s8 e4 s2 R k", 22: ".6 k R s2 s e2 s s8 s e2 s s2 R k",
    23: ".6 k R p3 s14 p3 R k", 24: ".6 k s9 M4 s8 S k", 25: ".7 k s9 M2 s8 S k",
    26: ".8 k s15 S3 k", 27: ".10 k2 s10 S2 k2", 28: ".12 k12",
}

# 비니를 벗었을 때 보이는 머리 윗부분(피부)
SKULL = {
    6: ".10 k16", 7: ".8 k2 s16 k2", 8: ".7 k s20 k",
    **{y: ".6 k s22 k" for y in range(9, 16)},
}

BODY = {
    24: ".7 k22", 25: ".6 k J22 k", 26: ".5 k J24 k", 27: ".4 k j2 J22 j2 k",
    28: ".4 k j4 J18 j4 k", 29: ".3 k i j6 J14 j7 k",
    30: ".2 k i j2 J k j9 Zz j7 J2 k j2 J2 k",
    31: ".2 k i j2 J k j5 d j3 Zz j3 d j3 J2 k j2 J2 k",
    32: ".2 k i j2 J k j5 d j3 Zz j3 d j3 J2 k j2 J2 k",
    33: ".2 k b3 B k b5 d b3 Zz b3 d b3 B2 k b2 B2 k",
    34: ".2 k q3 Q k q9 Zz q7 Q2 k q2 Q2 k",
    35: ".2 k q3 Q k q9 Zz q2 b2 q3 Q2 k q2 Q2 k",
    36: ".2 k q3 Q k q9 Zz q7 Q2 k q2 Q2 k",
    37: ".2 k b3 B k b9 Zz b7 B2 k b2 B2 k",
    38: ".2 k i j2 J k j9 Zz j7 J2 k j2 J2 k",
    39: ".2 k i j2 J k j3 J j5 Zz j5 J j J2 k j2 J2 k",
    40: ".2 k i j2 J k j2 J4 j3 Zz j3 J4 J2 k j2 J2 k",
    41: ".2 k i j2 J k j2 J i2 J j3 Zz j3 J j2 J J2 k j2 J2 k",
    42: ".2 k i j2 J k j2 J4 j3 Zz j3 J4 J2 k j2 J2 k",
    43: ".2 k J4 k j9 Zz j7 J2 k J4 k",
    44: ".1 k H G3 k k J9 Zz J7 J2 k H G4 k",
    45: ".1 k H G3 k k j3 d j5 Zz j5 d j J2 k H G4 k",
    46: ".1 k H G3 k k J9 Zz J7 J2 k H G4 k",
    47: ".1 k G4 k k22 k G4 k",
    48: ".2 k4 .1 k m n8 N2 n7 N2 k .1 k4",
    49: ".7 k m n8 N2 n7 N2 k",
    50: ".7 k m n7 N k k n7 N2 k",
    51: ".7 k m n2 x n4 N k k n2 x n4 N2 k",
    52: ".6 k m2 n7 N k k n8 N2 k",
    53: ".6 k m n3 x n4 N k k n3 x n4 N2 k",
    54: ".6 k m2 n7 N k k n8 N2 k",
    55: ".6 k m n2 x2 n4 N k k n2 x2 n4 N2 k",
    56: ".5 k m2 n8 N k k n9 N2 k",
    57: ".5 k m x n2 x n3 x n N k k x n2 x n3 x n N2 k",
    58: ".5 k m2 n8 N k k n9 N2 k",
    59: ".5 k N11 k k N11 k",
    60: ".4 k t10 T k .2 k t10 T k",
    61: ".4 k t3 T7 T k .2 k t3 T7 T k",
    62: ".4 k13 .2 k13",
}

HAIR_SHORT = {
    4: ".12 k12", 5: ".10 k2 r10 R2 k2", 6: ".8 k2 h2 r12 R2 k2", 7: ".7 k2 h2 r14 R2 k2",
    8: ".6 k2 h r18 R2 k", 9: ".5 k h r21 R2 k", 10: ".4 k h r22 R3 k", 11: ".4 k h r22 R3 k",
    12: ".4 k r5 R r5 R r5 R r5 R3 k", 13: ".4 k r5 R2 r4 R2 r4 R2 r4 R3 k",
    14: ".4 k r R2 k4 .1 k4 .1 k4 .1 k4 R3 r k",
    **{y: ".4 k r2 R .20 R r2 k" for y in range(15, 22)},
    22: ".4 k r R .22 R r k", 23: ".4 k r R .22 R r k", 24: ".4 k2 .22 k2",
}
HAIR_LONG = {
    **{y: v for y, v in HAIR_SHORT.items() if y < 24},
    **{y: ".4 k r2 R .20 R r2 k" for y in range(22, 30)},
    30: ".4 k R2 k .20 k R2 k", 31: ".5 k2 .22 k2",
}


def parse(spec: str) -> str:
    out = []
    for token in spec.split():
        m = re.fullmatch(r"(.)(\d+)", token)
        out.append(m.group(1) * int(m.group(2)) if m else token)
    return "".join(out)


def grid(*maps: dict[int, str]) -> dict[tuple[int, int], str]:
    """여러 점 지도를 순서대로 겹친 (x, y) -> 글자 사전."""
    cells: dict[tuple[int, int], str] = {}
    for mp in maps:
        for y, spec in mp.items():
            for x, ch in enumerate(parse(spec)):
                if ch != ".":
                    cells[(x, y)] = ch
    return cells


def pick(cells, keep) -> dict[tuple[int, int], str]:
    return {xy: ch for xy, ch in cells.items() if keep(xy[0], xy[1], ch)}


def hexrgb(color: str) -> tuple[int, int, int, int]:
    color = color.lstrip("#")
    return int(color[0:2], 16), int(color[2:4], 16), int(color[4:6], 16), 255


def render(cells, pal: dict[str, str], size=(CW, CH)) -> Image.Image:
    img = Image.new("RGBA", size, (0, 0, 0, 0))
    px = img.load()
    for (x, y), ch in cells.items():
        px[x, y] = hexrgb(pal.get(ch, PAL[ch]))
    return img


# ---------------------------------------------------------------- 레이어 분리

head = grid(HEAD)
body = grid(BODY)
GOGGLE_CH = set("fgylLw")


def is_goggle(x, y, ch):
    return 8 <= y <= 13 and ch in GOGGLE_CH


SKIN_BASE = {
    **grid(SKULL),
    **{xy: ("s" if ch in "RrewMp" else ch) for xy, ch in pick(head, lambda x, y, c: y >= 16).items()},
}
SKIN_BASE = {xy: ("s" if (ch == "S" and xy[1] == 16) else ch) for xy, ch in SKIN_BASE.items()}

FACE_SMILE = pick(head, lambda x, y, c: 19 <= y <= 25 and c in "ewMp")


def face_variant(eyes: str, mouth: str):
    """눈과 입 모양만 바꾼 얼굴. 볼은 그대로 둔다."""
    cells = pick(FACE_SMILE, lambda x, y, c: c == "p")
    left, right = 10, 22
    if eyes == "round":
        cells.update(pick(FACE_SMILE, lambda x, y, c: c in "ew"))
    elif eyes == "wink":
        cells.update(pick(FACE_SMILE, lambda x, y, c: c in "ew" and x >= right))
        for x in range(left, left + 4):
            cells[(x, 21)] = "e"
        cells[(left, 20)] = "e"
    elif eyes == "calm":
        for ex in (left, right):
            for x in range(ex, ex + 4):
                cells[(x, 20)] = "e"
                cells[(x, 21)] = "e"
            cells[(ex + 1, 20)] = "w"
    if mouth == "smile":
        cells.update(pick(FACE_SMILE, lambda x, y, c: c == "M"))
    elif mouth == "grin":
        for x in range(15, 21):
            cells[(x, 24)] = "M"
        for x in range(16, 20):
            cells[(x, 25)] = "M"
        cells[(17, 25)] = "c"
        cells[(18, 25)] = "c"
    elif mouth == "flat":
        for x in range(16, 20):
            cells[(x, 24)] = "M"
    return cells


BEANIE = {
    xy: ("B" if ch == "g" or (ch in GOGGLE_CH and xy[0] >= 25) else "b") if is_goggle(*xy, ch) else ch
    for xy, ch in pick(head, lambda x, y, c: y <= 15).items()
}
GOGGLES = pick(head, is_goggle)
HAIR_HAT = pick(head, lambda x, y, c: 16 <= y <= 23 and c in "Rr")
HAIR_LONG_HAT = {
    **HAIR_HAT,
    **pick(grid(HAIR_LONG), lambda x, y, c: y >= 22 and (x <= 7 or x >= 28)),
}

JACKET = pick(body, lambda x, y, c: 24 <= y <= 43 or (44 <= y <= 47 and 7 <= x <= 28))
GLOVES = pick(body, lambda x, y, c: (44 <= y <= 48) and (x <= 6 or x >= 29))
PANTS = pick(body, lambda x, y, c: (y == 48 and 7 <= x <= 28) or 49 <= y <= 59)
BOOTS = pick(body, lambda x, y, c: y >= 60)


def board_cells(theme: dict[str, str]):
    """세운 보드. theme 키: base(데크), shade, a(그래픽1), b(그래픽2), c(줄무늬)."""
    x0, x1, y0, y1 = 36, 46, 8, 62
    length = y1 - y0 + 1
    nose = [4, 2, 1, 1]
    cells = {}
    for t in range(length):
        y = y0 + t
        ins = nose[t] if t < 4 else (nose[length - 1 - t] if t > length - 5 else 0)
        a, b = x0 + ins, x1 - ins
        for x in range(a, b + 1):
            if t in (0, length - 1) or x in (a, b):
                col = "k"
            elif x in (a + 1, b - 1) or t in (1, length - 2):
                col = "E"
            else:
                col = "base"
                dx = abs(x - 41)
                if 3 <= t <= 4:
                    col = "c"
                if 6 <= t <= 10:
                    dy = t - 8
                    if dx * dx + dy * dy <= 5:
                        col = "sun2" if dx * dx + dy * dy <= 2 else "sun"
                if 22 <= t <= 32:
                    top = 22 + dx * 1.6
                    if t >= top:
                        col = "cap" if t < top + 2 else ("b" if x > 41 else "a")
                if 27 <= t <= 32:
                    top2 = 27 + abs(x - 39) * 1.2
                    if t >= top2 and x <= 41:
                        col = "cap" if t < top2 + 1 else "a2"
                if t == 33:
                    col = "c2"
                if 46 <= t <= 47:
                    col = "c"
                if t == 49:
                    col = "c2"
                if t == 51:
                    col = "a"
                if x == b - 2 and col == "base":
                    col = "shade"
            cells[(x, y)] = col
        for t0 in (12, 36):
            for tt in range(7):
                yy = y0 + t0 + tt
                for x in range(x0, x1 + 1):
                    col = "G"
                    if x in (x0, x1) or tt in (0, 6):
                        col = "k"
                    elif tt in (1, 4):
                        col = "H"
                    elif tt in (2, 5):
                        col = "bind"
                    if tt in (1, 4) and x == x1 - 2:
                        col = "buckle"
                    cells[(x, yy)] = col
    pal = {
        "k": PAL["k"], "E": PAL["E"], "G": PAL["G"], "H": PAL["H"], "bind": "#25212e",
        "buckle": "#c9c3d4", "sun": PAL["y"], "sun2": "#ffe9a8", "cap": PAL["o"], **theme,
    }
    return {xy: pal[c] for xy, c in cells.items()}


def render_hex(cells: dict[tuple[int, int], str], size=(CW, CH)) -> Image.Image:
    img = Image.new("RGBA", size, (0, 0, 0, 0))
    px = img.load()
    for (x, y), color in cells.items():
        px[x, y] = hexrgb(color)
    return img


# ---------------------------------------------------------------- 배경

BAYER = [[0, 8, 2, 10], [12, 4, 14, 6], [3, 11, 1, 9], [15, 7, 13, 5]]


class Canvas:
    def __init__(self):
        self.img = Image.new("RGBA", (BW, BH), (0, 0, 0, 255))
        self.px = self.img.load()

    def p(self, x, y, color):
        if 0 <= x < BW and 0 <= y < BH:
            self.px[x, y] = hexrgb(color)

    def grad(self, y0, y1, cols):
        n = len(cols) - 1
        for y in range(y0, y1):
            t = (y - y0) / (y1 - y0) * n
            i = min(int(t), n - 1)
            f = t - i
            for x in range(BW):
                self.p(x, y, cols[i + 1] if f * 16 > BAYER[y % 4][x % 4] else cols[i])

    def disc(self, cx, cy, r, color, ring=None):
        for y in range(-r - 1, r + 2):
            for x in range(-r - 1, r + 2):
                d = x * x + y * y
                if d <= r * r:
                    if color:
                        self.p(cx + x, cy + y, color)
                elif ring and d <= (r + 1) ** 2 and BAYER[(cy + y + 8) % 4][(cx + x + 8) % 4] < 8:
                    self.p(cx + x, cy + y, ring)

    def line(self, x0, y0, x1, y1, color):
        dx, dy = abs(x1 - x0), -abs(y1 - y0)
        sx, sy = (1 if x0 < x1 else -1), (1 if y0 < y1 else -1)
        e = dx + dy
        while True:
            self.p(x0, y0, color)
            if x0 == x1 and y0 == y1:
                break
            e2 = 2 * e
            if e2 >= dy:
                e += dy
                x0 += sx
            if e2 <= dx:
                e += dx
                y0 += sy

    def pine(self, x, base, h, dark, light, tip):
        for j in range(h):
            half = min(j % 4 + j // 4, 6)
            for k in range(-half, half + 1):
                self.p(x + k, base - h + j, light if k < 0 else dark)
        if tip:
            self.p(x, base - h, tip)
        self.p(x, base, "#4a3428")


def ridge(peaks, slope, x, clamp):
    h = clamp
    for px_, py in peaks:
        h = min(h, py + abs(x - px_) * slope)
    return round(h + math.sin(x * 0.9) * 0.6)


def nearest(peaks, x):
    return min(peaks, key=lambda p: abs(x - p[0]))


def mountains(c: Canvas, th):
    far = [(10, 24), (34, 17), (60, 22)]
    for x in range(BW):
        h = ridge(far, 0.95, x, 44)
        pk = nearest(far, x)
        for y in range(h, 56):
            col = th["farS"] if x > pk[0] else th["far"]
            if y < h + 3 and y < 31:
                col = th["capS"] if x > pk[0] else th["cap"]
            c.p(x, y, col)
    mid = [(2, 40), (28, 37), (50, 39), (72, 36)]
    for x in range(BW):
        h = ridge(mid, 0.45, x, 50)
        for y in range(h, 60):
            col = th["mid"]
            if y == h:
                col = th["midTop"]
            elif (x * 7 + y * 5) % 9 == 0:
                col = th["speck"]
            c.p(x, y, col)


def slope(c: Canvas, th):
    for x in range(BW):
        h = 52 + round(math.sin(x * 0.07 + 0.5) * 1.5)
        for y in range(h, BH):
            col = th["snow"]
            if y == h:
                col = th["snowEdge"]
            elif y % 3 == 0 and (x + y) % 5 != 0:
                col = th["snowS"]
            c.p(x, y, col)
    for x, base, h in ((3, 54, 12), (10, 53, 9), (66, 54, 13), (60, 52, 8)):
        c.pine(x, base, h, th["tree"], th["treeL"], th["tip"])


def lift(c: Canvas, th):
    c.line(0, 15, 71, 5, th["cable"])
    for tx in (6, 64):
        ty = round(15 - tx * 10 / 71)
        for y in range(ty, 52):
            c.p(tx, y, th["tower"])
        for x in range(tx - 2, tx + 3):
            c.p(x, ty, th["tower"])
    for cx in (18, 30, 44, 56):
        cy = round(15 - cx * 10 / 71)
        c.p(cx, cy + 1, th["tower"])
        c.p(cx, cy + 2, th["tower"])
        for x in (cx - 1, cx, cx + 1):
            c.p(x, cy + 3, th["chair"])
        c.p(cx - 1, cy + 2, th["chair"])


def shadow(c: Canvas, color):
    for x in range(16, 61):
        c.p(x, 70, color)
        if abs(x - 38) / 22 < 0.75:
            c.p(x, 69, color)


def bg_solid(base, flake, shade):
    c = Canvas()
    for y in range(BH):
        for x in range(BW):
            c.p(x, y, base)
    for y in range(3, BH, 9):
        start = 7 if (y // 9) % 2 else 2
        for x in range(start, BW, 10):
            for dx, dy in ((0, 0), (-1, 0), (1, 0), (0, -1), (0, 1)):
                c.p(x + dx, y + dy, flake)
    shadow(c, shade)
    return c.img


def bg_morning():
    th = dict(far="#a7bedc", farS="#8ea8cc", cap="#f6f9fd", capS="#dbe6f3", mid="#7593bc",
              midTop="#eaf1fa", speck="#5f7ca6", snow="#fbfdff", snowS="#e6eef8", snowEdge="#ffffff",
              tree="#2f6b4f", treeL="#418a64", tip="#ffffff", cable="#4b4458", tower="#5f5a6e", chair="#e2484f")
    c = Canvas()
    c.grad(0, 46, ["#6fbbef", "#93cdf3", "#bfe2f6", "#e3f1f8", "#fde6c8"])
    c.disc(56, 11, 5, "#fff6cf", "#fff0bb")
    for x, y in ((8, 8), (30, 13)):
        for k in range(9):
            c.p(x + k, y, "#ffffff")
        for k in range(2, 7):
            c.p(x + k, y - 1, "#ffffff")
        c.p(x + 4, y - 2, "#ffffff")
        for k in range(1, 8):
            c.p(x + k, y + 1, "#e3f0fa")
    mountains(c, th)
    lift(c, th)
    slope(c, th)
    shadow(c, "#d5e2f0")
    return c.img


def bg_sunset():
    th = dict(far="#6a5694", farS="#574683", cap="#e6bfd4", capS="#c79fbe", mid="#43386d",
              midTop="#f0b9c3", speck="#352c58", snow="#f8e3e6", snowS="#e8cbd6", snowEdge="#fff1ee",
              tree="#2a2548", treeL="#3a3360", tip="#f5cfd6", cable="#2b2235", tower="#3b3150", chair="#ffb37a")
    c = Canvas()
    c.grad(0, 46, ["#3b2f6b", "#6c4489", "#c4628a", "#f0907e", "#ffc98e"])
    c.disc(22, 37, 6, "#ffb36b", "#ff9a6b")
    for k in range(12):
        c.p(44 + k, 12, "#e88aa0")
    for k in range(2, 9):
        c.p(44 + k, 11, "#f2a3b0")
    mountains(c, th)
    lift(c, th)
    slope(c, th)
    shadow(c, "#dcbccb")
    return c.img


def bg_night():
    th = dict(far="#232c58", farS="#1c2449", cap="#55659a", capS="#46557f", mid="#18203f",
              midTop="#3d4d80", speck="#121831", snow="#bccbf0", snowS="#a3b5e2", snowEdge="#dbe4fb",
              tree="#0e1729", treeL="#16223a", tip="#8fa3d6")
    c = Canvas()
    c.grad(0, 46, ["#0c1029", "#141b42", "#1f2a5c", "#2c3a72"])
    for i in range(26):
        c.p((i * 37 + 11) % 72, (i * 23 + 5) % 34, "#ffe9a8" if i % 5 == 0 else "#dfe6ff")
    c.disc(15, 10, 4, "#f3f0d8")
    c.disc(17, 9, 3, "#141b42")
    mountains(c, th)
    slope(c, th)
    for lx in (5, 67):
        for y in range(14, 54):
            c.p(lx, y, "#4a5478")
        for x in range(lx - 2, lx + 3):
            c.p(x, 13, "#fff2b8")
            c.p(x, 12, "#4a5478")
        c.disc(lx, 13, 2, None, "#8a7f5a")
        c.p(lx, 13, "#fff7d0")
    for y in range(56, BH):
        for x in range(BW):
            d = min(abs(x - 5), abs(x - 67)) / (1 + (y - 56) * 1.4)
            if d < 1.6 and BAYER[y % 4][x % 4] > d * 8:
                c.p(x, y, "#e6eeff")
    shadow(c, "#8fa2d4")
    return c.img


# ---------------------------------------------------------------- 아이템

# 피부 기준색 목록(BASE_SKIN)과 같은 순서로 톤별 색을 둔다. 몸과 얼굴 레이어의 기준색을 이 색으로 바꿔 끼운다.
BASE_SKIN = ["#ffd9bf", "#f0b597", "#f59a9a"]
SKIN_TONES = [
    {"code": "skin/1", "name": "밝은 톤", "colors": ["#ffd9bf", "#f0b597", "#f59a9a"]},
    {"code": "skin/2", "name": "웜 톤", "colors": ["#f5c39b", "#e0a079", "#ec8f86"]},
    {"code": "skin/3", "name": "구릿빛", "colors": ["#d9a074", "#bf8259", "#d97f72"]},
    {"code": "skin/4", "name": "짙은 톤", "colors": ["#9c6644", "#7f4f33", "#b5655a"]},
]

HAIR_COLORS = {
    "brown": ("갈색", {"r": "#6b4535", "R": "#4a2e25", "h": "#8a5a45"}),
    "black": ("검정", {"r": "#33303a", "R": "#211e27", "h": "#4d4957"}),
    "blonde": ("금발", {"r": "#e3b55e", "R": "#b8863b", "h": "#f5d68c"}),
    "pink": ("핑크", {"r": "#ee8fb4", "R": "#c96591", "h": "#ffb8d2"}),
}

BEANIES = {
    "red": ("빨강 골지 비니", {}),
    "charcoal": ("차콜 골지 비니", {"b": "#5c6270", "B": "#454a56", "c": "#7d8494", "v": "#3a3e48"}),
    "pink": ("핑크 골지 비니", {"b": "#ff8fb1", "B": "#e06b92", "c": "#ffb3c9", "v": "#c9557b"}),
    "mustard": ("머스타드 골지 비니", {"b": "#e0a93a", "B": "#b8822a", "c": "#f5c96a", "v": "#94661f"}),
}

GOGGLES_SET = {
    "sunset-mirror": ("선셋 미러 고글", {}),
    "ice-mirror": ("아이스 미러 고글", {"y": "#d6f3ff", "l": "#7cc8f2", "L": "#5a8fe6"}),
    "smoke": ("스모크 고글", {"y": "#8d8a99", "l": "#5e5a6b", "L": "#45414f", "w": "#c9c5d6"}),
    "white-frame": ("화이트 프레임 고글", {"f": "#e9e4ee", "g": "#c94a5a", "y": "#ffe08a", "l": "#9fd36b", "L": "#3fa37a"}),
}

JACKETS = {
    "retro-band-green": ("레트로 밴드 자켓 그린", {}),
    "retro-band-black": ("레트로 밴드 자켓 블랙", {"j": "#33343c", "J": "#24252b", "i": "#50525e", "Z": "#16171b",
                                               "q": "#ff9248", "Q": "#d9702a", "b": "#f4ecd8", "B": "#d9cdb2", "d": "#ff9248"}),
    "retro-band-lavender": ("레트로 밴드 자켓 라벤더", {"j": "#9b8cd9", "J": "#7a6bbd", "i": "#bcaff0", "Z": "#5d4fa0",
                                                    "q": "#fff2a8", "Q": "#e6d47a", "b": "#ff8fb1", "B": "#e06b92"}),
    "retro-band-red": ("레트로 밴드 자켓 레드", {"j": "#d8434b", "J": "#a8323b", "i": "#f06a70", "Z": "#7a2129",
                                              "q": "#f4ecd8", "Q": "#d9cdb2", "b": "#2c3e66", "B": "#1f2c4a", "d": "#f4ecd8"}),
}

PANTS_SET = {
    "baggy-navy": ("배기 팬츠 네이비", {}),
    "baggy-khaki": ("배기 팬츠 카키", {"n": "#8a8460", "N": "#6b6648", "m": "#a8a27c", "x": "#7b7555"}),
    "baggy-white": ("배기 팬츠 화이트", {"n": "#efebe2", "N": "#cfc7b6", "m": "#ffffff", "x": "#e0dace"}),
    "baggy-black": ("배기 팬츠 블랙", {"n": "#34343c", "N": "#22222a", "m": "#4b4b56", "x": "#2b2b33"}),
}

GLOVES_SET = {
    "black": ("블랙 장갑", {}),
    "red": ("레드 장갑", {"G": "#c23e48", "H": "#e2646c"}),
    "mustard": ("머스타드 장갑", {"G": "#c08a2e", "H": "#e0ad4f"}),
}

BOOTS_SET = {
    "brown": ("브라운 부츠", {}),
    "black": ("블랙 부츠", {"t": "#3a3a42", "T": "#24242b"}),
    "white": ("화이트 부츠", {"t": "#e9e6e0", "T": "#bdb8ae"}),
}

BOARDS = {
    "sun-mountain": ("해와 산 보드", {"base": PAL["u"], "shade": PAL["Q"], "a": PAL["n"], "a2": PAL["m"],
                                    "b": PAL["N"], "c": PAL["b"], "c2": PAL["j"]}),
    "night-stripe": ("나이트 스트라이프 보드", {"base": "#2f3040", "shade": "#24252f", "a": "#e2484f", "a2": "#ff7a80",
                                            "b": "#b5333f", "c": "#f4ecd8", "c2": "#f2b84b"}),
    "mint-pink": ("민트 핑크 보드", {"base": "#bfeee0", "shade": "#9fd6c6", "a": "#ff8fb1", "a2": "#ffb3c9",
                                  "b": "#e06b92", "c": "#7a6bbd", "c2": "#ffffff"}),
}

# 해금 조건 초안. 나머지는 무료.
UNLOCKS = {
    "beanie/mustard": {"type": "POST_WRITTEN", "count": 1},
    "gloves/red": {"type": "COMMENT_WRITTEN", "count": 10},
    "jacket/retro-band-black": {"type": "CARPOOL_POSTED", "count": 3},
    "board/mint-pink": {"type": "MARKET_TRADE_COMPLETED", "count": 1},
}

DEFAULTS = {
    "SKIN": "skin/1", "HAIR": "hair/short-brown", "FACE": "face/smile", "BEANIE": "beanie/red",
    "GOGGLES": "goggles/sunset-mirror", "JACKET": "jacket/retro-band-green", "PANTS": "pants/baggy-navy",
    "GLOVES": "gloves/black", "BOOTS": "boots/brown", "BOARD": "board/sun-mountain",
    "BACKGROUND": "background/solid-sky",
}


def main():
    items = []

    def save(code: str, slot: str, name: str, img: Image.Image, extra=None):
        path = OUT / f"{code}.png"
        path.parent.mkdir(parents=True, exist_ok=True)
        img.save(path, optimize=True)
        items.append({"code": code, "slot": slot, "name": name, "unlock": UNLOCKS.get(code), **(extra or {})})

    OUT.mkdir(parents=True, exist_ok=True)
    (OUT / "body").mkdir(exist_ok=True)
    render(SKIN_BASE, PAL).save(OUT / "body" / "base.png", optimize=True)

    for key, eyes, mouth, name in (
        ("smile", "round", "smile", "방긋"), ("grin", "round", "grin", "활짝"),
        ("wink", "wink", "smile", "윙크"), ("calm", "calm", "flat", "덤덤"),
    ):
        save(f"face/{key}", "FACE", name, render(face_variant(eyes, mouth), PAL))

    for style, label, full, hat in (("short", "짧은 머리", HAIR_SHORT, HAIR_HAT), ("long", "긴 머리", HAIR_LONG, HAIR_LONG_HAT)):
        for color, (cname, pal) in HAIR_COLORS.items():
            code = f"hair/{style}-{color}"
            save(code, "HAIR", f"{label} {cname}", render(grid(full), pal))
            render(hat, pal).save(OUT / f"{code}.hat.png", optimize=True)

    for key, (name, pal) in BEANIES.items():
        save(f"beanie/{key}", "BEANIE", name, render(BEANIE, pal))
    for key, (name, pal) in GOGGLES_SET.items():
        save(f"goggles/{key}", "GOGGLES", name, render(GOGGLES, pal))
    for key, (name, pal) in JACKETS.items():
        save(f"jacket/{key}", "JACKET", name, render(JACKET, pal))
    for key, (name, pal) in PANTS_SET.items():
        save(f"pants/{key}", "PANTS", name, render(PANTS, pal))
    for key, (name, pal) in GLOVES_SET.items():
        save(f"gloves/{key}", "GLOVES", name, render(GLOVES, pal))
    for key, (name, pal) in BOOTS_SET.items():
        save(f"boots/{key}", "BOOTS", name, render(BOOTS, pal))
    for key, (name, theme) in BOARDS.items():
        save(f"board/{key}", "BOARD", name, render_hex(board_cells(theme)))

    for key, name, img in (
        ("solid-sky", "단색 하늘", bg_solid("#cfe6f5", "#e8f4fb", "#b2d3e8")),
        ("solid-mint", "단색 민트", bg_solid("#cdeee2", "#e6f8f1", "#acd9c8")),
        ("solid-peach", "단색 피치", bg_solid("#fbe0d2", "#fff0e8", "#eec2ad")),
        ("morning-slope", "아침 슬로프", bg_morning()),
        ("sunset-slope", "저녁 노을 슬로프", bg_sunset()),
        ("night-slope", "야간 슬로프", bg_night()),
    ):
        save(f"background/{key}", "BACKGROUND", name, img)

    catalog = {
        "version": CATALOG_VERSION,
        "canvas": {"character": [CW, CH], "background": [BW, BH], "anchor": [12, 6], "scale": 4,
                   "iconCrop": [2, 0, 32, 32], "iconBackground": "#cfe6f5"},
        "layers": ["BACKGROUND", "BOARD", "PANTS", "BOOTS", "JACKET", "GLOVES", "BODY", "FACE", "HAIR", "BEANIE", "GOGGLES"],
        "outline": PAL["k"],
        "baseSkin": BASE_SKIN,
        "skinTones": SKIN_TONES,
        "defaults": DEFAULTS,
        "items": items,
    }
    (OUT / "items.json").write_text(json.dumps(catalog, ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
    write_default_icon(catalog)
    print(f"{len(items)} items -> {OUT}")


def write_default_icon(catalog):
    """기본 착용 조합의 얼굴 아이콘. 사진도 아바타도 없는 회원에게 보여준다."""
    order = ["BOARD", "PANTS", "BOOTS", "JACKET", "GLOVES", "BODY", "FACE", "HAIR", "BEANIE", "GOGGLES"]
    d = catalog["defaults"]
    char = Image.new("RGBA", (CW, CH), (0, 0, 0, 0))
    for slot in order:
        if slot == "BODY":
            path = OUT / "body" / "base.png"
        elif slot == "HAIR":
            path = OUT / f"{d['HAIR']}.hat.png" if d.get("BEANIE") else OUT / f"{d['HAIR']}.png"
        else:
            path = OUT / f"{d[slot]}.png"
        char.alpha_composite(Image.open(path).convert("RGBA"))
    x, y, w, h = catalog["canvas"]["iconCrop"]
    icon = Image.new("RGBA", (w, h), hexrgb(catalog["canvas"]["iconBackground"]))
    icon.alpha_composite(char.crop((x, y, x + w, y + h)))
    icon = icon.resize((w * 4, h * 4), Image.NEAREST)
    icon.save(OUT / "default-icon.png", optimize=True)


if __name__ == "__main__":
    main()
