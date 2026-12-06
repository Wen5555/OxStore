# PB-C02 · C-030 可执行用例

> 全部状态：**待执行**。

## PB-C02-AC1-POS · 下单瞬间待支付且履约人工逐格

- AC：`PB-C02-AC1` · PB：`PB-C02` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.12 / 5.3.1 / 5.3.3` · 场景：`V11 / W14`
- 实现任务：C-000、C-001、C-005、C-006、C-008、C-011、C-014、C-020、C-022、C-024 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/buyer/orders,/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

完整顺序唯一：客户下单 → 待支付 → 已支付 → 商家确认 → 备货完成 → 开始发货 → 交易完成。另有终态「已取消」。「客户下单」不废除，它是下单的初始标记；下单成功即转入「待支付」，两步同一瞬间完成。这不算违反「履约状态不能自动流转」。「不能自动流转」约束的是商家确认 → 备货完成 → 开始发货必须人工逐格推进。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「下单成功」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C02-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 下单
```bash
python3 scripts/run_helper_c.py place_awaiting_payment --product P-ON-10 --qty 1 --address ADDR-A-DEFAULT
# 展开：
# 1) POST /api/auth/login → tokenA
# 2) 确保地址：POST /api/me/addresses（待 C-000）或取 fixture addressId
# 3) POST /api/me/cart/items + PATCH 数量
# 4) POST /api/me/checkout/confirmations
# 5) POST /api/me/orders + addressId（待 C-000 字段名）→ orderId；同一瞬间 status=待支付；message=下单成功
```
- 断言：响应同一瞬间可见 status=`待支付`（不得停留在可支付前的「客户下单」可操作态）
- DB：若保留 PLACED 瞬时枚举，则与 AWAITING_PAYMENT 同一事务提交；对外列表显示「待支付」

#### 步骤 2 · 商家人工推进已支付后链路
```bash
python3 scripts/run_helper_c.py pay_success --order ${orderId} --channel ALIPAY
# 展开：POST .../payments（选定渠道）→ POST .../simulate {result:SUCCESS}（待 C-000）
# 期望：订单=已支付；库存/购物车不变
```
- CONFIRM → PREPARE → SHIP（须带服务商+运单）→ 客户确认收货
- 断言：不可跳步；旧 admin COMPLETE（商家点击交易完成）必须拒绝


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.refund_status, so.refund_amount, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000/C-001 为准；上列为意图字段
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
SELECT * FROM order_shipping_address WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_record WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM logistics_tracking WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C02-AC1-POS`
- 证据写入 `runs/PB-C02-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C02-AC2-POS · 未支付不可确认；待支付可支付

- AC：`PB-C02-AC2` · PB：`PB-C02` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.12 / 5.3.1 / 5.3.3` · 场景：`V11 / W14`
- 实现任务：C-000、C-001、C-005、C-006、C-008、C-011、C-014、C-020、C-022、C-024 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户在「客户下单」不能支付，因为该标记瞬间转为「待支付」。客户在「待支付」可支付。订单尚未支付（客户下单 / 待支付）时，商家不能确认订单，提示「订单尚未支付，无法确认」，订单状态与库存不变。不允许尚未支付的订单跳过支付直接进入「商家确认」及之后。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单尚未支付，无法确认」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C02-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 待支付单上商家 CONFIRM
- HTTP `POST` `/api/admin/orders/{orderId}/actions`
- 契约状态：已有(B)；SHIP 增物流字段待 C-000 Body：`{"action":"CONFIRM","expectedStatus":"AWAITING_PAYMENT"}`
- 断言：message=`订单尚未支付，无法确认`；status/库存不变

#### 步骤 2 · 客户在待支付可支付成功 → 已支付 → 商家 CONFIRM 成功


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.refund_status, so.refund_amount, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000/C-001 为准；上列为意图字段
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
SELECT * FROM order_shipping_address WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_record WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM logistics_tracking WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C02-AC2-POS`
- 证据写入 `runs/PB-C02-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C02-AC3-POS · 已支付后商家逐格履约且不可回退未支付

- AC：`PB-C02-AC3` · PB：`PB-C02` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.12 / 5.3.1 / 5.3.3` · 场景：`V11 / W14`
- 实现任务：C-000、C-001、C-005、C-006、C-008、C-011、C-014、C-020、C-022、C-024 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

支付成功并进入「已支付」后，由商家在后台操作确认，进入「商家确认」。其后「商家确认 → 备货完成 → 开始发货」仍由商家逐格推进。「已支付」之后不得回退为未支付。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C02-AC3-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 至已支付后商家 CONFIRM → PREPARE
- 断言：不得回退为待支付/未支付

#### 步骤 2 · 尝试回退 action（若有）
- **须明确拒绝，无固定原文**；status 仍为当前履约态


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.refund_status, so.refund_amount, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000/C-001 为准；上列为意图字段
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
SELECT * FROM order_shipping_address WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_record WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM logistics_tracking WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C02-AC3-POS`
- 证据写入 `runs/PB-C02-AC3-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C02-AC4-POS · 客户确认收货完成；已签收不自动完成；废除商家完成

- AC：`PB-C02-AC4` · PB：`PB-C02` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.12 / 5.3.1 / 5.3.3` · 场景：`V11 / W14`
- 实现任务：C-000、C-001、C-005、C-006、C-008、C-011、C-014、C-020、C-022、C-024 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/buyer/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

