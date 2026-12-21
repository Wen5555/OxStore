# AG-049 阶段 1 验收报告（网关安全、版本与幂等头校验、双链隔离、发现文档）

- **对应任务**：`AG-049`（归属阶段 1 / 门禁 `G1`）
- **被测代码基准 SHA**：`28eb2c5ae2dcc6ee7e7104a234b289091268a445`
- **执行人**：R2（`YanPeng240607`）
- **执行时间**：`2026-12-21 10:35 ~ 11:45 CST (UTC+8)`
- **被测实例**：
  - 后端：`http://127.0.0.1:8080`（`AGENT_RELEASE_STAGE=1`，`PLATFORM_BASE_URL=http://127.0.0.1:8080`，`TZ=Asia/Shanghai`）
  - 数据库：MySQL `8.0.46-0ubuntu0.24.04.6`（独立测试库 `oxstore_ag048_local`）
  - 前端：`http://127.0.0.1:5173`（Vite dev，`OXSTORE_API_PROXY_TARGET=http://127.0.0.1:8080`）

---

## 一、执行总览与基线验证

### 1.1 前置基线（全通过）
- **API ↔ MySQL 同一库证明**：`prepare_fixtures.py`（`ready=true`）与 `verify_api_db.py`（`ok=true`，见 [`json/verify-api-db.json`](./json/verify-api-db.json)）均通过，确认在线 Spring Boot API 与本机 `oxstore_ag048_local` 严格同库。
- **后端单测与构建**：`cd backend && ./mvnw test` **219/219 PASS**（0 failures, 0 errors, 0 skipped），`./mvnw -q -DskipTests package` 成功。
- **前端构建**：`cd frontend && npm ci && npm run build` 成功。
- **公共脚本单测**：`python3 -m unittest scripts/test_check_agent_public.py` **5/5 PASS**。
- **启动日志密钥零泄露核查**：检查后端启动日志 `AgentDeploymentCheck` 仅输出：
  `Agent+ deployment check passed: merchant key configured (value hidden), stage=1, publicBaseUrl=http://127.0.0.1:8080`；全文检索测试密钥值命中 **0 次**。
- **本地重启持久化实测**：手动重启后端 JVM 进程并重新探测 `GET /api/agent/feed` 与 `GET /uploads/...`，夹具商品数与图片二进制均保持不变（0 丢失）。

### 1.2 用例执行统计（共 16 条）
- **PASS（本地真实 API + DB）**：**7 条**
- **FAIL（网关本体）**：**0 条**（注：关联卖家页 `AG-038` `/admin/agent-config` 单独实测 **FAIL**，已登记 Blocker 缺陷 [`DEF-AG-001`](./defects.md)）
- **BLOCKED**：**9 条**（其中 2 条为公网 HTTPS / 平台连接 / Docker 外部环境依赖；7 条为阶段 2–3 真实写端点幂等重放/并发/24h/409 跨阶段用例）

---

## 二、逐用例验收结果明细

