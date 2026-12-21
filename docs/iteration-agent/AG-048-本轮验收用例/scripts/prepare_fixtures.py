#!/usr/bin/env python3
"""Prepare AG-048 fixtures against a live backend bound to an isolated test DB.

Creates/reuses AG048-* FIXED_PRICE products via POST /api/admin/products, aligns V10
catalog columns (sku, spu_code, attributes_json, requires_customization), and verifies
pre-registered vs unregistered phone accounts. Writes runs/fixture-ids.json.
"""
from __future__ import annotations

import argparse
import json
import mimetypes
import sys
import uuid
from pathlib import Path
from urllib import error, request

sys.path.insert(0, str(Path(__file__).resolve().parent))
from ag048_common import (  # noqa: E402
    CATALOG,
    ROOT,
    base_url,
    connect_mysql,
    http_json,
    load_env,
    login_customer,
    login_seller,
    public_base_url,
    require_test_db,
    urlopen as ag_urlopen,
    web_auth_headers,
)

SEED_PNG = ROOT / "fixtures" / "seed.png"


def multipart_post(
    url: str,
    fields: dict[str, str],
    files: list[tuple[str, Path]],
    headers: dict[str, str],
    env: dict[str, str],
) -> tuple[int, dict | None]:
    boundary = f"----AG048{uuid.uuid4().hex}"
    body = bytearray()
    for name, value in fields.items():
        body.extend(f"--{boundary}\r\n".encode())
        body.extend(f'Content-Disposition: form-data; name="{name}"\r\n\r\n'.encode())
        body.extend(f"{value}\r\n".encode())
    for field_name, path in files:
        data = path.read_bytes()
        ctype = mimetypes.guess_type(str(path))[0] or "application/octet-stream"
        body.extend(f"--{boundary}\r\n".encode())
        body.extend(
            f'Content-Disposition: form-data; name="{field_name}"; filename="{path.name}"\r\n'.encode()
        )
        body.extend(f"Content-Type: {ctype}\r\n\r\n".encode())
        body.extend(data)
        body.extend(b"\r\n")
    body.extend(f"--{boundary}--\r\n".encode())
    hdrs = {**headers, "Content-Type": f"multipart/form-data; boundary={boundary}"}
    req = request.Request(url, data=bytes(body), headers=hdrs, method="POST")
    try:
        with ag_urlopen(req, timeout=60, env=env) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, json.loads(raw) if raw else None
    except error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        try:
            parsed = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            parsed = {"raw": raw}
        return e.code, parsed


def pick_category2(env: dict[str, str]) -> str:
    conn = connect_mysql(env)
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT c.id FROM category c "
                "JOIN category p ON c.parent_id = p.id "
                "WHERE p.parent_id IS NULL ORDER BY c.id LIMIT 1"
            )
            row = cur.fetchone()
            if not row:
                raise RuntimeError("No level-2 category in DB — ensure backend DataInitializer ran")
            return str(row["id"])
    finally:
        conn.close()


def verify_schema_v10_v11(env: dict[str, str]) -> dict:
    conn = connect_mysql(env)
    try:
        with conn.cursor() as cur:
            cur.execute("SELECT DATABASE() AS db")
            db = cur.fetchone()["db"]
            cur.execute(
                "SELECT column_name AS column_name FROM information_schema.columns "
                "WHERE table_schema = DATABASE() AND table_name = 'product' "
                "AND column_name IN ('sku','spu_code','attributes_json','requires_customization','updated_at')"
            )
            v10_cols = sorted(r["column_name"] for r in cur.fetchall())
            cur.execute(
                "SELECT table_name AS table_name FROM information_schema.tables "
                "WHERE table_schema = DATABASE() "
                "AND table_name IN ('agent_idempotency_record','agent_checkout_session')"
            )
            v11_tables = sorted(r["table_name"] for r in cur.fetchall())
            cur.execute("SELECT COUNT(*) AS c FROM seller WHERE username='admin'")
            sellers = cur.fetchone()["c"]
        return {
            "database": db,
            "admin_sellers": sellers,
            "v10_product_columns": v10_cols,
            "v11_tables": v11_tables,
        }
    finally:
        conn.close()


def list_ag048_products_db(env: dict[str, str]) -> dict[str, dict]:
    conn = connect_mysql(env)
    try:
        with conn.cursor() as cur:
            cur.execute(
                "SELECT id, name, sku, spu_code, stock, status, offline_reason, price, requires_customization "
                "FROM product WHERE name LIKE 'AG048-%'"
            )
            out: dict[str, dict] = {}
            for row in cur.fetchall():
                out[row["name"]] = {
                    "productId": str(row["id"]),
                    "name": row["name"],
                    "sku": row["sku"],
                    "spu_code": row["spu_code"],
                    "stock": str(row["stock"]),
                    "status": row["status"],
                    "offline_reason": row["offline_reason"],
                    "price": str(row["price"]) if row["price"] is not None else None,
                    "requires_customization": bool(row["requires_customization"]),
                }
            return out
    finally:
        conn.close()


def align_v10_catalog_fields(env: dict[str, str], pid: str, spec: dict) -> None:
    """Align V10 SKU/SPU/attributes_json/requires_customization on AG048-* namespace rows."""
    conn = connect_mysql(env)
    try:
        with conn.cursor() as cur:
            cur.execute(
                "UPDATE product SET sku=%s, spu_code=%s, attributes_json=%s, requires_customization=%s "
                "WHERE id=%s AND name LIKE 'AG048-%%'",
                (
                    spec["sku"],
                    spec["spu_code"],
                    json.dumps(spec.get("attributes_json") or {}, ensure_ascii=False),
                    1 if spec.get("requires_customization") else 0,
                    pid,
                ),
            )
    finally:
        conn.close()


