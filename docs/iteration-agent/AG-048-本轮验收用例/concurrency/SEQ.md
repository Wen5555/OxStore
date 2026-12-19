# AG-048 并发与边界时序 SEQ（可运行栅栏）

## 环境（必须）

```bash
cd docs/iteration-agent/AG-048-本轮验收用例
set -a; source runs/.env.local; set +a
python3 scripts/prepare_fixtures.py && source scripts/env_from_fixtures.sh
```

工具：
- 双会话栅栏：`python3 scripts/barrier_runner.py --seq SEQ-AGxx --mode {a_first|b_first|simultaneous} --a-cmd '...' --b-cmd '...'`
- 多线程压测栅栏（10 线程）：`python3 scripts/barrier_runner.py --seq SEQ-AG02 --mode n_way --workers 10 --cmd-template '...'`

全部 SEQ 状态：**待执行**。涉及锁序以 `AG-000 §6` 为准：**幂等回执 → 结算会话 → 手机号/顾客 → 商品 ID 升序**；Chat 外部模型调用严禁持有业务行锁。

---

## SEQ-AG01 同键同体并发首写（幂等唯一键串行 · AG-050）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG02-AC2-CON` |
| 阶段 / 任务 | 阶段 1～3 通用网关 · `AG-004`、`AG-015`、`AG-050` |
| Fixtures | 同一 UUID v4 `Idempotency-Key`，同一商户 `MERCHANT_A`，同一规范化路径 `POST /carts`（或 `POST /checkout_sessions`）与等价 JSON 体（含键顺序不同但语义等价变体） |
| 模式 | `simultaneous`（2 线程）及 `n_way --workers 5` |
| A / B 命令意图 | 同时发送携带同一 `Idempotency-Key` 与同一请求体的 `POST /carts` |
| 合法结果 | 全部返回相同 201 响应体；**恰好 1 次**不带 `Idempotent-Replayed` 头，其余全部带 `Idempotent-Replayed: true`；`agent_idempotency_record` 仅 1 行，业务表（`agent_cart`）仅 1 行，败者业务写入全部回滚 |
| 观察点 | HTTP 状态码、响应体深比较、`Idempotent-Replayed` 计数；MySQL `agent_idempotency_record` 行数与 `merchant_id`（不得存密钥）、`agent_cart` 行数 |

---

## SEQ-AG02 10 线程同会话同键同体 `complete` 压测（高风险 · AG-050）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG08-AC6-CON`（`V24-02`） |
| 阶段 / 任务 | 阶段 3 · `AG-004`、`AG-010`、`AG-050`、`AG-062` |
| Fixtures | 处于 `in_progress` 的 `checkout_session`（含 `P-STD-10 × 2`），10 个线程使用**同一** UUID v4 `Idempotency-Key` 与同一合法请求体（含 `buyer.phone`） |
| 模式 | `n_way --workers 10` |
| 命令意图 | 10 线程栅栏齐发 `POST /checkout_sessions/{id}/complete` |
| 合法结果 | 10 个响应均 `200` 且 `order.{id, checkout_session_id, permalink_url}` 完全一致；恰好 1 次无重放头、9 次含 `Idempotent-Replayed: true`；`shop_order` 中 `checkout_session_id = session.id` 仅 **1** 行；`P-STD-10` 库存恰好减少 2（`stockAfter = stockBefore - 2`）；`agent_checkout_session.status = 'COMPLETED'` |
| 观察点 | 10 份 HTTP 响应汇总 JSON；MySQL `shop_order` / `order_item` / `product.stock` / `agent_checkout_session` / `agent_idempotency_record` |

---

## SEQ-AG03 10 线程同会话异键 `complete` 压测（高风险 · AG-050）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG08-AC5-CON`、`PB-AG08-AC6-CON2`（`V24-02`、`D-U07`、`D-U30`） |
| 阶段 / 任务 | 阶段 3 · `AG-005`、`AG-010`、`AG-015`、`AG-050`、`AG-062` |
| Fixtures | 处于 `in_progress` 的 `checkout_session`（含 `P-LOW-2 × 2`），10 个线程使用 **10 个互不相同**的 UUID v4 `Idempotency-Key` |
| 模式 | `n_way --workers 10` |
| 命令意图 | 10 线程栅栏齐发 `POST /checkout_sessions/{id}/complete`（每个线程独立 `Idempotency-Key`） |
| 合法结果 | **恰好 1 个**返回 `200`（原 `order` 对象）；**其余 9 个**返回 `409`，`type = "request_not_idempotent"`、`code = "ORDER_ALREADY_EXISTS"`、响应头 `Idempotent-Replayed: true`，且 `order` 对象与首次 `200` 深度相等；`shop_order` 仅 **1** 单；`P-LOW-2` 库存仅扣减 1 次（变为 0 并按规则 `AUTO_ZERO` 自动下架）；409 不写入 `agent_idempotency_record` |
| 观察点 | 统计 `200` 次数=1、`409` 次数=9；深比较 10 份 `order`；MySQL `shop_order`、`product.stock`、`agent_idempotency_record` |

