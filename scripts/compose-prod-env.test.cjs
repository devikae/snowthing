// 운영 컨테이너에는 compose.prod.yml의 environment 목록에 적힌 변수만 들어간다.
// /etc/snowthing/prod.env에 값을 넣어도 목록에 없으면 백엔드는 기본값으로 돈다.
// application.yml에 새 환경 변수를 추가하면 compose.prod.yml에 넣거나, 기본값으로 충분한 이유와 함께 아래 목록에 넣는다.
// 실행: node --test scripts/compose-prod-env.test.cjs
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');

const root = path.join(__dirname, '..');
const read = (relative) => fs.readFileSync(path.join(root, relative), 'utf8');

// 운영에서 바꿀 일이 없어 코드 기본값을 그대로 쓰는 변수. 운영에서 바꿔야 하면 여기서 빼고 compose.prod.yml에 넣는다.
const CODE_DEFAULT_ONLY = new Set([
  // 외부 API 시간 제한
  'SNOWTHING_CARPOOL_CONNECT_TIMEOUT_MILLIS',
  'SNOWTHING_CARPOOL_READ_TIMEOUT_MILLIS',
  'SNOWTHING_OAUTH2_CONNECT_TIMEOUT_MILLIS',
  'SNOWTHING_OAUTH2_READ_TIMEOUT_MILLIS',
  'SNOWTHING_WEATHER_CONNECT_TIMEOUT_MILLIS',
  'SNOWTHING_WEATHER_READ_TIMEOUT_MILLIS',
  // 슬로프 현황 수집 주기
  'SNOWTHING_SLOPE_STATUS_CRON',
  // AI 회원 시즌 기준일. 기본값은 application.yml에서 시즌마다 바꾼다.
  'SNOWTHING_AI_MEMBERS_FIRST_OPENING_DATE',
  // 쪽지 메일 SES 주소. 로컬 시험용이고 운영은 SDK 기본 주소를 쓴다.
  'SNOWTHING_DM_MAIL_SES_ENDPOINT',
  // 포인트 릴레이 SQS 주소. 로컬 ElasticMQ용이고 운영은 SDK 기본 주소를 쓴다.
  'SNOWTHING_POINT_SQS_ENDPOINT',
  // 검색 색인 SQS 주소(IKA-236). 로컬 ElasticMQ용이고 운영은 SDK 기본 주소를 쓴다.
  'SNOWTHING_SEARCH_SQS_ENDPOINT',
  // AI 답변 초안 공개와 검색 색인, 의미 검색(IKA-5). 운영에서는 꺼 두거나 코드 기본값으로 돈다.
  'SNOWTHING_ANSWER_DRAFT_PUBLISH_ENABLED',
  'SNOWTHING_SEARCH_BOOTSTRAP_ON_EMPTY',
  'SNOWTHING_SEARCH_EMBEDDING_API_KEY',
  'SNOWTHING_SEARCH_EMBEDDING_BASE_URL',
  'SNOWTHING_SEARCH_EMBEDDING_DIMENSION',
  'SNOWTHING_SEARCH_EMBEDDING_MODEL',
  'SNOWTHING_SEARCH_INDEXER_ENABLED',
  'SNOWTHING_SEARCH_INDEXER_POLL_INTERVAL_MS',
  'SNOWTHING_SEARCH_RECONCILE_ENABLED',
  'SNOWTHING_SEARCH_SEMANTIC_CANDIDATE_K',
  'SNOWTHING_SEARCH_SEMANTIC_ENABLED',
  'SNOWTHING_SEARCH_SEMANTIC_MAX_VECTOR_SCAN',
  'SNOWTHING_SEARCH_SEMANTIC_PROVIDER',
  'SNOWTHING_SEARCH_SEMANTIC_RRF_K',
]);

