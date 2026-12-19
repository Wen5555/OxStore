# PB-AG08 · AG-048 可执行用例（手机号归属与原子下单）

> 所属阶段：**阶段 3** · 关联门禁：**G3 / AG-062** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG08-AC1-POS · complete 按 buyer.phone 复用旧号或自动建新号（仅存哈希），省略时复用会话号码

- AC：`PB-AG08-AC1` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.5` · 验收场景：`V24 / V26` · 组内决策：`D-U01` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, BUYER_NEW_PHONE, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

平台在下单前询问手机号和收货地址。`POST /checkout_sessions/{id}/complete` 用 `buyer.phone`，省略时本组复用会话手机号；均无有效号码则返回 `400 INVALID_PARAMS` 提示补全，不拿收件电话、姓名、邮箱或平台 ID 代替。已注册复用，未注册自动建号（用户名为手机号、随机初始密码，仅存哈希）。订单必须归属注册账号。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 已注册号复用
对会话 A 发起 `POST /checkout_sessions/{cs_A}/complete`（`buyer: {"phone":"13804801001"}`）。
- 断言：HTTP `200`，生成订单的 `customer_id` 等于 `ag048_buyer_exist` 的原 ID，`customer` 表无新增行。

#### 步骤 2 · 未注册新号自动建号
对会话 B 发起 `complete`（`buyer: {"phone":"13804809001"}`）。
- 断言：HTTP `200`，自动创建 `customer`（`username = '13804809001'`、`phone = '13804809001'`、`password_hash` 为 BCrypt `$2a$`/`$2b$` 哈希而非明文），订单归属该新账号。

#### 步骤 3 · 省略本次 buyer.phone 时复用会话号码
创建会话 C 时传入 `buyer.phone = 13804801001`，`complete` 传空 Body `{}`。
- 断言：复用会话号码成功建单并归属 `ag048_buyer_exist`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, username, phone, LEFT(password_hash, 4) AS hash_prefix FROM customer WHERE phone IN ('13804801001','13804809001');
SELECT id, order_no, customer_id, checkout_session_id, status FROM shop_order ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-POS`
- 证据写入：`runs/PB-AG08-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC1-NEG · 缺失有效 buyer.phone 返 400 INVALID_PARAMS，禁止用收件电话/姓名/邮箱/平台 ID 替代

- AC：`PB-AG08-AC1` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.4 / 4.5` · 验收场景：`V24 / V27` · 组内决策：`D-U01` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, SHIP-VALID
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

平台在下单前询问手机号和收货地址。`POST /checkout_sessions/{id}/complete` 用 `buyer.phone`，省略时本组复用会话手机号；均无有效号码则返回 `400 INVALID_PARAMS` 提示补全，不拿收件电话、姓名、邮箱或平台 ID 代替。已注册复用，未注册自动建号（用户名为手机号、随机初始密码，仅存哈希）。订单必须归属注册账号。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 仅传姓名/邮箱/平台 ID 与 shipping_address.phone 但缺 buyer.phone
创建无 `buyer` 的会话，调用 HTTP `POST` `/checkout_sessions/{id}/complete`，Body 传入 `buyer: {"id":"plat-u1","name":"张三","email":"a@b.com"}` 与 `shipping_address: {recipient, phone:"13904802222", address}`。
- 断言：返回 HTTP `400 INVALID_PARAMS`（`param="$.buyer.phone"`），提示补充手机号；不生成无主订单，不以 `13904802222` 建号，库存不变，会话保持 `in_progress`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS wrong_user FROM customer WHERE phone = '13904802222'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-NEG`
- 证据写入：`runs/PB-AG08-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC1-AUTH · 收件电话异于买家号码不改归属；历史重号或用户名冲突返 409 禁止错绑

- AC：`PB-AG08-AC1` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`AUTH` · 状态：**待执行**
- SRS：`5.4 / 5.6 / 4.5` · 验收场景：`V26 / V27` · 组内决策：`D-U01 / D-U03` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, BUYER_USERNAME_TAKEN, SHIP-VALID, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

