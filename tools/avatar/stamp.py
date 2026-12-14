"""글자 격자를 그대로 찍는다. 글자 한 칸 = 도트 한 칸이고 '.'은 빈칸이다.

모양은 art/*.py에 줄마다 직접 적고, 여기서는 글자를 색으로 바꿔 찍기만 한다.
도형 함수, 수식, 반복 복사, 거울 복사, 자동 외곽선은 쓰지 않는다.
색만 바꾼 변형은 같은 격자에 다른 팔레트(역할 글자 -> 색)를 넣어 만든다.
"""
from __future__ import annotations

from PIL import Image

W, H = 40, 46  # 캐릭터 격자


def hexrgb(h: str):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def check(name: str, layer, palette: dict, width=W, height=H):
    # 줄 끝의 빈칸은 적지 않아도 된다(오른쪽이 비어 있는 줄). 줄이 격자보다 길면 잘못 센 것이라 멈춘다.
    x0, y0, rows = layer
    w = max(len(row) for row in rows)
    for i, row in enumerate(rows):
        if x0 + len(row) > width:
            raise ValueError(f"{name} {i}행 길이 {len(row)}가 격자 {width}를 넘음: {row!r}")
        for ch in row:
            if ch != "." and ch not in palette:
                raise ValueError(f"{name} {i}행 팔레트에 없는 글자 {ch!r}")
    if x0 < 0 or y0 < 0 or x0 + w > width or y0 + len(rows) > height:
        raise ValueError(f"{name} 캔버스 밖")


def paint(name: str, layer, palette: dict, width=W, height=H) -> Image.Image:
    check(name, layer, palette, width, height)
    x0, y0, rows = layer
    img = Image.new("RGBA", (width, height), (0, 0, 0, 0))
    px = img.load()
    for y, row in enumerate(rows):
        for x, ch in enumerate(row):
            if ch != ".":
                px[x0 + x, y0 + y] = hexrgb(palette[ch]) + (255,)
    return img


def colors(img: Image.Image) -> set:
    return {p[:3] for p in img.getdata() if p[3]}
