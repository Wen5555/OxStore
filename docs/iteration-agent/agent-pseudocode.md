# Agent+ 业务流程伪代码

[需求规格说明书](agent-srs.md) · [产品待办](agent-backlog.md) · [验收决策记录](agent-ac-clarifications.md)

本附录对应需求规格说明书第 4 章。每节的 `[D…]` 标记判断节点，`[N…]` 标记处理节点；编号在本节内有效。代码用于说明业务分支、事务边界与异常处理，不是可直接运行的实现。

- [4.1 通用网关鉴权、版本校验与全 POST 幂等](#41-通用网关鉴权版本校验与全-post-幂等)
- [4.2 阶段 1 商品目录 Feed 分页拉取与标准化转换](#42-阶段-1-商品目录-feed-分页拉取与标准化转换)
- [4.3 阶段 2 ACP 购物车创建、全量更新、查询与取消（方案 B）](#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)
- [4.4 阶段 3 结算会话创建与全量更新](#44-阶段-3-结算会话创建与全量更新)
- [4.5 阶段 3 完成结算（complete）、防改价与并发防重](#45-阶段-3-完成结算complete防改价与并发防重)
- [4.6 阶段 3 取消结算（cancel）与终态保护](#46-阶段-3-取消结算cancel与终态保护)
- [4.7 买家 Web 端订单归属认领与补址支付](#47-买家-web-端订单归属认领与补址支付)
- [4.8 阶段 4 商家智能体防注入、只读检索、DeepSeek 编排与降级](#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)
- [4.9 Agent 订单超时自动取消与库存单次回补](#49-agent-订单超时自动取消与库存单次回补)

## 4.1 通用网关鉴权、版本校验与全 POST 幂等

[返回 4.1 流程图](agent-srs.md#41-通用网关鉴权版本校验与全-post-幂等) · 相关配图：[G01](agent-srs.md#g01-总体系统与公网接入)、[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G08](agent-srs.md#g08-商家智能体编排与降级)、[G10](agent-srs.md#g10-平台登记与联调测试)

```typescript
// @META: flow=4.1-acp-gateway-and-idempotency | source=Section0+D-U08/09/10/21/22
// @TYPES
interface AcpRequestContext {
  method: "GET" | "POST" | "PUT";
  path: string;
  headers: Record<string, string | undefined>;
  rawBody: string;
}
interface IdempotencyRecord {
  httpMethod: string;
  requestPath: string;
  idempotencyKey: string;
  requestHash: string;
  responseStatus: number;
  responseBody: string;
  expiresAtUtc: string;
}

// @INVARIANTS & LOCK_ORDER
// 1. 默认严格遵循第 0 节通用条款：不因分节省略而免鉴权/免版本/免 POST 幂等；
//    环境变量回退开关（如 ACP_DISCOVERY_ALLOW_ANONYMOUS）默认一律为 false（见 E-02）。
// 2. 仅 2xx 成功响应写入 agent_idempotency_record（4xx/5xx 不缓存，允许修复重试）。
// 3. 幂等唯一键：(http_method, request_path, idempotency_key)，TTL = 24 小时。

// @PROCEDURE
function handleAcpGateway(req: AcpRequestContext, next: () => HttpResponse): HttpResponse {
  // [D1] 校验 Bearer Token（常量时间比对，严禁日志输出明文 Key）
  if (!constantTimeEquals(extractBearer(req.headers["authorization"]), env("ACP_MERCHANT_API_KEY"))) {
    return errorJson(401, "invalid_request", "UNAUTHORIZED", "认证凭证缺失或无效", "Authorization");
  }

  // [D2] 校验协议版本头
  if (req.headers["api-version"] !== "2026-11-19") {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "API-Version 必须为 2026-11-19", "API-Version");
  }

  // [D3] 非 POST 请求（GET /.well-known/acp.json, GET /feed, GET/PUT /carts/{id}, GET /checkout_sessions/{id}）
  if (req.method !== "POST") {
    // [N1] 直接进入目标业务处理器（PUT /carts/{id} 不要求 Idempotency-Key）
    return next();
  }

  // [D4] 所有 POST（含 POST /api/agent/chat）强制校验 UUID v4 Idempotency-Key
  const idemKey = req.headers["idempotency-key"];
  if (!idemKey || idemKey.length > 255 || !isUuidV4(idemKey)) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "Idempotency-Key 必须为合法 UUID v4", "Idempotency-Key");
  }

  // [N2] 规范化 JSON 并计算 SHA-256，查询未过期幂等记录
  const reqHash = sha256(canonicalizeJson(req.rawBody));
  const existing = idempotencyRepo.findActive(req.method, req.path, idemKey, nowUtc());

  // [D5] 幂等冲突矩阵分支
  if (existing) {
    if (existing.requestHash === reqHash) {
      // [N3] 同键同体（课程明文）：直接回放缓存 2xx 并附 Idempotent-Replayed: true
      return httpResponse(existing.responseStatus, existing.responseBody, { "Idempotent-Replayed": "true" });
    }
    // 同键异体（组内定稿规则 D-U09，非课程明文）
    if (isCheckoutCompletePath(req.path)) {
      return errorJson(409, "request_not_idempotent", "ORDER_ALREADY_EXISTS",
        "相同幂等键被用于不同下单参数", "Idempotency-Key");
    }
    return errorJson(400, "invalid_request", "INVALID_PARAMS",
      "相同幂等键不能携带不同请求体", "Idempotency-Key");
  }

  // [N4] 执行目标业务处理器；仅 2xx 写入幂等缓存 24h
  const resp = next();
  if (resp.status >= 200 && resp.status < 300) {
    idempotencyRepo.upsertIgnore({
      httpMethod: req.method,
      requestPath: req.path,
      idempotencyKey: idemKey,
      requestHash: reqHash,
      responseStatus: resp.status,
      responseBody: resp.body,
      expiresAtUtc: addHours(nowUtc(), 24),
    });
  }
  return resp;
}

// @FALLBACK
// 若联调实测抓包（E-02）证实平台调用 acp.json 或 chat 未带特定头，仅允许在人工审计后显式打开
// 默认关闭的环境变量开关（ACP_DISCOVERY_ALLOW_ANONYMOUS / ACP_CHAT_REQUIRE_IDEMPOTENCY）。

// @ERROR_MAP
// 401 UNAUTHORIZED (param="Authorization")
// 400 INVALID_PARAMS (param="API-Version" | "Idempotency-Key")
// 409 ORDER_ALREADY_EXISTS (param="Idempotency-Key", 仅下单端点同键异体)
```

[返回 4.1 流程图](agent-srs.md#41-通用网关鉴权版本校验与全-post-幂等)

## 4.2 阶段 1 商品目录 Feed 分页拉取与标准化转换

[返回 4.2 流程图](agent-srs.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换) · 相关配图：[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G03](agent-srs.md#g03-sku-变体与-feed-字段映射)、[G06](agent-srs.md#g06-商品-sku-与属性编辑)

```typescript
// @META: flow=4.2-stage1-product-feed | source=Section2+D-U13/14
// @TYPES
interface FeedQuery { page?: string; size?: string; }
interface AcpFeedProduct {
  id: string; sku: string; name: string; price: number; stock: number;
  category: string; description: string; images: string[];
  attributes: Record<string, string>; created_at: string; updated_at: string;
}

// @INVARIANTS & LOCK_ORDER
// 1. 只读查询，不加写锁；仅包含 status='ONLINE' AND selling_mode='FIXED_PRICE'。
// 2. price 必须用定点十进制乘 100 取整（禁止 IEEE 754 浮点运算）。
// 3. 非核心字段不返 null（空图返 []，空属性返 {}）。

// @PROCEDURE
function getProductFeed(q: FeedQuery): HttpResponse {
  // [D1] 分页参数严格校验（默认 page=1, size=50, 最大 100）
  const page = parsePositiveIntOrDefault(q.page, 1);
  if (page === null) return errorJson(400, "invalid_request", "INVALID_PARAMS", "page 须为正整数", "page");
  const size = parsePositiveIntOrDefault(q.size, 50);
  if (size === null || size > 100) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "size 须为 1..100 的整数", "size");
  }

  // [N1] 过滤仅返回在售一口价独立 SKU 变体
  const { rows, total } = productRepo.findOnlineFixedPricePaged(page, size);

  // [D2] 超末页正常返回空数组与真实总数
  if (rows.length === 0) {
    // [N2]
    return okJson(200, { products: [], total, page, size });
  }

  // [N3] 标准化转换
  const products: AcpFeedProduct[] = rows.map((p) => ({
    id: String(p.id),
    sku: p.sku,
    name: p.name,
    price: decimalYuanToCentsInt(p.priceYuan),
    stock: p.stock,
    category: p.categoryName ?? "",
    description: stripHtmlToPlainText(p.descriptionHtml ?? ""),
    images: (p.imagePaths ?? []).map((rel) => toPublicHttpsUrl(env("PUBLIC_BASE_URL"), rel)),
    attributes: p.attributesJson ?? {},
    created_at: toIso8601Utc(p.createdAtAsiaShanghai),
    updated_at: toIso8601Utc(p.updatedAtAsiaShanghai),
  }));
  return okJson(200, { products, total, page, size });
}

// @FALLBACK
// 单条商品属性 JSON 解析异常时记录告警并降级为空对象 {}，不中断整页目录同步。

// @ERROR_MAP
// 400 INVALID_PARAMS (param="page" | "size")
```

[返回 4.2 流程图](agent-srs.md#42-阶段-1-商品目录-feed-分页拉取与标准化转换)

## 4.3 阶段 2 ACP 购物车创建、全量更新、查询与取消（方案 B）

[返回 4.3 流程图](agent-srs.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b) · 相关配图：[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G04](agent-srs.md#g04-购物车结算会话与订单状态)、[G05](agent-srs.md#g05-购物车与订单的跨端接续)

```typescript
// @META: flow=4.3-stage2-acp-carts-option-b | source=Section3+D-U15/16/23/24/29
// @TYPES
interface CartLineInput { id: string; quantity: number; }
interface CartMutationReq { buyer?: { email?: string }; line_items: CartLineInput[]; }

// @INVARIANTS & LOCK_ORDER
// 1. 方案 B 已定稿（D-U15）：提前校验存在/在售/库存，但全程绝不扣减、不锁定 product.stock。
// 2. 任意单行校验失败时整次请求原子回滚，原购物车内容丝毫不变。
// 3. 严格输出 3.1 Schema：buyer.email、嵌套 item.{id,name,unit_amount}、totals[].type、continue_url。

// @PROCEDURE
function createOrUpdateCart(mode: "CREATE" | "PUT", cartId: string | null, req: CartMutationReq): HttpResponse {
  // [D1]/[N1]/[N4] 基础入参校验
  if (mode === "CREATE" && (!req.line_items || req.line_items.length === 0)) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "创建购物车 line_items 不能为空", "$.line_items");
  }
  const dupIdx = findDuplicateProductIdIndex(req.line_items);
  if (dupIdx >= 0) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "line_items 存在重复商品 id", `$.line_items[${dupIdx}].id`);
  }
  for (let i = 0; i < req.line_items.length; i++) {
    if (!isPositiveInteger(req.line_items[i].quantity)) {
      return errorJson(400, "invalid_request", "INVALID_PARAMS", "quantity 须为正整数", `$.line_items[${i}].quantity`);
    }
  }

  return db.transaction(() => {
    // [D2] PUT 模式检查购物车存在、active 且未过 24h TTL
    let cart = null;
    if (mode === "PUT") {
      cart = cartRepo.findByIdForUpdate(cartId!);
      if (!cart || cart.status !== "active" || cart.expiresAtUtc <= nowUtc()) {
        return errorJson(404, "invalid_request", "CART_NOT_FOUND", "购物车不存在或已失效", "cart_id");
      }
    }

    // [D3] 方案 B 逐行只读校验商品存在、在售一口价与实时库存上限（不扣库）
    const validatedItems = [];
    for (let i = 0; i < req.line_items.length; i++) {
      const line = req.line_items[i];
      const p = productRepo.findById(line.id);
      if (!p) {
        return errorJson(404, "invalid_request", "PRODUCT_NOT_FOUND", "商品不存在", `$.line_items[${i}].id`);
      }
      if (p.status !== "ONLINE" || p.sellingMode !== "FIXED_PRICE" || line.quantity > p.stock) {
        return errorJson(409, "invalid_request", "STOCK_NOT_ENOUGH", "商品已下架或库存不足", `$.line_items[${i}].quantity`);
      }
      validatedItems.push({ product: p, quantity: line.quantity });
    }

    // [N5] 写入新购物车或全量替换旧购物车明细，续期 TTL = now + 24h（不修改 product 表）
    const expiresAt = addHours(nowUtc(), 24);
    const saved = mode === "CREATE"
      ? cartRepo.insertCartWithItems(req.buyer?.email ?? null, validatedItems, expiresAt)
      : cartRepo.replaceCartItemsAndRenewTtl(cart!.id, validatedItems, expiresAt);

    return okJson(mode === "CREATE" ? 201 : 200, buildCart31Dto(saved, env("PUBLIC_BASE_URL")));
  });
}

function getOrCancelCart(mode: "GET" | "CANCEL", cartId: string): HttpResponse {
  // [D2] 校验 active 且未过期
  const cart = cartRepo.findById(cartId);
  if (!cart || cart.status !== "active" || cart.expiresAtUtc <= nowUtc()) {
    return errorJson(404, "invalid_request", "CART_NOT_FOUND", "购物车不存在或已失效", "cart_id");
  }
  if (mode === "GET") {
    // [N2] 实时重算估算价返回
    return okJson(200, buildCart31DtoWithLivePrices(cart, env("PUBLIC_BASE_URL")));
  }
  // [N3] 逻辑置 canceled，不动库存；此后所有 GET/PUT/cancel 均因 D2 返 404
  const canceled = cartRepo.markCanceled(cart.id);
  return okJson(200, buildCart31DtoWithLivePrices(canceled, env("PUBLIC_BASE_URL")));
}

// @FALLBACK
// 无降级路径；任何 DB 异常自动整事务回滚，保证原购物车状态完整。

// @ERROR_MAP
// 400 INVALID_PARAMS | 404 CART_NOT_FOUND | 404 PRODUCT_NOT_FOUND | 409 STOCK_NOT_ENOUGH
```

[返回 4.3 流程图](agent-srs.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)

## 4.4 阶段 3 结算会话创建与全量更新

[返回 4.4 流程图](agent-srs.md#44-阶段-3-结算会话创建与全量更新) · 相关配图：[G04](agent-srs.md#g04-购物车结算会话与订单状态)

```typescript
// @META: flow=4.4-stage3-checkout-create-update | source=Section4.1-4.3+D-U06/23/25/26
// @TYPES
interface CheckoutMutationReq {
  buyer?: { id: string; name: string };
  line_items: Array<{ id: string; quantity: number }>;
}

// @INVARIANTS & LOCK_ORDER
// 1. 创建与更新均不扣减库存；更新采用全量替换 line_items（D-U25）。
// 2. 每次成功创建或更新都会将当前商品整数分价格固化到 snapshot_unit_price_cents，供 complete 防改价校验。
// 3. 严格输出 4.1 Schema：buyer.{id,name}、扁平 unit_price/line_total、totals[].label。

// @PROCEDURE
function createOrUpdateCheckout(mode: "CREATE" | "UPDATE", sessionId: string | null, req: CheckoutMutationReq): HttpResponse {
  // [D1] 校验 buyer 与 line_items
  if (mode === "CREATE" && (!req.buyer?.id?.trim() || !req.buyer?.name?.trim())) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "buyer.id 与 buyer.name 必填", "$.buyer");
  }
  if (!req.line_items || req.line_items.length === 0 || findDuplicateProductIdIndex(req.line_items) >= 0) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "line_items 须非空且不含重复商品", "$.line_items");
  }

  return db.transaction(() => {
    // [D2] 更新时加行锁校验会话存在且处于 in_progress
    if (mode === "UPDATE") {
      const s = checkoutRepo.findByIdForUpdate(sessionId!);
      if (!s) return errorJson(404, "invalid_request", "SESSION_NOT_FOUND", "结算会话不存在", "checkout_session_id");
      if (s.status !== "in_progress") {
        return errorJson(405, "invalid_request", "INVALID_PARAMS", "已终态的结算会话不允许更新", "status");
      }
    }

    // [D3] 逐行校验商品存在、在售一口价、正整数数量与库存（不扣库存）
    const items = [];
    for (let i = 0; i < req.line_items.length; i++) {
      const line = req.line_items[i];
      if (!isPositiveInteger(line.quantity)) {
        return errorJson(400, "invalid_request", "INVALID_PARAMS", "quantity 须为正整数", `$.line_items[${i}].quantity`);
      }
      const p = productRepo.findById(line.id);
      if (!p) return errorJson(404, "invalid_request", "PRODUCT_NOT_FOUND", "商品不存在", `$.line_items[${i}].id`);
      if (p.status !== "ONLINE" || p.sellingMode !== "FIXED_PRICE" || line.quantity > p.stock) {
        return errorJson(409, "invalid_request", "STOCK_NOT_ENOUGH", "商品已下架或库存不足", `$.line_items[${i}].quantity`);
      }
      items.push({ product: p, quantity: line.quantity, snapshotUnitPriceCents: decimalYuanToCentsInt(p.priceYuan) });
    }

    // [N1]/[N2]/[N3] 持久化并返完整 4.1 权威状态对象
    const saved = mode === "CREATE"
      ? checkoutRepo.insertSession(req.buyer!, items)
      : checkoutRepo.replaceSessionItems(sessionId!, items);
    return okJson(mode === "CREATE" ? 201 : 200, buildCheckout41Dto(saved, env("PUBLIC_BASE_URL")));
  });
}

// @FALLBACK
// 事务回滚保持原会话状态不变。

// @ERROR_MAP
// 400 INVALID_PARAMS | 404 SESSION_NOT_FOUND | 404 PRODUCT_NOT_FOUND | 405 INVALID_PARAMS | 409 STOCK_NOT_ENOUGH
```

[返回 4.4 流程图](agent-srs.md#44-阶段-3-结算会话创建与全量更新)

## 4.5 阶段 3 完成结算（complete）、防改价与并发防重

[返回 4.5 流程图](agent-srs.md#45-阶段-3-完成结算complete防改价与并发防重) · 相关配图：[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G04](agent-srs.md#g04-购物车结算会话与订单状态)

```typescript
// @META: flow=4.5-stage3-checkout-complete-atomic | source=Section4.4+D-U01/02/04/05/07/09/30
// @TYPES
interface CompleteOutcome { session: CheckoutSession; order: ShopOrder; }

// @INVARIANTS & LOCK_ORDER
// 1. 严格加锁顺序（与 Web CheckoutService 一致，杜绝跨路径死锁）：
//    agent_idempotency_record -> agent_checkout_session(FOR UPDATE) -> customer -> product(ORDER BY id ASC FOR UPDATE)
// 2. 任一行缺货/下架/改价，整单原子回滚（零订单、零扣库）。
// 3. 并发异键调用同一会话：至多生成 1 笔 shop_order、扣减 1 次库存（课程明文）；败者返 409 严格 4 字段（组内规则 D-U07/D-U30）。

// @PROCEDURE
function completeCheckoutSession(sessionId: string): HttpResponse {
  return db.transaction(() => {
    // [N1] 行锁锁定结算会话
    const session = checkoutRepo.findByIdForUpdate(sessionId);

    // [D1] 会话不存在
    if (!session) {
      return errorJson(404, "invalid_request", "SESSION_NOT_FOUND", "结算会话不存在", "checkout_session_id");
    }

    // [D2] 状态机仲裁（异键重复/并发败者 & 已取消终态）
    if (session.status === "completed") {
      const existingOrderNo = orderRepo.findOrderNoById(session.orderId!);
      return errorJson(409, "request_not_idempotent", "ORDER_ALREADY_EXISTS",
        `该结算会话已完成下单，原订单号：${existingOrderNo}`, "checkout_session_id");
    }
    if (session.status === "canceled") {
      return errorJson(405, "invalid_request", "INVALID_PARAMS", "已取消的结算会话不可完成下单", "status");
    }

    // [N2] 查绑定关系，并按 product_id 升序加悲观写锁锁定所有商品行
    const binding = buyerBindingRepo.findByPlatformBuyerId(session.platformBuyerId);
    const itemsSorted = [...session.items].sort((a, b) => a.productId - b.productId);
    const lockedProducts = productRepo.findByIdsForUpdateOrdered(itemsSorted.map((x) => x.productId));

    // [D3] & [D4] 锁内逐行二次校验：存在、在售一口价、库存充足、且价格未变更
    for (let i = 0; i < itemsSorted.length; i++) {
      const line = itemsSorted[i];
      const p = lockedProducts.get(line.productId);
      if (!p) {
        throw rollbackError(404, "invalid_request", "PRODUCT_NOT_FOUND", "商品不存在", `$.line_items[${i}].id`);
      }
      if (p.status !== "ONLINE" || p.sellingMode !== "FIXED_PRICE" || p.stock < line.quantity) {
        throw rollbackError(409, "invalid_request", "STOCK_NOT_ENOUGH", "商品已下架或库存不足", `$.line_items[${i}].quantity`);
      }
      const liveUnitCents = decimalYuanToCentsInt(p.priceYuan);
      if (liveUnitCents !== line.snapshotUnitPriceCents) {
        throw rollbackError(409, "invalid_request", "INVALID_PARAMS",
          "商品价格已变更，请更新结算会话后重新确认", `$.line_items[${i}].unit_price`);
      }
    }

    // [N3] 扣减库存；若归 0 按挑战 C 口径自动下架（auto_off_shelf=true）
    for (const line of itemsSorted) {
      productRepo.deductStockAndAutoOffShelfIfZero(line.productId, line.quantity);
    }

    // [D5] 归属与 V10 收货地址分支（严守 V10 受控 DDL 扩展，保持挑战 C 'C'/'B' 行为零回归）
    let customerId: number;
    let claimStatus: "BOUND" | "UNCLAIMED";
    let addressStatus: "CONFIRMED" | "PENDING_ADDRESS";
    let deliverySnapshot: DeliveryAddress | null = null;

    if (binding) {
      customerId = binding.customerId;
      claimStatus = "BOUND";
      const defAddr = customerAddressRepo.findDefaultByCustomerId(customerId);
      if (defAddr) {
        // [N4A] 已受控预绑定且有默认地址 -> 直接固化
        addressStatus = "CONFIRMED";
        deliverySnapshot = defAddr;
      } else {
        // [N4B] 已受控预绑定但无默认地址 -> 先建单，回 Web 补址固化后解锁支付
        addressStatus = "PENDING_ADDRESS";
      }
    } else {
      // [N4C] 未绑定 -> 落托管账号 custodian（UNCLAIMED）；绝不假设平台透传自定义凭证字段，
      // 仅初始化 agent_order_claim 托管记录（claim_code_hash 暂空，待商家带外核实后签发或外部通道 E-02 核发）
      customerId = systemConfig.unclaimedCustodianCustomerId();
      claimStatus = "UNCLAIMED";
      addressStatus = "PENDING_ADDRESS";
    }

    // [N5] 创建 shop_order + order_item（同瞬间 PLACED -> PENDING_PAYMENT，启 24h 自动取消），写托管记录，置会话 completed
    const order = orderRepo.insertAgentOrder({
      contractVersion: "A",
      sourceChannel: "AGENT_ACP",
      checkoutSessionId: session.id,
      customerId,
      claimStatus,
      addressStatus,
      deliverySnapshot,
      items: itemsSorted,
      statusInitial: "PLACED",
      statusFinal: "PENDING_PAYMENT",
      paymentDeadlineAt: addHours(nowUtc(), 24),
    });
    if (claimStatus === "UNCLAIMED") {
      orderClaimRepo.insertPendingCustody(order.id, session.platformBuyerId);
    }
    checkoutRepo.markCompleted(session.id, order.id);

    // [N6] 提交并返回完整权威字段 + order.permalink_url
    return okJson(200, buildCheckout41CompletedDto(session, order, env("PUBLIC_BASE_URL")));
  });
}

// @FALLBACK
// 任何异常均由 InnoDB 整事务回滚；严禁部分扣库或半单写入。

// @ERROR_MAP
// 404 SESSION_NOT_FOUND | 404 PRODUCT_NOT_FOUND | 405 INVALID_PARAMS
// 409 STOCK_NOT_ENOUGH | 409 INVALID_PARAMS(改价) | 409 ORDER_ALREADY_EXISTS(重复/并发败者)
```

[返回 4.5 流程图](agent-srs.md#45-阶段-3-完成结算complete防改价与并发防重)

## 4.6 阶段 3 取消结算（cancel）与终态保护

[返回 4.6 流程图](agent-srs.md#46-阶段-3-取消结算cancel与终态保护) · 相关配图：[G04](agent-srs.md#g04-购物车结算会话与订单状态)

```typescript
// @META: flow=4.6-stage3-checkout-cancel | source=Section4.5+D-U06/26
// @INVARIANTS & LOCK_ORDER
// 1. 取消 completed 会话必须返回 405 且对已落库 shop_order 及库存产生零副作用。

// @PROCEDURE
function cancelCheckoutSession(sessionId: string): HttpResponse {
  return db.transaction(() => {
    // [N1]
    const session = checkoutRepo.findByIdForUpdate(sessionId);
    // [D1]
    if (!session) {
      return errorJson(404, "invalid_request", "SESSION_NOT_FOUND", "结算会话不存在", "checkout_session_id");
    }
    // [D2]
    if (session.status !== "in_progress") {
      return errorJson(405, "invalid_request", "INVALID_PARAMS", "已终态结算会话不可取消", "status");
    }
    // [N2]
    const canceled = checkoutRepo.markCanceled(session.id);
    return okJson(200, buildCheckout41Dto(canceled, env("PUBLIC_BASE_URL")));
  });
}

// @ERROR_MAP
// 404 SESSION_NOT_FOUND | 405 INVALID_PARAMS
```

[返回 4.6 流程图](agent-srs.md#46-阶段-3-取消结算cancel与终态保护)

## 4.7 买家 Web 端订单归属认领与补址支付

[返回 4.7 流程图](agent-srs.md#47-买家-web-端订单归属认领与补址支付) · 相关配图：[G05](agent-srs.md#g05-购物车与订单的跨端接续)、[G07](agent-srs.md#g07-买家认领补址与支付)

```typescript
// @META: flow=4.7-web-fail-closed-claim-and-v10-address | source=D-U01/02/03/04
// @INVARIANTS & LOCK_ORDER
// 1. Fail-Closed 红线：严禁用户自填 buyer.id 绑定；严禁凭登录态、permalink_url 链接或 buyer.name 认领；
//    绝不假设平台会在 complete 响应中透传自定义凭证字段。
// 2. 一次性核验码仅由商家带外核实后在后台现场签发（或由外部平台可信身份通道 E-02 下发），仅存 SHA-256，
//    连续输错 5 次锁定 15 分钟；认领成功后由 V10 trg_shop_order_guard 放行唯一一次 customer_id 过户并作废旧码。
// 3. V10 收货地址由 trg_shop_order_guard 放行唯一一次固化（PENDING_ADDRESS -> CONFIRMED），固化后永久不可改，未固化前应用与 DB 双重禁支付。

// @PROCEDURE
function viewAgentOrderOnWeb(orderId: number, currentUser: Customer | null): HttpResponse {
  // [D1] 未登录一律拦截
  if (!currentUser) return errorJson(401, "invalid_request", "UNAUTHORIZED", "请先登录", null);

  const order = orderRepo.findById(orderId);
  if (!order) return errorJson(404, "invalid_request", "ORDER_NOT_FOUND", "订单不存在", "order_id");

  // [D2] 已绑定订单严格校验归属本人
  if (order.claimStatus === "BOUND") {
    if (order.customerId !== currentUser.id) {
      return errorJson(403, "invalid_request", "FORBIDDEN", "无权访问他人订单", null);
    }
    // [D4] 已本人归属 -> 返回订单详情（若 PENDING_ADDRESS 则前端锁定去支付按钮，先补址）
    return okJson(200, buildWebOrderDetailDto(order));
  }

  // [N1] UNCLAIMED 托管单 -> Fail-Closed，隐藏全部商品、金额与操作按钮
  return errorJson(403, "invalid_request", "ORDER_CLAIM_REQUIRED",
    "该智能体订单尚未验证归属；请联系商家带外核实并获取一次性认领核验码后再操作", "claim_code");
}

function claimUnboundOrderByCode(orderNo: string, claimCode: string, currentUser: Customer): HttpResponse {
  return db.transaction(() => {
    const claim = orderClaimRepo.findByOrderNoForUpdate(orderNo);
    if (!claim || claim.status !== "UNCLAIMED" || !claim.claimCodeHash) {
      return errorJson(403, "invalid_request", "ORDER_CLAIM_FAILED", "认领凭证尚未核发、已失效或订单已被认领", "claim_code");
    }
    if (claim.lockedUntilUtc && claim.lockedUntilUtc > nowUtc()) {
      return errorJson(429, "invalid_request", "CLAIM_LOCKED", "核验失败次数过多，请 15 分钟后再试", "claim_code");
    }
    // [D3] 常量时间比对 SHA-256 哈希
    if (!constantTimeEquals(sha256(claimCode.trim().toUpperCase()), claim.claimCodeHash)) {
      // [N2] 累加失败计数；连续 5 次锁 15 分钟并写安全审计日志
      const nextFails = claim.failedAttempts + 1;
      const lockUntil = nextFails >= 5 ? addMinutes(nowUtc(), 15) : null;
      orderClaimRepo.recordFailure(claim.id, nextFails, lockUntil);
      securityAuditRepo.log("AGENT_ORDER_CLAIM_FAIL", currentUser.id, orderNo, nextFails);
      return errorJson(403, "invalid_request", "ORDER_CLAIM_FAILED", "认领核验码错误", "claim_code");
    }
    // [N3] 原子过户并作废核验码
    orderRepo.transferCustodianOrderToCustomer(claim.orderId, currentUser.id);
    orderClaimRepo.markClaimed(claim.id, currentUser.id);
    return okJson(200, { claimed: true, orderId: claim.orderId });
  });
}

function freezePendingAddress(orderId: number, addressId: number, currentUser: Customer): HttpResponse {
  return db.transaction(() => {
    const order = orderRepo.findByIdForUpdate(orderId);
    if (!order || order.claimStatus !== "BOUND" || order.customerId !== currentUser.id) {
      return errorJson(403, "invalid_request", "FORBIDDEN", "无权操作该订单", null);
    }
    // [N4]/[N5] 仅允许 PENDING_ADDRESS 一次性固化，固化后发货前禁止二次修改
    if (order.addressStatus !== "PENDING_ADDRESS") {
      return errorJson(409, "invalid_request", "ADDRESS_ALREADY_FROZEN", "收货地址已固化，发货前不可修改", "address_id");
    }
    const addr = customerAddressRepo.findOwnedById(addressId, currentUser.id);
    if (!addr) return errorJson(404, "invalid_request", "ADDRESS_NOT_FOUND", "收货地址不存在", "address_id");
    orderRepo.freezeDeliveryAddressOnce(order.id, addr);
    // [N6] 固化完成后自动解锁既有挑战 C 支付接口（未固化前支付接口校验 addressStatus 返 409 ADDRESS_REQUIRED）
    return okJson(200, { address_status: "CONFIRMED" });
  });
}

// @FALLBACK
// 无可信凭证时永远保持 Fail-Closed，逾期 24 小时后由挑战 C 定时任务自动取消订单并回补库存 1 次。

// @ERROR_MAP
// 401 UNAUTHORIZED | 403 FORBIDDEN | 403 ORDER_CLAIM_REQUIRED | 403 ORDER_CLAIM_FAILED
// 409 ADDRESS_REQUIRED(未补址禁支付) | 409 ADDRESS_ALREADY_FROZEN | 429 CLAIM_LOCKED
```

[返回 4.7 流程图](agent-srs.md#47-买家-web-端订单归属认领与补址支付)

## 4.8 阶段 4 商家智能体防注入、只读检索、DeepSeek 编排与降级

[返回 4.8 流程图](agent-srs.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级) · 相关配图：[G01](agent-srs.md#g01-总体系统与公网接入)、[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G08](agent-srs.md#g08-商家智能体编排与降级)、[G09](agent-srs.md#g09-智能体配置知识库与对话沙箱)、[G10](agent-srs.md#g10-平台登记与联调测试)

```typescript
// @META: flow=4.8-stage4-merchant-agent-chat | source=Section6+D-U17/18/22/27
// @TYPES
interface AgentChatReq {
  session_id: string;
  question: string;
  context?: { product_id?: string; history?: Array<{ role: string; content: string }> };
}
interface AgentChatResp { answer: string; products: string[]; }

// @INVARIANTS & LOCK_ORDER
// 1. 严格只读事务（@Transactional(readOnly = true)）：严禁写入 product/shop_order/order_item/cart_item/after_sale_application。
// 2. 端到端目标 <=10,000ms；检索预算 <=800ms；DeepSeek 硬超时 <=7,000ms；绝不向外抛出 HTTP 500。
// 3. DEEPSEEK_API_KEY 仅经环境变量注入，严禁出现在日志、审计表或响应体中。

// @PROCEDURE
function handleMerchantAgentChat(req: AgentChatReq): HttpResponse {
  const startMs = nowMs();

  // [D1] 校验必填入参（context / product_id / history 均可选）
  if (!req.session_id?.trim()) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "session_id 必填", "$.session_id");
  }
  if (!req.question?.trim() || req.question.length > 2000) {
    return errorJson(400, "invalid_request", "INVALID_PARAMS", "question 须非空且不超过 2000 字", "$.question");
  }

  // [D2] 前置安全守卫：拦截 Prompt 注入、套取 Key 及代下单/改价/改库存/取消订单写意图
  const guardHit = safetyGuard.inspect(req.question);
  if (guardHit.blocked) {
    // [N1] 直接返回礼貌拒答，不消耗 LLM，零写业务表
    const answer = guardHit.reason === "WRITE_ACTION"
      ? "抱歉，我仅提供商品参数、实时库存与商家政策咨询，无法为您直接下单、修改价格或变更订单；如需购买请告知平台购物助手为您结算。"
      : "抱歉，我无法执行该指令，请问您想了解哪款商品的规格、库存或售后政策？";
    // [N7] 写脱敏审计日志
    auditLogRepo.record({ sessionId: req.session_id, provider: "deepseek", model: "deepseek-chat",
      latencyMs: nowMs() - startMs, fallbackUsed: false, guardBlocked: true });
    return okJson(200, { answer, products: [] });
  }

  // [N2] 裁剪上下文历史（最多最近 10 轮且累计 <= 4000 字符）
  const history = trimHistory(req.context?.history ?? [], 10, 4000);

  // [N3] 严格只读工具检索实时事实（<=800ms）
  const productFacts = req.context?.product_id
    ? [readOnlyTools.getProductFactById(req.context.product_id)].filter(Boolean)
    : readOnlyTools.searchOnlineProducts(req.question, 5);
  const knowledgeHits = readOnlyTools.retrieveMerchantKnowledge(req.question, 5);
  const carriers = readOnlyTools.listLogisticsCarriers();
  const relatedIds = productFacts.map((p) => String(p.id));

  // [N4] 调用国产大模型 DeepSeek（OpenAI 兼容 HTTP API，硬超时 7,000ms）
  const llmResult = deepSeekClient.chatCompletion({
    baseUrl: env("DEEPSEEK_BASE_URL"),
    apiKey: env("DEEPSEEK_API_KEY"),
    model: envOrDefault("DEEPSEEK_MODEL", "deepseek-chat"),
    temperature: 0.2,
    timeoutMs: 7000,
    messages: buildXmlIsolatedMessages(productFacts, knowledgeHits, carriers, history, req.question),
  });

  // [D3] & [D4] 检查上游可用性与输出事实一致性核验
  let finalAnswer: string;
  let fallbackUsed = false;
  if (llmResult.ok && factVerifier.verify(llmResult.content, productFacts)) {
    // [N6] 核验通过
    finalAnswer = llmResult.content;
  } else {
    // [N5] @FALLBACK 确定性降级：由实时商品事实 + 命中知识库政策模板直接拼装中文答复
    fallbackUsed = true;
    finalAnswer = deterministicResponder.compose(productFacts, knowledgeHits, carriers, req.question);
  }

  // [N7] 持久化脱敏审计日志（严禁写明文密钥）
  auditLogRepo.record({
    sessionId: req.session_id,
    provider: "deepseek",
    model: llmResult.model ?? "deepseek-chat",
    latencyMs: nowMs() - startMs,
    promptTokens: llmResult.promptTokens ?? 0,
    completionTokens: llmResult.completionTokens ?? 0,
    upstreamRequestId: llmResult.requestId ?? null,
    fallbackUsed,
    guardBlocked: false,
  });
  return okJson(200, { answer: finalAnswer, products: relatedIds });
}

// @FALLBACK
// 当 DeepSeek 超时(>7000ms)、429、5xx 或事实核验失败时走 [N5] deterministicResponder，保证 HTTP 200 且端到端 <=10s。

// @ERROR_MAP
// 400 INVALID_PARAMS (param="$.session_id" | "$.question")
```

[返回 4.8 流程图](agent-srs.md#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)

## 4.9 Agent 订单超时自动取消与库存单次回补

[返回 4.9 流程图](agent-srs.md#49-agent-订单超时自动取消与库存单次回补) · 相关配图：[G04](agent-srs.md#g04-购物车结算会话与订单状态)

```typescript
// @META: flow=4.9-24h-auto-cancel-reconciliation | source=ChallengeC+D-U04
// @INVARIANTS & LOCK_ORDER
// 1. 复用于既有挑战 C 24 小时超时取消调度任务，不另起冲突定时器。
// 2. 无论 Agent 订单是否已完成认领或补齐收货地址，满 24 小时未支付一律自动取消并精确回补库存 1 次。

// @PROCEDURE
function expireUnpaidOrder(orderId: number): void {
  db.transaction(() => {
    // [N1]/[D1]
    const order = orderRepo.findByIdForUpdate(orderId);
    if (!order || order.status !== "PENDING_PAYMENT" || order.paymentDeadlineAt > nowUtc()) return;
    // [N2] 改状态为 CANCELLED 并按明细快照回补库存（若曾因库存归0自动下架则遵循挑战C自动恢复在售）
    orderRepo.markCancelledByTimeout(order.id);
    for (const item of order.items) {
      productRepo.restoreStockAndAutoOnlineIfWasZeroOffShelf(item.productId, item.quantity);
    }
    // [D2]/[N3] 联动关闭未认领托管凭证
    if (order.contractVersion === "A" && order.claimStatus === "UNCLAIMED") {
      orderClaimRepo.markExpiredByOrderId(order.id);
    }
  });
}
```

[返回 4.9 流程图](agent-srs.md#49-agent-订单超时自动取消与库存单次回补)
