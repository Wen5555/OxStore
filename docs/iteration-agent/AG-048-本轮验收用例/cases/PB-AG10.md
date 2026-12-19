# PB-AG10 · AG-048 可执行用例（国产大模型与只读咨询）

> 所属阶段：**阶段 4** · 关联门禁：**G4 / AG-063** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG10-AC1-POS · Chat 合法输入返 200 answer，products 仅列相关商品且无关联返 []

- AC：`PB-AG10-AC1` · PB：`PB-AG10` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`POS` · 状态：**待执行**
- SRS：`5.5 / 4.8` · 验收场景：`V28` · 组内决策：`D-U17` · 外部依赖：`E-04`
- 实现任务：AG-000、AG-001、AG-022、AG-023、AG-024、AG-039、AG-040、AG-041、AG-042、AG-045、AG-046、AG-047 · 测试任务：AG-048、AG-056、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, P-VAR-BLK, P-VAR-WHT
- 页面/入口：/admin/agent-sandbox
- SEQ：—
- 证据分类：真实 HTTP / 真实模型

### 验收标准原文

`POST /api/agent/chat` 输入 `session_id`、`question` 和可选 `context`（`product_id/history`）。本组缺失必填值、问题空白或超 2000 字符返回 400。正常响应 `answer`；可选 `products` 只表示回答涉及的商品，本组无关联时返 `[]`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 带商品关联的咨询
HTTP `POST` `/api/agent/chat`（带 UUID v4 `Idempotency-Key`），输入 `session_id`、`question: "对比曜石黑和月影白两款陶瓷马克杯的容量和釉面工艺"`。
- 断言：HTTP `200`，`answer` 非空且准确，`products` 仅包含 `P-VAR-BLK` 与 `P-VAR-WHT` 的 ID 字符串。

#### 步骤 2 · 纯政策无关联商品的咨询
询问「商城支持哪几种线上支付方式？」。
- 断言：HTTP `200`，`answer` 准确列出四种线上支付，`products` 返回空数组 `[]`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, session_id, provider, model, model_called, fallback_used, guard_blocked FROM agent_chat_audit_log ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-POS`
- 证据写入：`runs/PB-AG10-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG10-AC1-NEG · Chat 缺失 session_id、空白 question 或超 2000 字符返 400 INVALID_PARAMS

- AC：`PB-AG10-AC1` · PB：`PB-AG10` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`NEG` · 状态：**待执行**
- SRS：`4.8 / 5.5` · 验收场景：`V29` · 组内决策：`D-U27` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-022、AG-023、AG-024、AG-039、AG-040、AG-041、AG-042、AG-045、AG-046、AG-047 · 测试任务：AG-048、AG-056、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

`POST /api/agent/chat` 输入 `session_id`、`question` 和可选 `context`（`product_id/history`）。本组缺失必填值、问题空白或超 2000 字符返回 400。正常响应 `answer`；可选 `products` 只表示回答涉及的商品，本组无关联时返 `[]`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 入参负例矩阵
依次向 HTTP `POST` `/api/agent/chat` 发送：缺 `session_id`、空白 `session_id`、空白 `question`、以及 2001 字符超长 `question`。
- 断言：均返回 `400 INVALID_PARAMS`（`param` 为 `$.session_id` 或 `$.question`），不调用模型，不写幂等回执。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS audit_cnt FROM agent_chat_audit_log WHERE session_id = 'ag048-invalid-test'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-NEG`
- 证据写入：`runs/PB-AG10-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG10-AC1-BND · Chat 上下文 history 超过 10 轮或 4000 字符时自动裁剪且正常返 200

- AC：`PB-AG10-AC1` · PB：`PB-AG10` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`BND` · 状态：**待执行**
- SRS：`4.8 / 5.5` · 验收场景：`V28` · 组内决策：`D-U17 / D-U27` · 外部依赖：`E-04`
- 实现任务：AG-000、AG-001、AG-022、AG-023、AG-024、AG-039、AG-040、AG-041、AG-042、AG-045、AG-046、AG-047 · 测试任务：AG-048、AG-056、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实模型

### 验收标准原文

