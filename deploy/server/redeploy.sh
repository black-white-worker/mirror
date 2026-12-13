#!/usr/bin/env bash
# =====================================================================
# 标镜服务器端重建脚本（产物模式）
#
# 前提：本机已执行 deploy.cmd 上传：
#   backend/app.jar         本机 mvn package 的产物
#   frontend/dist           本机 npm run build 的产物
#
# 这里只做：
#   1) 检查 .env、jar、dist 和可用内存
#   2) docker compose build backend frontend —— 只 COPY 产物；
#      首次要装 libgomp/libgl/curl 约 1~2 分钟，之后通常 10~30 秒
#   3) 先起 redis/backend，等 /api/meta 健康，再起 frontend
#
# 用法：
#   bash deploy/server/redeploy.sh           # 构建 + 启动 + 等健康
#   bash deploy/server/redeploy.sh build     # 只构建，不重启
#   MIN_FREE_MB=0 bash deploy/server/redeploy.sh  # 明知内存够，跳过闸门
#
# 退出码：0 成功 / 1 部署失败 / 3 资源闸门拒绝
# =====================================================================
set -euo pipefail

cd "$(dirname "${BASH_SOURCE[0]}")/../.."

ENV_FILE="${ENV_FILE:-.env}"
MODE="${1:-up}"
MIN_FREE_MB="${MIN_FREE_MB:-150}"
COMPOSE=(docker compose -f docker-compose.server.yml --env-file "$ENV_FILE")

die() { echo "[x] $*" >&2; exit 1; }

[ -f "$ENV_FILE" ] || die "$ENV_FILE 不存在；先在服务器上创建并填 DB/AUTH/OCR 配置"
[ -f backend/app.jar ] || die "backend/app.jar 不存在，请在本机运行 deploy.cmd"
[ -d frontend/dist ] || die "frontend/dist 不存在，请在本机运行 deploy.cmd"
[ -f backend/Dockerfile.artifact ] || die "backend/Dockerfile.artifact 不存在"
[ -f frontend/Dockerfile.dist ] || die "frontend/Dockerfile.dist 不存在"
[ -f frontend/nginx.conf ] || die "frontend/nginx.conf 不存在"

# 共享 MySQL 只监听宿主机 127.0.0.1；容器必须走 infra-shared 网络里的 infra-mysql。
if grep -qE '^[[:space:]]*DB_URL=.*(localhost|127\.0\.0\.1|host\.docker\.internal)' "$ENV_FILE"; then
  echo "[!] DB_URL 不能用 localhost/127.0.0.1/host.docker.internal；请改成 infra-mysql:3306" >&2
fi
if grep -qE '^[[:space:]]*AUTH_DEFAULT_PASSWORD=admin123[[:space:]]*$' "$ENV_FILE"; then
  echo "[!] AUTH_DEFAULT_PASSWORD 还是 admin123，公网演示前必须改掉" >&2
fi

if ! docker compose version >/dev/null 2>&1; then
  die "服务器没有 docker compose v2，请先安装"
fi

# 只删悬空镜像，不碰正在使用的镜像。
prune_images() {
  docker image prune -f >/dev/null 2>&1 || true
}

# 保留上一版镜像，健康检查失败时可以手动回滚。
tag_previous() {
  local image="$1"
  if docker image inspect "${image}:latest" >/dev/null 2>&1; then
    docker tag "${image}:latest" "${image}:previous"
  fi
}

rollback_hint() {
  echo "    回滚上一版（如果 biaojing-*:previous 存在）：" >&2
  echo "      docker tag biaojing-backend:previous biaojing-backend:latest" >&2
  echo "      docker compose -f docker-compose.server.yml --env-file $ENV_FILE up -d --no-deps backend" >&2
}

if [ "$MODE" != "build" ] && [ "$MIN_FREE_MB" -gt 0 ]; then
  AVAIL_MB=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo 2>/dev/null || echo "")
  if [ -n "$AVAIL_MB" ]; then
    echo "==> 资源闸门：可用内存 ${AVAIL_MB}M（要求 >= ${MIN_FREE_MB}M）"
    if [ "$AVAIL_MB" -lt "$MIN_FREE_MB" ]; then
      echo "[x] 内存不足，重建 bj-backend 可能把邻居容器挤进 OOM。" >&2
      echo "    先停掉不用的应用容器，或确认无风险后执行：" >&2
      echo "    MIN_FREE_MB=0 bash $0" >&2
      exit 3
    fi
  fi
fi

echo "==> 校验 compose 配置"
"${COMPOSE[@]}" config --quiet

echo "==> 保留上一版镜像标签（biaojing-*:previous）"
tag_previous biaojing-backend
tag_previous biaojing-frontend

echo "==> 构建 bj-backend / bj-frontend（只 COPY 产物）"
BUILD_START=$(date +%s)
"${COMPOSE[@]}" build backend frontend
echo "==> 镜像构建完成，用时 $(( $(date +%s) - BUILD_START ))s"

if [ "$MODE" = "build" ]; then
  echo "==> 只构建模式，未重启容器"
  exit 0
fi

echo "==> 启动 redis"
"${COMPOSE[@]}" up -d redis

echo "==> 重建 bj-backend"
"${COMPOSE[@]}" up -d --no-deps backend

echo "==> 等待 bj-backend healthy（最多 120s）"
HEALTH="unknown"
for _ in $(seq 1 40); do
  HEALTH=$(docker inspect -f '{{if .State.Health}}{{.State.Health.Status}}{{else}}none{{end}}' bj-backend 2>/dev/null || echo missing)
  case "$HEALTH" in
    healthy) echo "    bj-backend healthy"; break ;;
    unhealthy)
      echo "[x] bj-backend unhealthy，最近日志：" >&2
      docker logs --tail 80 bj-backend >&2 || true
      rollback_hint
      exit 1
      ;;
  esac
  sleep 3
done

if [ "$HEALTH" != "healthy" ]; then
  echo "[x] 等待 120 秒仍未 healthy（当前 $HEALTH），最近日志：" >&2
  docker logs --tail 80 bj-backend >&2 || true
  rollback_hint
  exit 1
fi

echo "==> 重建 bj-frontend"
"${COMPOSE[@]}" up -d --no-deps frontend

RUNNING=$(docker inspect -f '{{.State.Running}}' bj-frontend 2>/dev/null || echo false)
[ "$RUNNING" = "true" ] || {
  echo "[x] bj-frontend 未运行，最近日志：" >&2
  docker logs --tail 40 bj-frontend >&2 || true
  echo "    回滚上一版前端：" >&2
  echo "      docker tag biaojing-frontend:previous biaojing-frontend:latest" >&2
  echo "      docker compose -f docker-compose.server.yml --env-file $ENV_FILE up -d --no-deps frontend" >&2
  exit 1
}
echo "    bj-frontend running"

prune_images

echo
"${COMPOSE[@]}" ps
echo
echo "==> 完成：前端 http://<SERVER_IP>:8083/ ，后端仅监听 127.0.0.1:8084"
