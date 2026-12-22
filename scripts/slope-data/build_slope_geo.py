"""슬로프 대표 좌표와 OSM 별칭을 slope 표에 채우는 마이그레이션을 만든다 (IKA-234).

파우더스처럼 OSM 코스를 쓰는 앱이 눈팅 슬로프와 짝을 맞출 때 쓴다. 입력은 운영과 같은 마이그레이션을 적용한 DB의 슬로프 목록(TSV)이다.

    resort_code<TAB>name<TAB>name_local<TAB>osm_way_ids

실행(저장소 루트):

    python -X utf8 scripts/slope-data/build_slope_geo.py slopes.tsv > database/production/083_migration_slope_geo.sql

- 대표 좌표: 슬로프에 묶인 선 가운데 가장 긴 선의 길이 중간 지점. 면으로 그린 슬로프(음수 ID)는 면 꼭짓점의 평균,
  공식 맵을 보고 그린 선(-10^12 아래 ID)은 manual의 draw 선을 쓴다.
- 별칭: 묶인 OSM 선의 이름 태그(name, name:ko, name:en, name:ja, piste:name, official_name, alt_name) 가운데
  눈팅 이름, 현지 이름과 다른 값. 여러 개면 " | "로 잇는다.
"""

from __future__ import annotations

import csv
import json
import math
import sys
import zlib
from pathlib import Path

HERE = Path(__file__).resolve().parent
sys.path.insert(0, str(HERE))

from build_slope_data import DRAWN_ID_BASE, load_manual, sql_str  # noqa: E402

NAME_TAGS = ("name", "name:ko", "name:en", "name:ja", "piste:name", "piste:name:en", "official_name", "alt_name")
ALIAS_MAX = 300


def meters(a, b):
    lat = math.radians((a[0] + b[0]) / 2)
    return math.hypot((b[0] - a[0]) * 111_320, (b[1] - a[1]) * 111_320 * math.cos(lat))


def midpoint(points):
    """선 길이의 가운데 지점."""
    if len(points) == 1:
        return points[0], 0.0
    total = sum(meters(a, b) for a, b in zip(points, points[1:]))
    half = total / 2
    walked = 0.0
    for a, b in zip(points, points[1:]):
        step = meters(a, b)
        if walked + step >= half and step > 0:
            t = (half - walked) / step
            return (a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t), total
        walked += step
    return points[-1], total