「交易完成」由客户在系统内确认收货触发。挑战 B「商家点击交易完成」废除。前置为订单已处于「开始发货」。客户确认收货不要求物流状态已经是「已签收」。物流状态为「已揽收」「运输中」或「派送中」时，客户仍可确认收货，订单进入「交易完成」，库存不变。物流状态变为「已签收」不自动把订单变为「交易完成」。物流状态变化不改变订单状态。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C02-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 推进到开始发货
```bash
python3 scripts/run_helper_c.py advance_to_shipped --order ${orderId} --carrier SF --waybill SF1234567890
# 展开：商家 CONFIRM → PREPARE → SHIP(服务商+运单号)（SHIP 字段待 C-000）
```
记录 stock0

#### 步骤 2 · 模拟物流已揽收/运输中/派送中（非已签收）
- HTTP `POST` `/api/admin/orders/{orderId}/tracking/simulate  # 待 C-000；系统模拟物流状态`
- 契约状态：待 C-000 Body：`{"status":"IN_TRANSIT"}`

#### 步骤 3 · 客户确认收货
- HTTP `POST` `/api/me/orders/{orderId}/confirm-receipt  # 待 C-000 契约确认`
- 契约状态：待 C-000
- 断言：订单=`交易完成`；列表订单状态=`已完成`；库存=stock0

#### 步骤 4 · 另单：仅模拟已签收，不点确认收货
- 断言：订单仍=`开始发货`（已签收不自动完成）

#### 步骤 5 · 旧商家 COMPLETE 端点
- HTTP `POST` `/api/admin/orders/{orderId}/actions`
- 契约状态：已有(B)；SHIP 增物流字段待 C-000 action=COMPLETE → 拒绝


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.refund_status, so.refund_amount, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000/C-001 为准；上列为意图字段
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
SELECT * FROM order_shipping_address WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_record WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM logistics_tracking WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C02-AC4-POS`
- 证据写入 `runs/PB-C02-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C02-AC5-POS · 列表状态文案与去支付入口

- AC：`PB-C02-AC5` · PB：`PB-C02` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.12 / 5.3.1 / 5.3.3` · 场景：`V11 / W14`
- 实现任务：C-000、C-001、C-005、C-006、C-008、C-011、C-014、C-020、C-022、C-024 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders,/buyer/order-history
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

列表展示按最终口径：当前状态为「备货完成」时，列表显示「备货完成」。订单处于「交易完成」时，列表显示订单状态「已完成」，支付状态「已支付」作为附加字段展示，两者分开，不混用。未支付订单（客户下单 / 待支付）的列表与详情显示「待支付」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C02-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 各状态列表/详情文案
| 准备状态 | 期望订单状态文案 | 附加 |
|---|---|---|
| 待支付 | 待支付 | 详情提供「去支付」「取消订单」 |
| 已支付 | 已支付 | — |
| 备货完成 | 备货完成 | — |
| 交易完成 | 已完成 | 另示支付状态「已支付」分开展示 |


### 期望（响应 / 页面 / DB）

- 见步骤内断言；状态默认 **待执行**，未跑不得标通过。
- forbidden：「支付已取消」、「订单已有售后记录，不可取消」、「商家点击交易完成」、「线下付款」、「当面交付」

### DB 断言 SQL

```sql
-- snapshot after（命名空间限定）
SELECT id, stock, status, offline_reason FROM product WHERE name LIKE 'C030-%' ORDER BY name;
SELECT id, username, location FROM customer WHERE username LIKE 'c030_%';
SELECT so.id, so.order_no, so.status, so.total_amount, so.paid_at, so.cancelled_at, so.refund_status, so.refund_amount, c.username
  FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%' ORDER BY so.id;
-- 字段名以 C-000/C-001 为准；上列为意图字段
SELECT oi.order_id, oi.product_id, oi.quantity, oi.unit_price, oi.line_amount FROM order_item oi
  JOIN shop_order so ON so.id=oi.order_id JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%';
SELECT * FROM customer_address WHERE customer_id IN (SELECT id FROM customer WHERE username LIKE 'c030_%');
SELECT * FROM order_shipping_address WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM payment_record WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM logistics_tracking WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
SELECT * FROM after_sale_application WHERE order_id IN (
  SELECT so.id FROM shop_order so JOIN customer c ON c.id=so.customer_id WHERE c.username LIKE 'c030_%');
```

### 清理

- `python3 scripts/reset_namespace.py --case-id PB-C02-AC5-POS`
- 证据写入 `runs/PB-C02-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

