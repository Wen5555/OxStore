# AG-061 阶段 2 公网门禁（G2）独立验收报告

> **门禁最终结论：`PASS`（G2 / AG-061 正式通过并关闭）**
> 公网 `https://oxstore.orionwen.cn` 已确认处于 **`AGENT_RELEASE_STAGE=2`**，`check_agent_public.py --expect-stage 2` **19/19 PASS**，公网带密钥 Cart 四端点全生命周期 + 公开预览真浏览器 + 零库存变更 **12/12 PASS**，课程公共平台 `merchant.html` 阶段 2 登记、「测试连接」与「提交接入」全部 **PASS**（**0 失败**，**0 阻断缺陷**，**0 明文密钥泄露**）。

---

## 一、验收基线与环境确认

| 项目 | 实测记录 |
| --- | --- |
| 验收与收口时间（用户时区） | 公网复测 `2026-12-22 17:10 ～ 17:14 CST (UTC+8)`；平台登记收口 **`2026-12-22 21:03 CST (UTC+8)`** |
| 执行人 / Git 身份 | R2 · `YanPeng240607 <3389976329@qq.com>` |
| 候选版本 SHA（`upstream/develop`） | `63f4e8286c21461945afd1e456f1815a8c38c847`（已合入 PR #74～#79） |
| 仓库证据分支 | `agent/g2-ag052`（仅推送 `origin`：`YanPeng240607/OxStore-`；未推 `upstream`，未建 PR） |
| 前置门禁 G1（`AG-060`） | R2 已在 fork 分支 `agent/g1-close`（commit `aa43bf4`）完成 G1 收口并记为 PASS，待合入 `upstream/develop` |
| 公网被测入口 | `https://oxstore.orionwen.cn`（Let's Encrypt YE2 可信 CA 证书，有效期至 `2027-03-01 22:35:44 CST`） |
| 公网当前发布阶段 | **`AGENT_RELEASE_STAGE=2`（已确认生效）**，`endpoints.product_feed` = `https://oxstore.orionwen.cn/api/agent/feed`，`endpoints.carts` = `https://oxstore.orionwen.cn/carts`，`checkout_sessions` / `merchant_agent` 均为空字符串 |

---

## 二、公网与课程平台实测结果（全部 PASS，0 失败）

### 2.1 公网探测脚本 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 2`：**19/19 PASS**
- HTTPS 入口校验、未认证 `/.well-known/acp.json` 401 JSON、`/carts` 与 `/checkout_sessions` 分流至后端 JSON（非 SPA HTML）全部通过；
- 带密钥发现文档 `200 JSON`，协议 `acp` 支持 `2026-11-19`，`product_feed` 与 `carts` 均位于 `https://oxstore.orionwen.cn` 之下；
- **阶段 2 精准门控**：`carts` 已开放、`checkout_sessions` 未开放、`merchant_agent` 未开放；
- 购物车无密钥 `401`、不存在的购物车 `404 CART_NOT_FOUND`（证实线上 V13 表可读）、公开预览不存在车 `404 JSON`；
- 错误密钥 `401`、缺 `API-Version` `400`、带密钥 Feed `200`、首张商品图 HTTPS 地址且匿名 `200` 可读。
- 原始脱敏输出：[`logs/ag061-public-stage2-probe.txt`](./logs/ag061-public-stage2-probe.txt)。

### 2.2 公网带密钥 Cart 四端点 + 公开预览真浏览器实测：**12/12 PASS**
选用公网在售商品 `#1`（`轻薄笔记本电脑 14 英寸`，单价 `429900` 分，初始库存 `12`）完成无副作用闭环测试（原始脱敏结果见 [`json/ag061-public-stage2-cart-e2e.json`](./json/ag061-public-stage2-cart-e2e.json)）：
1. **`PUB-S2-DISC`**：`GET /.well-known/acp.json` → `200`，`services=["product_feed","carts"]`，`carts="https://oxstore.orionwen.cn/carts"`，`checkout_sessions=""`、`merchant_agent=""`。
2. **`PUB-S2-FEED`**：`GET /api/agent/feed?page=1&size=20` → `200`（`total=13`）。
3. **`PUB-S2-CREATE`**：`POST /carts`（含测试 `buyer` 四字段）→ `201`，车号 `cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6`，总额 `429900` 分，`continue_url="https://oxstore.orionwen.cn/cart/cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6"`。
4. **`PUB-S2-CREATE-REPLAY`**：同 `Idempotency-Key` 重放 `POST /carts` → `201` + `Idempotent-Replayed: true` + 响应体完全一致。
5. **`PUB-S2-GET`**：`GET /carts/{id}` → `200`，与建车快照一致。
6. **`PUB-S2-PREVIEW-API`**：匿名 `GET /api/cart-previews/{id}` → `200`，`Cache-Control: no-store`，仅返回 5 个白名单字段，**0 buyer PII**。
7. **`PUB-S2-PREVIEW-BROWSER`**：真实 Chrome 访问 `https://oxstore.orionwen.cn/cart/cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6` → 正常展示商品、`¥4299.00 CNY` 与「登录并导入」，DOM/HTML **0 PII**；截图 [`11-ag061-public-cart-preview-active.png`](./screenshots/11-ag061-public-cart-preview-active.png)。
8. **`PUB-S2-PUT-QTY`**：`PUT /carts/{id}` 改数量 `1→2`（省略 `buyer`）→ `200`，总额 `859800` 分、`buyer` 保留、`expires_at` 续期（`09:12:52Z→09:13:01Z`）。
9. **`PUB-S2-PUT-OVERSTOCK-PRESERVE`**：`PUT /carts/{id}` 超库存 `999999` → `409 STOCK_NOT_ENOUGH`（`$.line_items[0].quantity`），随后 `GET` 确认原车完全不变。
10. **`PUB-S2-PUT-CLEAR`**：`PUT /carts/{id}` `line_items: []` → `200`，空车且总额 `0`。
11. **`PUB-S2-CANCEL-AND-404`**：恢复 1 件后 `POST /carts/{id}/cancel` → `200` 最终快照；同键重放 `200` + `Idempotent-Replayed: true`；取消后 `GET`/`PUT`/新键 `cancel`/匿名公开预览全部返回 `404 CART_NOT_FOUND`。
12. **`PUB-S2-ZERO-STOCK-DELTA`**：复查公网 `/api/agent/feed`，商品 `#1` 库存严格保持 `12 → 12`（零锁库、零扣库、零建单）。

