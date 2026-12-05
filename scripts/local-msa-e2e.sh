#!/usr/bin/env bash
# 로컬 전용. 댓글 작성부터 포인트 적립, 내 포인트 조회까지 한 번에 확인한다(MSA 전환 P5, P7).
# 운영 DB, 실제 SQS, AWS에는 닿지 않는다. 기록은 docs/conception/040_msa_transition/03_verification.md 8장.
#
# 미리 띄워 둘 것
#   1) MySQL 컨테이너(snowthing-mysql). 볼륨은 그대로 둔다.
#   2) ElasticMQ와 point-service(소비자 켜짐, 조회 비밀값 설정):
#        SNOWTHING_POINT_DB_PASSWORD=... SNOWTHING_POINT_SERVICE_TOKEN_SECRET=... \
#          docker compose -p snowthing --profile msa up -d --no-deps --build elasticmq point-service
#   3) 백엔드(호스트에서 java -jar). 적재, 릴레이 플래그를 켜고 point-service와 같은 비밀값을 넣는다.
#        SNOWTHING_POINT_ENQUEUE_ENABLED=true SNOWTHING_POINT_RELAY_ENABLED=true
#        SNOWTHING_POINT_QUEUE_URL=http://localhost:9324/000000000000/snowthing-point-events
#        SNOWTHING_POINT_SQS_ENDPOINT=http://localhost:9324
#        SNOWTHING_POINT_SERVICE_BASE_URL=http://localhost:8081 SNOWTHING_POINT_SERVICE_TOKEN_SECRET=...
#
# 사용
#   E2E_MAIN_SCHEMA=... E2E_PASSWORD=... scripts/local-msa-e2e.sh seed     # 실험 회원 한 명을 넣는다
#   E2E_MAIN_SCHEMA=... E2E_PASSWORD=... scripts/local-msa-e2e.sh run      # 시나리오 실행
#   E2E_MAIN_SCHEMA=... scripts/local-msa-e2e.sh cleanup                   # 실험 회원, 댓글, 아웃박스, 포인트 행을 지운다
#
# 시나리오(run)
#   회원 댓글 19개(일반 17, 대댓글 1, 회원 익명 1) + 비회원 익명 댓글 1개 = 20개를 쓴다.
#   하루 상한 100점(10점 x 10개)이라 기대 잔액은 시작 잔액 + min(190, 100 - 오늘 이미 받은 점수)다.
#   비회원 댓글은 적재하지 않으므로(결정 P-5) 포인트 행이 생기지 않아야 한다.
#   그 뒤 point-service를 일시정지(docker pause, 응답 없음)와 정지(docker stop, 연결 거부)로 만들어 조회가
#   available:false로 1초 안팎에 끝나는지, 멈춘 동안 쓴 댓글이 재기동 뒤 처리되는지 본다.
#   run은 point-service 컨테이너를 멈췄다 다시 띄운다. 끝나면 cleanup으로 만든 행을 지운다.
set -euo pipefail

BASE_URL="${E2E_BASE_URL:-http://localhost:18140}"
MYSQL_CONTAINER="${E2E_MYSQL_CONTAINER:-snowthing-mysql}"
POINT_CONTAINER="${E2E_POINT_CONTAINER:-snowthing-point-service}"
MAIN_SCHEMA="${E2E_MAIN_SCHEMA:?E2E_MAIN_SCHEMA is required (local main schema the backend uses)}"
POINT_SCHEMA="${E2E_POINT_SCHEMA:-snowthing_point}"
MEMBER_ID="${E2E_MEMBER_ID:-913200001}"
EMAIL="${E2E_EMAIL:-msa-e2e-member@example.invalid}"
NICKNAME="${E2E_NICKNAME:-전체흐름실험회원}"
MEMBER_COMMENTS="${E2E_MEMBER_COMMENTS:-19}"
GAP_SECONDS="${E2E_GAP_SECONDS:-3.2}"   # 회원 쓰기 제한(3초에 한 번)보다 조금 길게
DAILY_CAP=100
POINTS_PER_COMMENT=10
WORK_DIR="${E2E_WORK_DIR:-${TMPDIR:-/tmp}/snowthing-msa-e2e}"
STATE_FILE="$WORK_DIR/state.env"
mkdir -p "$WORK_DIR"

