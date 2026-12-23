# AG-009：Checkout Session 后端交接（创建 / 全量更新 / 查询）

范围：按 `agent-srs.md` §5.4 / §4.4、`AG-000` §4.3 与 AG-015（V11）实现阶段 3 结算会话三端点。`complete` 与 `cancel` 分别归 AG-010、AG-011，不在本任务内。PR 合入 `develop`。

复用 V11 `agent_checkout_session`，无新增迁移。创建和更新只读商品：把每行 `unit_price` 固化成权威价格快照，不扣、不预占库存；只有 `complete` 才原子扣减 `product.stock`。

## 接口契约

| 方法与路径 | 成功码 | 行为 |
|---|---|---|
| `POST /checkout_sessions` | 201 | 创建会话，`line_items` 非空，返回 `in_progress` |
| `POST /checkout_sessions/{id}` | 200 | 全量替换明细；`buyer` 按字段合并，未传字段沿用会话值 |
| `GET /checkout_sessions/{id}` | 200 | 返回权威快照（固化单价，不实时改价） |

三个端点均需商户 Bearer 与 `API-Version: 2026-11-19`；两个 POST 需 UUID v4 `Idempotency-Key`（由 `AgentIdempotencyFilter` 统一回执/重放/冲突，回执关联会话，保留至会话终态后 24h）。

请求体：

```json
{"line_items":[{"id":"1","quantity":2}],"buyer":{"phone":"13800000000"}}
```

- 商品行仅接受 `id`、`quantity`；ID 为正整数数字或十进制字符串，quantity 为 JSON 正整数。拒绝空明细、重复 ID、非正整数数量。
- `buyer` 的 id/name/email/phone 均为可选字符串；创建省略为 `{}`，更新按字段合并。
- 成功响应字段固定为 `id/status/currency/line_items/totals/messages/links`：每行 `{id,name,quantity,unit_price,line_total}`（金额整数分），`totals` 为 `[{label:"subtotal",amount}]`。`links` 按接入协议 4.1 返回数组 `[{rel,href}]`：始终含 `self`，进行中的会话另含 `complete`（该接口由 AG-010 提供，在它合并前调用会得到 404）；地址以 `agent.public-base-url` 开头。`messages` 暂返回空数组。合计超出 64 位整数时返回 `400 INVALID_PARAMS`（`$.line_items`）。
- `buyer` 不写入响应（SRS §5.4.1 字段清单不含 buyer），仅内部保存供 `complete` 判定归属。

## 错误码

| 场景 | HTTP / code | param |
|---|---|---|
| 会话不存在（GET/POST） | 404 `SESSION_NOT_FOUND` | `checkout_session_id` |
| 终态（completed/canceled）会话更新 | 405 `INVALID_PARAMS` | `status`（不套用 SESSION_NOT_CANCELABLE） |
| 明细为空 / 重复 ID / 数量非正整数 / 多余字段 / 非法 buyer | 400 `INVALID_PARAMS` | `$.line_items[i].*` 或 `$.buyer.*` |
| 自由定制商品 | 400 `INVALID_PARAMS` | `$.line_items[i].id`（需回 Web 端下单） |
| 商品不存在 | 404 `PRODUCT_NOT_FOUND` | `$.line_items[i].id` |
| 拍卖 / 下架 / 库存不足 | 409 `STOCK_NOT_ENOUGH` | `$.line_items[i].quantity` |

失败更新保留原会话明细不变。V11 触发器 `trg_agent_session_update` 保证终态不可改。

## 锁与事务

- 更新用 `FOR UPDATE` 锁会话行（AG-000 §6：回执 → 会话 → 商品），再只读校验商品；不锁商品。
- 创建/更新不写 `shop_order`、不扣库存、不写 Web 购物车。

## 验证

```text
mvn -B -ntp -f backend/pom.xml test -Dtest=AgentCheckoutIntegrationTest
```

`AgentCheckoutIntegrationTest` 共 9 用例：权威快照与库存不变、全量替换与 buyer 合并、非法请求保留原会话、商品错误码与行下标、404、终态 405、幂等重放/冲突、鉴权/版本/幂等头、商户隔离。R2 仍按 AG-053、AG-062 独立验收。

## 买家页面的只读接口（AG-028，2026-12-22 确认的访问方案）

`GET /api/checkout-previews/{id}`：公开、只读、`Cache-Control: no-store`，Web 包装 `{code:0,message,data}`。

```json
{"id":"cs_…","status":"in_progress","currency":"CNY",
 "line_items":[{"id":"1","name":"…","quantity":2,"unit_price":1250,"line_total":2500}],
 "totals":[{"label":"subtotal","amount":2500}]}
```

- 金额是整数“分”，数量是整数（与 ACP 一致，不是字符串）。`status` 为 `in_progress`、`completed`、`canceled`。
- 不返回买家资料、地址、订单号和 ACP 链接；会话不存在或属于其他商户返回 404 `SESSION_NOT_FOUND`。
- 页面只查看和轮询。修改、完成、取消只能走 ACP 接口（需商户密钥），浏览器不做。
- `completed` 时页面引导买家登录查看订单，订单权限走现有的本人校验。
- 会话响应的 `links` 增加 `{"rel":"continue","href":"<公网地址>/agent/checkout/{id}"}`，即页面地址（页面随 AG-028 合并后可用）。
- 拿到链接的人能看到买了什么和价格；会话编号为随机 UUID。
