#!/usr/bin/env bash
# 로컬 전용. MySQL 컨테이너 안에서 포인트 스키마와 계정을 만든다(운영은 P10에서 따로 만든다).
# 두 경로로 쓴다.
#  1) 새 볼륨: docker-compose.yml이 /docker-entrypoint-initdb.d/에 넣어 첫 기동 때 한 번 실행한다.
#     이때는 마이그레이션 파일도 같이 적용한다(/docker-entrypoint-initdb.d/point-ddl).
#  2) 이미 있는 볼륨: initdb 스크립트가 다시 돌지 않으므로 scripts/local-point-db.sh가 이 파일을 컨테이너에 넘겨 실행한다.
#     마이그레이션은 그 스크립트가 운영과 같은 러너로 적용한다.
# 여러 번 실행해도 안전하다(IF NOT EXISTS, GRANT는 같은 권한을 다시 줘도 그대로).
set -euo pipefail

POINT_USER="${SNOWTHING_POINT_DB_USERNAME:-snowpoint}"
POINT_PASSWORD="${SNOWTHING_POINT_DB_PASSWORD:-}"
DDL_DIRECTORY=/docker-entrypoint-initdb.d/point-ddl

if [[ ! "$POINT_USER" =~ ^[A-Za-z0-9_]{1,32}$ ]]; then
  echo "SNOWTHING_POINT_DB_USERNAME must be 1-32 letters, digits or underscores." >&2
  exit 1
fi

mysql_root() {
  MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql --user=root "$@"
}

mysql_root <<'SQL'
CREATE DATABASE IF NOT EXISTS snowthing_point CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
CREATE DATABASE IF NOT EXISTS snowthing_point_test CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
SQL
echo "point schemas ready: snowthing_point, snowthing_point_test"

if [[ -z "$POINT_PASSWORD" ]]; then
  echo "SNOWTHING_POINT_DB_PASSWORD is empty; skipped creating the point user." >&2
else
  # 비밀번호의 작은따옴표를 SQL 문자열에 맞게 겹쳐 쓴다.
  escaped_password="${POINT_PASSWORD//\'/\'\'}"
  # 앱 스키마는 DML만 준다(운영과 같은 최소 권한). 시험 스키마는 테스트가 마이그레이션 파일로 표를 만들어 모든 권한을 준다.
  # 메인 스키마(snowthing) 권한은 주지 않는다.
  mysql_root <<SQL
CREATE USER IF NOT EXISTS '${POINT_USER}'@'%' IDENTIFIED BY '${escaped_password}';
ALTER USER '${POINT_USER}'@'%' IDENTIFIED BY '${escaped_password}';
GRANT SELECT, INSERT, UPDATE, DELETE ON snowthing_point.* TO '${POINT_USER}'@'%';
GRANT ALL PRIVILEGES ON snowthing_point_test.* TO '${POINT_USER}'@'%';
SQL
  echo "point user ready: ${POINT_USER} (DML on snowthing_point, all on snowthing_point_test)"
fi

if [[ -d "$DDL_DIRECTORY" ]]; then
  for migration_file in "$DDL_DIRECTORY"/[0-9][0-9][0-9]_migration_*.sql; do
    [[ -e "$migration_file" ]] || continue
    echo "applying $(basename "$migration_file") to snowthing_point"
    mysql_root --database=snowthing_point < "$migration_file"
  done
fi
