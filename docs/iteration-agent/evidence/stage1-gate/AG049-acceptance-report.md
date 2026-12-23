# AG-049 阶段 1 验收报告（网关安全、版本与幂等头校验、双链隔离、发现文档）

- **对应任务**：`AG-049`（归属阶段 1 / 门禁 `G1`）
- **初测代码基准 SHA**：`28eb2c5ae2dcc6ee7e7104a234b289091268a445`（`2026-12-21 10:35 ~ 11:45 CST (UTC+8)`）
- **复测代码基准 SHA**：`1e5bdbc50cfed87f24f3e5a82fe3ee0a6f1be1dd`（`2026-12-21 21:52 ~ 22:02 CST (UTC+8)`，分支 `agent/stage1-retest`，已合入 PR #66～#71）
- **G1 公网收口基准 SHA**：`63f4e8286c21461945afd1e456f1815a8c38c847`（`2026-12-22 15:54 ~ 16:35 CST (UTC+8)`，分支 `agent/g1-close`，含 PR #76 新版 `scripts/check_agent_public.py` 与课程平台 `E-02` 登记截图）
- **执行人**：R2（`YanPeng240607`）
- **被测实例**：
  - 本地后端：`http://127.0.0.1:8080`（`AGENT_RELEASE_STAGE=1`，`PLATFORM_BASE_URL=http://127.0.0.1:8080`，`TZ=Asia/Shanghai`）
  - 本地数据库：MySQL `8.0.46-0ubuntu0.24.04.6`（独立测试库 `oxstore_ag048_local`）
  - 本地前端：`http://127.0.0.1:5173`（Vite dev，`OXSTORE_API_PROXY_TARGET=http://127.0.0.1:8080`）
  - 线上公网探测目标：`https://oxstore.orionwen.cn`（Let's Encrypt 可信 CA 证书，带密钥独立复跑 16/16 PASS） + 课程公共测试平台 `merchant.html` 阶段 1 接入核验

---

## 一、执行总览与基线验证（复测更新）

### 1.1 前置与回归基线（全通过）
- **API ↔ MySQL 同一库证明**：`prepare_fixtures.py`（`ready=true`）与 `verify_api_db.py`（`ok=true`，见 [`json/verify-api-db.json`](./json/verify-api-db.json)）通过。
- **后端单测与构建**：复测基线 `1e5bdbc` 下 `cd backend && ./mvnw test` **241/241 PASS**（初测 219/219，新增 `AdminAgentStatusIntegrationTest` 4/4、`ProductServiceImplCatalogTest` 4/4、`AgentCartRepositoryTest` 16/16，0 failures, 0 errors, 0 skipped），`./mvnw -q -DskipTests package` 成功。
- **前端构建**：`cd frontend && npm run build` 成功（`tsc -b && vite build`）。
- **公共脚本单测**：`python3 -m unittest scripts/test_check_agent_public.py` **5/5 PASS**。
- **启动日志密钥零泄露核查**：复测启动日志 `AgentDeploymentCheck` 输出 `Agent+ gateway: merchant key configured (value hidden), stage=1, publicBaseUrl=http://127.0.0.1:8080`，全文检索测试密钥值命中 **0 次**。
- **本地重启持久化实测**：多次重启后端 JVM 进程并探测 `GET /api/agent/feed` 与 `GET /api/images/...`，夹具商品与图片均 0 丢失。

### 1.2 用例与页面执行统计（共 16 条用例 + 1 个关联后台页，G1 收口更新）
- **PASS（本地真实 API + DB + 公网带密钥探测 + 平台接入）**：**8 条**（`PB-AG01-AC4-POS` 由 `PARTIAL / BLOCKED` 转为 **PASS**）
- **FAIL**：**0 条**（关联页面 `AG-038` `/admin/agent-config` 已于复测由 **FAIL → PASS**，`DEF-AG-001` 关闭）
- **BLOCKED**：**8 条**（`PB-AG01-AC4-PERSIST` 可引用 CI 与 R5 真实镜像演练证据；7 条为阶段 2–3 跨阶段幂等重放/并发/24h/409 用例）

---

## 二、逐用例验收结果明细