log() { printf '[%s] %s\n' "$(date +%H:%M:%S)" "$*"; }
fail() { log "FAIL: $*" >&2; exit 1; }

# 비밀번호는 명령줄에 남기지 않는다. 컨테이너 안의 MYSQL_ROOT_PASSWORD를 그대로 쓴다.
sql() {
  docker exec -i "$MYSQL_CONTAINER" sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -B --default-character-set=utf8mb4' <<<"$1"
}

json_field() { # json_field '<json>' field
  node -e 'const o=JSON.parse(process.argv[1]); const v=o[process.argv[2]]; process.stdout.write(v===null||v===undefined?"null":String(v));' "$1" "$2"
}

now_ms() { node -e 'process.stdout.write(String(Date.now()))'; }

# 세션 하나(쿠키 파일 하나)마다 CSRF 토큰을 받아 둔다.
csrf_token() { # csrf_token <cookie-jar>
  local body
  body="$(curl -sS -c "$1" -b "$1" "$BASE_URL/api/v1/csrf")"
  json_field "$body" token
}

login() { # login <cookie-jar>
  local token code
  token="$(csrf_token "$1")"
  code="$(curl -sS -o "$WORK_DIR/login.json" -w '%{http_code}' -c "$1" -b "$1" \
    -H 'Content-Type: application/json' -H "X-XSRF-TOKEN: $token" \
    --data "$(node -e 'process.stdout.write(JSON.stringify({email:process.argv[1],password:process.argv[2]}))' "$EMAIL" "${E2E_PASSWORD:?E2E_PASSWORD is required}")" \
    "$BASE_URL/api/v1/auth/login")"
  [[ "$code" == 200 ]] || fail "login returned $code"
}

my_points() { # my_points <cookie-jar>  -> "<http_code> <ms> <body>"
  local out
  out="$(curl -sS -o "$WORK_DIR/points.json" -w '%{http_code} %{time_total}' -b "$1" "$BASE_URL/api/v1/members/me/points")"
  local code="${out%% *}" secs="${out#* }"
  printf '%s %s %s' "$code" "$(node -e 'process.stdout.write(String(Math.round(Number(process.argv[1])*1000)))' "$secs")" "$(cat "$WORK_DIR/points.json")"
}

post_comment() { # post_comment <cookie-jar> <post-public-id> <json-body>  -> comment id
  local token code
  token="$(csrf_token "$1")"
  # 본문은 파일로 넘긴다. Windows에서 curl 인자로 한글을 넘기면 UTF-8이 아닌 코드페이지로 바뀐다.
  printf '%s' "$3" >"$WORK_DIR/comment-request.json"
  code="$(curl -sS -o "$WORK_DIR/comment.json" -w '%{http_code}' -c "$1" -b "$1" \
    -H 'Content-Type: application/json; charset=utf-8' -H "X-XSRF-TOKEN: $token" \
    --data-binary "@$WORK_DIR/comment-request.json" "$BASE_URL/api/v1/posts/$2/comments")"
  [[ "$code" == 201 ]] || fail "comment returned $code: $(cat "$WORK_DIR/comment.json")"
  json_field "$(cat "$WORK_DIR/comment.json")" commentId
}

pick_post() {
  # 작성자가 없는(시드) 자유게시판 일반 글. 다른 회원에게 알림이 가지 않게 한다.
  sql "SELECT p.public_id FROM ${MAIN_SCHEMA}.post p JOIN ${MAIN_SCHEMA}.post_category c ON c.category_id = p.category_id
       WHERE c.code = 'FREE' AND p.status = 'NORMAL' AND p.member_id IS NULL ORDER BY p.post_id DESC LIMIT 1;"
}

earned_today() {
  sql "SELECT COALESCE(SUM(earned), 0) FROM ${POINT_SCHEMA}.point_daily_accrual
       WHERE member_id = ${MEMBER_ID} AND accrual_date = CURRENT_DATE();"
}

