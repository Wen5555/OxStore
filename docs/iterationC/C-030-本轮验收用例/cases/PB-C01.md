# PB-C01 · C-030 可执行用例

> 全部状态：**待执行**。未跑业务验收不得标通过。
> C-000 未冻结前，支付相关路径标注「待 C-000」。

## PB-C01-AC1-POS · 整单线上支付成功且金额=快照不含运费

- AC：`PB-C01-AC1` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/buyer/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

系统支持订单的线上支付。线下付款整体废弃，线上支付替代线下付款，不并存，也不由客户选择线下付款。支付对象是整单，不支持只支付订单中的某件商品。应付金额 = 订单快照总金额，不含运费及其他费用。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · CUSTOMER_A · 登录并建待支付单（P-ON-10×2）
```bash
python3 scripts/run_helper_c.py place_awaiting_payment --product P-ON-10 --qty 1 --address ADDR-A-DEFAULT
# 展开：
# 1) POST /api/auth/login → tokenA
# 2) 确保地址：POST /api/me/addresses（待 C-000）或取 fixture addressId
# 3) POST /api/me/cart/items + PATCH 数量
# 4) POST /api/me/checkout/confirmations
# 5) POST /api/me/orders + addressId（待 C-000 字段名）→ orderId；同一瞬间 status=待支付；message=下单成功
```
提取：`orderId`、`orderNo`、`tokenA`、`totalAmount`、`stockBefore`

#### 步骤 2 · CUSTOMER_A · 发起整单支付（支付宝）
- HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000
- Headers：`Authorization: Bearer ${tokenA}`
- Body 意图：`{"channel":"ALIPAY"}`（渠道枚举待 C-000）
- 提取：`paymentId`
- 断言：HTTP 成功或进入可模拟态；应付金额=`订单快照总额`；**不含运费**

#### 步骤 3 · CUSTOMER_A · 模拟支付成功
- HTTP `POST` `/api/me/orders/{orderId}/payments/{paymentId}/simulate  # 待 C-000；模拟成功/失败`
- 契约状态：待 C-000
- Body 意图：`{"result":"SUCCESS"}`
- 断言：订单状态=`已支付`；message 无「支付已取消」

#### 步骤 4 · DB · 核对
- SQL：订单 status=已支付；payment_record 一笔成功；product.stock=`stockBefore`（支付不改库存）；cart 无因支付变化
- 断言：无「只支付某一明细行」的接口或字段成功路径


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC1-POS`
- 证据写入 `runs/PB-C01-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC1-NEG · 拒绝部分支付且无运费项

- AC：`PB-C01-AC1` · PB：`PB-C01` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5, ADDR-A-DEFAULT
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

系统支持订单的线上支付。线下付款整体废弃，线上支付替代线下付款，不并存，也不由客户选择线下付款。支付对象是整单，不支持只支付订单中的某件商品。应付金额 = 订单快照总金额，不含运费及其他费用。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC1-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 建待支付单后尝试「部分商品支付」
- 若契约提供按明细支付字段：调用并断言 **须明确拒绝，无固定原文**；订单仍待支付
- 若不提供该字段：记录「无部分支付入口」为通过条件（UI+API 均无）

#### 步骤 2 · 断言应付金额字段不含 shippingFee/运费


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC1-NEG`
- 证据写入 `runs/PB-C01-AC1-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC2-POS · 四渠道并列单选可支付

- AC：`PB-C01-AC2` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/buyer/pay
- SEQ：—
- 证据分类：Mock / 真实后端

### 验收标准原文

线上支付须同时支持银行卡支付、信用卡支付、支付宝支付和微信支付，四种并列，由客户选择其一。一次支付只使用一种渠道，不支持组合支付。银行卡和信用卡是两种并列方式，不是同一卡支付下的两类卡。卡支付排除银行卡、信用卡以外的其他卡种；该限制不排除支付宝支付和微信支付。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 建待支付单
```bash
python3 scripts/run_helper_c.py place_awaiting_payment --product P-ON-10 --qty 1 --address ADDR-A-DEFAULT
# 展开：
# 1) POST /api/auth/login → tokenA
# 2) 确保地址：POST /api/me/addresses（待 C-000）或取 fixture addressId
# 3) POST /api/me/cart/items + PATCH 数量
# 4) POST /api/me/checkout/confirmations
# 5) POST /api/me/orders + addressId（待 C-000 字段名）→ orderId；同一瞬间 status=待支付；message=下单成功
```

