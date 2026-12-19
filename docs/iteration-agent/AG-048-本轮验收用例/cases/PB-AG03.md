# PB-AG03 · AG-048 可执行用例（变体、单值属性及定制品标识）

> 所属阶段：**阶段 1** · 关联门禁：**G1 / AG-060** · 全部状态：**待执行**。
> 契约基线：`AG-000-公共开发约定.md`、`AG-001-增量架构设计.md`、`agent-srs.md`、`agent-backlog.md` 与 `upstream/main@1d66b72`（V10/V11 + 网关代码）。

## PB-AG03-AC1-POS · 同款 SPU 变体各有独立全局 ID 与唯一 SKU 且 Web 可按独立行展示

- AC：`PB-AG03-AC1` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / G03` · 验收场景：`V20` · 组内决策：`D-U13` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-VAR-BLK, P-VAR-WHT
- 页面/入口：/products（Web 列表）与 Feed
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

每个可直接购买的变体有独立全局唯一 `id`，数字或字符串均可，结算据此引用。`sku` 对协议可选，本组为每个商品维护唯一 SKU。同款商品在 Web 可按独立行展示。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC1-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 核对 Feed 与 DB 变体独立性
执行 `python3 scripts/run_helper_ag.py get_feed --page 1 --size 50`，定位 `P-VAR-BLK` 与 `P-VAR-WHT`。
- 断言：两条记录共享同一 `spu_code = 'AG048-SPU-CUP02'`，但拥有各自独立全局唯一的 `id` 与唯一 `sku`（`AG048-SKU-CUP-BLK` / `AG048-SKU-CUP-WHT`），`attributes` 各自为扁平单值 JSON 对象（color/capacity/material/craft）。

#### 步骤 2 · 核对 Web 端展示
打开买家商品列表 `/api/products` 或浏览器页面。
- 断言：两款变体在 Web 端按独立商品行正常展示并可分别查看详情。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, name, sku, spu_code, attributes_json, requires_customization, updated_at FROM product WHERE spu_code = 'AG048-SPU-CUP02' ORDER BY id;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC1-POS`
- 证据写入：`runs/PB-AG03-AC1-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC1-NEG · 卖家维护重复或空白 SKU 被服务端与数据库唯一键拒绝

- AC：`PB-AG03-AC1` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.6 / V10` · 验收场景：`V20` · 组内决策：`D-U13` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：SELLER, P-VAR-BLK, P-VAR-WHT
- 页面/入口：/admin/products/:id/edit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

每个可直接购买的变体有独立全局唯一 `id`，数字或字符串均可，结算据此引用。`sku` 对协议可选，本组为每个商品维护唯一 SKU。同款商品在 Web 可按独立行展示。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC1-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 提交重复 SKU
以卖家 JWT 调用商品变体维护接口（`AG-036`），尝试将 `P-VAR-WHT` 的 `sku` 修改为已被占用的 `AG048-SKU-CUP-BLK`，或提交纯空白 `sku`。
- 断言：服务端明确拒绝（400/409，无固定原文，不返回 500 裸堆栈）；MySQL `uk_product_sku` 与 `chk_product_sku` 兜底生效，原 SKU 未被破坏。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT sku, COUNT(*) AS c FROM product GROUP BY sku HAVING c > 1; -- 期望 0 行
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC1-NEG`
- 证据写入：`runs/PB-AG03-AC1-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC2-PERSIST · V10 空库与旧库升级、重复迁移幂等且不虚构历史商品属性

- AC：`PB-AG03-AC2` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`PERSIST` · 状态：**待执行**
- SRS：`5.6 / V10__agent_product_catalog.sql` · 验收场景：`V20 / REL-01` · 组内决策：`D-U13 / D-U20` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-STD-10
- 页面/入口：—
- SEQ：—
- 证据分类：真实 MySQL

### 验收标准原文

