// draft-layers.html을 헤드리스 Chrome으로 열어 레이어 PNG를 tools/avatar/layers에 저장한다.
// 실행: node --experimental-websocket tools/avatar/export_layers.mjs  (Node 22 이상은 플래그 없이)
import { spawn } from "node:child_process";
import { mkdirSync, mkdtempSync, writeFileSync } from "node:fs";
import { tmpdir } from "node:os";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";

const here = dirname(fileURLToPath(import.meta.url));
const chromePath = process.env.CHROME_PATH ?? "C:/Program Files/Google/Chrome/Application/chrome.exe";
const profile = mkdtempSync(join(tmpdir(), "avatar-export-"));
const chrome = spawn(chromePath, ["--headless=new", "--disable-gpu", "--remote-debugging-port=9334", `--user-data-dir=${profile}`, "about:blank"], { stdio: "ignore" });
const wait = ms => new Promise(r => setTimeout(r, ms));
let target;
for (let i = 0; i < 50 && !target; i++) {
  await wait(200);
  try { target = (await (await fetch("http://127.0.0.1:9334/json")).json()).find(t => t.type === "page"); } catch { /* not ready */ }
}
const ws = new WebSocket(target.webSocketDebuggerUrl);
await new Promise(r => ws.addEventListener("open", r));
let id = 0;
const pending = new Map();
ws.addEventListener("message", e => { const m = JSON.parse(e.data); if (m.id && pending.has(m.id)) { pending.get(m.id)(m); pending.delete(m.id); } });
const send = (method, params = {}) => new Promise(r => { const i = ++id; pending.set(i, r); ws.send(JSON.stringify({ id: i, method, params })); });
await send("Page.navigate", { url: pathToFileURL(join(here, "draft-layers.html")).href });
await wait(1500);
const result = await send("Runtime.evaluate", { expression: "window.exportAll()", awaitPromise: true, returnByValue: true });
const layers = result.result.result.value;
const outDir = join(here, "layers");
mkdirSync(outDir, { recursive: true });
for (const [name, dataUrl] of Object.entries(layers)) {
  writeFileSync(join(outDir, `${name}.png`), Buffer.from(dataUrl.split(",")[1], "base64"));
}
console.log(`${Object.keys(layers).length} layers -> ${outDir}`);
ws.close();
chrome.kill();
