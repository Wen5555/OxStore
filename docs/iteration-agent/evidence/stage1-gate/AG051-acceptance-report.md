# AG-051 阶段 1 验收报告（V10 数据库升级幂等、多变体/定制商品、全量 Feed 与前端 UI）

- **对应任务**：`AG-051`（归属阶段 1 / 门禁 `G1`）
- **被测代码基准 SHA**：`28eb2c5ae2dcc6ee7e7104a234b289091268a445`
- **执行人**：R2（`YanPeng240607`）
- **执行时间**：`2026-12-21 10:35 ~ 11:45 CST (UTC+8)`
- **被测实例**：
  - 后端：`http://127.0.0.1:8080`（`AGENT_RELEASE_STAGE=1`，`TZ=Asia/Shanghai`）
  - 数据库：MySQL `8.0.46-0ubuntu0.24.04.6`（独立测试库 `oxstore_ag048_local`）
  - 前端：`http://127.0.0.1:5173`（真实 Chrome 147 Playwright 无头浏览器）

---

## 一、执行总览

### 1.1 测试夹具与环境基线
- 通过 `prepare_fixtures.py` 在独立测试库 `oxstore_ag048_local` 构建全部 8 个标准夹具商品（`P-STD-10` id=1、`P-VAR-BLK` id=2、`P-VAR-WHT` id=3、`P-LOW-2` id=4、`P-ZERO` id=5、`P-OFF-M` id=6、`P-CUSTOM` id=7、`P-NOIMG` id=8），并通过卖家 Web API `POST /api/admin/auctions` 新建真实拍卖品 `P-AUC`（product_id=10, auction_id=1）。
- 验证 `verify_api_db.py` 返回 `ok=true`（见 [`json/verify-api-db.json`](./json/verify-api-db.json)），并将测试用金丝雀商品（id=9）置为下架以保持 Feed 集合纯净。
- 真实 MySQL 8.0.46 执行 `scripts/verify_agent_v10_database.py`：**24/24 PASS**（见 [`json/v10-db-verify.json`](./json/v10-db-verify.json)），覆盖旧库升级、全表列类型与约束、`uk_product_sku` 唯一索引、`agent_carts`/`agent_cart_items`/`agent_idempotency_records` 建表、重复执行升级脚本幂等无报错。

### 1.2 用例执行统计（共 15 条 + 2 个前端页面专项实测）
- **PASS（本地真实 API + DB）**：**14 条**
- **FAIL**：**0 条**
- **BLOCKED**：**1 条**（`PB-AG03-AC3-NEG`，依赖阶段 2/3 `POST /carts` 与 `POST /checkout_sessions` 真实下单校验端点）
- **前端真实 Chrome UI 实测**：`AgentFeedPage`（`/agent`）**PASS（10/10 断言）**、`ProductEditPage`（`/admin/products/1/edit`）**PASS（5/5 断言）**

---

## 二、逐用例验收结果明细

