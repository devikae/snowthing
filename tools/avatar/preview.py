"""작업용 시트. python tools/avatar/preview.py <출력.png> [배율]  (빌드 후 shared/avatar 조합을 크게 보여 준다)"""
import json
import sys
from pathlib import Path

from PIL import Image

ROOT = Path(__file__).resolve().parents[2]
OUT = ROOT / "shared" / "avatar"


def character(outfit, catalog):
    w, h = catalog["canvas"]["character"]
    img = Image.new("RGBA", (w, h), (0, 0, 0, 0))
    base = [int(c[1:], 16) for c in catalog["baseSkin"]]
    tone = next(t for t in catalog["skinTones"] if t["code"] == outfit.get("SKIN", "skin/1"))
    swap = {b: int(c[1:], 16) for b, c in zip(base, tone["colors"])}
    for layer in catalog["layers"]:
        if layer == "BACKGROUND":
            continue
        code = "body/base" if layer == "BODY" else outfit.get(layer)
        if not code:
            continue
        part = Image.open(OUT / f"{code}.png").convert("RGBA")
        if layer in ("BODY", "FACE"):
            px = part.load()
            for y in range(part.height):
                for x in range(part.width):
                    r, g, b, a = px[x, y]
                    v = swap.get((r << 16) | (g << 8) | b)
                    if a and v is not None:
                        px[x, y] = (v >> 16, (v >> 8) & 255, v & 255, 255)
        img.alpha_composite(part)
    return img


def scene(outfit, catalog):
    bw, bh = catalog["canvas"]["background"]
    ax, ay = catalog["canvas"]["anchor"]
    img = Image.open(OUT / f"{outfit['BACKGROUND']}.png").convert("RGBA")
    img.alpha_composite(character(outfit, catalog), (ax, ay))
    return img


def sheet(outfits, k, with_bg=True):
    catalog = json.loads((OUT / "items.json").read_text(encoding="utf-8"))
    figs = [scene(o, catalog) if with_bg else character(o, catalog) for o in outfits]
    gap = 2
    out = Image.new("RGBA", (sum(f.width + gap for f in figs), max(f.height for f in figs)), (214, 230, 242, 255))
    x = 0
    for f in figs:
        out.alpha_composite(f, (x, 0))
        x += f.width + gap
    return out.resize((out.width * k, out.height * k), Image.NEAREST)
