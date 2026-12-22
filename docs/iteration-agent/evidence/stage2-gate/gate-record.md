# 阶段 2 门禁验收记录（G2 / AG-061，模板 D）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 D 与 `execution/AG061.md` 编写。本记录为 **R2 独立门禁验收结论**；严禁伪造公网阶段 2 已开放或绕过门禁红线。

---

## 一、门禁基本信息表（模板 D）

| 字段 | 内容 |
| --- | --- |
| 门禁任务 | **`G2` / `AG-061`**（阶段 2 Cart 公网门禁、独立平台验收与接入提交） |
| 评审与执行人 | R2（`YanPeng240607 <3389976329@qq.com>`） |
| 执行时间 | `2026-12-22 16:37 ～ 16:43 CST (UTC+8)` |
| 候选版本 SHA（`upstream/develop`） | `63f4e8286c21461945afd1e456f1815a8c38c847`（已合入 PR #74～#79；PR #80 仍为 `OPEN` 未合入） |
| 证据分支 | `agent/g2-ag052`（仅推送至 `origin`：`YanPeng240607/OxStore-`） |
| 公网实例当前 `AGENT_RELEASE_STAGE` | **`1`（未切换至阶段 2）**——依 PR #80 部署记录与 `G1-unlock-decision.md` §三 条件 1，阿里云已预部署 `0.1.0-agent-stage2.0`（`63f4e82`）与 V13 表，但仍保持 `AGENT_RELEASE_STAGE=1`，发现文档 `carts` 为空字符串 |
| 公网根地址 | `https://oxstore.orionwen.cn`（Let's Encrypt YE2 可信 CA 证书，有效期 `2026-12-01 22:35:45 CST` ～ `2027-03-01 22:35:44 CST`） |
| 平台登记地址清单 | **BLOCKED（尚未完成阶段 2 登记）**；预期登记项：`product_feed` = `https://oxstore.orionwen.cn/api/agent/feed`、`carts` = `https://oxstore.orionwen.cn/carts`、`checkout_sessions` = `""`、`merchant_agent` = `""` |
| 发现文档一致性核对 | **本地/代码核对 PASS，公网阶段 2 一致性 BLOCKED**：Nginx 配置（`frontend/nginx.conf`、`deploy/docker/nginx.https.conf`）与线上实测均已将 `/.well-known/acp.json`、`/carts`、`/checkout_sessions`、`/api/` 正确分流至后端；但线上 `AGENT_RELEASE_STAGE` 仍为 `1` 且 R2 未持线上 `AGENT_MERCHANT_API_KEY`，无法核验公网带密钥发现文档已开放 `carts` |
| 平台「测试连接」结果 | **BLOCKED**（尚未获得课程公共测试平台 `merchant.html` 阶段 2 登记与模拟调用 Cart 四端点的成功截图及日志） |
| 独立验收用例汇总 | `AG-052` 本地全栈零 Mock：**PASS**（277/277 Maven、55/55 V13 DB、24/24 Cart MySQL API、57/58 API/DB 含 0 Blocker/Critical/Major、8/8 真 Chrome E2E、0 密钥泄露；见 [`AG052-acceptance-report.md`](./AG052-acceptance-report.md)）；`AG-061` 公网只读项 **PASS**，公网阶段 2 带密钥与平台项 **BLOCKED** |
| 外部依赖核对 | `E-01`（公网阶段 2 切换与带密钥探测）：**BLOCKED**；`E-02`（课程平台阶段 1/2 登记与测试连接）：**BLOCKED**；`E-03`（Docker/Nginx 路由与阶段 2 升级演练）：**PASS（CI 42/42 + `stage2-rehearsal` 19/19）** |
| 复核与经理解锁签字 | **R2 当前结论：`BLOCKED`（暂不关闭 G2，严禁提前解锁阶段 3）**；待下方阻塞项全部消除并由 R2 补齐公网实测后再签收 |

---

