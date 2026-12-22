# 阶段 2 门禁验收记录（G2 / AG-061，模板 D）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 D 与 `execution/AG061.md` 编写。本记录为 **R2 独立门禁验收结论**。

---

## 一、门禁基本信息表（模板 D）

| 字段 | 内容 |
| --- | --- |
| 门禁任务 | **`G2` / `AG-061`**（阶段 2 Cart 公网门禁、独立平台验收与接入提交） |
| 评审与执行人 | R2（`YanPeng240607 <3389976329@qq.com>`） |
| 复测时间 | `2026-12-22 17:10 ～ 17:14 CST (UTC+8)`（初测 `16:37 ～ 16:44 CST`） |
| 候选版本 SHA（`upstream/develop`） | `63f4e8286c21461945afd1e456f1815a8c38c847`（已合入 PR #74～#79） |
| 证据分支 | `agent/g2-ag052`（仅推送至 `origin`：`YanPeng240607/OxStore-`） |
| 前置门禁 G1（`AG-060`）状态 | **R2 已在 fork 分支 `agent/g1-close`（commit `aa43bf4`）完成 G1 收口并记为 PASS，待合入 `upstream/develop`**；R2 已于 `2026-12-22 15:54 CST` 完成公网 `--expect-stage 1` 16/16 探测 |
| 公网实例当前 `AGENT_RELEASE_STAGE` | **`2`（已验证生效）**——发现文档 `endpoints.product_feed` = `https://oxstore.orionwen.cn/api/agent/feed`、`endpoints.carts` = `https://oxstore.orionwen.cn/carts`、`endpoints.checkout_sessions` = `""`、`endpoints.merchant_agent` = `""` |
| 公网根地址 | `https://oxstore.orionwen.cn`（Let's Encrypt YE2 可信 CA 证书，有效期 `2026-12-01 22:35:45 CST` ～ `2027-03-01 22:35:44 CST`） |
| 平台登记地址清单 | 待用户提供课程平台阶段 2 登记截图；公网实际开放地址：`product_feed` = `https://oxstore.orionwen.cn/api/agent/feed`、`carts` = `https://oxstore.orionwen.cn/carts`（阶段 3/4 留空） |
| 发现文档一致性核对 | **公网服务端与 Nginx 路由一致性 PASS**（`check_agent_public.py --expect-stage 2` **19/19 PASS**）；课程平台登记表一致性待用户提供平台截图核对 |
| 平台「测试连接」结果 | **待用户提供**（课程公共测试平台 `merchant.html` 阶段 2 登记与模拟调用截图尚未提供；R2 已在公网独立完成 Cart 四端点完整实测 **12/12 PASS**） |
| 独立验收用例汇总 | `AG-052` 本地零 Mock：**PASS**（277/277 Maven、55/55 V13 DB、24/24 Cart MySQL API、57/58 API/DB 含 0 阻断缺陷、8/8 真 Chrome E2E、0 密钥泄露）；`AG-061` 公网阶段 2 探测 **19/19 PASS** + 公网 Cart 四端点与公开预览真浏览器实测 **12/12 PASS** |
| 外部依赖核对 | `E-01`（公网可信 CA HTTPS 与阶段 2 探测）：**PASS（19/19 + 12/12）**；`E-03`（Docker/Nginx 路由与阶段 2 升级演练）：**PASS（CI 42/42 + `stage2-rehearsal` 19/19）**；`E-02`（课程平台阶段 2 登记与测试截图）：**待用户提供** |
| 复核与经理解锁签字 | **R2 当前结论：`PARTIAL PASS / 待用户提供平台阶段 2 登记截图后关闭 G2`**（公网技术验收已全部通过、0 失败项；补齐平台登记截图核验并经项目经理签字后正式关闭 G2、解锁阶段 3） |

---

## 二、逐项验收矩阵（对照 `AG061.md` 与 `G1-unlock-decision.md`）

### 2.1 已通过项（全部 PASS，0 FAIL）

