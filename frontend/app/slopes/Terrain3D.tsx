"use client";

// IKA-143 3D 지형 보기. 2D 맵과 같은 좌표(미터, 정상이 위)를 그대로 쓴다.
// inline: 맵 칸 안에서 2D 대신 보인다. 휴대폰에서는 한 손가락이 페이지 스크롤, 두 손가락이 돌리기와 확대다.
// inline이 아니면 화면 가득 연다(크게 보기).
// 지형: /slope-maps/terrain/{resort}.bin 높이 격자. 슬로프와 리프트는 지형 높이를 따라 띄워 그린다.
// 한 손가락으로 돌리고 두 손가락으로 확대, 이동한다. 화면은 조작이 있을 때만 다시 그린다(배터리).

import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import * as THREE from "three";
import { OrbitControls } from "three/addons/controls/OrbitControls.js";
import { Line2 } from "three/addons/lines/Line2.js";
import { LineGeometry } from "three/addons/lines/LineGeometry.js";
import { LineMaterial } from "three/addons/lines/LineMaterial.js";
import styles from "./slopeSpecs.module.css";
import { indexWays, type Pt } from "./SlopeMapViews";
import { resortSlug, type Difficulty, type MapWay, type SlopeItem, type SlopeMap } from "./specs";

// 높이를 조금 키워 완만한 국내 슬로프도 굴곡이 보이게 한다.
const EXAGGERATION = 1.25;
const PISTE_LIFT_M = 4;
const LIFT_LIFT_M = 14;
const DENSIFY_M = 8;

type Props = {
  resortCode: string;
  map: SlopeMap;
  slopes: SlopeItem[];
  difficulty: Difficulty | null;
  focused: SlopeItem | null;
  onSlope: (slope: SlopeItem | null) => void;
  inline?: boolean;
  onClose?: () => void;
  children?: React.ReactNode;
};

type Grid = {
  cols: number;
  rows: number;
  cell: number;
  x0: number;
  y0: number;
  base: number;
  heights: Float32Array;
};

async function loadGrid(resortCode: string): Promise<Grid | null> {
  const response = await fetch(`/slope-maps/terrain/${resortSlug(resortCode)}.bin`);
  if (!response.ok) return null;
  const buffer = await response.arrayBuffer();
  const view = new DataView(buffer);
  if (String.fromCharCode(...new Uint8Array(buffer, 0, 4)) !== "STR1") return null;
  const cols = view.getUint16(4, true);
  const rows = view.getUint16(6, true);
  const cell = view.getFloat32(8, true);
  const x0 = view.getFloat32(12, true);
  const y0 = view.getFloat32(16, true);
  const base = view.getFloat32(20, true);
  const scale = view.getFloat32(24, true);
  const raw = new Uint16Array(buffer, 28, cols * rows);
  const heights = new Float32Array(raw.length);
  for (let i = 0; i < raw.length; i += 1) heights[i] = raw[i] * scale;
  return { cols, rows, cell, x0, y0, base, heights };
}

// 격자 기준 높이(최저점 0, m). 격자 밖은 가장자리 값.
function heightAt(grid: Grid, x: number, y: number) {
  const fx = Math.min(grid.cols - 1.001, Math.max(0, (x - grid.x0) / grid.cell));
  const fy = Math.min(grid.rows - 1.001, Math.max(0, (y - grid.y0) / grid.cell));
  const i = Math.floor(fx);
  const j = Math.floor(fy);
  const dx = fx - i;
  const dy = fy - j;
  const at = (a: number, b: number) => grid.heights[b * grid.cols + a];
  return at(i, j) * (1 - dx) * (1 - dy) + at(i + 1, j) * dx * (1 - dy) + at(i, j + 1) * (1 - dx) * dy + at(i + 1, j + 1) * dx * dy;
}

function densify(pts: Pt[], step: number): Pt[] {
  const out: Pt[] = [];
  for (let i = 0; i < pts.length - 1; i += 1) {
    const [a, b] = [pts[i], pts[i + 1]];
    const n = Math.max(1, Math.ceil(Math.hypot(b[0] - a[0], b[1] - a[1]) / step));
    for (let k = 0; k < n; k += 1) out.push([a[0] + ((b[0] - a[0]) * k) / n, a[1] + ((b[1] - a[1]) * k) / n]);
  }
  if (pts.length) out.push(pts[pts.length - 1]);
  return out;
}

