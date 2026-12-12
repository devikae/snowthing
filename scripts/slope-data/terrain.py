"""IKA-143 코스 맵의 지형(등고선, 3D 높이 격자)을 만든다.

코스 맵은 위도, 경도를 미터 평면으로 바꾸고 정상이 위로 오게 돌린 뒤 원점을 옮긴 좌표다(build_slope_data.build_map).
고도 자료도 같은 변환(Frame)을 거쳐야 선과 지형이 맞는다.

고도 자료
- 일본: 국토지리원 표고 타일. dem5a(항공 레이저 5m, z15), dem5b(사진 측량 5m, z15)를 먼저 쓰고 빈칸은 dem_png(10m, z14)로 채운다.
- 국내: Copernicus DEM GLO-30(30m). 공개 S3의 COG에서 필요한 창만 읽는다. 표면 모델(DSM)이라 숲 높이가 섞여 흐림을 세게 준다.
받은 원본은 dem/ 아래에 캐시하고 저장소에 넣지 않는다.
"""

from __future__ import annotations

import io
import math
import struct
import time
import urllib.error
import urllib.request
from dataclasses import dataclass
from pathlib import Path

import numpy as np

HERE = Path(__file__).resolve().parent
CACHE = HERE / "dem"
USER_AGENT = "snowthing-slope-map-builder"

GSI_URL = "https://cyberjapandata.gsi.go.jp/xyz/{layer}/{z}/{x}/{y}.png"
COP_URL = "https://copernicus-dem-30m.s3.amazonaws.com/{name}/{name}.tif"

ATTRIBUTION = {
    "JP": "고도: 地理院タイル(標高タイル)を加工して作成",
    "KR": "고도: Copernicus DEM GLO-30 (© DLR e.V. 2010-2014, © Airbus Defence and Space GmbH 2014-2018, provided under COPERNICUS by the EU and ESA)",
}

CONTOUR_STEP_M = 10
MAJOR_STEP_M = 50
# 3D 높이 격자의 긴 변 칸 수. 휴대폰에서도 돌아가게 가볍게 둔다.
MESH_CELLS = 200
# 등고선 격자의 긴 변 칸 수
CONTOUR_CELLS = 500
# 이보다 짧은 닫힌 등고선은 잡음으로 보고 뺀다(m)
MIN_LOOP_M = 120
SIMPLIFY_M = 3.0


@dataclass
class Frame:
    """위도, 경도와 코스 맵 좌표 사이의 변환. build_map과 같은 식이다."""

    k: float  # cos(평균 위도)
    c: float
    s: float
    ox: float  # 회전 뒤 뺀 이동량 합
    oy: float

    def to_map(self, lat, lon):
        x = lon * 111320 * self.k
        y = -lat * 110540
        return x * self.c - y * self.s - self.ox, x * self.s + y * self.c - self.oy

    def to_geo(self, mx, my):
        xr, yr = mx + self.ox, my + self.oy
        x = xr * self.c + yr * self.s
        y = -xr * self.s + yr * self.c
        return -y / 110540, x / (111320 * self.k)


# ---------- 받기 ----------


def fetch(url: str, path: Path) -> bytes | None:
    """한 번 받은 파일은 캐시에서 읽는다. 없는 타일(404)은 빈 표시 파일로 기억한다."""
    missing = path.with_suffix(path.suffix + ".404")
    if path.exists():
        return path.read_bytes()
    if missing.exists():
        return None
    path.parent.mkdir(parents=True, exist_ok=True)
    for attempt in range(4):
        try:
            req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
            with urllib.request.urlopen(req, timeout=60) as res:
                body = res.read()
            path.write_bytes(body)
            return body
        except urllib.error.HTTPError as e:
            if e.code == 404:
                missing.write_bytes(b"")
                return None
            time.sleep(2 * (attempt + 1))
        except urllib.error.URLError:
            time.sleep(2 * (attempt + 1))
    raise RuntimeError(f"받기 실패: {url}")


def tile_xy(lat, lon, z):
    n = 2**z
    x = (lon + 180) / 360 * n
    lat_r = np.radians(lat)
    y = (1 - np.log(np.tan(lat_r) + 1 / np.cos(lat_r)) / math.pi) / 2 * n
    return x, y


def gsi_tile(layer: str, z: int, x: int, y: int):
    from PIL import Image

    body = fetch(GSI_URL.format(layer=layer, z=z, x=x, y=y), CACHE / "gsi" / layer / str(z) / str(x) / f"{y}.png")
    if body is None:
        return None
    rgb = np.asarray(Image.open(io.BytesIO(body)).convert("RGB")).astype(np.int64)
    v = (rgb[..., 0] << 16) + (rgb[..., 1] << 8) + rgb[..., 2]
    # 국토지리원 표고 타일 규격: 2^23은 값 없음, 그보다 크면 음수
    h = np.where(v < 2**23, v * 0.01, (v - 2**24) * 0.01).astype(np.float64)
    h[v == 2**23] = np.nan
    return h