cmd_seed() {
  local hash
  # BCrypt 해시는 백엔드와 같은 라이브러리(spring-security-crypto)로 만든다. Gradle 캐시에 있는 jar를 쓴다.
  local jar
  jar="$(find "${GRADLE_USER_HOME:-$HOME/.gradle}/caches/modules-2/files-2.1/org.springframework.security/spring-security-crypto" -name 'spring-security-crypto-*.jar' ! -name '*sources*' | sort | tail -1)"
  [[ -n "$jar" ]] || fail "spring-security-crypto jar not found in Gradle cache (build the backend once)"
  cat >"$WORK_DIR/Hash.java" <<'JAVA'
public class Hash {
    public static void main(String[] a) {
        System.out.println(org.springframework.security.crypto.bcrypt.BCrypt.hashpw(
                System.getenv("E2E_PASSWORD"), org.springframework.security.crypto.bcrypt.BCrypt.gensalt(10)));
    }
}
JAVA
  hash="$(E2E_PASSWORD="${E2E_PASSWORD:?E2E_PASSWORD is required}" java -cp "$jar" "$WORK_DIR/Hash.java")"
  sql "INSERT INTO ${MAIN_SCHEMA}.member
         (member_id, created_at, updated_at, email, email_verified_at, nickname, password, public_id, role, status)
       VALUES (${MEMBER_ID}, NOW(6), NOW(6), '${EMAIL}', NOW(6), '${NICKNAME}', '${hash}', UUID(), 'ROLE_USER', 'ACTIVE')
       ON DUPLICATE KEY UPDATE password = VALUES(password), status = 'ACTIVE';"
  log "seeded member ${MEMBER_ID} in ${MAIN_SCHEMA}"
}