平台在下单前询问手机号和收货地址。`POST /checkout_sessions/{id}/complete` 用 `buyer.phone`，省略时本组复用会话手机号；均无有效号码则返回 `400 INVALID_PARAMS` 提示补全，不拿收件电话、姓名、邮箱或平台 ID 代替。已注册复用，未注册自动建号（用户名为手机号、随机初始密码，仅存哈希）。订单必须归属注册账号。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-AUTH`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 收件电话与买家手机号不同
传入 `buyer.phone = 13804801001` 且 `shipping_address.phone = 13904802222` 执行 `complete`。
- 断言：订单 `customer_id` 归属 `13804801001`（`BUYER_EXISTING`），`delivery_phone = '13904802222'`。

#### 步骤 2 · 用户名冲突（13804808888 已被另一手机号账号用作 username）
在测试库预置 `username='13804808888', phone='13804801099'`，以 `buyer.phone='13804808888'` 发起 `complete`。
- 断言：返回 `409 INVALID_PARAMS`（`param="$.buyer.phone"`），整单回滚，绝不错绑或自动合并账号。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, order_no, customer_id, delivery_phone FROM shop_order ORDER BY id DESC LIMIT 3;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC1-AUTH`
- 证据写入：`runs/PB-AG08-AC1-AUTH/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC2-POS · shipping_address 有效则固化收货快照，省略仍可下单并待支付

- AC：`PB-AG08-AC2` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.5` · 验收场景：`V27` · 组内决策：`D-U02` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10, SHIP-VALID
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

可选 `shipping_address: {recipient, phone, address}` 有效则固化收货快照，无需回填；省略仍可下单、支付。本组已传但无效返回 400。发货前校验见 PB-AG09。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 带有效 shipping_address 下单
调用 HTTP `POST` `/checkout_sessions/{cs_1}/complete` 携带 `SHIP-VALID`。
- 断言：HTTP `200`，`shop_order.delivery_recipient/phone/detail` 完整落库，买家回 Web 无需重填地址。

#### 步骤 2 · 省略 shipping_address 下单
调用 HTTP `POST` `/checkout_sessions/{cs_2}/complete` 仅传 `buyer.phone`。
- 断言：HTTP `200`，订单为 `PENDING_PAYMENT` 且 `delivery_*` 为空（待补址），仍可线上支付。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT order_no, status, delivery_recipient, delivery_phone, delivery_detail FROM shop_order ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC2-POS`
- 证据写入：`runs/PB-AG08-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC2-NEG · complete 传入但无效的 shipping_address 返回 400 INVALID_PARAMS 且整单回滚

- AC：`PB-AG08-AC2` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.4 / 4.5` · 验收场景：`V27` · 组内决策：`D-U02` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10, SHIP-INVALID-BLANK
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

可选 `shipping_address: {recipient, phone, address}` 有效则固化收货快照，无需回填；省略仍可下单、支付。本组已传但无效返回 400。发货前校验见 PB-AG09。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 传入空白地址或缺字段的 shipping_address
调用 HTTP `POST` `/checkout_sessions/{cs_id}/complete`，传入 `SHIP-INVALID-BLANK`（空白 `address`）或缺失 `recipient`/`phone`。
- 断言：返回 `400 INVALID_PARAMS`（`param="$.shipping_address"`），整单回滚，库存不变，会话仍 `in_progress`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS cnt FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<cs_id>'); -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC2-NEG`
- 证据写入：`runs/PB-AG08-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC3-NEG · 第二行缺货整单回滚返 409 STOCK_NOT_ENOUGH，会话仍 in_progress 改量后重试成功

- AC：`PB-AG08-AC3` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.4 / 4.5 / V24` · 验收场景：`V24` · 组内决策：`D-U05` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER, BUYER_EXISTING, P-STD-10, P-LOW-2
- 页面/入口：/buyer/agent-checkout
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