## 二、逐项验收矩阵（对照 `AG061.md` 与 `G1-unlock-decision.md`）

### 2.1 已完成的本地 / `develop@63f4e82` 与公网只读核验项（PASS）

| 验收项 | 类别 | 结果 | 实测证据 |
| --- | --- | --- | --- |
| `AG-052` 本地全栈零 Mock 独立验收（`PB-AG05` / `PB-AG06` / `AG-026` / `AG-027`） | 本地全栈 | **PASS** | [`AG052-acceptance-report.md`](./AG052-acceptance-report.md)（0 Blocker / 0 Critical / 0 Major，仅 1 非阻塞 Minor `DEF-AG-002`） |
| 阶段 2 部署演练与回滚验证（`stage2-rehearsal`） | CI / R5 演练 | **PASS** | [`../stage2-rehearsal/README.md`](../stage2-rehearsal/README.md)（19/19 全绿，含 V13 增量升级、旧镜像兼容与回退） |
| Nginx `/carts` 与协议路由配置核对 | 代码核对 | **PASS** | `frontend/nginx.conf:26-49`、`deploy/docker/nginx.https.conf:67-90` 均将 `/.well-known/acp.json`、`^/(carts\|checkout_sessions)(/\|$)`、`/api/` 优先代理至 `backend:8080` 且不记录 `Authorization` 头 |
| 公网可信 CA TLS 证书与 HTTP→HTTPS 跳转 | 公网只读 | **PASS** | `https://oxstore.orionwen.cn` Let's Encrypt YE2 校验通过（无 `--insecure`），`http://oxstore.orionwen.cn/.well-known/acp.json` 返回 `308` 跳 `https://...`；见 [`json/ag061-public-readonly-probe.json`](./json/ag061-public-readonly-probe.json) |
| 公网 Nginx 路由分流与鉴权拦截（含 `/carts`） | 公网只读 | **PASS** | `GET /.well-known/acp.json`、`GET /api/agent/feed`、`GET /carts`、`POST /carts`、`GET /carts/cart_ag061_probe`、`GET /checkout_sessions` 均抵达后端并返 `401 UNAUTHORIZED` ACP 四字段 JSON（非 SPA HTML）；错密钥返 `401` |
| 公网阶段 2 后端代码与 V13 数据库表预部署确认 | 公网只读 | **PASS** | `GET /api/cart-previews/cart_ag061_probe` 返回 `404 CART_NOT_FOUND`（证实 V13 `agent_cart` 可读）；`POST /api/cart-previews/.../import`（PR #78）与 `POST /api/admin/agent/carts`（PR #79）均返回 `401`（「请先登录」）；`/api/nonexistent-ag061-probe` 返回 `404` JSON（无 500） |
| 公网阶段 1 公开 Feed 与商品图片无回归 | 公网只读 | **PASS** | `GET /api/products/agent-feed?page=1&size=3` 返回 `200`（`total=13`），首张商品图 `https://oxstore.orionwen.cn/api/images/1ceb8346-ebb7-4656-88ae-6adba70e3eb7.png` 匿名返回 `200 image/png`（`1069 bytes`） |
| 公网真实 Chrome 访问阶段 2 前端页面（`/cart/:id`、`/admin/agent-cart`） | 公网真浏览器只读 | **PASS** | `https://oxstore.orionwen.cn/cart/cart_ag061_probe` 正确渲染「Agent 购物车预览 / 购物车已失效」（0 导入按钮）；`https://oxstore.orionwen.cn/admin/agent-cart` 未登录正确跳 `/admin/login`；见 [`json/ag061-public-browser-checks.json`](./json/ag061-public-browser-checks.json) 与截图 [`09-ag061-public-cart-preview-missing.png`](./screenshots/09-ag061-public-cart-preview-missing.png)、[`10-ag061-public-admin-agent-cart-redirect.png`](./screenshots/10-ag061-public-admin-agent-cart-redirect.png) |

### 2.2 公网阶段 2 阻断项（BLOCKED，未满足 `AG061.md` 退出条件）

