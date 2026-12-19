# ACP 协议错误码、必含提示与禁止项清单

> 依据：`AG-000-公共开发约定.md` §4.2、`agent-srs.md` §5.1.2、`agent-pseudocode.md`、`AgentSecurityFilter.java`、`AgentIdempotencyFilter.java`、`AgentErrorResponse.java`，以及挑战 C 复用回归固定提示（`docs/iterationC/C-030-本轮验收用例/fixed-messages.md`）。
> 未约定固定中文原文的错误场景只断言 `HTTP`、`type`、`code`、`param` 与语义可读，**不编造固定整句**，但**严禁返回笼统的「失败」**。

## 1. ACP 协议错误契约（必须精确匹配）

所有 Agent 端点（`/.well-known/acp.json`、`/api/agent/**`、`/carts/**`、`/checkout_sessions/**`）错误体必须返回四字段 JSON（`ORDER_ALREADY_EXISTS` 额外返回 `order` 对象），**不得**套用 Web `ApiResponse {code, message, data}` 包装。

| 场景 | HTTP | `type` | `code` | `param` | 额外响应头 / 字段 | 来源 |
| --- | ---: | --- | --- | --- | --- | --- |
| Bearer 缺失或错误 | 401 | `invalid_request` | `UNAUTHORIZED` | `$.headers.Authorization` | 无 | AG-000 §4.2 / `AgentSecurityFilter` |
| `API-Version` 缺失或非 `2026-11-19` | 400 | `invalid_request` | `INVALID_PARAMS` | `$.headers.API-Version` | 无 | D-U08 / `AgentSecurityFilter` |
| `POST` 缺 `Idempotency-Key` / 非 UUID v4 / 超 255 字符 | 400 | `invalid_request` | `INVALID_PARAMS` | `$.headers.Idempotency-Key` | 无 | D-U08 / `AgentSecurityFilter` |
| 资源路径超 255 字符 | 400 | `invalid_request` | `INVALID_PARAMS` | `$.path` | 无 | `AgentIdempotencyFilter` |
| 非 `complete` 的同键异体冲突 | 400 | `invalid_request` | `INVALID_PARAMS` | `$.headers.Idempotency-Key` | 无 `Idempotent-Replayed` | D-U09 / `AgentIdempotencyFilter` |
| `complete` 已成功建单后的同键异体 / 异键重复 / 并发败者 / 回执清理后重试 | 409 | `request_not_idempotent` | `ORDER_ALREADY_EXISTS` | 见下方注 1 | 响应头 `Idempotent-Replayed: true` + `order: {id, checkout_session_id, permalink_url}` | D-U30 / `AgentErrorResponse` |
| Feed 分页 `page` / `size` 非法 | 400 | `invalid_request` | `INVALID_PARAMS` | `page` 或 `size` | 无 | D-U14 / 伪代码 4.2 |
| 自由定制商品进入 Cart / Checkout | 400 | `invalid_request` | `INVALID_PARAMS` | `$.line_items[i].id` | `message` 含「需回 Web 端下单」语义 | D-U24 / 伪代码 4.3/4.5 |
| 明细为空 / 重复商品 ID / 数量非正整数 | 400 | `invalid_request` | `INVALID_PARAMS` | `$.line_items` 或 `$.line_items[i].*` | 保留原请求下标 `i` | D-U24 / 伪代码 4.3/4.4 |
| `complete` 缺失有效 `buyer.phone`（本次与会话均无） | 400 | `invalid_request` | `INVALID_PARAMS` | `$.buyer.phone` | 提示补全手机号 | D-U01 / 伪代码 4.5 |
| `complete` 传入但无效的 `shipping_address` | 400 | `invalid_request` | `INVALID_PARAMS` | `$.shipping_address` | 无 | D-U02 / 伪代码 4.5 |
| `chat` 缺失 `session_id` / `question` 空白或超 2000 字 | 400 | `invalid_request` | `INVALID_PARAMS` | `$.session_id` 或 `$.question` | 无 | PB-AG10-AC1 / 伪代码 4.8 |
| 商品不存在 | 404 | `invalid_request` | `PRODUCT_NOT_FOUND` | `$.line_items[i].id` | 无 | SRS §5.1.2 |
| 购物车不存在 / 已取消 / 已过期（非重放） | 404 | `invalid_request` | `CART_NOT_FOUND` | `cart_id` | 无 | D-U16 / SRS §5.1.2 |
| 结算会话不存在 | 404 | `invalid_request` | `SESSION_NOT_FOUND` | `checkout_session_id` | 无 | SRS §5.1.2 |
| 新请求取消 `completed` 或 `canceled` 会话 | 405 | `invalid_request` | `SESSION_NOT_CANCELABLE` | `status` | 订单与库存零变化 | D-U06 / 伪代码 4.6 |
| 终态更新会话，或对 `canceled` 会话执行 `complete` | 405 | `invalid_request` | `INVALID_PARAMS` | `status` | 不套用 `SESSION_NOT_CANCELABLE` | D-U06 / SRS §5.1.2 |
| 下架或库存不足（Cart / Checkout / `complete`） | 409 | `invalid_request` | `STOCK_NOT_ENOUGH` | `$.line_items[i].quantity` | `message` 明确指出商品 ID，按原行下标 `i` | D-U05 / 伪代码 4.5 |
| `complete` 校验单价与会话快照不一致 | 409 | `invalid_request` | `INVALID_PARAMS` | `$.line_items[i].unit_price` | 退回重新更新会话并确认价格 | D-U05 / 伪代码 4.5 |
| 手机号历史重号或手机号用户名被他人占用 | 409 | `invalid_request` | `INVALID_PARAMS` | `$.buyer.phone` | 禁止自动合并或错绑 | D-U01 / D-U03 / 伪代码 4.5 |
| 未处理内部异常 | 500 | `processing_error` | `INTERNAL_ERROR` | — | 禁止暴露堆栈、SQL 或密钥 | SRS §5.1.2 |

