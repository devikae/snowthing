// shared/avatar의 부위 PNG를 public/avatar로 복사한다. 원본은 shared 한 곳에만 두고
// 백엔드(합성)와 프론트(미리보기)가 같은 파일을 쓰게 하기 위해서다. 복사본은 커밋하지 않는다.
import { cpSync, existsSync, rmSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath } from "node:url";

const frontend = join(dirname(fileURLToPath(import.meta.url)), "..");
const source = join(frontend, "..", "shared", "avatar");
const target = join(frontend, "public", "avatar");

if (!existsSync(source)) {
  console.error(`avatar assets not found: ${source}`);
  process.exit(1);
}
rmSync(target, { recursive: true, force: true });
cpSync(source, target, { recursive: true, filter: (path) => !path.endsWith(".json") });
console.log(`avatar assets copied -> ${target}`);