function applicationVariables(directory = 'backend/src/main/resources') {
  const names = new Set();
  for (const file of fs.readdirSync(path.join(root, directory))) {
    if (!/^application.*\.ya?ml$/.test(file)) continue;
    for (const match of read(`${directory}/${file}`).matchAll(/\$\{([A-Z][A-Z0-9_]+)/g)) {
      names.add(match[1]);
    }
  }
  return names;
}

// compose.prod.yml에서 한 서비스 블록(두 칸 들여쓴 이름부터 다음 서비스 이름 전까지)을 잘라 온다.
function serviceSection(name) {
  const lines = read('compose.prod.yml').split(/\r?\n/);
  const start = lines.indexOf(`  ${name}:`);
  assert.ok(start >= 0, `compose.prod.yml에서 ${name} 서비스를 찾지 못했다`);
  let end = lines.findIndex((line, index) => index > start && /^ {2}[a-z][a-z0-9-]*:$/.test(line));
  if (end < 0) end = lines.length;
  return lines.slice(start, end).join('\n');
}

function composeVariables(service) {
  return new Set([...serviceSection(service).matchAll(/^\s+- ([A-Z][A-Z0-9_]+)=/gm)].map((match) => match[1]));
}

function backendComposeVariables() {
  return composeVariables('backend');
}

function composeServices() {
  const lines = read('compose.prod.yml').split(/\r?\n/);
  const start = lines.indexOf('services:');
  // services 다음 최상위 키(volumes 등) 앞까지만 본다.
  let end = lines.findIndex((line, index) => index > start && /^[a-z]/.test(line));
  if (end < 0) end = lines.length;
  return lines
    .slice(start + 1, end)
    .map((line) => line.match(/^ {2}([a-z][a-z0-9-]*):$/))
    .filter(Boolean)
    .map((match) => match[1]);
}

// ECR에서 배포하는 서비스(이미지 주소가 *_IMAGE_URI 변수). redis처럼 공식 이미지를 digest로 고정한 서비스는 빠진다.
function ecrServices() {
  return composeServices().filter((service) => /image: \$\{[A-Z_]+_IMAGE_URI:-/.test(serviceSection(service)));
}

test('application.yml의 환경 변수는 compose.prod.yml로 전달되거나 코드 기본값 목록에 있다', () => {
  const passed = backendComposeVariables();
  const missing = [...applicationVariables()].filter((name) => !passed.has(name) && !CODE_DEFAULT_ONLY.has(name));
  assert.deepEqual(missing, [], `compose.prod.yml backend environment에 없는 변수: ${missing.join(', ')}`);
});

test('코드 기본값 목록에는 실제로 쓰는 변수만 남긴다', () => {
  const used = applicationVariables();
  const passed = backendComposeVariables();
  const stale = [...CODE_DEFAULT_ONLY].filter((name) => !used.has(name) || passed.has(name));
  assert.deepEqual(stale, [], `목록에서 지울 변수: ${stale.join(', ')}`);
});

test('운영에서 켜는 슬로프 현황 리조트 목록은 컨테이너로 전달된다', () => {
  assert.ok(backendComposeVariables().has('SNOWTHING_SLOPE_STATUS_ENABLED_RESORTS'));
});

test('로컬 개발 DB 포트는 이 PC(127.0.0.1)에서만 연다', () => {
  const ports = [...read('docker-compose.yml').matchAll(/^\s+- "([^"]*:3306)"$/gm)].map((match) => match[1]);
  assert.deepEqual(ports, ['127.0.0.1:3306:3306']);
});

// point-service(IKA-128). 아직 DB 없는 뼈대라 값이 없어도 떠야 하고, 다른 서비스 배포를 막으면 안 된다.
test('point-service application.yml의 환경 변수는 compose.prod.yml로 전달된다', () => {
  const passed = composeVariables('point-service');
  const missing = [...applicationVariables('point-service/src/main/resources')].filter((name) => !passed.has(name));
  assert.deepEqual(missing, [], `compose.prod.yml point-service environment에 없는 변수: ${missing.join(', ')}`);
});

test('point-service는 필수값(:?) 없이 보간되어 값이 비어도 compose 검사가 통과한다', () => {
  const required = [...serviceSection('point-service').matchAll(/\$\{([A-Z][A-Z0-9_]*):?\?/g)].map((match) => match[1]);
  assert.deepEqual(required, []);
});

test('point-service는 메모리 제한, 힙 비율 상한, 헬스체크를 함께 둔다', () => {
  const section = serviceSection('point-service');
  assert.match(section, /^ {4}mem_limit: \d+m$/m);
  assert.match(section, /JAVA_TOOL_OPTIONS=.*-XX:MaxRAMPercentage=\d+(\.\d+)?/);
  assert.match(section, /^ {4}healthcheck:$/m);
});

test('운영 컨테이너의 호스트 포트는 127.0.0.1에만 연다', () => {
  const ports = [...read('compose.prod.yml').matchAll(/^\s+- "([^"]*:\d+)"\r?$/gm)].map((match) => match[1]);
  assert.ok(ports.length > 0);
  assert.deepEqual(ports.filter((port) => !port.startsWith('127.0.0.1:')), []);
});

test('배포 스크립트는 compose의 모든 서비스를 분기하고 실행 이미지 기록 목록에 넣는다', () => {
  const script = read('scripts/deploy-ecr-service.sh').replace(/\r\n/g, '\n');
  const seedList = script.match(/for entry in ([^;]+); do/)[1].split(/\s+/);
  const services = ecrServices();
  assert.ok(services.includes('point-service'));
  assert.ok(!services.includes('redis'));
  for (const service of services) {
    const section = serviceSection(service);
    const variable = section.match(/image: \$\{([A-Z_]+_IMAGE_URI):-/)[1];
    const container = section.match(/container_name: (\S+)/)[1];
    const branch = script.split(`\n  ${service})\n`)[1];
    assert.ok(branch, `deploy-ecr-service.sh에 ${service} 분기가 없다`);
    const body = branch.slice(0, branch.indexOf(';;'));
    assert.ok(body.includes(`IMAGE_VARIABLE="${variable}"`), `${service} 분기의 이미지 변수가 ${variable}가 아니다`);
    assert.ok(body.includes(`CONTAINER_NAME="${container}"`), `${service} 분기의 컨테이너 이름이 ${container}가 아니다`);
    assert.ok(seedList.includes(`${variable}:${container}`), `실행 이미지 기록 목록에 ${variable}:${container}가 없다`);
  }
});

test('백엔드는 메모리 제한과 힙 비율 상한을 함께 두고 Pinpoint 에이전트를 싣지 않는다', () => {
  const compose = read('compose.prod.yml');
  const backend = compose.slice(compose.indexOf('\n  backend:'), compose.indexOf('\n  frontend:'));
  // 힙 비율의 기준이 컨테이너 제한이 되도록 둘을 함께 둔다. 제한이 없으면 힙이 호스트 RAM 기준으로 잡힌다.
  assert.match(backend, /^\s+mem_limit: \d+[mg]$/m);
  const options = backend.match(/^\s+- JAVA_TOOL_OPTIONS=(.*)$/m);
  assert.ok(options, 'backend JAVA_TOOL_OPTIONS가 없다');
  assert.match(options[1], /-XX:\+ExitOnOutOfMemoryError/);
  assert.match(options[1], /-XX:MaxRAMPercentage=\d+(\.\d+)?/);
  // 주석은 빼고 실제 설정(옵션, 볼륨)만 본다.
  const settings = backend
    .split(/\r?\n/)
    .filter((line) => !/^\s*#/.test(line))
    .join('\n');
  assert.doesNotMatch(settings, /pinpoint/i);
});

// IKA-133 Redis. ECR 이미지가 아니라서 배포 분기가 없고, 백엔드 배포가 먼저 띄운다.
test('ECR이 아닌 서비스는 공식 이미지를 버전과 digest로 고정한다', () => {
  const ecr = ecrServices();
  const others = composeServices().filter((service) => !ecr.includes(service));
  assert.deepEqual(others, ['redis']);
  for (const service of others) {
    assert.match(serviceSection(service), /^ {4}image: [a-z0-9./-]+:\d+\.\d+\.\d+[a-z0-9.-]*@sha256:[0-9a-f]{64}$/m);
  }
});

test('redis는 호스트 포트 없이 비밀번호, AOF, 메모리 상한, 헬스체크를 둔다', () => {
  const section = serviceSection('redis');
  assert.doesNotMatch(section, /^ {4}ports:/m);
  assert.match(section, /--requirepass "\$\$REDIS_PASSWORD"/);
  assert.match(section, /--appendonly yes --appendfsync everysec/);
  assert.match(section, /--maxmemory 100mb --maxmemory-policy noeviction/);
  assert.match(section, /^ {4}mem_limit: \d+m$/m);
  assert.match(section, /^ {4}healthcheck:$/m);
  assert.match(section, /^ {4}read_only: true$/m);
  assert.match(section, /^ {6}- ALL$/m);
  // 비밀번호 기본값이 비어 있어도 다른 서비스 배포의 compose 검사가 실패하지 않아야 한다(:? 금지).
  assert.deepEqual([...section.matchAll(/\$\{([A-Z][A-Z0-9_]*):?\?/g)].map((match) => match[1]), []);
});

test('백엔드 배포는 백엔드보다 먼저 redis를 띄우고, 실패해도 배포를 계속한다', () => {
  const script = read('scripts/deploy-ecr-service.sh').replace(/\r\n/g, '\n');
  assert.match(script, /if prod_compose "" up -d --no-build redis; then/);
  const call = script.indexOf('\n  ensure_redis_up\n');
  const up = script.indexOf('\nif compose_service_up "$IMAGE_URI" && check_health; then');
  assert.ok(call > 0 && call < up, 'ensure_redis_up이 백엔드 교체보다 먼저 와야 한다');
  assert.ok(script.slice(script.lastIndexOf('\nif [[', call), call).includes('"$SERVICE" == "backend"'));
});

// IKA-134 토큰 인증. 플래그는 꺼진 채로 배포하고 나중에 켠다. 키가 비어도 compose 검사는 통과해야 한다.
test('토큰 인증 변수는 backend로 전달되고 플래그 기본값은 false, 필수값(:?)이 아니다', () => {
  const section = serviceSection('backend');
  for (const name of ['SNOWTHING_TOKEN_AUTH_ENABLED', 'SNOWTHING_TOKEN_SIGNING_JWK', 'SNOWTHING_TOKEN_VERIFICATION_JWKS']) {
    assert.match(section, new RegExp(String.raw`^\s+- ${name}=\$\{${name}:-`, 'm'), `${name}가 backend environment에 없다`);
  }
  assert.match(section, /- SNOWTHING_TOKEN_AUTH_ENABLED=\$\{SNOWTHING_TOKEN_AUTH_ENABLED:-false\}/);
});

// IKA-138 point-service는 사용자 토큰을 공개키로만 검증한다. 값이 비어도 compose 검사는 통과해야 한다.
test('사용자 토큰 공개키 변수는 point-service로만 전달되고 필수값(:?)이 아니다', () => {
  assert.match(
    serviceSection('point-service'),
    /^\s+- SNOWTHING_POINT_USER_TOKEN_JWKS=\$\{SNOWTHING_POINT_USER_TOKEN_JWKS:-\}/m,
  );
  assert.doesNotMatch(serviceSection('backend'), /SNOWTHING_POINT_USER_TOKEN_JWKS/);
});
