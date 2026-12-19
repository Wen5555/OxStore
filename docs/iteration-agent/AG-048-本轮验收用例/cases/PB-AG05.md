# PB-AG05 · AG-048 可执行用例（ACP 购物车生命周期）

> 所属阶段：**阶段 2** · 关联门禁：**G2 / AG-061** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG05-AC1-POS · Cart 四端点状态码、可选四字段 buyer、嵌套 item 与实时估价重算

- AC：`PB-AG05-AC1` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`POS` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U15 / D-U23` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER, P-STD-10, P-VAR-BLK
- 页面/入口：/buyer/agent-cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /carts` 返 201，`GET /carts/{id}`、`PUT /carts/{id}` 和 `POST /carts/{id}/cancel` 成功返 200。Cart 和 Checkout 统一 `buyer: {id?, name?, email?, phone?}`，四字段均可选。使用嵌套 `item`、行与整车 `totals[].type/amount`，重算实时估价。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 不带 buyer 创建购物车
HTTP `POST` `/carts`（带 UUID v4 `Idempotency-Key`），Body `{"line_items":[{"id":"${PID_P_STD_10}","quantity":2}]}`。
- 断言：HTTP `201`，返回嵌套 `line_items[0].item.{id,name,unit_amount:1250}`、行与整车 `totals[].{type,amount}` 总额 `2500`；同时验证带部分 `buyer`（仅 `{phone}` 或仅 `{name}`）同样返回 `201`。

#### 步骤 2 · 改价后 GET 实时重算估价
商家将 `P-STD-10` 调价为 `15.00` 后调用 HTTP `GET` `/carts/{id}`。
- 断言：HTTP `200`，`unit_amount` 刷新为 `1500`，整车总额刷新为 `3000`；全程 `product.stock` 仍为 `10`（测试后还原原价）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, price, stock FROM product WHERE sku = 'AG048-SKU-STD10';
-- 阶段 2 迁移完成后核对 agent_cart / agent_cart_item 行快照
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC1-POS`
- 证据写入：`runs/PB-AG05-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC2-NEG · Cart 方案 B 参数拦截：空数组创建、重复 ID、非正整数与定制品返 400

- AC：`PB-AG05-AC2` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U15 / D-U24` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-CUSTOM
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

本组方案 B：创建非空，逐行只接受 `{id, quantity}`。重复 ID、非正整数或自由定制品返 400，不存在返 404，下架或超库存返 409。任一失败原车不变；不锁库存、不扣库存、不支付。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 四类 400 负例逐一验证
依次发送 HTTP `POST` `/carts`：
1) `line_items: []`（空数组）；
2) 同一 `P-STD-10` 出现两次（重复 ID）；
3) `quantity: 0` / `-1` / `1.5`（非正整数）；
4) `P-CUSTOM`（自由定制品）。
- 断言：全部返回 HTTP `400 INVALID_PARAMS`，`param` 精确定位对应行下标（如 `$.line_items[0].id`），定制品提示「需回 Web 端下单」。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, stock FROM product WHERE sku IN ('AG048-SKU-STD10','AG048-SKU-CUSTOM'); -- 库存零变化
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-NEG`
- 证据写入：`runs/PB-AG05-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC2-NEG2 · Cart 不存在商品返 404，下架/售罄/拍卖/超库存返 409

- AC：`PB-AG05-AC2` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U15` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-ZERO, P-OFF-M, P-LOW-2, P-AUC
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

本组方案 B：创建非空，逐行只接受 `{id, quantity}`。重复 ID、非正整数或自由定制品返 400，不存在返 404，下架或超库存返 409。任一失败原车不变；不锁库存、不扣库存、不支付。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-NEG2`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 商品不存在
HTTP `POST` `/carts` 传入不存在商品 ID `999999999`。
- 断言：返回 `404 PRODUCT_NOT_FOUND`（`$.line_items[0].id`）。

#### 步骤 2 · 下架/售罄/拍卖/超库存
分别传入 `P-OFF-M × 1`、`P-ZERO × 1`、`P-AUC × 1`、`P-LOW-2 × 3`（库存 2）。
- 断言：均返回 `409 STOCK_NOT_ENOUGH`（`$.line_items[0].quantity`），`message` 指出商品 ID。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock, status FROM product WHERE sku IN ('AG048-SKU-LOW2','AG048-SKU-OFFM','AG048-SKU-ZERO');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-NEG2`
- 证据写入：`runs/PB-AG05-AC2-NEG2/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC2-PERSIST · Cart 混合多行 PUT 失败原车不变，且全程不锁库、不扣库、不建单不支付

- AC：`PB-AG05-AC2` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U15` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-LOW-2
- 页面/入口：/buyer/agent-cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

本组方案 B：创建非空，逐行只接受 `{id, quantity}`。重复 ID、非正整数或自由定制品返 400，不存在返 404，下架或超库存返 409。任一失败原车不变；不锁库存、不扣库存、不支付。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 建立合法购物车并记录快照
创建含 `P-STD-10 × 1` 的购物车 `cart_1`。