---

## SEQ-AG04 同新手机号并发下单 + Web 首次验证码登录并发建号（高风险 · AG-054）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG08-AC6-CON3`、`PB-AG09-AC2-CON`（`V26`、`D-U01`、`D-U03`） |
| 阶段 / 任务 | 阶段 3 · `AG-010`、`AG-016`、`AG-029`、`AG-054`、`AG-055` |
| Fixtures | 全新未注册手机号 `13804809901`；2 个不同 `in_progress` 会话（A、B）分别携带该手机号执行 `complete`；同时或交替发起 Web 端该手机号有效 OTP 登录（C） |
| 模式 | `simultaneous` / `n_way --workers 3` |
| 命令意图 | A：`complete(cs_A, phone=13804809901)`；B：`complete(cs_B, phone=13804809901)`；C：Web `POST /api/auth/otp/login`（实际路径以 AG-016/AG-029 冻结为准） |
| 合法结果 | 三方均成功（无 500 唯一键异常外泄）；`customer` 表中 `phone = '13804809901'` 仅 **1** 条记录、`username = '13804809901'`、`password_hash` 非明文；两笔订单 `customer_id` 完全一致且等于 C 登录的账号 ID |
| 观察点 | `SELECT id, username, phone, LEFT(password_hash, 7) FROM customer WHERE phone='13804809901'`；两笔 `shop_order.customer_id` |

---

## SEQ-AG05 反向多商品并发 `complete` 锁序与防死锁（AG-050 / AG-054）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG08-AC3-CON`（`D-U05`、`AG-000 §6`） |
| 阶段 / 任务 | 阶段 3 · `AG-010`、`AG-018`、`AG-050`、`AG-054` |
| Fixtures | `P-LOW-2`（stock=2）与 `P-STD-10`（stock=10）；会话 A 行顺序 `[P-LOW-2 × 2, P-STD-10 × 1]`，会话 B 行顺序 `[P-STD-10 × 1, P-LOW-2 × 2]` |
| 模式 | `simultaneous`（重复 3 轮） |
| A / B 命令意图 | 同时 `complete` 会话 A 与会话 B |
| 合法结果 | **零 MySQL 死锁**（按商品 ID 升序加锁）；恰好一笔 `200` 成功扣减 `P-LOW-2` 至 0、`P-STD-10` 减 1；另一笔返回 `409 STOCK_NOT_ENOUGH` 且 `param` 指向其请求中 `P-LOW-2` 的**原始行下标**，整单回滚（`P-STD-10` 不被二次扣减），败者会话仍为 `in_progress` |
| 观察点 | HTTP 状态码与 `param`；MySQL `SHOW ENGINE INNODB STATUS` 无死锁记录；`product.stock`、`shop_order`、`agent_checkout_session.status` |

---

## SEQ-AG06 会话 `complete` vs `cancel` 并发竞争（高风险 · AG-054）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG09-AC1-CON`（`V25`、`D-U06`） |
| 阶段 / 任务 | 阶段 3 · `AG-010`、`AG-011`、`AG-054` |
| Fixtures | 单个 `in_progress` 会话（`P-STD-10 × 1`） |
| 模式 | `a_first`、`b_first`、`simultaneous` |
| A / B 命令意图 | A：`POST /checkout_sessions/{id}/complete`；B：`POST /checkout_sessions/{id}/cancel` |
| 合法结果 | **结果 1（A 先成）**：A `200 completed` 建 1 单扣库 1；B `405 invalid_request / SESSION_NOT_CANCELABLE`，订单与库存不变。<br>**结果 2（B 先成）**：B `200 canceled`；A `405 invalid_request / INVALID_PARAMS`（`param=status`），0 单、库存不变。 |
| 观察点 | `agent_checkout_session.status`、`shop_order` 计数、`product.stock` |

---

## SEQ-AG07 买家缺址补录 vs 商家发货竞争（AG-054 / AG-055）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG09-AC3-CON`（`V27`、`D-U02`） |
| 阶段 / 任务 | 阶段 3 · `AG-030`、`AG-031`、`AG-044`、`AG-055` |
| Fixtures | 已支付、已商家确认、已备货完成（`PREPARED`）但**缺收货地址**的 Agent 订单（`contract_version='A'`） |
| 模式 | `a_first`、`b_first`、`simultaneous` |
| A / B 命令意图 | A（买家本人）：Web 补录有效收货地址；B（商家）：`POST /api/admin/orders/{orderId}/actions`（`SHIP`，含 `carrierCode` + `trackingNo`） |
| 合法结果 | **结果 1（B 先锁）**：B 返 `409 ADDRESS_REQUIRED`，订单仍 `PREPARED`，无 `order_logistics` 运单；随后 A 补址成功，再次发货成功。<br>**结果 2（A 先成）**：A 补址固化 `delivery_*` 快照；B 发货成功转 `SHIPPED` 并写运单；若之后再尝试补址必被拒绝。 |
| 观察点 | `shop_order.status`、`shop_order.delivery_*`、`order_logistics` 行数 |

