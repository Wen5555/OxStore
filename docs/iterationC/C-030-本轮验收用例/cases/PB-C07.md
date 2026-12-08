# PB-C07 · C-030 可执行用例

> 全部状态：**待执行**。

## PB-C07-AC1-POS · 发货后本人与商家只读查物流

- AC：`PB-C07-AC1` · PB：`PB-C07` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

客户可以查询发货后的物流状态。查询是只读操作，不改变订单状态、库存或购物车。客户只能查询本人订单的物流。商家后台可查看所有订单的物流。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货后客户查本人物流
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3
- 只读；不改订单/库存/购物车

#### 步骤 2 · 商家后台可查所有订单物流
- HTTP `GET` `/api/admin/orders/{orderId}/logistics`
- 契约状态：C-000 §3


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC1-POS`
- 证据写入 `runs/PB-C07-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC2-POS · 交易完成后仍可查询物流

- AC：`PB-C07-AC2` · PB：`PB-C07` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

「发货后」= 订单进入「开始发货」起可查询。订单到「交易完成」之后仍可查询。「开始发货」之前查询：拒绝，提示「订单尚未发货，暂无物流信息」。订单「已取消」后不可查询物流，提示「订单已取消」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 交易完成后查询物流仍成功
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC2-POS`
- 证据写入 `runs/PB-C07-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC2-NEG · 发货前查询拒绝

- AC：`PB-C07-AC2` · PB：`PB-C07` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

「发货后」= 订单进入「开始发货」起可查询。订单到「交易完成」之后仍可查询。「开始发货」之前查询：拒绝，提示「订单尚未发货，暂无物流信息」。订单「已取消」后不可查询物流，提示「订单已取消」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单尚未发货，暂无物流信息」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货前查询
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3
- message=`订单尚未发货，暂无物流信息`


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC2-NEG`
- 证据写入 `runs/PB-C07-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC2-NEG2 · 已取消后不可查物流

- AC：`PB-C07-AC2` · PB：`PB-C07` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

「发货后」= 订单进入「开始发货」起可查询。订单到「交易完成」之后仍可查询。「开始发货」之前查询：拒绝，提示「订单尚未发货，暂无物流信息」。订单「已取消」后不可查询物流，提示「订单已取消」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC2-NEG2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已取消订单查询物流
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3
- message=`订单已取消`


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC2-NEG2`
- 证据写入 `runs/PB-C07-AC2-NEG2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC3-POS · 查看物流入口与暂无跟踪信息

- AC：`PB-C07-AC3` · PB：`PB-C07` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

查询入口：订单详情、订单历史均提供「查看物流」。查询结果至少展示：物流服务商、运单号、物流状态、状态时间。订单已进入「开始发货」但物流状态尚未更新时，展示「暂无物流跟踪信息」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「暂无物流跟踪信息」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC3-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 订单详情/历史有「查看物流」
#### 步骤 2 · 已开始发货但物流尚未更新
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3
- 展示「暂无物流跟踪信息」；结果字段至少含服务商、运单号、物流状态、状态时间（有数据时）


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC3-POS`
- 证据写入 `runs/PB-C07-AC3-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC4-POS · 系统模拟四态物流

- AC：`PB-C07-AC4` · PB：`PB-C07` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

物流状态取值：已揽收、运输中、派送中、已签收。物流状态由系统模拟更新，不是商家手工逐条更新。课程验收不要求对接真实顺丰接口。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 模拟推进：已揽收→运输中→派送中→已签收
- 非商家手工逐条更新；不要求真实顺丰接口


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC4-POS`
- 证据写入 `runs/PB-C07-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC5-POS · 物流变化不改变订单状态

- AC：`PB-C07-AC5` · PB：`PB-C07` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

物流状态与订单状态是两套独立状态。物流状态变化不改变订单状态。查询他人订单物流：拒绝，提示「无权操作」，数据不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 物流到已签收
- 订单状态保持开始发货（未确认收货前）；已签收 ≠ 交易完成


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC5-POS`
- 证据写入 `runs/PB-C07-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C07-AC5-NEG · 查询他人物流无权操作

- AC：`PB-C07-AC5` · PB：`PB-C07` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.14` · 场景：`V16 / W19`
- 实现任务：C-000、C-014、C-015、C-016、C-025、C-027 · 测试任务：C-032、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

物流状态与订单状态是两套独立状态。物流状态变化不改变订单状态。查询他人订单物流：拒绝，提示「无权操作」，数据不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「无权操作」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C07-AC5-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · CUSTOMER_B 查 A 的物流
- HTTP `GET` `/api/me/orders/{orderId}/logistics`
- 契约状态：C-000 §3
- message=`无权操作`；数据不变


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

- `python3 scripts/reset_namespace.py --case-id PB-C07-AC5-NEG`
- 证据写入 `runs/PB-C07-AC5-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

