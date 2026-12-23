# R4 阶段 4 自测与交接证据

> 本目录是 R4 的开发自测与交接材料，不代表 R2 的独立验收或 G4 门禁通过结论。真实模型证据必须由 R2 在配置真实 `DEEPSEEK_API_KEY` 与 MySQL V15 的环境单独归档。

## 1. 分支与基线

- 开发分支：`agent/r4-stage4-merchant-agent`
- 起始基线：`origin/develop@256aaba`
- 合入方向：`agent/r4-stage4-merchant-agent` → `develop`（topic → develop → main）
- 任务范围：`AG-037`、`AG-039`、`AG-040`、`AG-041`、`AG-042`、`AG-043`、`AG-045`、`AG-046`、`AG-047`

## 2. 自动化验证

### 2.1 后端全量 JUnit

执行：

```powershell
cd backend
.\mvnw.cmd -q -Dmaven.repo.local=C:\Users\唐\.m2\repository test
```

实际结果：

- Maven 退出码 `0`
- 61 个测试类，387 项测试
- failures `0`、errors `0`、skipped `0`
- 新增阶段 4 R4 测试 52 项全部通过：
  - `PolicyControllerIntegrationTest` 4
  - `SafetyGuardTest` 5
  - `HistoryTrimmerTest` 4
  - `DeepSeekClientTest` 6
  - `ReadOnlyAgentToolsIntegrationTest` 5
  - `PromptBuilderTest` 2
  - `ProductMentionResolverTest` 3
  - `FactVerifierTest` 8
  - `DeterministicResponderTest` 4
  - `AgentChatIntegrationTest` 6
  - `AgentAuditSandboxIntegrationTest` 4
  - `AgentSandboxDisabledIntegrationTest` 1
- 覆盖验证：政策五类 CRUD/草稿/版本、Chat 400、四类注入/越权拦截、正常模型调用计数、同键重放、换键实时事实、history 裁剪、超时/429/5xx/核验失败降级、多商品“分别”价格/库存错配、五类政策数字与流程核验、审计脱敏、沙箱四类故障（`VERIFICATION_FAILED` 真实调用核验器确认合成错误输出失败）、故障开关默认关闭、五张业务表前后零写入、卖家/买家权限隔离。

### 2.2 前端生产构建

执行：

```powershell
cd frontend
npm run build
```

实际结果：`tsc -b && vite build` 成功，3153 个模块转换完成；仅有既有单包体积大于 500 kB 的 Vite 提示，不阻断构建。

### 2.3 前端 Playwright

最终合并回归：

```powershell
cd frontend
npm test -- agent-config-page.spec.ts agent-knowledge-page.spec.ts agent-audit-page.spec.ts agent-sandbox-page.spec.ts --reporter=line
```

实际结果：`9 passed`（其中配置页 3 项、知识库/审计/沙箱 6 项）。

覆盖验证：知识库列表/新增/编辑/下线/删除；审计日志筛选/分页/只渲染脱敏白名单；沙箱正常问询与 TIMEOUT 故障展示；故障开关关闭时禁用；配置页不回显密钥。

## 3. 本机未执行的独立环境项

当前工作机没有 Docker CLI，也没有配置 `DEEPSEEK_API_KEY`，因此以下项目**未在本次自测中执行，需 R2/R5 在联调环境完成**：

| 项目 | 原因 | 责任方 |
| --- | --- | --- |
| `scripts/seed_agent_demo.py --profile ag048` | 本机无 Docker/MySQL 容器 | R5 提供环境，R2 执行 |
| 真实 DeepSeek 3 类核心问题与 8 类 32 题 | 本机无真实 `DEEPSEEK_API_KEY` | R2 评测并归档 `evidence/stage4-gate/model-report.md` |
| MySQL V15 空库/旧库升级后的真实 Chat 审计落库 | 本机无 Docker/MySQL | R5/R2 |
| 公网 `AGENT_RELEASE_STAGE=4` 平台登记与测试连接 | 需部署环境和课程平台 | R5 部署，R2/项目经理登记 |

本仓库中的 `DeepSeekClientTest` 使用本机 HTTP 桩验证了 DeepSeek 协议、超时、429/5xx、失败归一化和密钥不外泄；`AgentChatIntegrationTest` 使用真实 Spring MVC + H2 + 真实 Agent 鉴权/幂等过滤器，仅将外部模型客户端替换为 Mock。上述结果不能冒充真实模型验收。

## 4. R4 → R2 交接入口

- 运行/演示说明：`docs/iteration-agent/stage4-demo.md`
- 政策管理页：`/admin/agent-knowledge`
- 调用审计页：`/admin/agent-audit`
- 沙箱演练页：`/admin/agent-sandbox`
- 配置状态页（密钥只显示已配置/未配置）：`/admin/agent-config`
- 评测题集：`docs/iteration-agent/AG-048-本轮验收用例/fixtures/chat-eval-32.json`
- R2 独立执行入口：`AG-056`、`AG-057`、`AG-063`