function cssColor(name: string, fallback: string) {
  const value = getComputedStyle(document.documentElement).getPropertyValue(name).trim();
  return new THREE.Color(value || fallback);
}

const difficultyVar = (difficulty: Difficulty | null) => `--slope-${(difficulty ?? "NONE").toLowerCase()}`;

function liftKey(value: string | null) {
  return (value ?? "")
    .replace(/\(.*?\)/g, "")
    .replace(/리프트|[\s\-_.]/g, "")
    .replace("곤도라", "곤돌라")
    .toLowerCase();
}

type LabelSpec = {
  key: string;
  text: string;
  world: THREE.Vector3;
  kind: "slope" | "lift" | "facility";
  priority: number;
  color?: string;
  // 카메라가 이 거리(m)보다 가까울 때만 보인다(식당 이름처럼 많고 덜 중요한 것)
  near?: number;
};

type Scene = {
  renderer: THREE.WebGLRenderer;
  camera: THREE.PerspectiveCamera;
  controls: OrbitControls;
  scene: THREE.Scene;
  pistes: {
    way: MapWay;
    slope: SlopeItem | null;
    line: Line2;
    material: LineMaterial;
    casing: Line2;
    screenPts: THREE.Vector3[];
  }[];
  lifts: {
    way: MapWay;
    line: Line2;
    material: LineMaterial;
    start: THREE.Vector3;
    mid: THREE.Vector3;
  }[];
  materials: LineMaterial[];
  facilities: { name: string; kind: string; world: THREE.Vector3 }[];
  size: number;
  home: { position: THREE.Vector3; target: THREE.Vector3 };
  render: () => void;
  dispose: () => void;
};