def main():
    # mysql -N 출력은 CSV 따옴표 규칙을 쓰지 않는다. "S" Ji처럼 이름 안의 큰따옴표를 지키려면 따옴표 처리를 끈다.
    rows = list(csv.reader(open(sys.argv[1], encoding="utf-8"), delimiter="\t", quoting=csv.QUOTE_NONE))
    osm_cache: dict[str, dict[int, dict]] = {}
    drawn_cache: dict[str, dict[int, list]] = {}
    out = []
    filled = 0
    for code, name, name_local, way_ids in rows:
        if code not in osm_cache:
            path = HERE / "osm" / f"{code}.json"
            elements = json.loads(path.read_text(encoding="utf-8"))["elements"] if path.exists() else []
            osm_cache[code] = {e["id"]: e for e in elements if e.get("type") == "way"}
            drawn = {}
            for manual_name, value in load_manual(code).items():
                if isinstance(value, dict) and value.get("draw"):
                    way_id = -(DRAWN_ID_BASE + zlib.crc32(f"{code}:{manual_name}".encode()) % 10**9)
                    drawn[way_id] = [tuple(p) for p in value["draw"]]
            drawn_cache[code] = drawn
        ways = osm_cache[code]
        best = None
        aliases = []
        for raw in [w for w in way_ids.split(",") if w.strip()]:
            way_id = int(raw)
            if way_id <= -DRAWN_ID_BASE:
                pts = drawn_cache[code].get(way_id)
                if pts:
                    point, length = midpoint(pts)
                    if best is None or length > best[1]:
                        best = (point, length)
                continue
            element = ways.get(abs(way_id))
            if element is None:
                continue
            geometry = [(p["lat"], p["lon"]) for p in element.get("geometry", [])]
            if not geometry:
                continue
            if way_id < 0:
                ring = geometry[:-1] if geometry[0] == geometry[-1] else geometry
                point = (sum(p[0] for p in ring) / len(ring), sum(p[1] for p in ring) / len(ring))
                length = sum(meters(a, b) for a, b in zip(geometry, geometry[1:])) / 2
            else:
                point, length = midpoint(geometry)
            if best is None or length > best[1]:
                best = (point, length)
            tags = element.get("tags") or {}
            for tag in NAME_TAGS:
                for value in (tags.get(tag) or "").split(";"):
                    value = value.strip()
                    if value and value not in (name, name_local) and value not in aliases:
                        aliases.append(value)
        alias_text = " | ".join(aliases)
        while len(alias_text) > ALIAS_MAX and aliases:
            aliases.pop()
            alias_text = " | ".join(aliases)
        if best is None and not alias_text:
            continue
        filled += 1
        lat = f"{best[0][0]:.6f}" if best else "NULL"
        lon = f"{best[0][1]:.6f}" if best else "NULL"
        out.append(
            "UPDATE `slope` s JOIN `resort` r ON r.`resort_id` = s.`resort_id` "
            f"SET s.`center_lat` = {lat}, s.`center_lon` = {lon}, s.`osm_aliases` = {sql_str(alias_text or None)} "
            f"WHERE r.`code` = {sql_str(code)} AND s.`name` = {sql_str(name)};"
        )
    print(HEADER)
    print("\n".join(out))
    print(f"슬로프 {len(rows)}개 중 {filled}개에 값을 채웠다", file=sys.stderr)


HEADER = """-- IKA-234 파우더스 연동. 슬로프에 대표 좌표와 OSM 별칭을 더한다.
-- center_lat, center_lon: 슬로프에 묶인 선 가운데 가장 긴 선의 길이 중간 지점(WGS84). 선이 없으면 NULL.
-- osm_aliases: 묶인 OSM 선의 이름 태그 가운데 눈팅 이름, 현지 이름과 다른 값을 " | "로 이은 것. 없으면 NULL.
-- 아래 UPDATE는 scripts/slope-data/build_slope_geo.py가 만든다. 손으로 고치지 않는다.
-- 실행 순서: 이 마이그레이션을 적용한 뒤 새 애플리케이션을 배포한다. NULL 칸을 더하기만 하므로 이전 애플리케이션과도 호환된다.
-- 번호: 다른 작업이 같은 번호를 먼저 머지하면 다음 번호로 바꾼다.
-- 여러 번 실행해도 안전하다 (컬럼은 있는지 확인한 뒤 더하고, UPDATE는 같은 값을 다시 쓴다).
SET NAMES utf8mb4;

DELIMITER $$

DROP PROCEDURE IF EXISTS `apply_083_slope_geo_columns`$$
CREATE PROCEDURE `apply_083_slope_geo_columns`()
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM information_schema.columns
        WHERE table_schema = DATABASE()
          AND table_name = 'slope'
          AND column_name = 'center_lat'
    ) THEN
        ALTER TABLE `slope`
            ADD COLUMN `center_lat` DECIMAL(9,6) NULL COMMENT '대표 좌표 위도(가장 긴 선의 중간)',
            ADD COLUMN `center_lon` DECIMAL(9,6) NULL COMMENT '대표 좌표 경도(가장 긴 선의 중간)',
            ADD COLUMN `osm_aliases` VARCHAR(300) NULL COMMENT 'OSM 이름 태그 별칭(세로 막대로 구분)',
            ALGORITHM=INSTANT;
    END IF;
END$$

DELIMITER ;

CALL `apply_083_slope_geo_columns`();
DROP PROCEDURE IF EXISTS `apply_083_slope_geo_columns`;
"""


if __name__ == "__main__":
    main()
