# PB-AG09 · AG-048 可执行用例（取消会话、手机号登录和发货校验）

> 所属阶段：**阶段 3** · 关联门禁：**G3 / AG-062** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG09-AC1-POS · 取消进行中会话返 200 canceled（不扣库不建单），同键成功重放优先返 200

- AC：`PB-AG09-AC1` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.4 / 4.6 / V25` · 验收场景：`V25` · 组内决策：`D-U06 / D-U26` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /checkout_sessions/{id}/cancel` 不存在返 404，进行中返 200、状态 `canceled`，不扣库、不建单。新请求取消 `completed/canceled` 均返 `405 invalid_request / SESSION_NOT_CANCELABLE`，不改变订单或库存。同键同体成功重放优先。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 取消进行中会话并验证同键重放
用键 `K_C1` 调用 HTTP `POST` `/checkout_sessions/{cs_1}/cancel` → 断言 `200`，`status == "canceled"`，完整权威字段，不建单不扣库；再用同键 `K_C1` 重放 → 断言仍 `200` + `Idempotent-Replayed: true`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT public_id, status, order_id, canceled_at FROM agent_checkout_session WHERE public_id = '<cs_1>';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-POS`
- 证据写入：`runs/PB-AG09-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC1-NEG · 取消不存在会话返 404，新请求取消 completed / canceled 终态均返 405 SESSION_NOT_CANCELABLE

- AC：`PB-AG09-AC1` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.4 / 4.6 / V25` · 验收场景：`V25` · 组内决策：`D-U06` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /checkout_sessions/{id}/cancel` 不存在返 404，进行中返 200、状态 `canceled`，不扣库、不建单。新请求取消 `completed/canceled` 均返 `405 invalid_request / SESSION_NOT_CANCELABLE`，不改变订单或库存。同键同体成功重放优先。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 不存在会话与两类终态新键取消
分别对不存在会话 `cs_missing`、已 `canceled` 会话 `cs_1` 与已 `completed` 会话 `cs_done` 用**新** UUID v4 键调用 HTTP `POST` `/checkout_sessions/{id}/cancel`。
- 断言：`cs_missing` 返 `404 SESSION_NOT_FOUND`；`cs_1` 与 `cs_done` 均返 `405`，`type="invalid_request"`、`code="SESSION_NOT_CANCELABLE"`、`param="status"`；`cs_done` 关联的 `shop_order` 与 `product.stock` 零变化。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT order_no, status FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<cs_done>');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-NEG`
- 证据写入：`runs/PB-AG09-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC1-CON · 会话 complete vs cancel 并发竞争：先成者胜且后到精确 405（SEQ-AG06）

- AC：`PB-AG09-AC1` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`4.5 / 4.6 / V25` · 验收场景：`V25` · 组内决策：`D-U06` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG06
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /checkout_sessions/{id}/cancel` 不存在返 404，进行中返 200、状态 `canceled`，不扣库、不建单。新请求取消 `completed/canceled` 均返 `405 invalid_request / SESSION_NOT_CANCELABLE`，不改变订单或库存。同键同体成功重放优先。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 SEQ-AG06 双会话栅栏
以 `a_first`、`b_first`、`simultaneous` 三种模式执行 `complete` vs `cancel` 竞争。
- 断言：`complete` 先成则 `cancel` 返 `405 SESSION_NOT_CANCELABLE` 且 1 单有效；`cancel` 先成则 `complete` 返 `405 INVALID_PARAMS` 且 0 单、库存不变。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT public_id, status, order_id FROM agent_checkout_session WHERE public_id = '<cs_race>';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC1-CON`
- 证据写入：`runs/PB-AG09-AC1-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC2-POS · 手机号验证码登录（复用自动建号与独立首次建号）与原用户名密码登录并存

- AC：`PB-AG09-AC2` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`3.3 B-017b / 4.7 / V26` · 验收场景：`V26` · 组内决策：`D-U03 / D-U20` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_EXISTING, BUYER_NEW_PHONE, BUYER_OTP_NEW
- 页面/入口：/login
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

保留用户名密码登录，新增手机号验证码登录。成功验码后未注册则按 PB-AG08 规则自动建号，已有账号直接复用，首次可引导设置或重置密码；失败不建号、不登录。未登录访问链接先登录，非本人 403。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 保留原用户名密码登录
以 `ag048_buyer_exist` + 密码登录 `POST /api/auth/login`。
- 断言：HTTP `200` 返回有效买家 JWT。

#### 步骤 2 · 自动建号用户首次验证码登录复用账号
对阶段 3 `complete` 自动建号的 `13804809001` 执行 Web 手机号验证码登录（实际 OTP 路由以 `AG-016`/`AG-029` 冻结为准）。
- 断言：直接复用原 `customer_id`，可在订单列表/详情看到 Agent 订单，并可引导设置密码。