export default function Terrain3D({ resortCode, map, slopes, difficulty, focused, onSlope, inline = false, onClose, children }: Props) {
  const stage = useRef<HTMLDivElement>(null);
  const canvasHost = useRef<HTMLDivElement>(null);
  const labelLayer = useRef<HTMLDivElement>(null);
  const sceneRef = useRef<Scene | null>(null);
  const [status, setStatus] = useState<"loading" | "ready" | "missing">("loading");
  const slopeByWay = useMemo(() => indexWays(slopes), [slopes]);
  const labelsRef = useRef<LabelSpec[]>([]);
  const [labels, setLabels] = useState<LabelSpec[]>([]);

  // 화면 가득 볼 때만 페이지 스크롤을 막고 Esc로 닫는다.
  useEffect(() => {
    if (inline || !onClose) return;
    const key = (event: KeyboardEvent) => event.key === "Escape" && onClose();
    const overflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    window.addEventListener("keydown", key);
    return () => {
      document.body.style.overflow = overflow;
      window.removeEventListener("keydown", key);
    };
  }, [inline, onClose]);

  // 이름표는 매 프레임 화면 좌표로 옮기고, 우선순위대로 겹치는 것은 숨긴다.
  const placeLabels = useCallback((camera: THREE.Camera, width: number, height: number) => {
    const layer = labelLayer.current;
    if (!layer) return;
    const taken: [number, number, number, number][] = [];
    const nodes = new Map<string, HTMLElement>();
    for (const node of Array.from(layer.children) as HTMLElement[]) nodes.set(node.dataset.key!, node);
    const ordered = [...labelsRef.current].sort((a, b) => a.priority - b.priority);
    const v = new THREE.Vector3();
    for (const label of ordered) {
      const node = nodes.get(label.key);
      if (!node) continue;
      if (label.near && camera.position.distanceTo(label.world) > label.near) {
        node.style.visibility = "hidden";
        continue;
      }
      v.copy(label.world).project(camera);
      const x = ((v.x + 1) / 2) * width;
      const y = ((1 - v.y) / 2) * height;
      const w = node.offsetWidth;
      const h = node.offsetHeight;
      const box: [number, number, number, number] = [x - w / 2, y - h - 6, x + w / 2, y - 6];
      const visible =
        v.z < 1 &&
        box[0] > 0 &&
        box[2] < width &&
        box[1] > 0 &&
        box[3] < height - 30 && // 아래 안내 글과 처음 시점 버튼 자리는 비운다
        !taken.some((t) => box[0] < t[2] + 4 && box[2] > t[0] - 4 && box[1] < t[3] + 2 && box[3] > t[1] - 2);
      node.style.visibility = visible ? "visible" : "hidden";
      if (visible) {
        taken.push(box);
        node.style.transform = `translate(${box[0]}px, ${box[1]}px)`;
      }
    }
  }, []);

  // 장면 만들기. 맵과 리조트가 바뀔 때만 다시 만든다.
  useEffect(() => {
    let alive = true;
    const node = stage.current;
    const host = canvasHost.current;
    if (!node || !host) return;
    loadGrid(resortCode)
      .catch(() => null)
      .then((grid) => {
        if (!alive) return;
        if (!grid) {
          setStatus("missing");
          return;
        }
        const built = buildScene(node, host, map, grid, slopeByWay, placeLabels, inline);
        sceneRef.current = built;
        labelsRef.current = [];
        setStatus("ready");
      });
    return () => {
      alive = false;
      sceneRef.current?.dispose();
      sceneRef.current = null;
    };
  }, [resortCode, map, slopeByWay, placeLabels, inline]);

  // 난이도 거르기, 누른 슬로프 강조. 선 색과 굵기, 이름표만 바꾼다.
  useEffect(() => {
    const built = sceneRef.current;
    if (!built || status !== "ready") return;
    const next = applyFocus(built, difficulty, focused);
    labelsRef.current = next;
    setLabels(next);
  }, [status, difficulty, focused]);

  // 이름표 DOM이 바뀐 뒤 한 번 그린다.
  useEffect(() => {
    sceneRef.current?.render();
  }, [labels]);

  // 누른 곳에서 가장 가까운 슬로프(화면 18px 안)를 고른다. 끌어서 돌린 경우는 누른 것으로 보지 않는다.
  const down = useRef<[number, number] | null>(null);
  const onPointerDown = (event: React.PointerEvent) => {
    down.current = [event.clientX, event.clientY];
  };
  const onPointerUp = (event: React.PointerEvent) => {
    const start = down.current;
    down.current = null;
    const built = sceneRef.current;
    if (!start || !built || Math.hypot(event.clientX - start[0], event.clientY - start[1]) > 6) return;
    const box = built.renderer.domElement.getBoundingClientRect();
    const px = event.clientX - box.left;
    const py = event.clientY - box.top;
    const nearest = new Map<number, { slope: SlopeItem; d: number }>();
    const v = new THREE.Vector3();
    for (const item of built.pistes) {
      if (!item.slope || (difficulty && item.slope.difficulty !== difficulty)) continue;
      for (const p of item.screenPts) {
        v.copy(p).project(built.camera);
        if (v.z > 1) continue;
        const d = Math.hypot(((v.x + 1) / 2) * box.width - px, ((1 - v.y) / 2) * box.height - py);
        if (d < 18 && d < (nearest.get(item.slope.id)?.d ?? Infinity)) nearest.set(item.slope.id, { slope: item.slope, d });
      }
    }
    const hits = [...nearest.values()].sort((a, b) => a.d - b.d);
    if (hits.length === 0) {
      onSlope(null);
      return;
    }
    // 2D와 같이, 선이 겹친 곳은 다시 누르면 겹친 다음 코스로 넘어간다.
    const tied = hits.filter((hit) => hit.d - hits[0].d < 4).sort((a, b) => a.slope.id - b.slope.id);
    const current = tied.findIndex((hit) => hit.slope.id === focused?.id);
    onSlope(current >= 0 && tied.length > 1 ? tied[(current + 1) % tied.length].slope : hits[0].slope);
  };

  const resetView = () => {
    const built = sceneRef.current;
    if (!built) return;
    built.camera.position.copy(built.home.position);
    built.controls.target.copy(built.home.target);
    built.controls.update();
    built.render();
  };

  const coarse = typeof window !== "undefined" && window.matchMedia("(pointer: coarse)").matches;
  const hint = inline && coarse ? "두 손가락으로 돌리기와 확대" : coarse ? "끌어서 돌리기, 두 손가락으로 확대" : "끌어서 돌리기, 휠로 확대";
  const stageView = (
    <div ref={stage} className={inline ? styles.terrainInline : styles.terrainStage} onPointerDown={onPointerDown} onPointerUp={onPointerUp}>
      <div ref={canvasHost} className={styles.terrainCanvasHost} />
      <div ref={labelLayer} className={styles.terrainLabels} aria-hidden="true">
        {labels.map((label) => (
          <span key={label.key} data-key={label.key} data-kind={label.kind} style={label.color ? { color: label.color } : undefined}>
            {label.text}
          </span>
        ))}
      </div>
      {status === "loading" && <p className={styles.terrainStatus}>3D 지형을 불러오는 중입니다.</p>}
      {status === "missing" && <p className={styles.terrainStatus}>이 리조트는 아직 3D 지형이 없습니다.</p>}
      <p className={inline ? styles.terrainHintInline : styles.terrainHint}>{hint}</p>
      <button type="button" className={styles.terrainReset} aria-label="처음 시점으로" onClick={resetView} onPointerDown={(event) => event.stopPropagation()}>
        <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
          restart_alt
        </span>
      </button>
    </div>
  );
  if (inline) return stageView;

  return (
    <div className={styles.zoomOverlay} role="dialog" aria-modal="true" aria-label="3D 지형 보기">
      {stageView}
      <button type="button" className={styles.zoomClose} onClick={onClose} aria-label="3D 지형 닫기">
        <span data-nosnippet className="material-symbols-outlined" aria-hidden="true">
          close
        </span>
      </button>
      <div className={styles.zoomBottom}>
        {children}
        <p className={styles.attribution}>{map.attribution}</p>
      </div>
    </div>
  );
}

