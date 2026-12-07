#!/usr/bin/env sh
# C-039：生成 compose.https.yml 使用的自签证书到 ./certs（仅课程演示/验收；生产请换正式证书）。
# 已存在则不覆盖；需要重新生成时加 --force。私钥不入库（certs/ 已在 .gitignore）。
set -eu
cd "$(dirname "$0")"
if [ -f certs/server.key ] && [ "${1:-}" != "--force" ]; then
  echo "certs/server.key 已存在，未覆盖（需要重新生成请加 --force）"; exit 0
fi
command -v openssl >/dev/null 2>&1 || { echo "未找到 openssl；Windows 可用 init-tls.ps1" >&2; exit 1; }
mkdir -p certs
# MSYS_NO_PATHCONV：避免 Git Bash 把 -subj 的 /CN=… 当成路径改写
MSYS_NO_PATHCONV=1 openssl req -x509 -newkey rsa:2048 -nodes -days 365 \
  -keyout certs/server.key -out certs/server.crt \
  -subj "/CN=localhost" -addext "subjectAltName=DNS:localhost,IP:127.0.0.1" >/dev/null 2>&1
chmod 600 certs/server.key 2>/dev/null || true
echo "已生成 certs/server.crt 与 certs/server.key（有效期 365 天，CN=localhost，SAN=localhost,127.0.0.1）"