| 对应条款 | 验收项 | 状态 | 阻塞原因与责任方 |
| --- | --- | --- | --- |
| `AG061.md` 前置依赖 + `G1-unlock-decision.md` §三 条件 1 | **前置门禁 G1（`AG-060`）正式关闭** | **BLOCKED** | `stage1-gate/gate-record.md` 仍处于 `PARTIAL PASS / 暂不正式关闭`（缺线上带密钥 `check_agent_public.py --expect-stage 1` 独立复跑与课程平台阶段 1 登记测试连接）；需 R5 + R2 先闭环 G1。 |
| `AG061.md` 退出条件 1 | **公网 `AGENT_RELEASE_STAGE=2` 且发现文档公布 `carts` 公网地址（阶段 3/4 留空）** | **BLOCKED** | 阿里云公网实例 `https://oxstore.orionwen.cn` 当前仍为 `AGENT_RELEASE_STAGE=1`（见 PR #80），发现文档 `endpoints.carts` 为空；且 R2 未持有线上 `AGENT_MERCHANT_API_KEY`，无法在公网运行 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 2`。**需 R5 在满足解锁条件后将公网切换至 `AGENT_RELEASE_STAGE=2`，并安全交付线上商户密钥供 R2 独立复跑。** |
| `AG061.md` 退出条件 2 | **课程公共平台模拟调用公网 Cart 四端点（创建 201 / GET 200 / PUT 200 / cancel 200）** | **BLOCKED** | 依赖公网切至阶段 2 及课程公共测试平台 `merchant.html` 阶段 2 登记与测试调用；需 R5 / R1 完成登记并提供平台模拟调用成功截图及脱敏日志，交 R2 核对金额、失败原车不变、取消/过期 404 及 `product.stock` 零变化。 |
| `AG061.md` 退出条件 3 | **公网真实 `continue_url` 跨端接续核验（无信息泄露、无越权写入）** | **BLOCKED** | 依赖公网创建真实测试购物车（带密钥 `POST https://oxstore.orionwen.cn/carts`）以获取公网 `continue_url` 进行无头 Chrome 预览、登录导入与双账号隔离实测；待 R5 开放公网阶段 2 并交付密钥后由 R2 补测。 |

---

## 三、G2（`AG-061`）门禁结论与关闭路径

- **当前结论：`BLOCKED`（NOT PASSED / 暂不关闭 G2）**。
- **解锁红线声明**：依据 `AG061.md`，在 `AG-061` 正式通过并由项目经理记录“阶段 2 通过”前，**严禁开始阶段 3（Checkout / `complete`）真实接口开发、平台登记或验收**。
- **关闭 G2 所需最小动作清单**：
  1. **完成 G1（`AG-060`）收口**（R5 安全交付线上 `AGENT_MERCHANT_API_KEY` + 课程平台阶段 1 登记与「测试连接」截图，R2 复跑并正式关闭 G1）。
  2. **R5 将公网实例 `https://oxstore.orionwen.cn` 切换至 `AGENT_RELEASE_STAGE=2`**（沿用已验证的 V13 表与 `0.1.0-agent-stage2.0` 镜像，确认 `/.well-known/acp.json` 仅开放 `product_feed` 与 `carts`，`checkout_sessions` / `merchant_agent` 保持空字符串）。
  3. **R2 在公网独立执行**：
     - `AGENT_MERCHANT_API_KEY=*** python3 scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 2`（不加 `--insecure`）；
     - 公网 Cart 四端点实测（创建 201、GET 200、PUT 全量替换/清空 200、cancel 200、失败原车不变、取消后 404、`product.stock` 与订单零副作用）；
     - 公网真实 `continue_url` 跨端接续与零信息泄露核验；
     - 核对课程公共平台 `merchant.html` 阶段 2 登记表与模拟调用截图后，更新本 `gate-record.md` 为 `PASS` 并报请项目经理签字解锁阶段 3。
