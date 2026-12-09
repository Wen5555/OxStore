# PB-C05 · C-030 可执行用例

> 全部状态：**待执行**。

## PB-C05-AC1-POS · 快递发货升级开始发货状态

- AC：`PB-C05-AC1` · PB：`PB-C05` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

系统支持订单商品的线下配送。线下配送 = 快递物流。挑战 B 的「线下面交付」废除，当面交付废除。线下配送升级现有的「开始发货」状态，不是另建一条配送记录。订单进入「开始发货」，即表示商家已通过快递发货。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 备货完成；商家 SHIP（服务商+运单）
```bash
python3 scripts/run_helper.py place_awaiting_payment --product P-ON-10 --qty 1 --address ADDR-A-DEFAULT
```→```bash
python3 scripts/run_helper.py pay_success --order ${orderId} --method ALIPAY
```→CONFIRM→PREPARE
- HTTP `POST` `/api/admin/orders/{orderId}/actions`
- 契约状态：已有(B)+C-000 SHIP 字段 action=SHIP body 含 carrierCode+trackingNo
- status=`开始发货`；表示已通过快递发货；废除当面交付；不另建配送记录实体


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC1-POS`
- 证据写入 `runs/PB-C05-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC2-POS · 整单发货无运费

- AC：`PB-C05-AC2` · PB：`PB-C05` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

配送按整单，不支持部分发货，也不按商品拆成多个包裹、多个服务商。线下配送由商家执行，客户不选择要不要配送。线下配送不产生运费，不计入订单总金额。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 多商品单一次 SHIP 成功
- 总金额不含运费；客户无「是否配送」选项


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC2-POS`
- 证据写入 `runs/PB-C05-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC2-NEG · 拒绝部分发货/多包裹拆分

- AC：`PB-C05-AC2` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, P-ON-5
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

配送按整单，不支持部分发货，也不按商品拆成多个包裹、多个服务商。线下配送由商家执行，客户不选择要不要配送。线下配送不产生运费，不计入订单总金额。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 尝试按明细部分发货或多个服务商拆包
- **须明确拒绝，无固定原文** 或无入口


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC2-NEG`
- 证据写入 `runs/PB-C05-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC3-NEG · 未支付不可发货

- AC：`PB-C05-AC3` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

开始配送前，订单必须处于「备货完成」。尚未支付的订单不能开始配送，提示「订单尚未支付，无法发货」。开始配送时必须已有该订单固化的收货地址。商家发货时不再录入收货信息，直接使用订单固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单尚未支付，无法发货」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 待支付单 SHIP
- HTTP `POST` `/api/admin/orders/{orderId}/actions`
- 契约状态：已有(B)+C-000 SHIP 字段 carrierCode+trackingNo
- message=`订单尚未支付，无法发货`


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG`
- 证据写入 `runs/PB-C05-AC3-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC3-NEG2 · 非备货完成不可发货

- AC：`PB-C05-AC3` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

开始配送前，订单必须处于「备货完成」。尚未支付的订单不能开始配送，提示「订单尚未支付，无法发货」。开始配送时必须已有该订单固化的收货地址。商家发货时不再录入收货信息，直接使用订单固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已支付/商家确认等非备货完成态 SHIP
- **须明确拒绝，无固定原文**；保持原状态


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG2`
- 证据写入 `runs/PB-C05-AC3-NEG2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC3-NEG3 · 无固化收货地址不可发货

- AC：`PB-C05-AC3` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

开始配送前，订单必须处于「备货完成」。尚未支付的订单不能开始配送，提示「订单尚未支付，无法发货」。开始配送时必须已有该订单固化的收货地址。商家发货时不再录入收货信息，直接使用订单固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG3`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 异常数据：订单无固化配送地址时 SHIP
- **须明确拒绝，无固定原文**；商家发货不再录入收货信息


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG3`
- 证据写入 `runs/PB-C05-AC3-NEG3/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC3-NEG4 · 已取消不可发货

- AC：`PB-C05-AC3` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

开始配送前，订单必须处于「备货完成」。尚未支付的订单不能开始配送，提示「订单尚未支付，无法发货」。开始配送时必须已有该订单固化的收货地址。商家发货时不再录入收货信息，直接使用订单固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「订单已取消，不可发货」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG4`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 已取消订单 SHIP
- message=`订单已取消，不可发货`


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC3-NEG4`
- 证据写入 `runs/PB-C05-AC3-NEG4/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC4-POS · 预置服务商+非空运单号发货成功