// three.js 객체(선 재질)를 바꾸는 일은 React 상태 밖에서 한다.
function applyFocus(built: Scene, difficulty: Difficulty | null, focused: SlopeItem | null): LabelSpec[] {
  // 흰 지형 위에서는 2D의 연한 회색(--slope-context)이 안 보여 리프트 회색으로 흐리게 그린다.
  const context = cssColor("--slope-lift", "#9ca3af");
  const active = (slope: SlopeItem | null) => !!slope && (!difficulty || slope.difficulty === difficulty) && (!focused || slope.id === focused.id);
  for (const item of built.pistes) {
    const on = active(item.slope);
    const strong = !!focused && item.slope?.id === focused.id;
    item.material.color = on ? cssColor(difficultyVar(item.slope?.difficulty ?? null), "#9ca3af") : context;
    item.material.linewidth = strong ? 6 : on ? 3.6 : 2;
    (item.casing.material as LineMaterial).linewidth = strong ? 10 : 6.4;
    item.casing.visible = on;
    item.casing.renderOrder = strong ? 2.5 : 1.5;
    item.line.renderOrder = strong ? 3 : on ? 2 : 1;
  }
  const names = new Set((focused?.liftName ?? "").split(/[,/]/).map(liftKey).filter(Boolean));
  const served = new Set(built.lifts.filter((lift) => lift.way.name && names.has(liftKey(lift.way.name))).map((lift) => lift.way.id));
  for (const item of built.lifts) {
    const on = served.has(item.way.id);
    item.material.color = on ? cssColor("--slope-lift-strong", "#1e293b") : cssColor("--slope-lift", "#9ca3af");
    item.material.linewidth = on ? 3 : 1.4;
    item.material.opacity = on ? 1 : 0.75;
  }

  const next: LabelSpec[] = [];
  const seen = new Set<number>();
  for (const item of built.pistes) {
    const slope = item.slope;
    if (!slope || seen.has(slope.id) || !active(slope)) continue;
    seen.add(slope.id);
    const pts = item.screenPts;
    next.push({
      key: `s-${slope.id}`,
      text: slope.name,
      world: pts[Math.floor(pts.length / 2)],
      kind: "slope",
      priority: focused?.id === slope.id ? 0 : 3,
      color: `var(${difficultyVar(slope.difficulty)})`,
    });
  }
  for (const item of built.lifts) {
    // 리프트 이름은 누른 슬로프가 타는 리프트만 띄운다(2D와 같음). 늘 띄우면 리프트 이름이 지형을 덮는다.
    if (!item.way.name || !served.has(item.way.id)) continue;
    next.push({ key: `l-${item.way.id}`, text: `${item.way.name} 타는 곳`, world: item.start, kind: "lift", priority: 1 });
  }
  built.facilities.forEach((facility, index) =>
    next.push({
      key: `f-${index}`,
      text: facility.name,
      world: facility.world,
      kind: "facility",
      priority: facility.kind === "restaurant" ? 6 : 4,
      near: facility.kind === "restaurant" ? built.size * 0.7 : undefined,
    }),
  );
  return next;
}

