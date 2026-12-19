#!/usr/bin/env python3
"""Shared helpers for AG-048 prepare / reset / barrier / helper / self-review scripts.

Safety:
- Refuses DB names outside oxstore_ag048_* / oxstore_test_*.
- Never executes DROP DATABASE or full-table TRUNCATE.
- Redacts Authorization Bearer tokens, JWTs, and API keys when writing evidence.
"""
from __future__ import annotations

import json
import os
import re
import ssl
import uuid
from pathlib import Path
from typing import Any
from urllib import error, request

ROOT = Path(__file__).resolve().parents[1]
CATALOG = json.loads((ROOT / "fixtures" / "catalog.json").read_text(encoding="utf-8"))
ALLOWED_DB = tuple(CATALOG["safety"]["require_db_name_prefix"])
DEFAULT_API_VERSION = CATALOG.get("protocol_version", "2026-11-19")


def load_env() -> dict[str, str]:
    env = dict(os.environ)
    local = ROOT / "runs" / ".env.local"
    if local.exists():
        for line in local.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            k, v = line.split("=", 1)
            env.setdefault(k.strip(), v.strip())
    return env


def require_test_db(name: str) -> str:
    if not name or not any(name.startswith(p) for p in ALLOWED_DB):
        raise SystemExit(
            f"Refusing DB '{name}'. Must start with one of {ALLOWED_DB}. "
            "Never point AG-048 scripts at production."
        )
    return name


def base_url(env: dict[str, str]) -> str:
    return (env.get("AG048_BASE_URL") or "https://127.0.0.1:8443").rstrip("/")


def public_base_url(env: dict[str, str]) -> str:
    return (env.get("AG048_PUBLIC_BASE_URL") or base_url(env)).rstrip("/")


def tls_insecure(env: dict[str, str] | None = None) -> bool:
    e = env or load_env()
    v = (e.get("AG048_TLS_INSECURE") or "").strip().lower()
    return v in {"1", "true", "yes", "on"}


def ssl_context(env: dict[str, str] | None = None):
    if tls_insecure(env):
        ctx = ssl.create_default_context()
        ctx.check_hostname = False
        ctx.verify_mode = ssl.CERT_NONE
        return ctx
    return None


def urlopen(req: request.Request, timeout: float = 30.0, env: dict[str, str] | None = None):
    ctx = ssl_context(env)
    if ctx is not None:
        return request.urlopen(req, timeout=timeout, context=ctx)
    return request.urlopen(req, timeout=timeout)


def http_json(
    method: str,
    url: str,
    body: dict | list | None = None,
    headers: dict[str, str] | None = None,
    timeout: float = 30.0,
    env: dict[str, str] | None = None,
) -> tuple[int, dict[str, str], Any]:
    """Perform HTTP request and return (status_code, lowercased_headers, parsed_json_or_raw)."""
    data = None
    hdrs = {"Accept": "application/json", **(headers or {})}
    if body is not None:
        data = json.dumps(body, ensure_ascii=False).encode("utf-8")
        hdrs["Content-Type"] = "application/json"
    req = request.Request(url, data=data, headers=hdrs, method=method.upper())
    try:
        with urlopen(req, timeout=timeout, env=env) as resp:
            raw = resp.read().decode("utf-8")
            resp_headers = {k.lower(): v for k, v in resp.headers.items()}
            return resp.status, resp_headers, (json.loads(raw) if raw else None)
    except error.HTTPError as e:
        raw = e.read().decode("utf-8", errors="replace")
        resp_headers = {k.lower(): v for k, v in e.headers.items()} if e.headers else {}
        try:
            parsed = json.loads(raw) if raw else None
        except json.JSONDecodeError:
            parsed = {"raw": raw}
        return e.code, resp_headers, parsed
    except error.URLError as e:
        return 0, {}, {"error": str(e.reason)}


def new_idem_key() -> str:
    return str(uuid.uuid4())