| 用例编号 | 验收场景 | 状态 | 断言数 | 证据文件 / 说明 |
|---|---|---|---:|---|
| `PB-AG01-AC1-POS` | 发现文档 `GET /.well-known/acp.json` 正常返回与四字段契约、无副作用 | **PASS（本地）** | 8/8 | [`json/PB-AG01-AC1-POS.json`](./json/PB-AG01-AC1-POS.json)。本地后端协议 `acp`、版本 `2026-01-30`、`capabilities`、`transports`、`endpoints.product_feed` 完整且 `orders/carts/idempotency` 零新增；公网域名与课程平台三方核对留待 `AG-060`，`/admin/agent-config` 问题见 `DEF-AG-001` |
| `PB-AG01-AC1-BND` | 分阶段发布策略（`AGENT_RELEASE_STAGE=1` 仅开放 `product_feed`） | **PASS** | 5/5 | [`json/PB-AG01-AC1-BND.json`](./json/PB-AG01-AC1-BND.json)。`endpoints.product_feed = "http://127.0.0.1:8080/api/agent/feed"`，`carts` / `checkout_sessions` / `checkout_session_detail` / `chat` 均为空字符串 `""` |
| `PB-AG01-AC2-AUTH` | 5 条 Agent 端点缺/错 Bearer 及仅传 `buyer` 均返 `401 UNAUTHORIZED` | **PASS** | 12/12 | [`json/PB-AG01-AC2-AUTH.json`](./json/PB-AG01-AC2-AUTH.json)。覆盖 `GET /.well-known/acp.json`、`GET /api/agent/feed`、`POST /carts`、`POST /checkout_sessions`、`POST /api/agent/chat`，错误体严格为 `type/code/message/param` 四字段且 `param="$.headers.Authorization"` |
| `PB-AG01-AC2-AUTH2` | 双 `SecurityFilterChain` 隔离（Agent Bearer vs Web JWT vs 公开接口） | **PASS** | 6/6 | [`json/PB-AG01-AC2-AUTH2.json`](./json/PB-AG01-AC2-AUTH2.json)。Agent Bearer 调 `/api/me/cart`、`/api/admin/products` 返 `401`；买家 JWT 与卖家 JWT 调 `/api/agent/feed`、`/carts` 返 `401 UNAUTHORIZED`；公开 `/api/categories/tree` 返 `200` |
| `PB-AG01-AC3-NEG` | 缺失/非法/空白 `API-Version` 头校验 | **PASS** | 7/7 | [`json/PB-AG01-AC3-NEG.json`](./json/PB-AG01-AC3-NEG.json)。7 组组合全返 `400`，`code="INVALID_PARAMS"`、`param="$.headers.API-Version"` |
| `PB-AG01-AC4-POS` | 公网可信 CA HTTPS、图片外网直达与课程平台 `merchant.html` 测试连接 | **BLOCKED** | — | 缺外部依赖 `E-01`（公网可信 CA HTTPS 域名与部署实例）及 `E-02`（课程平台 `merchant.html` 测试连接）。本地已先行验证 `GET /uploads/...` 匿名返回 `200 image/png` 且 DB 零副作用（见 `PB-AG04-AC3-POS.json`） |
| `PB-AG01-AC4-PERSIST` | 同 SHA 容器构建、`check_nginx_routes.sh`、Compose 持久卷重启与备份恢复演练 | **BLOCKED** | — | 当前 VM 无 Docker 守护进程（无法执行 `scripts/check_nginx_routes.sh` 与 Compose 卷重启/备份恢复演练）。本机已验证同 SHA `./mvnw test` 219/219、`npm run build` 及 JVM 重启后数据与上传图片持久化 |
| `PB-AG02-AC1-NEG` | `POST /carts`、`/checkout_sessions`、`/api/agent/chat` 缺失或非法 `Idempotency-Key` | **PASS** | 16/16 | [`json/PB-AG02-AC1-NEG.json`](./json/PB-AG02-AC1-NEG.json)。5 类非法输入（缺失、空串、纯空格、超长 256 字符、非法字符）× 3 个写端点 = 15 组全返 `400 INVALID_PARAMS` + `param="$.headers.Idempotency-Key"`，`agent_idempotency_records` 新增 0 行 |
| `PB-AG02-AC1-POS` | `GET` / `PUT` 不带 `Idempotency-Key` 不触发幂等拦截 | **PASS** | 5/5 | [`json/PB-AG02-AC1-POS.json`](./json/PB-AG02-AC1-POS.json)。`GET /.well-known/acp.json`、`GET /api/agent/feed`、`GET /carts/nonexistent`、`PUT /carts/nonexistent/items/1` 均无 `Idempotency-Key` 错误且不写回执表 |
| `PB-AG02-AC2-POS` | 同 Key 同载荷重放原样返回（不二次建单/扣库存） | **BLOCKED** | — | 跨阶段用例（按 `AG049.md` 归属阶段 2–3 / `AG-050`），依赖阶段 2/3 真实 `POST /carts`、`POST /checkout_sessions` 业务 Controller |
| `PB-AG02-AC2-BND` | 4xx/5xx 错误响应不固化误拦截 | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |
| `PB-AG02-AC2-CON` | 相同 Key 并发写防双扣 | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |
| `PB-AG02-AC3-BND` | 24 小时有效期边界复用与过期重新执行 | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |
| `PB-AG02-AC3-NEG` | 仅靠内存缓存未持久化回执表（重启丢失重放） | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |
| `PB-AG02-AC4-NEG` | 同 Key 不同请求体返 `409 IDEMPOTENCY_CONFLICT` | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |
| `PB-AG02-AC4-NEG2` | 同 Key 跨端点复用返 `409 IDEMPOTENCY_CONFLICT` | **BLOCKED** | — | 同上（阶段 2–3 真实业务端点未实现） |