事务按回执、会话、手机号与顾客、商品 ID 升序加锁；全部行通过才直接扣减 `product.stock`，不使用 `reserved_stock` 预占。缺货整单返 `409 STOCK_NOT_ENOUGH`，指出商品及原行下标，不产生订单或部分扣减，会话保持 `in_progress`，允许改量重试。改价按组内规则退回重新确认。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 创建两行会话后人为制造第二行缺货
创建会话 `[P-STD-10 × 2, P-LOW-2 × 2]`；随后商家将 `P-LOW-2` 库存改为 `1`；发起 `POST /checkout_sessions/{id}/complete`。
- 断言：返回 `409 STOCK_NOT_ENOUGH`，`param == "$.line_items[1].quantity"`，`message` 指出 `P-LOW-2` 的商品 ID；DB 中 `P-STD-10` 库存仍为 `10`（无半扣）、`shop_order` 新增 `0` 行、会话仍 `IN_PROGRESS`。

#### 步骤 2 · 更新会话改量后重试 complete 成功
调用 `POST /checkout_sessions/{id}` 将明细改为 `[P-STD-10 × 2, P-LOW-2 × 1]`，再以新键 `complete`。
- 断言：返回 `200 completed`，直接扣减 `product.stock`（`P-STD-10` 变 `8`、`P-LOW-2` 变 `0` 且 `AUTO_ZERO`），无 `reserved_stock`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock, status, offline_reason FROM product WHERE sku IN ('AG048-SKU-STD10','AG048-SKU-LOW2');
SELECT public_id, status, order_id FROM agent_checkout_session WHERE public_id = '<session_id>';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-NEG`
- 证据写入：`runs/PB-AG08-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC3-NEG2 · complete 时单价已变则整单拒绝返 409 INVALID_PARAMS 并退回重新确认

- AC：`PB-AG08-AC3` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.2 / 4.5 / V24` · 验收场景：`V24` · 组内决策：`D-U05` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

事务按回执、会话、手机号与顾客、商品 ID 升序加锁；全部行通过才直接扣减 `product.stock`，不使用 `reserved_stock` 预占。缺货整单返 `409 STOCK_NOT_ENOUGH`，指出商品及原行下标，不产生订单或部分扣减，会话保持 `in_progress`，允许改量重试。改价按组内规则退回重新确认。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-NEG2`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 创建会话后商家改价再 complete
以 `P-STD-10`（12.50 元）创建会话；商家将 `P-STD-10` 价格改为 `18.80` 元；发起 `complete`。
- 断言：返回 `409 INVALID_PARAMS`（`param == "$.line_items[0].unit_price"`），整单回滚，库存不变，0 单，会话保持 `in_progress`；更新会话刷新快照后再次 `complete` 按 1880 分成功建单。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT oi.unit_price, oi.line_amount FROM order_item oi JOIN shop_order so ON so.id=oi.order_id ORDER BY oi.id DESC LIMIT 3;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-NEG2`
- 证据写入：`runs/PB-AG08-AC3-NEG2/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC3-CON · 反向多商品并发 complete 按商品 ID 升序加锁无死锁（SEQ-AG05）

- AC：`PB-AG08-AC3` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`AG-000 §6 / 4.5` · 验收场景：`V24` · 组内决策：`D-U05` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-LOW-2, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG05
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

事务按回执、会话、手机号与顾客、商品 ID 升序加锁；全部行通过才直接扣减 `product.stock`，不使用 `reserved_stock` 预占。缺货整单返 `409 STOCK_NOT_ENOUGH`，指出商品及原行下标，不产生订单或部分扣减，会话保持 `in_progress`，允许改量重试。改价按组内规则退回重新确认。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 SEQ-AG05 反向顺序并发栅栏
会话 A `[P-LOW-2 × 2, P-STD-10 × 1]` 与会话 B `[P-STD-10 × 1, P-LOW-2 × 2]` 通过 `barrier_runner.py --seq SEQ-AG05 --mode simultaneous` 并发 `complete`。
- 断言：零 InnoDB 死锁；胜者 `200`，败者 `409 STOCK_NOT_ENOUGH` 且 `param` 对应败者请求中 `P-LOW-2` 的原始下标，败者对 `P-STD-10` 零扣减。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock FROM product WHERE sku IN ('AG048-SKU-LOW2','AG048-SKU-STD10');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC3-CON`
- 证据写入：`runs/PB-AG08-AC3-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC4-POS · complete 成功返原协议 order 对象、PENDING_PAYMENT 订单与 24h 超时单次回补