function buildScene(
  node: HTMLDivElement,
  host: HTMLDivElement,
  map: SlopeMap,
  grid: Grid,
  slopeByWay: Map<number, SlopeItem>,
  placeLabels: (camera: THREE.Camera, width: number, height: number) => void,
  inline: boolean,
): Scene {
  const cx = map.width / 2;
  const cy = map.height / 2;
  const world = (x: number, y: number, lift: number) => new THREE.Vector3(x - cx, (heightAt(grid, x, y) + lift) * EXAGGERATION, y - cy);

  const renderer = new THREE.WebGLRenderer({ antialias: true });
  renderer.setPixelRatio(Math.min(window.devicePixelRatio, 2));
  host.appendChild(renderer.domElement);
  renderer.domElement.className = styles.terrainCanvas;

  const scene = new THREE.Scene();
  const sky = cssColor("--slope-terrain-sky", "#eef3f8");
  scene.background = sky;
  const size = Math.max(map.width, map.height);
  scene.fog = new THREE.Fog(sky, size * 1.6, size * 4);

  // 지형 면. 높을수록 밝게 칠하고, 북서쪽 빛으로 음영을 준다(지도 음영 관례).
  const { cols, rows } = grid;
  const positions = new Float32Array(cols * rows * 3);
  const colors = new Float32Array(cols * rows * 4);
  const low = cssColor("--slope-terrain-low", "#e9edf1");
  const high = cssColor("--slope-terrain-high", "#ffffff");
  let maxH = 0;
  for (const h of grid.heights) maxH = Math.max(maxH, h);
  const c = new THREE.Color();
  // 가장자리: 맵 범위(여백 4% 포함) 밖은 점점 투명하게 해 배경에 녹인다. 잘린 판처럼 보이지 않게 한다.
  // 높이를 낮추는 방식은 경사면에 그늘이 져 회색 띠가 생겨서 투명도로 바꿨다.
  const inner = size * 0.04;
  const fadeWidth = Math.max(1, -grid.x0 - inner);
  for (let j = 0; j < rows; j += 1) {
    for (let i = 0; i < cols; i += 1) {
      const k = j * cols + i;
      const x = grid.x0 + i * grid.cell;
      const y = grid.y0 + j * grid.cell;
      const out = Math.max(0, -x - inner, x - map.width - inner, -y - inner, y - map.height - inner);
      const t = 1 - Math.min(1, out / fadeWidth);
      const keep = t * t * (3 - 2 * t);
      positions.set([x - cx, grid.heights[k] * EXAGGERATION, y - cy], k * 3);
      c.copy(low).lerp(high, maxH ? grid.heights[k] / maxH : 0);
      colors.set([c.r, c.g, c.b, keep], k * 4);
    }
  }
  const index: number[] = [];
  for (let j = 0; j < rows - 1; j += 1) {
    for (let i = 0; i < cols - 1; i += 1) {
      const a = j * cols + i;
      index.push(a, a + cols, a + 1, a + 1, a + cols, a + cols + 1);
    }
  }
  const terrain = new THREE.BufferGeometry();
  terrain.setAttribute("position", new THREE.BufferAttribute(positions, 3));
  terrain.setAttribute("color", new THREE.BufferAttribute(colors, 4));
  terrain.setIndex(index);
  terrain.computeVertexNormals();
  const terrainMaterial = new THREE.MeshStandardMaterial({
    vertexColors: true,
    roughness: 1,
    metalness: 0,
    transparent: true,
    polygonOffset: true,
    polygonOffsetFactor: 2,
    polygonOffsetUnits: 2,
  });
  const terrainMesh = new THREE.Mesh(terrain, terrainMaterial);
  terrainMesh.renderOrder = -1;
  scene.add(terrainMesh);
  // 음영은 부드럽게: 하늘빛을 크게, 해는 약하게(지형 굴곡만 읽히게)
  scene.add(new THREE.HemisphereLight(0xffffff, 0xb8c4d2, 2.4));
  const sun = new THREE.DirectionalLight(0xffffff, 1.1);
  sun.position.set(-size, size * 1.2, -size);
  scene.add(sun);

  // 50m 등고선. 등고선은 높이가 일정하므로 고도 값으로 바로 띄운다.
  const contourPositions: number[] = [];
  const insideMap = (p: [number, number]) => p[0] > -inner && p[1] > -inner && p[0] < map.width + inner && p[1] < map.height + inner;
  for (const line of map.contours ?? []) {
    if (!line.major) continue;
    for (let i = 0; i < line.pts.length - 1; i += 1) {
      const [a, b] = [line.pts[i], line.pts[i + 1]];
      if (!insideMap(a) || !insideMap(b)) continue;
      const y = (line.elevation - grid.base + 1.5) * EXAGGERATION;
      contourPositions.push(a[0] - cx, y, a[1] - cy, b[0] - cx, y, b[1] - cy);
    }
  }
  const contourGeometry = new THREE.BufferGeometry();
  contourGeometry.setAttribute("position", new THREE.Float32BufferAttribute(contourPositions, 3));
  const contourMaterial = new THREE.LineBasicMaterial({
    color: cssColor("--slope-contour-major", "#c9b49a"),
    transparent: true,
    opacity: 0.35,
  });
  scene.add(new THREE.LineSegments(contourGeometry, contourMaterial));

  const materials: LineMaterial[] = [];
  const makeLine = (points: THREE.Vector3[], width: number, dashed = false) => {
    const geometry = new LineGeometry();
    geometry.setPositions(points.flatMap((p) => [p.x, p.y, p.z]));
    const material = new LineMaterial({
      linewidth: width,
      worldUnits: false,
      dashed,
      dashSize: 18,
      gapSize: 12,
      transparent: true,
    });
    materials.push(material);
    const line = new Line2(geometry, material);
    if (dashed) line.computeLineDistances();
    scene.add(line);
    return { line, material };
  };

  const pistes: Scene["pistes"] = [];
  for (const way of map.ways.filter((w) => w.kind === "piste")) {
    const points = densify(way.pts, DENSIFY_M).map(([x, y]) => world(x, y, PISTE_LIFT_M));
    if (points.length < 2) continue;
    // 흰 테두리를 먼저 그리고 그 위에 난이도 색 선을 얹는다(2D 코스 카드와 같은 모양).
    const casing = makeLine(points, 6.4);
    casing.material.color = cssColor("--snow-canvas", "#ffffff");
    // 테두리는 깊이를 쓰지 않는다. 같은 깊이의 색 선이 테두리에 가려 안 보이던 문제를 막는다.
    casing.material.depthWrite = false;
    casing.line.renderOrder = 0;
    const { line, material } = makeLine(points, 3.6);
    pistes.push({
      way,
      slope: slopeByWay.get(way.id) ?? null,
      line,
      material,
      casing: casing.line,
      screenPts: points.filter((_, i) => i % 2 === 0),
    });
  }
  // 리프트는 지면을 따르지 않고 OSM 꼭짓점(대개 지주) 사이를 곧게 잇는다.
  const lifts: Scene["lifts"] = [];
  for (const way of map.ways.filter((w) => w.kind === "lift")) {
    const points = way.pts.map(([x, y]) => world(x, y, LIFT_LIFT_M));
    if (points.length < 2) continue;
    const { line, material } = makeLine(points, 1.4);
    lifts.push({
      way,
      line,
      material,
      start: points[0],
      mid: points[Math.floor(points.length / 2)],
    });
  }
  const facilities = (map.facilities ?? []).map((facility) => ({
    name: facility.name,
    kind: facility.kind,
    world: world(facility.pt[0], facility.pt[1], 2),
  }));
  if (facilities.length) {
    // 네모 점 대신 둥근 점: 작은 원 그림을 점 무늬로 쓴다. 바깥은 배경색 테두리.
    const dot = document.createElement("canvas");
    dot.width = dot.height = 32;
    const ctx = dot.getContext("2d")!;
    ctx.beginPath();
    ctx.arc(16, 16, 14, 0, Math.PI * 2);
    ctx.fillStyle = `#${cssColor("--snow-canvas", "#ffffff").getHexString()}`;
    ctx.fill();
    ctx.beginPath();
    ctx.arc(16, 16, 10, 0, Math.PI * 2);
    ctx.fillStyle = `#${cssColor("--slope-facility", "#475569").getHexString()}`;
    ctx.fill();
    const texture = new THREE.CanvasTexture(dot);
    const geometry = new THREE.BufferGeometry().setFromPoints(facilities.map((f) => f.world));
    const material = new THREE.PointsMaterial({ map: texture, size: 9, sizeAttenuation: false, transparent: true, alphaTest: 0.4, depthWrite: false });
    scene.add(new THREE.Points(geometry, material));
  }

  // 처음 시점: 베이스 쪽(맵 아래) 위 하늘에서 정상을 올려다본다. 2D 맵의 위쪽이 화면 안쪽이 된다.
  // 세로로 긴 휴대폰 화면은 가로 폭이 좁아 더 멀리서 본다.
  const camera = new THREE.PerspectiveCamera(45, 1, 10, size * 10);
  const target = new THREE.Vector3(0, (maxH * EXAGGERATION) / 2, 0);
  const position = new THREE.Vector3();
  const homeFor = (aspect: number) => {
    const fit = Math.max(1, 0.8 / aspect);
    position.set(0, maxH * EXAGGERATION + size * 0.55 * fit, size * 1.05 * fit);
  };
  homeFor(node.clientWidth / Math.max(1, node.clientHeight));
  camera.position.copy(position);
  let touched = false;
  const controls = new OrbitControls(camera, renderer.domElement);
  controls.target.copy(target);
  controls.maxPolarAngle = 1.38;
  controls.minDistance = size * 0.08;
  controls.maxDistance = size * 3;
  controls.screenSpacePanning = false;
  // 맵 칸 안에서는 한 손가락 세로 끌기를 페이지 스크롤로 넘긴다(touch-action pan-y). 두 손가락으로 돌리고 확대한다.
  // OrbitControls가 연결 때 touch-action을 none으로 바꾸므로 그 뒤에 다시 정한다.
  if (inline) {
    controls.touches = { ONE: null, TWO: THREE.TOUCH.DOLLY_ROTATE };
    renderer.domElement.style.touchAction = "pan-y";
  }
  controls.update();
  controls.addEventListener("start", () => {
    touched = true;
  });

  const resize = () => {
    const { width, height } = node.getBoundingClientRect();
    if (!width || !height) return;
    renderer.setSize(width, height, false);
    camera.aspect = width / height;
    camera.updateProjectionMatrix();
    homeFor(width / height);
    if (!touched) {
      camera.position.copy(position);
      controls.target.copy(target);
      controls.update();
    }
    for (const material of materials) material.resolution.set(width, height);
    render();
  };
  let frame = 0;
  const render = () => {
    cancelAnimationFrame(frame);
    frame = requestAnimationFrame(() => {
      renderer.render(scene, camera);
      const box = node.getBoundingClientRect();
      placeLabels(camera, box.width, box.height);
    });
  };
  controls.addEventListener("change", render);
  const observer = new ResizeObserver(resize);
  observer.observe(node);
  resize();

  return {
    renderer,
    camera,
    controls,
    scene,
    pistes,
    lifts,
    materials,
    facilities,
    size,
    home: { position, target: target.clone() },
    render,
    dispose: () => {
      cancelAnimationFrame(frame);
      observer.disconnect();
      controls.dispose();
      scene.traverse((object) => {
        const mesh = object as THREE.Mesh;
        mesh.geometry?.dispose();
        const material = mesh.material as THREE.Material | THREE.Material[] | undefined;
        if (Array.isArray(material)) material.forEach((m) => m.dispose());
        else material?.dispose();
      });
      renderer.dispose();
      // 2D와 3D를 오갈 때 GPU 컨텍스트가 쌓이지 않게 바로 놓는다.
      renderer.forceContextLoss();
      renderer.domElement.remove();
    },
  };
}
