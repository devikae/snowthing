import type { MetadataRoute } from "next";
import { API_V1_URL } from "./lib/api";
import { fetchBoards } from "./lib/boards";
import { SITE_URL } from "./lib/siteMetadata";
import { getResortCameras } from "./resort-cam/data";
import { cameraSlug, resortSlug } from "./resort-cam/types";
import { getCatalogIndex, isBook } from "./catalog/data";

// 검색엔진이 사이트맵을 부를 때마다 백엔드 목록을 다시 읽지 않게 한 시간 동안 같은 결과를 쓴다.
export const revalidate = 3600;

// 게시판 주소는 열린 게시판 목록(IKA-114)에서 만든다. 닫힌 게시판은 빠진다.
// 1:1 문의는 본인만 보는 게시판이라 넣지 않는다. 전체 게시판(/posts)은 따로 넣는다.
// 중고장터(/market)는 회원 전용이라 noindex다(market/layout.tsx). 목록과 판매글 주소 모두 넣지 않는다.

const STATIC_PATHS = [
  "/",
  "/posts",
  "/carpool",
  "/resort-reports",
  "/resort-cam",
  "/slopes",
  "/slopes/compare",
  "/tools",
  "/tools/season-pass",
  "/tools/season-pass-prices",
  "/tools/deck-size",
  "/tools/ski-size",
  "/character-test",
  "/catalog",
  "/terms",
  "/privacy",
  "/support",
];

const LIST_TIMEOUT_MS = 3000;
// 목록 API만 쓴다. 글은 100개씩 5쪽(최근 500개), 카풀은 100개 한 쪽.
const POST_PAGES = 5;

type Entry = MetadataRoute.Sitemap[number];
type PostRow = { publicId: string; categoryCode: string; status: string; isDeleted: boolean; createdAt: string };
type CarpoolRow = { publicId: string; createdAt?: string | null };

async function fetchList<T>(path: string): Promise<T[]> {
  try {
    const response = await fetch(`${API_V1_URL}${path}`, { next: { revalidate }, signal: AbortSignal.timeout(LIST_TIMEOUT_MS) });
    if (!response.ok) return [];
    const body = (await response.json()) as { content?: T[] };
    return Array.isArray(body.content) ? body.content : [];
  } catch {
    // 백엔드가 안 되면 이 목록 없이 정적 주소만 낸다.
    return [];
  }
}

async function fetchPages<T>(pages: number, path: (page: number) => string): Promise<T[]> {
  const results = await Promise.all(Array.from({ length: pages }, (_, index) => fetchList<T>(path(index))));
  return results.flat();
}

// 백엔드 시각은 시간대 없는 KST(LocalDateTime)다. 프론트 컨테이너는 UTC라 그대로 읽으면 9시간 밀린다.
function kstDate(value: string | null | undefined): Date | undefined {
  if (!value) return undefined;
  const date = new Date(/(Z|[+-]\d{2}:?\d{2})$/.test(value) ? value : `${value}+09:00`);
  return Number.isNaN(date.getTime()) ? undefined : date;
}

const url = (path: string) => new URL(path, SITE_URL).toString();

async function dynamicEntries(): Promise<Entry[]> {
  const [posts, carpools] = await Promise.all([
    fetchPages<PostRow>(POST_PAGES, index => `/posts?page=${index + 1}&size=100`),
    fetchList<CarpoolRow>("/carpools?page=0&size=100"),
  ]);
  // 목록 API가 이미 숨김, 삭제, 1:1 문의를 빼지만 한 번 더 거른다.
  const postEntries = posts
    .filter(post => !post.isDeleted && post.status === "NORMAL" && post.categoryCode !== "INQUIRY")
    .map(post => ({ url: url(`/posts/${post.publicId}`), lastModified: kstDate(post.createdAt) }));
  const carpoolEntries = carpools.map(item => ({ url: url(`/carpool/${item.publicId}`), lastModified: kstDate(item.createdAt) }));
  // 쪽을 나눠 읽는 사이 새 글이 생기면 같은 글이 두 번 올 수 있다.
  const seen = new Set<string>();
  return [...postEntries, ...carpoolEntries].filter(entry => !seen.has(entry.url) && Boolean(seen.add(entry.url)));
}

async function fetchJson<T>(path: string): Promise<T | null> {
  try {
    const response = await fetch(`${API_V1_URL}${path}`, { next: { revalidate }, signal: AbortSignal.timeout(LIST_TIMEOUT_MS) });
    return response.ok ? ((await response.json()) as T) : null;
  } catch {
    return null;
  }
}

// IKA-98 슬로프 제원 페이지. 리조트가 스무 곳 안팎이라 리조트마다 한 번씩 읽는다.
async function slopeSpecPaths(): Promise<string[]> {
  const list = await fetchJson<{ resorts?: { code: string }[] }>("/slopes/resorts");
  const codes = (list?.resorts ?? []).map(resort => resort.code);
  const details = await Promise.all(codes.map(code => fetchJson<{ slopes?: { id: number }[] }>(`/slopes/resorts/${code}`)));
  return codes.flatMap((code, index) => [
    `/slopes/${resortSlug(code)}`,
    ...(details[index]?.slopes ?? []).map(slope => `/slopes/${resortSlug(code)}/${slope.id}`),
  ]);
}

export default async function sitemap(): Promise<MetadataRoute.Sitemap> {
  const [resorts, dynamic, slopePaths, catalog] = await Promise.all([getResortCameras(), dynamicEntries(), slopeSpecPaths(), getCatalogIndex()]);
  const catalogPaths = catalog.brands.filter(isBook).map(book => `/catalog/${book.code}`);
  // IKA-107 리조트 한눈에 보기. 슬로프캠과 같은 리조트 목록, 같은 주소 표기를 쓴다.
  const landingPaths = ["/resorts", ...resorts.map(resort => `/resorts/${resortSlug(resort.code)}`)];
  const boardPaths = (await fetchBoards()).map(board => `/posts?category=${encodeURIComponent(board.code)}`);
  const paths = [...STATIC_PATHS, ...boardPaths, ...landingPaths, ...resorts.flatMap(resort => [`/resort-cam/${resortSlug(resort.code)}`, ...resort.cameras.map(camera => `/resort-cam/${resortSlug(resort.code)}/${cameraSlug(camera.code)}`)]), ...slopePaths, ...catalogPaths];
  return [...paths.map(path => ({ url: url(path) })), ...dynamic];
}
