# 阶段 3 独立验收报告（AG-050 / AG-053 / AG-054 / AG-055 / AG-062）

> **本地 develop 验收结论：AG-050 / AG-053 / AG-054 / AG-055 均为 `PASS`。**
> **公网复测：`check_agent_public.py --expect-stage 3` 为 `19/19 PASS`，公网实际阶段为 `3`；结算创建/查询/更新/取消写链路通过，测试会话已取消，库存未变。**
> **平台截图：R2 已目视核验。feed / carts / checkout / 鉴权均通过，页面写着「接入已更新！你的商城信息已刷新。」，API Key 已遮挡。**
> **G3 / AG-062 收口结论：仍为 `BLOCKED`。唯一缺口是公网 `complete` 未由 R2 执行，公网也未生成待支付订单。** AG-062 退出条件 2、V30「另做真实下单与 Web 回归」、runbook 阶段 3 公网核对，以及配置经理记录里「平台能走完查商品→加购→结算→生成订单」，都要求把完整链路做到生成订单。本地 AG-054 / AG-055 已覆盖 complete 与 Web 回归；课程收口仍强制公网完整链路，因此本地通过不能代替公网 `complete`。

---

## 一、测试基线与环境

| 项目 | 实测记录 |
| --- | --- |
| 测试时间（用户时区） | 本地验收 `2026-12-23 18:36 ～ 19:05 CST (UTC+8)`；公网带密钥复测 `2026-12-23 19:17 ～ 19:21 CST (UTC+8)`；平台截图目视核验 `2026-12-23 20:08 ～ 20:11 CST (UTC+8)` |
| 独立测试负责人（R2） | `YanPeng240607 <3389976329@qq.com>` |
| 作业分支 | `agent/stage3-acceptance`（从 `upstream/develop` 拉出；只推 fork，不开 PR） |
| 被测 `upstream/develop` | `98efb8e1f6783975db963f08cb1762522d7a1b26`（Merge PR #101，V15 已合入） |
| `upstream/main` | `39c2b21308d62ae2d893bcc027ae3b19bf6d9137`（阶段 3 代码尚未合入 main） |
| fork `origin/develop` | `204a8031884c52f3b7386ea880e376d761c0ff72`（落后于 upstream） |
| 组仓 Open PR（只读核对） | [#80](https://github.com/Wen5555/OxStore/pull/80)、[#102](https://github.com/Wen5555/OxStore/pull/102)。#102 为阶段 3 部署记录，**未合入 develop**，且自称 G3 仍未通过 |
| 本地零 Mock 栈 | MySQL `8.0.46` 独立库 `oxstore_ag048_stage3`（`schema.sql`，39 表 / 33 触发器，排序规则 `utf8mb4_0900_ai_ci`）+ `shop-0.1.0.jar`（`127.0.0.1:8080`，`AGENT_RELEASE_STAGE=3`）+ Vite `127.0.0.1:5173` + 真实 Chrome |
| 商户密钥 | 本地隔离测试库使用随机测试密钥。公网复测 **已使用用户提供的密钥**，仅作为一次性环境变量。**未写入本报告、证据 JSON、日志、截图或提交说明。** |

---

## 二、自动化基线

| 检查项 | 结果 |
| --- | --- |
| `backend ./mvnw -B -ntp clean verify` | **335/335 PASS** |
| 前端 `npm run build` 与 `npx tsc --noEmit` | **PASS** |
| AG-048 `self_review.py` | **PASS_STATIC_REVIEW**（43 AC / 82 用例） |
| `scripts/test_check_agent_public.py` | **8/8 PASS** |
| `prepare_fixtures.py` / `verify_api_db.py` | `ready=true` / `ok=true` |
| 阶段 3 Docker 部署演练 | **未重跑**（本机无 Docker） |

测试库第一次按默认库排序规则 `utf8mb4_unicode_ci` 建库时，支付回放触发器出现 `Illegal mix of collations`，模拟支付返回 500。按 MySQL 8 表默认排序规则重建为 `utf8mb4_0900_ai_ci` 后，支付恢复。这是本轮测试库准备问题，**不记为产品缺陷**。重建后 AG-050～055 全部重跑。

---

## 三、分项结论

### 3.1 AG-050 幂等重放、同键异体、10 线程并发和一单一会话 — **PASS（12/12）**

本地 `AGENT_RELEASE_STAGE=3` 发现文档含 `checkout_sessions`，`merchant_agent` 为空。同键重放返回原 201 且 `Idempotent-Replayed: true`；规范 JSON 重放命中；同键异体 `400 INVALID_PARAMS`；失败请求不落回执。10 线程同键创建只落 1 个会话。10 线程同键 `complete` 全部 200、只生成 1 单、库存 10→8。10 线程异键 `complete` 为 1×200 + 9×409 `ORDER_ALREADY_EXISTS`。已完成会话再次下单仍 409。进行中回执 `expires_at` 为空且删除被触发器拒绝；终态后回执保留到 `completed_at + 24h`。

证据：[`json/ag-050-api-db-results.json`](./json/ag-050-api-db-results.json)

### 3.2 AG-053 Checkout Session 权威价格、更新、终态和完整响应 — **PASS（7/7）**

创建/更新/GET 使用商品当前价；完整响应合计 8490 分且库存不变。公开预览字段白名单且 `Cache-Control: no-store`。非法行项目 400；不存在会话 404 `SESSION_NOT_FOUND`；已取消/已完成会话再更新 405，`param=status`。

证据：[`json/ag-053-api-db-results.json`](./json/ag-053-api-db-results.json)

### 3.3 AG-054 手机号归属、原子 complete、缺货重试、超时和挑战 C 七态 — **PASS（23/23）**

- 已注册号复用原 `customer_id`；未注册号自动建号且密码只存 bcrypt 哈希；会话手机号可在 complete 省略时复用；两处都无手机号返 400 `$.buyer.phone`。
- 收件电话不改变归属；用户名冲突返 409 `$.buyer.phone`，不建单、不改库存。
- 省略地址仍可下单；无效地址 400。第二行缺货整单回滚，改量后重试成功；改价后 complete 409，要求更新会话。
- 取消进行中会话 200，同键重放 200；终态再取消 405 `SESSION_NOT_CANCELABLE`。
- SEQ-AG05 三轮反向锁序均为 1×200 + 1×409，无 500。SEQ-AG06 本轮取消先成。SEQ-AG04 两会话并发 complete 与 Web 首次验证码登录只建 1 个账号，两单归属同一 `customer_id`。
- 24h 超时按 C-046 用 **INSERT 旧 `created_at`**（禁止 UPDATE）。超时后订单 `CANCELLED` / `SYSTEM`，`P-LOW-2` 回补到 2 并恢复 `ONLINE`，会话保持 `COMPLETED`。SEQ-AG08：支付先成则跨过 24h 仍为 `PAID` 且库存保持 0；超时先成则取消并回补，随后支付 409「订单已取消」；边界并发本轮支付先成，会话不回退。
- Agent 订单走通挑战 C 七态 `PENDING_PAYMENT → PAID → CONFIRMED → PREPARED → SHIPPED → COMPLETED`，并成功提交按商品行售后。

证据：[`json/ag-054-api-db-results.json`](./json/ag-054-api-db-results.json)

### 3.4 AG-055 Web 手机号验证码、permalink 权限、补址发货和支付回归 — **PASS（API 15/15，浏览器 6/6）**

错误/过期/复用验证码均 401，不建号，OTP 表无明文。`13804809001` 验证码登录复用自动建号账号并能看到订单；`13804809002` 首次验证码登录自动建号；用户名密码登录仍可用。匿名访问订单 API 401「请先登录」；他人 403「无权操作该订单」；本人 200。待支付可补址。缺址备货单发货 409 `ADDRESS_REQUIRED` 且无运单；本人补址后发货成功；发货后禁止再补址；他人补址 403。SEQ-AG07 无撕裂状态。四种线上支付均可到 `PAID`，重复支付 409「订单已支付，请勿重复支付」。已支付取消生成 1 条退款。物流查询返回运单号。

真实 Chrome：未登录打开 `permalink_url` 跳到登录页且默认手机号登录；机主验证码登录后看到缺址订单并完成补址；他人账号只看到「订单不存在或无权查看」；密码登录进入商品列表。

证据：[`json/ag-055-api-db-results.json`](./json/ag-055-api-db-results.json)、[`json/ag-055-browser-results.json`](./json/ag-055-browser-results.json)、[`screenshots/`](./screenshots/)

### 3.5 公网带密钥复测 — **探测 PASS，写链路 PASS（可清理路径）**

已使用用户提供的密钥，作为一次性环境变量执行：

```text
python3 scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 3
```

| 项 | 结果 |
| --- | --- |
| 退出码 | `0` |
| 通过项 | **19/19 PASS** |
| 公网实际阶段 | **`AGENT_RELEASE_STAGE=3`** |
| 发现文档 | `product_feed`、`carts`、`checkout_sessions` 已开放；`merchant_agent` 为空 |
| 协议 | `acp`，支持 `2026-11-19` |
| Feed | 带密钥 200，`total=13`；首图 HTTPS 且匿名可读 |

探测原文：[`logs/public-stage3-probe.txt`](./logs/public-stage3-probe.txt)

公网结算写链路（商品 `#13 手账本套装`，单价 3500 分，库存 90）：

| 检查 | 结果 |
| --- | --- |
| 无密钥 `POST /checkout_sessions` | 401 `UNAUTHORIZED` |
| 创建会话 | 201 `in_progress`，合计 3500 分 |
| 同键重放 | 201 且 `Idempotent-Replayed: true`，同一会话 ID |
| GET 会话 | 200，与创建结果一致 |
| 公开预览 `GET /api/checkout-previews/{id}` | 200，`data` 仅含 `id/status/currency/line_items/totals`，`Cache-Control: no-store`，无买家手机号 |
| 更新会话 | 200，仍为 `in_progress` |
| 不存在会话 | 404 `SESSION_NOT_FOUND` |
| 取消会话 | 200 `canceled`；再次取消 405 `SESSION_NOT_CANCELABLE` |
| 库存 | 创建/更新/取消前后均为 `90`，未扣减、未预占 |
| 真浏览器 | 进行中结算页、取消后「未生成订单」、登录页手机号验证码页签均可见 |

第一次预览断言失败，是因为脚本按 ACP 裸对象读取，而公开预览实际返回 Web 包装 `{code,data,message}`。复测读取 `data` 后通过。这是验收脚本问题，**不记产品缺陷**。

本轮创建的两个公网会话均已取消：

- `cs_b0a4a9c4e6b14651b9b335af0595d465`
- `cs_16f360e148b94ba0b7ff9a1b3b6f7516`

公网 `complete` **未执行**。完成结算会扣减线上库存并自动建号；R2 无法读取公网短信箱中的验证码，也就无法登录新账号取消待支付订单。按「测完尽量取消或清理本次测试会话」和「不要改线上无关数据」，本轮只做到可完整清理的创建/查询/更新/取消。

证据：[`json/public-stage3-write-path.json`](./json/public-stage3-write-path.json)、[`json/public-stage3-preview-live.json`](./json/public-stage3-preview-live.json)、[`json/public-stage3-browser.json`](./json/public-stage3-browser.json)

### 3.6 平台登记收口核验 — **截图 PASS**

R2 已打开项目库两份同内容截图并目视核验：

- `/cursor/stores/bc-214c7f33-3811-4d54-8390-dc60fec7e51f/uploads/e02-platform-stage3-connect.jpg`
- `/cursor/stores/bc-214c7f33-3811-4d54-8390-dc60fec7e51f/media/stage3-acceptance/12-platform-stage3-connect.jpg`

两份文件字节一致（392593 字节，SHA-256 `e3c6b25f0f1fdba31885472b73b51cd2eafa268208128dc725d2967ec0b74796`）。脱敏原图已入库：[`screenshots/12-platform-stage3-connect.jpg`](./screenshots/12-platform-stage3-connect.jpg)。

目视结果：

| 检查 | 结果 |
| --- | --- |
| 小组编号 / 商城名称 | `group-11` / `小组11-OxStore` |
| 商品 feed | **PASS**。`https://oxstore.orionwen.cn/api/agent/feed` 通，首个商品 `id=1`，`price=429900` 分，含图片 |
| 购物车 carts | **PASS**。`https://oxstore.orionwen.cn/carts` 通，创建购物车 `cart_96d66780582f4f5eb0adb80795a09f0b`，含 1 项商品 |
| 结算 checkout | **PASS**。`https://oxstore.orionwen.cn/checkout_sessions` 通，创建结算会话 `cs_4756bc3139a84d29b60edb60e52463d8`，含 1 项商品 |
| 鉴权 | **PASS**。不带 key 的请求被拒，返回 `HTTP 401` |
| 提交接入 | 页面写着 **「接入已更新！你的商城信息已刷新。」** |
| 商家智能体地址 / 能力标签 | 留空，符合阶段 3 |
| API Key | 输入框被涂抹遮挡，看不到可读字符。JPEG 字节扫描未发现 64 位十六进制密钥 |

按 V30，平台「测试连接」只验证可达性和响应格式，不建真实订单、不扣库存。截图里的结算会话属于测试连接产物，不能代替完整下单演示。

独立公网旁证（无需商户密钥）：

| 检查 | 结果 |
| --- | --- |
| `GET /api/checkout-previews/cs_4756bc3139a84d29b60edb60e52463d8` | 200。商品 `id=1`「轻薄笔记本电脑 14 英寸」，单价 429900 分，数量 1，合计 429900 分。当前状态 `canceled` |
| 真浏览器打开 `/agent/checkout/cs_4756bc3139a84d29b60edb60e52463d8` | 显示已取消，并提示「该结算会话已取消，未生成订单。」见 [`screenshots/11-public-platform-session-preview.png`](./screenshots/11-public-platform-session-preview.png) |
| `GET /api/cart-previews/cart_96d66780582f4f5eb0adb80795a09f0b` | 404 `CART_NOT_FOUND`。已取消购物车也会 404。平台截图已单独证明建车成功 |

旁证与截图一致：平台测试连接创建过该结算会话，当前已取消，未生成订单。

证据：[`json/platform-stage3-closeout-probe.json`](./json/platform-stage3-closeout-probe.json)

### 3.7 AG-062 / G3 收口 — **BLOCKED**

| 门禁条件 | 本轮结果 |
| --- | --- |
| 公网 `AGENT_RELEASE_STAGE=3`，发现文档开放 `checkout_sessions`，并与平台登记表、Nginx 路由一致 | **PASS**。带密钥发现文档开放 `checkout_sessions`，`merchant_agent` 为空；平台登记地址与公网一致 |
| 课程公共平台完整演示：查商品 → 加购 → 创建/更新结算 → 采集手机号与地址 → `complete` → 生成待支付订单 | **未完成**。平台测试连接只创建并随后取消了结算会话，未生成订单。R2 公网写链路做到创建/查询/更新/取消，**未执行公网 `complete`** |
| 本地 10 线程幂等、缺货回滚、手机号归属、Web 登录、permalink 支付、缺址拒发与补址、24h 超时、挑战 C | 本地 AG-050 / AG-054 / AG-055 已跑通 |
| `check_agent_public.py --expect-stage 3` | **19/19 PASS**，退出码 0 |
| 课程平台登记 / 测试连接 / 提交接入截图 | **PASS**。feed / carts / checkout / 鉴权通过，接入已更新，API Key 已遮挡 |
| 因此 G3 | **BLOCKED**。唯一缺口是公网 `complete` 及由此生成的待支付订单 |

课程收口把公网完整下单写成强制项：

1. `execution/AG062.md` 退出条件 2 要求课程公共平台完整演示走到 `complete` 并生成待支付订单。
2. SRS V30 规定测试连接不建真实订单、不扣库存，并要求另做真实下单与 Web 回归。
3. `runbook.md` 阶段 3 公网核对要求用测试手机号走结算 → `permalink_url` → 验证码登录 → 支付 → 补址。
4. 配置经理记录 `G3-status-and-stage4-unlock.md` 写明平台须走完查商品 → 加购 → 结算 → 生成订单。

本地 AG-054 / AG-055 已经覆盖 complete、待支付订单、Web 登录、支付和补址。这些结果证明候选代码具备完整链路能力。它们发生在隔离测试库上，不能代替公网 `complete`。公网 `complete` 会扣减线上库存并自动建号；R2 无法读取公网短信箱，也就无法登录新账号清理待支付订单。在课程规则要求必须做公网完整下单的前提下，G3 保持阻断。

---

## 四、缺陷

本轮本地验收与公网复测 **0 Blocker / 0 Critical / 0 Major / 0 新开 DEF**。未隐瞒失败：

1. 第一次测试库排序规则不一致导致支付 500，已通过重建测试库排除，不记产品缺陷。
2. 公网预览第一次断言失败，是验收脚本未解开 `{code,data,message}` 包装；复测通过，不记产品缺陷。

---

## 五、未完成项

1. **唯一缺口：公网 `complete` 未执行。** 需要在公网对结算会话执行 `complete`，生成待支付订单，再用可回收的测试买家完成 `permalink_url` → 验证码登录 → 支付 → 补址，并清理本次测试订单与库存。本地 AG-054 / AG-055 已覆盖同一条链路，但不能代替公网实测。
2. 平台截图核验、公网阶段 3、探测 19/19、可清理写链路、本地 AG-050 / AG-053 / AG-054 / AG-055 均已通过。上述唯一缺口关闭前，**G3 / AG-062 保持未通过**。
