# PB-AG07 · AG-048 可执行用例（权威结算会话）

> 所属阶段：**阶段 3** · 关联门禁：**G3 / AG-062** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG07-AC1-POS · 省略 buyer 建会话 201 in_progress，全量更新 200 并保留未传 buyer 字段，GET 200

- AC：`PB-AG07-AC1` · PB：`PB-AG07` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.4` · 验收场景：`V23` · 组内决策：`D-U23 / D-U25 / D-U26` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-009、AG-012、AG-015、AG-018、AG-019、AG-022、AG-023、AG-024、AG-028、AG-033、AG-035 · 测试任务：AG-048、AG-053、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-VAR-BLK
- 页面/入口：/buyer/agent-checkout
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /checkout_sessions` 返 201 `in_progress`，`POST /checkout_sessions/{id}` 和 GET 查询返 200。允许省略 buyer，均不要求 `id/name/email/phone` 四项齐全。本组更新全量替换明细，未传的顾客字段沿用会话值。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 省略 buyer 创建会话
HTTP `POST` `/checkout_sessions`（带 UUID v4 `Idempotency-Key`），Body `{"line_items":[{"id":"${PID_P_STD_10}","quantity":1}]}`。
- 断言：HTTP `201`，`status == "in_progress"`；DB `agent_checkout_session.status == 'IN_PROGRESS'`、`total_cents == 1250`、`order_id IS NULL`。

#### 步骤 2 · 全量更新明细并补充部分 buyer
HTTP `POST` `/checkout_sessions/{id}`（新键），传入 `buyer: {"phone":"13804801001"}` 与 `line_items: [P-VAR-BLK × 2]`；随后再发一次仅传 `line_items: [P-STD-10 × 2]`（省略 `buyer`）。
- 断言：均返回 HTTP `200`，明细被全量替换，第二次更新后 `buyer.phone` 仍沿用 `13804801001`；`GET /checkout_sessions/{id}` 返回一致最新状态。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT public_id, merchant_id, status, currency, buyer_json, lines_json, total_cents, order_id FROM agent_checkout_session ORDER BY id DESC LIMIT 3;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC1-POS`
- 证据写入：`runs/PB-AG07-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG07-AC2-POS · 权威响应字段完整（分单位快照），创建与更新不扣/不预占库存

- AC：`PB-AG07-AC2` · PB：`PB-AG07` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.4` · 验收场景：`V23` · 组内决策：`D-U25 / D-U26` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-009、AG-012、AG-015、AG-018、AG-019、AG-022、AG-023、AG-024、AG-028、AG-033、AG-035 · 测试任务：AG-048、AG-053、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-VAR-BLK
- 页面/入口：/buyer/agent-checkout
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

明细非空、无重复、数量正整数，禁止自由定制；只读校验存在、可售及库存，保存单价快照。创建和更新不改库存、不预占。成功响应含 `id/status/currency/line_items/totals/messages/links`，明细使用 `unit_price/line_total`，金额单位分。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 核对权威响应结构与单价快照
创建含 `[P-STD-10 × 2, P-VAR-BLK × 1]` 的会话。
- 断言：响应必含 `id`、`status`、`currency: "CNY"`、`line_items`（每行含 `id/name/quantity/unit_price/line_total`，精确整数分 `1250`/`2500` 与 `5990`/`5990`）、`totals`（含 `label/amount`，总额 `8490`）、`messages`、`links`；DB `agent_checkout_session.lines_json` 固化行顺序与单价快照，`product.stock` 零变化，无 `reserved_stock`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock FROM product WHERE sku IN ('AG048-SKU-STD10','AG048-SKU-CUP-BLK');
SELECT public_id, lines_json, total_cents FROM agent_checkout_session ORDER BY id DESC LIMIT 1;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC2-POS`
- 证据写入：`runs/PB-AG07-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG07-AC2-NEG · Checkout 拒绝空明细、重复 ID、非正整数、定制品（400）、不存在（404）与缺货/下架（409）

- AC：`PB-AG07-AC2` · PB：`PB-AG07` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`4.4 / 5.1.2` · 验收场景：`V23` · 组内决策：`D-U24 / D-U25` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-009、AG-012、AG-015、AG-018、AG-019、AG-022、AG-023、AG-024、AG-028、AG-033、AG-035 · 测试任务：AG-048、AG-053、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-CUSTOM, P-OFF-M, P-LOW-2
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

明细非空、无重复、数量正整数，禁止自由定制；只读校验存在、可售及库存，保存单价快照。创建和更新不改库存、不预占。成功响应含 `id/status/currency/line_items/totals/messages/links`，明细使用 `unit_price/line_total`，金额单位分。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 异常输入逐项断言
分别向 `POST /checkout_sessions` 与 `POST /checkout_sessions/{id}` 发送：空数组、重复商品 ID、`quantity=0`、`P-CUSTOM`（400）；不存在商品 ID（`404 PRODUCT_NOT_FOUND`）；`P-OFF-M` 或 `P-LOW-2 × 9`（`409 STOCK_NOT_ENOUGH`）。
- 断言：状态码、`code`、`param`（含原始行下标）完全符合 `fixed-messages.md`，失败更新保留原会话明细不变。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS cnt FROM shop_order; -- 期望无新增订单
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC2-NEG`
- 证据写入：`runs/PB-AG07-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG07-AC3-NEG · 不存在会话返 404 SESSION_NOT_FOUND，终态更新返 405 INVALID_PARAMS

- AC：`PB-AG07-AC3` · PB：`PB-AG07` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.2 / 4.4` · 验收场景：`V23 / V25` · 组内决策：`D-U06 / D-U26` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-009、AG-012、AG-015、AG-018、AG-019、AG-022、AG-023、AG-024、AG-028、AG-033、AG-035 · 测试任务：AG-048、AG-053、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

不存在返回 `404 SESSION_NOT_FOUND`；本组终态更新返回 `405 INVALID_PARAMS`。取消错误由 PB-AG09 单独规定。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 访问不存在的会话
HTTP `GET` `/checkout_sessions/cs_nonexistent` 与 HTTP `POST` `/checkout_sessions/cs_nonexistent`。
- 断言：均返回 `404 SESSION_NOT_FOUND`（`param="checkout_session_id"`）。

#### 步骤 2 · 终态会话（canceled 与 completed）更新被拒
分别对已 `canceled` 与已 `completed` 的会话用新键发送 HTTP `POST` `/checkout_sessions/{id}`。
- 断言：均返回 `405 invalid_request / INVALID_PARAMS`（`param="status"`），不套用 `SESSION_NOT_CANCELABLE`，V11 触发器 `trg_agent_session_update` 保证终态不可改。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT public_id, status, completed_at, canceled_at FROM agent_checkout_session WHERE public_id IN ('<cs_done>','<cs_cancel>');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG07-AC3-NEG`
- 证据写入：`runs/PB-AG07-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
