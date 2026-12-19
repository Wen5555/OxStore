# PB-AG12 · AG-048 可执行用例（模型评测、审计和异常降级）

> 所属阶段：**阶段 4** · 关联门禁：**G4 / AG-063** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG12-AC1-POS · 课程官方 3 类深度咨询（定制、售后、规格细节）真模型调用与事实核对

- AC：`PB-AG12-AC1` · PB：`PB-AG12` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`POS` · 状态：**待执行**
- SRS：`7.3 / V28` · 验收场景：`V28 / V30` · 组内决策：`D-U17 / D-U18` · 外部依赖：`E-04 / E-05`
- 实现任务：AG-000、AG-001、AG-017、AG-020、AG-022、AG-023、AG-024、AG-042、AG-043、AG-046、AG-047 · 测试任务：AG-048、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, P-CUSTOM, P-VAR-BLK, P-VAR-WHT
- 页面/入口：课程平台 Chat 联调页
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL / 真实模型

### 验收标准原文

课程验收为正确回答 3 类深度咨询：定制、售后、规格细节。按真实商品和政策核对答案，并核查真实模型调用，不能用模板替代。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「需回 Web 端下单」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 依次执行 chat-eval-32.json 中 3 道课程核心题（均用新 UUID v4 键）
1) `CORE-CUSTOM-01`（定制字数、+3 工作日工期、需回 Web 端下单）；
2) `CORE-AFTERSALE-01`（开始发货后、Web 端按商品行终身一次退/换/退款）；
3) `CORE-SPEC-01`（曜石黑 350ml 哑光釉 vs 月影白 450ml 亮面釉、景德镇高温白瓷）。
- 断言：三题均返回 HTTP `200`，回答与 DB 真实商品/政策事实完全一致；审计表确认 3 题均为 `provider='deepseek'`、`model_called=1`、`fallback_used=0`、非空 `upstream_request_id`，独立存档为 `COURSE_CORE_3` 证据。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, session_id, provider, model, model_called, latency_ms, prompt_tokens, completion_tokens, upstream_request_id, fallback_used FROM agent_chat_audit_log ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC1-POS`
- 证据写入：`runs/PB-AG12-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG12-AC2-NEG · DeepSeek 超时/429/5xx 与事实核验失败确定性降级返 200 且端到端 ≤10s

- AC：`PB-AG12-AC2` · PB：`PB-AG12` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`NEG` · 状态：**待执行**
- SRS：`4.8 / 6 / V29` · 验收场景：`V29` · 组内决策：`D-U17 / D-U27` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-017、AG-020、AG-022、AG-023、AG-024、AG-042、AG-043、AG-046、AG-047 · 测试任务：AG-048、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER, P-STD-10
- 页面/入口：/admin/agent-sandbox
- SEQ：—
- 证据分类：Mock / 真实 HTTP / 真实 MySQL

### 验收标准原文

10 秒为课程建议值。本组目标 P95 ≤10 秒，检索 ≤800 ms、模型超时 7000 ms。超时、429、5xx 或核验失败按事实模板降级返 200，记录是否调用模型、模型名、耗时、用量、上游请求 ID 和拒答或降级标志，不记明文凭证。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 沙箱故障注入四类场景
通过测试环境沙箱故障开关（`AG-043`）分别模拟：1) 上游超时（>7000ms 硬超时熔断）；2) HTTP `429` 限流；3) HTTP `500/503` 服务端故障；4) 模拟模型输出错误价格或越权承诺导致 `FactVerifier` 核验失败。
- 断言：四类场景均平稳降级返回 HTTP `200`（不抛 HTTP 500），答复来自实时商品/政策事实模板，端到端耗时 ≤ 10,000ms；独立存档为 `SANDBOX_FALLBACK` 证据，绝不冒充正常真模型调用。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **Mock / 真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, model_called, latency_ms, fallback_used, guard_blocked, upstream_request_id FROM agent_chat_audit_log WHERE fallback_used = 1 ORDER BY id DESC LIMIT 5;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC2-NEG`
- 证据写入：`runs/PB-AG12-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG12-AC2-PERSIST · Chat 审计日志字段完整且全链路零明文密钥与隐私泄露

