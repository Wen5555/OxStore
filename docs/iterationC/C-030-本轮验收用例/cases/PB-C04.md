# PB-C04 · C-030 可执行用例

> 全部状态：**待执行**。

## PB-C04-AC1-POS · 整单取消不回车且不可恢复

- AC：`PB-C04-AC1` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

取消仍按整单，不支持部分取消。取消后不把商品加回购物车。已取消不可恢复。双方都可取消已支付订单，取消的状态边界与未支付一致。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 待支付客户取消
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B)
- 已取消；购物车不因取消增加；不可恢复


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC1-POS`
- 证据写入 `runs/PB-C04-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC1-NEG · 拒绝部分取消

- AC：`PB-C04-AC1` · PB：`PB-C04` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

取消仍按整单，不支持部分取消。取消后不把商品加回购物车。已取消不可恢复。双方都可取消已支付订单，取消的状态边界与未支付一致。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「不支持部分取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC1-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 尝试部分取消/按明细取消
- 若有字段：message=`不支持部分取消`（或 **须明确拒绝，无固定原文**）；订单不变
- 若无入口：记录无部分取消入口即通过


#### 步骤 · 可执行锚点
- HTTP `GET` `/api/health`
- 说明：本用例主体为规则断言；连真实 SUT 时以步骤内业务 API 为准（C-000 §3）。


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC1-NEG`
- 证据写入 `runs/PB-C04-AC1-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC2-POS · 客户取消止于备货完成

- AC：`PB-C04-AC2` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户可取消自己的订单，止于「备货完成」。进入「开始发货」后客户不可取消，拒绝，提示「订单已开始发货，不可取消」，订单状态与库存不变。「交易完成」后客户不可取消。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已支付推进到备货完成；客户取消成功
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B) → 已取消


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC2-POS`
- 证据写入 `runs/PB-C04-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC2-NEG · 开始发货后客户不可取消

- AC：`PB-C04-AC2` · PB：`PB-C04` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户可取消自己的订单，止于「备货完成」。进入「开始发货」后客户不可取消，拒绝，提示「订单已开始发货，不可取消」，订单状态与库存不变。「交易完成」后客户不可取消。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已开始发货，不可取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 推进到开始发货；客户取消
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B)
- message=`订单已开始发货，不可取消`；状态/库存不变


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC2-NEG`
- 证据写入 `runs/PB-C04-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC2-NEG2 · 交易完成后客户不可取消

- AC：`PB-C04-AC2` · PB：`PB-C04` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

客户可取消自己的订单，止于「备货完成」。进入「开始发货」后客户不可取消，拒绝，提示「订单已开始发货，不可取消」，订单状态与库存不变。「交易完成」后客户不可取消。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC2-NEG2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 交易完成后客户取消
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B)
- **须明确拒绝，无固定原文**（若映射「订单已完成，不可取消」则可匹配商家侧固定句，但本 AC 客户侧未给固定原文）；状态不变


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC2-NEG2`
- 证据写入 `runs/PB-C04-AC2-NEG2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC3-POS · 商家取消止于开始发货且发货后客户确认前仍可取消

- AC：`PB-C04-AC3` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

商家可取消订单，止于「开始发货」。「交易完成」后商家不可取消，拒绝，提示「订单已完成，不可取消」，订单状态与库存不变。「开始发货」之后、客户确认收货（交易完成）之前：客户不可取消，商家可以取消。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC3-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货且客户未确认收货；商家取消成功
- HTTP `POST` `/api/admin/orders/{orderId}/cancel`
- 契约状态：已有(B) → 已取消


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC3-POS`
- 证据写入 `runs/PB-C04-AC3-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC3-NEG · 交易完成后商家不可取消

- AC：`PB-C04-AC3` · PB：`PB-C04` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

商家可取消订单，止于「开始发货」。「交易完成」后商家不可取消，拒绝，提示「订单已完成，不可取消」，订单状态与库存不变。「开始发货」之后、客户确认收货（交易完成）之前：客户不可取消，商家可以取消。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已完成，不可取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC3-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 交易完成后商家取消
- HTTP `POST` `/api/admin/orders/{orderId}/cancel`
- 契约状态：已有(B)
- message=`订单已完成，不可取消`；状态/库存不变


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC3-NEG`
- 证据写入 `runs/PB-C04-AC3-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC4-POS · 已支付取消记已退款并回补一次

- AC：`PB-C04-AC4` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

已支付订单取消时退款，但只记录「已退款」。「原路退回」是记录描述，不要求真实资金通道。退款金额 = 订单快照总额，按整单，不是部分商品。回补库存 = 下单时扣减的快照数量，整单全部商品，只回补一次。未支付订单取消：不退款，回补整单快照数量。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已支付（双方窗口内）取消
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B) 或商家取消
- 记录「已退款」；退款金额=快照总额；回补=下单扣减快照数量且只一次；不要求真实资金通道


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC4-POS`
- 证据写入 `runs/PB-C04-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC4-POS2 · 未支付取消不退款并回补一次

- AC：`PB-C04-AC4` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

