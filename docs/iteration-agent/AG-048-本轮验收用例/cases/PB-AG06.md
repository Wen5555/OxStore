# PB-AG06 · AG-048 可执行用例（可选的 Web 购物车接续）

> 所属阶段：**阶段 2（P1 选做）** · 关联门禁：**G2 / AG-061** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG06-AC1-POS · continue_url 未登录仅展示清单与估价，不泄露他人顾客信息

- AC：`PB-AG06-AC1` · PB：`PB-AG06` · 阶段：`阶段 2（P1 选做）` · 门禁：`G2 / AG-061` · 类型：`POS` · 状态：**待执行**
- SRS：`3.3 B-017a / 5.3 / G05` · 验收场景：`V22` · 组内决策：`D-U29` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-008、AG-012、AG-019、AG-022、AG-023、AG-024、AG-026、AG-033、AG-034、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/cart/:cartId（continue_url）
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

本组选择返回 `continue_url`，仅展示清单与估价，不展示他人顾客信息。失效时提示过期或已取消。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 创建带 buyer 信息的 ACP Cart 并获取 continue_url
执行 `python3 scripts/run_helper_ag.py create_cart --product P-STD-10 --qty 2 --buyer-json '{"name":"敏感买家","phone":"13804801001","email":"secret@example.com"}'`，提取响应中的 `continue_url`。
- 断言：响应返回合法公网 `continue_url`。

#### 步骤 2 · 未登录访问 continue_url 预览页面与接口
在无登录态浏览器打开 `continue_url` 并检查对应预览 HTTP `GET` 响应（实际预览路由待 `AG-008`/`AG-026` 冻结后对齐）。
- 断言：仅返回商品清单、单价与实时估价，响应体与页面 DOM **绝不包含** `13804801001`、`secret@example.com`、他人订单或地址。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS web_cart_cnt FROM cart_item ci JOIN customer c ON c.id=ci.customer_id WHERE c.username LIKE 'ag048\_%'; -- 未登录导入前期望 0
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC1-POS`
- 证据写入：`runs/PB-AG06-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG06-AC1-NEG · 已取消或已过期的 continue_url 明确提示失效且禁止导入

- AC：`PB-AG06-AC1` · PB：`PB-AG06` · 阶段：`阶段 2（P1 选做）` · 门禁：`G2 / AG-061` · 类型：`NEG` · 状态：**待执行**
- SRS：`3.3 B-017a / 5.3` · 验收场景：`V22` · 组内决策：`D-U16 / D-U29` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-008、AG-012、AG-019、AG-022、AG-023、AG-024、AG-026、AG-033、AG-034、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：MERCHANT_A, P-STD-10
- 页面/入口：/cart/:cartId（continue_url）
- SEQ：—
- 证据分类：真实 HTTP

### 验收标准原文

本组选择返回 `continue_url`，仅展示清单与估价，不展示他人顾客信息。失效时提示过期或已取消。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 取消 ACP Cart 后访问原 continue_url
执行 `python3 scripts/run_helper_ag.py cancel_cart --cart-id <CART_ID>`，随后请求 HTTP `GET` `/carts/<CART_ID>` 并在浏览器打开原 `continue_url`。
- 断言：后端返 `404 CART_NOT_FOUND`，页面清晰提示「已取消或已过期」（无固定原文），不渲染可点击导入按钮。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT COUNT(*) AS web_cart_cnt FROM cart_item ci JOIN customer c ON c.id=ci.customer_id WHERE c.username LIKE 'ag048\_%';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC1-NEG`
- 证据写入：`runs/PB-AG06-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG06-AC2-AUTH · continue_url 导入须先登录且仅写入本人 Web 购物车，不影响他人

- AC：`PB-AG06-AC2` · PB：`PB-AG06` · 阶段：`阶段 2（P1 选做）` · 门禁：`G2 / AG-061` · 类型：`AUTH` · 状态：**待执行**
- SRS：`3.3 B-017a / 5.3` · 验收场景：`V22` · 组内决策：`D-U29` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-008、AG-012、AG-019、AG-022、AG-023、AG-024、AG-026、AG-033、AG-034、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：BUYER_EXISTING, BUYER_OTHER, P-STD-10
- 页面/入口：/cart/:cartId → /login → /buyer/cart
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

导入须登录并只写本人 Web 购物车；超库存提示，原 ACP 车不变。Web 建车、Agent 接手结算是可选演示能力，不单独验收计分。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「请先登录」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC2-AUTH`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 未登录直接调导入接口被 401 拦截
无 JWT 直接调用导入接口（HTTP `POST`，路由待 `AG-008`/`AG-026` 冻结）或在页面点击导入。
- 断言：接口返 `401`（「请先登录」），页面引导先登录并保留回跳路径。

#### 步骤 2 · 以 BUYER_EXISTING 登录后导入
使用 `BUYER_EXISTING` 登录态完成导入，再查 HTTP `GET` `/api/me/cart`（分别以 `BUYER_EXISTING` 与 `BUYER_OTHER` 身份）。
- 断言：仅 `BUYER_EXISTING` 的 `cart_item` 写入对应商品，`BUYER_OTHER` 购物车零变化。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT c.username, ci.product_id, ci.quantity FROM cart_item ci JOIN customer c ON c.id=ci.customer_id WHERE c.username LIKE 'ag048\_%';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC2-AUTH`
- 证据写入：`runs/PB-AG06-AC2-AUTH/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG06-AC2-NEG · continue_url 导入遇超库存明确提示且原 ACP Cart 与商品库存不变

- AC：`PB-AG06-AC2` · PB：`PB-AG06` · 阶段：`阶段 2（P1 选做）` · 门禁：`G2 / AG-061` · 类型：`NEG` · 状态：**待执行**
- SRS：`3.3 B-017a / 5.3` · 验收场景：`V22` · 组内决策：`D-U15 / D-U29` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-008、AG-012、AG-019、AG-022、AG-023、AG-024、AG-026、AG-033、AG-034、AG-035 · 测试任务：AG-048、AG-052、AG-061、AG-058、AG-059
- Fixtures：BUYER_EXISTING, SELLER, P-LOW-2
- 页面/入口：/cart/:cartId
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

导入须登录并只写本人 Web 购物车；超库存提示，原 ACP 车不变。Web 建车、Agent 接手结算是可选演示能力，不单独验收计分。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 降库后执行导入并核对原 ACP 车不变
用 `python3 scripts/run_helper_ag.py create_cart --product P-LOW-2 --qty 2` 创建车，卖家调 HTTP `PATCH` `/api/admin/products/${PID_P_LOW_2}` 将库存降至 `1`，买家登录后点击导入。
- 断言：给出明确库存不足提示（无固定原文），随后 HTTP `GET` `/carts/<CART_ID>` 核对原 ACP 车未被破坏，`product.stock` 仍为 `1`。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock FROM product WHERE sku = 'AG048-SKU-LOW2';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG06-AC2-NEG`
- 证据写入：`runs/PB-AG06-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