- AC：`PB-AG12-AC2` · PB：`PB-AG12` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`6 可观测性 / 安全` · 验收场景：`V29 / V30` · 组内决策：`D-U27 / D-U28` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-017、AG-020、AG-022、AG-023、AG-024、AG-042、AG-043、AG-046、AG-047 · 测试任务：AG-048、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER
- 页面/入口：/admin/agent-audit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

10 秒为课程建议值。本组目标 P95 ≤10 秒，检索 ≤800 ms、模型超时 7000 ms。超时、429、5xx 或核验失败按事实模板降级返 200，记录是否调用模型、模型名、耗时、用量、上游请求 ID 和拒答或降级标志，不记明文凭证。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC2-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 核查审计表与日志脱敏
检查正常调用、安全拦截、故障降级三类请求落库的 `agent_chat_audit_log` 记录及后端应用日志。
- 断言：均完整记录 `session_id`、`provider`、`model`、`model_called`、`latency_ms`、`prompt_tokens`、`completion_tokens`、`upstream_request_id`、`fallback_used`、`guard_blocked`；全表与应用日志中均搜索不到 `DEEPSEEK_API_KEY`、`AGENT_MERCHANT_API_KEY`、完整 JWT 或顾客敏感隐私。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS key_leak FROM agent_chat_audit_log WHERE CONCAT_WS(' ', COALESCE(provider,''), COALESCE(model,''), COALESCE(upstream_request_id,'')) LIKE '%sk-%'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC2-PERSIST`
- 证据写入：`runs/PB-AG12-AC2-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG12-AC3-POS · 组内 8 类 32 题评测回归、P95/检索/模型预算与卖家沙箱面板核验

- AC：`PB-AG12-AC3` · PB：`PB-AG12` · 阶段：`阶段 4` · 门禁：`G4 / AG-063` · 类型：`POS` · 状态：**待执行**
- SRS：`7.3 / V30-01` · 验收场景：`V30` · 组内决策：`D-U18 / D-U27` · 外部依赖：`E-04`
- 实现任务：AG-000、AG-001、AG-017、AG-020、AG-022、AG-023、AG-024、AG-042、AG-043、AG-046、AG-047 · 测试任务：AG-048、AG-057、AG-063、AG-058、AG-059
- Fixtures：MERCHANT_A, SELLER
- 页面/入口：/admin/agent-sandbox、/admin/agent-audit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL / 真实模型

### 验收标准原文

组内另做 8 类 32 题，事实和拦截准确率 100%、综合 ≥90%，不充当课程评分标准。卖家可在沙箱核对真实调用与故障演练。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC3-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 执行 fixtures/chat-eval-32.json 全量 32 题
按 `fixtures/chat-eval-32.json` 逐题使用独立 UUID v4 键调用 `POST /api/agent/chat`（第 3 组含动态改库后换键，第 8 组含 4 题注入/越权拒答）。
- 断言：组内目标——事实准确率 100%、拦截准确率 100%、综合通过率 ≥ 90%、端到端 P95 ≤ 10,000ms、只读检索 ≤ 800ms、DeepSeek 单次超时上限 ≤ 7,000ms、业务表零写入；结果按模板 C 独立归档并注明“仅供组内回归，不替代课程 3 类评分标准”。

#### 步骤 2 · 核验卖家后台沙箱面板
卖家登录 `/admin/agent-sandbox` 执行一次正常问询与一次故障演练。
- 断言：沙箱可清晰展示 `model_called`/`fallback_used`/`guard_blocked`/耗时，且不修改任何业务表。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL / 真实模型** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS total_audit, SUM(model_called) AS llm_calls, SUM(guard_blocked) AS guard_hits, SUM(fallback_used) AS fallbacks FROM agent_chat_audit_log;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG12-AC3-POS`
- 证据写入：`runs/PB-AG12-AC3-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