#### 步骤 2 · 发送混合失败 PUT（第 1 行合法，第 2 行超库存）
HTTP `PUT` `/carts/{cart_1}` 传入 `[P-STD-10 × 2, P-LOW-2 × 99]`。
- 断言：返回 `409 STOCK_NOT_ENOUGH`（`$.line_items[1].quantity`）；随后 `GET /carts/{cart_1}` 仍为原 `P-STD-10 × 1`；DB `product.stock`、`shop_order`、`payment_attempt` 均零变更。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, stock FROM product WHERE sku IN ('AG048-SKU-STD10','AG048-SKU-LOW2');
SELECT COUNT(*) AS orders FROM shop_order;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC2-PERSIST`
- 证据写入：`runs/PB-AG05-AC2-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC3-POS · PUT 全量替换、空数组清空并续期 24h

- AC：`PB-AG05-AC3` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`POS` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U16 / D-U22` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-VAR-BLK
- 页面/入口：/buyer/agent-cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

PUT 全量替换并允许空数组清空。`expires_at` 可选，本组实现创建后 24h 过期，成功 PUT 续期 24h。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC3-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · PUT 全量替换
创建含 `P-STD-10 × 1` 的购物车，记下初始 `expires_at`；调用 HTTP `PUT` `/carts/{id}`（不带 `Idempotency-Key`）传入 `[P-VAR-BLK × 2]`。
- 断言：HTTP `200`，旧行 `P-STD-10` 被移除，仅剩 `P-VAR-BLK × 2`（估价 `11980` 分），且 `expires_at` 续期为当前时间 + 24h。

#### 步骤 2 · PUT 空数组清空
调用 HTTP `PUT` `/carts/{id}` 传入 `{"line_items":[]}`。
- 断言：HTTP `200`，`line_items == []`，总估价 `0`，`expires_at` 续期 24h。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, stock FROM product WHERE sku IN ('AG048-SKU-STD10','AG048-SKU-CUP-BLK'); -- 全程不变
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC3-POS`
- 证据写入：`runs/PB-AG05-AC3-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC3-BND · Cart 创建后满 24h 未续期自动过期（不扣库存）

- AC：`PB-AG05-AC3` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`BND` · 状态：**待执行**
- SRS：`5.3 / 4.3 / D-U16` · 验收场景：`V21` · 组内决策：`D-U16` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/buyer/agent-cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

PUT 全量替换并允许空数组清空。`expires_at` 可选，本组实现创建后 24h 过期，成功 PUT 续期 24h。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC3-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 验证 24h 有效期边界
创建购物车后在独立测试库将该测试购物车的 `expires_at` 置为过去时间（不改正式 24h 常量），随后发起 HTTP `GET` `/carts/{id}` 与 HTTP `PUT` `/carts/{id}`。
- 断言：均返回 `404 CART_NOT_FOUND`（`param="cart_id"`），商品库存零变化。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, stock FROM product WHERE sku = 'AG048-SKU-STD10';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC3-BND`
- 证据写入：`runs/PB-AG05-AC3-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC4-POS · 取消购物车返回取消前最终快照，同键成功重放仍返 200

- AC：`PB-AG05-AC4` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`POS` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U16` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/buyer/agent-cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

取消返回取消前最终快照。取消或过期后再次访问（非成功重放）返回 `404 CART_NOT_FOUND`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC4-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 取消并返回最终快照
创建含 `P-STD-10 × 2` 的购物车，用新键 `K_CAN` 调用 HTTP `POST` `/carts/{id}/cancel`。
- 断言：HTTP `200`，响应体包含取消前的 `P-STD-10 × 2` 与总额 `2500`。

#### 步骤 2 · 同键同体重放取消
用同一 `K_CAN` 再次调用 HTTP `POST` `/carts/{id}/cancel`。
- 断言：命中幂等缓存返回原 `200` 快照与 `Idempotent-Replayed: true`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, stock FROM product WHERE sku = 'AG048-SKU-STD10'; -- 库存不变
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC4-POS`
- 证据写入：`runs/PB-AG05-AC4-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG05-AC4-NEG · 已取消或已过期购物车的新请求（GET / PUT / cancel）均返 404 CART_NOT_FOUND

- AC：`PB-AG05-AC4` · PB：`PB-AG05` · 阶段：`阶段 2` · 门禁：`G2 / AG-061` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.3 / 4.3` · 验收场景：`V21` · 组内决策：`D-U16` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-007、AG-008、AG-012、AG-014、AG-018、AG-019、AG-022、AG-023、AG-024、AG-027、AG-032、AG-033、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

取消返回取消前最终快照。取消或过期后再次访问（非成功重放）返回 `404 CART_NOT_FOUND`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC4-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 对已取消购物车发起非重放访问
分别调用 HTTP `GET` `/carts/{canceled_id}`、HTTP `PUT` `/carts/{canceled_id}` 与**新键** HTTP `POST` `/carts/{canceled_id}/cancel`。
- 断言：全部返回 `404`，`type="invalid_request"`、`code="CART_NOT_FOUND"`、`param="cart_id"`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS cnt FROM shop_order; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG05-AC4-NEG`
- 证据写入：`runs/PB-AG05-AC4-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
