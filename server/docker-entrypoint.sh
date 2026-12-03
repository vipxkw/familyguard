#!/bin/sh
# 容器入口：修正挂载目录权限后以非 root 用户运行
set -e

DATA_DIR="${FG_DATA_DIR:-/app/data}"
mkdir -p "$DATA_DIR"
chown -R app:app "$DATA_DIR" 2>/dev/null || true

exec su-exec app /app/guard-server "$@"
