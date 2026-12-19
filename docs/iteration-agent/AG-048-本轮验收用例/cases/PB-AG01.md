# PB-AG01 · AG-048 可执行用例（发现文档与统一网关）

> 所属阶段：**阶段 1** · 关联门禁：**G1 / AG-060** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG01-AC1-POS · 发现文档字段完整且与平台登记、Nginx 路由三者一致

- AC：`PB-AG01-AC1` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.1 / 7.1` · 验收场景：`V19 / V30` · 组内决策：`D-U11 / D-U21 / D-U28` · 外部依赖：`E-01 / E-02`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：/admin/agent-config（只读核对）
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

阶段 1 必做 `GET /.well-known/acp.json`。检查协议名、版本、服务和端点；`capabilities`、`transports` 枚举由团队自定，业务路径可自定义，发现、登记和部署三者一致。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 平台购物助手 · 拉取发现文档
HTTP `GET` `/.well-known/acp.json`（携带 `Authorization: Bearer <MERCHANT_A>` 与 `API-Version: 2026-11-19`），或执行 `python3 scripts/run_helper_ag.py get_discovery --public`。
- 断言：HTTP `200`，JSON 含 `name`、`protocol.name == "acp"`、`protocol.supported_versions` 包含 `"2026-11-19"`、`transports` 非空、`capabilities.services` 与当前阶段匹配、`endpoints.product_feed` 为公网 HTTPS 地址。

#### 步骤 2 · 三方一致性核对
比对发现文档 `endpoints`、课程平台 `merchant.html` 登记地址、以及 `deploy/nginx/` 与后端 Controller 实际路由。
- 断言：三者完全一致，未因 SPA `index.html` 回退返回 HTML。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS order_cnt FROM shop_order;
SELECT id, stock FROM product WHERE name LIKE 'AG048-%' ORDER BY id;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC1-POS`
- 证据写入：`runs/PB-AG01-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC1-BND · 分阶段开关 AGENT_RELEASE_STAGE 控制发现文档端点且未完成阶段留空

- AC：`PB-AG01-AC1` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`BND` · 状态：**待执行**
- SRS：`5.1.1 / AG-001 §6` · 验收场景：`V19 / V30` · 组内决策：`D-U11 / D-U19` · 外部依赖：`E-02 / E-05`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：Mock / 真实 HTTP

### 验收标准原文

阶段 1 必做 `GET /.well-known/acp.json`。检查协议名、版本、服务和端点；`capabilities`、`transports` 枚举由团队自定，业务路径可自定义，发现、登记和部署三者一致。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC1-BND`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 阶段 1 配置核对
在 `AGENT_RELEASE_STAGE=1` 环境下请求 HTTP `GET` `/.well-known/acp.json`。
- 断言：`endpoints.product_feed` 有效；尚未通过门禁的 `carts`、`checkout_sessions`、`chat` 留空或未登记假地址。

#### 步骤 2 · 门禁递增核对
在 G1/G2/G3 分别通过并由经理提升 `AGENT_RELEASE_STAGE` 为 `2/3/4` 后复测 `GET /.well-known/acp.json`。
- 断言：仅已通过与当前阶段能力对外暴露。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **Mock / 真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
-- 发现文档纯只读，无任何业务表变更
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC1-BND`
- 证据写入：`runs/PB-AG01-AC1-BND/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC2-AUTH · 商户 Bearer 缺失或错误返 401 UNAUTHORIZED 且 buyer 不参与鉴权

- AC：`PB-AG01-AC2` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`AUTH` · 状态：**待执行**
- SRS：`5.1.1 / 4.1` · 验收场景：`V19` · 组内决策：`D-U21 / D-U23` · 外部依赖：`E-02`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

