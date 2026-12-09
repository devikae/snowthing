#!/usr/bin/env bash
set -euo pipefail

SERVICE="${1:?service is required}"
IMAGE_URI="${2:?image URI is required}"
AWS_REGION="${3:?AWS region is required}"
CHAT_CONNECTIONS_PER_IP=5
CHAT_HANDSHAKES_PER_SECOND=3
CHAT_HANDSHAKE_BURST=6
NGINX_MANAGED_CONFIG_PATH="/etc/nginx/conf.d/snowthing-upload-limit.conf"
NGINX_MAIN_CONFIG_PATH="/etc/nginx/nginx.conf"
NGINX_CONF_D_PATH="/etc/nginx/conf.d"
NGINX_SITES_ENABLED_PATH="/etc/nginx/sites-enabled"
NGINX_WEBSOCKET_SNIPPET_PATH="/etc/nginx/snippets/snowthing-websocket.conf"
NGINX_WEBSOCKET_INCLUDE="include /etc/nginx/snippets/snowthing-websocket.conf;"
NGINX_CAM_ORIGIN_CONFIG_PATH="/etc/nginx/conf.d/snowthing-cam-origin.conf"
PROD_ENV_PATH="/etc/snowthing/prod.env"
# 서비스마다 지금 실행 중인 digest 주소를 남긴다. compose.prod.yml을 손으로 다시 띄울 때 --env-file로 함께 넘긴다.
IMAGE_RECORD_PATH="/etc/snowthing/images.env"
# 서버에 /etc/snowthing/parameter-store.env가 있을 때만 Parameter Store 값을 함께 읽는다(IKA-110). 없으면 prod.env만 쓴다.
# shellcheck source=scripts/lib/prod-secrets.sh
source "$(dirname "${BASH_SOURCE[0]}")/lib/prod-secrets.sh"
CLOUDFLARE_IPV4_RANGES=(
  "173.245.48.0/20"
  "103.21.244.0/22"
  "103.22.200.0/22"
  "103.31.4.0/22"
  "141.101.64.0/18"
  "108.162.192.0/18"
  "190.93.240.0/20"
  "188.114.96.0/20"
  "197.234.240.0/22"
  "198.41.128.0/17"
  "162.158.0.0/15"
  "104.16.0.0/13"
  "104.24.0.0/14"
  "172.64.0.0/13"
  "131.0.72.0/22"
)
# 지금 보안 그룹은 Cloudflare IPv4만 들여보낸다. 원본에 IPv6가 열려도 방문자가 엣지 주소 하나로 묶이지 않게 함께 등록한다.
CLOUDFLARE_IPV6_RANGES=(
  "2400:cb00::/32"
  "2606:4700::/32"
  "2803:f800::/32"
  "2405:b500::/32"
  "2405:8100::/32"
  "2a06:98c0::/29"
  "2c0f:f248::/32"
)

case "$SERVICE" in
  backend)
    IMAGE_VARIABLE="BACKEND_IMAGE_URI"
    CONTAINER_NAME="snowthing-backend"
    HEALTH_URL="http://127.0.0.1:8080/api/v1/master/resorts"
    EXPECTED_STATUS='200'
    HEALTH_KIND='http'
    ;;
  frontend)
    IMAGE_VARIABLE="FRONTEND_IMAGE_URI"
    CONTAINER_NAME="snowthing-frontend"
    HEALTH_URL="http://127.0.0.1:3000"
    EXPECTED_STATUS='200|304'
    HEALTH_KIND='http'
    ;;
  mcp-bot)
    IMAGE_VARIABLE="MCP_BOT_IMAGE_URI"
    CONTAINER_NAME="snowthing-mcp-bot"
    HEALTH_URL=''
    EXPECTED_STATUS=''
    HEALTH_KIND='container'
    ;;
  point-service)
    IMAGE_VARIABLE="POINT_SERVICE_IMAGE_URI"
    CONTAINER_NAME="snowthing-point-service"
    HEALTH_URL="http://127.0.0.1:8081/actuator/health"
    EXPECTED_STATUS='200'
    HEALTH_KIND='http'
    ;;
  *)
    echo "지원하지 않는 서비스입니다: $SERVICE" >&2
    exit 2
    ;;