已支付订单取消时退款，但只记录「已退款」。「原路退回」是记录描述，不要求真实资金通道。退款金额 = 订单快照总额，按整单，不是部分商品。回补库存 = 下单时扣减的快照数量，整单全部商品，只回补一次。未支付订单取消：不退款，回补整单快照数量。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC4-POS2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 待支付取消
- HTTP `POST` `/api/me/orders/{orderId}/cancel`
- 契约状态：已有(B)
- **不退款**；回补整单快照数量一次


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC4-POS2`
- 证据写入 `runs/PB-C04-AC4-POS2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC4-CON · 双方取消已支付单不双倍回补

- AC：`PB-C04-AC4` · PB：`PB-C04` · 类型：`CON` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：SEQ-C05
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

已支付订单取消时退款，但只记录「已退款」。「原路退回」是记录描述，不要求真实资金通道。退款金额 = 订单快照总额，按整单，不是部分商品。回补库存 = 下单时扣减的快照数量，整单全部商品，只回补一次。未支付订单取消：不退款，回补整单快照数量。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC4-CON`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已支付且双方均可取消的窗口
#### 步骤 2 · SEQ-C05 客户 cancel vs 商家 cancel
- 先成功：已取消+已退款+回补一次；后到 message=`订单已取消`；不双倍回补/退款


#### 步骤 · 可执行锚点
- HTTP `GET` `/api/health`
- 说明：本用例主体为规则断言；连真实 SUT 时以步骤内业务 API 为准（C-000 §3）。


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC4-CON`
- 证据写入 `runs/PB-C04-AC4-CON/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC5-POS · 任一售后含待处理阻止商家整单取消

- AC：`PB-C04-AC5` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

订单上只要存在任一状态的售后申请，包括仍是「待处理」、尚未登记结果的申请，以及已登记结果的申请，商家都不能整单取消。拒绝，提示「订单已有售后申请，不可取消」，订单状态、库存均不变。此前「订单已有售后记录，不可取消」的提示作废，以本句为准。先整单取消成功后，不能再发起售后，因为「已取消」不可发起售后。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已有售后申请，不可取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货；客户发起售后待处理
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3

#### 步骤 2 · 商家整单取消
- HTTP `POST` `/api/admin/orders/{orderId}/cancel`
- 契约状态：已有(B)
- message=`订单已有售后申请，不可取消`；**不得**出现「订单已有售后记录，不可取消」；状态/库存不变

#### 步骤 3 · 另单：先整单取消成功后不可再发起售后


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC5-POS`
- 证据写入 `runs/PB-C04-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC5-CON · 售后申请与商家取消并发互斥

- AC：`PB-C04-AC5` · PB：`PB-C04` · 类型：`CON` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：SEQ-C02
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

订单上只要存在任一状态的售后申请，包括仍是「待处理」、尚未登记结果的申请，以及已登记结果的申请，商家都不能整单取消。拒绝，提示「订单已有售后申请，不可取消」，订单状态、库存均不变。此前「订单已有售后记录，不可取消」的提示作废，以本句为准。先整单取消成功后，不能再发起售后，因为「已取消」不可发起售后。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已有售后申请，不可取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC5-CON`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · SEQ-C02 simultaneous / a_first / b_first
- 申请先成功→商家取消 `订单已有售后申请，不可取消`
- 取消先成功→申请 `当前订单状态不可申请售后`


#### 步骤 · 可执行锚点
- HTTP `GET` `/api/health`
- 说明：本用例主体为规则断言；连真实 SUT 时以步骤内业务 API 为准（C-000 §3）。


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC5-CON`
- 证据写入 `runs/PB-C04-AC5-CON/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C04-AC6-POS · 取消回补后上下架规则

- AC：`PB-C04-AC6` · PB：`PB-C04` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.9 / 5.2.4 / 5.3.4` · 场景：`V13 / W16`
- 实现任务：C-000、C-001、C-005、C-008、C-009、C-012、C-014、C-018、C-024 · 测试任务：C-031、C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-1, P-OFF-M
- 页面：/admin/products
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

回补后的上下架沿用挑战 B：若此前因库存为 0 自动下架，回补后库存大于 0，则自动恢复在售；若此前商家手动下架，则保持已下架，须商家手动上架。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C04-AC6-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 因库存0自动下架商品：取消回补后>0 → 自动恢复在售
#### 步骤 2 · 商家手动下架商品：回补后仍已下架，须手动上架


#### 步骤 · 可执行锚点
- HTTP `GET` `/api/health`
- 说明：本用例主体为规则断言；连真实 SUT 时以步骤内业务 API 为准（C-000 §3）。


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.cancelled_by, so.active_payment_attempt_id, so.contract_version,
       so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000 / V9 为准；退款看 refund_record
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
-- 配送地址固化在 shop_order.delivery_*（无独立 order_shipping_address 表）
SELECT so.id, so.delivery_recipient, so.delivery_phone, so.delivery_region, so.delivery_detail
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
SELECT * FROM payment_attempt WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_success WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_provider_event WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM order_logistics WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_attachment WHERE uploader_customer_id IN (
  SELECT id FROM customer WHERE username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C04-AC6-POS`
- 证据写入 `runs/PB-C04-AC6-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

