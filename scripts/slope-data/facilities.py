"""IKA-143 코스 맵의 시설 위치를 만든다.

- OSM: 맵 범위 안의 시설을 Overpass로 한 번 받아 osm/facilities/{CODE}.json에 둔다(없을 때만 받는다).
- 일본: OSM 시설을 종류별로 거른다.
- 일본: OSM 시설 중 슬로프나 리프트 선에서 120m 안의 것만 쓴다(리조트 안만, 2026-12-11 사용자 결정).
  리프트 역은 리프트 선과 타는 곳 표시와 겹쳐 뺀다.
- 국내: 리조트 공식 자료에 있는 것만 쓴다(2026-11-25 원칙). manual/{CODE}.json의 _facilities에 적는다.
  _facilities가 없는 국내 리조트는 시설을 그리지 않는다. 위치는 셋 중 하나다.
  - {"lift": "맵의 리프트 이름", "end": "top" | "bottom"}: 리프트 위 또는 아래 끝(정상 레스토랑, 베이스 매표소 등)
  - {"osm": "w123"}: OSM 요소(건물 면 등)의 가운데
  - {"at": [위도, 경도]}: 위 둘로 안 될 때만
"""

from __future__ import annotations

import json
import math
import re
import time
import urllib.parse
import urllib.request
from pathlib import Path

HERE = Path(__file__).resolve().parent
OSM_DIR = HERE / "osm" / "facilities"
OVERPASS = (
    "https://overpass-api.de/api/interpreter",
    "https://overpass.private.coffee/api/interpreter",
)

KINDS = ("base", "ticket", "rental", "station", "restaurant", "parking", "patrol")

QUERY = """[out:json][timeout:90];
(
  nwr["amenity"~"^(restaurant|cafe|fast_food|food_court|parking|first_aid|ticket)$"]({bbox});
  nwr["shop"~"^(ski|rental|ticket)$"]({bbox});
  nwr["aerialway"="station"]({bbox});
  nwr["emergency"~"^(ski_rescue|first_aid)$"]({bbox});
  nwr["building"]["name"]({bbox});
);
out tags center bb;
"""

# 큰 주차장만 그린다(m²). 작은 주차 면은 맵을 어지럽힌다.
MIN_PARKING_M2 = 3000
# 일본 OSM 시설은 슬로프, 리프트 선에서 이 거리(m) 안만 쓴다. 베이스 마을 식당가를 뺀다.
NEAR_LINE_M = 120
# 이름이 시설 종류뿐인 OSM 점(어디인지 알려 주지 않음)
GENERIC_NAMES = {"リフト乗り場", "チケット売り場", "駐車場"}
# 일본 OSM은 베이스 건물을 이름 있는 건물로만 그린 곳이 많다. 이름에 이 말이 있으면 베이스로 본다.
# 숙소는 리조트 안 시설로 보지 않는다(하우스라는 이름의 펜션이 있어 슬로프, 리프트 120m 안만 쓴다).
BASE_NAME = re.compile(r"センター|ハウス|テラス|プラザ|山荘|ロッジ|center|house|terrace|plaza|lodge", re.IGNORECASE)
LODGING_NAME = re.compile(r"ホテル|hotel|ペンション|pension|chalet|hostel|コテージ|cottage|旅館|民宿", re.IGNORECASE)


def fetch_osm(code: str, bbox: tuple[float, float, float, float]):
    path = OSM_DIR / f"{code}.json"
    if path.exists():
        return json.loads(path.read_text(encoding="utf-8"))
    s, w, n, e = bbox
    body = urllib.parse.urlencode({"data": QUERY.format(bbox=f"{s:.5f},{w:.5f},{n:.5f},{e:.5f}")}).encode()
    for attempt in range(6):
        try:
            url = OVERPASS[attempt % len(OVERPASS)]
            time.sleep(3)
            req = urllib.request.Request(url, data=body, headers={"User-Agent": "snowthing-slope-map-builder"})
            with urllib.request.urlopen(req, timeout=120) as res:
                data = json.loads(res.read())
            OSM_DIR.mkdir(parents=True, exist_ok=True)
            path.write_text(json.dumps(data, ensure_ascii=False, indent=1), encoding="utf-8")
            return data
        except Exception:  # noqa: BLE001 - Overpass는 자주 429, 504를 준다. 잠시 뒤 다시 받는다.
            time.sleep(15 * (attempt + 1))
    raise RuntimeError(f"{code}: Overpass 시설 받기 실패")


def kind_of(tags: dict) -> str | None:
    amenity, shop = tags.get("amenity"), tags.get("shop")
    name = tags.get("name") or ""
    if tags.get("tourism") in ("hotel", "guest_house", "hostel", "chalet", "apartment") or LODGING_NAME.search(name):
        return None
    if tags.get("aerialway") == "station":
        return None
    if amenity in ("restaurant", "cafe", "fast_food", "food_court"):
        return "restaurant"
    if amenity == "parking":
        return "parking"
    if amenity == "ticket" or shop == "ticket":
        return "ticket"
    if shop in ("ski", "rental"):
        return "rental"
    if amenity == "first_aid" or tags.get("emergency") in ("ski_rescue", "first_aid"):
        return "patrol"
    if tags.get("building") and BASE_NAME.search(name):
        return "base"
    return None


