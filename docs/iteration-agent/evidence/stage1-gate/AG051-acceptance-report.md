# AG-051 阶段 1 验收报告（V10 数据库升级幂等、多变体/定制商品、全量 Feed 与前端 UI）

- **对应任务**：`AG-051`（归属阶段 1 / 门禁 `G1`）
- **初测代码基准 SHA**：`28eb2c5ae2dcc6ee7e7104a234b289091268a445`（`2026-12-21 10:35 ~ 11:45 CST (UTC+8)`）
- **复测代码基准 SHA**：`1e5bdbc50cfed87f24f3e5a82fe3ee0a6f1be1dd`（`2026-12-21 21:52 ~ 22:02 CST (UTC+8)`，分支 `agent/stage1-retest`，已合入 PR #66～#71）
- **执行人**：R2（`YanPeng240607`）
- **被测实例**：
  - 本地后端：`http://127.0.0.1:8080`（`AGENT_RELEASE_STAGE=1`，`TZ=Asia/Shanghai`）
  - 本地数据库：MySQL `8.0.46-0ubuntu0.24.04.6`（独立测试库 `oxstore_ag048_local`）
  - 本地前端：`http://127.0.0.1:5173`（真实 Chrome 无头浏览器 Playwright）
  - 线上公网只读探测目标：`https://oxstore.orionwen.cn`

---

## 一、执行总览（复测更新）

### 1.1 测试夹具与环境基线
- 独立测试库 `oxstore_ag048_local` 保留全部 8 个标准夹具商品（`P-STD-10` id=1、`P-VAR-BLK` id=2、`P-VAR-WHT` id=3、`P-LOW-2` id=4、`P-ZERO` id=5、`P-OFF-M` id=6、`P-CUSTOM` id=7、`P-NOIMG` id=8）及真实拍卖品 `P-AUC`（product_id=10, auction_id=1）；金丝雀商品（id=9）保持下架，在售 Feed 集合严格为 6 条。
- 复测基线 `1e5bdbc` 下真实 MySQL 8.0.46 重跑 `scripts/verify_agent_v10_database.py`：**24/24 PASS**（[`json/v10-db-verify.json`](./json/v10-db-verify.json)）；后端 `./mvnw test` **241/241 PASS**（含 `ProductServiceImplCatalogTest` 4/4 PASS）；`self_review.py` 输出 **`PASS_STATIC_REVIEW`**。

### 1.2 用例执行统计（共 15 条 + 并发 SKU 专项 + 2 个前端页面实测）
- **PASS（本地真实 API + DB）**：**14 条**
- **FAIL**：**0 条**
- **BLOCKED**：**1 条**（`PB-AG03-AC3-NEG`，依赖阶段 2/3 真实 `POST /carts` / `POST /checkout_sessions` 写端点）
- **复测新增专项**：`AG-036` 并发 SKU 冲突修复（PR #71）真实多线程压测 **PASS**；`https://oxstore.orionwen.cn` 公开 Feed 与公网图片匿名直达 **PASS**
- **前端真实 Chrome UI 实测**：`AgentFeedPage`（`/agent`）**PASS**、`ProductEditPage`（`/admin/products/1/edit`）**PASS**

---

## 二、逐用例验收结果明细