Feed、Cart、Checkout 共用学生生成的商户 Bearer key，无硬性格式或强制轮换；Chat 可单独配置，本组与发现文档也共用。缺失或错误返回 `401 UNAUTHORIZED`。`buyer` 不是鉴权凭证。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC2-AUTH`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 缺失与错误 Bearer 探测
分别对 HTTP `GET` `/.well-known/acp.json`、`GET` `/api/agent/feed`、`POST` `/carts`、`POST` `/checkout_sessions`、`POST` `/api/agent/chat` 发起不带 `Authorization` 与携带错误 `Bearer wrong-key` 的请求（带合法 `API-Version: 2026-11-19`）。
- 断言：全部返回 HTTP `401`，响应体为四字段 JSON：`type="invalid_request"`、`code="UNAUTHORIZED"`、`param="$.headers.Authorization"`，无 `ApiResponse` 包装。

#### 步骤 2 · 携带 buyer 字段但无有效 Bearer
HTTP `POST` `/carts` 仅在 Body 传入 `{"buyer":{"id":"u1","phone":"13804801001"},"line_items":[]}` 而不带有效商户 Bearer。
- 断言：仍返回 `401 UNAUTHORIZED`，证明 `buyer` 绝不作为鉴权凭证。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record WHERE merchant_id = 'wrong-key'; -- 期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC2-AUTH`
- 证据写入：`runs/PB-AG01-AC2-AUTH/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC2-AUTH2 · 双 SecurityFilterChain 隔离：Agent Bearer 与 Web JWT 严禁互替

- AC：`PB-AG01-AC2` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`AUTH` · 状态：**待执行**
- SRS：`2.2 / AG-001 §4` · 验收场景：`V19 / V26` · 组内决策：`D-U21` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A, BUYER_EXISTING
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

Feed、Cart、Checkout 共用学生生成的商户 Bearer key，无硬性格式或强制轮换；Chat 可单独配置，本组与发现文档也共用。缺失或错误返回 `401 UNAUTHORIZED`。`buyer` 不是鉴权凭证。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC2-AUTH2`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 用 Agent 商户 Bearer 请求 Web 受保护端点
携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 调用 HTTP `GET` `/api/me/orders` 与 HTTP `GET` `/api/admin/products`。
- 断言：均被 Web JWT 链拒绝返回 `401`（不泄露买家或卖家数据）。

#### 步骤 2 · 用买家/卖家 Web JWT 请求 Agent 端点
携带买家 JWT 调用 HTTP `GET` `/api/agent/feed`（带 `API-Version: 2026-11-19`）。
- 断言：返回 `401 UNAUTHORIZED`（`$.headers.Authorization`）。

#### 步骤 3 · 公开 Web 接口不受 Agent 过滤器影响
匿名请求 HTTP `GET` `/api/categories/tree`。
- 断言：返回 `200`，不要求 `API-Version` 或商户 Bearer。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
-- 鉴权拒绝请求不写入任何回执或业务表
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC2-AUTH2`
- 证据写入：`runs/PB-AG01-AC2-AUTH2/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC3-NEG · 缺失或错误 API-Version 返回 400 INVALID_PARAMS 且 param 精确为 $.headers.API-Version

- AC：`PB-AG01-AC3` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.1.1 / 5.1.2` · 验收场景：`V19` · 组内决策：`D-U08` · 外部依赖：`E-02`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

所有接口缺失或错传 `API-Version: 2026-11-19` 均返回 `400 INVALID_PARAMS`，`param` 精确为 `$.headers.API-Version`。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 缺失 API-Version
带合法商户 Bearer，分别请求 HTTP `GET` `/.well-known/acp.json`、`GET` `/api/agent/feed`、`POST` `/carts`（不带 `API-Version` 头）。
- 断言：均返回 HTTP `400`，`type="invalid_request"`、`code="INVALID_PARAMS"`、`param="$.headers.API-Version"`。

#### 步骤 2 · 错误 API-Version（2025-01-01 / 空白）
携带 `API-Version: 2025-01-01` 调用 HTTP `POST` `/checkout_sessions` 与 HTTP `POST` `/api/agent/chat`。
- 断言：返回 HTTP `400`、`param="$.headers.API-Version"`，请求在网关拦截且不写回执、不调用模型。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS idem_cnt FROM agent_idempotency_record; -- 失败请求不入库
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC3-NEG`
- 证据写入：`runs/PB-AG01-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC4-POS · 公网可信 CA HTTPS 可达、图片公网直达且平台测试连接零副作用

- AC：`PB-AG01-AC4` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.1.1 / 8` · 验收场景：`V19 / V30` · 组内决策：`D-U11 / D-U12 / D-U19 / D-U28` · 外部依赖：`E-01 / E-03 / E-05`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：课程平台 merchant.html
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