> **注 1（待 R1 对齐项）**：当前 `upstream/main` 已合入的 `AgentErrorResponse.orderAlreadyExists()`（网关层同键异体 `complete` 冲突）输出 `param = "$.headers.Idempotency-Key"`；而 `agent-srs.md §5.1.2` / `agent-pseudocode.md 4.1` 示例（会话层已下单/异键重复冲突）写 `param = "checkout_session_id"`。两类路径均必须严格断言 `HTTP 409`、`type = "request_not_idempotent"`、`code = "ORDER_ALREADY_EXISTS"`、`Idempotent-Replayed: true` 与完整 `order.{id, checkout_session_id, permalink_url}`；`param` 差异已在 `review/NOTES.md` 登记待 R1 冻结。

## 2. 必含业务提示与 Web 端固定契约

| 场景 | 必含标识 / 原文 | 依据 |
| --- | --- | --- |
| 定制商品进入 Feed 或被 Chat 推荐 | `description` 或 `attributes`（以及 Chat `answer`）明确包含「需回 Web 端下单」 | PB-AG03-AC3 / PB-AG10-AC3 / 伪代码 4.2、4.8 |
| 幂等成功重放响应头 | `Idempotent-Replayed: true`（首次成功响应不带此头） | PB-AG02-AC2 / `AgentIdempotencyFilter` |
| 缺址订单商家尝试发货（Web 后台） | HTTP `409` + 业务码/标识 `ADDRESS_REQUIRED`，订单保持「备货完成」，无运单生成 | PB-AG09-AC3 / D-U02 / 伪代码 4.7 |
| Chat 拦截 Prompt 注入 / 索取密钥 / 代下单改价 | HTTP `200` 礼貌拒答，`products: []`，`modelCalled=false`，`guardBlocked=true`，业务表零写入 | PB-AG11-AC2 / 伪代码 4.8 |
| 挑战 C 回归固定提示（PB-AG09-AC4 / `REG-C-01`） | 沿用 `docs/iterationC/C-030-本轮验收用例/fixed-messages.md` 全部原文（如「下单成功」「支付失败，请重试」「订单已支付，请勿重复支付」「订单已取消」「订单已有售后申请，不可取消」「订单已完成，不可取消」「订单已开始发货，不可取消」「请先登录」「无权操作该订单」等） | PB-AG09-AC4 / D-U20 |

## 3. 禁止项与已废弃口径（出现即判失败）

1. **禁止使用笼统错误文案**：「失败」（无具体原因或缺少 `type/code/message/param`）。
2. **禁止身份与权限越界**：
   - 将 `buyer`（`id`/`name`/`email`/`phone`）作为鉴权凭证；
   - 使用 `shipping_address.phone`、`buyer.name`、`buyer.email`、`buyer.id` 或持有 `permalink_url` 替代 `buyer.phone` 决定订单归属；
   - 将 Agent 商户 Bearer 写入 Web `SecurityContext` 或当作买家/卖家 JWT；
   - 在代码、数据库（含 `agent_idempotency_record.merchant_id`、`agent_chat_audit_log`）、日志或 HTTP 响应中出现明文 `AGENT_MERCHANT_API_KEY`、`DEEPSEEK_API_KEY`、OTP 明文或完整卡号。
3. **禁止错误架构口径**：
   - 使用 `reserved_stock` 预占库存（`complete` 必须直接原子扣减 `product.stock`）；
   - 新建 ACP 支付/物流/收藏/售后端点，或另建一套独立订单状态机；
   - 用纯规则、纯检索或异常降级模板冒充阶段 4 正常三类问题（定制/售后/规格细节）的真实国产大模型调用。
4. **禁止恢复挑战 C 已废弃文案**：
   - 「支付已取消」
   - 「订单已有售后记录，不可取消」
   - 「商家点击交易完成」
   - 「线下付款」
   - 「当面交付」