#### 步骤 2 · 枚举四渠道
对 `BANK_CARD` / `CREDIT_CARD` / `ALIPAY` / `WECHAT`（名称待 C-000，语义：银行卡、信用卡、支付宝、微信）各发起一次支付意图：
- HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000
- 断言：四种并列可选；一次请求仅一种 channel；不支持组合数组

#### 步骤 3 · 选一种模拟成功
- HTTP `POST` `/api/me/orders/{orderId}/payments/{paymentId}/simulate  # 待 C-000；模拟成功/失败`
- 契约状态：待 C-000 → 订单=已支付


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC2-POS`
- 证据写入 `runs/PB-C01-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC2-NEG · 拒绝组合支付与非银行卡/信用卡卡种

- AC：`PB-C01-AC2` · PB：`PB-C01` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/pay
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

线上支付须同时支持银行卡支付、信用卡支付、支付宝支付和微信支付，四种并列，由客户选择其一。一次支付只使用一种渠道，不支持组合支付。银行卡和信用卡是两种并列方式，不是同一卡支付下的两类卡。卡支付排除银行卡、信用卡以外的其他卡种；该限制不排除支付宝支付和微信支付。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 发起组合支付或非法卡种
- Body 意图：`{"channels":["ALIPAY","WECHAT"]}` 或 `{"channel":"UNION_OTHER"}`
- 断言：**须明确拒绝，无固定原文**；订单仍待支付；无扣款记录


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC2-NEG`
- 证据写入 `runs/PB-C01-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC3-POS · 仅本人可选渠道后支付；商家不可代付

- AC：`PB-C01-AC3` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

仅该订单所属的已登录客户可发起线上支付。商家不能代客户支付，也不能标记已支付。入口在订单详情、订单历史的「去支付」；下单成功提示可引导支付。必须在发起支付前选定一种支付方式。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「无权操作」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC3-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · CUSTOMER_A 建待支付单；CUSTOMER_B 与 SELLER 登录

#### 步骤 2 · 未选定渠道直接支付
- HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000 Body 缺 channel → **须明确拒绝，无固定原文**

#### 步骤 3 · B 代付
- 用 tokenB 对 A 的 orderId 支付 → 「无权操作」或等价归属拒绝（地址场景固定「无权操作」；支付归属拒绝须明确，若契约映射为「无权操作」则匹配）

#### 步骤 4 · 商家标记已支付
- admin 调用支付成功旁路（若有）→ 拒绝；订单仍待支付
- UI：订单详情/历史有「去支付」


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC3-POS`
- 证据写入 `runs/PB-C01-AC3-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC3-NEG · 商家代付/标记已支付被拒

- AC：`PB-C01-AC3` · PB：`PB-C01` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

仅该订单所属的已登录客户可发起线上支付。商家不能代客户支付，也不能标记已支付。入口在订单详情、订单历史的「去支付」；下单成功提示可引导支付。必须在发起支付前选定一种支付方式。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC3-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 商家会话调用支付意图
- HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000 with tokenS → 拒绝；DB 无已支付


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC3-NEG`
- 证据写入 `runs/PB-C01-AC3-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC4-POS · 失败/放弃统一提示且可重试；成功后库存车不变

- AC：`PB-C01-AC4` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/pay
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

支付成功后订单转为「已支付」，库存不变，购物车不变。支付失败或客户放弃这一次支付：订单保持未支付，库存不变，购物车不变，可再次发起支付。四种渠道的失败提示统一为「支付失败，请重试」，不再单设「支付已取消」。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「支付失败，请重试」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 建待支付；记录 stock0、cart0

#### 步骤 2 · 模拟失败
- HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000 channel=WECHAT → - HTTP `POST` `/api/me/orders/{orderId}/payments/{paymentId}/simulate  # 待 C-000；模拟成功/失败`
- 契约状态：待 C-000 result=FAIL
- 断言：message=`支付失败，请重试`；status=待支付；stock/cart 不变

#### 步骤 3 · 放弃支付（取消进行中的支付意图，若有）
- 断言：同一提示「支付失败，请重试」；**不得**出现「支付已取消」

#### 步骤 4 · 再次支付并成功
- status=已支付；stock 仍=stock0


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC4-POS`
- 证据写入 `runs/PB-C01-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC5-POS · 重复支付/处理中/改选作废

- AC：`PB-C01-AC5` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/pay
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

已支付订单再次发起支付：拒绝，所有状态、所有渠道统一提示「订单已支付，请勿重复支付」。支付尚未成功、仍在进行中时，再次发起同一种支付：幂等，不重复处理，提示「支付处理中」。支付未完成前，可在四种方式之间改选；原未完成支付直接作废，不产生扣款，订单状态与库存不变。支付完成后不可改选。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已支付，请勿重复支付」；「支付处理中」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 支付成功至已支付