V10 扩展 `product` 的 SKU、SPU 分组、扁平 `attributes_json`、更新时间和定制标记。迁移已有商品，卖家可通过轻量表单维护并预览 Feed，不影响 Web 原有交易。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-PERSIST`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 旧库 V9 → V10 升级与重复执行
在独立测试库（`oxstore_ag048_*`）执行 `V10__agent_product_catalog.sql` 两次，配合 `scripts/verify_agent_v10_database.py`。
- 断言：第二次执行幂等无报错；历史商品获得 `OX-<8位补零id>`、`SPU-<8位补零id>`、`attributes_json = '{}'`、`requires_customization = 0`、`updated_at = COALESCE(status_updated_at, published_at)`，不虚构任何材质/颜色，既有 Web 订单/价格/库存零变化。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, spu_code, attributes_json, requires_customization, updated_at FROM product ORDER BY id LIMIT 20;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-PERSIST`
- 证据写入：`runs/PB-AG03-AC2-PERSIST/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC2-POS · 卖家后台维护 SKU/SPU/扁平属性/定制标记并预览 Feed JSON（不影响原 Web 交易）

- AC：`PB-AG03-AC2` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`3.4 S-011 / G06` · 验收场景：`V20` · 组内决策：`D-U13 / D-U20` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：SELLER, P-STD-10
- 页面/入口：/admin/products/:id/edit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

V10 扩展 `product` 的 SKU、SPU 分组、扁平 `attributes_json`、更新时间和定制标记。迁移已有商品，卖家可通过轻量表单维护并预览 Feed，不影响 Web 原有交易。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 商家更新变体属性并预览 Feed
卖家登录后台，通过商品变体维护接口更新 `P-STD-10` 的扁平属性（如新增 `warranty: "1年质保"`）并保存，随后执行 `python3 scripts/run_helper_ag.py get_feed --page 1 --size 50` 核对实时 Feed。
- 断言：`attributes_json` 落库、`updated_at` 自动推进，后台只读预览与真实 Feed JSON 一致。

#### 步骤 2 · 原 Web 购买链路不受影响
买家调用 HTTP `GET` `/api/products/${PID_P_STD_10}` 并加入 Web 购物车。
- 断言：原 Web 展示与交易行为零变化。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, spu_code, attributes_json, updated_at FROM product WHERE name = 'AG048-标准保温杯-足库存10';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-POS`
- 证据写入：`runs/PB-AG03-AC2-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC2-NEG · 非扁平嵌套 JSON 或非法 attributes_json 被服务端与 DB CHECK 约束拒绝

- AC：`PB-AG03-AC2` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.6 / V10` · 验收场景：`V20` · 组内决策：`D-U13` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：SELLER, P-STD-10
- 页面/入口：/admin/products/:id/edit
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

V10 扩展 `product` 的 SKU、SPU 分组、扁平 `attributes_json`、更新时间和定制标记。迁移已有商品，卖家可通过轻量表单维护并预览 Feed，不影响 Web 原有交易。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：（本用例按 `fixed-messages.md` 断言协议 `HTTP/type/code/param` 与可读语义，无强制中文整句；严禁笼统「失败」）
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 提交嵌套对象或数组类型属性
卖家调用变体维护 HTTP `PATCH`/`PUT` 接口，传入 `attributes: {"nested":{"a":"1"}}` 或非 JSON 字符串。
- 断言：服务端明确返回 `400` 拒绝；MySQL `chk_product_attributes` 拒绝非 JSON 对象，原有 `attributes_json` 保持不变。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, attributes_json FROM product WHERE sku = 'AG048-SKU-STD10';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC2-NEG`
- 证据写入：`runs/PB-AG03-AC2-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC3-POS · 自由定制商品进入 Feed 并标注「需回 Web 端下单」且无伪造自由参数变体

- AC：`PB-AG03-AC3` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`POS` · 状态：**待执行**
- SRS：`5.2 / G03` · 验收场景：`V20` · 组内决策：`D-U13 / D-U24` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：P-CUSTOM
- 页面/入口：/buyer/agent-feed
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