esac

if [[ ! "$IMAGE_URI" =~ @sha256:[0-9a-f]{64}$ ]]; then
  echo "digest로 고정된 ECR 이미지 주소만 배포할 수 있습니다: $IMAGE_URI" >&2
  exit 2
fi

REGISTRY="${IMAGE_URI%%/*}"
IMAGE_REPOSITORY="${IMAGE_URI%@sha256:*}"
PREVIOUS_IMAGE="$(docker inspect --format '{{.Config.Image}}' "$CONTAINER_NAME" 2>/dev/null || true)"
PREVIOUS_IMAGE_ID="$(docker image inspect --format '{{.Id}}' "$PREVIOUS_IMAGE" 2>/dev/null || true)"

# 기록 파일에서 한 변수 줄만 바꾼다. 백엔드와 프론트 배포가 겹쳐도 서로의 줄을 지우지 않게 잠근다.
record_image() {
  local variable="$1" image="$2"
  if [[ ! "$image" =~ @sha256:[0-9a-f]{64}$ ]]; then
    echo "digest가 아닌 이미지 주소는 기록하지 않습니다: $variable=$image" >&2
    return 1
  fi
  (
    flock -w 30 9 || exit 1
    local temporary_path
    temporary_path="$(mktemp "${IMAGE_RECORD_PATH}.XXXXXX")"
    if [[ -f "$IMAGE_RECORD_PATH" ]]; then
      grep -v "^${variable}=" "$IMAGE_RECORD_PATH" > "$temporary_path" || true
    fi
    printf '%s=%s
' "$variable" "$image" >> "$temporary_path"
    chmod 0644 "$temporary_path"
    mv -f "$temporary_path" "$IMAGE_RECORD_PATH"
  ) 9> "${IMAGE_RECORD_PATH}.lock"
}

# 기록 파일이 생기기 전부터 떠 있던 서비스는 실행 중인 컨테이너의 digest로 채운다.
# 다른 서비스 줄이 비어 있으면 손으로 다시 띄울 때 그 서비스가 존재하지 않는 기본 태그를 찾게 된다.
seed_image_records() {
  local entry variable container image
  for entry in BACKEND_IMAGE_URI:snowthing-backend FRONTEND_IMAGE_URI:snowthing-frontend MCP_BOT_IMAGE_URI:snowthing-mcp-bot POINT_SERVICE_IMAGE_URI:snowthing-point-service; do
    variable="${entry%%:*}"
    container="${entry#*:}"
    if [[ -f "$IMAGE_RECORD_PATH" ]] && grep -q "^${variable}=" "$IMAGE_RECORD_PATH"; then
      continue
    fi
    image="$(docker inspect --format '{{.Config.Image}}' "$container" 2>/dev/null || true)"
    if [[ "$image" =~ @sha256:[0-9a-f]{64}$ ]]; then
      record_image "$variable" "$image" || echo "$variable 초기 기록 실패, 배포는 계속합니다." >&2
    fi
  done
}

# Redis(IKA-133)는 ECR이 아닌 공식 이미지를 digest로 고정해 쓰므로 따로 배포하지 않는다. 백엔드를 바꾸기 전에 띄운다.
# 이미 같은 설정으로 떠 있으면 compose가 그대로 둔다. 실패해도 백엔드 배포는 계속한다.
# 백엔드는 Redis 없이도 뜨고(지연 연결), 저장소가 redis여도 실패한 호출은 MySQL로 간다.
ensure_redis_up() {
  if prod_compose "" up -d --no-build redis; then
    echo "redis 컨테이너 확인: $(docker inspect --format '{{.State.Status}} health={{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' snowthing-redis 2>/dev/null || echo unknown)"
  else
    echo "redis 컨테이너를 띄우지 못했지만 백엔드 배포는 계속합니다(속도 제한은 MySQL로 동작)." >&2
  fi
}

