# PB-AG02 · AG-048 可执行用例（商户级幂等与错误处理）

> 所属阶段：**阶段 1（贯穿 1～4）** · 关联门禁：**G1 / AG-060、G3 / AG-062** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG02-AC1-NEG · 所有 POST 缺失或非法 Idempotency-Key 返 400（param=$.headers.Idempotency-Key）

- AC：`PB-AG02-AC1` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.1 / 5.1.2` · 验收场景：`V19` · 组内决策：`D-U08 / D-U22` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

所有 POST（含 Chat）携带 UUID v4 `Idempotency-Key`，长度 ≤255。本组非法键返 `400 INVALID_PARAMS`，`param=$.headers.Idempotency-Key`；GET 和 PUT 无此要求。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 非法键矩阵测试
依次向 HTTP `POST` `/carts`、`POST` `/checkout_sessions`、`POST` `/api/agent/chat` 发送以下 `Idempotency-Key`：缺失、空串、`not-a-uuid`、UUID v1（`00000000-0000-1000-8000-000000000000`）、超 255 字符字符串。
- 断言：全部返回 HTTP `400`，`type="invalid_request"`、`code="INVALID_PARAMS"`、`param="$.headers.Idempotency-Key"`，不落回执、不调用业务或模型。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC1-NEG`
- 证据写入：`runs/PB-AG02-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC1-POS · GET 与 PUT 不强制要求 Idempotency-Key

- AC：`PB-AG02-AC1` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.1` · 验收场景：`V19 / V21` · 组内决策：`D-U22` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

所有 POST（含 Chat）携带 UUID v4 `Idempotency-Key`，长度 ≤255。本组非法键返 `400 INVALID_PARAMS`，`param=$.headers.Idempotency-Key`；GET 和 PUT 无此要求。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 不带 Idempotency-Key 执行 GET / PUT
带合法商户 Bearer 与 `API-Version: 2026-11-19`，不带 `Idempotency-Key` 调用 HTTP `GET` `/api/agent/feed`、`GET` `/carts/{id}`、`PUT` `/carts/{id}` 与 `GET` `/checkout_sessions/{id}`。
- 断言：不被网关以缺少 `Idempotency-Key` 拒绝，正常返回业务状态码（200/404 等）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS put_idem FROM agent_idempotency_record WHERE http_method IN ('GET','PUT'); -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC1-POS`
- 证据写入：`runs/PB-AG02-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC2-POS · 同键同体与键序/空白等价 JSON 重放原 2xx 且不重复执行业务（密钥不入库）