| 用例编号 | 验收场景 | 状态 | 断言数 | 证据文件 / 说明 |
|---|---|---|---:|---|
| `PB-AG03-AC1-POS` | 同款多变体独立建行、全局唯一 ID/SKU、扁平属性与 Web 展示 | **PASS** | 4/4 | [`json/PB-AG03-AC1-POS.json`](./json/PB-AG03-AC1-POS.json)。`P-VAR-BLK`(id=2) 与 `P-VAR-WHT`(id=3) 同 `spu_code=AG048-SPU-CUP02`、独立 SKU/价格/属性，Feed 与 Web 商品列表均独立返回 |
| `PB-AG03-AC1-NEG` | 重复 SKU 与空白 SKU 提交被服务端 4xx 拒绝、DB 无重复 | **PASS** | 4/4 | [`json/PB-AG03-AC1-NEG.json`](./json/PB-AG03-AC1-NEG.json)。重复 SKU 返 `400`、空白 SKU 返 `400`，均无 500，MySQL 按 SKU 分组重复数为 0 |
| `PB-AG03-AC2-PERSIST` | V10 数据库升级与重复执行幂等（真实 MySQL 8.0.46） | **PASS** | 24/24 | [`json/PB-AG03-AC2-PERSIST.json`](./json/PB-AG03-AC2-PERSIST.json) & [`json/v10-db-verify.json`](./json/v10-db-verify.json)。`verify_agent_v10_database.py` 全部 24 项检查通过 |
| `PB-AG03-AC2-POS` | 卖家更新商品扁平属性落库、`updated_at` 推进、Feed 一致与 Web 加购回归 | **PASS** | 6/6 | [`json/PB-AG03-AC2-POS.json`](./json/PB-AG03-AC2-POS.json)。通过 `PUT /api/admin/products/1` 更新并还原 `attributes`，确认 DB 与 Feed 同步更新，且 Web `GET /api/products/1`、`POST /api/me/cart/items` 均 200 无回归 |
| `PB-AG03-AC2-NEG` | 嵌套对象 / 数组非法 `attributes` 拒绝 | **PASS** | 3/3 | [`json/PB-AG03-AC2-NEG.json`](./json/PB-AG03-AC2-NEG.json)。嵌套 JSON 与数组属性均返 `400`，MySQL 原属性值未被污染 |
| `PB-AG03-AC3-POS` | 定制商品 `P-CUSTOM` 进 Feed 且附带清晰回 Web 端说明 | **PASS** | 3/3 | [`json/PB-AG03-AC3-POS.json`](./json/PB-AG03-AC3-POS.json)。Feed 中 id=7 的 `attributes.customization` 明确包含「需回 Web 端下单」，且同 SPU 仅 1 行无伪造自由参数变体 |
| `PB-AG03-AC3-NEG` | 向 `POST /carts` / `POST /checkout_sessions` 传入定制商品被 400 拒绝 | **BLOCKED** | — | 依赖阶段 2/3 真实 Cart/Checkout 业务 Controller，将在阶段 2/3 开放后补测 |
| `PB-AG04-AC1-POS` | `GET /api/agent/feed` 默认分页、连续翻页无重漏、`size=100` 与 ID 升序 | **PASS** | 5/5 | [`json/PB-AG04-AC1-POS.json`](./json/PB-AG04-AC1-POS.json)。默认 `page=1, size=50`，`size=2` 连续 3 页拼接严格等于全量 6 条且与 MySQL `ORDER BY id ASC` 100% 一致，`size=100` 返 200 |
| `PB-AG04-AC1-NEG` | 非法分页参数（`page=0/-1/abc`、`size=0/-5/101/xyz`）返 `400 INVALID_PARAMS` | **PASS** | 7/7 | [`json/PB-AG04-AC1-NEG.json`](./json/PB-AG04-AC1-NEG.json)。全部 7 组返 `400`，错误体为四字段且 `param` 精确指向 `$.query.page` 或 `$.query.size` |
| `PB-AG04-AC1-BND` | 超页码 `page=9999&size=50` 返回空数组与真实 `total` | **PASS** | 4/4 | [`json/PB-AG04-AC1-BND.json`](./json/PB-AG04-AC1-BND.json)。`HTTP 200`，`products: []`，`total: 6`，`page: 9999`，`size: 50` |
| `PB-AG04-AC2-POS` | Feed 过滤规则（含在售有库存含定制，严排售罄/下架/拍卖） | **PASS** | 2/2 | [`json/PB-AG04-AC2-POS.json`](./json/PB-AG04-AC2-POS.json)。Feed 精确返回 `[1, 2, 3, 4, 7, 8]`，严格排除 `P-ZERO`(5)、`P-OFF-M`(6)、`P-AUC`(10) |
| `PB-AG04-AC2-PERSIST` | `REG-A-01` 拍卖品排除且既有 Web 拍卖详情与出价零回归 | **PASS（阶段 1 范围）** | 3/3 | [`json/PB-AG04-AC2-PERSIST.json`](./json/PB-AG04-AC2-PERSIST.json)。Feed 排除 `P-AUC`，买家 `GET /api/auctions/1` 与 `POST /api/auctions/1/bids` 均 200 正常出价；传入 Cart/Checkout 子步骤待阶段 2/3 复验 |
| `PB-AG04-AC3-POS` | 整数分价格、去 HTML 描述、图片可匿名访问、ISO 8601 UTC 时间精度 | **PASS（本地）** | 7/7 | [`json/PB-AG04-AC3-POS.json`](./json/PB-AG04-AC3-POS.json)。`price_cents=1250`（整型）、`stock=10`、描述已剥离 `<b>`/`<script>` 标签、`images[0]` 匿名 GET 返 `200 image/png`、`updated_at` 带 `Z` 且与 DB UTC 时间偏差 < 1s；公网 `https://` 外网直达留待公网复验 |
| `PB-AG04-AC3-BND` | 无图无属性空描述商品（`P-NOIMG`）可选字段合规零 `null` | **PASS** | 5/5 | [`json/PB-AG04-AC3-BND.json`](./json/PB-AG04-AC3-BND.json)。`price_cents=999`、`images: []`、`attributes: {}`、`description: ""`，无任何 `null` 键 |
| `PB-AG04-AC4-POS` | 售罄触发 `OFFLINE`/`AUTO_ZERO` 后立即从 Feed 排除，恢复后复原 | **PASS（本地）** | 5/5 | [`json/PB-AG04-AC4-POS.json`](./json/PB-AG04-AC4-POS.json)。将 `P-LOW-2`(id=4) 库存置 0 → MySQL 自动切换 `status='OFFLINE', offline_reason='AUTO_ZERO'` → Feed `total` 从 6 降至 5 且不再含 id=4；恢复库存 2 后重新出现在 Feed；平台同步视图核对待 `AG-060` |