- AC：`PB-C05-AC4` · PB：`PB-C05` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10, ADDR-A-DEFAULT
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

发货时必须选择物流服务商并填写运单号。服务商是系统预置名单，不是商家手工填写名称；预置名单至少包含顺丰。「顺丰等」中的「等」是举例，不强制提供其他特定服务商。运单号仅要求非空，不校验格式。未选择服务商或未填写运单号时，不能从「备货完成」推进到「开始发货」，提示「请选择物流服务商并填写运单号」，订单保持「备货完成」，库存不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 预置名单含顺丰；选 SF + 非空运单 SHIP 成功 → 开始发货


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC4-POS`
- 证据写入 `runs/PB-C05-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC4-NEG · 缺服务商或运单号不可发货

- AC：`PB-C05-AC4` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

发货时必须选择物流服务商并填写运单号。服务商是系统预置名单，不是商家手工填写名称；预置名单至少包含顺丰。「顺丰等」中的「等」是举例，不强制提供其他特定服务商。运单号仅要求非空，不校验格式。未选择服务商或未填写运单号时，不能从「备货完成」推进到「开始发货」，提示「请选择物流服务商并填写运单号」，订单保持「备货完成」，库存不变。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「请选择物流服务商并填写运单号」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC4-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 缺服务商或运单号 SHIP
- message=`请选择物流服务商并填写运单号`；保持备货完成；库存不变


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC4-NEG`
- 证据写入 `runs/PB-C05-AC4-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC5-POS · 发货后运单号可覆盖更正

- AC：`PB-C05-AC5` · PB：`PB-C05` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

「开始发货」之后，服务商不可更换。运单号允许商家更正，更正后直接覆盖，不保留旧记录。课程验收不要求真实对接顺丰接口。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货后更正运单号
- HTTP `PUT` `/api/admin/orders/{orderId}/tracking-number`（C-000 §3）
- Body：`{"trackingNo":"SF9999999999"}`
- 直接覆盖；不保留旧记录；不要求真实顺丰对接
- 承运商列表：`GET` `/api/logistics/carriers`（预置含 SF）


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC5-POS`
- 证据写入 `runs/PB-C05-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC5-NEG · 发货后服务商不可更换

- AC：`PB-C05-AC5` · PB：`PB-C05` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

「开始发货」之后，服务商不可更换。运单号允许商家更正，更正后直接覆盖，不保留旧记录。课程验收不要求真实对接顺丰接口。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC5-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 开始发货后尝试更换服务商
- **须明确拒绝，无固定原文**；服务商保持原值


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC5-NEG`
- 证据写入 `runs/PB-C05-AC5-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C05-AC6-POS · 配送异常停在开始发货不回补

- AC：`PB-C05-AC6` · PB：`PB-C05` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2.3 / 5.2.8` · 场景：`V14 / W17`
- 实现任务：C-000、C-001、C-011、C-014、C-015、C-016、C-027 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：P-ON-10
- 页面：/admin/orders
- SEQ：—
- 证据分类：Mock / 真实后端 / 真实MySQL

### 验收标准原文

配送失败或客户拒收：订单停在「开始发货」，不改变状态，不回补库存，提示「配送异常，请等待商家处理」。若需进一步处理（如拒收后退回），走售后流程，由售后退货回补库存。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「配送异常，请等待商家处理」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C05-AC6-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 模拟配送失败/拒收
- message=`配送异常，请等待商家处理`；订单停在开始发货；不回补库存；进一步走售后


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

- `python3 scripts/reset_namespace.py --case-id PB-C05-AC6-POS`
- 证据写入 `runs/PB-C05-AC6-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