- AC：`PB-AG02-AC2` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.2 / 4.1` · 验收场景：`V19 / V23` · 组内决策：`D-U09 / D-U22` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

商户、方法、资源路径和 key 联合隔离；同键跨接口互不干扰。同键同体成功重放返回原响应和 `Idempotent-Replayed: true`，不再建车、建会话、下单或调用模型。并发首写串行，成功回执与业务写入同事务。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 首次 POST 成功写回执
生成新 UUID v4 键 `K1`，发送 HTTP `POST` `/checkout_sessions`，Body `{"buyer":{"phone":"13804801001"},"line_items":[{"id":"${PID_P_STD_10}","quantity":1}]}`。
- 断言：HTTP `201`，响应头**不含** `Idempotent-Replayed`；DB `agent_idempotency_record` 新增 1 行，且 `merchant_id` 为公开标识（如 `acp-platform`），**绝不等于** `AGENT_MERCHANT_API_KEY`。

#### 步骤 2 · 同键同体（JSON 键顺序与空白不同）重放
用同一 `K1` 再次 `POST` `/checkout_sessions`，Body 调整键序与空白：`{ "line_items": [{"quantity": 1, "id": "${PID_P_STD_10}"}], "buyer": {"phone": "13804801001"} }`。
- 断言：返回与首次完全一致的 `201` 与相同会话 `id`，响应头含 `Idempotent-Replayed: true`，`agent_checkout_session` 与 `agent_idempotency_record` 行数均未增加。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, merchant_id, http_method, resource_path, idempotency_key, response_status, expires_at FROM agent_idempotency_record ORDER BY id DESC LIMIT 5;
SELECT COUNT(*) AS leaked FROM agent_idempotency_record WHERE merchant_id = '${AG048_MERCHANT_API_KEY}'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-POS`
- 证据写入：`runs/PB-AG02-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC2-BND · 商户、方法、规范化资源路径与 Key 四维隔离（跨商户/跨接口同键互不干扰）

- AC：`PB-AG02-AC2` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`BND` · 状态：**待执行**
- SRS：`5.1.2 / AG-000 §5` · 验收场景：`V19 / V23` · 组内决策：`D-U09` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, MERCHANT_B, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

商户、方法、资源路径和 key 联合隔离；同键跨接口互不干扰。同键同体成功重放返回原响应和 `Idempotent-Replayed: true`，不再建车、建会话、下单或调用模型。并发首写串行，成功回执与业务写入同事务。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 同键跨资源路径互不干扰
用同一 UUID v4 `K_SHARED` 先 `POST /carts`，再 `POST /checkout_sessions`，再 `POST /checkout_sessions/{id}/complete`。
- 断言：三个请求均独立执行成功，各自产生一条回执记录，均不触发重放或冲突。

#### 步骤 2 · 尾部斜杠路径归一化一致
对 `POST /checkout_sessions/{id}/` 与 `POST /checkout_sessions/{id}` 用同键同体请求。
- 断言：归一化后命中同一作用域并正确重放。

#### 步骤 3 · 跨商户同键隔离
分别以 `MERCHANT_A` 与 `MERCHANT_B`（不同 `merchant_id`）使用同一 `K_SHARED` 请求同一路径。
- 断言：两者互不命中对方回执，`uk_agent_idem_scope` 按 `(merchant_id, http_method, resource_path, idempotency_key)` 独立存储。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT merchant_id, http_method, resource_path, idempotency_key, response_status FROM agent_idempotency_record WHERE idempotency_key = '<K_SHARED>';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-BND`
- 证据写入：`runs/PB-AG02-AC2-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC2-CON · 同键同体并发首写串行化：败者回滚并从胜者回执重放（SEQ-AG01）

- AC：`PB-AG02-AC2` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`CON` · 状态：**待执行**
- SRS：`5.1.2 / 4.1` · 验收场景：`V19 / V24` · 组内决策：`D-U09` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG01
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

商户、方法、资源路径和 key 联合隔离；同键跨接口互不干扰。同键同体成功重放返回原响应和 `Idempotent-Replayed: true`，不再建车、建会话、下单或调用模型。并发首写串行，成功回执与业务写入同事务。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 SEQ-AG01 栅栏并发
运行 `python3 scripts/barrier_runner.py --seq SEQ-AG01 --mode n_way --workers 5 --cmd-template "python3 scripts/run_helper_ag.py create_cart --product P-STD-10 --qty 1 --idem <FIXED_UUID>"`。
- 断言：5 个线程均收到相同的 `201` 响应体与同一 `cart_id`；恰好 1 个无重放头、4 个含 `Idempotent-Replayed: true`；DB 中 `agent_cart` 与 `agent_idempotency_record` 各仅 1 行，败者写入完全回滚。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record WHERE idempotency_key = '<FIXED_UUID>'; -- 期望 1
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC2-CON`
- 证据写入：`runs/PB-AG02-AC2-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC3-BND · 会话关联回执进行中超 24h 不可清理，终态后再保留 24h（SEQ-AG09）

- AC：`PB-AG02-AC3` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`BND` · 状态：**待执行**
- SRS：`5.1.2 / V11 触发器` · 验收场景：`V23` · 组内决策：`D-U10` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：SEQ-AG09
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

会话关联缓存至少保留至会话终态。本组终态后再保留 24h，其他无关联会话的成功回执保留 24h；4xx/5xx 不缓存。会话超过 24h 尚在进行时，重试创建仍返回原会话。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC3-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 验证进行中会话回执 expires_at 为 NULL 且禁止提前清理
执行 `POST /checkout_sessions` 创建 `IN_PROGRESS` 会话，查 `agent_idempotency_record.expires_at` 必为 `NULL`；尝试 SQL `DELETE` 该回执应被 V11 `trg_agent_idem_delete` 拒绝；会话创建时间超过 24h 仍 `in_progress` 时用同键同体重试创建，仍返原 201 会话与 `Idempotent-Replayed: true`。

#### 步骤 2 · 验证终态后自动写入 expires_at = terminal_at + 24h
将该会话 `complete` 或 `cancel`，验证 `trg_agent_session_after_update` 自动将关联回执的 `expires_at` 更新为 `COALESCE(completed_at, canceled_at) + INTERVAL 24 HOUR`；到期前删除仍被拒绝，到期后允许清理且不破坏已完成订单的唯一会话防重。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT r.id, r.checkout_session_id, s.status, s.completed_at, s.canceled_at, r.created_at, r.expires_at FROM agent_idempotency_record r LEFT JOIN agent_checkout_session s ON s.id = r.checkout_session_id ORDER BY r.id DESC LIMIT 10;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC3-BND`
- 证据写入：`runs/PB-AG02-AC3-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC3-NEG · 4xx / 5xx 失败响应不缓存且回滚业务写入，修正后同键重试成功

- AC：`PB-AG02-AC3` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.2 / AG-000 §5` · 验收场景：`V19 / V24` · 组内决策：`D-U10` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-CUSTOM
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

