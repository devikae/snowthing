#!/usr/bin/env bash
# 로컬 전용. 이미 떠 있는 MySQL 컨테이너(snowthing-mysql)에 포인트 스키마, 계정, 표를 만든다.
# docker-compose.yml의 initdb 스크립트는 새 볼륨에서만 돌기 때문에, 기존 볼륨에서는 이 스크립트를 한 번 실행한다.
# 여러 번 실행해도 안전하다. 기존 데이터와 볼륨은 건드리지 않는다.
#
#   SNOWTHING_POINT_DB_PASSWORD=로컬비밀번호 scripts/local-point-db.sh
#
# 1) point-service/database/local/init-point-db.sh를 컨테이너 안에서 실행해 스키마와 계정을 만든다.
# 2) 운영과 같은 러너(scripts/run-production-migrations.sh)로 point-service/database를 snowthing_point에 적용한다.
#    러너는 같은 MySQL 이미지 안에서 돌린다(호스트에 mysql 클라이언트가 없어도 된다). 마이그레이션 계정은 로컬 root다.
set -euo pipefail

CONTAINER="${SNOWTHING_MYSQL_CONTAINER:-snowthing-mysql}"
REPO_ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
# Git Bash에서는 docker가 받을 수 있는 Windows 경로로 바꾼다.
REPO_ROOT_FOR_DOCKER="$(cd "$REPO_ROOT" && { pwd -W 2>/dev/null || pwd; })"

if [[ -z "${SNOWTHING_POINT_DB_PASSWORD:-}" ]]; then
  echo "SNOWTHING_POINT_DB_PASSWORD is required (local point user password)." >&2
  exit 1
fi
export SNOWTHING_POINT_DB_USERNAME="${SNOWTHING_POINT_DB_USERNAME:-snowpoint}"
export SNOWTHING_POINT_DB_PASSWORD

if [[ "$(docker inspect --format '{{.State.Running}}' "$CONTAINER" 2>/dev/null)" != "true" ]]; then
  echo "MySQL container is not running: ${CONTAINER}" >&2
  exit 1
fi

# 비밀번호는 명령줄에 쓰지 않고 환경변수 이름만 넘긴다(docker -e NAME은 현재 셸의 값을 넘긴다).
docker exec -i -e SNOWTHING_POINT_DB_USERNAME -e SNOWTHING_POINT_DB_PASSWORD "$CONTAINER" bash -s \
  < "$REPO_ROOT/point-service/database/local/init-point-db.sh"

SNOWTHING_MIGRATION_DB_PASSWORD="$(docker exec "$CONTAINER" printenv MYSQL_ROOT_PASSWORD)"
export SNOWTHING_MIGRATION_DB_PASSWORD
MYSQL_IMAGE="$(docker inspect --format '{{.Config.Image}}' "$CONTAINER")"

MSYS_NO_PATHCONV=1 docker run --rm \
  --network "container:${CONTAINER}" \
  -v "${REPO_ROOT_FOR_DOCKER}:/work:ro" -w /work \
  -e SNOWTHING_MIGRATION_DB_HOST=127.0.0.1 \
  -e SNOWTHING_MIGRATION_DB_NAME=snowthing_point \
  -e SNOWTHING_MIGRATION_DB_USERNAME=root \
  -e SNOWTHING_MIGRATION_DB_PASSWORD \
  -e SNOWTHING_MIGRATION_DB_AUTH_MODE=password \
  -e SNOWTHING_MIGRATION_DB_SSL_MODE=REQUIRED \
  -e SNOWTHING_MIGRATION_LOG_DIR=/tmp/snowthing-migration \
  -e SNOWTHING_MIGRATION_PRINT_FULL_ERROR=true \
  --entrypoint bash "$MYSQL_IMAGE" \
  scripts/run-production-migrations.sh point-service/database

# 3) 권한 점검. 포인트 계정은 snowthing_point에서 DML만 되고, 표를 만들거나 바꿀 수 없고, 메인 스키마(snowthing)를 읽을 수 없어야 한다.
point_sql() {
  docker exec -i -e SNOWTHING_POINT_DB_USERNAME -e SNOWTHING_POINT_DB_PASSWORD "$CONTAINER" \
    sh -c 'MYSQL_PWD="$SNOWTHING_POINT_DB_PASSWORD" mysql --user="$SNOWTHING_POINT_DB_USERNAME" --batch --skip-column-names' 2>&1
}
expect_denied() {
  local description="$1" sql="$2" output
  if output="$(echo "$sql" | point_sql)"; then
    echo "Privilege check failed: point user could ${description}" >&2
    exit 1
  fi
  if ! grep -q "denied" <<< "$output"; then
    echo "Privilege check failed: unexpected error while checking ${description}: ${output}" >&2
    exit 1
  fi
}
echo "SELECT COUNT(*) FROM snowthing_point.point_account" | point_sql >/dev/null
expect_denied "read the main schema" "SELECT COUNT(*) FROM snowthing.member"
expect_denied "create a table in snowthing_point" "CREATE TABLE snowthing_point.privilege_probe (id INT)"
expect_denied "alter a point table" "ALTER TABLE snowthing_point.point_account ADD COLUMN privilege_probe INT"
echo "Privilege check passed: point user has DML on snowthing_point only and cannot read snowthing."