---

## 三、关键实测脱敏样本

### 3.1 `GET /.well-known/acp.json`（携带 Bearer + `API-Version: 2026-01-30`）
```json
{
  "protocol": "acp",
  "version": "2026-01-30",
  "merchant_id": "oxstore",
  "merchant_name": "OxStore",
  "capabilities": {
    "product_feed": true,
    "cart": false,
    "checkout": false,
    "conversation": false,
    "auction_excluded": true
  },
  "transports": ["rest"],
  "endpoints": {
    "product_feed": "http://127.0.0.1:8080/api/agent/feed",
    "carts": "",
    "checkout_sessions": "",
    "checkout_session_detail": "",
    "chat": ""
  }
}
```

### 3.2 统一四字段错误体样本（无泄漏堆栈、无外层 `Result` 包装）
- 缺 Bearer（`GET /api/agent/feed`）→ `HTTP 401`：
  ```json
  {
    "type": "invalid_request_error",
    "code": "UNAUTHORIZED",
    "message": "Missing or invalid Authorization Bearer token",
    "param": "$.headers.Authorization"
  }
  ```
- 错 `API-Version`（`API-Version: 2025-01-01`）→ `HTTP 400`：
  ```json
  {
    "type": "invalid_request_error",
    "code": "INVALID_PARAMS",
    "message": "Unsupported or missing API-Version header; expected 2026-01-30",
    "param": "$.headers.API-Version"
  }
  ```
- 缺 `Idempotency-Key`（`POST /carts`）→ `HTTP 400`：
  ```json
  {
    "type": "invalid_request_error",
    "code": "INVALID_PARAMS",
    "message": "Missing or invalid Idempotency-Key header (1..255 non-whitespace printable ASCII characters)",
    "param": "$.headers.Idempotency-Key"
  }
  ```

---

## 四、关联缺陷说明（`AG-038` `/admin/agent-config`）

在执行 `PB-AG01-AC1-POS` 关联的卖家管理页 `/admin/agent-config` 联调时，稳定复现阻断级缺陷 **`DEF-AG-001`**（详见 [`defects.md`](./defects.md) 与 [`json/AG038-repro.json`](./json/AG038-repro.json)）：
1. 页面匿名 `fetch('/.well-known/acp.json')` 直连后端返 `HTTP 401 UNAUTHORIZED`，在 Vite dev `:5173` 因未代理 `/.well-known` 返 `HTTP 404`。
2. 「Feed JSON 预览」停留在静态占位提示，未接入后端已有接口 `/api/products/agent-feed`。
3. 「平台登记配置与最近探测」显示 `待 AG-020 状态接口` / `待后端接口` 占位 Tag，后端缺失对应 admin 状态查询接口。

---

## 五、AG-049 验收结论

- **本地网关实现质量**：已合入的 `AgentSecurityFilter`、`AgentRequestValidationFilter`、`AgentDiscoveryController`、`AgentDeploymentCheck` 与双 `SecurityFilterChain` 隔离在本机真实 HTTP + MySQL 8 实测中 **7/7 PASS，0 FAIL**。
- **阶段 1 放行状态**：受 **`DEF-AG-001`（`AG-038`）**、**缺公网可信 CA HTTPS 部署（`PB-AG01-AC4-POS`）** 及 **无 Docker 验证 Nginx 路由与持久卷重启（`PB-AG01-AC4-PERSIST`）** 制约，`AG-049` 当前**尚未达到 G1 全量通过条件**，需按 [`gate-record.md`](./gate-record.md) 解锁清单补测后复核签字。