---

## 三、前端真实浏览器（Chrome 147 Playwright）UI 验收

证据 JSON：[`json/ui-verification.json`](./json/ui-verification.json)。

### 3.1 `AgentFeedPage`（实际路由 `/agent`，`AG-025`）—— **PASS（10/10 断言）**
- 截图：[`screenshots/ag051-agent-feed-page.png`](./screenshots/ag051-agent-feed-page.png)
- 实测要点：
  - 页面经 `/api/products/agent-feed` 拉取全部 6 个在售有库存一口价商品，分转元金额格式正确（`¥12.50`、`¥59.90`、`¥69.90`、`¥33.30`、`¥199.00`、`¥9.99`）。
  - 每个商品正确展示 `SKU`、类目、扁平属性 `Tag` 与库存数；`P-CUSTOM` 额外渲染金色「`需回 Web 端下单`」标签；`P-NOIMG` 无图无报错；已售罄 `P-ZERO`、手动下架 `P-OFF-M` 与拍卖品 `P-AUC` 均未出现。
  - 点击商品卡片「查看商品详情」正常跳转至 `/products/1`。
- **附注（非阻断 UI 细节与路由提示）**：
  1. 路由核对：前端路由实际为 `/agent`（`frontend/src/App.tsx`），而早期设计草稿/用例注记中曾提及 `/buyer/agent-feed`，建议文档统一口径。
  2. 轻微样式观察（Trivial，不阻断 `AG-051`）：在 230px 卡片宽度下，`P-CUSTOM` 较长的 `customization` 属性 Tag（`customization: 支持激光刻字（限12字），需回 Web 端下单`）向右轻微溢出卡片边框，建议后续 R3 为属性 Tag 增加 `max-width: 100%; overflow: hidden; text-overflow: ellipsis` 或换行样式。

### 3.2 `ProductEditPage`（`/admin/products/1/edit`，`AG-036`）—— **PASS（5/5 断言）**
- 截图：[`screenshots/ag051-product-edit-page.png`](./screenshots/ag051-product-edit-page.png)
- 实测要点：
  - 卖家登录后页面正确回显库存 `10`、二级类目 `数码电器 / 手机数码`、`SKU = AG048-SKU-STD10`、`SPU 编码 = AG048-SPU-MUG01`、3 条单值商品属性（`material`、`capacity`、`color`）与 `自由定制品` 开关（`标准商品`）。
  - 底部「`Agent+ 目录预览`」卡片实时渲染符合契约的 JSON 预览对象（含 `id`、`sku`、`spu_code`、`attributes`、`requires_customization`）。

---

## 四、AG-051 验收结论

- **本地阶段 1 核心能力**：数据库 V10 升级与幂等（24/24）、商品/变体/属性/定制规则、全量 Feed 分页/过滤/格式化/售罄同步，以及 `AgentFeedPage` & `ProductEditPage` 真实浏览器实测全部 **PASS（14/14 本地用例 + 2/2 前端页）**。
- **未覆盖与待补测项**：
  1. `PB-AG03-AC3-NEG`（定制商品传入 Cart/Checkout 返 400）及 `PB-AG04-AC2-PERSIST` 的 Cart/Checkout 子步骤属跨阶段依赖，需在阶段 2/3 开放写端点后补测。
  2. `PB-AG04-AC3-POS` 的公网 `https://` 图片外网直达与 `PB-AG04-AC4-POS` 的课程平台同步视图核对，需随公网 HTTPS 部署完成并在 `AG-060` 复验。
