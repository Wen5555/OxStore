#!/usr/bin/env python3
"""AG-020: read-only probe of the public Agent+ entrance (for R5 deployment checks and R2 outside-in checks).

Everything here is a GET: nothing is created, no stock is touched. It answers "is the deployed shop what the
platform will see?":

  * /.well-known/acp.json, /api/agent/feed, /carts and /checkout_sessions reach the backend, not the SPA fallback;
  * the merchant key is enforced (missing/wrong key -> 401, missing API-Version -> 400);
  * the discovery document's URLs sit under PLATFORM_BASE_URL and it is https;
  * the first product image is publicly readable;
  * once the discovery document opens carts (stage 2), the cart routes answer "no such cart" for an id that cannot
    exist -- which needs the V13 tables, so a missed database upgrade shows up here as a failure.

--expect-stage makes the probe fail when the deployed release stage is not the intended one.

The key is read from the AGENT_MERCHANT_API_KEY environment variable only (never from argv, never printed).
Usage:   AGENT_MERCHANT_API_KEY=... python scripts/check_agent_public.py --base-url https://shop.example.com
Exit code 0 = every check passed, 1 = at least one failed, 2 = bad usage.
"""
import argparse
import json
import os
import ssl
import sys
import urllib.error
import urllib.request

API_VERSION = "2026-11-19"


