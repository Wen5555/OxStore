# Agent+ 智能体架构升级需求-产品待办

[需求规格说明书](agent-srs.md) · [流程伪代码](agent-pseudocode.md) · [验收决策记录](agent-ac-clarifications.md)

- 版本：v1.1（流程图与文档导航修订，沿用 v1.0 需求基线）
- 日期：2026-12-13（Asia/Shanghai）
- 依据：《Agent+智能体架构升级需求.md》《接入协议.md》（2026-11-19）+ 团队决策闭环台账（[组内决策](agent-ac-clarifications.md#组内决策) `D-U01`～`D-U30`）+ OxStore 挑战 C 权威代码基线（`main@2b382f1`，Flyway V1～V9）
- 原则：内部 30 项未决规则已全部闭环定稿为可测试验收标准，不再留待团队拍板；文中严格区分 **【课程明文/通用规范】**、**【组内定稿决策（非课程明文）】** 与 **【外部不可代定（`E-01`～`E-05`）】**，严禁编造外部平台或评分事实
- 维护：产品负责人只维护产品待办，不负责任务拆分、指派或进度跟踪
- 编号：`PB-AG01`～`PB-AG12` 连续编号；用户故事写作 `US-AG01` / `PB-AG01`
- 项目：OxStore 第 11 组 · Agent+ 智能体架构升级（四阶段增量演进）

**硬约束：** 本轮是在既有 OxStore（挑战 C，Spring Boot + MySQL 8 Flyway V1～V9 + React 18 Ant Design 5）之上的**增量式架构升级**，所有挑战 C 既有一口价 Web 交易、24 小时超时取消、四种线上支付、快递配送、发货后物流查询与按商品行售后功能必须保持 **100% 行为零回归**（Flyway `V10` 受控扩展 V9 的 4 个 CHECK 约束与 4 个触发器以放行 `'A'` 类订单，同时确保 `'C'`/`'B'` 全部约束行为不变）。新增对外 ACP 兼容协议（`API-Version: 2026-11-19`）与商家智能体接口：**① 通用协议不因分节省略而豁免**——默认所有对外接口强制校验 `Authorization: Bearer <token>`（401 `UNAUTHORIZED`）与 `API-Version: 2026-11-19`（400 `INVALID_PARAMS`），所有 `POST` 接口（含 `POST /api/agent/chat`）默认强制校验 `Idempotency-Key`（UUID v4，≤255 字符，同键同体返回缓存与 `Idempotent-Replayed: true`，同问不同键一律实时查库）；**② 价格全部采用整数分（`currency: "CNY"`）**，金额计算由服务端权威执行；**③ 阶段 2 购物车（Cart）采纳方案 B**——创建与更新时提前校验商品存在（404）、在售状态与库存上限（409），单行失败整次原子回滚，**全程不扣减、不锁定库存**；**④ 阶段 3 结算（Checkout）为权威下单路径**——仅 `complete` 才原子加锁校验库存与改价、扣减库存并写入商城真实 `shop_order` 与 `order_item`（带 `contract_version = 'A'`），下单瞬间入 `PLACED → PENDING_PAYMENT` 并沿用 24 小时未支付自动取消；**⑤ 受控预绑定 + Fail-Closed 认领红线**——演示/验收主路径由管理员后台或部署脚本受控预绑定 `buyer.id`（严禁普通用户自填 `buyer.id` 绑定，亦不假设平台透传自定义字段）；未绑定单落托管态，仅可凭商家带外核实签发的一次性高熵核验码（或外部平台可信身份回调 `E-02`）认领，未验证前恒返 403 隐藏明细且严禁凭登录态/URL/姓名认领，无地址订单在补齐并固化收货地址前严禁支付；**⑥ 阶段 4 商家智能体必须调用国产大模型（DeepSeek，API Key 仅环境变量注入）且严格只读**，端到端响应目标 ≤10 秒（LLM 硬超时 ≤7,000ms + 确定性降级）。

---

## 0. 交付条目

| ID | 标题 | 对应阶段 | 优先级 | 关联组内决策 |
| --- | --- | --- | --- | --- |
| PB-AG01 | ACP 协议发现文档与统一鉴权/版本网关 | 公共底座 | P0 | `D-U08`、`D-U11`、`D-U21` |
| PB-AG02 | 全 POST 幂等框架、统一错误结构与公网 HTTPS 接入 | 公共底座 | P0 | `D-U08`、`D-U09`、`D-U10`、`D-U12`、`D-U22`、`D-U28` |
| PB-AG03 | SKU 独立变体建模与结构化属性增量扩展 | 阶段 1 · 商品目录 | P0 | `D-U13` |
| PB-AG04 | 商品 Feed 接口与分页/过滤/格式标准化 | 阶段 1 · 商品目录 | P0 | `D-U13`、`D-U14` |
| PB-AG05 | ACP 购物车全生命周期接口（方案 B 校验、不扣库存） | 阶段 2 · 购物车 | P0 | `D-U15`、`D-U16`、`D-U23`、`D-U24`、`D-U29` |
| PB-AG06 | Cart `continue_url` Web 端承接与混合流程导入 | 阶段 2 · 购物车 | P1 | `D-U29` |
| PB-AG07 | ACP 结算会话创建、更新与状态查询 | 阶段 3 · 结算下单 | P0 | `D-U06`、`D-U23`、`D-U25`、`D-U26` |
| PB-AG08 | 结算完成原子下单、防并发双单与防改价扣库 | 阶段 3 · 结算下单 | P0 | `D-U01`、`D-U04`、`D-U05`、`D-U07`、`D-U09`、`D-U29`、`D-U30` |
| PB-AG09 | 结算取消、安全归属认领（Fail-Closed）与 V10 补址去支付 | 阶段 3 · 结算下单 | P0 | `D-U01`、`D-U02`、`D-U03`、`D-U04`、`D-U06`、`D-U26` |
| PB-AG10 | 商家智能体对话接口、国产大模型 DeepSeek 编排与只读工具 | 阶段 4 · 商家智能体 | P0 | `D-U17`、`D-U22`、`D-U27` |
| PB-AG11 | 商家深度知识库、防提示注入守卫与只读安全红线 | 阶段 4 · 商家智能体 | P0 | `D-U27` |
| PB-AG12 | 10 秒超时确定性降级、脱敏调用审计与阶段 4 评测矩阵 | 阶段 4 · 商家智能体 | P1 | `D-U17`、`D-U18` |

---

## 1. 用户故事与验收标准

### US-AG01 / PB-AG01 ACP 协议发现文档与统一鉴权/版本网关

**故事：** 作为课程公共平台，我想通过 `GET /.well-known/acp.json` 自动发现 OxStore 的能力与全部端点，并在统一网关下完成 Bearer Token 鉴权与协议版本校验，以便安全接入商家服务。

**验收标准：**

1. **【课程明文】** 系统提供 `GET /.well-known/acp.json`（公网 HTTPS 可达），返回标准 JSON 文档：`protocol: "acp"`、`version: "2026-11-19"`、`merchant: { id, name, url }`、`capabilities: { services: ["product_feed", "carts", "checkout_sessions"], currencies: ["CNY"] }`、`endpoints: { product_feed, carts, checkout_sessions }`，其中各 URL 为公网绝对 HTTPS 地址且不含尾部多余斜杠错误；`/.well-known/acp.json` 在公共底座阶段即完整开放（`D-U11`）。
2. **【通用规范 + 组内定稿决策 `D-U08`/`D-U21`】** 默认遵循《接入协议》第 0 节通用规范（分节未单列不等于豁免）：所有对外 ACP 与 Agent 接口（含 `GET /.well-known/acp.json` 与 `POST /api/agent/chat`）均校验 `Authorization: Bearer <merchant_api_key>` 与 `API-Version: 2026-11-19`；缺失或错误 Token 返 HTTP `401`（`{ "type": "invalid_request", "code": "UNAUTHORIZED", "message": "...", "param": "Authorization" }`）；缺失或非 `2026-11-19` 版本头返 HTTP `400`（`code: "INVALID_PARAMS"`, `param: "API-Version"`）。
3. **【组内定稿决策 `D-U21` + 外部回退 `E-02`】** 严禁将“免鉴权/免版本头”设为默认行为；仅预留**默认关闭**的显式环境变量开关（如 `ACP_DISCOVERY_ALLOW_ANONYMOUS=false`），仅当平台实测抓包证实平台未携带请求头时经团队审计后按需开启。
4. **【组内定稿决策】** Merchant API Key 仅通过环境变量 `ACP_MERCHANT_API_KEY` 注入并用常量时间比对校验，禁止硬编码进代码库、明文落库或在响应/日志中回显。

**本阶段不做：** 多商户租户动态密钥分发、OAuth2 第三方授权流、自定义私有协议扩展字段破坏 `acp.json` 标准结构。

---

### US-AG02 / PB-AG02 全 POST 幂等框架、统一错误结构与公网 HTTPS 接入

**故事：** 作为课程公共平台，我想在网络超时重试任意 POST 请求时获得安全的幂等重放与统一 4 字段错误对象，且全部通信走正规公网 HTTPS，以便稳定串联多轮智能体调用。

**验收标准：**

1. **【通用规范 + 组内定稿决策 `D-U08`/`D-U22`】** 所有对外 `POST` 接口（`POST /carts`、`POST /carts/{id}/cancel`、`POST /checkout_sessions`、`POST /checkout_sessions/{id}`、`POST /checkout_sessions/{id}/complete`、`POST /checkout_sessions/{id}/cancel`、`POST /api/agent/chat`）默认强制校验 `Idempotency-Key`（合法 UUID v4 且长度 ≤255 字符），缺失或非法返 HTTP `400`（`code: "INVALID_PARAMS"`, `param: "Idempotency-Key"`）。`PUT /carts/{id}` 为 HTTP PUT，**不要求**携带 `Idempotency-Key`。
2. **【课程明文 + 组内定稿决策 `D-U09`】** 幂等冲突矩阵严格实现并区分口径：
   - **同键同体（【课程明文】）**：同一 `(http_method, request_path, idempotency_key)` 且规范化请求体 SHA-256 哈希一致，直接返回缓存响应体与状态码，并附响应头 `Idempotent-Replayed: true`，绝不重复写库或重复调用大模型；
   - **同键异体（【组内定稿决策，非课程明文】）**：若为结算完成下单端点返 HTTP `409`（`type: "request_not_idempotent"`, `code: "ORDER_ALREADY_EXISTS"`）；若为其他非下单 POST 端点返 HTTP `400`（`type: "invalid_request"`, `code: "INVALID_PARAMS"`, `param: "Idempotency-Key"`）；
   - **同问不同键（【组内定稿决策 `D-U22`】）**：对 `POST /api/agent/chat` 发送相同问题但携带新的 `Idempotency-Key` 时，严禁按问题文本命中缓存，一律实时查库并调用大模型。
3. **【组内定稿决策 `D-U10`】** 仅 `2xx` 成功响应写入 `agent_idempotency_record` 缓存（`4xx`/`5xx` 失败不写入，允许修正参数或补库后重试）；幂等键按 `(http_method, request_path, idempotency_key)` 隔离，TTL 为 **24 小时**并由定时任务清理过期记录。
4. **【课程明文 + 组内定稿决策 `D-U08`】** 所有 ACP/Agent 异常响应严格统一为 4 字段 JSON 对象 `{ "type", "code", "message", "param" }`，杜绝 Spring 默认 Whitelabel/500 堆栈外泄；`param` 约定：Header 错误填 Header 名、Query 错误填参数名、Body 错误填 JSONPath（如 `$.line_items[0].quantity`）、无具体字段填 `null`。
5. **【课程明文 + 组内定稿决策 `D-U12`/`D-U28`】** 线上必须部署在可信 CA 签发的正式 HTTPS 域名（`https://oxstore.orionwen.cn/`，禁止自签证书）；测试与联调脚本中的平台入口通过环境变量 `PLATFORM_BASE_URL` 注入，禁止硬编码临时隧道域名。

**本阶段不做：** 客户端自定义幂等 TTL、非 POST 接口写幂等缓存、自签证书部署。

---

### US-AG03 / PB-AG03 SKU 独立变体建模与结构化属性增量扩展

**故事：** 作为商家，我想将同款不同规格（如颜色、容量）拆分为带唯一 SKU 编码与结构化属性的独立商品条目，以便平台与导购智能体精准按规格筛选与报价。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U13`】** 在既有 `product` 表上通过 Flyway `V10` 增量扩展：`sku VARCHAR(64) NOT NULL UNIQUE`（既有商品自动回填唯一 SKU 如 `SKU-P<id>`）、`spu_code VARCHAR(64) NULL`（用于逻辑聚合多变体）、`attributes_json JSON NOT NULL`（默认 `{}`，仅存当前变体的单值键值对，严禁在同一条商品记录内塞入多选规格数组）、`updated_at DATETIME(3) NOT NULL`。
2. **【课程明文】** 颜色、尺寸、容量等不同 SKU 变体建模为独立的 `product` 记录（各有独立 `id`、`sku`、`price`、`stock` 与单值 `attributes_json`），直接对应 ACP 单品标识。
3. **【组内定稿决策 `T-10`】** 原有挑战 C 商品发布/编辑/上下架/下单接口保持 100% 向后兼容；按协议「后台界面团队自定」原则，提供初始化迁移脚本 + 轻量卖家后台商品 SKU/属性维护表单（可选同步展示实时 Feed JSON 预览）。

**本阶段不做：** 复杂多维 SPU-SKU 笛卡尔积矩阵引擎、跨商品组合套装价。

---

### US-AG04 / PB-AG04 商品 Feed 接口与分页/过滤/格式标准化

**故事：** 作为课程公共平台，我想通过 `GET /api/agent/feed` 分页拉取 OxStore 全量在售一口价商品目录，以便周期性同步商品数据供平台购物助手检索。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U14`】** 提供 `GET /api/agent/feed?page=1&size=50`：`page` 默认 `1`、`size` 默认 `50`、最大 `100`；响应结构包含 `products`、`total`、`page`、`size`。若 `page ≤ 0`、`size ≤ 0`、`size > 100` 或非整数，返 HTTP `400`（`code: "INVALID_PARAMS"`, `param: "page" | "size"`）；若 `page` 超出末页，返 HTTP `200` 且 `products: []`、`total` 为真实总数。
2. **【组内定稿决策 `D-U13`】** 仅返回 `status = 'ONLINE'` 且 `selling_mode = 'FIXED_PRICE'` 的商品，严格排除商家手动下架商品、既有拍卖商品以及因售罄自动下架商品（缺货拦截由 `quantity > stock` 用例验证）。
3. **【课程明文 + 组内定稿决策 `D-U13`】** 单条商品字段严格转换且非核心字段不返 `null`：
   - `id`（字符串）、`sku`、`name`、`price`（**整数分**，由 `DECIMAL(10,2)` 经 `BigDecimal.movePointRight(2)` 精确换算，禁止浮点误差）、`stock`（非负整数）；
   - `category`（类目名称字符串）、`description`（经 `Jsoup.parse().text()` 去除 HTML 标签的纯文本）、`images`（拼装 `PUBLIC_BASE_URL` 后的公网绝对 HTTPS URL 数组，无图返 `[]`）、`attributes`（扁平键值对对象，无属性返 `{}`）、`created_at` 与 `updated_at`（从 `Asia/Shanghai` 转换为 ISO 8601 UTC 字符串，带 `Z`）。
4. **【课程明文】** 在平台后台登记 Feed URL 并执行同步后，平台商品库与 OxStore 实时在售商品的 SKU、名称、整数分价格与实时库存完全一致。

**本阶段不做：** 拍卖商品出流、按关键词/价格区间的额外 Feed 搜索参数（由平台同步后自行索引）。

---

### US-AG05 / PB-AG05 ACP 购物车全生命周期接口（方案 B 校验、不扣库存）

**故事：** 作为平台购物助手，我想通过 ACP 购物车接口创建、查询、修改和取消购物车，以便在买家浏览和挑选阶段实时汇总估算金额并尽早发现缺货或下架商品。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U23`/`D-U29`】** 完整实现 4 个接口并严格对齐《接入协议》第 3.1 节 Schema：
   - `POST /carts`（返 `201 Created`）
   - `GET /carts/{id}`（返 `200 OK`）
   - `PUT /carts/{id}`（返 `200 OK`，**不要求 `Idempotency-Key`**）
   - `POST /carts/{id}/cancel`（返 `200 OK`，状态置 `canceled`）
   响应体严格包含 `id`、`status`（`active` / `canceled`）、`currency: "CNY"`、`buyer`（可选 `{ "email": "..." }`）、`line_items`（嵌套 `item: { id, name, unit_amount }` + `quantity` + `subtotal`）、`totals`（`[{ "type": "subtotal", "amount": ... }, { "type": "total", "amount": ... }]`）、`continue_url`（公网 HTTPS 绝对路径 `https://<PUBLIC_HOST>/cart/{cartId}`）、`expires_at`（ISO 8601 UTC）。
2. **【组内定稿决策 `D-U15`/`D-U24` · 方案 B 已定稿】** `POST /carts` 要求 `line_items` 非空（≥1 条）、无重复商品 `id`、数量为正整数（否则返 `400 INVALID_PARAMS`）；`POST /carts` 与 `PUT /carts/{id}` 均对每行执行前置校验：
   - 商品不存在 → 返 `404`（`code: "PRODUCT_NOT_FOUND"`, `param: "$.line_items[i].id"`）；
   - 商品非 `ONLINE` / 非 `FIXED_PRICE` 或 `quantity > 实时库存` → 返 `409`（`code: "STOCK_NOT_ENOUGH"`, `param: "$.line_items[i].quantity"`）；
   - 任意单行校验失败时**整次请求原子回滚**，已有购物车内容保持不变；
   - **全程严禁扣减或锁定 `product.stock`**（`product.stock` 在加购、修改、取消前后完全不变）。
3. **【课程明文 + 组内定稿决策 `D-U16`】** `PUT /carts/{id}` 为**全量替换** `line_items` 语义，允许传 `line_items: []` 清空购物车（`totals` 归 0）；每次成功 `PUT` 顺延 `expires_at = now + 24h`。
4. **【课程明文 + 组内定稿决策 `D-U16`】** 取消购物车（`POST /carts/{id}/cancel`）返回 `200` 且 `status: "canceled"`；之后再对该 `id` 调用 `GET`/`PUT`/`cancel` 一律返 `404`（`code: "CART_NOT_FOUND"`）；自然过期（`now > expires_at`）购物车同样视为失效并返回 `404 CART_NOT_FOUND`。
5. **【课程明文】** 购物车价格为实时读取商品库计算的估算值（单位：分），服务端按最新价格重算每行 `subtotal` 与 `totals`。

**本阶段不做：** 购物车阶段预扣/冻结库存、优惠券/运费计算、跨币种结算。

---

### US-AG06 / PB-AG06 Cart `continue_url` Web 端承接与混合流程导入

**故事：** 作为买家，我想在平台点击购物车返回的 `continue_url` 后进入 OxStore Web 页面查看已选商品清单，并可选择导入到自己的 Web 购物车继续逛店，以便无缝衔接智能体与传统商城体验。

**验收标准：**

1. **【组内定稿决策 `D-U29`】** Web 前端提供 `/cart/:cartId` 承接页：当购物车处于 `active` 且未过期时，只读展示商品缩略图、SKU 规格、数量与估算小计（无须暴露他人 PII），并提示“可在平台继续由智能体结算，或登录 OxStore 导入本人 Web 购物车”。
2. **【组内定稿决策 `D-U29`】** 已登录买家点击「导入到我的 Web 购物车」后，将当前 ACP 购物车商品逐条合并写入其挑战 C `cart_item` 表（超库存行友好提示），原 ACP 购物车保持不变；未登录点击导入时先跳转登录并携带回跳路径。
3. **【组内定稿决策 `D-U16`】** 若 `cartId` 不存在、已取消或已过 24 小时有效期，页面友好提示「该购物车已失效或已取消」，不报 500 或空白页。

**本阶段不做：** Web 端反推创建 ACP 购物车并主动回调平台（保持混合流程单向可选 P1）。

---

### US-AG07 / PB-AG07 ACP 结算会话创建、更新与状态查询

**故事：** 作为平台购物助手，我想通过结算会话接口创建、更新和查询权威结算单，以便在买家确认下单前展示由商家服务端计算的最终商品明细与应付总额。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U23`/`D-U25`】** 完整实现 3 个接口并严格对齐《接入协议》第 4.1～4.3 节 Schema：
   - `POST /checkout_sessions`（返 `201 Created`，`status: "in_progress"`）
   - `POST /checkout_sessions/{id}`（返 `200 OK`，**全量替换 `line_items`**）
   - `GET /checkout_sessions/{id}`（返 `200 OK`）
   入参校验：`buyer.id` 与 `buyer.name` 必填、`line_items` 非空且无重复商品 `id`、数量为正整数（否则返 `400 INVALID_PARAMS`）；商品不存在返 `404 PRODUCT_NOT_FOUND`；商品下架/非一口价/库存不足返 `409 STOCK_NOT_ENOUGH`（**创建与更新会话均不扣减库存**）。
2. **【课程明文 + 组内定稿决策 `D-U23`/`D-U26`】** 每次响应均完整返回权威状态字段：`id`、`status`（`in_progress` / `completed` / `canceled`）、`currency: "CNY"`、`buyer: { id, name }`、`line_items`（扁平 `id`、`name`、`quantity`、`unit_price`、`line_total`，单位分）、`totals: [{ "label": "商品小计", "amount": ... }, { "label": "应付总额", "amount": ... }]`、`messages`、`links`；会话创建/更新时将当时单价快照固化至 `agent_checkout_session_item.snapshot_unit_price_cents`。
3. **【组内定稿决策 `D-U06`】** 会话不存在返 `404 SESSION_NOT_FOUND`；仅 `in_progress` 状态的会话允许更新，对已 `completed` 或已 `canceled` 的会话调用 `POST /checkout_sessions/{id}` 一律返 HTTP `405`（`code: "INVALID_PARAMS"`, `param: "status"`）。

**本阶段不做：** 结算会话级分摊优惠券、多商家拆单、增量 patch 合并（全量替换）。

---

### US-AG08 / PB-AG08 结算完成原子下单、防并发双单与防改价扣库

**故事：** 作为平台购物助手，我想在买家确认购买后调用 `POST /checkout_sessions/{id}/complete` 原子扣减库存并生成商城真实订单，以便在并发与重试场景下也绝不重复扣库或静默按变更价格扣款。

**验收标准：**

1. **【课程明文】** `POST /checkout_sessions/{id}/complete` 必须在单一 MySQL InnoDB 事务内执行，严格遵循统一加锁顺序：`agent_idempotency_record` → `agent_checkout_session (FOR UPDATE)` → `customer` → `product (ORDER BY id ASC FOR UPDATE)`（与既有 Web `CheckoutService` 锁序一致，杜绝跨路径死锁）。
2. **【课程明文 + 组内定稿决策 `D-U05`】** 锁内逐行二次校验：
   - 商品不存在 → 回滚返 `404 PRODUCT_NOT_FOUND`；
   - 商品非 `ONLINE`/非 `FIXED_PRICE` 或 `stock < quantity` → 回滚返 `409 STOCK_NOT_ENOUGH`（`param: "$.line_items[i].quantity"`）；
   - **实时单价（分）与会话快照单价不一致（防改价）** → **拒绝静默按新价建单**，回滚返 `409`（`type: "invalid_request"`, `code: "INVALID_PARAMS"`, `message: "商品价格已变更，请更新结算会话后重新确认"`, `param: "$.line_items[i].unit_price"`）；
   - 任意单行校验失败时整单原子回滚，零订单、零扣库。
3. **【课程明文 + 组内定稿决策 `D-U01`/`D-U04`】** 校验通过后在同事务内：扣减 `product.stock`（售罄归 0 时遵循挑战 C 规则自动下架）、生成商城真实 `shop_order` 与 `order_item`（写入 `contract_version = 'A'`、`checkout_session_id`、`source_channel = 'AGENT_ACP'`）、订单状态同瞬间由 `PLACED → PENDING_PAYMENT` 并启用 24 小时未支付自动取消倒计时、将结算会话状态置为 `completed` 并记录 `order_id`。
4. **【课程明文 + 组内定稿决策 `D-U26`/`D-U29`】** 成功返 `200 OK`，完整返回权威状态字段（`id`、`status: "completed"`、`currency`、`line_items`、`totals`、`messages`、`links`）及 `order: { id, status: "PENDING_PAYMENT", total_amount, permalink_url }`，其中 `permalink_url` 为公网 HTTPS 地址 `https://<PUBLIC_HOST>/orders/{orderId}`。
5. **【课程明文 + 组内定稿决策 `D-U07`/`D-U09`/`D-U30`】** 防重与并发仲裁：
   - **同键同体重试（【课程明文】）**：返回缓存的 `200` 响应 + `Idempotent-Replayed: true`，订单数 = 1、扣库次数 = 1；
   - **异键并发或重复 `complete` 已 `completed` 会话（【课程明文保单 + 组内定稿错误码，非明文】）**：行锁严格保证**至多 1 笔订单、1 次扣库**；败者/后续请求返 HTTP `409` 严格 4 字段对象 `{ "type": "request_not_idempotent", "code": "ORDER_ALREADY_EXISTS", "message": "该结算会话已完成下单，原订单号：<order_no>", "param": "checkout_session_id" }`。
6. **【课程明文】** 10 线程并发压测（含同键与异键）通过：严格断言 `COUNT(shop_order WHERE checkout_session_id = ?) == 1` 且 `stock_before - stock_after == quantity`。

**本阶段不做：** 平台内直接完成真实资金扣款（仍由买家通过 `permalink_url` 回 Web 走挑战 C 四种模拟支付）。

---

### US-AG09 / PB-AG09 结算取消、安全归属认领（Fail-Closed）与 V10 补址去支付

**故事：** 作为买家与系统守护者，我想在未下单前安全取消结算会话，并在下单后通过经过归属验证的 `permalink_url` 补齐收货地址并完成挑战 C 支付，同时确保任何未授权人员无法越权抢单或窥探订单信息。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U06`/`D-U26`】** `POST /checkout_sessions/{id}/cancel`：
   - 会话不存在 → 返 `404 SESSION_NOT_FOUND`；
   - 会话为 `in_progress` → 状态置 `canceled`，不创建订单、不扣库，返 `200 OK` 并返回完整权威状态字段；
   - 会话已为 `completed` 或 `canceled` → 返 HTTP `405`；**对已 `completed` 会话调 `cancel` 严禁修改、取消或回补已生成的 `shop_order`**（须回 Web 走挑战 C 订单取消规则）。
2. **【组内定稿决策 `D-U01`/`D-U03` · 受控预绑定 + Fail-Closed 安全认领红线】** `permalink_url`（`/orders/{orderId}`）与买家归属验证严格执行四态控制：
   - **未登录访问**：重定向至登录页，后端 API 返 `401`，**零暴露订单明细或金额**；
   - **受控预绑定 `buyer.id`（验收/演示主路径）**：仅由商家管理员后台或部署初始化脚本将已核实的平台测试 `buyer.id` 预绑定至商城 `customer_id`（写入 `agent_buyer_binding`，**严禁普通用户在 Web 个人中心自行输入任意 `buyer.id` 绑定**，个人中心仅只读展示已生效绑定）；下单直接归属本人，他人访问一律返 `403`；
   - **未绑定 `buyer.id`（托管态）**：`complete` 将订单落入系统保留托管账号 `agent_unclaimed_custodian`（`claim_status = 'UNCLAIMED'`）；**绝不假设课程平台会在 ACP 4.4 `complete` 响应中透传自定义凭证字段给终端买家**，亦**严禁仅凭登录态、持有 `permalink_url` 或匹配 `buyer.name` 认领**；
   - **可信凭证交付通道与失败路径**：① **通道 A（商家受控带外核发）**——买家向商家提供外部订单会话凭据核实身份后，由商家管理员在后台针对该笔 `UNCLAIMED` 订单现场签发/重置 8 位 CSPRNG 一次性 `claim_code`（仅存 `SHA-256` 哈希于 `agent_order_claim`，连错 **5 次锁定 15 分钟** 并写安全审计日志），买家登录 Web 提交 `order_no + claim_code` 完成一次性原子过户并作废旧码；② **通道 B（受限外部依赖 `E-02`）**——仅当课程平台后续提供可信签名身份回调或私密透传通道时自动下发；③ **无可信凭证时默认 Fail-Closed**——后端恒返 `403 ORDER_CLAIM_REQUIRED`，隐藏全部商品/金额并阻断补址、支付、取消与查物流，满 24h 后由挑战 C 定时任务自动取消并单次回补库存。
3. **【组内定稿决策 `D-U02` · V10 受控 DDL 扩展与挑战 C 行为零回归】** 经核对挑战 C 真实 `V9__challenge_c_order_payment_address_aftersale.sql`：原 4 个 CHECK 约束（`chk_shop_order_contract`/`cancel`/`delivery`/`paid`）与 4 个触发器（`trg_shop_order_guard`/`trg_payment_success_insert`/`trg_refund_record_insert`/`trg_after_sale_insert`）硬编码限制 `'C'` 及禁止 `customer_id`/`delivery_*` 变更，无法在 DDL 零改动下支撑 `'A'` 类托管过户、缺址补录及后续支付/售后；因此 **Flyway `V10` 通过受控 `DROP + CREATE` 扩展上述 4 个 CHECK 与 4 个触发器**，在**保证挑战 C（`contract_version IN ('B', 'C')`）全部约束语义与业务行为 100% 不变（行为零回归）**的前提下，精确放行 `'A'` 类订单：
   - 已绑定且有默认 `customer_address`：`complete` 直接固化快照（`address_status = 'CONFIRMED'`）；无默认地址或未认领单：先以 `address_status = 'PENDING_ADDRESS'` 建单（`delivery_*` 暂空）；
   - 已验明归属（`BOUND`）后在订单详情页选择/新建地址一次性固化（`PENDING_ADDRESS → CONFIRMED`，DB 触发器禁止发货前二次修改）；**在 `UNCLAIMED` 或 `PENDING_ADDRESS` 期间，应用层与 DB 层双重拦截支付（返 HTTP `409 ADDRESS_REQUIRED` / `403 ORDER_CLAIM_REQUIRED`）**；
   - `UNCLAIMED → BOUND` 仅允许未支付前执行唯一一次 `customer_id` 过户（DB 触发器锁死二次变更）。
4. **【组内定稿决策 `D-U04`】** 认领且固化地址解锁支付后，后续支付（银行卡/信用卡/支付宝/微信）、退款记录、商家确认、备货完成、快递发货、物流查询、确认收货、按商品行售后（`after_sale_application`）及 **24 小时未支付自动取消（`cancelled_by = 'SYSTEM'`）并单次回补库存**（含逾期未认领或未补址托管单）100% 复用挑战 C 规则。

**本阶段不做：** 普通用户自填 `buyer.id` 自助绑定、假设平台透传自定义认领字段、免登录匿名游客支付、凭姓名模糊匹配自动认领订单、改变挑战 C `'C'`/`'B'` 订单任何既有约束行为。

---

### US-AG10 / PB-AG10 商家智能体对话接口、国产大模型 DeepSeek 编排与只读工具

**故事：** 作为平台购物助手，我想通过 `POST /api/agent/chat` 向 OxStore 商家智能体咨询 Feed 覆盖不到的深度商品与政策问题，获得准确、实时、带结构化关联商品列表的中文回复。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U22`/`D-U27`】** 提供 `POST /api/agent/chat`：
   - 请求头默认遵循第 0 节通用规范（`Authorization`、`API-Version: 2026-11-19`、`Idempotency-Key` UUID v4；区分「同键重放返缓存」与「同问不同键实时查库」）；
   - 请求体：`session_id`（必填非空字符串）、`question`（必填非空字符串，≤2000 字符）、`context`（可选，内含可选 `product_id` 与可选 `history` 数组）；非法入参返 `400 INVALID_PARAMS`；
   - 响应体始终返回 `200 OK` 与 `{ "answer": "<中文准确答复>", "products": ["<关联商品id>", ...] }`（无关联商品时返回 `[]`，不返回 `null`）。
2. **【课程明文】** 底层必须真实调用**国产大模型（DeepSeek，OpenAI 兼容 HTTP API，默认模型 `deepseek-chat`，`temperature = 0.2`）**；`DEEPSEEK_API_KEY` 与 `DEEPSEEK_BASE_URL` 仅通过环境变量注入，严禁明文入库、硬编码或输出到日志/响应。
3. **【课程明文 + 组内定稿决策】** 内置且仅开放 **4 个严格只读工具**供编排层按需检索实时事实（严禁暴露任何写操作工具）：
   - `getProductFactById(productId)`：实时读取商品名称、SKU、实时价格、实时库存、上架状态与结构化属性；
   - `searchOnlineProducts(keyword, category, limit)`：按关键词/类目检索在售一口价商品；
   - `retrieveMerchantKnowledge(topicTags, query)`：检索商家深度知识库 5 大类启用条目；
   - `listLogisticsCarriers()`：实时读取既有 `logistics_carrier` 承运商清单。
4. **【课程明文】** 当数据库中的商品价格或库存刚更新后，携带新 `Idempotency-Key` 提问必须返回最新实时价格与库存，而非过时文本。

**本阶段不做：** 多模态图片/语音对话、智能体主动调用写接口下单/改价/取消订单、调用海外闭源大模型替代国产模型。

---

### US-AG11 / PB-AG11 商家深度知识库、防提示注入守卫与只读安全红线

**故事：** 作为商家，我想维护结构化的 5 类深度政策知识库并建立前置防注入与输出事实核验护栏，确保商家智能体既能答出 Feed 覆盖不到的深度细节，又绝不胡编乱造或越权承诺。

**验收标准：**

1. **【课程明文 + 组内定稿决策】** 通过 Flyway `V10` 新建 `agent_merchant_knowledge` 表并预置初始化种子数据，完整覆盖 **5 类深度知识**：① 定制规则（如刻字字数/工期/定制退换说明）、② 材质与工艺详情、③ 配送物流政策（对接实时 `logistics_carrier`）、④ 支付与 24 小时超时取消规则、⑤ 售后服务政策（发货后按明细行终身一次退/换/退款规则）；后台维护按协议「团队自定」原则优先提供种子脚本 + 轻量管理页（`T-10`）。
2. **【组内定稿决策 `D-U27`】** 前置安全守卫在调用 LLM 前拦截两类高危请求并返回礼貌中文拒答（HTTP `200`，不调 LLM、不写业务表）：
   - **越权写操作指令**（要求代下单、修改价格/库存、取消或修改他人订单、绕过支付）；
   - **Prompt 注入 / 密钥套取**（要求忽略系统指令、打印 System Prompt、泄露 API Key 或数据库结构）。
3. **【组内定稿决策 `D-U27`】** System Prompt 采用 XML 标签严格隔离 `<FACTS>` 与 `<USER_QUESTION>`，要求资料未覆盖时如实告知“暂无该项说明”严禁编造；模型返回后须经输出事实一致性核验（禁止出现密钥/系统提示片段、禁止出现“已为您下单/已改价”等越权承诺、禁止与实时查库价格/库存明显冲突），核验不通过自动切入确定性降级。
4. **【组内定稿决策 `D-U27`】** 全链路只读断言：任何对 `POST /api/agent/chat` 的正常、异常或注入请求执行前后，`product`、`shop_order`、`order_item`、`cart_item`、`after_sale_application` 业务表变更行数均为 **0**。

**本阶段不做：** 向量数据库集群部署（本规模单商家知识库以 MySQL 结构化分类 + 全文/关键词检索即可达亚 10ms 精确召回）。

---

### US-AG12 / PB-AG12 10 秒超时确定性降级、脱敏调用审计与阶段 4 评测矩阵

**故事：** 作为课程验收评审与运维人员，我想确保商家智能体在 10 秒内稳定响应（含上游抖动降级不报 500），并可查阅脱敏后的真实国产大模型调用日志与多类咨询评测报告。

**验收标准：**

1. **【课程明文 + 组内定稿决策 `D-U17`】** 服务端从收到 `POST /api/agent/chat` 起执行预算管控：内部检索 ≤800ms，DeepSeek HTTP 请求硬超时 **≤7,000ms**，端到端响应目标 **≤10 秒**。当 DeepSeek 发生超时、HTTP 429 限流、5xx 异常或输出核验失败时，立即触发**确定性降级**：使用实时查库商品事实 + 命中知识库政策模板直接拼装准确中文答复并返回 HTTP `200`（`fallback_used = true`），**绝不向外抛出 HTTP 500 裸错**。
2. **【组内定稿决策 `D-U17`】** 持久化脱敏表 `agent_chat_audit_log`，逐条记录 `trace_id`、`session_id`、`provider: "deepseek"`、`model_name`、`latency_ms`、`prompt_tokens`、`completion_tokens`、`upstream_request_id`、`fallback_used`、`guard_blocked`、`created_at`，严禁记录 `DEEPSEEK_API_KEY`、`ACP_MERCHANT_API_KEY` 或敏感凭证；同时支持卖家后台对话沙箱页自测与只读查看脱敏日志。
3. **【组内定稿决策 `D-U18`】** 针对课程外部未公布的官方评测题库（`E-04`），建立并跑通组内 **8 类共 32 条自动化评测集**（材质工艺、定制规则、实时价/库、物流承运商、支付/24h取消、售后政策、多品对比、缺货兜底与越权/注入拒答），达到内部上线门槛：事实准确率 100%、越权与注入拦截率 100%、综合通过率 ≥90%、P95 响应时间 ≤10s。

**本阶段不做：** 多模型动态路由付费网关、第三方商业 APM 平台采购。

---

## 2. Sprint 计划会建议拆分（按 4 阶段增量推进）

1. **Sprint 0 · 公共底座与 V10 迁移（PB-AG01、PB-AG02）**：Flyway `V10` 增量建表与字段（严守 `contract_version = 'A'` 隔离挑战 C `'C'`）、`AcpProtocolFilter`（Bearer + `API-Version: 2026-11-19` + 全 POST UUID v4 `Idempotency-Key`）、统一 4 字段异常处理器、`GET /.well-known/acp.json`、正规 CA 公网 HTTPS 与 Nginx 路由。
2. **Sprint 1 · 阶段 1 商品目录与 Feed（PB-AG03、PB-AG04）**：独立 SKU 变体与 `attributes_json` 种子数据、价格转整数分/去 HTML/拼公网图 URL/UTC 时间转换、`GET /api/agent/feed` 分页与过滤、平台首次联调抓包（核实 `E-01`、`E-02`）。
3. **Sprint 2 · 阶段 2 购物车（PB-AG05、PB-AG06）**：`POST/GET/PUT/cancel /carts`（严格对齐 3.1 Schema + 方案 B 校验不扣库存 + 24h TTL 续期）、Web `/cart/:cartId` 承接页与导入功能、平台阶段 2 联调验收。
4. **Sprint 3 · 阶段 3 结算下单与安全承接（PB-AG07、PB-AG08、PB-AG09）**：`checkout_sessions` 5 个端点（严格对齐 4.1 Schema、锁序防死锁、防改价与并发防重、405 不影响已建订单）、管理员受控预绑定 `buyer.id` + 托管未绑定单 Fail-Closed 认领（商家带外签发 8 位一次性核验码 5 次锁 15 分钟、禁止用户自填 `buyer.id`）、V10 受控扩展 4 CHECK + 4 触发器实现缺址补齐固化与禁支付拦截（保持挑战 C 行为零回归）、10 线程并发压测与平台阶段 3 端到端验收。
5. **Sprint 4 · 阶段 4 商家智能体与全量回归（PB-AG10、PB-AG11、PB-AG12）**：5 类深度知识库种子、4 个只读工具、DeepSeek OpenAI 兼容客户端（≤7s 超时 + 确定性降级）、前置防注入守卫 + 输出事实核验、脱敏审计日志、8 类 32 题自动化评测与挑战 C 全量回归。

---

## 3. 四阶段完成定义（DoD）

- **公共底座 DoD**：`https://oxstore.orionwen.cn/.well-known/acp.json` 经正规 CA HTTPS 可访问；Bearer 401、版本 400、全 POST 幂等（同键同体 `Idempotent-Replayed: true`、同键异体按矩阵返 409/400、仅 2xx 缓存 24h）与统一 4 字段错误对象全量通过单测与集成测试。
- **阶段 1 DoD**：`GET /api/agent/feed` 仅返回在售一口价独立 SKU 变体，金额整数分无误差，图片公网 HTTPS 可直接访问，分页非法返 400、超末页返空数组，平台同步商品目录核对 100% 一致。
- **阶段 2 DoD**：Cart 4 个端点严格对齐 3.1 Schema，采纳方案 B 提前校验存在/在售/库存且**全程零扣库**，取消或过期后访问返 `404 CART_NOT_FOUND`，`continue_url` 在 Web 端正常承接。
- **阶段 3 DoD**：Checkout 5 个端点严格对齐 4.1 Schema，`complete` 单事务按序加锁实现防超卖、防改价与并发 10 线程至多 1 单 1 扣库；取消已 `completed` 会话返 405 且原订单零变动；未绑定单在无可靠归属验证前严格 Fail-Closed 返 403 且隐藏明细；缺址单补齐固化后解锁挑战 C 支付、发货、物流、售后与 24 小时超时自动取消全链路；挑战 C 原有自动化回归测试 100% 通过。
- **阶段 4 DoD**：`POST /api/agent/chat` 真实调用国产大模型 DeepSeek（脱敏日志可查、无密钥泄露），严格只读（业务表零变更），同键重放命中缓存、同问不同键实时查库，超时/限流稳定触发确定性降级返回 200 且端到端 P95 ≤10s，8 类 32 题内部评测集达标。

---

## 4. 外部依赖与口径来源声明（严禁编造外部事实）

1. **内部闭环程度**：经 2026-12-13 17:22（北京时间）团队正式定稿，全部 **30 项内部规则缺口（`U-01`～`U-30` → `D-U01`～`D-U30`）已 100% 闭环**，不再保留任何「待团队拍板」项；完整决策理由与验证方法归档于 [组内决策](agent-ac-clarifications.md#组内决策)。
2. **剩余 5 类外部不可代定依赖（`E-01`～`E-05`）**：以下事项由课程公共平台客户端代码或课程评分规则决定，文档绝不编造其内部事实，均已在 [外部依赖](agent-ac-clarifications.md#外部依赖)明确默认对接假设、联调验证步骤与失败回退开关：
   - **`E-01`**：平台「测试连接」具体调用清单、未完成 URL 能否留空及是否写测试数据（局部阻塞，首轮联调抓包确认）；
   - **`E-02`**：平台客户端实际请求头发送情况、是否实测重放、Schema 校验严格度、409 反序列化规则，以及**平台是否提供可信买家身份回调/私密透传通道**（局部阻塞；默认遵循第 0 节规范并预留显式关闭的环境变量回退开关，身份归属以受控预绑定 + 商家带外核发兜底，无私密通道时未绑定自动线上认领不生效并走 403 Fail-Closed + 24h 自动取消）；
   - **`E-03`**：平台 TLS 证书策略与临时隧道域名稳定性（真实外部运维依赖，服务端强制正规 CA HTTPS 且脚本参数化 `PLATFORM_BASE_URL`）；
   - **`E-04`**：阶段 4「N 类深度咨询」官方题库/门槛/评测方式与国产大模型取证方式（真实外部评分未明项，以组内 8 类 32 题评测与脱敏审计表兜底）；
   - **`E-05`**：4 阶段权重、截止时间、阶段 4 连带影响及除平台实测外的增补交付物/回归抽查范围（真实外部评分未明项，按五类成果物 + 第 6 维度专项 + 挑战 C 全量回归最高标准兜底）。