#### 步骤 2 · 各渠道再次发起
对四渠道各一次 - HTTP `POST` `/api/me/orders/{orderId}/payments  # 待 C-000 契约确认`
- 契约状态：待 C-000
- 断言：一律 message=`订单已支付，请勿重复支付`；不新增多笔成功支付

#### 步骤 3 · 处理中幂等
- 建新待支付单；发起支付但不 simulate；同 channel 再发
- 断言：message=`支付处理中`；仅一笔处理中记录

#### 步骤 4 · 未完成前改选
- 原 channel=ALIPAY 处理中 → 改选 WECHAT 发起
- 断言：原未完成作废无扣款；最终仅新渠道可成功一次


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC5-POS`
- 证据写入 `runs/PB-C01-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC6-POS · 模拟支付可分成败；重放只成功一次；不落敏感卡号

- AC：`PB-C01-AC6` · PB：`PB-C01` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/pay
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

课程验收允许系统内模拟支付，不要求真实支付通道，也不要求跳转外部页面或展示真实二维码。模拟时须能明确区分「支付成功」和「支付失败」。系统不保存完整卡号、有效期、安全码；支付信息传输需加密。第三方已返回成功但系统未收到结果，或重复通知支付成功：只记一次支付成功，订单只转「已支付」一次。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC6-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 使用模拟支付区分 SUCCESS/FAIL（不跳转外部）
- HTTP `POST` `/api/me/orders/{orderId}/payments/{paymentId}/simulate  # 待 C-000；模拟成功/失败`
- 契约状态：待 C-000

#### 步骤 2 · 重复成功通知/重放
- 对同一 paymentId 再投递成功通知两次
- 断言：订单只转已支付一次；payment 成功记录唯一

#### 步骤 3 · 传输与落库
- 断言：DB/日志无完整卡号、有效期、安全码明文
- HTTPS/加密传输：见 C-037 专项；本用例记录请求走 BASE（本地可 HTTP，候选须按 C-039）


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC6-POS`
- 证据写入 `runs/PB-C01-AC6-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C01-AC7-CON · 取消与支付并发先成功者生效

- AC：`PB-C01-AC7` · PB：`PB-C01` · 类型：`CON` · 状态：**待执行**
- SRS：`5.1.11 / 5.3.7` · 场景：`V10 / W13`
- 实现任务：C-000、C-001、C-005、C-007、C-008、C-014、C-020、C-023 · 测试任务：C-031、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/buyer/orders
- SEQ：SEQ-C01
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

取消与支付并发：以先成功者为准。取消先成功则订单为「已取消」，支付失败，提示「订单已取消」。支付先成功则订单为「已支付」，之后的取消按已支付订单的取消规则处理，见 US-C04 / PB-C04。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已取消」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C01-AC7-CON`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 尚未冻结增量契约：新能力路径以「方法 + 资源意图」书写；标注「待 C-000」的路径不得当作已发布正式契约。
6. 禁止手改正式 24 小时阈值做演示；时钟边界用例必须用测试时钟注入（见 fixtures/数据准备与清理.md）。

### 步骤（可直接执行）

#### 步骤 1 · 建待支付单 orderId；准备 KA/KB

#### 步骤 2 · SEQ-C01 simultaneous
```bash
python3 scripts/barrier_runner.py --seq SEQ-C01 --mode simultaneous \
  --a-cmd "curl -sS -X POST '$BASE/api/me/orders/$OID/cancel' -H 'Authorization: Bearer $TA' -H 'Content-Type: application/json' -d '{"expectedStatus":"AWAITING_PAYMENT"}'" \
  --b-cmd "curl -sS -X POST '$BASE/api/me/orders/$OID/payments' -H 'Authorization: Bearer $TA' -H 'Content-Type: application/json' -d '{"channel":"ALIPAY"}' && curl -sS -X POST '$BASE/api/me/orders/$OID/payments/$PID/simulate' -H 'Authorization: Bearer $TA' -d '{"result":"SUCCESS"}'"
```
（支付路径待 C-000；命令为意图模板）

#### 步骤 3 · 断言合法结果之一
- 取消先成功：status=已取消；支付侧 message=`订单已取消`；回补一次；无退款
- 支付先成功：status=已支付；随后取消走 PB-C04 已支付退款规则
- 三种 mode（simultaneous/a_first/b_first）均跑并留 JSON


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

- `python3 scripts/reset_namespace.py --case-id PB-C01-AC7-CON`
- 证据写入 `runs/PB-C01-AC7-CON/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