def align_product_state(env: dict[str, str], seller_token: str, pid: str, spec: dict) -> None:
    target_stock = spec["stock"]
    patch_stock = "1" if target_stock == "0" else target_stock
    code, _, body = http_json(
        "PATCH",
        f"{base_url(env)}/api/admin/products/{pid}",
        {"stock": patch_stock},
        web_auth_headers(seller_token),
        env=env,
    )
    if code != 200:
        raise RuntimeError(f"PATCH stock {spec['name']} failed HTTP {code}: {body}")

    if spec["status"] == "ONLINE":
        http_json(
            "POST",
            f"{base_url(env)}/api/admin/products/{pid}/online",
            headers=web_auth_headers(seller_token),
            env=env,
        )
    elif spec.get("offline_reason") == "MANUAL":
        http_json(
            "POST",
            f"{base_url(env)}/api/admin/products/{pid}/offline",
            headers=web_auth_headers(seller_token),
            env=env,
        )
        http_json(
            "PATCH",
            f"{base_url(env)}/api/admin/products/{pid}",
            {"stock": target_stock},
            web_auth_headers(seller_token),
            env=env,
        )
    elif target_stock == "0":
        http_json(
            "PATCH",
            f"{base_url(env)}/api/admin/products/{pid}",
            {"stock": "0"},
            web_auth_headers(seller_token),
            env=env,
        )
    align_v10_catalog_fields(env, pid, spec)


def create_product(env: dict[str, str], seller_token: str, category2_id: str, spec: dict) -> str:
    fields = {
        "name": spec["name"],
        "price": spec["price"],
        "category2Id": category2_id,
        "stock": spec["stock"] if spec["stock"] != "0" else "1",
        "sellingMode": "FIXED_PRICE",
        "descriptionHtml": spec.get("description_html") or "",
    }
    files = [("images", SEED_PNG)] if spec.get("has_image", True) else []
    if files and not SEED_PNG.exists():
        raise RuntimeError(f"missing {SEED_PNG}")
    code, body = multipart_post(
        f"{base_url(env)}/api/admin/products",
        fields,
        files,
        web_auth_headers(seller_token),
        env,
    )
    if code not in (200, 201) or not isinstance(body, dict) or not body.get("data"):
        raise RuntimeError(f"publish {spec['name']} failed HTTP {code}: {body}")
    data = body["data"]
    pid = str(data.get("productId") or data.get("id") or "")
    if not pid:
        raise RuntimeError(f"publish {spec['name']}: no productId in {body}")
    align_product_state(env, seller_token, pid, spec)
    return pid


def _write(obj: dict) -> None:
    path = ROOT / "runs" / "fixture-ids.json"
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(json.dumps(obj, ensure_ascii=False, indent=2), encoding="utf-8")
    print("wrote", path)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--dry-check", action="store_true")
    args = ap.parse_args()
    env = load_env()
    db = env.get("AG048_DB_NAME", "")
    try:
        require_test_db(db)
    except SystemExit as e:
        print("BLOCKED:", e)
        return 2

    print(f"DB OK: {db}")
    print(f"BASE: {base_url(env)}")
    print(f"PUBLIC_BASE: {public_base_url(env)}")
    print(f"SUT_SHA: {env.get('AG048_SUT_SHA') or '(unset)'}")
    if args.dry_check:
        return 0

    if not env.get("AG048_SELLER_PASSWORD"):
        print("BLOCKED: AG048_SELLER_PASSWORD unset")
        _write({"ready": False, "blocked": "missing AG048_SELLER_PASSWORD", "db": db})
        return 3

    try:
        binding = verify_schema_v10_v11(env)
        if len(binding["v10_product_columns"]) < 5:
            raise RuntimeError(f"V10 migration incomplete: {binding['v10_product_columns']}")
        if len(binding["v11_tables"]) < 2:
            raise RuntimeError(f"V11 migration incomplete: {binding['v11_tables']}")
        if binding["admin_sellers"] < 1:
            raise RuntimeError("admin seller missing — start backend against this DB first")

        seller = login_seller(env)
        tokens = {
            "BUYER_EXISTING": login_customer(env, "BUYER_EXISTING"),
            "BUYER_OTHER": login_customer(env, "BUYER_OTHER"),
        }
        category2_id = pick_category2(env)
        existing = list_ag048_products_db(env)
        products: dict = {}

        for code_key, spec in CATALOG["products"].items():
            if spec["selling_mode"] != "FIXED_PRICE":
                products[code_key] = {
                    "status": "SKIP_AUCTION_AUTO_CREATE",
                    "note": "Auction fixture prepared separately in REG-A-01 or via AG-021 seed script",
                    "spec": spec,
                }
                continue
            name = spec["name"]
            if name in existing:
                pid = existing[name]["productId"]
                align_product_state(env, seller, pid, spec)
                products[code_key] = {"productId": pid, "sku": spec["sku"], "name": name, "source": "reused"}
            else:
                pid = create_product(env, seller, category2_id, spec)
                products[code_key] = {"productId": pid, "sku": spec["sku"], "name": name, "source": "created"}

        out = {
            "ready": True,
            "db": db,
            "db_binding": binding,
            "base_url": base_url(env),
            "public_base_url": public_base_url(env),
            "release_stage": env.get("AGENT_RELEASE_STAGE", "1"),
            "sut_sha": env.get("AG048_SUT_SHA") or "",
            "category2Id": category2_id,
            "accounts_ready": list(tokens.keys()),
            "products": products,
        }
        _write(out)
        print("PASS prepare ready=true")
        return 0
    except Exception as e:
        print("BLOCKED:", e)
        _write({"ready": False, "blocked": str(e), "db": db})
        return 4


if __name__ == "__main__":
    raise SystemExit(main())