cmd_run() {
  local member_jar="$WORK_DIR/member.cookies" guest_jar="$WORK_DIR/guest.cookies"
  rm -f "$member_jar" "$guest_jar" "$WORK_DIR/latency_api.txt"
  : >"$STATE_FILE"

  local post; post="${E2E_POST_PUBLIC_ID:-$(pick_post)}"
  [[ -n "$post" ]] || fail "no target post"
  log "target post: $post"

  login "$member_jar"
  local r code ms body start_balance
  r="$(my_points "$member_jar")"; code="${r%% *}"; r="${r#* }"; ms="${r%% *}"; body="${r#* }"
  [[ "$code" == 200 ]] || fail "points returned $code"
  [[ "$(json_field "$body" available)" == true ]] || fail "point lookup not available at start: $body"
  start_balance="$(json_field "$body" balance)"
  local already; already="$(earned_today)"
  local rows_before
  rows_before="$(sql "SELECT COUNT(*) FROM ${POINT_SCHEMA}.point_history WHERE member_id = ${MEMBER_ID} AND accrual_date = CURRENT_DATE();")"
  local remaining=$(( DAILY_CAP - already )); (( remaining < 0 )) && remaining=0
  local want=$(( MEMBER_COMMENTS * POINTS_PER_COMMENT )); (( want > remaining )) && want=$remaining
  local expected=$(( start_balance + want ))
  log "start balance=$start_balance earnedToday=$already expected=$expected (lookup ${ms}ms)"
  echo "E2E_POST=$post" >>"$STATE_FILE"

  # 1) 회원 댓글. 1번째는 일반, 2번째는 1번째의 대댓글, 3번째는 회원 익명, 나머지는 일반.
  local first="" id i balance_seen="$start_balance"
  for (( i = 1; i <= MEMBER_COMMENTS; i++ )); do
    local payload
    if (( i == 2 )); then
      payload="$(node -e 'process.stdout.write(JSON.stringify({parentId:Number(process.argv[1]),content:"e2e 대댓글 "+process.argv[2],isAnonymous:false}))' "$first" "$i")"
    elif (( i == 3 )); then
      payload="{\"content\":\"e2e 회원 익명 댓글 $i\",\"isAnonymous\":true}"
    else
      payload="{\"content\":\"e2e 회원 댓글 $i\",\"isAnonymous\":false}"
    fi
    local t0; t0="$(now_ms)"
    id="$(post_comment "$member_jar" "$post" "$payload")"
    [[ -z "$first" ]] && first="$id"
    echo "E2E_MEMBER_COMMENT=$id" >>"$STATE_FILE"
    # 상한 안쪽 댓글은 조회 API에 잔액이 오를 때까지 100ms 간격으로 본다(사용자가 보는 지연).
    local target=$(( balance_seen + POINTS_PER_COMMENT ))
    if (( target <= expected )); then
      local seen=""
      while (( $(now_ms) - t0 < 15000 )); do
        r="$(my_points "$member_jar")"; body="${r#* }"; body="${body#* }"
        if [[ "$(json_field "$body" balance)" == "$target" ]]; then seen="$(( $(now_ms) - t0 ))"; break; fi
        sleep 0.1
      done
      [[ -n "$seen" ]] || fail "balance did not reach $target within 15s after comment $id"
      balance_seen="$target"
      echo "$id $seen" >>"$WORK_DIR/latency_api.txt"
      log "comment $i id=$id -> balance $target visible after ${seen}ms"
    else
      log "comment $i id=$id (over daily cap, expect 0 points)"
    fi
    # 쓰기 제한 간격을 맞춘다.
    local spent=$(( $(now_ms) - t0 ))
    node -e 'const w=Math.max(0, Number(process.argv[1])*1000-Number(process.argv[2])); setTimeout(()=>{}, w);' "$GAP_SECONDS" "$spent"
  done

  # 2) 비회원 익명 댓글. 적재하지 않는다.
  local guest_id
  guest_id="$(post_comment "$guest_jar" "$post" '{"content":"e2e 비회원 익명 댓글","isAnonymous":true,"anonymousPassword":"e2e-guest-1"}')"
  echo "E2E_GUEST_COMMENT=$guest_id" >>"$STATE_FILE"
  log "guest comment id=$guest_id"

  # 3) 상한에 걸린 댓글까지 모두 처리될 때까지 기다린다(내역 행 수로 확인).
  local deadline=$(( $(now_ms) + 30000 )) hist=0
  while (( $(now_ms) < deadline )); do
    hist="$(sql "SELECT COUNT(*) FROM ${POINT_SCHEMA}.point_history WHERE member_id = ${MEMBER_ID} AND accrual_date = CURRENT_DATE();")"
    (( hist >= MEMBER_COMMENTS + rows_before )) && break
    sleep 0.5
  done

  r="$(my_points "$member_jar")"; code="${r%% *}"; r="${r#* }"; ms="${r%% *}"; body="${r#* }"
  log "after writes: $body (${ms}ms)"
  [[ "$(json_field "$body" balance)" == "$expected" ]] || fail "balance $(json_field "$body" balance) != expected $expected"

  log "DB check"
  sql "SELECT 'outbox', status, COUNT(*) FROM ${MAIN_SCHEMA}.point_outbox WHERE member_id = ${MEMBER_ID} GROUP BY status;"
  sql "SELECT 'outbox_for_guest_comment', COUNT(*) FROM ${MAIN_SCHEMA}.point_outbox WHERE comment_id = ${guest_id};"
  sql "SELECT 'history', amount, COUNT(*) FROM ${POINT_SCHEMA}.point_history WHERE member_id = ${MEMBER_ID} GROUP BY amount ORDER BY amount DESC;"
  sql "SELECT 'daily', accrual_date, earned FROM ${POINT_SCHEMA}.point_daily_accrual WHERE member_id = ${MEMBER_ID};"
  [[ "$(sql "SELECT COUNT(*) FROM ${MAIN_SCHEMA}.point_outbox WHERE comment_id = ${guest_id};")" == 0 ]] || fail "guest comment was enqueued"

  # 4) 댓글 사건 시각(occurred_at, 댓글 트랜잭션 안)부터 적립 시각(point_history.created_at)까지. 같은 MySQL 서버의 두 스키마를 eventId로 잇는다.
  log "latency (occurred_at -> point_history.created_at), ms"
  sql "SELECT o.comment_id, h.amount,
              ROUND(TIMESTAMPDIFF(MICROSECOND, o.occurred_at, o.updated_at) / 1000) AS relay_ms,
              ROUND(TIMESTAMPDIFF(MICROSECOND, o.occurred_at, h.created_at) / 1000) AS accrual_ms
         FROM ${MAIN_SCHEMA}.point_outbox o JOIN ${POINT_SCHEMA}.point_history h ON h.event_id = o.event_id
        WHERE o.member_id = ${MEMBER_ID} ORDER BY o.comment_id;" | tee "$WORK_DIR/latency_db.txt"
  summarize "DB accrual_ms" "$(awk '{print $4}' "$WORK_DIR/latency_db.txt")"
  summarize "API visible_ms" "$(awk '{print $2}' "$WORK_DIR/latency_api.txt")"

  # 5-a) 프로세스는 있는데 응답이 없는 경우(docker pause). 연결은 되고 응답을 못 받으므로 응답 제한 1초 뒤 available:false.
  docker pause "$POINT_CONTAINER" >/dev/null
  for i in 1 2 3; do
    r="$(my_points "$member_jar")"; code="${r%% *}"; r="${r#* }"; ms="${r%% *}"; body="${r#* }"
    log "paused lookup $i: HTTP $code ${ms}ms $body"
    [[ "$code" == 200 && "$(json_field "$body" available)" == false ]] || { docker unpause "$POINT_CONTAINER" >/dev/null; fail "unexpected lookup while paused"; }
    (( ms < 2000 )) || { docker unpause "$POINT_CONTAINER" >/dev/null; fail "lookup while paused took ${ms}ms"; }
  done
  docker unpause "$POINT_CONTAINER" >/dev/null

  # 5-b) point-service를 멈추고 조회. 연결 거부라 바로 available:false가 와야 한다.
  log "stopping $POINT_CONTAINER"
  docker stop "$POINT_CONTAINER" >/dev/null
  for i in 1 2 3 4 5; do
    r="$(my_points "$member_jar")"; code="${r%% *}"; r="${r#* }"; ms="${r%% *}"; body="${r#* }"
    log "down lookup $i: HTTP $code ${ms}ms $body"
    [[ "$code" == 200 && "$(json_field "$body" available)" == false && "$(json_field "$body" balance)" == null ]] || fail "unexpected lookup while down"
    (( ms < 1500 )) || fail "lookup while down took ${ms}ms"
  done
  # 멈춘 동안 댓글 작성은 성공하고 메시지는 큐에 쌓인다.
  id="$(post_comment "$member_jar" "$post" '{"content":"e2e point-service 정지 중 댓글","isAnonymous":false}')"
  echo "E2E_MEMBER_COMMENT=$id" >>"$STATE_FILE"
  log "comment while point-service down: id=$id"
  sleep 3
  sql "SELECT 'outbox_while_down', status FROM ${MAIN_SCHEMA}.point_outbox WHERE comment_id = ${id};"

  # 6) 다시 띄우고 조회가 돌아오는 시간을 잰다.
  local t_start; t_start="$(now_ms)"
  docker start "$POINT_CONTAINER" >/dev/null
  log "started $POINT_CONTAINER"
  local back=""
  while (( $(now_ms) - t_start < 120000 )); do
    r="$(my_points "$member_jar")"; body="${r#* }"; body="${body#* }"
    if [[ "$(json_field "$body" available)" == true ]]; then back="$(( $(now_ms) - t_start ))"; break; fi
    sleep 0.5
  done
  [[ -n "$back" ]] || fail "lookup did not recover within 120s"
  log "lookup available again after ${back}ms: $body"
  [[ "$(json_field "$body" balance)" == "$expected" ]] || fail "balance after restart $(json_field "$body" balance) != $expected"
  deadline=$(( $(now_ms) + 30000 ))
  local done_rows=0
  while (( $(now_ms) < deadline )); do
    done_rows="$(sql "SELECT COUNT(*) FROM ${POINT_SCHEMA}.point_history WHERE source_id = ${id};")"
    (( done_rows == 1 )) && break
    sleep 0.5
  done
  (( done_rows == 1 )) || fail "comment written while down was not processed after restart"
  sql "SELECT 'history_for_down_comment', amount, ROUND(TIMESTAMPDIFF(MICROSECOND, occurred_at, created_at) / 1000) FROM ${POINT_SCHEMA}.point_history WHERE source_id = ${id};"
  log "PASS"
}

