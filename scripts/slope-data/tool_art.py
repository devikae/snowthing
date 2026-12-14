"""라이더 도구 카드 뒤에 까는 슬로프맵 그림을 만든다.

실제 슬로프맵 JSON(frontend/public/slope-maps)에서 등고선과 코스를 가져와 작은 SVG 경로로 줄인다.
결과는 frontend/app/tools/toolArtPaths.ts. 맵을 다시 만들면 이것도 다시 돌린다.
"""
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
MAPS = ROOT / "frontend" / "public" / "slope-maps"
OUT = ROOT / "frontend" / "app" / "tools" / "toolArtPaths.ts"
SIZE = 360  # 긴 변 길이(viewBox)
TOLERANCE = 2  # 줄인 뒤 좌표 기준 단순화 허용 오차. 등고선은 20m 간격만 담는다(파일 크기)
ART = {"kr": "high1", "jp": "niseko-hirafu"}


def simplify(pts, tol):
    if len(pts) < 3:
        return pts
    (x1, y1), (x2, y2) = pts[0], pts[-1]
    dx, dy = x2 - x1, y2 - y1
    norm = (dx * dx + dy * dy) ** 0.5 or 1
    far, idx = 0, 0
    for i, (x, y) in enumerate(pts[1:-1], 1):
        d = abs(dy * x - dx * y + x2 * y1 - y2 * x1) / norm
        if d > far:
            far, idx = d, i
    if far <= tol:
        return [pts[0], pts[-1]]
    return simplify(pts[: idx + 1], tol)[:-1] + simplify(pts[idx:], tol)


def path(pts, k):
    pts = simplify([(x * k, y * k) for x, y in pts], TOLERANCE)
    return "M" + "L".join(f"{round(x)} {round(y)}" for x, y in pts)


def build(name):
    d = json.loads((MAPS / f"{name}.json").read_text(encoding="utf-8"))
    k = SIZE / max(d["width"], d["height"])
    contours = [path(c["pts"], k) for c in d["contours"] if c["elevation"] % 20 == 0 and len(c["pts"]) > 2]
    pistes = {}
    lifts = []
    for w in d["ways"]:
        if w["kind"] == "lift":
            lifts.append(path(w["pts"], k))
        elif w["kind"] == "piste" and w.get("difficulty"):
            pistes.setdefault(w["difficulty"], []).append(path(w["pts"], k))
    return {
        "w": round(d["width"] * k),
        "h": round(d["height"] * k),
        "contours": "".join(contours),
        "lifts": "".join(lifts),
        "pistes": {diff: "".join(p) for diff, p in sorted(pistes.items())},
    }


body = {key: build(name) for key, name in ART.items()}
OUT.write_text(
    "// scripts/slope-data/tool_art.py로 만든다. 직접 고치지 않는다.\n"
    f"// 국내: {ART['kr']}, 일본: {ART['jp']} 슬로프맵에서 등고선과 코스를 줄여 담았다.\n"
    f"export const SLOPE_ART = {json.dumps(body, ensure_ascii=False)} as const;\n",
    encoding="utf-8",
)
print(OUT, OUT.stat().st_size)
