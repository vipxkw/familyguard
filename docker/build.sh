#!/usr/bin/env bash
# 多架构构建脚本：在服务器上直接构建 amd64 + arm64 并推送，或在本地构建单一架构。
# 用法：
#   ./docker/build.sh                 # 默认构建 linux/amd64,linux/arm64 并 push 到 IMAGE
#   IMAGE=registry.example.com/familyguard TAG=1.0.0 ./docker/build.sh
#   PUSH=0 ./docker/build.sh          # 只构建本机架构并 load 到本地 docker
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
IMAGE="${IMAGE:-familyguard}"
TAG="${TAG:-latest}"
PLATFORMS="${PLATFORMS:-linux/amd64,linux/arm64}"
GOPROXY="${GOPROXY:-https://goproxy.cn,direct}"
PUSH="${PUSH:-1}"

cd "$ROOT"

if [[ "$PUSH" == "1" ]]; then
  docker buildx build \
    --platform "$PLATFORMS" \
    --build-arg "GOPROXY=$GOPROXY" \
    -t "$IMAGE:$TAG" \
    --push \
    ./server
  echo "已推送 $IMAGE:$TAG ($PLATFORMS)"
else
  # 本地单一架构：默认用本机架构，方便 docker compose 直接使用
  docker buildx build \
    --build-arg "GOPROXY=$GOPROXY" \
    -t "$IMAGE:$TAG" \
    --load \
    ./server
  echo "已构建本地镜像 $IMAGE:$TAG"
fi
