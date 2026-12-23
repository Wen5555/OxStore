#!/usr/bin/env python3
"""AG-021：一键准备 Agent+ 演示与评测数据（商品变体、五类政策、缺址/带址订单）。可重复执行。

数据定义只有一份：docs/iteration-agent/AG-048-本轮验收用例/fixtures/catalog.json。
  --profile demo（默认）：去掉 AG048 前缀的演示名称，SKU 为 DEMO-SKU-*。
  --profile ag048      ：与 AG-048 用例完全一致的名称、SKU 和政策标题（评测 32 题用这一套）。

商品走卖家接口（与后台页面同一套校验），政策直接写库（维护接口属于 AG-037），订单走平台的 ACP 接口。
只用虚构号码和地址，不含任何真实密钥或个人数据。用法见 docs/iteration-agent/demo-data.md。

  OX_ADMIN_PASSWORD=... python scripts/seed_agent_demo.py --base-url http://127.0.0.1:8080 \
      --container <mysql 容器> --database <库名> --confirm <库名> [--orders]
"""
from __future__ import annotations

import argparse
import json
import mimetypes
import os
from pathlib import Path
import re
import ssl
import subprocess
import sys
import urllib.error
import urllib.request
import uuid

ROOT = Path(__file__).resolve().parents[1]
FIXTURES = ROOT / "docs/iteration-agent/AG-048-本轮验收用例/fixtures"
API_VERSION = "2026-11-19"
# 虚构的演示号码与地址；项目没有短信通道，不会向任何号码发消息。
ORDER_SCENARIOS = [
    ("NO_ADDRESS", "13800000021", None),
    ("WITH_ADDRESS", "13800000022", {"recipient": "演示收件人", "phone": "13800000022",
                                     "address": "浙江省杭州市西湖区演示路 1 号"}),
]


# 演示版不带测试用语；材质、容量、价格、库存等事实仍以 catalog.json 为准。
DEMO_TEXT = {
    "P-STD-10": ("316 不锈钢保温杯 500ml", None),
    "P-LOW-2": ("纯棉帆布袋", "<p>16 安纯棉帆布，38x34cm。</p>"),
    "P-ZERO": ("棉麻杯垫", "<p>棉麻材质杯垫。</p>"),
    "P-OFF-M": ("胡桃木托盘", "<p>胡桃木托盘。</p>"),
    "P-NOIMG": ("原木书签", None),
    "P-AUC": ("复古机械键盘（拍卖）", "<p>复古机械键盘，拍卖出售。</p>"),
}


class SeedError(RuntimeError):
    pass


def load_dataset(profile: str) -> tuple[list[dict], list[dict]]:
    catalog = json.loads((FIXTURES / "catalog.json").read_text(encoding="utf-8"))

    def rename(text: str) -> str:
        return text if profile == "ag048" else re.sub(r"AG048-?", "", text)

    products = []
    for code, spec in catalog["products"].items():
        item = dict(spec, code=code, name=rename(spec["name"]), description_html=rename(spec["description_html"]))
        if profile == "demo":
            item["sku"] = spec["sku"].replace("AG048-", "DEMO-")
            item["spu_code"] = spec["spu_code"].replace("AG048-", "DEMO-")
            name, description = DEMO_TEXT.get(code, (None, None))
            item["name"] = name or item["name"]
            item["description_html"] = description or item["description_html"]
        products.append(item)
    policies = [dict(p, title=rename(p["title"])) for p in catalog["merchant_knowledge_5_categories"]]
    return products, policies


