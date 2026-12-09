# PB-C06 · C-030 可执行用例

> 全部状态：**待执行**。地址 API 已按 C-000 §3（recipient / PUT / default）。

## PB-C06-AC1-POS · 多地址与默认规则

- AC：`PB-C06-AC1` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/addresses
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户可以配置多个收货地址，并选择其中一个作为默认地址。收货地址数量不设上限。默认地址最多一个；设新默认自动替换旧默认。第一个地址自动成为默认。删除默认地址后，允许暂时没有默认地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC1-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 新增多个地址；数量不设上限
- HTTP `POST` `/api/me/addresses`
- 契约状态：C-000 §3
- 第一个地址自动默认；设新默认自动替换旧默认；默认最多一个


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC1-POS`
- 证据写入 `runs/PB-C06-AC1-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC1-POS2 · 删除默认后允许暂时无默认

- AC：`PB-C06-AC1` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/addresses
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

客户可以配置多个收货地址，并选择其中一个作为默认地址。收货地址数量不设上限。默认地址最多一个；设新默认自动替换旧默认。第一个地址自动成为默认。删除默认地址后，允许暂时没有默认地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC1-POS2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 删除当前默认地址
- HTTP `DELETE` `/api/me/addresses/{addressId}`
- 契约状态：C-000 §3
- 允许暂时没有默认地址；数据一致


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC1-POS2`
- 证据写入 `runs/PB-C06-AC1-POS2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC2-POS · 地址必填字段校验通过

- AC：`PB-C06-AC2` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/addresses
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

收货地址字段为：收货人、电话、省市区、详细地址。收货人、电话、详细地址必填；省市区选填。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC2-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 提交收货人+电话+详细地址（省市区选填）成功
- HTTP `POST` `/api/me/addresses`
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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC2-POS`
- 证据写入 `runs/PB-C06-AC2-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC2-NEG · 缺收货人/电话/详细地址拒绝

- AC：`PB-C06-AC2` · PB：`PB-C06` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/addresses
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

收货地址字段为：收货人、电话、省市区、详细地址。收货人、电话、详细地址必填；省市区选填。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC2-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 缺必填字段创建/编辑
- **须明确拒绝，无固定原文**；数据不变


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC2-NEG`
- 证据写入 `runs/PB-C06-AC2-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC3-NEG · 未登录或操作他人地址无权操作

- AC：`PB-C06-AC3` · PB：`PB-C06` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/addresses
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

地址的新增、编辑、删除和设置默认，在客户个人中心的「收货地址」页。仅本人可增删改查。未登录或操作他人地址：拒绝，提示「无权操作」，数据不变。商家只读客户收货地址，不可代改。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「无权操作」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC3-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 未登录 / CUSTOMER_B 改 A 地址
- HTTP `PUT` `/api/me/addresses/{addressId}`
- 设默认：HTTP `PUT` `/api/me/addresses/{addressId}/default`（C-000 §3，无 Body）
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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC3-NEG`
- 证据写入 `runs/PB-C06-AC3-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC3-NEG2 · 商家不可代改客户地址

- AC：`PB-C06-AC3` · PB：`PB-C06` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/admin
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