def agent_headers(
    env: dict[str, str],
    *,
    merchant: str = "MERCHANT_A",
    api_version: str | None = DEFAULT_API_VERSION,
    idem: str | None = None,
    override_bearer: str | None = None,
) -> dict[str, str]:
    """Build ACP protocol headers without ever embedding secrets in code."""
    h: dict[str, str] = {}
    if override_bearer is not None:
        if override_bearer != "":
            h["Authorization"] = f"Bearer {override_bearer}"
    else:
        spec = CATALOG["merchants"][merchant]
        key = env.get(spec["api_key_env"], "").strip()
        if not key:
            raise RuntimeError(f"Missing env var {spec['api_key_env']} for {merchant}")
        h["Authorization"] = f"Bearer {key}"
    if api_version is not None:
        h["API-Version"] = api_version
    if idem is not None:
        h["Idempotency-Key"] = idem
    return h


def web_auth_headers(token: str, idem: str | None = None) -> dict[str, str]:
    h = {"Authorization": f"Bearer {token}"}
    if idem:
        h["Idempotency-Key"] = idem
    return h


def redact_headers(headers: dict[str, str]) -> dict[str, str]:
    out: dict[str, str] = {}
    for k, v in headers.items():
        if k.lower() == "authorization":
            out[k] = "Bearer ***REDACTED***"
        else:
            out[k] = v
    return out


def connect_mysql(env: dict[str, str]):
    try:
        import pymysql  # type: ignore
    except ImportError as e:
        raise SystemExit("pymysql required for DB scripts: pip install pymysql") from e
    db = require_test_db(env.get("AG048_DB_NAME", ""))
    return pymysql.connect(
        host=env.get("AG048_DB_HOST", "127.0.0.1"),
        port=int(env.get("AG048_DB_PORT", "3306")),
        user=env.get("AG048_DB_USER", "oxstore_test"),
        password=env.get("AG048_DB_PASSWORD", ""),
        database=db,
        charset="utf8mb4",
        autocommit=True,
        cursorclass=pymysql.cursors.DictCursor,
    )


def login_customer(env: dict[str, str], account_key: str) -> str:
    acc = CATALOG["accounts"][account_key]
    code, _, body = http_json(
        "POST",
        f"{base_url(env)}/api/auth/login",
        {"username": acc["username"], "password": acc["password"]},
        env=env,
    )
    if code != 200:
        http_json("POST", f"{base_url(env)}/api/auth/register", acc["register"]["body"], env=env)
        code, _, body = http_json(
            "POST",
            f"{base_url(env)}/api/auth/login",
            {"username": acc["username"], "password": acc["password"]},
            env=env,
        )
    if code != 200 or not isinstance(body, dict):
        raise RuntimeError(f"customer login failed {account_key}: {code} {body}")
    token = (body.get("data") or {}).get("token") or (body.get("data") or {}).get("accessToken")
    if not token:
        raise RuntimeError(f"no token in customer login response: {body}")
    return token


def login_seller(env: dict[str, str]) -> str:
    pwd = env.get("AG048_SELLER_PASSWORD", "")
    if not pwd:
        raise RuntimeError("AG048_SELLER_PASSWORD not set")
    code, _, body = http_json(
        "POST",
        f"{base_url(env)}/api/admin/auth/login",
        {"username": "admin", "password": pwd},
        env=env,
    )
    if code != 200 or not isinstance(body, dict):
        raise RuntimeError(f"seller login failed: {code} {body}")
    token = (body.get("data") or {}).get("token") or (body.get("data") or {}).get("accessToken")
    if not token:
        raise RuntimeError(f"no seller token in response: {body}")
    return token


PRODUCT_NAME_RE = re.compile(r"^AG048-")


def assert_namespace_product_name(name: str) -> None:
    if not PRODUCT_NAME_RE.match(name):
        raise SystemExit(f"Refusing non-namespace product name: {name}")