#### 步骤 3 · 全新手机号独立首次验证码登录自动建号
以未下单过的 `13804809002` 完成验证码登录。
- 断言：成功自动建号（`username='13804809002'`、仅存密码哈希），随后可登录操作。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, username, phone, LEFT(password_hash, 4) AS hash_prefix FROM customer WHERE phone IN ('13804801001','13804809001','13804809002');
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-POS`
- 证据写入：`runs/PB-AG09-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC2-NEG · 验证码错误/过期/二次消费失败不建号不登录，且 OTP 表不存明文

- AC：`PB-AG09-AC2` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`4.7 / 6 安全 / V26` · 验收场景：`V26` · 组内决策：`D-U03` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_OTP_NEW
- 页面/入口：/login
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

保留用户名密码登录，新增手机号验证码登录。成功验码后未注册则按 PB-AG08 规则自动建号，已有账号直接复用，首次可引导设置或重置密码；失败不建号、不登录。未登录访问链接先登录，非本人 403。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 错误验证码与过期/重放验证码验证
对未注册手机号 `13804809009` 提交错误验证码；对已使用过的验证码再次提交。
- 断言：均返回 400/401 明确拒绝，不发 JWT，DB `customer` 中无 `13804809009`；核查 OTP 凭证表与后端日志不含明文验证码。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS ghost_user FROM customer WHERE phone = '13804809009'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-NEG`
- 证据写入：`runs/PB-AG09-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC2-AUTH · 未登录访问 permalink 先跳登录，非本人访问订单/补址返 403

- AC：`PB-AG09-AC2` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`AUTH` · 状态：**待执行**
- SRS：`3.3 B-017c / 4.7 / V26` · 验收场景：`V26` · 组内决策：`D-U03 / D-U29` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_EXISTING, BUYER_OTHER, P-STD-10
- 页面/入口：/orders/:orderId
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