compose_service_up() {
  local image="$1"
  # 셸 환경변수가 --env-file 값보다 우선하므로 대상 서비스만 새 digest로 바뀐다.
  prod_compose "$IMAGE_VARIABLE=$image" up -d --no-build "$SERVICE"
}

cleanup_service_images() {
  local current_image_id repository digest image_id repository_digest
  local removed_count=0

  current_image_id="$(docker image inspect --format '{{.Id}}' "$IMAGE_URI" 2>/dev/null || true)"
  if [[ -z "$current_image_id" ]]; then
    echo "이미지 정리 건너뜀: 현재 배포 이미지 ID를 확인할 수 없습니다." >&2
    return 1
  fi

  echo "Docker 이미지 정리 전 사용량"
  docker system df || true

  while read -r repository digest image_id; do
    [[ "$repository" == "$IMAGE_REPOSITORY" ]] || continue
    [[ "$digest" != "<none>" ]] || continue
    [[ "$image_id" != "$current_image_id" ]] || continue
    [[ -z "$PREVIOUS_IMAGE_ID" || "$image_id" != "$PREVIOUS_IMAGE_ID" ]] || continue

    repository_digest="${repository}@${digest}"
    if docker image rm "$repository_digest"; then
      removed_count=$((removed_count + 1))
    else
      echo "오래된 이미지 삭제 실패, 배포는 유지합니다: $repository_digest" >&2
    fi
  done < <(docker image ls --digests --no-trunc --format '{{.Repository}} {{.Digest}} {{.ID}}' | sort -u)

  if ! docker builder prune -af; then
    echo "Docker 빌드 캐시 정리에 실패했지만 배포는 유지합니다." >&2
  fi

  echo "$SERVICE 오래된 로컬 이미지 ${removed_count}개 정리 완료"
  echo "보호 이미지: current=$current_image_id previous=${PREVIOUS_IMAGE_ID:-none}"
  echo "Docker 이미지 정리 후 사용량"
  docker system df || true
}

configure_nginx_cam_origin() {
  # CloudFront(cam.snowthing.org)가 캠 영상 조각을 가져가는 원본 입구다.
  # CloudFront는 Host에 EC2 공개 DNS 이름을 보내고, 보안 그룹이 CloudFront 주소만 80번에 들여보낸다.
  local config_path backup_path
  config_path="$NGINX_CAM_ORIGIN_CONFIG_PATH"
  backup_path=""
  if [[ -f "$config_path" ]]; then
    backup_path="$(mktemp)"
    cp "$config_path" "$backup_path"
  fi

  printf '%s\n' \
    'server {' \
    '    listen 80;' \
    '    server_name ~^ec2-[0-9-]+\.ap-northeast-2\.compute\.amazonaws\.com$;' \
    '    location /stream-proxy/ {' \
    '        limit_except GET HEAD { deny all; }' \
    '        proxy_pass http://127.0.0.1:3000;' \
    '        proxy_http_version 1.1;' \
    '        proxy_set_header Host snowthing.org;' \
    '        proxy_set_header X-Forwarded-Proto https;' \
    '    }' \
    '    location / {' \
    '        return 404;' \
    '    }' \
    '}' > "$config_path"

  if nginx -t; then
    systemctl reload nginx
    [[ -n "$backup_path" ]] && rm -f "$backup_path"
    echo "Nginx cam origin configured"
    return 0
  fi

  if [[ -n "$backup_path" ]]; then
    cp "$backup_path" "$config_path"
    rm -f "$backup_path"
  else
    rm -f "$config_path"
  fi
  nginx -t || true
  echo "Failed to configure the Nginx cam origin" >&2
  return 1
}