| 用例编号 | 验收场景 | 状态 | 断言数 | 证据文件 / 说明 |
|---|---|---|---:|---|
| `PB-AG01-AC1-POS` | 发现文档 `GET /.well-known/acp.json` 正常返回与四字段契约、无副作用及 `/admin/agent-config` 自检闭环 | **PASS** | 8/8 + 复测与公网/平台全通 | [`json/PB-AG01-AC1-POS.json`](./json/PB-AG01-AC1-POS.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)、[`json/retest-ui-results.json`](./json/retest-ui-results.json)、[`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)、[`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)。协议 `acp`、版本 `2026-11-19`、`capabilities`、`transports`、`endpoints.product_feed` 完整，DB 零副作用；`/admin/agent-config` 复测通过且 `DEF-AG-001` 已关闭；公网发现文档与平台 `merchant.html` 阶段 1 接入已随 `AG-060` 闭环 |
| `PB-AG01-AC1-BND` | 分阶段发布策略（`AGENT_RELEASE_STAGE=1` 仅开放 `product_feed`） | **PASS** | 5/5 | [`json/PB-AG01-AC1-BND.json`](./json/PB-AG01-AC1-BND.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。`endpoints.product_feed` 指向 `/api/agent/feed`，`carts` / `checkout_sessions` / `merchant_agent` 均为空字符串 `""` |
| `PB-AG01-AC2-AUTH` | 5 条 Agent 端点缺/错 Bearer 及仅传 `buyer` 均返 `401 UNAUTHORIZED` | **PASS** | 12/12 + 复测回归通过 | [`json/PB-AG01-AC2-AUTH.json`](./json/PB-AG01-AC2-AUTH.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。PR #68 合入后 `/.well-known/acp.json` 匿名与卖家 JWT 仍严格返回 `401 UNAUTHORIZED`（`type="invalid_request"`, `param="$.headers.Authorization"`） |
| `PB-AG01-AC2-AUTH2` | 双 `SecurityFilterChain` 隔离（Agent Bearer vs Web JWT vs 公开接口） | **PASS** | 6/6 + 复测回归通过 | [`json/PB-AG01-AC2-AUTH2.json`](./json/PB-AG01-AC2-AUTH2.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。复测额外验证新增的 `GET /api/admin/agent/status`：匿名 `401`、买家 JWT `403`、商户 Key `401`、卖家 JWT `200` |
| `PB-AG01-AC3-NEG` | 缺失/非法/空白 `API-Version` 头校验 | **PASS** | 7/7 + 复测回归通过 | [`json/PB-AG01-AC3-NEG.json`](./json/PB-AG01-AC3-NEG.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。均返 `400 INVALID_PARAMS`、`param="$.headers.API-Version"` |
| `PB-AG01-AC4-POS` | 公网可信 CA HTTPS、图片外网直达与课程平台 `merchant.html` 测试连接 | **PASS** | 公网 16/16 + 平台阶段 1 接入通过 | [`json/retest-public-probe.json`](./json/retest-public-probe.json)、[`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)、[`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)。R2 已于 `2026-12-22 15:54:48 CST (UTC+8)` 带密钥独立复跑 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 1`（退出码 `0`，16/16 PASS，无 `--insecure`）；课程平台 `merchant.html` 登记 `group-11`/`小组11·OxStore` 后测试连接通过（feed 通：首个商品 `id=1`，`price=429900` 分，含图片；鉴权正常：无 key 返 401；提示「接入成功」；页面表单必填项 `carts`/`checkout_sessions` 返 400 系因线上 `AGENT_RELEASE_STAGE=1` 未开放阶段 2/3，属预期且不计为阶段 1 失败；未另附独立商品同步视图，以本截图为准；0 真实订单、0 库存扣减） |
| `PB-AG01-AC4-PERSIST` | 同 SHA 容器构建、`check_nginx_routes.sh`、Compose 持久卷重启与备份恢复演练 | **BLOCKED（本地无 Docker，可引用 CI/R5 证据）** | — | 当前 VM 无 Docker；CI `docker-check`（`scripts/check_nginx_routes.sh` 42/42）与 R5 真实镜像+MySQL 8.0.46 演练证据（`../ag-018/`、`../ag-019/`）已入 `develop@1e5bdbc` 可直接引用；本机 JVM 重启持久化与 241 单测均已实测通过 |
| `PB-AG02-AC1-NEG` | `POST /carts`、`/checkout_sessions`、`/api/agent/chat` 缺失或非法 `Idempotency-Key` | **PASS** | 16/16 + 复测回归通过 | [`json/PB-AG02-AC1-NEG.json`](./json/PB-AG02-AC1-NEG.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。全返 `400 INVALID_PARAMS` + `param="$.headers.Idempotency-Key"`，回执表 0 新增 |
| `PB-AG02-AC1-POS` | `GET` / `PUT` 不带 `Idempotency-Key` 不触发幂等拦截 | **PASS** | 5/5 | [`json/PB-AG02-AC1-POS.json`](./json/PB-AG02-AC1-POS.json) |
| `PB-AG02-AC2-POS` ~ `AC4-NEG2`（共 7 条） | 同 Key 重放、4xx/5xx 不缓存、并发写防双扣、24h 边界、重启保留、异体/跨端点 409 | **BLOCKED（跨阶段）** | — | 按 `AG049.md` 归属阶段 2–3 / `AG-050`，依赖阶段 2/3 真实写端点 Controller |

---

## 三、关键实测脱敏样本（与实测 JSON 一致）

### 3.1 `GET /.well-known/acp.json`（携带 Bearer + `API-Version: 2026-11-19`）
```json
{
  "name": "OxStore Agent+ 商城",
  "protocol": {
    "supported_versions": ["2026-11-19"],
    "name": "acp"
  },
  "transports": ["rest"],
  "capabilities": {
    "services": ["product_feed"]
  },
  "endpoints": {
    "product_feed": "http://127.0.0.1:8080/api/agent/feed",
    "carts": "",
    "checkout_sessions": "",
    "merchant_agent": ""
  }
}
```

### 3.2 统一四字段错误体样本
- 缺 Bearer（`GET /.well-known/acp.json` 或 `GET /api/agent/feed`）→ `HTTP 401`：
  ```json
  {
    "type": "invalid_request",
    "code": "UNAUTHORIZED",
    "message": "商户认证失败",
    "param": "$.headers.Authorization"
  }
  ```
- 错 `API-Version`（`API-Version: 2025-01-01`）→ `HTTP 400`：
  ```json
  {
    "type": "invalid_request",
    "code": "INVALID_PARAMS",
    "message": "API-Version 必须为 2026-11-19",
    "param": "$.headers.API-Version"
  }
  ```
- 缺 `Idempotency-Key`（`POST /carts`）→ `HTTP 400`：
  ```json
  {
    "type": "invalid_request",
    "code": "INVALID_PARAMS",
    "message": "Idempotency-Key 必须是 UUID v4 且不超过 255 个字符",
    "param": "$.headers.Idempotency-Key"
  }
  ```

---

## 四、`AG-038` `/admin/agent-config` 复测闭环（`DEF-AG-001` 已关闭）

- 复测截图：[`screenshots/retest-admin-agent-config.png`](./screenshots/retest-admin-agent-config.png)
- 复测 JSON：[`json/retest-api-results.json`](./json/retest-api-results.json)、[`json/retest-ui-results.json`](./json/retest-ui-results.json)
- 实测确认 PR #68 修复有效：页面仅通过卖家 JWT 访问 `GET /api/admin/agent/status`（`200`）与公开 `GET /api/products/agent-feed?page=1&size=3`（`200`），无 401/404/500、无 console error、无占位标签、无商户密钥泄露，且 `/.well-known/acp.json` 仍严格受 Bearer 鉴权保护。详见 [`defects.md`](./defects.md)。

---

## 五、AG-049 验收结论（G1 收口更新）

- **本地网关与后台自检实现**：全部本地可测用例（7/7）及关联页面 `AG-038`（`/admin/agent-config`）复测 **全部 PASS**，自动化单测 **241/241 PASS**。
- **线上公网带密钥独立探测（`E-01`）**：基于 `upstream/develop@63f4e82` 独立执行 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 1` **16/16 PASS（退出码 0）**，脱敏证据见 [`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)。
- **课程平台阶段 1 登记与接入（`E-02`）**：已核验脱敏截图 [`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)（feed 通过 + 鉴权 401 通过 + 「接入成功」；`carts`/`checkout_sessions` 400 为线上 `AGENT_RELEASE_STAGE=1` 预期行为）。
- **结论**：**`AG-049` 阶段 1 范围全部 PASS**，随 `G1 / AG-060` 正式关闭（详见 [`gate-record.md`](./gate-record.md)）；剩余 7 条阶段 2–3 跨阶段幂等用例归属后续 `AG-050` 执行。