地址的新增、编辑、删除和设置默认，在客户个人中心的「收货地址」页。仅本人可增删改查。未登录或操作他人地址：拒绝，提示「无权操作」，数据不变。商家只读客户收货地址，不可代改。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC3-NEG2`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 商家尝试改客户地址
- 只读或拒绝；**须明确拒绝，无固定原文**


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC3-NEG2`
- 证据写入 `runs/PB-C06-AC3-NEG2/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC4-POS · 默认交易地点与收货地址独立

- AC：`PB-C06-AC4` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/profile
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

注册时的「默认交易地点」与「收货地址」是两个独立数据。默认交易地点不升级为收货地址，互不覆盖、互不迁移。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC4-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 改默认交易地点不影响收货地址簿
#### 步骤 2 · 改收货地址不影响注册默认交易地点；互不迁移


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC4-POS`
- 证据写入 `runs/PB-C06-AC4-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC5-POS · 下单必选址并固化配送地址

- AC：`PB-C06-AC5` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT, ADDR-A-2
- 页面：/buyer/checkout
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

下单时必须选择一个收货地址，不是发货时才需要。默认地址自动带出，客户可改选其他地址。未选地址时不能下单，提示「请选择收货地址」。下单成功即把所选收货地址固化为该订单的配送地址。收货地址不写入订单快照。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「下单成功」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC5-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 默认地址自动带出；可改选其他地址后下单
- HTTP `POST` `/api/me/orders`
- 契约状态：已有(B)；Body 含 addressId（C-000 必填）
- 下单成功固化配送地址；收货地址不写入订单商品快照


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC5-POS`
- 证据写入 `runs/PB-C06-AC5-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC5-NEG · 未选收货地址不能下单

- AC：`PB-C06-AC5` · PB：`PB-C06` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/checkout
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

下单时必须选择一个收货地址，不是发货时才需要。默认地址自动带出，客户可改选其他地址。未选地址时不能下单，提示「请选择收货地址」。下单成功即把所选收货地址固化为该订单的配送地址。收货地址不写入订单快照。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：「请选择收货地址」
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC5-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 不传/不选 addressId 下单
- HTTP `POST` `/api/me/orders`
- 契约状态：已有(B)；Body 含 addressId（C-000 必填）
- message=`请选择收货地址`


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC5-NEG`
- 证据写入 `runs/PB-C06-AC5-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC6-POS · 地址簿变更不影响已固化本单地址

- AC：`PB-C06-AC6` · PB：`PB-C06` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端 / 真实MySQL

### 验收标准原文

订单生成后、发货前，不可改这一单的配送地址。地址簿的增删改不影响已生成订单上已固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC6-POS`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 下单固化后修改/删除地址簿对应项
- HTTP `PUT` `/api/me/addresses/{addressId}`
- 契约状态：C-000 §3 / - HTTP `DELETE` `/api/me/addresses/{addressId}`
- 契约状态：C-000 §3
- 本单配送地址保持下单时固化值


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC6-POS`
- 证据写入 `runs/PB-C06-AC6-POS/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

## PB-C06-AC6-NEG · 发货前不可改本单配送地址

- AC：`PB-C06-AC6` · PB：`PB-C06` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.8 / 5.1.13 / 5.3.3` · 场景：`V15 / W18`
- 实现任务：C-000、C-002、C-005、C-006、C-013、C-020、C-021、C-022 · 测试任务：C-032、C-034、C-035、C-036、C-037、C-043
- 角色/会话：见步骤
- Fixtures：ADDR-A-DEFAULT
- 页面：/buyer/orders
- SEQ：—
- 证据分类：真实后端

### 验收标准原文

订单生成后、发货前，不可改这一单的配送地址。地址簿的增删改不影响已生成订单上已固化的配送地址。

### 文案/标签语义分类（禁止机械摘引号）

- **必须匹配的接口提示（fixedMessages）**：（本 AC 无强制成功/失败提示，或见步骤内 assert；无固定原文处写「须明确拒绝，无固定原文」）
- **禁止作为状态/中间态/旧规则出现**：「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」
- **UI 状态标签（非错误提示）**：待支付；已支付；备货完成；开始发货；已完成；已取消；待处理；已处理；已揽收；运输中；派送中；已签收（按本用例断言）

### 前置

1. 被测候选优先 develop（或已集成挑战 C 的分支）；记录 C030_SUT_SHA。
2. 独立测试库名 oxstore_c030_* / oxstore_test_*；已跑 scripts/prepare_fixtures.py 且 ready=true。
3. 用例前：`python3 scripts/reset_namespace.py --case-id PB-C06-AC6-NEG`
4. Authorization 使用对应会话 JWT；需幂等的请求带新 UUID Idempotency-Key（重试用同键）。
5. C-000 公共开发约定已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；§8 五人评审未留痕。本用例 PATH/字段/表名已按 C-000 §3 与 V9 对齐；断言语义不变。
6. 禁止手改正式 24 小时常量做演示。C-000 **未定义** `POST /api/test/clock` 与 `POST /api/admin/jobs/unpaid-timeout/run`；24h 边界用 C-046 `add-boundary-order --due-in-seconds N` + 等待后台扫描（或写命令到期兜底），见 fixtures/数据准备与清理.md。

### 步骤（可直接执行）

#### 步骤 1 · 订单生成后、发货前尝试改本单配送地址
- **须明确拒绝，无固定原文**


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

- `python3 scripts/reset_namespace.py --case-id PB-C06-AC6-NEG`
- 证据写入 `runs/PB-C06-AC6-NEG/`（请求响应脱敏 JSON、SQL 快照、可选截图）

---