平台接口公网可达，课程建议 HTTPS、接受自签，本组使用可信 CA。未完成阶段 URL 可留空。测试连接只验证可达性和响应格式，不创建真实订单、不扣库存；通过后提交接入。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC4-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 外网证书与发现/Feed 可达探测
关闭 `AG048_TLS_INSECURE`（严格校验可信 CA），从公网请求 HTTP `GET` `${AG048_PUBLIC_BASE_URL}/.well-known/acp.json` 与 `${AG048_PUBLIC_BASE_URL}/api/agent/feed?page=1&size=50`。
- 断言：TLS 证书链可信、未过期，HTTP `200` 返回合法 JSON。

#### 步骤 2 · 商品图片公网无登录直达
从 Feed 提取 `P-STD-10` 的 `images[0]` URL，匿名发起 HTTP `GET`。
- 断言：以 `https://` 开头，HTTP `200` 且 `Content-Type` 为 `image/*`，无需 Cookie/JWT。

#### 步骤 3 · 平台测试连接零副作用核对
在课程平台点击当前阶段「测试连接」并核对前后 SQL 快照。
- 断言：测试连接通过；`shop_order` 新增 0 行，`product.stock` 零变化，日志无明文密钥。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS order_cnt FROM shop_order;
SELECT id, sku, stock, status FROM product WHERE name LIKE 'AG048-%' ORDER BY id;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC4-POS`
- 证据写入：`runs/PB-AG01-AC4-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG01-AC4-PERSIST · 同一候选版本构建、部署、重启、备份恢复与 Nginx 路由分流验证（REL-01）

- AC：`PB-AG01-AC4` · PB：`PB-AG01` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`AG-001 §3 / §9` · 验收场景：`V30 / REL-01` · 组内决策：`D-U12 / D-U20 / D-U28` · 外部依赖：`E-03`
- 实现任务：AG-000、AG-001、AG-002、AG-003、AG-012、AG-019、AG-020、AG-022、AG-023、AG-024、AG-033、AG-038 · 测试任务：AG-048、AG-049、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/admin/agent-config
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

平台接口公网可达，课程建议 HTTPS、接受自签，本组使用可信 CA。未完成阶段 URL 可留空。测试连接只验证可达性和响应格式，不创建真实订单、不扣库存；通过后提交接入。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC4-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 同一 SHA 构建与健康检查
记录候选 `AG048_SUT_SHA`，核对后端 `mvn clean verify`、前端 `npm ci && npm run build`、Compose 启动与 HTTP `GET` `/api/health` 返回 200。

#### 步骤 2 · 服务重启与持久卷验证
执行容器重启（保留 `mysql_data` 与 `uploads` 卷）及数据库备份恢复演练。
- 断言：重启后 `GET /.well-known/acp.json`、`GET /api/agent/feed` 与图片公网 HTTPS URL 均正常，已有 `agent_checkout_session`、`agent_idempotency_record`、`shop_order` 零丢失，环境变量密钥不落日志与仓库。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS products FROM product WHERE name LIKE 'AG048-%';
SELECT COUNT(*) AS sessions FROM agent_checkout_session;
SELECT COUNT(*) AS orders FROM shop_order;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG01-AC4-PERSIST`
- 证据写入：`runs/PB-AG01-AC4-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
