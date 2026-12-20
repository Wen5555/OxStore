#!/bin/sh
# AG-020: start the two shipped Nginx configs in front of a stub "backend" and prove that the Agent+ paths reach the
# backend while ordinary page URLs still get the SPA fallback. Needs only Docker; used by CI (docker-check) and by hand:
#   sh scripts/check_nginx_routes.sh
set -eu
cd "$(dirname "$0")/.."
ROOT="$(pwd)"
NET="oxroutes$$"
WORK="$(mktemp -d)"
cleanup() {
  docker rm -f "${NET}-backend" "${NET}-http" "${NET}-https" >/dev/null 2>&1 || true
  docker network rm "$NET" >/dev/null 2>&1 || true
  rm -rf "$WORK"
}
trap cleanup EXIT

docker network create "$NET" >/dev/null
# The stub is named "backend" inside the network, like the compose service the configs proxy to.
docker run -d --name "${NET}-backend" --network "$NET" --network-alias backend python:3.12-alpine python -c "
import http.server, json
class H(http.server.BaseHTTPRequestHandler):
    def do_GET(self):
        body = json.dumps({'served_by': 'backend', 'path': self.path}).encode()
        self.send_response(401)
        self.send_header('Content-Type', 'application/json')
        self.send_header('Content-Length', str(len(body)))
        self.end_headers()
        self.wfile.write(body)
    log_message = lambda *a: None
http.server.HTTPServer(('0.0.0.0', 8080), H).serve_forever()
" >/dev/null

openssl req -x509 -newkey rsa:2048 -nodes -days 1 -subj "/CN=localhost" -keyout "$WORK/server.key" -out "$WORK/server.crt" >/dev/null 2>&1

docker run -d --name "${NET}-http" --network "$NET" -p 18080:80 \
  -v "$ROOT/frontend/nginx.conf:/etc/nginx/nginx.conf:ro" nginx:alpine >/dev/null
docker run -d --name "${NET}-https" --network "$NET" -p 18081:80 -p 18443:443 \
  -v "$ROOT/deploy/docker/nginx.https.conf:/etc/nginx/nginx.conf:ro" -v "$WORK:/etc/nginx/certs:ro" nginx:alpine >/dev/null

# wait until both answer
for url in http://127.0.0.1:18080/ https://127.0.0.1:18443/; do
  i=0
  until curl -ksf -o /dev/null "$url"; do
    i=$((i + 1))
    if [ "$i" -gt 30 ]; then echo "nginx did not start for $url"; docker logs "${NET}-http" 2>&1 | tail -5; docker logs "${NET}-https" 2>&1 | tail -5; exit 1; fi
    sleep 1
  done
done

fail=0
check() { # label base path expect(backend|spa)
  body="$(curl -ks "$2$3" || true)"
  case "$body" in *'"served_by": "backend"'*|*'"served_by":"backend"'*) got=backend ;; *) got=spa ;; esac
  if [ "$got" = "$4" ]; then echo "PASS $1 $3 -> $got"; else echo "FAIL $1 $3 -> $got (expected $4)"; fail=1; fi
}
for base in "http-entry|http://127.0.0.1:18080" "http-on-https-conf|http://127.0.0.1:18081" "https-entry|https://127.0.0.1:18443"; do
  label="${base%%|*}"; url="${base#*|}"
  for path in /.well-known/acp.json /api/agent/feed '/api/agent/feed?page=1' /carts /carts/abc /checkout_sessions /checkout_sessions/s1/complete /api/products; do
    check "$label" "$url" "$path" backend
  done
  for path in / /me/cart /products/1 /cartsfoo /checkout_sessionsx /.well-known/other; do
    check "$label" "$url" "$path" spa
  done
done
exit "$fail"