def sample_gsi(layer: str, z: int, lat, lon):
    px, py = tile_xy(lat, lon, z)
    px, py = px * 256, py * 256
    tx0, tx1 = int(px.min() // 256), int(px.max() // 256)
    ty0, ty1 = int(py.min() // 256), int(py.max() // 256)
    mosaic = np.full(((ty1 - ty0 + 1) * 256, (tx1 - tx0 + 1) * 256), np.nan)
    for ty in range(ty0, ty1 + 1):
        for tx in range(tx0, tx1 + 1):
            tile = gsi_tile(layer, z, tx, ty)
            if tile is not None:
                mosaic[(ty - ty0) * 256 : (ty - ty0 + 1) * 256, (tx - tx0) * 256 : (tx - tx0 + 1) * 256] = tile
    # 픽셀 중심 기준 이중 선형 보간
    return bilinear(mosaic, px - tx0 * 256 - 0.5, py - ty0 * 256 - 0.5)


def bilinear(grid, fx, fy):
    h, w = grid.shape
    fx = np.clip(fx, 0, w - 1.001)
    fy = np.clip(fy, 0, h - 1.001)
    x0 = np.floor(fx).astype(int)
    y0 = np.floor(fy).astype(int)
    dx, dy = fx - x0, fy - y0
    a = grid[y0, x0]
    b = grid[y0, x0 + 1]
    c = grid[y0 + 1, x0]
    d = grid[y0 + 1, x0 + 1]
    return a * (1 - dx) * (1 - dy) + b * dx * (1 - dy) + c * (1 - dx) * dy + d * dx * dy


def sample_copernicus(code: str, lat, lon):
    import rasterio
    from rasterio.windows import from_bounds

    out = np.full(lat.shape, np.nan)
    for la in range(int(math.floor(lat.min())), int(math.floor(lat.max())) + 1):
        for lo in range(int(math.floor(lon.min())), int(math.floor(lon.max())) + 1):
            name = f"Copernicus_DSM_COG_10_N{la:02d}_00_E{lo:03d}_00_DEM"
            sel = (np.floor(lat) == la) & (np.floor(lon) == lo)
            if not sel.any():
                continue
            s, n = lat[sel].min() - 0.005, lat[sel].max() + 0.005
            w, e = lon[sel].min() - 0.005, lon[sel].max() + 0.005
            cache = CACHE / "copernicus" / f"{code}_{name}.npz"
            if cache.exists():
                saved = np.load(cache)
                grid, transform = saved["grid"], saved["transform"]
            else:
                with rasterio.open(COP_URL.format(name=name)) as src:
                    win = from_bounds(max(w, lo), max(s, la), min(e, lo + 1), min(n, la + 1), src.transform)
                    win = win.round_offsets().round_lengths()
                    grid = src.read(1, window=win).astype(np.float64)
                    t = src.window_transform(win)
                    transform = np.array([t.a, t.b, t.c, t.d, t.e, t.f])
                cache.parent.mkdir(parents=True, exist_ok=True)
                np.savez_compressed(cache, grid=grid, transform=transform)
            a, _, c0, _, e_, f0 = transform
            fx = (lon[sel] - c0) / a - 0.5
            fy = (lat[sel] - f0) / e_ - 0.5
            out[sel] = bilinear(grid, fx, fy)
    return out


def elevations(country: str, code: str, lat, lon):
    if country == "JP":
        # dem5a(레이저 5m) → dem5b(사진 측량 5m) → dem_png(10m) 순서로 빈칸을 채운다.
        h = sample_gsi("dem5a_png", 15, lat, lon)
        five = ~np.isnan(h)
        for layer, z in (("dem5b_png", 15), ("dem_png", 14)):
            hole = np.isnan(h)
            if hole.any():
                h[hole] = sample_gsi(layer, z, lat[hole], lon[hole])
            if layer == "dem5b_png":
                five = ~np.isnan(h)
        source_cells = 5.0 if five.mean() > 0.5 else 10.0
    else:
        h = sample_copernicus(code, lat, lon)
        source_cells = 30.0
    if np.isnan(h).any():
        # 바다나 자료 빈칸. 주변 평균으로 메운다(맵 가장자리 몇 칸 수준).
        h = fill_nan(h)
    return h, source_cells


def fill_nan(h):
    h = h.copy()
    for _ in range(50):
        hole = np.isnan(h)
        if not hole.any():
            break
        p = np.pad(h, 1, constant_values=np.nan)
        neigh = np.stack([p[:-2, 1:-1], p[2:, 1:-1], p[1:-1, :-2], p[1:-1, 2:]])
        mean = np.nanmean(np.where(np.isnan(neigh), np.nan, neigh), axis=0)
        h[hole] = mean[hole]
    return np.nan_to_num(h, nan=float(np.nanmin(h)))


def blur(h, sigma_cells):
    if sigma_cells < 0.5:
        return h
    r = int(math.ceil(sigma_cells * 3))
    k = np.exp(-0.5 * (np.arange(-r, r + 1) / sigma_cells) ** 2)
    k /= k.sum()
    p = np.pad(h, r, mode="edge")
    p = np.apply_along_axis(lambda row: np.convolve(row, k, mode="valid"), 1, p)
    p = np.apply_along_axis(lambda col: np.convolve(col, k, mode="valid"), 0, p)
    return p


# ---------- 등고선 ----------


def simplify(pts, tol):
    if len(pts) < 3:
        return pts
    a, b = np.asarray(pts[0]), np.asarray(pts[-1])
    arr = np.asarray(pts)
    ab = b - a
    n = np.hypot(*ab)
    if n == 0:
        d = np.hypot(*(arr - a).T)
    else:
        d = np.abs(ab[0] * (arr[:, 1] - a[1]) - ab[1] * (arr[:, 0] - a[0])) / n
    i = int(np.argmax(d))
    if d[i] <= tol:
        return [pts[0], pts[-1]]
    return simplify(pts[: i + 1], tol)[:-1] + simplify(pts[i:], tol)


def contour_lines(xs, ys, h):
    import contourpy

    gen = contourpy.contour_generator(xs, ys, h, line_type=contourpy.LineType.Separate)
    lo = math.ceil(float(h.min()) / CONTOUR_STEP_M) * CONTOUR_STEP_M
    hi = math.floor(float(h.max()) / CONTOUR_STEP_M) * CONTOUR_STEP_M
    out = []
    for level in range(lo, hi + 1, CONTOUR_STEP_M):
        for line in gen.lines(level):
            if len(line) < 2:
                continue
            length = float(np.hypot(*np.diff(line, axis=0).T).sum())
            closed = np.allclose(line[0], line[-1])
            if closed and length < MIN_LOOP_M:
                continue
            if length < 30:
                continue
            pts = simplify([tuple(p) for p in line.tolist()], SIMPLIFY_M)
            # 맵 한 변이 수 km라 1m 단위면 충분하다. 소수점을 버려 파일을 줄인다.
            rounded = []
            for x, y in pts:
                p = [int(round(x)), int(round(y))]
                if not rounded or rounded[-1] != p:
                    rounded.append(p)
            if len(rounded) < 2:
                continue
            out.append({"elevation": level, "major": level % MAJOR_STEP_M == 0, "pts": rounded})
    return out


# ---------- 결과 ----------


def grid_for(width, height, cells, margin):
    x0, y0 = -margin, -margin
    long_side = max(width, height) + margin * 2
    step = long_side / cells
    nx = int(math.ceil((width + margin * 2) / step)) + 1
    ny = int(math.ceil((height + margin * 2) / step)) + 1
    xs = x0 + np.arange(nx) * step
    ys = y0 + np.arange(ny) * step
    return xs, ys, step


def sample_map_grid(frame: Frame, country, code, xs, ys):
    mx, my = np.meshgrid(xs, ys)
    lat, lon = frame.to_geo(mx, my)
    return elevations(country, code, lat, lon)


def build_terrain(frame: Frame, country: str, code: str, width: float, height: float):
    """등고선, 3D 높이 격자, 고도 범위를 만든다. 화면 여백(4%)보다 조금 넓게 덮는다."""
    margin = max(width, height) * 0.08 + 60

    xs, ys, step = grid_for(width, height, CONTOUR_CELLS, margin)
    h, source_m = sample_map_grid(frame, country, code, xs, ys)
    sigma_m = 8.0 if country == "JP" else 30.0
    h_smooth = blur(h, sigma_m / step)
    contours = contour_lines(xs, ys, h_smooth)

    mxs, mys, mstep = grid_for(width, height, MESH_CELLS, margin)
    mh, _ = sample_map_grid(frame, country, code, mxs, mys)
    mh = blur(mh, (sigma_m * 0.6) / mstep)
    base = float(np.floor(mh.min()))
    q = np.clip(np.round((mh - base) * 10), 0, 65535).astype("<u2")
    header = struct.pack("<4sHHfffff", b"STR1", len(mxs), len(mys), mstep, float(mxs[0]), float(mys[0]), base, 0.1)
    mesh_bin = header + q.tobytes()

    def at(x, y):
        fx = (x - xs[0]) / step
        fy = (y - ys[0]) / step
        return float(bilinear(h_smooth, np.array([fx]), np.array([fy]))[0])

    return {
        "contours": contours,
        "mesh": mesh_bin,
        "min": round(float(h_smooth.min())),
        "max": round(float(h_smooth.max())),
        "at": at,
        "source_m": source_m,
    }
