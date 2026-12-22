# AG-012 阶段 1～3 合并核对、契约一致性与安全回归报告

> 执行人 R1（组长/架构师）。前置依赖 `G2通过/AG-009/AG-010/AG-011` 全部合入 `develop` 后，按任务定义做「阶段 1～3 API 合并、契约测试和安全回归修复」。本报告为 R1 统一收口结论，R2 仍按 AG-053/AG-062 独立验收。

## 一、基本信息

| 字段 | 内容 |
| --- | --- |
| 任务 | `AG-012` |
| 候选版本 | `develop@685a1681b02453e978d32e4a05a1fc968d298ba0`（合入 PR #87/#88/#89 之后） |
| 前置依赖 | `G2通过` / `AG-009`（PR #88 前身） / `AG-010`（PR #87） / `AG-011`（PR #89），均已 MERGED |
| 验证命令 | `mvn -B -ntp -f backend/pom.xml test` |
| 结论 | **PASS（0 阻断缺陷，0 生产代码缺陷）** |

## 二、合并核对（「发现、Feed、Cart、Checkout 在同一候选版本贯通」）

| 核对项 | 结果 | 依据 |
| --- | --- | --- |
| `AgentCheckoutService` 五方法齐备 | PASS | `create/update/get/complete/cancel` 均在 `origin/develop` 对应文件 |
| `BusinessTime` / `ChronoUnit` import 无重复 | PASS | 各仅一处，`git show origin/develop:...AgentCheckoutService.java` |
| `AgentCheckoutController` 五端点齐备、javadoc 无过时表述 | PASS | javadoc 已统一为「创建、全量更新、查询（AG-009）、完成（AG-010）与取消（AG-011）」 |
| 阶段 1（`/api/agent/feed`、`/.well-known/acp.json`）、阶段 2（`/carts`）、阶段 3（`/checkout_sessions`）路由共存 | PASS | `AgentProtocol.AGENT_ROOTS` 与三个控制器映射一致 |
| 无合并冲突残留 | PASS | `develop` 头为 merge commit `685a168`，无 `<<<<<<<` 残留 |

## 三、契约一致性（「所有错误和重放头一致」）

新增回归测试 `backend/src/test/java/com/team/shop/agent/AgentStage1to3ContractConsistencyTest.java`（2 用例，走真实控制器 + `AgentSecurityFilter` + `AgentIdempotencyFilter`，不用 Mock 替换业务服务）：

| 用例 | 断言 |
| --- | --- |
| `errorBodyShapeIsUniformAcrossAllThreeStages` | 阶段 1（feed 未带凭据 → 401 `UNAUTHORIZED`）、阶段 2（cart 不存在 → 404 `CART_NOT_FOUND`）、阶段 3（checkout 不存在 → 404 `SESSION_NOT_FOUND`）三处错误体字段集合均为 `{type,code,message,param}`，`type` 恒为 `invalid_request`，且不携带 `order` |
| `idempotentReplayHeaderIsUniformAcrossStages` | `POST /carts` 与 `POST /checkout_sessions` 同键同体重放均返 `201` 并携带 `Idempotent-Replayed: true` |

错误体与重放头均出自同一实现（`AgentErrorResponse` / `AgentExceptionHandler` / `AgentIdempotencyFilter`），本测试以「跨三阶段同一契约」锁定该一致性，防止后续阶段改动破坏前序阶段。

## 四、挑战 C 回归（「支付/物流/售后/超时回归无阻断」）

| 项 | 结果 |
| --- | --- |
| 全量后端测试 | `Tests run: 322, Failures: 0, Errors: 0, Skipped: 0` |
| 其中 Agent 阶段 1～3 契约/网关/安全用例 | 139 用例全绿（`AgentFeedDiscoveryIntegrationTest`、`AgentCartIntegrationTest`、`AgentCartImportIntegrationTest`、`AgentCheckoutIntegrationTest`、`AgentCheckoutCompleteIntegrationTest`、`AgentCheckoutCancelIntegrationTest`、`AgentGatewayIntegrationTest`、`AgentOrderContractRepositoryTest`、`AgentCheckoutIdempotencyRepositoryTest`、`AgentLogRedactionTest` 等） |
| 挑战 C 支付/物流/售后/超时 | 由全量套件覆盖（`shop_order`、`order_logistics`、`after_sale_application`、`payment_*` 相关用例），无阻断 |

## 五、安全回归扫描

| 检查 | 结果 |
| --- | --- |
| 明文密钥/真实手机号/支付信息 | `backend/src/main/java/com/team/shop/agent/` 未检出 |
| 「商户认证失败」文案 | 仅存在于 `AgentSecurityFilter` 的 401 错误体，为鉴权失败提示，非 ACP 成功响应路径，符合预期 |
| 禁止泄露 OTP/JWT 明文 | 契约代码无日志打印密钥/验证码（沿用 `AgentLogRedactionTest` 覆盖） |

## 六、缺陷清单与统一修复

本次合并未发现生产代码缺陷，无需要 R1 统一修复的项。若 R2 在 AG-053/AG-062 独立验收中回派缺陷，将按本任务「R2 交缺陷后由 R1 统一修复」约定归口。
