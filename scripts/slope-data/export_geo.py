"""국내 리조트 코스 맵을 위도, 경도로 내보낸다(파우더스 지도 보정용).

슬로프맵 화면의 맵 파일(frontend/public/slope-maps/{resort-code}.json)은 미터 평면 좌표라 다른 앱이 지도 위에 올릴 수 없다.
이 스크립트는 build_map과 같은 입력(osm/, manual/, specs/)으로 맵을 다시 만들고, 좌표를 위도, 경도로 되돌려
frontend/public/slope-maps/geo/{resort-code}.json에 쓴다. 공개 주소는 https://snowthing.org/slope-maps/geo/{resort-code}.json 이다.

담는 것
- lifts: 공식 이름이 있는 리프트(manual의 _lifts, 운행하지 않는 리프트는 빠진다). 선은 아래(탑승)에서 위(하차) 방향.
- slopes: 공식 슬로프마다 맵에 그린 선(OSM 선, 면 슬로프의 가운데 선, 공식 슬로프맵을 보고 그린 선). 선은 OSM 관례대로 위에서 아래 방향.

파우더스 서버가 이 파일로 OSM 지도의 리프트에 공식 이름을 붙이고, OSM에 없는 슬로프(직접 그린 선)를 더한다.
실행: python -X utf8 scripts/slope-data/export_geo.py  (저장소 루트에서, 고도 자료는 받지 않는다)
"""

from __future__ import annotations

import json
import sys

import build_slope_data as b

GEO_DIR = b.MAP_DIR / "geo"
FORMAT = "snowthing-slope-geo"


def to_geo(frame, pts):
    out = []
    for x, y in pts:
        lat, lon = frame.to_geo(x, y)
        out.append([round(lon, 6), round(lat, 6)])
    return out


def export(code, slopes):
    map_json, match = b.build_map(code, slopes, official_only=True, country="KR", with_terrain=False)
    if not map_json or not match:
        return None
    frame = map_json.pop("_frame")
    matched, _ = match
    slope_of = {w: name for name, ways in matched.items() for w in ways}
    lifts = []
    by_slope: dict[str, list[dict]] = {}
    for w in map_json["ways"]:
        if w["kind"] == "lift":
            if w["name"]:
                lifts.append(
                    {"osmWayId": w["id"], "name": w["name"], "liftType": w["liftType"], "coordinates": to_geo(frame, w["pts"])}
                )
            continue
        name = slope_of.get(w["id"])
        if name is None:
            continue
        by_slope.setdefault(name, []).append(
            {"id": w["id"], "drawn": bool(w.get("drawn")), "coordinates": to_geo(frame, w["pts"])}
        )
    ordered = [s["name"] for s in slopes if s["name"] in by_slope]
    return {
        "format": FORMAT,
        "version": 1,
        "resortCode": code,
        "attribution": map_json["attribution"],
        "lifts": lifts,
        "slopes": [{"name": name, "ways": by_slope[name]} for name in ordered],
    }


def main():
    specs, jp_codes = b.load_specs()
    only = [a.split("=", 1)[1] for a in sys.argv if a.startswith("--only=")]
    staged = {}
    for code, slopes in specs.items():
        if code in jp_codes or (only and code not in only[0].split(",")):
            continue
        geo = export(code, slopes)
        if geo is None:
            continue
        staged[f"{code.lower().replace('_', '-')}.json"] = json.dumps(geo, ensure_ascii=False, separators=(",", ":"))
        print(f"{code}: 리프트 {len(geo['lifts'])}, 슬로프 {len(geo['slopes'])}/{len(slopes)}")
    GEO_DIR.mkdir(parents=True, exist_ok=True)
    for name, body in staged.items():
        (GEO_DIR / name).write_text(body + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
