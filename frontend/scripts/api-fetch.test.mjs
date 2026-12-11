// IKA-137 apiFetch 동작 확인. csrfFetch.ts와 api.ts를 TypeScript 컴파일러로 옮겨 가짜 fetch로 돌린다.
// 실행: frontend에서 node scripts/api-fetch.test.mjs (npm ci 뒤)
import { createRequire } from "node:module";
import { mkdtempSync, readFileSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { fileURLToPath } from "node:url";
import { join } from "node:path";
import { pathToFileURL } from "node:url";
const FE = join(fileURLToPath(new URL(".", import.meta.url)), "..");
const OUT = mkdtempSync(join(tmpdir(), "api-fetch-test-"));
const require = createRequire(join(FE, "package.json"));
const ts = require("typescript");
for (const name of ["api", "csrfFetch", "viewer"]) {
  const src = readFileSync(join(FE, "app/lib", name + ".ts"), "utf8");
  let js = ts.transpileModule(src, { compilerOptions: { module: ts.ModuleKind.ESNext, target: ts.ScriptTarget.ES2022 } }).outputText;
  js = js.replace(/from "\.\/(api|csrfFetch|viewer)"/g, 'from "./$1.mjs"');
  writeFileSync(join(OUT, name + ".mjs"), js);
}
const calls = [];
let csrfToken = "t1";
let script = [];
globalThis.fetch = async (url, init = {}) => {
  url = String(url);
  calls.push({ url, method: init.method ?? "GET", csrf: new Headers(init.headers).get("X-XSRF-TOKEN") });
  await new Promise((r) => setTimeout(r, 5));
  if (url.endsWith("/csrf")) return Response.json({ token: csrfToken });
  const next = script.find((s) => url.endsWith(s.path) && s.times > 0);
  if (!next) throw new Error("unexpected " + url);
  if (next.networkError) { next.times--; throw new TypeError("Failed to fetch"); }
  next.times--;
  return new Response(next.body ? JSON.stringify(next.body) : null, { status: next.status, headers: { "Content-Type": "application/json" } });
};
const { apiFetch } = await import(pathToFileURL(join(OUT, "csrfFetch.mjs")).href);
const { fetchViewer, peekViewer } = await import(pathToFileURL(join(OUT, "viewer.mjs")).href);
const expired = { status: 401, body: { code: "AUTH_022" } };
let failed = 0;
async function check(name, fn) {
  calls.length = 0;
  try { await fn(); console.log("통과", name); } catch (e) { failed++; console.log("실패", name, e.message); }
}
const assert = (c, m) => { if (!c) throw new Error(m); };
const count = (p) => calls.filter((c) => c.url.endsWith(p)).length;

await check("만료 401이면 재발급 한 번 뒤 원래 요청을 다시 보내 200", async () => {
  script = [{ path: "/members/me", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 204, times: 1 }, { path: "/members/me", status: 200, body: {}, times: 1 }];
  const r = await apiFetch("http://x/api/v1/members/me", { credentials: "include" });
  assert(r.status === 200, "status " + r.status);
  assert(count("/auth/refresh") === 1 && count("/members/me") === 2, JSON.stringify(calls));
  assert(calls.find((c) => c.url.endsWith("/auth/refresh")).csrf === "t1", "재발급에 CSRF 헤더 없음");
});
await check("동시 요청 3건이 만료를 만나도 재발급은 1번", async () => {
  script = [{ path: "/a", status: 401, body: expired.body, times: 3 }, { path: "/auth/refresh", status: 204, times: 1 }, { path: "/a", status: 200, body: {}, times: 3 }];
  const rs = await Promise.all([1, 2, 3].map(() => apiFetch("http://x/api/v1/a")));
  assert(rs.every((r) => r.status === 200), rs.map((r) => r.status).join());
  assert(count("/auth/refresh") === 1, "refresh " + count("/auth/refresh"));
});
await check("재발급이 401이면 원래 401을 돌려주고 다시 보내지 않음", async () => {
  script = [{ path: "/b", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 401, body: { code: "AUTH_020" }, times: 1 }];
  const r = await apiFetch("http://x/api/v1/b");
  const body = await r.json();
  assert(r.status === 401 && body.code === "AUTH_022", "status " + r.status);
  assert(count("/b") === 1 && count("/auth/refresh") === 1, JSON.stringify(calls));
});
await check("재발급이 503이면 503을 돌려주고(로그아웃처럼 보이지 않음) 다시 보내지 않음", async () => {
  script = [{ path: "/b2", status: 401, body: expired.body, times: 2 }, { path: "/auth/refresh", status: 503, body: { code: "AUTH_023" }, times: 1 }];
  const rs = await Promise.all([apiFetch("http://x/api/v1/b2"), apiFetch("http://x/api/v1/b2")]);
  const bodies = await Promise.all(rs.map((r) => r.json()));
  assert(rs.every((r) => r.status === 503) && bodies.every((b) => b.code === "AUTH_023"), rs.map((r) => r.status).join());
  assert(count("/b2") === 2 && count("/auth/refresh") === 1, JSON.stringify(calls));
});
await check("재발급이 네트워크 오류면 요청도 네트워크 오류로 실패(401로 바꾸지 않음)", async () => {
  script = [{ path: "/b3", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", networkError: true, times: 1 }];
  let thrown = null;
  try { await apiFetch("http://x/api/v1/b3"); } catch (e) { thrown = e; }
  assert(thrown instanceof TypeError, "thrown " + thrown);
});
await check("재발급이 401이면 내 정보 캐시를 비움(설계 F4)", async () => {
  script = [{ path: "/members/me", status: 200, body: { publicId: "p" }, times: 1 }];
  await fetchViewer();
  assert(peekViewer()?.publicId === "p", "캐시가 채워지지 않음");
  script = [{ path: "/g", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 401, body: { code: "AUTH_020" }, times: 1 }];
  const r = await apiFetch("http://x/api/v1/g");
  assert(r.status === 401 && peekViewer() === undefined, "캐시가 남음");
});
await check("재발급 POST가 낡은 CSRF 토큰으로 403을 받으면 새 토큰으로 다시 보내 성공", async () => {
  csrfToken = "t2";
  script = [{ path: "/h", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 403, body: { code: "AUTH_002" }, times: 1 }, { path: "/auth/refresh", status: 204, times: 1 }, { path: "/h", status: 200, body: {}, times: 1 }];
  const r = await apiFetch("http://x/api/v1/h");
  const refreshes = calls.filter((c) => c.url.endsWith("/auth/refresh"));
  assert(r.status === 200 && refreshes.length === 2 && refreshes[1].csrf === "t2", JSON.stringify(calls));
});
await check("다시 보낼 수 없는 본문(스트림)은 재발급만 하고 원래 401을 돌려줌", async () => {
  script = [{ path: "/i", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 204, times: 1 }];
  const r = await apiFetch("http://x/api/v1/i", { method: "POST", body: new ReadableStream(), duplex: "half" });
  assert(r.status === 401 && count("/i") === 1 && count("/auth/refresh") === 1, JSON.stringify(calls));
});
await check("토큰 없음 401(AUTH_020)은 재발급하지 않음", async () => {
  script = [{ path: "/c", status: 401, body: { code: "AUTH_020" }, times: 1 }];
  const r = await apiFetch("http://x/api/v1/c");
  assert(r.status === 401 && count("/auth/refresh") === 0, JSON.stringify(calls));
});
await check("재시도한 요청이 또 만료여도 한 번만 다시 보냄(되풀이 없음)", async () => {
  script = [{ path: "/d", status: 401, body: expired.body, times: 2 }, { path: "/auth/refresh", status: 204, times: 1 }];
  const r = await apiFetch("http://x/api/v1/d");
  assert(r.status === 401 && count("/d") === 2 && count("/auth/refresh") === 1, JSON.stringify(calls));
});
await check("쓰기 요청은 재시도에도 CSRF 헤더와 본문을 그대로 보냄", async () => {
  script = [{ path: "/e", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 204, times: 1 }, { path: "/e", status: 201, body: {}, times: 1 }];
  const r = await apiFetch("http://x/api/v1/e", { method: "POST", body: JSON.stringify({ a: 1 }) });
  const posts = calls.filter((c) => c.url.endsWith("/e"));
  assert(r.status === 201 && posts.length === 2 && posts.every((c) => c.method === "POST" && c.csrf === csrfToken), JSON.stringify(calls));
});
await check("다음 만료 때 다시 재발급할 수 있음(single-flight가 풀림)", async () => {
  script = [{ path: "/f", status: 401, body: expired.body, times: 1 }, { path: "/auth/refresh", status: 204, times: 1 }, { path: "/f", status: 200, body: {}, times: 1 }];
  const r = await apiFetch("http://x/api/v1/f");
  assert(r.status === 200 && count("/auth/refresh") === 1, JSON.stringify(calls));
});
console.log(failed ? `실패 ${failed}건` : "모두 통과");
process.exit(failed ? 1 : 0);
