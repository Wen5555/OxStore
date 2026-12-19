# PB-AG04 · AG-048 可执行用例（商品 Feed 分页同步）

> 所属阶段：**阶段 1** · 关联门禁：**G1 / AG-060** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG04-AC1-POS · Feed 默认分页 1/50、上限 100、按 ID 稳定排序且无额外搜索过滤

- AC：`PB-AG04-AC1` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / 4.2` · 验收场景：`V20` · 组内决策：`D-U13 / D-U14` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-VAR-BLK, P-VAR-WHT, P-LOW-2, P-CUSTOM, P-NOIMG
- 页面/入口：/buyer/agent-feed
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`GET /api/agent/feed` 仅 `page/size` 分页，默认 1/50，size 上限 100，无关键词搜索和额外过滤。按 ID 稳定排序。本组非法参数返 400，超末页返 200、`products: []` 和真实 `total/page/size`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 缺省参数拉取
HTTP `GET` `/api/agent/feed`（不传 `page`/`size`）。
- 断言：HTTP `200`，响应含 `products`、`total`、`page == 1`、`size == 50`；`products` 按商品 `id` 严格升序稳定排列。

#### 步骤 2 · 自定义分页与上限 100
分别调用 `GET /api/agent/feed?page=1&size=2`、`page=2&size=2` 与 `page=1&size=100`。
- 断言：第 1 页与第 2 页无重复/漏项，连续拼接顺序与 DB `ORDER BY id ASC` 一致；`size=100` 返回 `200`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, name, price, stock FROM product WHERE status='ONLINE' AND selling_mode='FIXED_PRICE' AND CAST(stock AS UNSIGNED) > 0 ORDER BY id ASC;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-POS`
- 证据写入：`runs/PB-AG04-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC1-NEG · Feed 非法 page / size 参数返回 400 INVALID_PARAMS

- AC：`PB-AG04-AC1` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`NEG` · 状态：**待执行**
- SRS：`4.2 / D-U14` · 验收场景：`V20` · 组内决策：`D-U14` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

`GET /api/agent/feed` 仅 `page/size` 分页，默认 1/50，size 上限 100，无关键词搜索和额外过滤。按 ID 稳定排序。本组非法参数返 400，超末页返 200、`products: []` 和真实 `total/page/size`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 非法分页参数矩阵
依次调用 HTTP `GET` `/api/agent/feed`：`page=0`、`page=-1`、`page=abc`、`size=0`、`size=-5`、`size=101`、`size=xyz`。
- 断言：均返回 HTTP `400`，`type="invalid_request"`、`code="INVALID_PARAMS"`，`param` 对应 `page` 或 `size`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
-- 只读接口，无 DB 变更
SELECT COUNT(*) AS cnt FROM product WHERE name LIKE 'AG048-%';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-NEG`
- 证据写入：`runs/PB-AG04-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC1-BND · Feed 超末页返回 200、products: [] 与真实 total/page/size

- AC：`PB-AG04-AC1` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`BND` · 状态：**待执行**
- SRS：`4.2 / D-U14` · 验收场景：`V20` · 组内决策：`D-U14` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：/buyer/agent-feed
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`GET /api/agent/feed` 仅 `page/size` 分页，默认 1/50，size 上限 100，无关键词搜索和额外过滤。按 ID 稳定排序。本组非法参数返 400，超末页返 200、`products: []` 和真实 `total/page/size`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 请求超出末页的页码
HTTP `GET` `/api/agent/feed?page=9999&size=50`。
- 断言：HTTP `200`，`products == []`，`page == 9999`，`size == 50`，`total` 等于 DB 符合条件的真实商品总数。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS real_total FROM product WHERE status='ONLINE' AND selling_mode='FIXED_PRICE' AND stock <> '0';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC1-BND`
- 证据写入：`runs/PB-AG04-AC1-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC2-POS · Feed 仅输出在售有库存一口价商品（含定制），严格排除售罄、手动下架与拍卖

- AC：`PB-AG04-AC2` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / D-U13` · 验收场景：`V20` · 组内决策：`D-U13` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-STD-10, P-CUSTOM, P-ZERO, P-OFF-M, P-AUC
- 页面/入口：/buyer/agent-feed
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

售罄可展示真实 `stock=0` 或排除；本组输出 `ONLINE` 且 `FIXED_PRICE` 且 `stock>0` 的商品，包括定制品，排除下架与拍卖商品。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 拉取全量 Feed 校验包含与排除集合
分页遍历 HTTP `GET` `/api/agent/feed?page=1&size=100` 收集全部商品 ID。
- 断言：包含 `P-STD-10`、`P-VAR-BLK`、`P-VAR-WHT`、`P-LOW-2`、`P-CUSTOM`、`P-NOIMG`；**绝不包含** `P-ZERO`（售罄）、`P-OFF-M`（手动下架）与 `P-AUC`（拍卖）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, name, selling_mode, status, offline_reason, stock FROM product WHERE name LIKE 'AG048-%' ORDER BY id;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC2-POS`
- 证据写入：`runs/PB-AG04-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC2-PERSIST · 拍卖商品防回归：与 Agent 共存且不进入 Feed / ACP Cart / Checkout（REG-A-01）

