# PB-C08 · C-030 可执行用例

> 全部状态：**待执行**。

## PB-C08-AC1-POS · 按明细行发起售后

- AC：`PB-C08-AC1` · PB：`PB-C08` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户可以发起某件商品的售后申请。「某件商品」= 订单明细中的一条订单明细行。取消仍按整单。售后是按商品行的另一条流程，与整单取消互不替代。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货多商品单；对一条明细「申请售后」
- HTTP `POST` `/api/me/after-sale-attachments`（multipart 字段 `file`；C-000 §3）
- 读取：HTTP `GET` `/api/after-sale-attachments/{attachmentId}/content`
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- 售后按商品行；与整单取消互不替代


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC1-POS`
- 证据写入 `runs/PB-C08-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC2-POS · 开始发货与交易完成可申请售后

- AC：`PB-C08-AC2` · PB：`PB-C08` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

可发起售后的订单状态只有「开始发货」和「交易完成」。「已取消」以及发货前的状态（客户下单、待支付、已支付、商家确认、备货完成）不可发起，拒绝，提示「当前订单状态不可申请售后」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货申请成功；另单交易完成申请成功
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC2-POS`
- 证据写入 `runs/PB-C08-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC2-NEG · 发货前或已取消不可申请售后

- AC：`PB-C08-AC2` · PB：`PB-C08` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

可发起售后的订单状态只有「开始发货」和「交易完成」。「已取消」以及发货前的状态（客户下单、待支付、已支付、商家确认、备货完成）不可发起，拒绝，提示「当前订单状态不可申请售后」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「当前订单状态不可申请售后」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 待支付/已支付/商家确认/备货完成/已取消 申请售后
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- message=`当前订单状态不可申请售后`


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC2-NEG`
- 证据写入 `runs/PB-C08-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC3-POS · 不同商品可分别申请售后

- AC：`PB-C08-AC3` · PB：`PB-C08` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

同一订单的不同商品可分别发起售后。同一订单的同一商品，终身只能发起一次售后申请。上一张未结案时不可再发起，结案后也不可再发起。再次发起时拒绝，提示「该商品已申请过售后」，订单状态、库存均不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC3-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 同单两明细分别申请成功
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC3-POS`
- 证据写入 `runs/PB-C08-AC3-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC3-NEG · 同商品终身仅一次售后

- AC：`PB-C08-AC3` · PB：`PB-C08` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

同一订单的不同商品可分别发起售后。同一订单的同一商品，终身只能发起一次售后申请。上一张未结案时不可再发起，结案后也不可再发起。再次发起时拒绝，提示「该商品已申请过售后」，订单状态、库存均不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「该商品已申请过售后」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC3-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 同明细再次申请（待处理或已结案后）
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- message=`该商品已申请过售后`；订单/库存不变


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC3-NEG`
- 证据写入 `runs/PB-C08-AC3-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC4-BND · 售后数量等于购买数量边界

- AC：`PB-C08-AC4` · PB：`PB-C08` · 类型：`BND` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

售后数量小于或等于该明细的购买数量，允许部分数量，不可大于购买数量。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC4-BND`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 售后数量=购买数量 → 成功
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
#### 步骤 2 · 部分数量（<购买）→ 成功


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC4-BND`
- 证据写入 `runs/PB-C08-AC4-BND/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC4-NEG · 售后数量大于购买数量拒绝

- AC：`PB-C08-AC4` · PB：`PB-C08` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

售后数量小于或等于该明细的购买数量，允许部分数量，不可大于购买数量。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC4-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 售后数量>购买数量
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- **须明确拒绝，无固定原文**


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC4-NEG`
- 证据写入 `runs/PB-C08-AC4-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC5-NEG · 未登录申请售后请先登录

- AC：`PB-C08-AC5` · PB：`PB-C08` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

仅购买该订单的已登录客户可发起售后。商家不能代客户发起。未登录拒绝，提示「请先登录」。对他人订单发起拒绝，提示「无权操作」。发起入口在订单详情中每条订单明细行的「申请售后」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「请先登录」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC5-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 未登录申请
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- message=`请先登录`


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC5-NEG`
- 证据写入 `runs/PB-C08-AC5-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC5-NEG2 · 他人或商家代申请拒绝

- AC：`PB-C08-AC5` · PB：`PB-C08` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

仅购买该订单的已登录客户可发起售后。商家不能代客户发起。未登录拒绝，提示「请先登录」。对他人订单发起拒绝，提示「无权操作」。发起入口在订单详情中每条订单明细行的「申请售后」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「无权操作」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC5-NEG2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · CUSTOMER_B / 商家代申请
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- message=`无权操作`（商家代申请亦拒绝）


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC5-NEG2`
- 证据写入 `runs/PB-C08-AC5-NEG2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C08-AC6-POS · 申请成功待处理且不改订单库存

- AC：`PB-C08-AC6` · PB：`PB-C08` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.15` · 场景：`V17 / W20`
- 实现任务：C-000、C-003、C-005、C-017、C-018、C-019、C-020、C-026 · 测试任务：C-033、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

发起成功后生成售后申请单，初始状态为「待处理」。发起售后不改变订单状态，也不改变库存。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C08-AC6-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 申请成功
- HTTP `POST` `/api/me/orders/{orderId}/items/{orderItemId}/after-sales`
- 契约状态：C-000 §3
- 申请单 status=`待处理`；订单状态与库存不变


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

- `python3 scripts/reset_namespace.py --case-id PB-C08-AC6-POS`
- 证据写入 `runs/PB-C08-AC6-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

