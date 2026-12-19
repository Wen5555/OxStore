# AG-048 审阅说明与组仓现状待确认项（NOTES）

## 1. 目录纪律

- `review/evidence/` 初始为空（仅 `.gitkeep`），供后续 R2 执行任务（`AG-049`～`AG-063`）按阶段落盘证据。
- 严禁复制 `docs/iterationB/B-030-本轮验收用例/review/` 或 `docs/iterationC/C-030-本轮验收用例/review/` 的历史截图、日志或结果文件。
- 静态自审通过（`review/self-review.json` 中 `result: "PASS_STATIC_REVIEW"`）**不等于**业务验收通过；未执行用例一律保持 `待执行`。

## 2. 基于组仓 `upstream/main@1d66b72` 的代码核对与待确认点

编制 `AG-048` 时已逐一核对组仓 `upstream/main` 已合入的 PR #53～#59（`AG-000`、`AG-001`、`AG-013`、`AG-015`、`AG-003/004/005`、`AG-024`），以下 **5 项差异/未决项**需在对应阶段开发或评审时由 R1/R4/R5 明确冻结，R2 验收时将按最终冻结契约执行：

1. **`shop_order.contract_version = 'A'` 尚未扩展到 V9 约束与触发器（高风险，影响阶段 3 `AG-010`/`AG-016`）**
   - 事实：`V11__agent_idempotency_checkout.sql` 第 19–20 行已明示：`V9`'s `chk_shop_order_*` constraints and `trg_shop_order_guard` only know `B` and `C`, so an Agent order (`contract_version = 'A'`) cannot be inserted until that is extended.
   - 影响：阶段 3 开始前必须在 `AG-016` 或专项迁移 PR 中扩展 V9 的 `chk_shop_order_contract/cancel/delivery/paid`、`trg_shop_order_guard`、`trg_payment_success_insert`、`trg_refund_record_insert`、`trg_after_sale_insert`，使 `A` 单支持缺址支付且在进入 `SHIPPED`/`COMPLETED` 时强制有效地址快照，同时零回归 B/C 订单。
2. **`409 ORDER_ALREADY_EXISTS` 的 `param` 字段在网关代码与 SRS 示例存在两处取值（需 R1 确认）**
   - 事实：`AgentErrorResponse.orderAlreadyExists()`（`backend/src/main/java/com/team/shop/agent/AgentErrorResponse.java:19`）写死 `param = "$.headers.Idempotency-Key"`（覆盖网关层同键异体 `complete` 冲突）；而 `agent-srs.md §5.1.2` 与 `agent-pseudocode.md 4.1` 示例写 `param = "checkout_session_id"`（覆盖会话层已下单/异键重复冲突）。
   - 影响：建议明确区分或统一二者（例如：同键异体走 `$.headers.Idempotency-Key`，异键重复/已下单会话走 `checkout_session_id`，或全统一为 `checkout_session_id`），在 `AG-010` PR 中写入契约说明并同步更新 `fixed-messages.md`。
3. **V11 实际表结构用 `agent_checkout_session.lines_json` 替代 `agent_checkout_session_item` 独立表**
   - 事实：`agent-srs.md §5.6` 曾列举 `agent_checkout_session_item`；已合入的 `V11__agent_idempotency_checkout.sql` 实际将行明细与单价快照（分）按原序存在 `agent_checkout_session.lines_json`（JSON 数组）。
   - 影响：本目录所有阶段 3 DB 断言 SQL 已按 V11 真实表结构 `agent_checkout_session.lines_json` 编写；如后续无拆分计划，建议在 `AG-023` 数据库字典中注明以 V11 为准。
4. **`/.well-known/acp.json` 的 Bearer / `API-Version` 校验行为（已由代码确认）**
   - 事实：`SecurityConfig.java:66` 与 `AgentSecurityFilter.java:36` 已对 `/.well-known/acp.json` 统一要求 `Authorization: Bearer <merchant-key>` 与 `API-Version: 2026-11-19`，与 `PB-AG01-AC2`（「本组与发现文档也共用」）一致。
   - 影响：阶段 1 平台测试连接（`AG-060`）需确认课程平台探测 `/.well-known/acp.json` 时是否携带商户 Bearer 与 `API-Version`；若平台匿名访问发现文档，需由项目经理走 `AG-000 §1` 裁决流程后再调整，不得静默绕过。
5. **阶段 2/3/4 新增 Web 路径与表名待对应阶段 PR 冻结**
   - 事实：受四阶段顺序门禁约束，目前 `upstream/main` 尚未实现阶段 1 `AG-002`/`AG-006` 控制器、阶段 2 `AG-014`（`agent_cart`）、阶段 3 `AG-016`/`AG-029`（Web 手机号验证码登录端点与补址端点）、阶段 4 `AG-017`（`agent_merchant_knowledge` / `agent_chat_audit_log`）。
   - 影响：用例中对尚未冻结的 Web 增量端点（OTP 发送/登录、缺址补录、ACP Cart 导入 Web 购物车）均已显式标注「待对应任务（`AG-008`/`AG-016`/`AG-029`/`AG-030`）冻结实际路由后二次对齐」，断言语义与 DB 不变量保持不变。