summarize() { # summarize <label> <newline-separated numbers>
  printf '%s\n' "$2" | grep -E '^[0-9]+$' | sort -n | awk -v label="$1" '
    { v[NR] = $1; s += $1 }
    END {
      if (NR == 0) { print label ": no data"; exit }
      i50 = int((NR + 1) * 0.5); if (i50 < 1) i50 = 1
      i90 = int((NR * 0.9) + 0.999); if (i90 > NR) i90 = NR
      printf "%s: n=%d min=%d p50=%d p90=%d max=%d avg=%d\n", label, NR, v[1], v[i50], v[i90], v[NR], s / NR
    }'
}

cmd_cleanup() {
  [[ -f "$STATE_FILE" ]] || log "no state file; cleaning by member id only"
  local post="" ids=""
  if [[ -f "$STATE_FILE" ]]; then
    post="$(grep '^E2E_POST=' "$STATE_FILE" | head -1 | cut -d= -f2 || true)"
    ids="$(grep -E '^E2E_(MEMBER|GUEST)_COMMENT=' "$STATE_FILE" | cut -d= -f2 | paste -sd, - || true)"
  fi
  local where="member_id = ${MEMBER_ID}"
  [[ -n "$ids" ]] && where="(${where} OR comment_id IN (${ids}))"
  local n
  n="$(sql "SELECT COUNT(*) FROM ${MAIN_SCHEMA}.comment WHERE ${where};")"
  sql "SET FOREIGN_KEY_CHECKS = 0;
       DELETE FROM ${MAIN_SCHEMA}.notification WHERE comment_id IN (SELECT comment_id FROM ${MAIN_SCHEMA}.comment WHERE ${where}) OR receiver_id = ${MEMBER_ID};
       DELETE FROM ${MAIN_SCHEMA}.content_moderation WHERE member_id = ${MEMBER_ID} OR (target_type = 'COMMENT' AND target_id IN (SELECT comment_id FROM ${MAIN_SCHEMA}.comment WHERE ${where}));
       DELETE FROM ${MAIN_SCHEMA}.content_filter_hold WHERE member_id = ${MEMBER_ID};
       DELETE FROM ${MAIN_SCHEMA}.comment WHERE ${where};
       SET FOREIGN_KEY_CHECKS = 1;
       DELETE FROM ${MAIN_SCHEMA}.point_outbox WHERE member_id = ${MEMBER_ID};
       DELETE FROM ${MAIN_SCHEMA}.persistent_logins WHERE member_public_id = (SELECT public_id FROM ${MAIN_SCHEMA}.member WHERE member_id = ${MEMBER_ID});
       DELETE FROM ${MAIN_SCHEMA}.member WHERE member_id = ${MEMBER_ID};
       DELETE FROM ${POINT_SCHEMA}.point_history WHERE member_id = ${MEMBER_ID};
       DELETE FROM ${POINT_SCHEMA}.point_daily_accrual WHERE member_id = ${MEMBER_ID};
       DELETE FROM ${POINT_SCHEMA}.point_account WHERE member_id = ${MEMBER_ID};" || true
  if [[ -n "$post" && "$n" -gt 0 ]]; then
    sql "UPDATE ${MAIN_SCHEMA}.post SET comment_count = GREATEST(comment_count - ${n}, 0) WHERE public_id = '${post}';"
  fi
  rm -f "$STATE_FILE"
  log "cleanup done (comments removed: $n)"
}

case "${1:-}" in
  seed) cmd_seed ;;
  run) cmd_run ;;
  cleanup) cmd_cleanup ;;
  *) echo "usage: $0 seed|run|cleanup" >&2; exit 2 ;;
esac