| 用例编号 | 验收场景 | 状态 | 断言数 | 证据文件 / 说明 |
|---|---|---|---:|---|
| `PB-AG03-AC1-POS` | 同款多变体独立建行、全局唯一 ID/SKU、扁平属性与 Web 展示 | **PASS** | 4/4 | [`json/PB-AG03-AC1-POS.json`](./json/PB-AG03-AC1-POS.json) |
| `PB-AG03-AC1-NEG` | 重复 SKU、空白 SKU 拒绝与**双卖家并发写同一 SKU 返 409（PR #71 复测）** | **PASS** | 4/4 + 6 轮并发压测全通 | [`json/PB-AG03-AC1-NEG.json`](./json/PB-AG03-AC1-NEG.json)、[`json/retest-api-results.json`](./json/retest-api-results.json)。复测 5 轮 2 线程并发全部返 `1×200 + 1×409`（`0×500`），1 轮 8 线程并发返 `1×200 + 3×409 + 4×400`（`0×500`），MySQL 严格仅 1 条记录，409 文案为 `SKU 已被其他商品使用，请刷新后换一个唯一 SKU。` |
| `PB-AG03-AC2-PERSIST` | V10 数据库升级与重复执行幂等（真实 MySQL 8.0.46） | **PASS** | 24/24（复测重跑通过） | [`json/PB-AG03-AC2-PERSIST.json`](./json/PB-AG03-AC2-PERSIST.json)、[`json/v10-db-verify.json`](./json/v10-db-verify.json) |
| `PB-AG03-AC2-POS` | 卖家更新商品扁平属性落库、`updated_at` 推进、Feed 一致与 Web 加购回归 | **PASS** | 6/6 | [`json/PB-AG03-AC2-POS.json`](./json/PB-AG03-AC2-POS.json) |
| `PB-AG03-AC2-NEG` | 嵌套对象 / 数组非法 `attributes` 拒绝 | **PASS** | 3/3 | [`json/PB-AG03-AC2-NEG.json`](./json/PB-AG03-AC2-NEG.json) |
| `PB-AG03-AC3-POS` | 定制商品 `P-CUSTOM` 进 Feed 且附带清晰回 Web 端说明 | **PASS** | 3/3 | [`json/PB-AG03-AC3-POS.json`](./json/PB-AG03-AC3-POS.json) |
| `PB-AG03-AC3-NEG` | 向 `POST /carts` / `POST /checkout_sessions` 传入定制商品被 400 拒绝 | **BLOCKED** | — | 跨阶段用例，依赖阶段 2/3 真实 Cart/Checkout Controller |
| `PB-AG04-AC1-POS` | `GET /api/agent/feed` 默认分页、连续翻页无重漏、`size=100` 与 ID 升序 | **PASS** | 5/5 + 复测回归通过 | [`json/PB-AG04-AC1-POS.json`](./json/PB-AG04-AC1-POS.json)、[`json/retest-api-results.json`](./json/retest-api-results.json) |
| `PB-AG04-AC1-NEG` | 非法分页参数（`page=0/-1/abc`、`size=0/-5/101/xyz`）返 `400 INVALID_PARAMS` | **PASS** | 7/7 | [`json/PB-AG04-AC1-NEG.json`](./json/PB-AG04-AC1-NEG.json) |
| `PB-AG04-AC1-BND` | 超页码 `page=9999&size=50` 返回空数组与真实 `total` | **PASS** | 4/4 | [`json/PB-AG04-AC1-BND.json`](./json/PB-AG04-AC1-BND.json) |
| `PB-AG04-AC2-POS` | Feed 过滤规则（含在售有库存含定制，严排售罄/下架/拍卖） | **PASS** | 2/2 | [`json/PB-AG04-AC2-POS.json`](./json/PB-AG04-AC2-POS.json) |
| `PB-AG04-AC2-PERSIST` | `REG-A-01` 拍卖品排除且既有 Web 拍卖详情与出价零回归 | **PASS（阶段 1 范围）** | 3/3 | [`json/PB-AG04-AC2-PERSIST.json`](./json/PB-AG04-AC2-PERSIST.json)；传入 Cart/Checkout 子步骤待阶段 2/3 复验 |
| `PB-AG04-AC3-POS` | 整数分价格、去 HTML 描述、图片可匿名访问、ISO 8601 UTC 时间精度与**公网 `https://` 图片直达（复测补齐）** | **PASS（本地 + 公网公开探测）** | 7/7 + 线上公网通过 | [`json/PB-AG04-AC3-POS.json`](./json/PB-AG04-AC3-POS.json)、[`json/retest-public-probe.json`](./json/retest-public-probe.json)。线上实测 `https://oxstore.orionwen.cn/api/products/agent-feed?page=1&size=3` 返回整数分 `429900` 与 `https://oxstore.orionwen.cn/api/images/...png`，匿名 GET 图片返回 `200 image/png`（`1069` bytes） |
| `PB-AG04-AC3-BND` | 无图无属性空描述商品（`P-NOIMG`）可选字段合规零 `null` | **PASS** | 5/5 | [`json/PB-AG04-AC3-BND.json`](./json/PB-AG04-AC3-BND.json) |
| `PB-AG04-AC4-POS` | 售罄触发 `OFFLINE`/`AUTO_ZERO` 后立即从 Feed 排除，恢复后复原 | **PASS** | 5/5 + 平台接入通过 | [`json/PB-AG04-AC4-POS.json`](./json/PB-AG04-AC4-POS.json)、[`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)。课程平台 `merchant.html` 已完成阶段 1 登记与测试连接（feed 通过：首个商品 `id=1`、`price=429900` 分、含图片；提示「接入成功」）；注：未另附独立平台商品同步视图截图，以本截图中的 feed 通过结果与接入成功为准 |

---

## 三、前端真实浏览器（Chrome Playwright）UI 验收与复测

初测证据：[`json/ui-verification.json`](./json/ui-verification.json)；复测证据：[`json/retest-ui-results.json`](./json/retest-ui-results.json)。

### 3.1 `AgentFeedPage`（路由 `/agent`，`AG-025`）—— **PASS**
- 初测截图：[`screenshots/ag051-agent-feed-page.png`](./screenshots/ag051-agent-feed-page.png)
- 复测截图（PR #67 合入后）：[`screenshots/retest-agent-feed-page.png`](./screenshots/retest-agent-feed-page.png)
- 复测核对结论：
  - **`OPT-AG-002`（PASS）**：`PB-AG03.md`（1 处）与 `PB-AG04.md`（3 处）已通过 PR #67 统一为 `/agent`，真实浏览器访问 `/agent` 正常渲染全部 6 个在售有库存夹具商品、排除售罄/下架/拍卖，无 JS 运行时错误。
  - **`OPT-AG-001`（Trivial 非阻塞观察）**：PR #67 仅给第 127 行金色短标签 `需回 Web 端下单` 添加了 `white-space: normal; max-width: 100%`；复测 DOM 测量显示第 122 行的商品属性标签 `customization：支持激光刻字（限12字），需回 Web 端下单`（宽 `344px`）仍为 `white-space: nowrap`，超出 `288px` 卡片右边界 **`+81.4px`**（详见 [`defects.md`](./defects.md)）。不阻断 `AG-051` 与 G1。

### 3.2 `ProductEditPage`（`/admin/products/1/edit`，`AG-036`）—— **PASS（回归通过）**
- 初测截图：[`screenshots/ag051-product-edit-page.png`](./screenshots/ag051-product-edit-page.png)
- 复测回归截图：[`screenshots/retest-admin-product-edit.png`](./screenshots/retest-admin-product-edit.png)
- 实测确认在 PR #68 / #71 合入后，`ProductEditPage` 库存、类目、SKU/SPU、扁平属性、定制开关与底部「`Agent+ 目录预览`」JSON 全部正常，0 console error / 0 page error。

---

## 四、AG-051 验收结论（G1 收口更新）

- **阶段 1 本地 + 公网 + 平台接入能力**：V10 数据库升级幂等（24/24）、商品/变体/属性/定制模型、`AG-036` 并发 SKU 409、全量 Feed 分页/过滤/格式化/售罄同步、公网带密钥 16/16 探测与 `https://` 图片直达（`200 image/png`）、`AgentFeedPage` & `ProductEditPage` 真实浏览器实测，以及课程平台 `merchant.html` 阶段 1 feed 探测与接入成功核验（[`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)，未另附独立商品同步视图，以本截图为准）**全部 PASS**。
- **剩余跨阶段项（不阻断 G1）**：`PB-AG03-AC3-NEG`（定制商品传入 Cart/Checkout 返 400）及 `PB-AG04-AC2-PERSIST` 的 Cart/Checkout 子步骤归属阶段 2/3 执行。