---

## SEQ-AG08 Agent 订单 24h 待支付超时自动取消 vs 线上支付竞争（AG-054 / AG-058）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG08-AC4-CON`、`PB-AG09-AC4-CON`（`V27`、`D-U04`、`REG-C-01`） |
| 阶段 / 任务 | 阶段 3 / 最终回归 · `AG-011`、`AG-054`、`AG-058` |
| Fixtures | 通过 `complete` 创建的 `PENDING_PAYMENT` Agent 订单（`P-LOW-2 × 2`，下单后库存从 2 扣至 0 且 `AUTO_ZERO`）；用测试边界数据脚本设置订单临近 24h 到期（不改正式 24h 常量，沿用 C-046 边界方法） |
| 模式 | `a_first`（23:59:59 支付先成）、`b_first`（满 24h 超时扫描先成）、`simultaneous` |
| A / B 命令意图 | A（买家本人，HTTPS）：`POST /api/me/orders/{orderId}/payments` + `simulate-result SUCCESS`；B：挑战 C 未支付超时扫描任务触发到期取消 |
| 合法结果 | **A 先成**：订单 `PAID`，不再被本次超时取消，库存保持 0；**B 先成**：订单 `CANCELLED`（`cancelled_by='SYSTEM'`），A 支付被拒「订单已取消」，库存仅回补 **1** 次至 2 且因原为 `AUTO_ZERO` 自动恢复 `ONLINE`；两种情况下 `agent_checkout_session.status` 均保持 `COMPLETED` 不回退 |
| 观察点 | `shop_order.status/paid_at/cancelled_by`、`product.stock/status/offline_reason`、`agent_checkout_session.status` |

---

## SEQ-AG09 幂等回执 24h 保留与终态后清理边界（AG-050 / AG-053）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG02-AC3-BND`、`PB-AG08-AC5-BND`（`V23`、`D-U10`） |
| 阶段 / 任务 | 阶段 3 · `AG-004`、`AG-015`、`AG-018`、`AG-050`、`AG-053` |
| Fixtures | `in_progress` 结算会话及其 `agent_idempotency_record`；`completed` 结算会话及其 `agent_idempotency_record` |
| 模式 | 边界步进验证（基于真实 MySQL V11 触发器 `trg_agent_idem_insert` / `trg_agent_session_after_update` / `trg_agent_idem_delete`） |
| 步骤意图 | 1) 创建会话时验证 `expires_at IS NULL`；尝试在会话进行中（即便创建时间模拟超过 24h）删除回执，必须被触发器拒绝，且原键重放仍返回原 201 会话；2) 会话转 `COMPLETED` 后验证 `expires_at = completed_at + 24h`，未到期删除被拒绝；3) 到期清理回执后再次用原键或新键 `complete` 该会话，仍返回 `409 ORDER_ALREADY_EXISTS` 与原订单且不重建单 |
| 观察点 | `agent_idempotency_record.expires_at`、MySQL 触发器错误消息、清理后再次 `complete` 的 HTTP 409 与 `shop_order` 计数 |

---

## SEQ-AG10 Chat 同键同体并发重放 vs 同问异键实时事实刷新（AG-056 / AG-057）

| 项 | 内容 |
| --- | --- |
| 映射用例 | `PB-AG10-AC3-CON`（`V28`、`D-U22`） |
| 阶段 / 任务 | 阶段 4 · `AG-004`、`AG-041`、`AG-046`、`AG-057` |
| Fixtures | 在售商品 `P-STD-10`（初始价 12.50 元 / 库存 10） |
| 模式 | 阶段 A：`simultaneous`（2 线程同键同体问 `P-STD-10` 价格库存）；阶段 B：后台改价为 19.90 元、库存改为 7 后换**新** UUID v4 `Idempotency-Key` 再次提问 |
| 合法结果 | 阶段 A：两次均 200 且答案一致，一次带 `Idempotent-Replayed: true`，`agent_chat_audit_log` 中 `model_called=1` 仅新增 **1** 条（不重复调 DeepSeek）；阶段 B：无重放头，新审计记录 `model_called=1` 且带新上游 `request_id`，回答准确反映最新价格 19.90 元与库存 7 |
| 观察点 | HTTP 头与 `answer`/`products`；MySQL `agent_chat_audit_log` 新增行数与 `upstream_request_id` |

---

## 记录模板

结果 JSON 写入 `runs/SEQ-AGxx-<mode>.json`，配套保存脱敏 HTTP 日志、SQL 前后快照与 `AG048_SUT_SHA`（模板见 `review/evidence-templates.md`）。未跑不标通过。