- AC：`PB-AG08-AC4` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.5 / 4.9` · 验收场景：`V24 / V27` · 组内决策：`D-U04 / D-U26` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-LOW-2
- 页面/入口：/orders/:orderId
- SEQ：SEQ-AG08
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

成功返 200、会话 `completed`、原协议 4.4 `order` 对象（`id/checkout_session_id/permalink_url`）；商城订单为 `PENDING_PAYMENT` 待支付。待支付满 24h 未付，自动取消并回补 `product.stock` 一次，不回退会话。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC4-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 核对建单响应与 DB 状态
`complete` 成功返回 `200`，`status == "completed"`，`order` 包含 `id`、`checkout_session_id`、`permalink_url`；DB `shop_order.status == 'PENDING_PAYMENT'`、`contract_version == 'A'`、`checkout_session_id` 关联当前会话。

#### 步骤 2 · 核对 24h 未付超时取消与单次回补（SEQ-AG08）
按 C-046 边界订单方式验证满 24h 未支付订单被 `SYSTEM` 自动取消：`shop_order.status = 'CANCELLED'`、`cancelled_by = 'SYSTEM'`，`product.stock` 仅回补 **1** 次（原 `AUTO_ZERO` 自动恢复 `ONLINE`），`agent_checkout_session.status` 仍保持 `COMPLETED` 不回退；同时验证与线上支付并发互斥。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT so.order_no, so.status, so.contract_version, so.cancelled_by, so.checkout_session_id, s.status AS sess_status FROM shop_order so JOIN agent_checkout_session s ON s.id=so.checkout_session_id ORDER BY so.id DESC LIMIT 3;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC4-POS`
- 证据写入：`runs/PB-AG08-AC4-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC5-CON · 已下单会话同键重放 200，异键重复/同键异体/回执清理后重试均返 409 ORDER_ALREADY_EXISTS 携原订单

- AC：`PB-AG08-AC5` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`5.1.2 / 5.4 / D-U30` · 验收场景：`V24` · 组内决策：`D-U07 / D-U10 / D-U30` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG09
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

同键同体有效重放返回原 200。本组对已下单的异键重复、同键异体、并发败者返回 `409 request_not_idempotent / ORDER_ALREADY_EXISTS`，在 `order` 中返回原订单对象，附 `Idempotent-Replayed: true`。回执清理后仍不得重复建单。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC5-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 同键同体重放返 200
重复发送首次成功的 `complete` 请求（同键同体）→ 断言 `200` + `Idempotent-Replayed: true` + 原 `order`。

#### 步骤 2 · 异键重复与回执清理后重试均返 409 原订单
换新 UUID v4 `Idempotency-Key` 再次 `complete` 该会话；并在独立测试库清理到期回执（`SEQ-AG09`）后再次 `complete`。
- 断言：均返回 `409`，`type="request_not_idempotent"`、`code="ORDER_ALREADY_EXISTS"`、头 `Idempotent-Replayed: true`、`order` 与首次 `200` 深度相等；`shop_order` 仍仅 1 笔，库存零二次扣减。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS cnt FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<session_id>'); -- 期望 1
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC5-CON`
- 证据写入：`runs/PB-AG08-AC5-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC6-CON · 10 线程同会话同键同体 complete 压测（SEQ-AG02）

- AC：`PB-AG08-AC6` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`7.2 / V24-02` · 验收场景：`V24` · 组内决策：`D-U07 / D-U09` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG02
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

分别以同键和异键发起 10 线程压测，检查会话关联订单数 1、库存差等于购买量。不同会话同手机号与首次 Web 登录并发时仅一账号；历史重号或用户名冲突需人工核实，禁止错绑。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 10 线程同键齐发 complete
运行 `python3 scripts/barrier_runner.py --seq SEQ-AG02 --mode n_way --workers 10 --cmd-template "python3 scripts/run_helper_ag.py complete_checkout --session-id <CS_ID> --buyer-json '{\"phone\":\"13804801001\"}' --idem <SAME_UUID>"`。
- 断言：10 次均返回 `200` 且 `order` 相同；1 次无重放头、9 次含 `Idempotent-Replayed: true`；DB 仅 1 单、库存差等于购买量。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS order_cnt FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<CS_ID>');
SELECT id, sku, stock FROM product WHERE sku = 'AG048-SKU-STD10';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON`
- 证据写入：`runs/PB-AG08-AC6-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC6-CON2 · 10 线程同会话异键 complete 压测（SEQ-AG03）

- AC：`PB-AG08-AC6` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`7.2 / V24-02 / D-U30` · 验收场景：`V24` · 组内决策：`D-U07 / D-U30` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-LOW-2
- 页面/入口：—
- SEQ：SEQ-AG03
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

分别以同键和异键发起 10 线程压测，检查会话关联订单数 1、库存差等于购买量。不同会话同手机号与首次 Web 登录并发时仅一账号；历史重号或用户名冲突需人工核实，禁止错绑。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON2`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 10 线程异键齐发 complete
运行 `python3 scripts/barrier_runner.py --seq SEQ-AG03 --mode n_way --workers 10 --cmd-template "python3 scripts/run_helper_ag.py complete_checkout --session-id <CS_ID> --buyer-json '{\"phone\":\"13804801001\"}' --idem {uuid}"`。
- 断言：恰好 1 个 `200`、9 个 `409 ORDER_ALREADY_EXISTS`（均带 `Idempotent-Replayed: true` 且 `order` 与 `200` 深度相等）；DB 仅 1 单、`P-LOW-2` 仅扣 1 次、409 不入 `agent_idempotency_record`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS order_cnt FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<CS_ID>');
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record WHERE resource_path = '/checkout_sessions/<CS_ID>/complete'; -- 期望 1
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON2`
- 证据写入：`runs/PB-AG08-AC6-CON2/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG08-AC6-CON3 · 不同会话同新手机号并发下单 + Web 首次验证码登录仅建唯一账号（SEQ-AG04）