### 2.3 课程公共测试平台 `merchant.html` 阶段 2 登记与测试连接（`E-02`）：**PASS**
已核验并入库脱敏截图 [`12-ag061-platform-stage2-connect.jpg`](./screenshots/12-ag061-platform-stage2-connect.jpg)（API Key 已打码，无任何明文密钥泄露）：
- **登记信息**：小组编号 `group-11`，商城名称 `小组11·OxStore`，商家智能体与能力标签留空；
- **商品 feed 接口**（`https://oxstore.orionwen.cn/api/agent/feed`）：**PASS**——首个商品 `id=1`，`price=429900` 分，含图片；
- **购物车 cart**（`https://oxstore.orionwen.cn/carts`）：**PASS**——创建购物车 `cart_de587a357e1d485e960f3cfc5f7e3fd1`，含 1 项商品；
- **鉴权检查**：**PASS**——不带 key 的请求被拒，返回 `HTTP 401`；
- **结算接口 checkout**（`https://oxstore.orionwen.cn/checkout_sessions`）：返回 `HTTP 404`（路径不存在）——**属阶段 2 预期行为**（结算是阶段 3 内容，发现文档 `endpoints.checkout_sessions` 为空 `""`，不构成 G2 失败项）；
- **接入提交结果**：页面确认 **「接入已更新！你的商城信息已刷新。」**

---

## 三、联调问题溯源与口径更正

- **更正此前「400 是因为发布阶段为 1」的说法**：
  - `2026-12-22 17:23 CST` 期间，课程平台「测试连接」在 `POST /carts` 与 `POST /checkout_sessions` 曾双双收到 `HTTP 400`。经 **R5 线上日志确认** 与 **R2 线上只读复现**，当时公网早已处于 `AGENT_RELEASE_STAGE=2`，真实根因是请求**缺少或传入了非 UUID v4 的 `Idempotency-Key`**，在路由前即被 `AgentSecurityFilter` 拦截返回 `400 INVALID_PARAMS`（`$.headers.Idempotency-Key`）。
  - 现平台购物车测试已恢复并稳定通过（成功创建 `cart_de587a357e1d485e960f3cfc5f7e3fd1`），未实现的阶段 3 结算端点也已按预期返回 `HTTP 404`。

---

## 四、最终结论与证据索引

- **`AG-061` / `G2` 正式判定为 `PASS` 并关闭**：阶段 2 退出条件（公网阶段 2 门控、发现文档与路由/登记表一致、公网及平台 Cart 调用通过、跨端预览零 PII 与零库存变更、模板 D 门禁记录归档）全部达成。
- **证据产物路径**：
  - 门禁记录（模板 D）：[`gate-record.md`](./gate-record.md)
  - 阶段 2 交付总览：[`README.md`](./README.md)
  - 本地零 Mock 验收报告：[`AG052-acceptance-report.md`](./AG052-acceptance-report.md)
  - 探测日志：[`logs/ag061-public-stage2-probe.txt`](./logs/ag061-public-stage2-probe.txt)
  - 公网 Cart E2E JSON：[`json/ag061-public-stage2-cart-e2e.json`](./json/ag061-public-stage2-cart-e2e.json)
  - 截图证据：[`09-ag061-public-cart-preview-missing.png`](./screenshots/09-ag061-public-cart-preview-missing.png)、[`10-ag061-public-admin-agent-cart-redirect.png`](./screenshots/10-ag061-public-admin-agent-cart-redirect.png)、[`11-ag061-public-cart-preview-active.png`](./screenshots/11-ag061-public-cart-preview-active.png)、[`12-ag061-platform-stage2-connect.jpg`](./screenshots/12-ag061-platform-stage2-connect.jpg)