`POST /api/agent/chat` 输入 `session_id`、`question` 和可选 `context`（`product_id/history`）。本组缺失必填值、问题空白或超 2000 字符返回 400。正常响应 `answer`；可选 `products` 只表示回答涉及的商品，本组无关联时返 `[]`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 发送超长 context.history
调用 HTTP `POST` `/api/agent/chat`，在 `context.history` 传入 15 轮、累计 6000 字符的历史消息及合法 `question`。
- 断言：服务端裁剪至最近 10 轮且累计 ≤ 4000 字符后调用模型，返回 HTTP `200` 且无 500 截断错误。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, session_id, model_called, latency_ms, prompt_tokens FROM agent_chat_audit_log ORDER BY id DESC LIMIT 2;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC1-BND`
- 证据写入：`runs/PB-AG10-AC1-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG10-AC2-POS · 真实接入国产大模型 DeepSeek 且模型密钥仅环境变量注入不与商户 Key 混用

- AC：`PB-AG10-AC2` · PB：`PB-AG10` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`POS` · 状态：**待执行**
- SRS：`5.5 / 6` · 验收场景：`V28` · 组内决策：`D-U17` · 外部依赖：`E-04`
- 实现任务：AG-000、AG-001、AG-022、AG-023、AG-024、AG-039、AG-040、AG-041、AG-042、AG-045、AG-046、AG-047 · 测试任务：AG-048、AG-056、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/admin/agent-audit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL / 真实模型

### 验收标准原文

实际接入国产大模型，本组使用 DeepSeek，学生自行申请模型密钥，不与商户密钥混用。纯规则或纯检索不能通过阶段 4。可用 RAG 和只读工具增强。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 发起正常导购咨询并核查真实模型调用证据
以新 UUID v4 键调用 `POST /api/agent/chat` 询问 `P-STD-10` 材质与保温时长。
- 断言：HTTP `200`；查 `agent_chat_audit_log` 确认 `provider = 'deepseek'`、`model_called = 1`、`fallback_used = 0`、`upstream_request_id` 非空、`prompt_tokens > 0`、`completion_tokens > 0`；响应、审计与日志中均无 `DEEPSEEK_API_KEY` 与 `AGENT_MERCHANT_API_KEY`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, provider, model, model_called, latency_ms, prompt_tokens, completion_tokens, upstream_request_id, fallback_used, guard_blocked FROM agent_chat_audit_log ORDER BY id DESC LIMIT 3;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC2-POS`
- 证据写入：`runs/PB-AG10-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG10-AC3-CON · Chat 同键重放不重复调模型、改库后换键实时刷新且推荐定制品引导回 Web（SEQ-AG10）

- AC：`PB-AG10-AC3` · PB：`PB-AG10` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`CON` · 状态：**待执行**
- SRS：`5.5 / 4.8 / V28` · 验收场景：`V28` · 组内决策：`D-U17 / D-U22 / D-U24` · 外部依赖：`E-04`
- 实现任务：AG-000、AG-001、AG-022、AG-023、AG-024、AG-039、AG-040、AG-041、AG-042、AG-045、AG-046、AG-047 · 测试任务：AG-048、AG-056、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER, P-STD-10, P-CUSTOM
- 页面/入口：/admin/agent-audit
- SEQ：SEQ-AG10
- 证据分类：真实 HTTP / 真实 MySQL / 真实模型

### 验收标准原文

同键同体重放不重复调用；同问换键重新读取商品、承运商和政策事实，正常咨询实际调用模型。推荐定制品时须引导回 Web 定制下单。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「需回 Web 端下单」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC3-CON`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 SEQ-AG10 同键并发重放与改库换键刷新
同键并发提问 `P-STD-10` 价格与库存 → 仅 1 次 `model_called=1`，重放带 `Idempotent-Replayed: true`；随后后台将 `P-STD-10` 改为 `19.90` 元 / 库存 `7`，换新 UUID v4 键再问 → 断言新 `upstream_request_id` 且答案准确反映 `19.90` 与 `7`。（测毕还原）

#### 步骤 2 · 定制商品咨询引导回 Web 端下单
提问「激光刻字钢笔礼盒支持刻字吗？怎么下单？」。
- 断言：真实调用 DeepSeek，回答准确引用刻字规则且明确引导「需回 Web 端下单」。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, session_id, model_called, upstream_request_id, latency_ms FROM agent_chat_audit_log ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG10-AC3-CON`
- 证据写入：`runs/PB-AG10-AC3-CON/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