- AC：`PB-AG08-AC6` · PB：`PB-AG08` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`5.4 / 7.2 / V26` · 验收场景：`V26` · 组内决策：`D-U01 / D-U03` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-010、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-033、AG-035 · 测试任务：AG-048、AG-050、AG-054、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_CONCURRENT_PHONE, P-STD-10
- 页面/入口：/login
- SEQ：SEQ-AG04
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

分别以同键和异键发起 10 线程压测，检查会话关联订单数 1、库存差等于购买量。不同会话同手机号与首次 Web 登录并发时仅一账号；历史重号或用户名冲突需人工核实，禁止错绑。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON3`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 SEQ-AG04 三路并发建号
两个不同 `in_progress` 会话使用全新未注册手机号 `13804809901` 并发 `complete`，同时发起 Web 端该手机号有效验证码登录。
- 断言：无 500 唯一键异常；`customer` 表 `phone='13804809901'` 仅 **1** 条记录；两笔订单与 Web 登录会话指向同一 `customer_id`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, username, phone FROM customer WHERE phone = '13804809901'; -- 期望恰好 1 行
SELECT DISTINCT customer_id FROM shop_order WHERE customer_id IN (SELECT id FROM customer WHERE phone = '13804809901');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG08-AC6-CON3`
- 证据写入：`runs/PB-AG08-AC6-CON3/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
