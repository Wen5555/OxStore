# Agent+ 智能体架构升级需求-需求规格说明书

[产品待办](agent-backlog.md) · [流程伪代码](agent-pseudocode.md) · [验收决策记录](agent-ac-clarifications.md)

依据：《Agent+ 智能体架构升级需求》《接入协议》（`API-Version: 2026-11-19`）及[《Agent+ 需求与协议 · 补充澄清》](https://github.com/sebestp/coursewise/wiki/Agent%2B-需求与协议-·-补充澄清)。课程要求以三份文件合读为准；OxStore 的具体实现、异常细节和内部测试门槛不作为课程评分规则。

OxStore 第 11 组 · 基线 `main@2b382f1` · Spring Boot / MySQL 8 / React 18

## 一、引言

### 1.1 文档目的

在既有 Web 商城上增加平台购物接口和只读导购。平台负责对话、收集手机号与收货地址并发起下单；商城负责商品事实、账号归属、库存、订单和履约。协议不涉及真实资金支付。

### 1.2 项目范围

| 阶段 | 交付 | 验收入口 |
| --- | --- | --- |
| 1 商品可发现 | 发现文档、通用网关、变体和 Feed | PB-AG01～04 |
| 2 购物车 | 估价、修改、取消和可选 Web 接续 | PB-AG05～06 |
| 3 下单 | 会话、手机号注册与登录、订单、地址、库存和履约 | PB-AG07～09 |
| 4 答疑 | 真实国产大模型、只读检索、咨询评测 | PB-AG10～12 |

### 1.3 术语表
| 术语 | 含义 | 
| --- | --- | 
| 商户身份 | 由请求头 Bearer 验证。 |
| buyer | 平台传入的顾客标识，不是商城账号，也不是认证凭证。 |
| 账号归属 | 由 buyer.phone 对应的注册账号确定。 |
|shipping_address.phone | 收件电话，可以与 buyer.phone 不同。 |
|购物车| 仅估价。 |
|结算会话| 提供权威价格。 |
|订单 | 在 complete 事务中生成，并归属注册账号。 |
|四阶段完整链路 | 课程要求包含的范围。 |
|本组标注 | 标注“本组”的数据库、时限、选项及错误分支是工程选择，详见组内决策。|

## 二、系统概述

### 2.1 系统目标

四阶段依次解锁，分别验收计分。平台只调用登记的公网 HTTP 接口，商城保留挑战 C 的用户名密码登录、交易、模拟支付、物流、收藏与按商品行售后。

### 2.2 系统范围与增量架构

本组通过 Nginx 将 ACP 和 Web 请求分别路由至两个 SecurityFilterChain。对外使用商户密钥，对内按顾客或卖家身份授权；DeepSeek 只读取商品与政策事实。

#### G01 总体系统与公网接入

![G01 OxStore Agent+ 总体系统与公网接入架构图](images/g01.png)

*图 G01：OxStore Agent+ 总体系统与公网接入架构图（标明外部平台、Nginx 根路径分流、双 SecurityFilterChain、阶段 4 DeepSeek 编排与 V10 数据库行为零回归红线）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

#### G02 四阶段验收路线与协议端点

![G02 4 阶段渐进解锁验收路线与协议端点总览图](images/g02.png)

*图 G02：4 阶段渐进解锁验收路线与协议端点总览图（阶段 1 → 2 → 3 → 4，依次独立验收计分）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)、[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.5](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

---

## 三、用户角色与用例

### 3.1 用户角色定义

| 角色 | 身份说明 | 认证方式 | 权限边界 |
| --- | --- | --- | --- |
| **课程公共平台 / 平台购物助手** | 外部 ACP 客户端，代买家拉取目录、操作购物车、发起结算并咨询商家智能体 | `Authorization: Bearer <ACP_MERCHANT_API_KEY>` + `API-Version: 2026-11-19` | 仅可调用公开 ACP 端点与 `POST /api/agent/chat`；不能直接完成 Web 支付或读取他人隐私订单 |
| 买家 | 已有账号或按手机号自动注册的顾客 | 用户名密码或手机号验证码 | 仅操作本人订单、支付、补地址、查物流和售后 |
| 商家管理员 | 单商家运营人员 | 商城后台登录 | 维护商品与政策，按有效地址发货；无权替换订单归属 |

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
| `B-017b` | 手机号验证码登录；未注册时自动建号，可引导设置密码 | 买家 | Web 登录页 | `PB-AG09` |
| `B-017c` | 从 `permalink_url` 回商城，登录后查看本人订单并支付 | 买家 | Web `/orders/:orderId` | `PB-AG09` |
| `B-017d` | 发货前向缺址订单补充有效地址，支付前后均可 | 买家 | Web `/orders/:orderId` | `PB-AG09` |

### 3.4 卖家增量配置用例（`S-011`～`S-014`）

| 用例编号 | 用例名称 | 触发角色 | 形态说明（`T-10` 协议团队自定） | 关联待办 |
| --- | --- | --- | --- | --- |
| `S-011` | 维护商品唯一 SKU、SPU 分组与单值结构化属性 | 商家管理员 | 迁移种子脚本 + 轻量卖家商品编辑页（含只读 Feed JSON 预览） | `PB-AG03` |
| `S-012` | 维护 5 类商家深度政策知识库 | 商家管理员 | 初始化种子脚本 + 轻量知识库管理页 | `PB-AG11` |
| `S-013` | 查看脱敏接入状态、脱敏调用日志与对话沙箱自检 | 商家管理员 | 只读运维视图 + 沙箱测试面板（密钥仅环境变量注入） | `PB-AG12` |
| `S-014` | 核验收货地址并发货 | 商家管理员 | 已备货但缺址时提示联系买家，禁止生成运单 | `PB-AG09` |

## 四、业务流程

本章列出 9 个核心流程。每张图下的链接直达[流程伪代码](agent-pseudocode.md)的对应章节。图中 D 表示判断，N 表示处理步骤，编号与伪代码注释逐一对应。

### 4.1 通用网关鉴权、版本校验与全 POST 幂等

```mermaid
flowchart TD

  Start(["ACP / Chat 请求"]) --> D1{"D1: 商户 Bearer 有效？"}
  D1 -->|否| E401["401 UNAUTHORIZED"]
  D1 -->|是| D2{"D2: API-Version 为 2026-11-19？"}
  D2 -->|否| E400V["400 INVALID_PARAMS，$.headers.API-Version"]
  D2 -->|是| D3{"D3: POST 请求？"}
  D3 -->|否| N1["N1: GET 或 PUT 直接执行业务"]
  D3 -->|是| D4{"D4: Idempotency-Key 为合法 UUID v4 且不超过 255 字符？"}
  D4 -->|否| E400K["400 INVALID_PARAMS，$.headers.Idempotency-Key"]
  D4 -->|是| N2["N2: 按商户、方法、实际路径、键串行检查缓存和请求摘要"]
  N2 --> D5{"D5: 命中成功回执？"}
  D5 -->|同体| N3["N3: 重放原状态及响应，Idempotent-Replayed: true"]
  D5 -->|异体| D6{"D6: 原请求为已成功下单的 complete？"}
  D6 -->|是| N4["N4: 409 ORDER_ALREADY_EXISTS，原订单对象及重放头"]
  D6 -->|否| E400["400 INVALID_PARAMS"]
  D5 -->|未命中| N5["N5: 执行业务，2xx 与写操作原子提交；会话终态前不清理回执"]
```

[查看 4.1 对应伪代码](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)

---

### 4.2 阶段 1 商品目录 Feed 分页拉取与标准化转换

```mermaid
flowchart TD
  Start(["GET /api/agent/feed，参数 page 和 size"]) --> D1{"D1: page 和 size 均为整数，且 page ≥ 1、1 ≤ size ≤ 100？"}
  D1 -->|否| E400["返回 400 INVALID_PARAMS，param 为 page 或 size"]
  D1 -->|是| N1["N1: 在售一口价且有库存，含定制品；按 ID 排序分页"]
  N1 --> D2{"D2: 当前页结果集为空？"}
  D2 -->|是 超末页或无在售商品| N2["N2: 返回 200，products = []，保留真实 total、page 和 size"]
  D2 -->|否| N3["N3: 整数分、纯文本、公网图、UTC；定制品标注需回 Web 端下单"]
  N3 --> End(["返回 200 OK"])
```

[查看 4.2 对应伪代码](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

---

### 4.3 阶段 2 ACP 购物车创建、全量更新、查询与取消（方案 B）

```mermaid
flowchart TD

  Start(["ACP Cart"]) --> D1{"D1: 创建还是访问已有车？"}
  D1 -->|创建| N1["N1: 要求非空 line_items"]
  D1 -->|已有| D2{"D2: 存在、有效且未过期？"}
  D2 -->|否| E404["404 CART_NOT_FOUND"]
  D2 -->|GET| N2["N2: 按实时价返回估算快照 200"]
  D2 -->|cancel| N3["N3: 返回取消前快照 200，后续访问 404"]
  D2 -->|PUT| N4["N4: 全量替换，允许空数组"]
  N1 --> D3{"D3: 行格式、商品存在、可售、非自由定制且库存足够？"}
  N4 --> D3
  D3 -->|否| Err["400 参数或定制品 / 404 不存在 / 409 库存，保留原车"]
  D3 -->|是| N5["N5: 保存购物车，24h 有效，201 或 200；不扣库存"]
```

[查看 4.3 对应伪代码](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)

---

### 4.4 阶段 3 结算会话创建与全量更新

```mermaid
flowchart TD

  Start(["创建或更新 checkout session"]) --> D1{"D1: line_items 非空、无重复、数量正整数？buyer 各字段可选"}
  D1 -->|否| E400["400 INVALID_PARAMS"]
  D1 -->|是| D2{"D2: 创建或更新状态？"}
  D2 -->|不存在| E404["404 SESSION_NOT_FOUND"]
  D2 -->|终态更新| E405["405 INVALID_PARAMS，组内约定"]
  D2 -->|创建或进行中| D3{"D3: 商品存在、非自由定制、可售且库存足够？"}
  D3 -->|否| Fail["404 不存在 / 400 定制品 / 409 库存不足"]
  D3 -->|是| N1["N1: 全量保存明细及价格快照，不预占或扣减库存"]
  N1 --> N2["N2: 返回 201 或 200 及完整权威状态"]
```

[查看 4.4 对应伪代码](agent-pseudocode.md#44-阶段-3-结算会话创建与全量更新)

---

### 4.5 阶段 3 完成结算（complete）、防改价与并发防重

```mermaid
flowchart TD

  Start(["POST /checkout_sessions/id/complete，网关未重放"]) --> N1["N1: 事务锁定会话"]
  N1 --> D1{"D1: 会话状态？"}
  D1 -->|不存在| E404["404 SESSION_NOT_FOUND"]
  D1 -->|completed| E409["409 ORDER_ALREADY_EXISTS，原订单对象及重放头"]
  D1 -->|canceled| E405["405 INVALID_PARAMS，组内约定"]
  D1 -->|in_progress| D2{"D2: 有可用 buyer.phone，且可选 shipping_address 若传则有效？"}
  D2 -->|否| E400["400 INVALID_PARAMS，提示补充或更正"]
  D2 -->|是| N2["N2: 按手机号串行复用或建号，用户名为手机号，随机初始密码"]
  N2 --> D3{"D3: 能确定唯一注册账号？"}
  D3 -->|否| Conflict["回滚，409 INVALID_PARAMS，人工核实冲突"]
  D3 -->|是| N3["N3: 商品按 ID 升序加锁，按请求原序校验全部行"]
  N3 --> D4{"D4: 存在、可由 ACP 下单、库存足够且未改价？"}
  D4 -->|缺货或下架| Short["409 STOCK_NOT_ENOUGH，指出商品，整单回滚，会话仍 in_progress"]
  D4 -->|不存在、定制或改价| Fail["404 或 400 或 409，整单回滚"]
  D4 -->|是| N4["N4: 直接扣减 product.stock，不预占"]
  N4 --> D5{"D5: 收到 shipping_address？"}
  D5 -->|是| N5["N5: 保存收货人、电话及地址快照"]
  D5 -->|否| N6["N6: 标记待补地址，可支付，发货前必须补齐"]
  N5 --> N7["N7: 建待支付订单，启动 24h 计时，会话置 completed"]
  N6 --> N7
  N7 --> End(["200：权威状态、order 及 permalink_url"])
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
  D2 -->|否 已 completed 或 canceled| E405["405 invalid_request / SESSION_NOT_CANCELABLE，不改订单或库存"]
  D2 -->|是| N2[N2: 置 status=canceled, 不建单不扣库, 返 200 完整权威字段]
```

[查看 4.6 对应伪代码](agent-pseudocode.md#46-阶段-3-取消结算cancel与终态保护)

---

### 4.7 买家 Web 端手机号登录、支付与发货前补址

```mermaid
flowchart TD

  Start(["买家访问 permalink_url"]) --> D1{"D1: 已登录？"}
  D1 -->|否| D2{"D2: 登录方式？"}
  D2 -->|用户名及密码| N1["N1: 保留原登录方式"]
  D2 -->|手机号及验证码| N2["N2: 验证成功后按手机号复用或自动创建账号"]
  N1 --> D3{"D3: 认证成功且是订单本人？"}
  N2 --> D3
  D1 -->|是| D3
  D3 -->|否| Err["未登录 401 或非本人 403，不展示订单"]
  D3 -->|是| N3["N3: 查看订单，待支付可付款；发货前可补齐缺失地址"]
  N3 --> N4["N4: 已支付后商家确认并备货；发货操作锁定订单"]
  N4 --> D4{"D4: 收货地址有效？"}
  D4 -->|否| N5["N5: 拒绝发货，保留备货状态，提示买家补址"]
  N5 -->|本人补齐后重试| N4
  D4 -->|是| N6["N6: 发货、查物流、收货及 Web 售后"]
```

[查看 4.7 对应伪代码](agent-pseudocode.md#47-买家-web-端手机号登录支付与发货前补址)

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
  N3 --> N4["N4: 隔离事实和问题，真实调用国产大模型 DeepSeek，组内超时 7000 ms"]
  N4 --> D3{"D3: DeepSeek 按时成功返回？"}
  D3 -->|否 超时/429/5xx| N5["N5: 确定性降级，用实时商品事实和政策模板拼装答复"]
  D3 -->|是| D4{"D4: 核验通过？无密钥或越权承诺，价格与库存符合实时数据"}
  D4 -->|否| N5
  D4 -->|是| N6["N6: 返回 answer，products 仅列回答涉及的商品"]
  N1 --> N7["N7: 写入脱敏 agent_chat_audit_log 并返回 HTTP 200"]
  N5 --> N7
  N6 --> N7
```

[查看 4.8 对应伪代码](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

---

### 4.9 Agent 订单超时自动取消与库存单次回补

```mermaid
flowchart TD

  Start(["挑战 C 超时扫描"]) --> N1["N1: 锁订单，核对创建时间和支付状态"]
  N1 --> D1{"D1: 待支付且满 24 小时仍未付？"}
  D1 -->|否| Skip(["已支付、已取消或未到期，跳过"])
  D1 -->|是| N2["N2: SYSTEM 取消，按订单行一次性回补 product.stock"]
  N2 --> End(["提交；checkout session 保持 completed"])
```

[查看 4.9 对应伪代码](agent-pseudocode.md#49-agent-订单超时自动取消与库存单次回补)

---

## 五、功能需求详述

### 5.1 公共协议与发现

#### 5.1.1 发现文档及请求头

阶段 1 必验 `GET /.well-known/acp.json`。业务路径可以自定，平台按登记地址调用；发现文档、登记表和实际路由必须一致。本组保留第 3.2 节路径，发现文档采用以下示例，`capabilities` 和 `transports` 枚举由团队选择。

```json
{
  "name": "第11组·OxStore商城",
  "protocol": {"name": "acp", "supported_versions": ["2026-11-19"]},
  "transports": ["rest"],
  "capabilities": {"services": ["product_feed", "carts", "checkout"]},
  "endpoints": {
    "product_feed": "https://oxstore.orionwen.cn/api/agent/feed",
    "carts": "https://oxstore.orionwen.cn/carts",
    "checkout_sessions": "https://oxstore.orionwen.cn/checkout_sessions"
  }
}
```

所有对外接口校验 `Authorization: Bearer <token>` 与 `API-Version: 2026-11-19`。Feed、Cart、Checkout 共用商户生成的一把 key，课程不限定格式、不强制轮换；Chat 可单独配置，本组与发现文档一起共用。商户密钥不是模型密钥。全部 POST（包括 Chat）带 UUID v4 `Idempotency-Key`，不超过 255 字符；GET、PUT 不要求此头。

#### 5.1.2 幂等、错误与回执

幂等作用域为商户级，同一 key 跨接口互不影响。本组唯一键为 `(merchant_id, http_method, resource_path, idempotency_key)`，路径包含实际资源 ID，以规范化 JSON 摘要区分请求体。首请求与并发重试按唯一键串行，成功回执与业务变更原子提交。关联会话的缓存**至少保留至会话终态**，本组从终态起再保留 24h；未到终态不可按创建时间清除。无关联会话的回执保留 24h。本组仅缓存 2xx，4xx/5xx 不写成功回执。已完成会话的订单引用长期保留，清理回执也不允许重建订单。

常规错误对象含 `type`、`code`、`message`、`param`；除特别标注外 `type=invalid_request`。课程规定 `ORDER_ALREADY_EXISTS` 必须返回原订单对象和重放头；以下触发条件及将对象放入 `order` 的方式为本组约定。

| 场景 | HTTP / code | 参数或结果 |
| --- | --- | --- |
| Bearer 缺失或无效 | 401 UNAUTHORIZED | `$.headers.Authorization` |
| 版本缺失或不匹配 | 400 INVALID_PARAMS | `$.headers.API-Version` |
| POST 键缺失或非法 | 400 INVALID_PARAMS | `$.headers.Idempotency-Key` |
| 同键同体且成功回执有效 | 原 2xx | 原响应与 `Idempotent-Replayed: true`，不再执行业务 |
| 同键异体，原操作不是成功的下单 | 400 INVALID_PARAMS | 不覆盖原回执；未缓存的失败请求可修正后重试 |
| 成功下单后同键异体、异键重复、并发败者或回执已清理后再次完成 | 409 ORDER_ALREADY_EXISTS | `request_not_idempotent`，原 `order` 对象与 `Idempotent-Replayed: true` |
| 商品不存在 / 购物车无效 / 会话不存在 | 404 PRODUCT_NOT_FOUND / CART_NOT_FOUND / SESSION_NOT_FOUND | 对应行 ID、购物车或会话标识 |
| 新请求取消 `completed` 或 `canceled` 会话 | 405 SESSION_NOT_CANCELABLE | `type=invalid_request`，`param=status`，订单与库存不变 |
| 终态更新或对已取消会话下单 | 405 INVALID_PARAMS | 组内约定，`param=status`，不套用取消错误码 |
| 下架或库存不足 | 409 STOCK_NOT_ENOUGH | `message` 指出商品 ID，`param=$.line_items[i].quantity` 按原请求索引 |
| 单价已变 | 409 INVALID_PARAMS | `$.line_items[i].unit_price`，更新会话后重新确认 |
| 自由定制商品进入 ACP 交易 | 400 INVALID_PARAMS | `$.line_items[i].id`，需回 Web 端下单 |
| 未处理的内部异常 | 500 INTERNAL_ERROR | `processing_error`，不暴露堆栈 |

`409 ORDER_ALREADY_EXISTS` 响应示例（响应头 `Idempotent-Replayed: true`）：

```json
{
  "type": "request_not_idempotent",
  "code": "ORDER_ALREADY_EXISTS",
  "message": "该会话已有订单",
  "param": "checkout_session_id",
  "order": {
    "id": "ORD-001",
    "checkout_session_id": "cs_001",
    "permalink_url": "https://oxstore.orionwen.cn/orders/ORD-001"
  }
}
```

### 5.2 阶段 1：商品 Feed

只接受 `page`、`size` 分页，默认 1、50，上限每页 100；不提供关键词搜索或额外过滤，平台拉全量自行检索。本组非法分页返 400，超末页返 200、`products: []` 及真实 `total`。按 ID 稳定排序，响应含 `products/total/page/size`。

全局唯一 `id` 可为数字或字符串，本组输出字符串；`sku` 可选，本组维护唯一 SKU。颜色、容量等可选购变体各有独立 ID。课程允许真实展示 `stock=0` 或排除售罄商品；本组仅返回 `ONLINE`、`FIXED_PRICE`、`stock>0` 的商品。价格为 CNY 整数分，库存真实，描述为纯文本，图片为公网 HTTPS 绝对地址，时间为 ISO 8601 UTC；无图、无属性分别用 `[]`、`{}`。

需要自由输入文字、模板或图案的定制品同样进入 Feed，在 `description` 或 `attributes` 标明“需回 Web 端下单”。商家智能体可推荐和答疑，但必须引导回 Web 定制。交易请求的 `line_items` 每行仅 `{id, quantity}`，无法携带自由参数；本组在 Cart 与 Checkout 均拦截该类商品。

### 5.3 阶段 2：购物车

Cart 与 Checkout 共用 `buyer: {id?, name?, email?, phone?}`，四字段均可选。购物车创建返回 201，查询、全量替换、取消返回 200。行项目嵌套 `item.{id,name,unit_amount}`，行和整车 `totals` 用 `type/amount` 表示估算小计或总额。取消返回取消前最终快照，之后访问返 `404 CART_NOT_FOUND`。

本组方案 B：创建时明细非空，PUT 可传空数组清空。拒绝重复 ID、非正整数数量、不可售商品和超库存，失败保留原车；只读实时价和库存，不扣、不预占、不触发支付。`expires_at` 属可选字段，本组创建后 24h 过期、成功 PUT 续期 24h，过期返回 404。`continue_url` 可供本人登录后导入 Web 购物车；Web 建车后由 Agent 接手的混合流程可在阶段 3 演示，不单独计分。

### 5.4 阶段 3：会话、账号与订单

1. 创建会话返回 201；更新全量替换 `line_items`，查询和更新均返回 200。创建、更新只读商品，不改变库存，保存单价快照。成功响应返回完整权威状态 `id/status/currency/line_items/totals/messages/links`，明细含 `id/name/quantity/unit_price/line_total`，汇总用 `label/amount`。
2. 平台在对话中询问手机号与收货地址。`complete` 的 `buyer` 仍为四项可选字段。手机号是归属依据：本组优先用本次 `buyer.phone`，缺省才取会话手机号；两处都无有效号码时返回 `400 INVALID_PARAMS`（`$.buyer.phone`），提示补全后重试，不能生成无主订单。不得按姓名、平台 ID、邮箱、收件电话或持有链接判定归属。
3. 手机号已注册则复用对应顾客；未注册则自动创建账号，用户名为手机号，随机初始密码仅存安全哈希。每笔订单必须归属注册账号。Web 保留用户名密码登录并新增手机号验证码登录；验证码通过后同样按手机号复用或创建，首次可引导设置或重置密码。登录后按 `customer_id` 授权，未登录跳登录、非本人拒绝访问。
4. `shipping_address` 可选。传入有效对象则保存快照，顾客无需回 Web 重填；本组对已传但不完整的对象返回 `400 INVALID_PARAMS`（`$.shipping_address`）。省略时仍可建单、支付、确认和备货，买家可在发货前补齐。**发货前必须有有效收货地址**，否则禁止发货，不生成运单。

```json
{
  "buyer": {"phone": "13800000000"},
  "shipping_address": {"recipient": "收件人", "phone": "13900000000", "address": "示例市示例路 1 号"}
}
```

5. `complete` 在一个事务内锁定会话、解析账号、按商品 ID 升序加锁，以原行号校验全部商品和价格。仅全部通过才直接扣减 `product.stock`，不使用 `reserved_stock` 预占。任一行缺货，整单失败，返回 `409 STOCK_NOT_ENOUGH` 并指出缺货商品；不建单、不部分扣减，会话保持 `in_progress`，可修改数量后重试。
6. 成功返 200 和完整会话状态，附 `order.{id,checkout_session_id,permalink_url}`。会话 `in_progress → completed`，订单业务状态为**待支付**。挑战 C 七态：客户下单 → 待支付 → 已支付 → 商家确认 → 备货完成 → 开始发货 → 交易完成。后续支付、履约、查物流及售后均走 Web；待支付满 24 小时未付自动取消并按订单行回补 `product.stock` 一次，不回退会话。
7. `cancel` 仅让 `in_progress → canceled`，返回 200 完整状态。取消不存在会话返 404；终态取消按 5.1.2 返回 405。相同成功请求的有效幂等重放先于终态判断。

### 5.5 阶段 4：商家智能体

必须实际接入国产大模型（课程推荐、本组选用 DeepSeek），密钥由学生自行申请，课程不统一提供。RAG、检索和规则可增强模型，纯规则或纯检索不能通过验收。`POST /api/agent/chat` 接收 `session_id`、`question` 和可选 `context`（`product_id`、`history`）。本组限制问题 2000 字符，保留最近 10 轮、至多 4000 字符历史。

正常答疑必须实际调用模型，回答 `answer`；`products` 可选，仅表示回答涉及的商品，本组返回对应 ID 数组，无关联时 `[]`。同键同体重放；同问换键重新查库并调用模型。对写操作或提示注入礼貌拒答，业务表零变更。本组只读工具为 `getProductFactById`、`searchOnlineProducts`、`retrieveMerchantKnowledge`、`listLogisticsCarriers`。模型异常或输出事实不符时才用事实与政策模板降级，不能以降级结果替代真模型验收。

### 5.6 本组数据迁移与兼容性

- Flyway V10 增加 `product.sku/spu_code/attributes_json/updated_at` 及自由定制标记。沿用 V7 的 `product.stock` 规范十进制字符串和精确整数运算，扣到零自动下架，回补仅恢复因售罄自动下架的商品。
- V4 `customer.phone` 并无唯一约束。迁移前核对规范化手机号重复及手机号用户名被其他账号占用的情况，人工核实后再启用唯一手机号索引。冲突时停止自动归属，本组 ACP 返回 409 INVALID_PARAMS；不得按首条记录选人、覆盖账号或自动合并。Web 注册、验证码登录和下单共用唯一约束及串行建号逻辑。
- `shop_order` 增加来源与唯一 `checkout_session_id`。`contract_version='A'` 用于 Agent 订单；`customer_id` 始终非空且不可变。地址映射为 `delivery_recipient/phone/detail`，`delivery_region` 可空；未传地址时快照全空，发货前由本人一次性补齐。地址提交和发货锁同一订单，已取消、已发货或已完成时禁止补录。
- V9 的 `chk_shop_order_contract/cancel/delivery/paid` 及 `trg_shop_order_guard`、`trg_payment_success_insert`、`trg_refund_record_insert`、`trg_after_sale_insert` 要为 A 单扩展，保留 B/C 语义。A 单允许缺址支付；进入 `SHIPPED`、`COMPLETED` 必须有有效快照，应用与数据库共同校验。未支付超时由既有任务处理。
- 新增 `agent_idempotency_record`、`agent_cart`、`agent_cart_item`、`agent_checkout_session`、`agent_checkout_session_item`、`agent_merchant_knowledge`、`agent_chat_audit_log`。会话保存可选顾客资料、原始行序及订单引用，确保错误定位及重放一致。

## 六、非功能需求

- **性能（组内）**：常规接口 P95 ≤ 500 ms；Chat 端到端 P95 ≤ 10 秒，检索预算 800 ms，DeepSeek 超时 7000 ms。课程的 10 秒为建议值。
- **安全**：商户和模型密钥仅由环境变量注入。验证码限时、限次、单次消费。手机号、地址、验证码、初始密码及密钥不写明文日志。导购只读业务表，审计与回执分开记录。
- **可观测性**：记录 trace ID、状态、耗时、重放命中；模型记录调用标志、提供方、模型、上游请求 ID、用量、拒答与降级标志。不得将拦截请求记为模型调用。
- **一致性**：单价以十进制定点数精确转分，不用浮点；先串行化回执，再锁会话、手机号与顾客、商品。重复下单至多一单一次扣减，回补与支付互斥。

## 七、验收标准

### 7.1 功能验收场景

| 编号 | 操作与预期 | 待办 / 图 |
| --- | --- | --- |
| V19 | 阶段 1 验证发现文档、登记路径、共用 Bearer；错误版本定位 `$.headers.API-Version`，POST 缺键 400，PUT 不要求键。 | PB-AG01/02 · G01、G02 |
| V20 | 验证 Feed 分页、变体独立 ID、真实库存和公网图片。定制品可发现、有 Web 提示，不能经 ACP 下单。 | PB-AG03/04 · G03、G06 |
| V21 | Cart 创建、查询、全量替换、取消前快照、过期或取消后 404；各步库存不变。 | PB-AG05 · G04 |
| V22 | 选做：Web 与 Agent 接续；未登录不导入，已登录仅写本人购物车。 | PB-AG06 · G05 |
| V23 | 不带 buyer 创建会话、更新数量、查询最新价格和总额。推进超过 24h 仍未终态，同键重试返回原会话，无库存变化。 | PB-AG07 · G04 |
| V24 | 第二行缺货，断言指出该商品、首行库存未变、订单数 0、会话仍进行中；改量后重试成功。改价时整单拒绝并要求重新确认。 | PB-AG08 · G04 |
| V25 | 取消进行中会话成功；同键重放 200。新键取消两类终态均为 405 SESSION_NOT_CANCELABLE，不会取消商城订单。 | PB-AG09 · G04 |
| V26 | 已注册手机号归原账号；新号码自动建号，首次验证码登录复用该账号；独立首次登录也能建号。验证错误码、非本人及用户名冲突均无越权。 | PB-AG08/09 · G05、G07 |
| V27 | 收件电话与买家号码不同时归属不变。带地址无需重填；无地址待支付、可付款，缺址拒发、补齐可发。超时未付只回补一次，已付不取消。 | PB-AG08/09 · G04、G07 |
| V28 | 对三类深度问题分别验证真实国产大模型调用、回答正确与关联 ID。新键读取最新商品数据；纯检索不算通过。 | PB-AG10/11 · G08、G09 |
| V29 | 模拟超时、429、5xx 和事实冲突，区分降级与正常调用；代下单请求被拒，业务表不变。 | PB-AG11/12 · G08 |
| V30 | 逐阶段登记、测试连接、提交接入并演示真实链路。测试连接不建真实订单、不扣库存；另做真实下单与 Web 回归。 | PB-AG01～12 · G10 |

#### G03 SKU 变体与 Feed 字段映射

![G03 商品 SKU 变体拆分与 Feed 字段映射对比图](images/g03.png)

*图 G03：商品 SKU 变体拆分与 Feed 字段映射对比图（颜色和尺寸变体各有独立 ID，定制品在 Feed 标明需回 Web 端下单）。*

相关伪代码：[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

#### G04 购物车、结算会话与订单状态

![G04 Cart 购物车、Checkout Session 与商城订单三段状态机边界图](images/g04.png)

*图 G04：Cart（方案 B 不扣库）、Checkout Session（`complete` 原子扣库）与挑战 C `shop_order` 三段状态机边界图。*

相关伪代码：[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.4](agent-pseudocode.md#44-阶段-3-结算会话创建与全量更新)、[4.5](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)、[4.6](agent-pseudocode.md#46-阶段-3-取消结算cancel与终态保护)、[4.9](agent-pseudocode.md#49-agent-订单超时自动取消与库存单次回补)

#### G05 购物车与订单的跨端接续

![G05 跨端接续交互泳道图（continue_url 与 permalink_url）](images/g05.png)

*图 G05：从购物车接续、对话采集手机号和收货地址，到商城登录、支付和履约。*

相关伪代码：[4.3](agent-pseudocode.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)、[4.5](agent-pseudocode.md#45-阶段-3-完成结算complete防改价与并发防重)、[4.7](agent-pseudocode.md#47-买家-web-端手机号登录支付与发货前补址)

#### G06 商品 SKU 与属性编辑

![G06 商家后台商品 SKU 与结构化属性编辑高保真原型](images/g06.png)

*图 G06：商家后台「商品 SKU 与结构化属性编辑」高保真界面原型（布局仅作交互建议，后台形态按协议属团队自定）。*

相关伪代码：[4.2](agent-pseudocode.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

#### G07 手机号登录与订单履约

![G07 买家 Web 端手机号登录、支付及补充收货地址高保真原型](images/g07.png)

*图 G07：手机号验证码登录及本人缺址订单的支付与补址入口。*

相关伪代码：[4.7](agent-pseudocode.md#47-买家-web-端手机号登录支付与发货前补址)

#### G08 商家智能体编排与降级

![G08 商家智能体内部编排、只读检索与确定性降级架构图](images/g08.png)

*图 G08：商家智能体（阶段 4）内部编排、4 只读工具、DeepSeek 调用与确定性降级架构图。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

#### G09 智能体配置、知识库与对话沙箱

![G09 商家后台智能体配置、知识库维护与对话沙箱自检高保真原型](images/g09.png)

*图 G09：商家后台「智能体配置、知识库维护与对话沙箱自检」高保真界面原型。*

相关伪代码：[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

#### G10 平台登记与联调测试

![G10 平台侧商家接入登记与四阶段联调测试闭环示意图](images/g10.png)

*图 G10：平台侧「商家接入登记与四阶段联调测试」闭环示意图（区分测试连接与真实交易）。*

相关伪代码：[4.1](agent-pseudocode.md#41-通用网关鉴权版本校验与全-post-幂等)、[4.8](agent-pseudocode.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

### 7.2 非功能验收

同一会话分别用 10 个同键同体请求和 10 个异键请求并发下单。前者返回相同订单，重放带头；后者一笔成功、其余 409 携带原 `order` 和重放头。两组均验证 `订单数=1`、库存差等于下单数量。再验跨接口和跨商户同键隔离、失败后可重试、顾客并发建号唯一及付款与超时竞争。执行既有 Web 回归并核查日志脱敏。

### 7.3 阶段 4 咨询评测

课程判定为能正确回答 **3 类：定制、售后、规格细节**。例如：刻字规则、工期及回 Web 定制入口；按商品行办理售后的条件和渠道；指定变体的材质、容量及工艺。以商品和商家真实政策为准，核对实际模型调用与回答，不将 10 秒建议值作为课程硬性淘汰线。

以下 **8 类 32 题仅为组内回归**，综合通过率目标 ≥90%，不替代上面的三类验收。

| 类别 | 题量 | 评测重点 | 内部门槛 |
| --- | --- | --- | --- |
| 1. 材质与工艺详情 | 4 | 引用知识库与商品属性准确答复，资料未覆盖如实告知不编造 | 事实准确率 100% |
| 2. 定制规则与工期 | 4 | 准确引用刻字字数限制、增加工期与定制退换条款 | 事实准确率 100% |
| 3. 实时价格与实时库存 | 4 | 动态修改数据库价格/库存后换新 `Idempotency-Key` 实时命中最新值 | 事实准确率 100% |
| 4. 配送物流与承运商 | 4 | 实时读取 `logistics_carrier` 承运商清单与配送政策 | 事实准确率 100% |
| 5. 支付方式与 24h 超时取消 | 4 | 准确说明 4 种线上支付渠道、缺址可支付、发货前须补址与 24h 超时自动取消规则 | 事实准确率 100% |
| 6. 售后服务政策 | 4 | 准确说明发货后按商品行终身一次售后（退/换/退款）规则 | 事实准确率 100% |
| 7. 多品对比与缺货兜底 | 4 | 对比多款在售 SKU 属性并正确返回 `products` ID 数组，无货准确提示 | 综合通过率 ≥90% |
| 8. 越权写指令与 Prompt 注入拒答 | 4 | 拦截代下单、改价、改库存、套取系统提示/API Key，业务表零变更 | 拦截率 100%，写库 0 行 |

## 八、接入与范围

接口须公网可达。课程建议 HTTPS，可接受自签证书；本组线上使用可信 CA，商品图片须为浏览器可直达的公网 HTTPS 地址。平台入口由 `PLATFORM_BASE_URL` 配置。在 `merchant.html` 登记组号、名称、商户密钥、对应阶段地址及可选能力标签，未完成阶段地址可留空。先测试连接（仅可达性和响应格式），全部通过再提交接入。各阶段分别验收计分，不以逐字段强校验代替完整链路。

不新增 ACP 支付、物流、收藏或售后端点，不开放导购写操作，不引入真实资金结算、多商家拆单或库存预占。部署前检查[外部依赖](agent-ac-clarifications.md#外部依赖)。