def label_of(tags: dict, kind: str, country: str) -> str | None:
    name = tags.get("name:ja") or tags.get("name") if country == "JP" else tags.get("name:ko") or tags.get("name")
    # 주차장은 "場内1"처럼 번호만 있는 이름이 있어, 주차장이라는 말이 없으면 "주차장"으로 쓴다.
    if kind == "parking" and name and not re.search(r"駐車|parking|주차", name, re.IGNORECASE):
        name = None
    if name:
        return name
    return {"parking": "주차장", "patrol": "패트롤", "ticket": "매표소", "rental": "렌탈"}.get(kind)


def position(el: dict):
    """점은 그 자리, 면은 가운데. Overpass "out tags center bb"는 면에 bounds만 주는 경우가 있어 상자 가운데를 쓴다."""
    if "lat" in el:
        return {"lat": el["lat"], "lon": el["lon"]}
    if el.get("center"):
        return el["center"]
    b = el.get("bounds")
    if b:
        return {"lat": (b["minlat"] + b["maxlat"]) / 2, "lon": (b["minlon"] + b["maxlon"]) / 2}
    return None


def area_m2(el: dict) -> float:
    """요소 경계 상자의 넓이. 점(node)은 0이다."""
    b = el.get("bounds")
    if not b:
        return 0.0
    dy = (b["maxlat"] - b["minlat"]) * 110540
    dx = (b["maxlon"] - b["minlon"]) * 111320 * 0.75
    return dx * dy


def from_osm(data: dict, country: str):
    out = []
    for el in data.get("elements", []):
        tags = el.get("tags", {})
        kind = kind_of(tags)
        if not kind:
            continue
        pos = position(el)
        if not pos:
            continue
        if kind == "parking" and area_m2(el) < MIN_PARKING_M2:
            continue
        label = label_of(tags, kind, country)
        if not label or label in GENERIC_NAMES:
            continue
        out.append({"osm": f"{el['type'][0]}{el['id']}", "kind": kind, "name": label, "lat": pos["lat"], "lon": pos["lon"]})
    return out


def osm_index(data: dict):
    index = {}
    for el in data.get("elements", []):
        pos = position(el)
        if pos:
            index[f"{el['type'][0]}{el['id']}"] = (pos["lat"], pos["lon"], el.get("tags", {}))
    return index


def seg_dist(p, a, b):
    dx, dy = b[0] - a[0], b[1] - a[1]
    length = dx * dx + dy * dy
    t = 0 if length == 0 else max(0, min(1, ((p[0] - a[0]) * dx + (p[1] - a[1]) * dy) / length))
    return math.hypot(p[0] - a[0] - t * dx, p[1] - a[1] - t * dy)


def near_lines(p, ways, limit):
    return any(
        seg_dist(p, w["pts"][i], w["pts"][i + 1]) <= limit for w in ways for i in range(len(w["pts"]) - 1)
    )


def build_facilities(code: str, country: str, manual: dict, frame, width: float, height: float, ways: list[dict]):
    """맵 좌표의 시설 목록. 맵 범위 밖(여백 포함)은 뺀다. ways는 맵 JSON의 선(리프트는 아래에서 위로)."""
    margin = max(width, height) * 0.04
    corners = [frame.to_geo(x, y) for x in (-margin, width + margin) for y in (-margin, height + margin)]
    bbox = (
        min(c[0] for c in corners),
        min(c[1] for c in corners),
        max(c[0] for c in corners),
        max(c[1] for c in corners),
    )
    data = fetch_osm(code, bbox)
    manual_items = "_facilities" in manual
    if manual_items:
        index = osm_index(data)
        lifts = {w["name"]: w for w in ways if w["kind"] == "lift" and w["name"]}
        items = []
        for f in manual["_facilities"]:
            if f.get("lift"):
                if f["lift"] not in lifts:
                    raise ValueError(f"{code} 시설 {f['name']}: 맵에 없는 리프트 {f['lift']}")
                pts = lifts[f["lift"]]["pts"]
                items.append({"kind": f["kind"], "name": f["name"], "xy": pts[-1] if f.get("end") == "top" else pts[0]})
                continue
            if f.get("osm"):
                if f["osm"] not in index:
                    raise ValueError(f"{code} 시설 {f['name']}: OSM에 없는 요소 {f['osm']}")
                lat, lon, _ = index[f["osm"]]
            else:
                lat, lon = f["at"]
            items.append({"kind": f["kind"], "name": f["name"], "lat": lat, "lon": lon})
    elif country == "JP":
        items = from_osm(data, country)
    else:
        items = []
    out = []
    seen = set()
    for f in items:
        if f["kind"] not in KINDS:
            raise ValueError(f"{code} 시설 종류 {f['kind']}")
        x, y = f["xy"] if "xy" in f else frame.to_map(f["lat"], f["lon"])
        if not (-margin <= x <= width + margin and -margin <= y <= height + margin):
            continue
        if not manual_items and not near_lines((x, y), ways, NEAR_LINE_M):
            continue
        key = (f["kind"], f["name"])
        if key in seen:
            continue
        seen.add(key)
        out.append({"kind": f["kind"], "name": f["name"], "pt": [round(x), round(y)]})
    return out