保留用户名密码登录，新增手机号验证码登录。成功验码后未注册则按 PB-AG08 规则自动建号，已有账号直接复用，首次可引导设置或重置密码；失败不建号、不登录。未登录访问链接先登录，非本人 403。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「请先登录」；「无权操作该订单」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-AUTH`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 未登录访问 permalink_url 与订单接口
无登录态请求 `GET /api/me/orders/{orderId}` 与浏览器访问 `order.permalink_url`。
- 断言：接口返 `401`（「请先登录」），浏览器跳转登录页且不展示订单详情。

#### 步骤 2 · 非本人账号越权访问
以 `BUYER_OTHER` 登录，请求 `GET /api/me/orders/{orderId}`、发起支付、以及调用缺址补录接口。
- 断言：全部返回 `403`（订单详情/支付为「无权操作该订单」或「无权操作」），不泄露任何收货人与订单隐私。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, order_no, customer_id FROM shop_order WHERE id = <orderId>;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC2-AUTH`
- 证据写入：`runs/PB-AG09-AC2-AUTH/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC3-POS · 缺址 Agent 订单可先支付/确认/备货，买家补齐有效地址后发货成功并写运单

- AC：`PB-AG09-AC3` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`3.3 B-017d / 3.4 S-014 / 4.7 / V27` · 验收场景：`V27` · 组内决策：`D-U02` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_EXISTING, SELLER, P-STD-10, SHIP-WEB-SUPPLEMENT
- 页面/入口：/orders/:orderId、/admin/orders
- SEQ：—
- 证据分类：Mock / 真实 HTTP / 真实 MySQL

### 验收标准原文

本人可在发货前为缺址订单补地址，待支付和已支付均允许。缺地址可付款、确认、备货，但无有效地址严禁发货；本组发货返回 `409 ADDRESS_REQUIRED`，订单仍为备货完成，无运单。补齐后发货成功，已发货或已取消不能再补。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC3-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 缺址订单完成支付、确认与备货
对省略 `shipping_address` 生成的 Agent 订单，买家执行 `python3 scripts/run_helper_ag.py web_pay_order --account BUYER_EXISTING --order-id <ORDER_ID>`（HTTPS 模拟支付），商家依次执行 `CONFIRM` → `PREPARE`。
- 断言：待支付与已支付阶段均正常推进至 `PREPARED`。

#### 步骤 2 · 买家本人补址后商家发货成功
买家调用缺址补录 HTTP 接口（路由待 `AG-030`/`AG-031` 冻结）提交 `SHIP-WEB-SUPPLEMENT`；商家执行 `python3 scripts/run_helper_ag.py web_seller_action --order-id <ORDER_ID> --action SHIP --carrier-code SF --tracking-no SF0480001`。
- 断言：补址固化 `delivery_*` 快照；发货成功转 `SHIPPED` 并生成 `order_logistics` 运单。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **Mock / 真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, order_no, status, delivery_recipient, delivery_phone, delivery_detail FROM shop_order WHERE id = <orderId>;
SELECT * FROM order_logistics WHERE order_id = <orderId>;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC3-POS`
- 证据写入：`runs/PB-AG09-AC3-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC3-NEG · 缺址备货单商家发货返 409 ADDRESS_REQUIRED 无运单，已发货/已取消禁止再补址

- AC：`PB-AG09-AC3` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`3.4 S-014 / 4.7 / V27` · 验收场景：`V27` · 组内决策：`D-U02` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_EXISTING, SELLER, P-STD-10, SHIP-WEB-SUPPLEMENT
- 页面/入口：/admin/orders、/orders/:orderId
- SEQ：SEQ-AG07
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

本人可在发货前为缺址订单补地址，待支付和已支付均允许。缺地址可付款、确认、备货，但无有效地址严禁发货；本组发货返回 `409 ADDRESS_REQUIRED`，订单仍为备货完成，无运单。补齐后发货成功，已发货或已取消不能再补。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 缺址状态发货门禁
对 `PREPARED` 且 `delivery_*` 为空的 Agent 订单，商家调用 HTTP `POST` `/api/admin/orders/{orderId}/actions`（`action=SHIP`）。
- 断言：返回 HTTP `409`，含 `ADDRESS_REQUIRED`；订单仍为 `PREPARED`，`order_logistics` 0 行。

#### 步骤 2 · 已发货/已取消后禁止补址及并发竞争（SEQ-AG07）
对已 `SHIPPED` 与已 `CANCELLED` 订单再次调用补址接口必被拒绝；另通过 `barrier_runner.py` 验证 `SEQ-AG07` 补址 vs 发货锁同一订单无状态撕裂。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT status, delivery_recipient, delivery_detail FROM shop_order WHERE id = <orderId>;
SELECT COUNT(*) AS logi_cnt FROM order_logistics WHERE order_id = <orderId>;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC3-NEG`
- 证据写入：`runs/PB-AG09-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG09-AC4-PERSIST · 挑战 C 七态、模拟支付、退款、物流与按商品行售后全回归（REG-C-01）

- AC：`PB-AG09-AC4` · PB：`PB-AG09` · 阶段：`阶段 3` · 门禁：`G3 / AG-062` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`5.4 / 5.6 / REG-C-01` · 验收场景：`V27 / V30 / REG-C-01` · 组内决策：`D-U04 / D-U20` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-011、AG-012、AG-016、AG-019、AG-022、AG-023、AG-024、AG-029、AG-030、AG-031、AG-033、AG-034、AG-035、AG-044 · 测试任务：AG-048、AG-054、AG-055、AG-062、AG-058、AG-059
- Fixtures：BUYER_EXISTING, SELLER, P-STD-10, P-VAR-BLK
- 页面/入口：/buyer/orders、/admin/orders
- SEQ：SEQ-AG08
- 证据分类：Mock / 真实 HTTP / 真实 MySQL

### 验收标准原文

按挑战 C 七态完成客户下单、待支付、已支付、商家确认、备货完成、开始发货、交易完成。模拟支付、退款、物流和按商品行售后走原 Web，不新建 ACP 售后接口。回归既有 B/C 订单及超时取消。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「订单已支付，请勿重复支付」；「订单已有售后申请，不可取消」；「订单已完成，不可取消」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC4-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · Agent 订单完整走通挑战 C 七态与按行售后
对一笔含两件商品的 Agent 订单（`contract_version='A'`）依次走通：待支付 → HTTPS 模拟线上支付（四种渠道之一，重复支付提示「订单已支付，请勿重复支付」）→ 商家确认 → 备货完成 → 快递发货 → 物流查询 → 买家对第一行发起售后（此时商家取消被拒「订单已有售后申请，不可取消」）→ 买家确认收货（交易完成，商家取消被拒「订单已完成，不可取消」）。

#### 步骤 2 · 既有 Web C 单与历史 B 单零回归
同时回归既有 Web 下单、已支付整单取消退款、未支付 24h 超时取消与固定提示；确认系统未新增 ACP 支付/物流/售后端点，且零出现已废弃旧文案。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **Mock / 真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT contract_version, status, COUNT(*) AS cnt FROM shop_order GROUP BY contract_version, status;
SELECT * FROM after_sale_application ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG09-AC4-PERSIST`
- 证据写入：`runs/PB-AG09-AC4-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