configure_nginx_request_limits() {
  local config_path backup_path real_ip_header_exists real_ip_recursive_exists server_tokens_exists
  config_path="$NGINX_MANAGED_CONFIG_PATH"
  backup_path=""
  real_ip_header_exists=false
  real_ip_recursive_exists=false
  server_tokens_exists=false

  # 서버에 이미 같은 지시어가 있으면 중복 오류가 나므로 그때는 쓰지 않는다.
  if nginx_directive_exists_outside_managed_file 'server_tokens'; then
    server_tokens_exists=true
  fi

  if nginx_directive_exists_outside_managed_file 'real_ip_header'; then
    real_ip_header_exists=true
  fi
  if nginx_directive_exists_outside_managed_file 'real_ip_recursive'; then
    real_ip_recursive_exists=true
  fi

  if [[ -f "$config_path" ]]; then
    backup_path="$(mktemp)"
    cp "$config_path" "$backup_path"
  fi

  {
    printf '%s\n' 'client_max_body_size 6m;'
    # Nginx가 직접 만드는 응답(301, 4xx, 5xx)에 버전을 싣지 않는다(IKA-120).
    if [[ "$server_tokens_exists" == false ]]; then
      printf '%s\n' 'server_tokens off;'
    fi
    for cloudflare_range in "${CLOUDFLARE_IPV4_RANGES[@]}" "${CLOUDFLARE_IPV6_RANGES[@]}"; do
      printf 'set_real_ip_from %s;\n' "$cloudflare_range"
    done
    if [[ "$real_ip_header_exists" == false ]]; then
      printf '%s\n' 'real_ip_header CF-Connecting-IP;'
    fi
    if [[ "$real_ip_recursive_exists" == false ]]; then
      printf '%s\n' 'real_ip_recursive on;'
    fi
    # proxy_set_header를 하나도 두지 않은 location에만 상속된다. 그런 location이 클라이언트가 보낸
    # X-Real-IP, X-Forwarded-For를 그대로 넘기지 않게 한다. 자체 proxy_set_header가 있는 location은 그대로다.
    printf '%s\n' \
      'proxy_set_header X-Real-IP $remote_addr;' \
      'proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;'
    printf '%s\n' \
      'map $uri $snowthing_chat_limit_key {' \
      '  default "";' \
      '  ~^/ws-chat $binary_remote_addr;' \
      '}' \
      'limit_conn_zone $snowthing_chat_limit_key zone=snowthing_chat_connections:10m;' \
      'limit_req_zone $snowthing_chat_limit_key zone=snowthing_chat_handshakes:10m rate='"${CHAT_HANDSHAKES_PER_SECOND}"'r/s;' \
      'limit_conn snowthing_chat_connections '"${CHAT_CONNECTIONS_PER_IP}"';' \
      'limit_conn_status 429;' \
      'limit_req zone=snowthing_chat_handshakes burst='"${CHAT_HANDSHAKE_BURST}"' nodelay;' \
      'limit_req_status 429;'
  } > "$config_path"
  if nginx -t; then
    systemctl reload nginx
    [[ -n "$backup_path" ]] && rm -f "$backup_path"
    echo "Nginx upload, trusted proxy, and live chat limits configured"
    return 0
  fi

  if [[ -n "$backup_path" ]]; then
    cp "$backup_path" "$config_path"
    rm -f "$backup_path"
  else
    rm -f "$config_path"
  fi
  nginx -t || true
  echo "Failed to configure Nginx request limits" >&2
  return 1
}

report_nginx_client_ip_headers() {
  # 서버 블록은 저장소 밖에서 관리한다. 손으로 만든 설정 파일(이 스크립트가 쓰는 파일 제외)에서 백엔드로 넘기는 proxy_pass 수와
  # IP 헤더를 덮어쓰는 줄 수만 남긴다. 설정 원문은 출력하지 않는다. 덮어쓰는 줄이 proxy_pass보다 적으면 서버 설정을 확인한다.
  local summary
  summary="$(nginx -T 2>/dev/null | awk \
    -v managed="$NGINX_MANAGED_CONFIG_PATH" \
    -v snippet="$NGINX_WEBSOCKET_SNIPPET_PATH" \
    -v cam="$NGINX_CAM_ORIGIN_CONFIG_PATH" '
    /^# configuration file / {
      file = $4
      sub(/:$/, "", file)
      skip = (file == managed || file == snippet || file == cam)
      next
    }
    skip { next }
    /proxy_pass[[:space:]]+http:\/\/(127\.0\.0\.1|localhost):8080/ { backend++ }
    /proxy_set_header[[:space:]]+X-Real-IP[[:space:]]+\$remote_addr/ { real_ip++ }
    /proxy_set_header[[:space:]]+X-Forwarded-For[[:space:]]+\$(proxy_add_x_forwarded_for|remote_addr)/ { forwarded++ }
    END {
      printf "backend_proxy_pass=%d x_real_ip_overwrite=%d x_forwarded_for_overwrite=%d", backend, real_ip, forwarded
    }' || true)"
  echo "Nginx client IP headers outside managed files: ${summary:-unavailable}"
}