class Api:
    def __init__(self, base: str, insecure: bool = False):
        self.base = base.rstrip("/")
        self.context = ssl._create_unverified_context() if insecure else None
        self.token = None

    def call(self, method, path, body=None, headers=None, data=None):
        headers = dict(headers or {})
        if body is not None:
            data = json.dumps(body).encode("utf-8")
            headers["Content-Type"] = "application/json"
        if self.token and "Authorization" not in headers:
            headers["Authorization"] = "Bearer " + self.token
        request = urllib.request.Request(self.base + path, data=data, method=method, headers=headers)
        try:
            with urllib.request.urlopen(request, timeout=60, context=self.context) as response:
                return response.status, json.loads(response.read() or b"null")
        except urllib.error.HTTPError as error:
            raw = error.read().decode("utf-8", errors="replace")
            try:
                return error.code, json.loads(raw)
            except json.JSONDecodeError:
                return error.code, {"raw": raw[:300]}

    def expect(self, method, path, body=None, ok=(200, 201), **kwargs):
        status, answer = self.call(method, path, body, **kwargs)
        if status not in ok:
            raise SeedError(f"{method} {path} -> {status} {json.dumps(answer, ensure_ascii=False)[:300]}")
        return answer

    def login(self, password: str):
        answer = self.expect("POST", "/api/admin/auth/login", {"username": "admin", "password": password})
        self.token = answer["data"]["token"]

    def all_products(self) -> list[dict]:
        found, page = [], 1
        while True:
            data = self.expect("GET", f"/api/admin/products?page={page}&size=50")["data"]
            found += data["items"]
            if not data["items"] or len(found) >= data["total"]:
                return found
            page += 1

    def publish(self, item: dict, category2: int, image: Path) -> str:
        fields = {"name": item["name"], "category2Id": str(category2), "sellingMode": item["selling_mode"],
                  "descriptionHtml": item["description_html"]}
        if item["selling_mode"] == "AUCTION":
            from datetime import datetime, timedelta, timezone
            ends = datetime.now(timezone(timedelta(hours=8))) + timedelta(days=30)
            fields.update(startPrice="10.00", minIncrement="1.00", endsAt=ends.strftime("%Y-%m-%dT%H:%M:%S"))
        else:
            fields.update(price=item["price"], stock=str(max(int(item["stock"]), 1)))
        boundary = "----ox" + uuid.uuid4().hex
        body = bytearray()
        for name, value in fields.items():
            body += f'--{boundary}\r\nContent-Disposition: form-data; name="{name}"\r\n\r\n{value}\r\n'.encode("utf-8")
        if item["has_image"]:
            kind = mimetypes.guess_type(image.name)[0] or "image/png"
            body += (f'--{boundary}\r\nContent-Disposition: form-data; name="images"; filename="{image.name}"\r\n'
                     f"Content-Type: {kind}\r\n\r\n").encode("utf-8") + image.read_bytes() + b"\r\n"
        body += f"--{boundary}--\r\n".encode()
        answer = self.expect("POST", "/api/admin/products", data=bytes(body),
                             headers={"Content-Type": f"multipart/form-data; boundary={boundary}"})
        return str(answer["data"]["productId"])


def seed_products(api: Api, products: list[dict]) -> dict[str, str]:
    """按 SKU（发布后补写失败时按名称）认出已有商品；库存、属性、定制标记和上下架状态恢复到基线。"""
    tree = api.expect("GET", "/api/categories/tree")["data"]
    category2 = next((child["id"] for top in tree for child in top.get("children") or []), None)
    if category2 is None:
        raise SeedError("没有二级类目；先启动一次后端让 DataInitializer 建类目")
    existing = api.all_products()
    by_sku = {p.get("sku"): p for p in existing}
    by_name = {p["name"]: p for p in existing}
    ids = {}
    for item in products:
        current = by_sku.get(item["sku"]) or by_name.get(item["name"])
        product_id = str(current["productId"]) if current else api.publish(item, int(category2), FIXTURES / "seed.png")
        patch = {"sku": item["sku"], "spuCode": item["spu_code"], "attributes": item["attributes_json"],
                 "requiresCustomization": item["requires_customization"]}
        if item["selling_mode"] == "FIXED_PRICE":
            patch["stock"] = str(item["stock"])
        api.expect("PATCH", f"/api/admin/products/{product_id}", patch)
        if item["selling_mode"] == "FIXED_PRICE":
            now = next(p for p in api.all_products() if str(p["productId"]) == product_id)
            if item["status"] == "ONLINE" and now["status"] != "ONLINE":
                api.expect("POST", f"/api/admin/products/{product_id}/online")
            elif item.get("offline_reason") == "MANUAL" and now["status"] == "ONLINE":
                api.expect("POST", f"/api/admin/products/{product_id}/offline")
        ids[item["code"]] = product_id
    return ids


def mysql(container: str, database: str, sql: str) -> str:
    command = ('MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot --default-character-set=utf8mb4 -N -B "$1"')
    result = subprocess.run(["docker", "exec", "-i", container, "sh", "-c", command, "sh", database],
                            input=sql.encode("utf-8"), capture_output=True, timeout=120)
    if result.returncode:
        raise SeedError("mysql: " + result.stderr.decode("utf-8", errors="replace").strip()[-400:])
    return result.stdout.decode("utf-8").strip()


def text(value: str) -> str:
    """十六进制字面量：不受引号、反斜杠和终端编码影响。"""
    return f"CONVERT(X'{value.encode('utf-8').hex()}' USING utf8mb4)"


