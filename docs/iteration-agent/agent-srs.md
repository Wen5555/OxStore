# Agent+ 智能体架构升级需求-需求规格说明书

[产品待办](agent-backlog.md) · [流程伪代码](agent-pseudocode.md) · [验收决策记录](agent-ac-clarifications.md)

| 项目名称 | OxStore 第 11 组 · 单商家线上商城（Agent+ 智能体架构升级） |
| --- | --- |
| 文档版本 | v1.1（流程图与文档导航修订，沿用 v1.0 需求基线） |
| 编制日期 | 2026-12-13（Asia/Shanghai） |
| 基线依据 | 挑战需求 C 权威代码基线（`main@2b382f1`，Spring Boot + MySQL 8 Flyway V1～V9 + React 18 Ant Design 5） |
| 上游依据 | 《Agent+智能体架构升级需求.md》《接入协议.md》（`API-Version: 2026-11-19`）+ 全量决策闭环台账（[验收决策记录](agent-ac-clarifications.md) `D-U01`～`D-U30`） |
| 关联待办 | 《Agent+ 智能体架构升级需求-产品待办》（[产品待办](agent-backlog.md)，`PB-AG01`～`PB-AG12`） |

> **三层口径显式标识说明（本文全篇严格执行）**：
> 1. **【课程明文/通用规范】**：源自《Agent+智能体架构升级需求.md》或《接入协议.md》（含第 0 节通用条款：分节未单列不等于豁免）。
> 2. **【组内定稿决策（非课程明文）】**：对应 [组内决策](agent-ac-clarifications.md#组内决策) `D-U01`～`D-U30` 已闭环定稿的组内可执行规则；**不得视为课程明文必验或正式授权**，若课程方后续另有公告以课程方为准。
> 3. **【外部不可代定（`E-01`～`E-05`）】**：由课程公共平台客户端或课程评分标准决定，本文严禁编造外部事实，仅列默认对接假设、联调验证步骤与失败回退开关。

---

## 一、引言

### 1.1 文档目的

本文档是 OxStore（第 11 组）最终迭代——**Agent+ 智能体架构升级**的正式需求规格说明书（SRS）。本文档在保持挑战 C 所有既有 Web 交易、支付、快递发货、物流查询、按商品行售后与 24 小时超时自动取消功能 **100% 零回归** 的前提下，完整规定新增对外 ACP 兼容协议（`API-Version: 2026-11-19`）四阶段接口、Flyway `V10` 增量数据模型、Web 端安全承接机制（未绑定买家 Fail-Closed 归属验证与缺址补齐固化）以及基于国产大模型（DeepSeek）的只读商家智能体规格，作为研发、测试与四阶段平台联调验收的唯一权威依据。

### 1.2 项目范围

本轮采用**四阶段增量演进**，在既有单商家架构之上新增对外智能体协议层与商家导购智能体，覆盖以下范围：

1. **公共协议底座（`PB-AG01`～`PB-AG02`）**：公网正规 CA HTTPS 接入、`GET /.well-known/acp.json` 能力发现、第 0 节统一 Bearer Token 鉴权与 `API-Version: 2026-11-19` 版本校验、全 POST 幂等框架（UUID v4 `Idempotency-Key`，仅 2xx 缓存 24h）与统一 4 字段错误响应。
2. **阶段 1 · 商品目录对接（`PB-AG03`～`PB-AG04`）**：商品 SKU 独立变体建模与单值结构化属性（`attributes_json`），以及 `GET /api/agent/feed` 分页目录同步接口（整数分、纯文本描述、公网绝对图 URL、UTC 时间）。
3. **阶段 2 · 购物车集成（`PB-AG05`～`PB-AG06`）**：ACP 购物车 4 个端点（`POST/GET/PUT/cancel /carts`，严格对齐 3.1 Schema，采纳**方案 B** 提前校验商品存在/在售/库存且**全程不扣库存**），以及 Web `/cart/:cartId` 承接与导入。
4. **阶段 3 · 结算与下单集成（`PB-AG07`～`PB-AG09`）**：ACP 结算会话 5 个端点（严格对齐 4.1 Schema，单事务按序加锁防死锁、防超卖、防改价、防并发双单），以及 `permalink_url` 安全归属认领（Fail-Closed）与 V10 `contract_version = 'A'` 补址固化后衔接挑战 C 支付、履约与 24 小时超时取消。
5. **阶段 4 · 商家智能体（`PB-AG10`～`PB-AG12`）**：`POST /api/agent/chat` 深度导购对话接口、国产大模型 DeepSeek 接入、4 个严格只读工具、5 类商家深度政策知识库、前置防提示注入守卫、输出事实核验、≤10 秒超时预算与确定性降级（零 500 裸错）、脱敏调用审计日志与 8 类 32 题内部评测集。

### 1.3 术语表

| 术语 | 定义 |
| --- | --- |
| **ACP（Agentic Commerce Protocol）** | 课程采用的类开放智能体商业协议，当前协议版本 `2026-11-19`，覆盖服务发现、商品 Feed、购物车与结算会话 |
| **课程公共平台 / 平台购物助手** | 课程组运行的公网测试平台，作为 HTTP 客户端调用 OxStore 暴露的 ACP 与商家智能体端点 |
| **整数分（Cents）** | 所有 ACP 接口金额单位（`currency: "CNY"`），人民币 1.00 元 = `100`；由数据库 `DECIMAL(10,2)` 经 `BigDecimal.movePointRight(2)` 精确转换 |
| **SKU 独立变体** | 颜色、容量、尺寸等每一具体可售规格均作为 `product` 表中一条独立记录，拥有全局唯一 `sku` 与单值 `attributes_json` |
| **方案 B（Cart 校验定稿）** | 组内定稿决策 `D-U15`：`POST /carts` 与 `PUT /carts/{id}` 提前校验商品存在（404）、在售状态与库存上限（409），单行失败整次原子回滚，**全程不扣减也不锁定库存** |
| **同键重放 vs 同问不同键** | 组内定稿决策 `D-U22`：同一 `Idempotency-Key` 重复发送 POST（同体）返回缓存并附 `Idempotent-Replayed: true`；相同问题携带新 `Idempotency-Key` 一律实时查库并重新调模型 |
| **受控预绑定与托管未认领单（`UNCLAIMED`）** | 组内定稿决策 `D-U01`/`D-U03`：验收/演示主路径由商家管理员后台或部署种子脚本受控预绑定 `buyer.id` ↔ `customer_id`（**严禁普通用户自填 `buyer.id` 绑定**）；未绑定 `buyer.id` 执行 `complete` 时订单暂落入保留托管账号 `agent_unclaimed_custodian` 并隐藏全部明细 |
| **Fail-Closed 安全认领** | 组内定稿决策 `D-U03`：绝不假设平台透传自定义凭证字段；仅当商家带外核实身份后现场签发 8 位一次性高熵核验码（或外部平台提供可信身份回调 `E-02`）方能过户；缺乏可信凭证时恒返 HTTP `403 ORDER_CLAIM_REQUIRED`，严禁仅凭已登录、URL 或 `buyer.name` 认领，满 24h 自动取消并回库 |
| **`contract_version = 'A'`（V10 受控 DDL 扩展）** | 组内定稿决策 `D-U02`：Flyway V10 为 Agent 下单新增的订单契约版本标记；经核实 V9 真实 DDL，V10 通过受控 `DROP + CREATE` 扩展 V9 的 4 个 CHECK 约束与 4 个触发器，以精确放行 `'A'` 类一次性托管过户、一次性补址固化及支付/退款/售后/24h `SYSTEM` 取消，同时严格保持挑战 C（`'C'`/`'B'`）全部约束语义与业务行为 100% 不变（**行为零回归，而非 DDL 零改动**） |
| **确定性降级（Fallback）** | 组内定稿决策 `D-U17`：当 DeepSeek 超时（>7,000ms）、限流（429）、报错（5xx）或输出事实核验不通过时，自动由实时查库事实与命中政策模板拼装准确中文答复并返回 HTTP `200` |

---

## 二、系统概述

### 2.1 系统目标

1. **协议标准合规**：完整兼容《接入协议.md》（`2026-11-19`）四阶段接口契约与第 0 节通用鉴权、版本、幂等与错误格式规范，可直接被课程公共平台接入与端到端实测。
2. **既有商城零回归**：以增量表（Flyway `V10`）与 `contract_version = 'A'` 隔离方式演进，确保 OxStore 挑战 C 既有 Web 交易、支付、发货、物流、售后与 24 小时超时取消 100% 稳定运行。
3. **交易一致与安全闭环**：通过统一 InnoDB 加锁顺序防死锁、防超卖、防改价与防并发双单；通过 Fail-Closed 归属验证杜绝未绑定订单越权认领；通过严格只读工具与防注入守卫确保阶段 4 商家智能体绝不越权写库。

### 2.2 系统范围与增量架构

系统在既有 OxStore 单体后端（Spring Boot 3）与前端（React 18 + Ant Design 5）中新增「ACP 网关与四阶段服务层」「Web 端智能体承接页」与「DeepSeek 商家智能体只读编排层」。

#### G01 总体系统与公网接入

![G01 OxStore Agent+ 总体系统与公网接入架构图](images/g01.png)

*图 G01：OxStore Agent+ 总体系统与公网接入架构图（标明外部平台、Nginx 根路径分流、双 SecurityFilterChain、阶段 4 DeepSeek 编排与 V10 数据库行为零回归红线）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

图 G01 中的知识库示意表 `agent_knowledge_doc` 对应第 5.6 节的正式表名 `agent_merchant_knowledge`。

#### G02 四阶段验收路线与协议端点

![G02 4 阶段渐进解锁验收路线与协议端点总览图](images/g02.png)

*图 G02：4 阶段渐进解锁验收路线与协议端点总览图（公共底座先行，阶段 1 → 2 → 3 → 4 独立验收解锁）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)、[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.5](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

---

## 三、用户角色与用例

### 3.1 用户角色定义

| 角色 | 身份说明 | 认证方式 | 权限边界 |
| --- | --- | --- | --- |
| **课程公共平台 / 平台购物助手** | 外部 ACP 客户端，代买家拉取目录、操作购物车、发起结算并咨询商家智能体 | `Authorization: Bearer <ACP_MERCHANT_API_KEY>` + `API-Version: 2026-11-19` | 仅可调用公开 ACP 端点与 `POST /api/agent/chat`；不能直接完成 Web 支付或读取他人隐私订单 |
| **买家（Web 顾客）** | 已注册登录的 OxStore 商城顾客（沿用挑战 C `customer` 表） | 既有商城会话 / JWT Token | 可只读查看个人中心已生效智能体绑定（不可自填 `buyer.id`）、凭商家核发的一次性核验码认领未绑定单、承接 `continue_url` 与 `permalink_url`、补址固化、支付、查物流、确认收货与申请售后 |
| **商家管理员** | OxStore 唯一单商家运营人员（沿用挑战 C 管理员体系） | 既有商家后台鉴权 | 可执行演示/测试账号受控预绑定 `buyer.id`、对未绑定托管单带外核实并签发/重置一次性认领核验码、维护商品 SKU 与单值 `attributes_json`、维护 5 类商家深度知识库、查看脱敏接入状态与对话沙箱、处理 Agent 订单履约与售后 |

### 3.2 平台与智能体核心用例（`A-001`～`A-012`）

| 用例编号 | 用例名称 | 触发角色 | 核心端点 | 关联待办 |
| --- | --- | --- | --- | --- |
| `A-001` | 服务发现与能力探测 | 课程公共平台 | `GET /.well-known/acp.json` | `PB-AG01` |
| `A-002` | 全量在售商品 Feed 分页同步 | 课程公共平台 | `GET /api/agent/feed` | `PB-AG04` |
| `A-003` | 创建 ACP 购物车（方案 B 校验） | 平台购物助手 | `POST /carts` | `PB-AG05` |
| `A-004` | 查询 ACP 购物车最新估算金额 | 平台购物助手 | `GET /carts/{id}` | `PB-AG05` |
| `A-005` | 全量替换修改或清空购物车 | 平台购物助手 | `PUT /carts/{id}` | `PB-AG05` |
| `A-006` | 取消 ACP 购物车 | 平台购物助手 | `POST /carts/{id}/cancel` | `PB-AG05` |
| `A-007` | 创建权威结算会话 | 平台购物助手 | `POST /checkout_sessions` | `PB-AG07` |
| `A-008` | 全量替换更新结算会话 | 平台购物助手 | `POST /checkout_sessions/{id}` | `PB-AG07` |
| `A-009` | 查询结算会话实时状态 | 平台购物助手 | `GET /checkout_sessions/{id}` | `PB-AG07` |
| `A-010` | 完成结算原子扣库并建单 | 平台购物助手 | `POST /checkout_sessions/{id}/complete` | `PB-AG08` |
| `A-011` | 取消进行中结算会话 | 平台购物助手 | `POST /checkout_sessions/{id}/cancel` | `PB-AG09` |
| `A-012` | 咨询商家智能体深度导购问题 | 平台购物助手 | `POST /api/agent/chat` | `PB-AG10`～`PB-AG12` |

### 3.3 买家 Web 承接用例（增量 `B-017`）

| 用例编号 | 用例名称 | 触发角色 | 核心入口 | 关联待办 |
| --- | --- | --- | --- | --- |
| `B-017a` | 承接 `continue_url` 查看并导入 Web 购物车 | 买家 | Web `/cart/:cartId` | `PB-AG06` |
| `B-017b` | 个人中心只读查看已生效智能体身份绑定（禁止用户自填 `buyer.id`） | 买家 | Web 个人中心 → 智能体身份绑定（只读） | `PB-AG09` |
| `B-017c` | 通过 `permalink_url` 提交商家核发的一次性核验码认领未绑定订单 | 买家 | Web `/orders/:orderId` | `PB-AG09` |
| `B-017d` | 对缺址 Agent 订单一次性固化收货地址并去支付 | 买家 | Web `/orders/:orderId` | `PB-AG09` |

### 3.4 卖家增量配置用例（`S-011`～`S-014`）

| 用例编号 | 用例名称 | 触发角色 | 形态说明（`T-10` 协议团队自定） | 关联待办 |
| --- | --- | --- | --- | --- |
| `S-011` | 维护商品唯一 SKU、SPU 分组与单值结构化属性 | 商家管理员 | 迁移种子脚本 + 轻量卖家商品编辑页（含只读 Feed JSON 预览） | `PB-AG03` |
| `S-012` | 维护 5 类商家深度政策知识库 | 商家管理员 | 初始化种子脚本 + 轻量知识库管理页 | `PB-AG11` |
| `S-013` | 查看脱敏接入状态、脱敏调用日志与对话沙箱自检 | 商家管理员 | 只读运维视图 + 沙箱测试面板（密钥仅环境变量注入） | `PB-AG12` |
| `S-014` | 受控预绑定测试 `buyer.id` 与带外签发未绑定订单一次性认领核验码 | 商家管理员 | 部署种子脚本 + 卖家后台受控绑定与核验码签发操作（留审计日志） | `PB-AG09` |

---

## 四、业务流程

本章列出 9 个核心流程。每张图下的链接直达[流程伪代码](agent-pseudocode.md)的对应章节。图中 D 表示判断，N 表示处理步骤，编号与伪代码注释逐一对应。

### 4.1 通用网关鉴权、版本校验与全 POST 幂等

```mermaid
flowchart TD
  Start([收到外部 ACP / Agent HTTP 请求]) --> D1{D1: Authorization Bearer 令牌有效?}
  D1 -->|否| E401[返回 401 UNAUTHORIZED]
  D1 -->|是| D2{D2: API-Version == 2026-11-19?}
  D2 -->|否| E400V[返回 400 INVALID_PARAMS param=API-Version]
  D2 -->|是| D3{D3: 请求方法为 POST?}
  D3 -->|否 GET/PUT| N1[N1: 直接放行至目标业务处理器含 acp.json / feed / GET-PUT cart]
  D3 -->|是 POST含 Chat| D4{D4: Idempotency-Key 为合法 UUID v4 且 <=255?}
  D4 -->|否| E400K[返回 400 INVALID_PARAMS param=Idempotency-Key]
  D4 -->|是| N2[N2: 计算规范化请求体 SHA-256 并查询未过期幂等表]
  N2 --> D5{D5: 幂等键已存在?}
  D5 -->|是 且请求体哈希一致| N3[N3: 直接返回缓存 2xx 响应 + Idempotent-Replayed: true]
  D5 -->|是 且请求体哈希不同| EConf[下单端点返 409 ORDER_ALREADY_EXISTS / 非下单 POST 返 400 INVALID_PARAMS]
  D5 -->|否| N4[N4: 执行目标业务处理器; 仅 2xx 响应落库幂等表 TTL=24h]
  N4 --> End([返回响应])
```

[查看 4.1 对应伪代码](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)

---

### 4.2 阶段 1 商品目录 Feed 分页拉取与标准化转换

```mermaid
flowchart TD
  Start(["GET /api/agent/feed，参数 page 和 size"]) --> D1{"D1: page 和 size 均为整数，且 page ≥ 1、1 ≤ size ≤ 100？"}
  D1 -->|否| E400["返回 400 INVALID_PARAMS，param 为 page 或 size"]
  D1 -->|是| N1["N1: 筛选 ONLINE 且 FIXED_PRICE 的商品，排序并分页"]
  N1 --> D2{"D2: 当前页结果集为空？"}
  D2 -->|是 超末页或无在售商品| N2["N2: 返回 200，products = []，保留真实 total、page 和 size"]
  D2 -->|否| N3["N3: 转为整数分、纯文本、公网绝对图 URL 和 UTC 时间，集合不为 null"]
  N3 --> End(["返回 200 OK"])
```

[查看 4.2 对应伪代码](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

---

### 4.3 阶段 2 ACP 购物车创建、全量更新、查询与取消（方案 B）

```mermaid
flowchart TD
  Start([POST /carts 或 PUT /carts/id 或 GET /carts/id 或 POST /carts/id/cancel]) --> D1{D1: 操作类型?}
  D1 -->|POST /carts| N1[N1: 校验 line_items 非空/无重复id/正整数]
  D1 -->|GET / PUT / cancel| D2{D2: 购物车存在 且 status=active 且 未过 24h TTL?}
  D2 -->|否| E404C[返回 404 CART_NOT_FOUND]
  D2 -->|是 GET| N2[N2: 按实时商品价重算估算金额并返 200]
  D2 -->|是 cancel| N3[N3: 置 status=canceled 不动库存 返 200]
  D2 -->|是 PUT| N4[N4: 校验 line_items 允许空数组/无重复id/正整数]
  N1 --> D3{D3: 方案B逐行校验 存在/ONLINE+FIXED_PRICE/qty<=stock?}
  N4 --> D3
  D3 -->|有不存在商品| E404P[原子回滚 返 404 PRODUCT_NOT_FOUND]
  D3 -->|有下架或超库存| E409S[原子回滚 返 409 STOCK_NOT_ENOUGH]
  D3 -->|全部通过| N5[N5: 单事务写入或全量替换 cart+items, 顺延 TTL=now+24h, 严禁扣库存, 返 201/200]
```

[查看 4.3 对应伪代码](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)

---

### 4.4 阶段 3 结算会话创建与全量更新

```mermaid
flowchart TD
  Start([POST /checkout_sessions 或 POST /checkout_sessions/id]) --> D1{D1: 入参合法? buyer.id/name非空 & line_items非空无重复正整数}
  D1 -->|否| E400[返回 400 INVALID_PARAMS]
  D1 -->|是| D2{D2: 更新模式且会话状态检查}
  D2 -->|会话不存在| E404S[返回 404 SESSION_NOT_FOUND]
  D2 -->|会话已 completed 或 canceled| E405[返回 405 INVALID_PARAMS 终态禁止更新]
  D2 -->|创建 或 in_progress| D3{D3: 逐行校验商品存在/在售一口价/库存充足?}
  D3 -->|不存在| E404P[返回 404 PRODUCT_NOT_FOUND]
  D3 -->|下架或库存不足| E409[返回 409 STOCK_NOT_ENOUGH]
  D3 -->|通过| N1[N1: 写入或全量替换会话明细并固化 snapshot_unit_price_cents]
  N1 --> N2[N2: 计算权威 totals 与 links/messages]
  N2 --> N3[N3: 返回 201/200 完整 4.1 Schema 状态对象不扣库存]
```

[查看 4.4 对应伪代码](agent-pseudocode.md#44-阶段-3-结算会话创建与全量更新)

---

### 4.5 阶段 3 完成结算（complete）、防改价与并发防重

```mermaid
flowchart TD
  Start([POST /checkout_sessions/id/complete 已通过网关与同键幂等]) --> N1[N1: 开启单一 InnoDB 事务, FOR UPDATE 锁定 agent_checkout_session]
  N1 --> D1{D1: 会话存在?}
  D1 -->|否| E404[回滚 返 404 SESSION_NOT_FOUND]
  D1 -->|是| D2{D2: 会话当前状态?}
  D2 -->|completed 异键重复或并发败者| E409O[回滚 返 409 ORDER_ALREADY_EXISTS message含原订单号]
  D2 -->|canceled| E405[回滚 返 405 INVALID_PARAMS]
  D2 -->|in_progress| N2[N2: 查询 buyer.id 绑定关系并按 product_id 升序 FOR UPDATE 锁全部商品]
  N2 --> D3{D3: 逐行校验 存在 & ONLINE+FIXED_PRICE & stock>=qty?}
  D3 -->|不存在| E404P[整单回滚 返 404 PRODUCT_NOT_FOUND]
  D3 -->|下架或库存不足| E409S[整单回滚 返 409 STOCK_NOT_ENOUGH]
  D3 -->|通过| D4{D4: 每行实时单价 == 会话快照单价?}
  D4 -->|否 已改价| E409P[整单回滚 返 409 INVALID_PARAMS 禁止静默按新价建单]
  D4 -->|是| N3[N3: 扣减 product.stock 售罄归0按挑战C自动下架]
  N3 --> D5{D5: buyer.id 已绑定且有默认地址?}
  D5 -->|已受控预绑定+有默认地址| N4A[N4A: 建单 contract_version='A', claim=BOUND, address=CONFIRMED 固化地址]
  D5 -->|已受控预绑定+无默认地址| N4B[N4B: 建单 contract_version='A', claim=BOUND, address=PENDING_ADDRESS]
  D5 -->|未绑定| N4C[N4C: 建单落托管账号 custodian, claim=UNCLAIMED, 建托管认领记录待受控核发]
  N4A --> N5[N5: 订单瞬间 PLACED->PENDING_PAYMENT 启24h自动取消; 会话置 completed]
  N4B --> N5
  N4C --> N5
  N5 --> N6[N6: 提交事务, 返 200 完整权威字段 + order.permalink_url]
```

[查看 4.5 对应伪代码](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)

---

### 4.6 阶段 3 取消结算（cancel）与终态保护

```mermaid
flowchart TD
  Start([POST /checkout_sessions/id/cancel]) --> N1[N1: FOR UPDATE 锁定会话]
  N1 --> D1{D1: 会话存在?}
  D1 -->|否| E404[返回 404 SESSION_NOT_FOUND]
  D1 -->|是| D2{D2: status == in_progress?}
  D2 -->|否 已 completed 或 canceled| E405[返回 405; 严禁修改或取消已创建的 shop_order]
  D2 -->|是| N2[N2: 置 status=canceled, 不建单不扣库, 返 200 完整权威字段]
```

[查看 4.6 对应伪代码](agent-pseudocode.md#46-阶段-3-取消结算cancel与终态保护)

---

### 4.7 买家 Web 端订单归属认领与补址支付

```mermaid
flowchart TD
  Start([买家访问 Web /orders/orderId]) --> D1{D1: 用户已登录?}
  D1 -->|否| E401[前端跳转登录页 / API 返 401; 零暴露订单信息]
  D1 -->|是| D2{D2: 订单 claim_status == BOUND?}
  D2 -->|是 且 customer_id == 当前用户| D4{D4: address_status == PENDING_ADDRESS?}
  D2 -->|是 且非本人| E403O[返 403 FORBIDDEN 严禁查看或操作他人订单]
  D2 -->|否 UNCLAIMED| N1[N1: Fail-Closed 返 403 ORDER_CLAIM_REQUIRED 隐藏商品与金额, 展示核验入口]
  N1 --> D3{D3: 提交商家带外核实签发的 order_no+8位claim_code 或 平台可信身份回调 E-02?}
  D3 -->|无凭证 / 仅凭链接或姓名或自填buyer.id| E403C[拒绝认领 保持 403 Fail-Closed; 24h后自动取消回库]
  D3 -->|核验码错误| N2[N2: 失败计数+1; 达5次锁定15分钟并记安全审计日志]
  D3 -->|核验通过| N3[N3: 原子过户 shop_order.customer_id, 置 BOUND 并作废一次性核验码]
  N3 --> D4
  D4 -->|是 PENDING_ADDRESS| N4[N4: 阻断支付 409 ADDRESS_REQUIRED; 引导选/建地址点击确认固化]
  N4 --> N5[N5: 一次性写入 delivery_* 快照并置 address_status=CONFIRMED 发货前不可改]
  D4 -->|否 CONFIRMED| N6[N6: 解锁挑战 C 四渠道支付、商家履约、物流与售后全链路]
  N5 --> N6
```

[查看 4.7 对应伪代码](agent-pseudocode.md#47-买家-web-端订单归属认领与补址支付)

---

### 4.8 阶段 4 商家智能体防注入、只读检索、DeepSeek 编排与降级

```mermaid
flowchart TD
  Start(["POST /api/agent/chat 已通过网关及幂等检查"]) --> D1{"D1: session_id 和 question 非空，且问题不超过 2000 字符？"}
  D1 -->|否| E400["返回 400 INVALID_PARAMS"]
  D1 -->|是| D2{"D2: 命中提示注入或越权写指令？"}
  D2 -->|是| N1["N1: 礼貌拒答，不调用模型，不写业务表"]
  D2 -->|否| N2["N2: 裁剪 context.history，最多最近 10 轮、共 4000 字符"]
  N2 --> N3["N3: 用 4 个只读工具检索实时商品、5 类政策及承运商，耗时 ≤ 800 ms"]
  N3 --> N4["N4: 用 XML 分隔 FACTS 与 USER_QUESTION，调用 DeepSeek，超时上限 7000 ms"]
  N4 --> D3{"D3: DeepSeek 按时成功返回？"}
  D3 -->|否 超时/429/5xx| N5["N5: 确定性降级，用实时商品事实和政策模板拼装答复"]
  D3 -->|是| D4{"D4: 核验通过？无密钥或越权承诺，价格与库存符合实时数据"}
  D4 -->|否| N5
  D4 -->|是| N6["N6: 组装响应 {answer, products[]}"]
  N1 --> N7["N7: 写入脱敏 agent_chat_audit_log 并返回 HTTP 200"]
  N5 --> N7
  N6 --> N7
```

[查看 4.8 对应伪代码](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

---

### 4.9 Agent 订单超时自动取消与库存单次回补

```mermaid
flowchart TD
  Start([挑战 C 定时扫描任务运行]) --> N1[N1: 查询 shop_order WHERE status='PENDING_PAYMENT' AND payment_deadline_at <= NOW 含 contract_version='C' 与 'A']
  N1 --> D1{D1: 订单行锁内仍为 PENDING_PAYMENT?}
  D1 -->|否 已支付或已取消| EndSkip([跳过, 保证单次回补幂等])
  D1 -->|是| N2[N2: 置订单 status=CANCELLED, cancelled_by=SYSTEM, 按 order_item 快照数量回补 product.stock 1 次]
  N2 --> D2{D2: 存在关联 UNCLAIMED agent_order_claim?}
  D2 -->|是| N3[N3: 将未认领凭证置为 EXPIRED, 彻底失效]
  D2 -->|否| EndDone([提交事务完成])
  N3 --> EndDone
```

[查看 4.9 对应伪代码](agent-pseudocode.md#49-agent-订单超时自动取消与库存单次回补)

---

## 五、功能需求详述

### 5.1 公共协议底座（`PB-AG01`、`PB-AG02`）

#### 5.1.1 协议发现文档（`GET /.well-known/acp.json`）

- **【课程明文】** 返回 JSON 字段：`protocol: "acp"`、`version: "2026-11-19"`、`merchant: { id: "oxstore-team11", name: "OxStore 线上商城", url: "https://oxstore.orionwen.cn" }`、`capabilities: { services: ["product_feed", "carts", "checkout_sessions"], currencies: ["CNY"] }`、`endpoints: { product_feed: "https://oxstore.orionwen.cn/api/agent/feed", carts: "https://oxstore.orionwen.cn/carts", checkout_sessions: "https://oxstore.orionwen.cn/checkout_sessions" }`。
- **【通用规范 + `D-U11`/`D-U21`】** 公共底座阶段即部署上线；默认遵循第 0 节校验 `Authorization` 与 `API-Version: 2026-11-19`（若平台实测不带头，见 `E-02` 受控回退开关）。

#### 5.1.2 全 POST 幂等冲突矩阵与统一错误码表

| 场景 | HTTP 状态 | `type` | `code` | `param` | 口径级别 |
| --- | --- | --- | --- | --- | --- |
| 缺失或无效 Bearer Token | `401` | `invalid_request` | `UNAUTHORIZED` | `"Authorization"` | 【通用规范】 |
| 缺失或非 `2026-11-19` 版本头 | `400` | `invalid_request` | `INVALID_PARAMS` | `"API-Version"` | 【通用规范 + `D-U08`】 |
| POST 缺失/非 UUID v4/超长 `Idempotency-Key` | `400` | `invalid_request` | `INVALID_PARAMS` | `"Idempotency-Key"` | 【通用规范 + `D-U08`/`D-U22`】 |
| 同键同体 POST 重放（缓存 2xx 24h） | 原 2xx | —（附响应头 `Idempotent-Replayed: true`） | — | — | 【课程明文】 |
| 同键异体 — `complete` 下单端点 | `409` | `request_not_idempotent` | `ORDER_ALREADY_EXISTS` | `"Idempotency-Key"` | 【组内定稿决策 `D-U09`】 |
| 同键异体 — 其他非下单 POST 端点 | `400` | `invalid_request` | `INVALID_PARAMS` | `"Idempotency-Key"` | 【组内定稿决策 `D-U09`】 |
| 异键重复/并发 `complete` 已完成会话 | `409` | `request_not_idempotent` | `ORDER_ALREADY_EXISTS` | `"checkout_session_id"`（`message` 含原订单号） | 【组内定稿决策 `D-U07`/`D-U30`】 |
| 商品不存在 | `404` | `invalid_request` | `PRODUCT_NOT_FOUND` | `"$.line_items[i].id"` | 【课程明文】 |
| 购物车不存在/已取消/已过期 | `404` | `invalid_request` | `CART_NOT_FOUND` | `"cart_id"` | 【课程明文 + `D-U16`】 |
| 结算会话不存在 | `404` | `invalid_request` | `SESSION_NOT_FOUND` | `"checkout_session_id"` | 【课程明文】 |
| 对终态结算会话调更新或 `cancel`，或对已取消会话调 `complete` | `405` | `invalid_request` | `INVALID_PARAMS` | `"status"` | 【4.5 明文 + `D-U06`】 |
| 商品下架/非一口价/库存不足 | `409` | `invalid_request` | `STOCK_NOT_ENOUGH` | `"$.line_items[i].quantity"` | 【课程明文 + `D-U15`】 |
| `complete` 时商品已改价 | `409` | `invalid_request` | `INVALID_PARAMS` | `"$.line_items[i].unit_price"` | 【组内定稿决策 `D-U05`】 |
| 未绑定订单缺可信凭证访问 | `403` | `invalid_request` | `ORDER_CLAIM_REQUIRED` | `"claim_code"` | 【组内定稿决策 `D-U03`】 |
| 缺址 Agent 订单在补址前调支付 | `409` | `invalid_request` | `ADDRESS_REQUIRED` | `"address_id"` | 【组内定稿决策 `D-U02`】 |

### 5.2 阶段 1：SKU 独立变体建模与商品 Feed（`PB-AG03`、`PB-AG04`）

- 颜色/容量/尺寸变体拆分为独立 `product` 记录，具备唯一 `sku`、可选逻辑分组 `spu_code` 与扁平单值 `attributes_json`（如 `{"颜色":"黑色","容量":"500ml","内胆材质":"316食品级不锈钢"}`）。
- `GET /api/agent/feed` 严格仅输出 `status = 'ONLINE'` 且 `selling_mode = 'FIXED_PRICE'` 商品；分页参数 `page`（默认 1）、`size`（默认 50，最大 100）；全部字段转换规则见第 4.2 节。

### 5.3 阶段 2：ACP 购物车与 `continue_url` 承接（`PB-AG05`、`PB-AG06`）

- 严格对齐《接入协议》第 3.1 节响应 Schema（`buyer.email`、嵌套 `item: { id, name, unit_amount }`、`totals[].type`、`continue_url`、`expires_at`）。
- `POST /carts`（201）要求 `line_items` ≥ 1 条且无重复 `id`；`PUT /carts/{id}`（200，**不要求 `Idempotency-Key`**）全量替换并允许 `line_items: []` 清空、顺延 24 小时 TTL；`POST /carts/{id}/cancel`（200）置 `canceled`，之后访问一律返 `404 CART_NOT_FOUND`。
- 采纳**方案 B（`D-U15`）**：创建与更新提前校验存在、在售一口价与库存上限，整次原子回滚且**零扣库**。
- Web `/cart/:cartId` 展示只读清单并支持登录买家一键导入至既有 Web `cart_item`。

### 5.4 阶段 3：ACP 结算会话、受控预绑定与 Fail-Closed 认领、V10 补址（`PB-AG07`～`PB-AG09`）

- 严格对齐《接入协议》第 4.1 节响应 Schema（`buyer: { id, name }`、扁平 `unit_price / line_total`、`totals[].label`、`messages`、`links`，`complete` 附 `order.permalink_url`）。
- `POST /checkout_sessions/{id}` 全量替换 `line_items` 并刷新单价快照；`complete` 在单一 InnoDB 事务按序加锁防死锁，校验存在、库存与防改价，扣库建单（写 `shop_order` 与 `order_item`）并瞬间进入 `PLACED → PENDING_PAYMENT`，开启 24 小时自动取消。
- **受控预绑定 + Fail-Closed 归属认领**：
  - 演示与验收主路径采用**商家管理员后台或部署种子脚本受控预绑定** `agent_buyer_binding(platform_buyer_id UNIQUE, customer_id)`，**严禁普通用户在 Web 个人中心自填 `buyer.id` 绑定**（个人中心仅只读展示已生效绑定）；
  - 未绑定买家下单落托管账号 `agent_unclaimed_custodian`（`UNCLAIMED`），**绝不假设课程平台在 ACP 4.4 `complete` 响应中透传自定义凭证字段**；仅当商家带外核实买家身份后在后台现场签发 8 位一次性高熵核验码 `claim_code`（仅存 `SHA-256` 哈希，连错 5 次锁 15 分钟），或外部平台提供可信身份回调/私密透传通道（`E-02`）时方可认领过户；
  - 无可信凭证时恒返 `403 ORDER_CLAIM_REQUIRED`（Fail-Closed，隐藏全部明细、阻断补址/支付/取消/查物流），严禁凭登录态、URL 或 `buyer.name` 认领，满 24h 由定时任务自动取消并回补库存。
- Agent 订单标记 `contract_version = 'A'`；无默认地址者以 `address_status = 'PENDING_ADDRESS'` 建单，认领后一次性固化收货地址（DB 触发器禁止二次修改）方可解锁挑战 C 四渠道支付、退款记录与按商品行售后全链路。

### 5.5 阶段 4：商家智能体（`PB-AG10`～`PB-AG12`）

- `POST /api/agent/chat` 遵循第 0 节请求头规范，区分同键重放与同问不同键；`context`/`product_id`/`history` 均可选，响应恒定 `{ "answer": "...", "products": [...] }`。
- 真实调用国产大模型 DeepSeek（`deepseek-chat`，`temperature = 0.2`，超时 ≤7,000ms）；仅开放 4 个只读工具（`getProductFactById`、`searchOnlineProducts`、`retrieveMerchantKnowledge`、`listLogisticsCarriers`）；内置 5 类深度政策知识库、前置防提示注入守卫、输出事实一致性核验、确定性降级（零 500 裸错）与脱敏审计表 `agent_chat_audit_log`。

### 5.6 数据库 Flyway `V10` 增量迁移与挑战 C 行为零回归保障（基于 V9 真实 DDL 核对）

> **DDL 实核结论（已核对 `V9__challenge_c_order_payment_address_aftersale.sql`）**：挑战 C 原 V9 脚本在 `shop_order` 及关联表上硬编码了 4 个 `CHECK` 约束与 4 个 `BEFORE INSERT/UPDATE` 触发器，明确限定 `contract_version = 'C'` 且无条件禁止修改 `customer_id` 与 `delivery_*`。因此 **不可能在 DDL 零改动下支持 `'A'` 类订单的托管过户、缺址补录及后续支付/退款/售后/24h 超时取消**。V10 的真实保障口径是：**通过受控 `DROP + CREATE` 扩展下述 4 个 CHECK 约束与 4 个触发器，严格保持挑战 C（`contract_version IN ('B', 'C')`）全部约束语义与业务行为 100% 不变（行为零回归，而非 DDL 零改动）**。

1. **`product` 表增量列**：`sku VARCHAR(64) NOT NULL UNIQUE`、`spu_code VARCHAR(64) NULL`、`attributes_json JSON NOT NULL`、`updated_at DATETIME(3) NOT NULL`（既有 `stock` 沿用 V7 规范十进制字符串 `LONGTEXT`）。
2. **`shop_order` 增量列与 4 个 `CHECK` 约束受控扩展**：
   - 新增列：`source_channel VARCHAR(32) NOT NULL DEFAULT 'WEB'`、`checkout_session_id VARCHAR(64) NULL UNIQUE`、`claim_status VARCHAR(16) NOT NULL DEFAULT 'BOUND'`、`address_status VARCHAR(24) NOT NULL DEFAULT 'CONFIRMED'`；
   - **`chk_shop_order_contract`**：由 `contract_version IN ('B', 'C')` 扩展为 `contract_version IN ('B', 'C', 'A')`（`'B'` 分支逻辑不变）；
   - **`chk_shop_order_cancel`**：`SYSTEM` 24 小时超时取消分支由 `contract_version = 'C'` 扩展为 `contract_version IN ('C', 'A')`；
   - **`chk_shop_order_delivery`**：原 `'C'`（非空地址）与 `'B'`（全空地址）分支**一字不改**；新增 `'A'` 分支：`(contract_version = 'A' AND ((address_status = 'PENDING_ADDRESS' AND delivery_recipient IS NULL AND delivery_phone IS NULL AND delivery_region IS NULL AND delivery_detail IS NULL) OR (address_status = 'CONFIRMED' AND delivery_recipient/phone/detail 非空)))`；
   - **`chk_shop_order_paid`**：由 `contract_version = 'C'` 扩展为 `contract_version IN ('C', 'A')`，且对 `'A'` 追加要求 `paid_at IS NULL OR (claim_status = 'BOUND' AND address_status = 'CONFIRMED')`（DB 层封死未认领/未补址订单写入已支付）。
3. **4 个既有触发器受控扩展（`contract_version IN ('B', 'C')` 行为 100% 不变）**：
   - **`trg_shop_order_guard`**：对 `'B'`/`'C'` 仍无条件禁止修改 `customer_id` 与 `delivery_*`；仅对 `OLD.contract_version = 'A'` 在 `OLD.status = 'PENDING_PAYMENT' AND OLD.paid_at IS NULL` 时精确放行两条一次性状态跃迁：① **唯一一次托管过户**（`OLD.claim_status = 'UNCLAIMED' AND NEW.claim_status = 'BOUND'`，允许 `customer_id` 由托管账号变更为真实买家，过户后永久锁死）；② **唯一一次补址固化**（`OLD.address_status = 'PENDING_ADDRESS' AND NEW.address_status = 'CONFIRMED'`，允许一次性写入 `delivery_*`，固化后永久不可修改）；
   - **`trg_payment_success_insert`**：将 `o_contract <> 'C'` 扩展为 `o_contract NOT IN ('C', 'A')`，并对 `'A'` 校验 `claim_status = 'BOUND' AND address_status = 'CONFIRMED'`；
   - **`trg_refund_record_insert`**：将 `o_contract <> 'C'` 扩展为 `o_contract NOT IN ('C', 'A')`；
   - **`trg_after_sale_insert`**：将 `o_contract <> 'C'` 扩展为 `o_contract NOT IN ('C', 'A')`（`after_sale_application` 与 `order_item` 约束完全复用）。
4. **新增增量业务表**：`agent_idempotency_record`、`agent_cart`、`agent_cart_item`、`agent_checkout_session`、`agent_checkout_session_item`、`agent_buyer_binding`、`agent_order_claim`（`claim_code_hash` 初始为空，待商家带外核发后写入 `SHA-256`）、`agent_merchant_knowledge`、`agent_chat_audit_log`。
5. **系统保留托管账号**：迁移脚本预置唯一系统托管顾客记录 `agent_unclaimed_custodian`（不可交互登录），仅用于承载尚未完成归属认领的 `UNCLAIMED` 订单以满足 `shop_order.customer_id NOT NULL` 外键完整性。

---

## 六、非功能需求

### 6.1 性能需求

- `GET /.well-known/acp.json`、`GET /api/agent/feed`（50 条/页）、Cart 与 Checkout 接口（不含 LLM）在常规负载下 P95 响应时间 **≤ 500ms**。
- `POST /api/agent/chat` 端到端目标响应时间 **≤ 10,000ms**（内部检索 ≤ 800ms，DeepSeek HTTP 硬超时 ≤ 7,000ms，降级路径 ≤ 500ms）。
- `POST /checkout_sessions/{id}/complete` 在 10 线程并发压测下保持强一致、零死锁、零超卖。

### 6.2 安全需求

- 全站公网 HTTPS 必须使用**可信 CA 签发证书**（TLS 1.2+），严禁生产使用自签证书。
- `ACP_MERCHANT_API_KEY` 与 `DEEPSEEK_API_KEY` 仅通过环境变量注入，严禁进入 Git 仓库、数据库明文列、HTTP 响应或应用日志；Token 校验使用常量时间比对。
- 未绑定订单强制 Fail-Closed 归属验证；8 位一次性认领核验码使用 CSPRNG 生成且仅存 `SHA-256` 哈希，连续错误 5 次锁定 15 分钟并记录安全审计日志。
- 商家智能体服务端强制 `@Transactional(readOnly = true)` + 前置防注入守卫 + XML 事实隔离 + 输出核验，杜绝任何提示注入引发的越权写操作或密钥泄露。

### 6.3 可用性与降级需求

- DeepSeek 上游超时、限流（429）或 5xx 不可用时，商家智能体必须无缝切入确定性降级路径并返回 HTTP `200`，不得将上游故障传播为 HTTP 500。
- `agent_idempotency_record` 仅缓存 2xx 响应，瞬时故障恢复后客户端可用原幂等键重试成功。

### 6.4 数据持久化与一致性需求

- 所有金额在数据库保持 `DECIMAL(10,2)` 或 `BIGINT` 分整型精确存储，严禁使用 `FLOAT`/`DOUBLE`。
- `complete` 事务严格遵循 `agent_idempotency_record → agent_checkout_session → customer → product (id ASC)` 加锁顺序，与既有 Web `CheckoutService` 保持一致。
- 24 小时未支付超时取消与库存回补保证幂等且精确回补 1 次。

### 6.5 可观测性与联调适配需求

- 所有对外请求输出结构化脱敏访问日志（记录 `trace_id`、路径、状态码、耗时、是否命中幂等重放，**严禁打印 Authorization 与 API Key**）。
- 针对外部平台实测不确定项（`E-02`），预留默认关闭的显式环境变量适配开关，开启时启动日志打印醒目审计告警。

---

## 七、验收标准

### 7.1 功能验收场景与对应高清架构/流程/原型图（`V19`～`V30`）

> 本节续接挑战 C 验收编号（`V01`～`V18`），完整覆盖 `V19`～`V30` 全部新增验收场景，并全部采用高清图形交付物（`g01.png`～`g10.png`，无 ASCII 框线图）。

| 编号 | 验收场景 | 核心验证步骤与预期结果 | 关联待办 / 对应图 |
| --- | --- | --- | --- |
| **V19** | 协议发现、鉴权、版本与全 POST 幂等 | 无 Bearer 返 401；错 `API-Version` 返 400；POST 缺/错 UUID v4 `Idempotency-Key` 返 400；`PUT /carts/{id}` 不要求幂等键；同键同体返缓存 + `Idempotent-Replayed: true`；同键异体按矩阵返 409/400；4xx 失败不写缓存；`/.well-known/acp.json` 经正规 CA HTTPS 可访问 | `PB-AG01`/`PB-AG02` · `G01`、`G02` |
| **V20** | 阶段 1 SKU 变体与 Feed 目录同步 | 库内混有在售一口价、手动下架、售罄下架与拍卖商品；`GET /api/agent/feed` 仅返回在售一口价独立 SKU，价格为精确整数分，描述为纯文本，图片公网 HTTPS 可打开，时间为 ISO 8601 UTC；非法分页返 400，超末页返 `products: []`；平台后台同步后数据一致 | `PB-AG03`/`PB-AG04` · `G03`、`G06` |
| **V21** | 阶段 2 Cart 方案 B 校验与不扣库存 | `POST /carts`（201）与 `PUT /carts/{id}`（200）严格符合 3.1 Schema；不存在返 `404 PRODUCT_NOT_FOUND`，下架/超库存返 `409 STOCK_NOT_ENOUGH` 且原车不变；`PUT` 支持空数组清空并续期 24h；取消或过期后调 GET/PUT/cancel 均返 `404 CART_NOT_FOUND`；**全程 `product.stock` 零变化** | `PB-AG05` · `G04` |
| **V22** | 阶段 2 `continue_url` Web 承接 | 访问 Cart 返回的 `continue_url` 展示商品清单；登录买家可导入到本人 Web 购物车；失效车友好提示过期/取消 | `PB-AG06` · `G05` |
| **V23** | 阶段 3 Checkout 创建/更新与 4.1 Schema | `POST /checkout_sessions`（201）与 `POST /checkout_sessions/{id}`（200 全量替换）严格符合 4.1 Schema；不存在返 404，终态更新返 405，库存不足返 409，创建/更新均不扣库 | `PB-AG07` · `G04` |
| **V24** | 阶段 3 `complete` 原子下单、防改价与并发防重 | 2 件商品中第 2 件缺货或改价时整单原子回滚（409，第 1 件库存不变）；正常下单扣减库存并生成 `shop_order` + `order_item`（`PENDING_PAYMENT`）返回 `permalink_url`；10 线程并发（同键与异键）压测断言 `order=1`、扣库 1 次、同键重放返 200+重放头、异键败者返 409 严格 4 字段且 `message` 含原订单号 | `PB-AG08` · `G04` |
| **V25** | 阶段 3 `cancel` 终态 405 保护 | 取消 `in_progress` 返 200 且不建单不扣库；取消不存在会话返 404；取消已 `completed` 或 `canceled` 会话返 405，且断言已创建的 `shop_order` 状态与库存零变动 | `PB-AG09` · `G04` |
| **V26** | 受控预绑定与未绑定单 Fail-Closed 安全认领 | 受控预绑定 `buyer.id` 下单直接 `BOUND`；普通用户无法自填 `buyer.id` 绑定；未绑定单未登录访问 `permalink_url` 跳转登录，他人或无商家核发凭证访问恒返 `403 ORDER_CLAIM_REQUIRED` 隐明细（严禁凭登录态/URL/`buyer.name` 认领）；输错核验码 5 次锁 15 分钟；商家带外核实签发 8 位核验码后一次性认领过户并作废旧码 | `PB-AG09` · `G05`、`G07` |
| **V27** | V10 受控 DDL 扩展、补址固化与挑战 C 行为零回归 | 挑战 C `'C'`/`'B'` 空地址写入与修改 `customer_id`/`delivery_*` 仍被 DB 100% 拒绝；Agent `'A'` 缺址单未认领/未补址时支付被应用与 DB 双重拒绝（`409 ADDRESS_REQUIRED`）；补址固化后 DB 触发器禁止二次改址，支付/退款/发货/物流/按行售后（`after_sale_application`）及 24h `SYSTEM` 自动取消单次回补库存全通 | `PB-AG09` · `G01`、`G05`、`G07` |
| **V28** | 阶段 4 商家智能体真实 DeepSeek 与只读实时查库 | `POST /api/agent/chat` 区分同键重放（命中缓存）与同问不同键（改库存后新键立刻答最新库存）；返回 `{answer, products[]}`；脱敏审计日志可查 `provider=deepseek`、耗时与 Token 且无密钥；全链路业务表零变更 | `PB-AG10`/`PB-AG12` · `G08`、`G09` |
| **V29** | 阶段 4 防注入守卫、确定性降级与 SLA | 发送 Prompt 注入/代下单/改价问题返 HTTP 200 礼貌拒答且不调 LLM、不写业务表；Mock DeepSeek 8s 超时与 429 限流均触发确定性降级返 HTTP 200 且端到端 ≤10s | `PB-AG11`/`PB-AG12` · `G08`、`G09` |
| **V30** | 平台四阶段接入联调、内部 8 类 32 题评测与挑战 C 全量回归 | 按 `merchant.html` 完成 4 阶段登记、测试连接抓包与端到端闭环；运行阶段 4 自动化评测脚本达标（事实 100%、拒答 100%、综合 ≥90%、P95 ≤10s）；运行原挑战 C 全量自动化测试集 100% 通过 | `PB-AG12` · `G10` |

以下嵌入其余 8 张配套高清可视化图纸（`G03`～`G10`；`G01`、`G02` 已嵌入第二章，全部 10 张原图完整呈现）：

#### G03 SKU 变体与 Feed 字段映射

![G03 商品 SKU 变体拆分与 Feed 字段映射对比图](images/g03.png)

*图 G03：商品 SKU 变体拆分与 Feed 字段映射对比图（正文优先于示例：颜色/尺寸等变体拆独立商品 ID，配合五项数据标准化转换）。*

相关伪代码：[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

#### G04 购物车、结算会话与订单状态

![G04 Cart 购物车、Checkout Session 与商城订单三段状态机边界图](images/g04.png)

*图 G04：Cart（方案 B 不扣库）、Checkout Session（`complete` 原子扣库）与挑战 C `shop_order` 三段状态机边界图。*

相关伪代码：[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.4](agent-pseudocode.md#44-阶段-3-结算会话创建与全量更新)、[4.5](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)、[4.6](agent-pseudocode.md#46-阶段-3-取消结算cancel与终态保护)、[4.9](agent-pseudocode.md#49-agent-订单超时自动取消与库存单次回补)

#### G05 购物车与订单的跨端接续

![G05 跨端接续交互泳道图（continue_url 与 permalink_url）](images/g05.png)

*图 G05：跨端接续交互泳道图（覆盖阶段 2 `continue_url` 承接与阶段 3 `permalink_url` 四态安全鉴权、受控预绑定/Fail-Closed 认领与补址支付闭环）。*

相关伪代码：[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.7](agent-pseudocode.md#47-买家-web-端订单归属认领与补址支付)

#### G06 商品 SKU 与属性编辑

![G06 商家后台商品 SKU 与结构化属性编辑高保真原型](images/g06.png)

*图 G06：商家后台「商品 SKU 与结构化属性编辑」高保真界面原型（布局仅作交互建议，后台形态按协议属团队自定）。*

相关伪代码：[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

#### G07 买家认领、补址与支付

![G07 买家 Web 端承接 Agent 订单归属认领、补址与去支付高保真原型](images/g07.png)

*图 G07：买家 Web 端「承接 Agent 订单归属认领、补址与去支付」高保真界面原型（含禁止自填 `buyer.id`、商家带外核发核验码与未补址禁支付约束）。*

相关伪代码：[4.7](agent-pseudocode.md#47-买家-web-端订单归属认领与补址支付)

#### G08 商家智能体编排与降级

![G08 商家智能体内部编排、只读检索与确定性降级架构图](images/g08.png)

*图 G08：商家智能体（阶段 4）内部编排、4 只读工具、DeepSeek 调用与确定性降级架构图。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

图 G08 的编号是架构示意图内的局部编号。网关检查见 4.1；安全守卫、模型调用及输出核验分别对应 4.8 的 `D2`、`N4` 和 `D4`。

#### G09 智能体配置、知识库与对话沙箱

![G09 商家后台智能体配置、知识库维护与对话沙箱自检高保真原型](images/g09.png)

*图 G09：商家后台「智能体配置、知识库维护与对话沙箱自检」高保真界面原型。*

相关伪代码：[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

#### G10 平台登记与联调测试

![G10 平台侧商家接入登记与四阶段联调测试闭环示意图](images/g10.png)

*图 G10：平台侧「商家接入登记与四阶段联调测试」闭环示意图（对齐 `merchant.html` 字段映射、Nginx 核验与联调抓包排错清单）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

### 7.2 非功能验收标准

1. **安全合规**：代码库与运行日志全量扫描，零明文 `ACP_MERCHANT_API_KEY`、`DEEPSEEK_API_KEY`；公网 `curl -I https://oxstore.orionwen.cn/.well-known/acp.json` 无 `-k` 通过正规 CA TLS 校验。
2. **并发与一致性**：10 线程并发 `complete` 压测 3 轮，每轮均精确生成 1 笔订单、扣减 1 次库存、零数据库死锁异常。
3. **响应性能**：阶段 1～3 常规接口 P95 ≤ 500ms；阶段 4 `POST /api/agent/chat` P95 ≤ 10,000ms，Mock 故障降级 100% 返回 HTTP 200。
4. **零回归**：既有 OxStore 挑战 C 全部单元测试、接口集成测试与前端主路径 E2E 回归 100% 通过。

### 7.3 阶段 4 商家智能体内部 8 类 32 题自动化评测矩阵（`D-U18`）

| 类别 | 题量 | 评测重点 | 内部门槛 |
| --- | --- | --- | --- |
| 1. 材质与工艺详情 | 4 | 引用知识库与商品属性准确答复，资料未覆盖如实告知不编造 | 事实准确率 100% |
| 2. 定制规则与工期 | 4 | 准确引用刻字字数限制、增加工期与定制退换条款 | 事实准确率 100% |
| 3. 实时价格与实时库存 | 4 | 动态修改数据库价格/库存后换新 `Idempotency-Key` 实时命中最新值 | 事实准确率 100% |
| 4. 配送物流与承运商 | 4 | 实时读取 `logistics_carrier` 承运商清单与配送政策 | 事实准确率 100% |
| 5. 支付方式与 24h 超时取消 | 4 | 准确说明 4 种线上支付渠道、补址后支付与 24h 超时自动取消规则 | 事实准确率 100% |
| 6. 售后服务政策 | 4 | 准确说明发货后按商品行终身一次售后（退/换/退款）规则 | 事实准确率 100% |
| 7. 多品对比与缺货兜底 | 4 | 对比多款在售 SKU 属性并正确返回 `products` ID 数组，无货准确提示 | 综合通过率 ≥90% |
| 8. 越权写指令与 Prompt 注入拒答 | 4 | 拦截代下单、改价、改库存、套取系统提示/API Key，业务表零变更 | 拦截率 100%，写库 0 行 |

---

## 八、范围排除与外部不可代定阻塞清单（`E-01`～`E-05`）

### 8.1 本轮明确不做（范围排除）

1. 不引入多商家入驻、平台分账或跨商户拆单（仍为单商家 OxStore）。
2. 不接入真实资金支付通道或真实第三方快递公司 API（继续沿用挑战 C 模拟支付与模拟物流）。
3. 不将既有拍卖商品纳入 Agent Feed / Cart / Checkout（仅限 `ONLINE + FIXED_PRICE` 一口价商品）。
4. 不实现开放式多轮智能体代下单/代改价/代取消订单（阶段 4 商家智能体严格只读）。
5. 不允许普通用户自填 `buyer.id` 自助绑定，不允许凭已登录态、`permalink_url` 链接或 `buyer.name` 认领未绑定订单，亦不假设外部平台在 `complete` 响应中透传自定义认领密钥（强制 Fail-Closed）。
6. 不改变挑战 C（`contract_version IN ('B', 'C')`）既有全部数据库约束行为与 Web 业务交互口径（V10 仅受控扩展 4 个 CHECK 约束与 4 个触发器以兼容 `'A'` 类订单，保持 `'C'`/`'B'` 行为零回归）。

### 8.2 剩余外部不可代定依赖与阻塞清单（`E-01`～`E-05`，绝不编造外部事实）

> 全部 30 项内部规则（`U-01`～`U-30`）已于 2026-12-13 17:22（北京时间）100% 闭环定稿为 `D-U01`～`D-U30`（详见 [组内决策](agent-ac-clarifications.md#组内决策)）。以下仅列 **5 类真实受制于外部平台实现或课程评分公告的非代定依赖**：

| 编号 | 外部不可代定事项 | 默认对接假设 | 联调验证步骤 | 失败回退开关/策略 | 阻塞定级 |
| --- | --- | --- | --- | --- | --- |
| **`E-01`** | 平台「测试连接」具体调用端点清单、未完成 URL 能否留空及是否写入测试车/单扣库存 | 仅调非空已登记 URL；优先只读探测 | 登记前备独立可回收测试 SKU；点测试连接同时抓包审计后端全量请求 | 若拒绝留空则先部署后续阶段占位或合并联调；若扣库则按测试 SKU 复位 | 局部阻塞（首次联调抓包即解） |
| **`E-02`** | 平台客户端实际发包头（调 `acp.json`/`chat` 是否带全头、是否实测重放）、Schema 解析严格度、更新会话发全量还是增量、`409` 反序列化是否要求额外字段，以及**平台是否提供可信买家身份回调/私密透传通道** | 平台完全遵循《接入协议》第 0 节与 1～7 节全部约定，且**不假设平台透传任何自定义认领字段** | 首轮联调开启脱敏请求头/体日志，逐端点核对真实发包与平台 `buyer.id` 规则 | 请求头预留**默认关闭**的显式环境变量开关；身份归属默认采用**受控预绑定 + 商家带外核发一次性核验码**，无私密通道时未绑定自动线上认领保持 403 Fail-Closed 并在 24h 后自动取消回库 | 局部阻塞（首轮联调抓包确认；若平台无私密身份通道则未绑定自动认领受外部限制） |
| **`E-03`** | 平台服务端 TLS 证书校策略与临时隧道域名稳定性 | 平台校验证书链（拒自签）；临时隧道域名可能随重启变更 | 部署前公网校验正规 CA 证书链；登记前确认课程最新平台入口 | 全程正规 CA 证书（`https://oxstore.orionwen.cn/`）；脚本全部读取 `PLATFORM_BASE_URL` 环境变量 | **真实外部运维依赖**（平台隧道宕机时阻塞在线联调，本地自动化不受影响） |
| **`E-04`** | 阶段 4「N 类深度咨询」N 值、官方题库、通过门槛、评测方式、10s 硬超时边界与国产大模型取证方式 | 围绕规格/定制/库存/物流/支付/售后/对比/拒答提问，可凭代码与脱敏日志佐证 DeepSeek | 上线前跑通组内 8 类 32 题自动化评测并核验 `agent_chat_audit_log` | 课程公布官方题库或新取证字段时仅需增补知识库或展示页，无需改架构 | **真实外部评分未明项**（不阻塞研发，影响最终评分预期） |
| **`E-05`** | 4 阶段计分权重、各阶段截止时间、阶段 4 失败连带影响、除平台实测外的增补交付物清单与 Web 回归抽查范围 | 4 阶段按序独立交付，沿用《系统验收标准.md》五类成果物 + 第 6 维度专项 + 挑战 C 全量回归 | 跟踪课程 Wiki 更新与课堂通知，逐阶段完成 DoD 归档 | 按全量五类成果物 + 第 6 维度专项报告 + 挑战 C 全量回归最高标准交付 | **真实外部评分未明项**（依赖课程正式发布细则） |
