"""카탈로그 PDF를 /catalog가 읽는 정적 파일로 바꾼다.

사용법:
  python scripts/catalog/build_catalog.py <spec.json> <pdf폴더> <출력폴더> [현재 index.json]

- spec.json: 브랜드 목록. 각 항목은 index.json의 브랜드 필드에 "file"(pdf폴더 안 파일 이름)을 더한 것이다.
- 출력: <출력폴더>/<code>/p###.webp, t###.webp, pages.json 그리고 <출력폴더>/index.json
- 현재 index.json을 주면 그 목록에 spec 브랜드를 더하거나 같은 code를 바꿔 끼운다.
  기존 브랜드가 하나라도 빠지면 멈춘다.

업로드(캐시 헤더는 기존과 같게):
  aws s3 sync <출력폴더> s3://snowthing-media-00001/public/catalogs/ --exclude "*" --include "*.webp" --cache-control "public, max-age=604800"
  aws s3 cp <출력폴더>/... 의 json 파일은 --cache-control "public, max-age=3600"
"""

import json
import sys
from pathlib import Path

import pymupdf
from PIL import Image

PAGE_LONG_EDGE = 2200
THUMB_LONG_EDGE = 400


def render(page, long_edge):
    zoom = long_edge / max(page.rect.width, page.rect.height)
    pix = page.get_pixmap(matrix=pymupdf.Matrix(zoom, zoom))
    return Image.frombytes("RGB", (pix.width, pix.height), pix.samples)


def build_brand(spec, pdf_dir, out_dir):
    doc = pymupdf.open(pdf_dir / spec["file"])
    brand_dir = out_dir / spec["code"]
    brand_dir.mkdir(parents=True, exist_ok=True)
    pages = []
    for i, page in enumerate(doc, start=1):
        image = render(page, PAGE_LONG_EDGE)
        image.save(brand_dir / f"p{i:03d}.webp", quality=80)
        pages.append({"no": i, "w": image.width, "h": image.height, "text": page.get_text().strip()})
        image.thumbnail((THUMB_LONG_EDGE, THUMB_LONG_EDGE))
        image.save(brand_dir / f"t{i:03d}.webp", quality=75)

    has_text = sum(len(p["text"]) for p in pages) > 200
    brand = {k: v for k, v in spec.items() if k != "file"}
    brand.update(type="PAGES", pageCount=len(pages), hasText=has_text, hasLayout=False)
    brand.setdefault("sections", [])
    (brand_dir / "pages.json").write_text(
        json.dumps({"code": brand["code"], "pages": pages}, ensure_ascii=False), encoding="utf-8"
    )
    print(f"{brand['code']}: {len(pages)}쪽, 원문 {'있음' if has_text else '없음'}")
    return brand


def merge_index(current, brands):
    by_code = {b["code"]: b for b in brands}
    merged = [by_code.pop(b["code"], b) for b in current["brands"]] + list(by_code.values())
    missing = {b["code"] for b in current["brands"]} - {b["code"] for b in merged}
    if missing:
        sys.exit(f"기존 브랜드가 빠졌다: {sorted(missing)}")
    return {**current, "brands": merged}


def main():
    spec_path, pdf_dir, out_dir = Path(sys.argv[1]), Path(sys.argv[2]), Path(sys.argv[3])
    current_path = Path(sys.argv[4]) if len(sys.argv) > 4 else None
    specs = json.loads(spec_path.read_text(encoding="utf-8"))
    brands = [build_brand(spec, pdf_dir, out_dir) for spec in specs]
    current = json.loads(current_path.read_text(encoding="utf-8")) if current_path else {"season": "26-27", "brands": []}
    index = merge_index(current, brands)
    (out_dir / "index.json").write_text(json.dumps(index, ensure_ascii=False), encoding="utf-8")
    print(f"index.json: 브랜드 {len(current['brands'])}개 → {len(index['brands'])}개")


if __name__ == "__main__":
    main()
