"""Self-test for check_agent_public.py against a local stub (no real shop, no network).

Run: python scripts/test_check_agent_public.py
"""
import contextlib
import io
import json
import os
import sys
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import check_agent_public as probe_module  # noqa: E402

KEY = "stub-key-123"


def make_handler(spa_fallback, base):
    class Handler(BaseHTTPRequestHandler):
        def log_message(self, *args):
            pass

        def send(self, status, ctype, body):
            data = body if isinstance(body, bytes) else json.dumps(body).encode()
            self.send_response(status)
            self.send_header("Content-Type", ctype)
            self.send_header("Content-Length", str(len(data)))
            self.end_headers()
            self.wfile.write(data)

        def do_GET(self):
            path = self.path.split("?")[0]
            if path.startswith("/images/"):
                return self.send(200, "image/png", b"\x89PNG")
            routed = path in ("/.well-known/acp.json", "/api/agent/feed", "/carts", "/checkout_sessions")
            if routed and spa_fallback and path in ("/.well-known/acp.json", "/carts", "/checkout_sessions"):
                return self.send(200, "text/html", b"<html>spa</html>")  # what a missing Nginx location looks like
            if not routed:
                return self.send(404, "application/json", {"message": "nf"})
            if self.headers.get("Authorization") != "Bearer " + KEY:
                return self.send(401, "application/json", {"type": "invalid_request", "code": "UNAUTHORIZED"})
            if self.headers.get("API-Version") != "2026-11-19":
                return self.send(400, "application/json", {"type": "invalid_request", "code": "INVALID_PARAMS"})
            if path == "/.well-known/acp.json":
                return self.send(200, "application/json", {
                    "protocol": {"name": "acp", "supported_versions": ["2026-11-19"]},
                    "endpoints": {"product_feed": base() + "/api/agent/feed", "carts": "", "checkout_sessions": ""}})
            if path == "/api/agent/feed":
                return self.send(200, "application/json", {
                    "products": [{"id": "1", "images": [base() + "/images/a.png"]}], "total": 1, "page": 1, "size": 5})
            return self.send(401, "application/json", {"code": "UNAUTHORIZED"})
    return Handler


@contextlib.contextmanager
def stub(spa_fallback=False):
    holder = {}
    server = HTTPServer(("127.0.0.1", 0), make_handler(spa_fallback, lambda: holder["base"]))
    holder["base"] = f"http://127.0.0.1:{server.server_address[1]}"
    thread = threading.Thread(target=server.serve_forever, daemon=True)
    thread.start()
    try:
        yield holder["base"]
    finally:
        server.shutdown()
        server.server_close()


def run_probe(base, key=KEY):
    p = probe_module.Probe(base, key)
    out = io.StringIO()
    with contextlib.redirect_stdout(out):
        p.run()
    return p.failures, out.getvalue()


class ProbeTest(unittest.TestCase):
    def test_correct_deployment_only_fails_the_https_rule_because_the_stub_is_http(self):
        with stub() as base:
            failures, out = run_probe(base)
        self.assertEqual(1, failures, out)
        self.assertIn("FAIL 入口为 https", out)
        self.assertNotIn("FAIL 发现文档", out)

    def test_missing_nginx_locations_are_detected_as_spa_fallback(self):
        with stub(spa_fallback=True) as base:
            failures, out = run_probe(base)
        self.assertGreaterEqual(failures, 3, out)
        self.assertIn("FAIL 发现文档无密钥", out)
        self.assertIn("FAIL /carts 已分流到后端", out)
        self.assertIn("FAIL /checkout_sessions 已分流到后端", out)

    def test_key_is_never_printed(self):
        with stub() as base:
            _, out = run_probe(base)
        self.assertNotIn(KEY, out)

    def test_wrong_key_in_probe_is_reported(self):
        with stub() as base:
            failures, out = run_probe(base, key="wrong")
        self.assertIn("FAIL 发现文档（带密钥）", out)
        self.assertGreaterEqual(failures, 2)

    def test_usage_error_without_key_or_url(self):
        saved = dict(os.environ)
        os.environ.pop("AGENT_MERCHANT_API_KEY", None)
        os.environ.pop("PLATFORM_BASE_URL", None)
        try:
            with contextlib.redirect_stderr(io.StringIO()):
                self.assertEqual(2, probe_module.main([]))
        finally:
            os.environ.clear()
            os.environ.update(saved)


if __name__ == "__main__":
    unittest.main()