会话关联缓存至少保留至会话终态。本组终态后再保留 24h，其他无关联会话的成功回执保留 24h；4xx/5xx 不缓存。会话超过 24h 尚在进行时，重试创建仍返回原会话。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 发送失败请求（如定制品 400 或超库存 409）
使用新 UUID v4 `K_RETRY` 发送 HTTP `POST` `/carts`（含 `P-CUSTOM` 触发 400）。
- 断言：返回 `400 INVALID_PARAMS`，DB `agent_idempotency_record` 无 `K_RETRY` 记录，`product.stock` 与 `agent_cart` 零变更。

#### 步骤 2 · 修正请求体后复用同一 K_RETRY 重试
将商品改为合法 `P-STD-10 × 1`，仍带 `K_RETRY` 再次 `POST` `/carts`。
- 断言：返回 `201`，无 `Idempotent-Replayed` 头，DB 写入 1 条回执与 1 条购物车。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT idempotency_key, response_status FROM agent_idempotency_record WHERE idempotency_key = '<K_RETRY>'; -- 仅 1 条 201
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC3-NEG`
- 证据写入：`runs/PB-AG02-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC4-NEG · 普通同键异体（含数组顺序变更）返 400 INVALID_PARAMS 且不覆盖原回执

- AC：`PB-AG02-AC4` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.2 / AG-000 §4.2` · 验收场景：`V19` · 组内决策：`D-U09` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10, P-VAR-BLK
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

通常返回 `type/code/message/param` 四字段错误。本组有效同键异体若为已成功下单请求，按 PB-AG08 返回 409 和原订单；其余返回 400，不覆盖原回执。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC4-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 同键发送不同请求体（包括调换 line_items 数组顺序）
用已成功的 `POST /carts` 键 `K1`，发送不同数量或交换 `line_items` 顺序的请求。
- 断言：返回 HTTP `400`，四字段 JSON：`type="invalid_request"`、`code="INVALID_PARAMS"`、`param="$.headers.Idempotency-Key"`，`message` 可读（绝非笼统「失败」），无 `Idempotent-Replayed` 头，无 `order` 字段。

#### 步骤 2 · 验证原回执未被覆盖
再用 `K1` 发回原始请求体。
- 断言：仍成功重放原始 `201` 响应（`Idempotent-Replayed: true`）。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT idempotency_key, request_digest, response_status FROM agent_idempotency_record WHERE idempotency_key = '<K1>';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC4-NEG`
- 证据写入：`runs/PB-AG02-AC4-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG02-AC4-NEG2 · 已成功 complete 的同键异体返 409 ORDER_ALREADY_EXISTS 携原订单与重放头

- AC：`PB-AG02-AC4` · PB：`PB-AG02` · 阶段：`阶段 1（贯穿 1～4）` · 门禁：`G1 / AG-060、G3 / AG-062` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.2 / D-U30` · 验收场景：`V24` · 组内决策：`D-U09 / D-U30` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-003、AG-004、AG-005、AG-012、AG-015、AG-019、AG-022、AG-023、AG-024、AG-033 · 测试任务：AG-048、AG-049、AG-050、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

通常返回 `type/code/message/param` 四字段错误。本组有效同键异体若为已成功下单请求，按 PB-AG08 返回 409 和原订单；其余返回 400，不覆盖原回执。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC4-NEG2`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 首次 complete 成功建单
以 `K_DONE` 成功调用 HTTP `POST` `/checkout_sessions/{id}/complete`（`buyer.phone=13804801001`），记录首次 `200` 响应中的 `order` 对象。

#### 步骤 2 · 同键 K_DONE 携带不同请求体再次 complete
用同一 `K_DONE` 但改为不同 `shipping_address` 再次调用 HTTP `POST` `/checkout_sessions/{id}/complete`。
- 断言：返回 HTTP `409`，`type="request_not_idempotent"`、`code="ORDER_ALREADY_EXISTS"`，响应头含 `Idempotent-Replayed: true`，`order` 对象与首次 `200` 深度相等；`shop_order` 仍仅 1 单，库存无二次扣减。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS cnt FROM shop_order WHERE checkout_session_id = (SELECT id FROM agent_checkout_session WHERE public_id = '<session_id>'); -- 期望 1
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG02-AC4-NEG2`
- 证据写入：`runs/PB-AG02-AC4-NEG2/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