- AC：`PB-AG04-AC2` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`5.2 / REG-A-01` · 验收场景：`V20 / REG-A-01` · 组内决策：`D-U13 / D-U20` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-AUC, BUYER_EXISTING, SELLER
- 页面/入口：/products（拍卖详情与卖家后台）
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

售罄可展示真实 `stock=0` 或排除；本组输出 `ONLINE` 且 `FIXED_PRICE` 且 `stock>0` 的商品，包括定制品，排除下架与拍卖商品。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC2-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 确认拍卖被 ACP 全链路排除
拉取 `GET /api/agent/feed` 确认无 `P-AUC`；再尝试将 `P-AUC` 传入 `POST /carts` 与 `POST /checkout_sessions`。
- 断言：Feed 排除，Cart/Checkout 返回 `409 STOCK_NOT_ENOUGH`（或明确拒绝不可由 ACP 下单），`P-AUC` 库存与拍卖状态不变。

#### 步骤 2 · 回归既有拍卖出价与结拍收尾
核对既有 Web 拍卖详情页、出价接口 `/api/products/{id}/auction/bids`、SSE 推送及结拍成交/流拍流程。
- 断言：既有拍卖功能无任何回归。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, name, selling_mode, status, stock FROM product WHERE selling_mode = 'AUCTION' ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC2-PERSIST`
- 证据写入：`runs/PB-AG04-AC2-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC3-POS · Feed 金额整数分、去 HTML 描述、公网 HTTPS 图片、ISO 8601 UTC 时间标准化

- AC：`PB-AG04-AC3` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / 4.2` · 验收场景：`V20` · 组内决策：`D-U12 / D-U13` · 外部依赖：`E-03`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

价格精确转为整数分，库存真实非负，名称和描述真实、描述去 HTML，图片可从公网直接通过 HTTPS 访问，时间为 ISO 8601 UTC。可选字段无内容时本组采用空字符串、空数组或空对象。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC3-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 校验 P-STD-10 标准化字段
请求 HTTP `GET` `/api/agent/feed?page=1&size=50`，读取 `P-STD-10`：
- `id` 为字符串；`price === 1250`（整数类型，定点十进制转分无浮点误差）；`stock === 10`（非负整数）；
- `description` 已去除 `<p>`/`<strong>` 等 HTML 标签且无脚本；
- `images` 每项均为 `https://` 绝对地址且外网可直接 GET 返回 `200`；
- `created_at` 与 `updated_at` 均为 ISO 8601 UTC（`Z` 结尾）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, price, stock, description_html, attributes_json, published_at, updated_at FROM product WHERE sku = 'AG048-SKU-STD10';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC3-POS`
- 证据写入：`runs/PB-AG04-AC3-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC3-BND · Feed 无图/无属性/空描述商品可选字段不返 null（[] / {} / ""）与 9.99 精确分价

- AC：`PB-AG04-AC3` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`BND` · 状态：**待执行**
- SRS：`5.2 / 4.2` · 验收场景：`V20` · 组内决策：`D-U13` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-NOIMG
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

价格精确转为整数分，库存真实非负，名称和描述真实、描述去 HTML，图片可从公网直接通过 HTTPS 访问，时间为 ISO 8601 UTC。可选字段无内容时本组采用空字符串、空数组或空对象。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC3-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 校验 P-NOIMG 边界字段
请求 HTTP `GET` `/api/agent/feed?page=1&size=50`，定位 `P-NOIMG`（price 9.99、无图、空属性、空描述）：
- 断言：`price === 999`、`images` 严格为 `[]`、`attributes` 严格为 `{}`、`description` 为 `""`，任意可选字段均不得为 `null`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, price, stock, description_html, attributes_json FROM product WHERE sku = 'AG048-SKU-NOIMG';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC3-BND`
- 证据写入：`runs/PB-AG04-AC3-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG04-AC4-POS · 平台同步核对及商品售罄后再次拉取 Feed 自动排除

- AC：`PB-AG04-AC4` · PB：`PB-AG04` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / G10` · 验收场景：`V20 / V30` · 组内决策：`D-U13 / D-U19` · 外部依赖：`E-01`
- 实现任务：AG-000、AG-001、AG-006、AG-012、AG-019、AG-022、AG-023、AG-024、AG-025、AG-032、AG-033、AG-035、AG-038 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：SELLER, P-LOW-2
- 页面/入口：课程平台同步视图
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

核对平台同步后的 ID、名称、价格、库存和变体。商品售罄后再次拉取，本组不再返回该条。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC4-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 初始同步核对
请求 `GET /api/agent/feed` 确认包含 `P-LOW-2`（`price=3330`, `stock=2`），与 DB 完全一致。

#### 步骤 2 · 售罄后再次拉取排除
将 `P-LOW-2` 库存扣减/更新为 `0`（触发 `AUTO_ZERO` 下架），再次调用 HTTP `GET` `/api/agent/feed`。
- 断言：`P-LOW-2` 不再出现在 Feed 列表中，`total` 相应减 1。（测试后执行 reset 恢复 `stock=2`）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock, status, offline_reason FROM product WHERE sku = 'AG048-SKU-LOW2';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG04-AC4-POS`
- 证据写入：`runs/PB-AG04-AC4-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