def policy_sql(policies: list[dict], overwrite: bool) -> str:
    if overwrite:  # version 要在 content/published 之前赋值，才能和旧值比较
        on_duplicate = ("version = version + IF(content <> VALUES(content) OR published <> VALUES(published), 1, 0), "
                        "content = VALUES(content), published = VALUES(published)")
    else:          # 默认不覆盖卖家改过的内容
        on_duplicate = "id = id"
    statements = []
    for policy in policies:
        statements.append(
            "INSERT INTO agent_merchant_knowledge (category, title, content, published) VALUES ("
            f"{text(policy['category'])}, {text(policy['title'])}, {text(policy['facts'])}, "
            f"{1 if policy['published'] else 0}) ON DUPLICATE KEY UPDATE {on_duplicate};")
    return "\n".join(statements)


def open_order_exists(container: str, database: str, phone: str) -> bool:
    return mysql(container, database,
                 "SELECT COUNT(*) FROM shop_order o JOIN customer c ON c.id = o.customer_id "
                 f"WHERE c.phone_normalized = {text(phone)} AND o.status = 'PENDING_PAYMENT';") != "0"


def seed_orders(api: Api, args, product_id: str) -> dict[str, str]:
    """缺址与带址的待支付订单各一张。订单 24 小时不付会被系统取消，过后重跑即可补一张。"""
    key = os.environ.get(args.merchant_key_env)
    if not key:
        raise SeedError(f"--orders 需要环境变量 {args.merchant_key_env}（平台商户密钥，不会打印或写入文件）")

    def acp(path, body):
        return api.expect("POST", path, body, headers={
            "Authorization": "Bearer " + key, "API-Version": API_VERSION, "Idempotency-Key": str(uuid.uuid4())})

    result = {}
    for name, phone, address in ORDER_SCENARIOS:
        if open_order_exists(args.container, args.database, phone):
            result[name] = "kept"
            continue
        session = acp("/checkout_sessions", {"line_items": [{"id": product_id, "quantity": 1}]})["id"]
        body = {"buyer": {"phone": phone}}
        if address:
            body["shipping_address"] = address
        result[name] = acp(f"/checkout_sessions/{session}/complete", body)["order"]["id"]
    return result


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--container", required=True, help="MySQL 容器名")
    parser.add_argument("--database", required=True)
    parser.add_argument("--confirm", required=True, help="再写一遍库名，避免灌错库")
    parser.add_argument("--profile", choices=["demo", "ag048"], default="demo")
    parser.add_argument("--admin-password-env", default="OX_ADMIN_PASSWORD")
    parser.add_argument("--merchant-key-env", default="AGENT_MERCHANT_API_KEY")
    parser.add_argument("--policies-only", action="store_true",
                        help="只写五类政策知识库：不登录后台、不建演示商品和订单（给已有商品的演示站用）")
    parser.add_argument("--orders", action="store_true", help="另建缺址/带址订单（需要阶段 3 和商户密钥）")
    parser.add_argument("--overwrite-policies", action="store_true", help="把同名政策改回基线内容")
    parser.add_argument("--insecure", action="store_true", help="接受本地自签证书")
    parser.add_argument("--out", type=Path, help="写出商品 ID 清单（JSON）")
    args = parser.parse_args()
    try:
        if args.confirm != args.database:
            raise SeedError("--confirm 与 --database 不一致")
        if args.policies_only and args.orders:
            raise SeedError("--policies-only 不能和 --orders 一起用")
        password = os.environ.get(args.admin_password_env)
        if not password and not args.policies_only:
            raise SeedError(f"缺少环境变量 {args.admin_password_env}")
        if mysql(args.container, args.database, "SHOW TABLES LIKE 'agent_merchant_knowledge';") == "":
            raise SeedError("库里没有 agent_merchant_knowledge；先用 scripts/migrate_agent.py 升到 V15")
        products, policies = load_dataset(args.profile)
        api = Api(args.base_url, args.insecure)
        ids = {}
        if not args.policies_only:
            api.login(password)
            ids = seed_products(api, products)
        mysql(args.container, args.database, policy_sql(policies, args.overwrite_policies))
        manifest = {"profile": args.profile, "products": ids, "policies": len(policies)}
        if args.orders:
            manifest["orders"] = seed_orders(api, args, ids["P-STD-10"])
            stock = next(p["stock"] for p in products if p["code"] == "P-STD-10")   # 下单占掉的库存补回基线
            api.expect("PATCH", f"/api/admin/products/{ids['P-STD-10']}", {"stock": str(stock)})
        rendered = json.dumps(manifest, ensure_ascii=False, indent=2)
        if args.out:
            args.out.write_text(rendered + "\n", encoding="utf-8")
        print(rendered)
        return 0
    except (SeedError, urllib.error.URLError, subprocess.TimeoutExpired) as error:
        print(f"seed_agent_demo: {error}", file=sys.stderr)
        return 1


if __name__ == "__main__":
    sys.exit(main())