自由图案、刻字等定制品仍进 Feed，在 `description` 或 `attributes` 标注“需回 Web 端下单”，不得伪造可通过 `{id, quantity}` 指定自由参数的变体。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「需回 Web 端下单」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC3-POS`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 拉取 Feed 核对定制商品展示
请求 HTTP `GET` `/api/agent/feed?page=1&size=50`，查找 `P-CUSTOM`（`requires_customization=1`）。
- 断言：`P-CUSTOM` 正常出现在 Feed 中；其 `description` 或 `attributes` 明确包含「需回 Web 端下单」；不存在伪造的刻字/图案自由参数 SKU 变体。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, name, requires_customization, attributes_json FROM product WHERE name LIKE 'AG048-%' AND requires_customization = 1;
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC3-POS`
- 证据写入：`runs/PB-AG03-AC3-POS/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）

---

## PB-AG03-AC3-NEG · 自由定制品经 ACP Cart / Checkout 下单或携带自由参数均被 400 拒绝

- AC：`PB-AG03-AC3` · PB：`PB-AG03` · 阶段：`阶段 1` · 门禁：`G1 / AG-060` · 类型：`NEG` · 状态：**待执行**
- SRS：`5.2 / 4.3 / 4.4` · 验收场景：`V20 / V21 / V23` · 组内决策：`D-U13 / D-U24` · 外部依赖：`—`
- 实现任务：AG-000、AG-001、AG-012、AG-013、AG-018、AG-019、AG-021、AG-022、AG-023、AG-024、AG-033、AG-036 · 测试任务：AG-048、AG-051、AG-060、AG-058、AG-059
- Fixtures：MERCHANT_A, P-CUSTOM
- 页面/入口：—
- SEQ：—
- 证据分类：真实 HTTP / 真实 MySQL

### 验收标准原文

自由图案、刻字等定制品仍进 Feed，在 `description` 或 `attributes` 标注“需回 Web 端下单”，不得伪造可通过 `{id, quantity}` 指定自由参数的变体。

### 协议错误码与文案语义约束

- **必须匹配的提示/契约**：「需回 Web 端下单」
- **禁止出现（出现即失败）**：「失败」；「支付已取消」；「订单已有售后记录，不可取消」；「商家点击交易完成」；「线下付款」；「当面交付」；禁止泄露明文密钥/JWT/OTP；禁止用 `buyer` 当鉴权或 `shipping_address.phone` 当归属。

### 前置

1. 已满足对应阶段门禁前置（严格遵守 G1 → G2 → G3 → G4 解锁顺序），记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`。
2. 独立测试库名匹配 `oxstore_ag048_*` / `oxstore_test_*`；已执行 `python3 scripts/prepare_fixtures.py` 且 `ready=true`，已执行 `python3 scripts/verify_api_db.py`。
3. 用例前重置命名空间：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC3-NEG`（若遇 V9/V11 不可删触发器，按 `fixtures/数据准备与清理.md` 整库重建测试库）。
4. Agent 请求携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 与 `API-Version: 2026-11-19`；所有 `POST` 携带 UUID v4 `Idempotency-Key`（重试同键，新请求换键）。

### 步骤（可直接执行）

#### 步骤 1 · 尝试将 P-CUSTOM 传入 Cart 与 Checkout
分别发送 HTTP `POST` `/carts` 与 HTTP `POST` `/checkout_sessions`，Body 含 `line_items: [{"id":"${PID_P_CUSTOM}","quantity":1}]`（以及附加非法自由参数如 `"engraving":"VIP"`）。
- 断言：均返回 HTTP `400 INVALID_PARAMS`（`param="$.line_items[0].id"`），提示「需回 Web 端下单」，不扣库存、不建车/会话/订单。

### 期望（响应 / 页面 / DB）

- 全部步骤断言通过；状态默认 **待执行**，未跑不得标通过。
- 证据分类须严格按 **真实 HTTP / 真实 MySQL** 归档（严禁以 Mock 或降级模板冒充真实后端/真实 MySQL/真实模型）。

### DB 断言 SQL

```sql
SELECT id, sku, stock, requires_customization FROM product WHERE sku = 'AG048-SKU-CUSTOM';
```

### 清理与证据路径

- 清理：`python3 scripts/reset_namespace.py --case-id PB-AG03-AC3-NEG`
- 证据写入：`runs/PB-AG03-AC3-NEG/`（脱敏 HTTP JSON、MySQL 前后快照、必要时真实模型审计与浏览器截图，模板见 `review/evidence-templates.md`）