class Probe:
    def __init__(self, base_url, key, insecure=False, timeout=15, expect_stage=None):
        self.expect_stage = expect_stage
        self.base = base_url.rstrip("/")
        self.key = key
        self.timeout = timeout
        self.ctx = ssl.create_default_context()
        if insecure:
            self.ctx.check_hostname = False
            self.ctx.verify_mode = ssl.CERT_NONE
        self.failures = 0

    def get(self, url, headers=None):
        request = urllib.request.Request(url, headers=headers or {}, method="GET")
        try:
            with urllib.request.urlopen(request, timeout=self.timeout, context=self.ctx) as r:
                return r.status, r.headers.get("Content-Type", ""), r.read()
        except urllib.error.HTTPError as e:
            return e.code, e.headers.get("Content-Type", ""), e.read()

    def auth(self, key=None, version=API_VERSION):
        headers = {"Authorization": "Bearer " + (self.key if key is None else key)}
        if version:
            headers["API-Version"] = version
        return headers

    def check(self, name, ok, detail=""):
        print(("PASS " if ok else "FAIL ") + name + (f"  [{detail}]" if detail and not ok else ""))
        if not ok:
            self.failures += 1
        return ok

    @staticmethod
    def is_json(content_type, body):
        if "json" not in content_type.lower():
            return None
        try:
            return json.loads(body.decode("utf-8"))
        except ValueError:
            return None

    def run(self):
        b = self.base
        self.check("入口为 https", b.startswith("https://"), b.split(":")[0])

        # 1) Routing: the backend answers, not the SPA's index.html.
        status, ctype, body = self.get(b + "/.well-known/acp.json")
        err = self.is_json(ctype, body)
        self.check("发现文档无密钥 -> 401 JSON（已分流到后端）", status == 401 and err is not None, f"{status} {ctype}")
        for path in ("/carts", "/checkout_sessions"):
            status, ctype, body = self.get(b + path)
            self.check(f"{path} 已分流到后端（JSON，不是前端页面）",
                       "text/html" not in ctype.lower() and self.is_json(ctype, body) is not None, f"{status} {ctype}")

        # 2) Discovery document.
        status, ctype, body = self.get(b + "/.well-known/acp.json", self.auth())
        doc = self.is_json(ctype, body)
        if not self.check("发现文档（带密钥）-> 200 JSON", status == 200 and isinstance(doc, dict), f"{status} {ctype}"):
            return
        self.check("协议名 acp 且支持 " + API_VERSION,
                   doc.get("protocol", {}).get("name") == "acp"
                   and API_VERSION in doc.get("protocol", {}).get("supported_versions", []))
        endpoints = doc.get("endpoints", {})
        self.check("product_feed 为本入口下的 /api/agent/feed", endpoints.get("product_feed") == b + "/api/agent/feed",
                   str(endpoints.get("product_feed")))
        stray = [k for k, v in endpoints.items() if v and not v.startswith(b + "/")]
        self.check("所有已开放端点都在 PLATFORM_BASE_URL 之下", not stray, ",".join(stray))
        if self.expect_stage is not None:
            self.check_stage(endpoints)
        if endpoints.get("carts"):
            self.check_carts(endpoints["carts"])

        # 3) Feed and credential rules.
        feed_url = endpoints.get("product_feed") or (b + "/api/agent/feed")
        status, _, _ = self.get(feed_url + "?page=1&size=1", self.auth(key="not-the-key"))
        self.check("错误密钥 -> 401", status == 401, str(status))
        status, _, _ = self.get(feed_url + "?page=1&size=1", self.auth(version=None))
        self.check("缺 API-Version -> 400", status == 400, str(status))
        status, ctype, body = self.get(feed_url + "?page=1&size=5", self.auth())
        feed = self.is_json(ctype, body)
        ok = status == 200 and isinstance(feed, dict) and isinstance(feed.get("products"), list)
        self.check("Feed（带密钥）-> 200 且含 products/total/page/size",
                   ok and all(k in feed for k in ("total", "page", "size")), f"{status} {ctype}")
        if not ok:
            return

        # 4) Image reachability (first product that has one).
        urls = [u for p in feed["products"] for u in p.get("images", [])]
        if not urls:
            print("SKIP 商品图片可读（Feed 前 5 个商品都没有图片）")
        else:
            url = urls[0]
            self.check("图片地址为 https 且在入口之下", url.startswith(b + "/"), url[:80])
            status, ctype, _ = self.get(url)
            self.check("图片可公开读取（无需登录）", status == 200 and ctype.lower().startswith("image/"), f"{status} {ctype}")


    def check_stage(self, endpoints):
        for number, name in ((2, "carts"), (3, "checkout_sessions"), (4, "merchant_agent")):
            opened, wanted = bool(endpoints.get(name)), self.expect_stage >= number
            self.check(f"阶段 {self.expect_stage}：{name} " + ("已开放" if wanted else "未开放"), opened == wanted,
                       str(endpoints.get(name)))

    def check_carts(self, carts_url):
        # No such cart can exist: real ids are "cart_" + 32 hex digits. Nothing is created or changed.
        missing = "cart_public_probe_missing"
        status, ctype, body = self.get(carts_url + "/" + missing)
        self.check("购物车接口无密钥 -> 401", status == 401, str(status))
        status, ctype, body = self.get(carts_url + "/" + missing, self.auth())
        error = self.is_json(ctype, body)
        self.check("不存在的购物车 -> 404 CART_NOT_FOUND（购物车表可读）",
                   status == 404 and isinstance(error, dict) and error.get("code") == "CART_NOT_FOUND", f"{status} {ctype}")
        status, ctype, body = self.get(self.base + "/api/cart-previews/" + missing)
        self.check("公开预览：不存在的购物车 -> 404 JSON", status == 404 and self.is_json(ctype, body) is not None,
                   f"{status} {ctype}")


def main(argv=None):
    parser = argparse.ArgumentParser(description=__doc__.split("\n\n")[0])
    parser.add_argument("--base-url", default=os.environ.get("PLATFORM_BASE_URL", ""), help="公网入口，默认取环境变量 PLATFORM_BASE_URL")
    parser.add_argument("--insecure", action="store_true", help="跳过证书校验（仅用于自签证书的内部演示，验收不得使用）")
    parser.add_argument("--expect-stage", type=int, choices=(1, 2, 3, 4), help="期望的已开放阶段；不一致则判失败")
    args = parser.parse_args(argv)
    key = os.environ.get("AGENT_MERCHANT_API_KEY", "")
    if not args.base_url or not key:
        print("需要 --base-url（或 PLATFORM_BASE_URL）和环境变量 AGENT_MERCHANT_API_KEY", file=sys.stderr)
        return 2
    probe = Probe(args.base_url, key, insecure=args.insecure, expect_stage=args.expect_stage)
    probe.run()
    print("全部通过" if probe.failures == 0 else f"{probe.failures} 项失败")
    return 0 if probe.failures == 0 else 1


if __name__ == "__main__":
    sys.exit(main())