| 验收项 | 类别 | 结果 | 实测证据 |
| --- | --- | --- | --- |
| 前置门禁 G1（`AG-060`）收口 | 前置基线 | **PASS（待合入 `develop`）** | R2 已在 fork 分支 `agent/g1-close`（commit `aa43bf4`）完成 G1 收口并记为 PASS，待合入 `upstream/develop` |
| `AG-052` 本地全栈零 Mock 独立验收（`PB-AG05` / `PB-AG06` / `AG-026` / `AG-027`） | 本地全栈 | **PASS** | [`AG052-acceptance-report.md`](./AG052-acceptance-report.md)（0 Blocker / 0 Critical / 0 Major，仅 1 非阻塞 Minor `DEF-AG-002`） |
| 阶段 2 部署演练与 Nginx 配置核对 | CI / 配置 | **PASS** | [`../stage2-rehearsal/README.md`](../stage2-rehearsal/README.md)（19/19）、`frontend/nginx.conf`、`deploy/docker/nginx.https.conf` |
| 公网 `check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 2` | **公网阶段 2 带密钥** | **PASS（19/19）** | 无 `--insecure` 19/19 全绿：HTTPS、401 分流、`carts` 已开放、`checkout_sessions` / `merchant_agent` 未开放、不存在购物车 `404 CART_NOT_FOUND`、公开预览 `404`、Feed `200`、商品图公开 `200`；见 [`logs/ag061-public-stage2-probe.txt`](./logs/ag061-public-stage2-probe.txt) |
| 公网发现文档 `GET /.well-known/acp.json` | **公网阶段 2 带密钥** | **PASS** | `200 OK`，`capabilities.services=["product_feed","carts"]`，`endpoints.carts="https://oxstore.orionwen.cn/carts"`，阶段 3/4 均为空字符串；见 [`json/ag061-public-stage2-cart-e2e.json`](./json/ag061-public-stage2-cart-e2e.json) |
| 公网 `POST /carts` 创建与同键幂等重放 | **公网阶段 2 带密钥** | **PASS** | 选中线上在售商品 `#1`（`轻薄笔记本电脑 14 英寸`，单价 `429900` 分，初始库存 `12`）创建车 `cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6` 返 `201`，整数分总额精确、`continue_url="https://oxstore.orionwen.cn/cart/cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6"`；同 `Idempotency-Key` 重放返 `201` + `Idempotent-Replayed: true` + 一致响应体 |
| 公网 `GET /carts/{id}` 查询 | **公网阶段 2 带密钥** | **PASS** | 返回 `200 OK`，与建车快照完全一致 |
| 公网匿名公开预览 API `GET /api/cart-previews/{id}` 与真实 Chrome 预览页 | **公网阶段 2 跨端接续** | **PASS** | 匿名 API 返 `200`、`Cache-Control: no-store`、仅含白名单 5 字段（`id`/`line_items`/`currency`/`totals`/`expires_at`），**完全剔除 `buyer` 敏感 PII**；真实 Chrome 打开 `https://oxstore.orionwen.cn/cart/cart_819bc85cd5a64c79b1bf5f4e9cc5c9e6` 正确展示商品、`¥4299.00 CNY` 与「登录并导入」，DOM/HTML 零 PII；见截图 [`11-ag061-public-cart-preview-active.png`](./screenshots/11-ag061-public-cart-preview-active.png) |
| 公网 `PUT /carts/{id}` 改数量、超库存 409 原车不变与 `[]` 清空 | **公网阶段 2 带密钥** | **PASS** | 数量 `1→2` 返 `200`（总额 `859800` 分、`buyer` 保留、`expires_at` 续期 `09:12:52Z→09:13:01Z`）；超库存 `999999` 返 `409 STOCK_NOT_ENOUGH`（`$.line_items[0].quantity`）且原车不变；`line_items: []` 返 `200` 清空（总额 `0`） |
| 公网 `POST /carts/{id}/cancel` 取消、同键重放与取消后 404 | **公网阶段 2 带密钥** | **PASS** | 取消返 `200` 最终快照；同键重放返 `200` + `Idempotent-Replayed: true`；取消后 `GET`/`PUT`/新键 `cancel`/匿名公开预览全部返 `404 CART_NOT_FOUND` |
| 公网库存零副作用核验 | **公网阶段 2 带密钥** | **PASS** | 全流程结束后复查公网 `/api/agent/feed`，商品 `#1` 库存严格保持 `12 → 12`（零锁库、零扣库、零建单） |
| 公网前端页面只读核验（失效态预览与卖家后台鉴权） | **公网真浏览器** | **PASS** | `/cart/cart_ag061_probe` 渲染失效态（0 导入按钮），`/admin/agent-cart` 匿名自动跳 `/admin/login`；见截图 [`09-ag061-public-cart-preview-missing.png`](./screenshots/09-ag061-public-cart-preview-missing.png)、[`10-ag061-public-admin-agent-cart-redirect.png`](./screenshots/10-ag061-public-admin-agent-cart-redirect.png) |

### 2.2 唯一待补项（待用户提供，不计为失败）

| 对应条款 | 待补项 | 当前状态 | 所需材料 |
| --- | --- | --- | --- |
| `AG061.md` 退出条件 1 & 2（`E-02`） | 课程公共测试平台 `merchant.html` 阶段 2 登记表与平台模拟调用 Cart 截图 | **待用户提供** | 用户在课程平台完成阶段 2 登记并测试后，提供脱敏登记表与模拟调用成功截图交 R2 归档核对，即可将本门禁记录更新为最终 `PASS` 并正式关闭 G2。 |

---

## 三、G2（`AG-061`）结论与解锁红线

- **当前结论：`PARTIAL PASS / 待用户提供平台阶段 2 登记截图后关闭 G2`**。
  - 公网技术验收已 **100% 通过**（`check_agent_public.py --expect-stage 2` **19/19 PASS**，公网 Cart 四端点 + 公开预览真浏览器 + 零库存变更 **12/12 PASS**，**0 失败**，**0 明文密钥泄露**）。
  - 唯一剩余项为用户侧课程平台阶段 2 登记与测试截图；收齐核对并由项目经理记录“阶段 2 通过”后，正式关闭 G2 并解锁阶段 3。
