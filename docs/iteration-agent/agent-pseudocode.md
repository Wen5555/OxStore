# Agent+ 业务流程伪代码

[需求规格说明书](agent-srs.md) · [产品待办](agent-backlog.md) · [验收决策记录](agent-ac-clarifications.md)

依据：《Agent+ 智能体架构升级需求》《接入协议》（`API-Version: 2026-11-19`）及[《Agent+ 需求与协议 · 补充澄清》](https://github.com/sebestp/coursewise/wiki/Agent%2B-需求与协议-·-补充澄清)。课程要求以三份文件合读为准；OxStore 的具体实现、异常细节和内部测试门槛不作为课程评分规则。

本附录对应需求规格说明书第 4 章。每节的 `[D…]` 标记判断节点，`[N…]` 标记处理节点；编号在本节内有效。代码用于说明业务分支、事务边界与异常处理，不是可直接运行的实现。

- [4.1 通用网关鉴权、版本校验与全 POST 幂等](#41-通用网关鉴权版本校验与全-post-幂等)
- [4.2 阶段 1 商品目录 Feed 分页拉取与标准化转换](#42-阶段-1-商品目录-feed-分页拉取与标准化转换)
- [4.3 阶段 2 ACP 购物车创建、全量更新、查询与取消（方案 B）](#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)
- [4.4 阶段 3 结算会话创建与全量更新](#44-阶段-3-结算会话创建与全量更新)
- [4.5 阶段 3 完成结算（complete）、防改价与并发防重](#45-阶段-3-完成结算complete防改价与并发防重)
- [4.6 阶段 3 取消结算（cancel）与终态保护](#46-阶段-3-取消结算cancel与终态保护)
- [4.7 买家 Web 端手机号登录、支付与发货前补址](#47-买家-web-端手机号登录支付与发货前补址)
- [4.8 阶段 4 商家智能体防注入、只读检索、DeepSeek 编排与降级](#48-阶段-4-商家智能体防注入只读检索deepseek-编排与降级)
- [4.9 Agent 订单超时自动取消与库存单次回补](#49-agent-订单超时自动取消与库存单次回补)

`invalid` 默认生成 `invalid_request` 四字段错误对象；`badParam` 是 `400 INVALID_PARAMS`。`ORDER_ALREADY_EXISTS` 采用 4.1 的专用响应。示例中异常由外层统一映射，整笔事务回滚。

## 4.1 通用网关鉴权、版本校验与全 POST 幂等

[返回 4.1 流程图](agent-srs.md#41-通用网关鉴权版本校验与全-post-幂等) · 相关配图：[G01](agent-srs.md#g01-总体系统与公网接入)、[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G08](agent-srs.md#g08-商家智能体编排与降级)、[G10](agent-srs.md#g10-平台登记与联调测试)

```typescript
// @META: flow=4.1-acp-gateway-and-idempotency | source=接入协议、补充澄清

// [D1] 商户来自 Bearer 校验，绝不从 buyer 或 URL 推断。
type Buyer = { id?: string; name?: string; email?: string; phone?: string };
type Shipping = { recipient: string; phone: string; address: string };
function gateway(req, next) {
  const merchant = authenticateBearer(req.headers.authorization);
  if (!merchant) return invalid(401, "UNAUTHORIZED", "$.headers.Authorization");
  // [D2] 缺失与错误同样处理
  if (req.headers["api-version"] !== "2026-11-19") return badParam("$.headers.API-Version");
  if (req.method !== "POST") return next(); // [D3] [N1]
  const key = req.headers["idempotency-key"];
  if (!key || key.length > 255 || !isUuidV4(key)) return badParam("$.headers.Idempotency-Key"); // [D4]
  // [N2] 具体资源 ID 属于路径；唯一键首写也要串行，等待者在提交后再查。
  const scope = [merchant.id, req.method, req.canonicalResourcePath, key];
  const hash = sha256(canonicalJson(req.body));
  return receipts.serialize(scope, () => {
    const old = receipts.active(scope);
    if (old) { // [D5]
      if (old.hash === hash) return replay(old.status, old.body); // [N3]
      if (isComplete(req) && old.body.order) return conflict(old.body.order); // [D6] [N4]
      return badParam("$.headers.Idempotency-Key");
    }
    // [N5] 写业务与存回执同事务，回滚错误原样映射；Chat 的外部调用不持有业务行锁。
    return runWithAtomicReceipt(next, response => {
      if (is2xx(response)) receipts.save(scope, hash, response, linkedSessionId(req, response));
    });
  });
}
function canEvict(receipt, now) {
  const session = receipt.linkedSessionId && sessions.get(receipt.linkedSessionId);
  if (receipt.linkedSessionId && !session?.terminalAt) return false;
  return now >= addHours(session?.terminalAt ?? receipt.createdAt, 24);
}
function replay(status, body) {
  return httpResponse(status, body, { "Idempotent-Replayed": "true" });
}
function conflict(order) {
  // D-U30：order 是原协议 4.4 中的对象，不重新建单，不只返回订单号。
  return replay(409, { type: "request_not_idempotent", code: "ORDER_ALREADY_EXISTS",
    message: "该会话已有订单", param: "checkout_session_id", order });
}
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
// 1. 只读查询，不加写锁；仅包含 status='ONLINE' AND selling_mode='FIXED_PRICE' 且 stock > 0，包含定制品。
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
  const { rows, total } = productRepo.findInStockOnlineFixedPriceByIdPaged(page, size);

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
    stock: exactNonNegativeInteger(p.stock),
    category: p.categoryName ?? "",
    description: stripHtmlToPlainText(p.descriptionHtml ?? "") + (p.requiresCustomization ? " 需回 Web 端下单" : ""),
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
// @META: flow=4.3-stage2-acp-carts-option-b | source=接入协议、补充澄清

function cart(method, id, req: { buyer?: Buyer; line_items?: Line[] }) {
  return db.transaction(() => {
    const create = method === "CREATE"; // [D1]
    const current = create ? null : carts.find(id, { forUpdate: method !== "GET" });
    if (!create && (!current || current.canceled || nowUtc() >= current.expiresAt)) // [D2]
      return invalid(404, "CART_NOT_FOUND", "cart_id");
    if (method === "GET") return okJson(200, cartDtoWithLiveTotals(current)); // [N2]
    if (method === "CANCEL") { // [N3]
      const final = cartDtoWithLiveTotals(current);
      carts.invalidate(current.id);
      return okJson(200, final);
    }
    // [N1] [N4] [D3] 只接受 {id, quantity}，检查重复、正整数和可售性；不锁商品。
    const lines = checkedLines(req.line_items, { allowEmpty: !create });
    // [N5] 完整校验成功后写车；buyer 四字段均可省略，不在此处创建顾客。
    const saved = carts.replaceOrCreate(current, lines, req.buyer ?? current?.buyer, addHours(nowUtc(), 24));
    return okJson(create ? 201 : 200, cartDtoWithLiveTotals(saved));
  });
}
function checkedLines(lines, options) {
  ensureValidDistinctLines(lines, options); // 400 INVALID_PARAMS，保留原始行号
  return lines.map(({id, quantity}, i) => {
    const product = products.read(id);
    if (!product) throw invalid(404, "PRODUCT_NOT_FOUND", `$.line_items[${i}].id`);
    if (product.requiresCustomization) throw badParam(`$.line_items[${i}].id`, "需回 Web 端下单");
    if (!isOnlineFixedPrice(product) || exactInteger(product.stock) < quantity)
      throw shortage(id, i);
    return {id, quantity, snapshotUnitPriceCents: decimalYuanToCentsInt(product.priceYuan)};
  });
}
```

[返回 4.3 流程图](agent-srs.md#43-阶段-2-acp-购物车创建全量更新查询与取消方案-b)

## 4.4 阶段 3 结算会话创建与全量更新

[返回 4.4 流程图](agent-srs.md#44-阶段-3-结算会话创建与全量更新) · 相关配图：[G04](agent-srs.md#g04-购物车结算会话与订单状态)

```typescript
// @META: flow=4.4-stage3-checkout-create-update | source=接入协议、补充澄清

function upsertSession(id, req: {buyer?: Buyer; line_items: Line[]}) {
  ensureValidDistinctLines(req.line_items, {allowEmpty:false}); // [D1]
  return db.transaction(() => {
    const current = id ? sessions.forUpdate(id) : null; // [D2]
    if (id && !current) return invalid(404, "SESSION_NOT_FOUND", "checkout_session_id");
    if (current && current.status !== "in_progress") return invalid(405, "INVALID_PARAMS", "status");
    const items = checkedLines(req.line_items, {allowEmpty:false}); // [D3] 只读商品
    const buyer = { ...current?.buyer, ...req.buyer };
    const session = sessions.saveAll(current, buyer, items, "CNY"); // [N1]
    return okJson(id ? 200 : 201, checkoutDto(session)); // [N2] 含 totals、messages、links
  });
}
```

[返回 4.4 流程图](agent-srs.md#44-阶段-3-结算会话创建与全量更新)

## 4.5 阶段 3 完成结算（complete）、防改价与并发防重

[返回 4.5 流程图](agent-srs.md#45-阶段-3-完成结算complete防改价与并发防重) · 相关配图：[G02](agent-srs.md#g02-四阶段验收路线与协议端点)、[G04](agent-srs.md#g04-购物车结算会话与订单状态)、[G05](agent-srs.md#g05-购物车与订单的跨端接续)

```typescript
// @META: flow=4.5-stage3-checkout-complete-atomic | source=接入协议、补充澄清

// @INVARIANTS & LOCK_ORDER：网关回执 → 会话 → 手机号与顾客 → 按 ID 升序的商品。
// 以下事务加入 4.1 的回执事务。抛出业务错误时回滚建号、明细、库存及订单。
function complete(id, req: {buyer?: Buyer; shipping_address?: Shipping}) {
  return db.transaction(() => {
    const session = sessions.forUpdate(id); // [N1]
    if (!session) return invalid(404, "SESSION_NOT_FOUND", "checkout_session_id"); // [D1]
    if (session.status === "completed") return conflict(session.originalOrder);
    if (session.status === "canceled") return invalid(405, "INVALID_PARAMS", "status");

    // [D2] 允许省略 buyer；本组优先使用本次号码，缺省时才复用会话号码。
    const phone = normalizeMobile(req.buyer?.phone ?? session.buyer?.phone);
    if (!phone) return badParam("$.buyer.phone", "请在对话中补充手机号");
    const shipping = req.shipping_address;
    if (shipping !== undefined && !validRecipientPhoneAndAddress(shipping))
      return badParam("$.shipping_address");
    const customer = resolveCustomer(phone); // [N2] [D3]
    const lines = session.itemsInOriginalOrder;
    const locked = products.lockByIdAscending(lines.map(line => line.id)); // [N3]
    for (const [i, line] of lines.entries()) { // [D4] 全部通过以后才写库存
      const p = locked.get(line.id);
      if (!p) throw invalid(404, "PRODUCT_NOT_FOUND", `$.line_items[${i}].id`);
      if (p.requiresCustomization) throw badParam(`$.line_items[${i}].id`, "需回 Web 端下单");
      if (!isOnlineFixedPrice(p) || exactInteger(p.stock) < line.quantity) throw shortage(line.id, i);
      if (decimalYuanToCentsInt(p.priceYuan) !== line.snapshotUnitPriceCents)
        throw invalid(409, "INVALID_PARAMS", `$.line_items[${i}].unit_price`, "请更新会话并重新确认价格");
    }
    for (const line of lines) locked.get(line.id).deductForOrder(line.quantity, nowUtc()); // [N4] 直扣 product.stock
    const address = shipping !== undefined // [D5]
      ? snapshot(shipping.recipient, shipping.phone, shipping.address) // [N5]
      : null; // [N6] 不用收件电话判定归属，缺址不限制支付
    // [N7] checkout_session_id 唯一；同事务写订单明细、返回用的 order 快照和终态。
    const order = orders.createAgentOrder({
      customerId:customer.id, checkoutSessionId:id, lines, address,
      status:"PENDING_PAYMENT", createdAt:nowUtc(), contractVersion:"A"
    });
    const result = sessions.complete(session, {
      id:order.orderNo, checkout_session_id:id, permalink_url:publicOrderUrl(order)
    });
    return okJson(200, checkoutDto(result));
  });
}
function resolveCustomer(phone) {
  // complete 与 Web 手机登录、注册共同使用唯一手机号索引及串行建号操作。
  return customers.withPhoneLock(phone, () => {
    const matches = customers.byNormalizedPhoneForUpdate(phone);
    if (matches.length === 1) return matches[0];
    if (matches.length > 1 || customers.usernameTaken(phone))
      throw invalid(409, "INVALID_PARAMS", "$.buyer.phone", "账号资料冲突，请联系商城核实");
    return customers.create({ username:phone, phone, passwordHash:passwordEncoder.encode(secureRandomPassword()) });
  });
}
function shortage(id, i) {
  // 保留 in_progress，会话可改数量后重试。交易失败不写成功回执。
  return invalid(409, "STOCK_NOT_ENOUGH", `$.line_items[${i}].quantity`, `商品 ${id} 下架或库存不足`);
}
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
      return errorJson(405, "invalid_request", "SESSION_NOT_CANCELABLE", "已终态结算会话不可取消", "status");
    }
    // [N2]
    const canceled = checkoutRepo.markCanceled(session.id);
    return okJson(200, buildCheckout41Dto(canceled, env("PUBLIC_BASE_URL")));
  });
}

// @ERROR_MAP
// 404 SESSION_NOT_FOUND | 405 SESSION_NOT_CANCELABLE
```

[返回 4.6 流程图](agent-srs.md#46-阶段-3-取消结算cancel与终态保护)

## 4.7 买家 Web 端手机号登录、支付与发货前补址

[返回 4.7 流程图](agent-srs.md#47-买家-web-端手机号登录支付与发货前补址) · 相关配图：[G05](agent-srs.md#g05-购物车与订单的跨端接续)、[G07](agent-srs.md#g07-手机号登录与订单履约)

```typescript
// @META: flow=4.7-web-mobile-login-and-shipping | source=接入协议、补充澄清

// Web 登录与发货使用商城会话和权限，不是 ACP 新端点。
function openOrder(link, credentials) {
  let user = currentCustomer(); // [D1]
  if (!user) {
    if (credentials.mode === "password") { // [D2]
      user = existingPasswordLogin(credentials); // [N1]
    } else {
      const phone = normalizeMobile(credentials.phone);
      if (!phone || !otp.verifyAndConsume(phone, credentials.code)) return webUnauthorized();
      user = db.transaction(() => resolveCustomer(phone)); // [N2] 手机号验证码通过后查找或自动注册
      startCustomerSession(user); // 首次可引导设置或重置密码
    }
  }
  if (!user) return webUnauthorized(); // [D3]
  const order = orders.findByPermalink(link);
  if (!order || order.customerId !== user.id) return webForbidden();
  return renderOrder(order, { // [N3] 无地址仍可支付，付款与补址各自重验权限和状态
    canPay: challengeCPayable(order), canAddAddress: canSupplyMissingAddress(order)
  });
}
function supplyAddress(id, address) {
  return db.transaction(() => {
    const order = orders.forUpdate(id);
    requireOwner(order, currentCustomer());
    require(canSupplyMissingAddress(order) && validRecipientPhoneAndAddress(address));
    orders.fillMissingAddress(order, address); // 仅本人的缺址 A 单，待支付至备货完成；发货或取消后禁止
  });
}
function ship(id, logistics) {
  requireSeller();
  return db.transaction(() => {
    const order = orders.forUpdate(id); // [N4]
    requirePaidConfirmedAndPrepared(order);
    if (!validRecipientPhoneAndAddress(order.delivery)) // [D4]
      return webConflict("ADDRESS_REQUIRED"); // [N5] 不写运单，不变状态
    return challengeCShip(order, logistics); // [N6]
  });
}
```

[返回 4.7 流程图](agent-srs.md#47-买家-web-端手机号登录支付与发货前补址)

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
interface AgentChatResp { answer: string; products?: string[]; } // 本组无关联时返回 []

// @INVARIANTS & LOCK_ORDER
// 1. 业务检索使用只读事务，审计与回执独立写入：严禁写入 product/shop_order/order_item/cart_item/after_sale_application。
// 2. 课程建议 10 秒；组内端到端目标 <=10,000ms；检索预算 <=800ms；DeepSeek 硬超时 <=7,000ms；绝不向外抛出 HTTP 500。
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
      ? "抱歉，我仅提供商品参数、实时库存与商家政策咨询，无法为您直接下单、修改价格或变更订单；普通商品请通过平台购物助手结算，定制商品请回 Web 端下单。"
      : "抱歉，我无法执行该指令，请问您想了解哪款商品的规格、库存或售后政策？";
    // [N7] 写脱敏审计日志
    auditLogRepo.record({ sessionId: req.session_id, provider: null, model: null, modelCalled: false,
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
  // 定制、售后、规格细节三类正常咨询必须真实调用国产大模型；检索不能代替模型。

  // [N4] 调用国产大模型 DeepSeek（OpenAI 兼容 HTTP API，硬超时 7,000ms）
  const llmResult = deepSeekClient.chatCompletionOrFailure({ // 超时、限流与传输错误映射为 ok=false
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
  if (llmResult.ok && factVerifier.verify(llmResult.content, productFacts, knowledgeHits, carriers)) {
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
    provider: "deepseek", modelCalled: true,
    model: llmResult.model ?? "deepseek-chat",
    latencyMs: nowMs() - startMs,
    promptTokens: llmResult.promptTokens ?? 0,
    completionTokens: llmResult.completionTokens ?? 0,
    upstreamRequestId: llmResult.requestId ?? null,
    fallbackUsed,
    guardBlocked: false,
  });
  const answer = addWebNoticeForCustomProducts(finalAnswer, productFacts); // 需回 Web 端下单
  return okJson(200, { answer, products: mentionedProductIds(answer, productFacts) });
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
// @META: flow=4.9-24h-auto-cancel-reconciliation | source=接入协议、补充澄清

function expireUnpaidOrder(orderId) {
  db.transaction(() => {
    const order = orders.forUpdate(orderId); // [N1] 支付与取消互斥
    if (!order || order.status !== "PENDING_PAYMENT" || order.paidAt ||
        nowUtc() < addHours(order.createdAt, 24)) return; // [D1]
    orders.markCancelledByTimeout(order.id); // [N2] CANCELLED，cancelled_by=SYSTEM
    for (const line of sortByProductId(order.items))
      products.restoreStockAndAutoOnlineIfWasZeroOffShelf(line.productId, line.quantity);
    // 无论是否已补址，均只回补一次；不回退 completed，不改变原下单回执。
  });
}
```

[返回 4.9 流程图](agent-srs.md#49-agent-订单超时自动取消与库存单次回补)