nginx_directive_exists_outside_managed_file() {
  local directive="$1" managed_filename
  managed_filename="$(basename "$NGINX_MANAGED_CONFIG_PATH")"

  grep -Eq "^[[:space:]]*${directive}[[:space:]]" "$NGINX_MAIN_CONFIG_PATH" \
    || grep -R -E -q \
      --include='*.conf' \
      --exclude="$managed_filename" \
      "^[[:space:]]*${directive}[[:space:]]" \
      "$NGINX_CONF_D_PATH" "$NGINX_SITES_ENABLED_PATH" 2>/dev/null
}

configure_nginx_websocket_proxy() {
  local candidate_path server_config_path server_backup_path snippet_backup_path rendered_config_path
  server_config_path=""
  server_backup_path=""
  snippet_backup_path=""

  while IFS= read -r candidate_path; do
    if grep -Eq '^[[:space:]]*server_name[[:space:]].*snowthing\.org' "$candidate_path" \
      && grep -Eq 'proxy_pass[[:space:]]+http://127\.0\.0\.1:3000|listen[[:space:]].*443' "$candidate_path"; then
      server_config_path="$(readlink -f "$candidate_path")"
      break
    fi
  done < <(find "$NGINX_SITES_ENABLED_PATH" "$NGINX_CONF_D_PATH" \
    -maxdepth 1 -type f -o -type l 2>/dev/null | sort)

  if [[ -z "$server_config_path" ]]; then
    echo "Unable to find the Nginx server block for snowthing.org" >&2
    return 1
  fi

  if grep -Eq '^[[:space:]]*location[[:space:]]+(/ws-chat|\^~[[:space:]]+/ws-chat)' "$server_config_path"; then
    echo "Nginx WebSocket proxy is already configured"
    return 0
  fi

  install -d -m 0755 "$(dirname "$NGINX_WEBSOCKET_SNIPPET_PATH")"
  server_backup_path="$(mktemp)"
  cp "$server_config_path" "$server_backup_path"
  if [[ -f "$NGINX_WEBSOCKET_SNIPPET_PATH" ]]; then
    snippet_backup_path="$(mktemp)"
    cp "$NGINX_WEBSOCKET_SNIPPET_PATH" "$snippet_backup_path"
  fi

  cat > "$NGINX_WEBSOCKET_SNIPPET_PATH" <<'EOF'
location /ws-chat {
    proxy_pass http://127.0.0.1:8080;
    proxy_http_version 1.1;
    proxy_set_header Upgrade $http_upgrade;
    proxy_set_header Connection "upgrade";
    proxy_set_header Host $host;
    proxy_set_header X-Real-IP $remote_addr;
    proxy_set_header X-Forwarded-For $proxy_add_x_forwarded_for;
    proxy_set_header X-Forwarded-Proto $scheme;
    proxy_read_timeout 3600s;
    proxy_send_timeout 3600s;
    proxy_buffering off;
}
EOF

  rendered_config_path="$(mktemp)"
  if ! awk -v include_line="    $NGINX_WEBSOCKET_INCLUDE" '
    function brace_delta(line, opened, closed) {
      opened = gsub(/\{/, "{", line)
      closed = gsub(/\}/, "}", line)
      return opened - closed
    }
    /^[[:space:]]*server[[:space:]]*\{/ && !in_server {
      in_server = 1
      depth = 0
      has_domain = 0
      serves_https_or_frontend = 0
      has_include = 0
    }
    {
      if (in_server) {
        if ($0 ~ /^[[:space:]]*server_name[[:space:]].*snowthing\.org/) has_domain = 1
        if ($0 ~ /listen[[:space:]].*443/ || $0 ~ /proxy_pass[[:space:]]+http:\/\/127\.0\.0\.1:3000/) serves_https_or_frontend = 1
        if (index($0, include_line) > 0) has_include = 1
        depth += brace_delta($0)
        if (depth == 0) {
          if (has_domain && serves_https_or_frontend && !has_include) {
            print include_line
            inserted = 1
          }
          if (has_domain && serves_https_or_frontend && has_include) {
            target_already_configured = 1
          }
          in_server = 0
        }
      }
      print
    }
    END {
      if (!inserted && !target_already_configured) exit 42
    }
  ' "$server_config_path" > "$rendered_config_path"; then
    rm -f "$rendered_config_path"
    restore_nginx_websocket_config "$server_config_path" "$server_backup_path" "$snippet_backup_path"
    echo "Unable to add the WebSocket include to the snowthing.org HTTPS server block" >&2
    return 1
  fi

  cp "$rendered_config_path" "$server_config_path"
  rm -f "$rendered_config_path"
  if nginx -t; then
    systemctl reload nginx
    rm -f "$server_backup_path"
    [[ -n "$snippet_backup_path" ]] && rm -f "$snippet_backup_path"
    echo "Nginx WebSocket proxy configured"
    return 0
  fi

  restore_nginx_websocket_config "$server_config_path" "$server_backup_path" "$snippet_backup_path"
  nginx -t || true
  echo "Failed to configure the Nginx WebSocket proxy" >&2
  return 1
}

restore_nginx_websocket_config() {
  local server_config_path="$1" server_backup_path="$2" snippet_backup_path="$3"
  cp "$server_backup_path" "$server_config_path"
  rm -f "$server_backup_path"
  if [[ -n "$snippet_backup_path" ]]; then
    cp "$snippet_backup_path" "$NGINX_WEBSOCKET_SNIPPET_PATH"
    rm -f "$snippet_backup_path"
  else
    rm -f "$NGINX_WEBSOCKET_SNIPPET_PATH"
  fi
}

check_health() {
  local attempt status
  for attempt in $(seq 1 12); do
    if [[ "$HEALTH_KIND" == 'container' ]]; then
      status="$(docker inspect --format '{{if .State.Health}}{{.State.Health.Status}}{{else}}no-healthcheck{{end}}' "$CONTAINER_NAME" 2>/dev/null || true)"
      if [[ "$status" == 'no-healthcheck' ]]; then
        echo "$SERVICE 컨테이너에 HEALTHCHECK가 정의되어 있지 않습니다" >&2
        return 1
      fi
      if [[ "$status" == 'healthy' ]]; then
        echo "$SERVICE health check passed (container healthy)"
        return 0
      fi
      echo "$SERVICE startup pending ($attempt/12, health=$status)"
      sleep 5
      continue
    fi
    status="$(curl --silent --output /dev/null --write-out '%{http_code}' \
      --connect-timeout 2 --max-time 5 "$HEALTH_URL" || true)"
    if [[ "$status" =~ ^($EXPECTED_STATUS)$ ]]; then
      echo "$SERVICE 헬스체크 성공 (HTTP $status)"
      return 0
    fi
    echo "$SERVICE 시작 대기 중 ($attempt/12, HTTP $status)"
    sleep 5
  done
  return 1
}

prepare_diagnostic_directory() {
  install -d -m 0700 /var/log/snowthing-deploy
  find /var/log/snowthing-deploy -type f -name '*.log' -mtime +14 -delete
}

prepare_chat_audit_directory() {
  install -d -o 1001 -g 1001 -m 0700 /var/log/snowthing-chat
}

collect_diagnostics() {
  local timestamp diagnostic_file
  timestamp="$(date -u +'%Y%m%dT%H%M%SZ')"
  prepare_diagnostic_directory
  diagnostic_file="/var/log/snowthing-deploy/${SERVICE}-${timestamp}.log"

  {
    echo "timestamp_utc=$timestamp"
    echo "service=$SERVICE"
    echo "target_image=$IMAGE_URI"
    echo "=== docker ps -a ==="
    docker ps -a --filter "name=^/${CONTAINER_NAME}$" --no-trunc || true
    echo "=== docker inspect (secrets excluded) ==="
    docker inspect --format 'image={{.Config.Image}} status={{.State.Status}} running={{.State.Running}} exit_code={{.State.ExitCode}} error={{.State.Error}} started_at={{.State.StartedAt}} finished_at={{.State.FinishedAt}} restart_count={{.RestartCount}} network_mode={{.HostConfig.NetworkMode}}' "$CONTAINER_NAME" || true
    echo "=== container logs (last 100 lines) ==="
    docker logs --tail 100 --timestamps "$CONTAINER_NAME" 2>&1 || true
    echo "=== nginx error log (last 100 lines) ==="
    tail -n 100 /var/log/nginx/error.log 2>&1 || true
  } > "$diagnostic_file" 2>&1
  chmod 0600 "$diagnostic_file"

  echo "Deployment diagnostics saved on EC2: $diagnostic_file" >&2
  echo "service=$SERVICE container=$CONTAINER_NAME target_image=$IMAGE_URI" >&2
  docker inspect --format 'status={{.State.Status}} running={{.State.Running}} exit_code={{.State.ExitCode}} restart_count={{.RestartCount}}' "$CONTAINER_NAME" 2>/dev/null >&2 || true
}

# 서버를 건드리기 전에 비밀값부터 읽는다. 읽지 못하면 여기서 끝나고 실행 중인 컨테이너는 그대로다.
prod_secrets_load "$AWS_REGION"
if [[ -n "$PROD_SECRETS_SOURCE" ]]; then
  # 필수 값이 빠졌으면 pull 전에 실패한다. 값은 출력하지 않는다.
  prod_compose "$IMAGE_VARIABLE=$IMAGE_URI" config --quiet
fi

echo "ECR 로그인 및 digest 이미지 pull"
prepare_diagnostic_directory
if [[ "$SERVICE" == "backend" ]]; then
  configure_nginx_request_limits
  configure_nginx_websocket_proxy
  report_nginx_client_ip_headers
  prepare_chat_audit_directory
fi
if [[ "$SERVICE" == "frontend" ]]; then
  configure_nginx_cam_origin
fi
aws ecr get-login-password --region "$AWS_REGION" \
  | docker login --username AWS --password-stdin "$REGISTRY"
docker pull "$IMAGE_URI"

echo "$SERVICE 컨테이너를 새 digest로 교체"
seed_image_records
if [[ "$SERVICE" == "backend" ]]; then
  ensure_redis_up
fi
if compose_service_up "$IMAGE_URI" && check_health; then
  echo "$SERVICE 배포 성공: $IMAGE_URI"
  if record_image "$IMAGE_VARIABLE" "$IMAGE_URI"; then
    echo "실행 이미지 기록: $IMAGE_RECORD_PATH $IMAGE_VARIABLE"
  else
    echo "실행 이미지 기록에 실패했지만 성공한 배포는 유지합니다: $IMAGE_RECORD_PATH" >&2
  fi
  if ! cleanup_service_images; then
    echo "Docker 이미지 자동 정리를 완료하지 못했지만 성공한 배포는 유지합니다." >&2
  fi
  exit 0
fi

echo "$SERVICE 배포 실패" >&2
collect_diagnostics

if [[ -z "$PREVIOUS_IMAGE" ]]; then
  echo "복구할 이전 이미지가 없습니다." >&2
  exit 1
fi

echo "이전 이미지로 자동 복구: $PREVIOUS_IMAGE" >&2
compose_service_up "$PREVIOUS_IMAGE"
# 실패한 digest는 기록하지 않는다. 기록이 이전 digest를 가리키도록 한 번 더 맞춘다.
record_image "$IMAGE_VARIABLE" "$PREVIOUS_IMAGE"   || echo "이전 이미지 기록을 맞추지 못했습니다: $IMAGE_RECORD_PATH" >&2

if check_health; then
  echo "이전 이미지 복구 성공" >&2
else
  echo "이전 이미지 복구 후에도 헬스체크 실패" >&2
fi

exit 1
