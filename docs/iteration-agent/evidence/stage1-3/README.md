# AG-012 阶段 1～3 API 合并、契约测试与安全回归证据

> 任务 `AG-012`：阶段 1～3 API 合并、契约测试和安全回归修复。前置依赖 `G2通过/AG-009/AG-010/AG-011` 均已合入 `develop`。

## 目录

| 文件 | 内容 |
| --- | --- |
| [README.md](./README.md) | 本索引 |
| [AG012-contract-regression-report.md](./AG012-contract-regression-report.md) | 合并核对、契约一致性与挑战 C 回归结论 |

## 结论一句话

阶段 1（发现/Feed）、阶段 2（Cart）、阶段 3（Checkout）已在同一候选版本 `develop@685a168` 贯通；错误对象四字段结构与 `Idempotent-Replayed` 重放头跨三阶段一致；全量后端测试 `322/322` 通过，挑战 C 支付/物流/售后/超时回归无阻断。本次合并无生产代码缺陷，仅新增一条跨阶段契约一致性回归测试锁定「错误与重放头一致」。

## 证据要点

- 合并核对：`AgentCheckoutService` 同时含 `create/update/get/complete/cancel`，`BusinessTime`/`ChronoUnit` 各仅一处 import，控制器 javadoc 已统一为五端点表述，无合并冲突残留。
- 契约一致性新增测试：`AgentStage1to3ContractConsistencyTest`（2 用例），走真实控制器与网关过滤链，禁止 Mock 替换业务服务。
- 全量回归：`mvn -B -ntp -f backend/pom.xml test` → `Tests run: 322, Failures: 0, Errors: 0, Skipped: 0`。
- 敏感信息扫描：`backend/src/main/java/com/team/shop/agent/` 未检出明文密钥/真实手机号/支付信息；「商户认证失败」仅为 401 错误文案，非成功响应，不在 ACP 成功路径出现。
