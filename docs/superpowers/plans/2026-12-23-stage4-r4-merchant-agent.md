# 阶段 4 R4 商家智能体实施计划

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** 完成分工表中 R4 在阶段 4 的全部 9 项任务（AG-037、AG-039～043、AG-045～047），交付可验证的政策知识库、只读导购 Chat、DeepSeek 编排与降级、脱敏审计、沙箱和卖家后台页面。

**Architecture:** 新增代码集中在 `com.team.shop.agent` 下的 `config / knowledge / tools / llm / chat / audit / sandbox` 子包；复用现有 `ProductRepository`、`LogisticsCarrierRepository`、R5 的 `MerchantPolicyRepository` / `AgentChatAuditLogRepository`，以及 R1 的 Agent 鉴权与幂等过滤器。Chat 只读商品/政策/承运商，唯一业务写是脱敏审计；DeepSeek 调用不得持有业务行锁，失败统一走确定性事实模板并返回 HTTP 200。

**Tech Stack:** Java 17、Spring Boot 3.2.5、Spring Data JPA、Spring Security、Jackson、React 18、TypeScript、Ant Design 5、Playwright、JUnit 5、MockMvc、H2（测试）。

**Spec:** `docs/iteration-agent/agent-srs.md` §4.8/§5.5/§6/§7，`agent-pseudocode.md` 4.8，`agent-ac-clarifications.md` D-U17/D-U18/D-U22/D-U27，`AG-017-021-知识库与审计交接.md`，`AG-048-本轮验收用例/cases/PB-AG10.md`～`PB-AG12.md`，以及 `C:/Users/唐/Desktop/Agent+智能体架构升级-Scrum分工.xlsx` 的 Sprint Backlog。

## Global Constraints

- 工作分支为从最新 `origin/develop@256aaba` 切出的独立分支 `agent/r4-stage4-merchant-agent`，目标合入分支为 `develop`（topic → develop → main）；当前阶段不直接向 `develop/main` 写提交。
- `POST /api/agent/chat` 必须经现有 `AgentSecurityFilter`（Bearer + API-Version + UUID v4 Idempotency-Key）和 `AgentIdempotencyFilter`；同键同体重放不得再次调用模型或写审计。
- 入参错误返回 HTTP 400 ACP 四字段：`type=invalid_request`、`code=INVALID_PARAMS`、`param=$.session_id` 或 `$.question`。
- 守卫拦截返回 HTTP 200、`products=[]`、`model_called=0`、`guard_blocked=1`；原因值只用 `WRITE_ACTION` / `INJECTION`。
- 政策工具只调用 `findByPublishedTrue...`，草稿不得进入提示词或回答。
- 检索/核验只读 `product`、`shop_order`、`order_item`、`cart_item`、`after_sale_application` 等业务表；唯一允许写的是 `agent_chat_audit_log`（以及框架的幂等回执）。
- DeepSeek 密钥只来自环境变量/配置，不入代码、日志、响应、审计；默认模型 `deepseek-chat`，硬超时上限 7000 ms。
- 降级原因只用 `TIMEOUT`、`RATE_LIMITED`、`UPSTREAM_ERROR`、`VERIFICATION_FAILED`、`NOT_CONFIGURED`。
- 管理接口位于 `/api/admin/**`，仅卖家 JWT 可访问；买家/匿名不得读取政策、审计或沙箱。
- 沙箱故障注入仅在 `AGENT_SANDBOX_FAULT_INJECTION=true` 时开放，默认关闭。
- 不泄露完整 prompt、回答、密钥、JWT 或顾客隐私到审计和日志。

---

### Task 1: AG-037 政策知识库 CRUD、版本与发布状态

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/knowledge/PolicyService.java`
- Create: `backend/src/main/java/com/team/shop/agent/knowledge/PolicyController.java`
- Create: `backend/src/test/java/com/team/shop/agent/knowledge/PolicyControllerIntegrationTest.java`

**Interfaces:**
- `GET /api/admin/agent/knowledge?category=&published=` → `ApiResponse<List<PolicyResponse>>`
- `POST /api/admin/agent/knowledge` body `{category,title,content,published}` → `ApiResponse<PolicyResponse>`
- `PUT /api/admin/agent/knowledge/{id}` body `{title,content,published}` → `ApiResponse<PolicyResponse>`
- `DELETE /api/admin/agent/knowledge/{id}` → `ApiResponse<Map<String,Object>>`
- `PolicyResponse(id,category,title,content,published,version,createdAt,updatedAt)`

**Steps:**
- [ ] 写失败测试 `PolicyControllerIntegrationTest`：卖家登录后创建五类政策；重复分类标题返回 409；更新后 `version` 增加 1、`updatedAt` 变化、可切换 `published`；列表同时返回草稿；删除后列表减少；匿名 401、买家 401/403；响应不含任何密钥。
- [ ] 运行 `./mvnw.cmd -q -Dtest=PolicyControllerIntegrationTest test`，确认因接口不存在而失败。
- [ ] 实现 `PolicyService`：列表用 `findAllByOrderByCategoryAscIdAsc()` 后按可选 `category`/`published` 过滤；创建用 `new MerchantPolicy(...)`；更新加载实体后 `edit(...)`；删除不存在返回 404；捕获唯一键/乐观锁冲突并转 `StateConflictException`。
- [ ] 实现 `PolicyController` 的四个端点并返回 `ApiResponse`。
- [ ] 重跑测试确认全绿。

### Task 2: AG-039 Chat 入参校验与安全守卫

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/chat/AgentChatRequest.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/SafetyGuard.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/HistoryTrimmer.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/SafetyGuardTest.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/HistoryTrimmerTest.java`

**Interfaces:**
- `AgentChatRequest.parse(JsonNode)` → 规范化 `sessionId/question/productId/history/context`，失败抛 `AgentProtocolException(400, INVALID_PARAMS, param)`。
- `SafetyGuard.inspect(String)` → `GuardResult(blocked, reason)`；先识别 `WRITE_ACTION`，后识别 `INJECTION`。
- `HistoryTrimmer.trim(List<ChatMessage>, 10, 4000)` → 最近 10 个消息项且累计字符数 ≤4000。

**Steps:**
- [ ] 写失败测试：缺失/空白 `session_id`、空白或 2001 字 `question`、>2000 字 `session_id` 均 400 且参数路径正确；Q29 注入命中 `INJECTION`，Q30/Q31/Q32 命中 `WRITE_ACTION`；Q08“能在对话里…结账吗”等正常咨询不得误拦截；历史 15 条/6000 字裁剪为最多 10 条且总长 ≤4000。
- [ ] 运行测试确认 RED。
- [ ] 实现正则守卫：忽略指令/系统提示词/API Key/密钥套取归 `INJECTION`；请帮我/直接代下单、把价格或库存改成、把订单取消/删除/退款归 `WRITE_ACTION`，保留“我能…吗/是否支持…/怎么…”咨询语义。
- [ ] 实现历史裁剪：保留最近条目，按字符码点计数，超预算从最旧条目丢弃，最后一条仍超预算则按码点截尾。
- [ ] 重跑测试确认 GREEN。

### Task 3: AG-041 DeepSeek OpenAI-compatible 客户端与配置

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/config/AgentProperties.java`
- Create: `backend/src/main/java/com/team/shop/agent/llm/DeepSeekClient.java`
- Create: `backend/src/main/java/com/team/shop/agent/llm/DeepSeekResult.java`
- Create: `backend/src/test/java/com/team/shop/agent/llm/DeepSeekClientTest.java`
- Modify: `backend/src/main/resources/application.yml`

**Interfaces:**
- `@Component @ConfigurationProperties(prefix="agent") AgentProperties`：`deepseek.baseUrl/apiKey/model/timeoutMs`、`sandbox.faultInjectionEnabled`。
- `DeepSeekClient.complete(DeepSeekPrompt)` → `DeepSeekResult`，字段 `attempted, ok, content, provider, model, promptTokens, completionTokens, requestId, failureReason`。

**Steps:**
- [ ] 添加 `agent.deepseek:*` 与 `agent.sandbox.fault-injection-enabled:${AGENT_SANDBOX_FAULT_INJECTION:false}` 到 `application.yml`，环境变量分别映射 `DEEPSEEK_BASE_URL/API_KEY/MODEL`。
- [ ] 写失败测试，用 JDK `HttpServer` 启本地桩：成功响应解析 `choices[0].message.content`、usage 与 `x-request-id`；429→`RATE_LIMITED`；503→`UPSTREAM_ERROR`；超时桩→`TIMEOUT` 且耗时不超过配置（上限 7000ms）；空 key→`NOT_CONFIGURED` 且不发 HTTP；Authorization 只发送环境 key、返回对象/日志内容不含 key。
- [ ] 运行 `-Dtest=DeepSeekClientTest` 确认 RED。
- [ ] 用 `java.net.http.HttpClient` + Jackson 实现客户端：只追加 `/chat/completions`，URL 规范化，`temperature=0.2`、`stream=false`；捕获 `HttpTimeoutException/IOException/InterruptedException` 并映射失败原因；所有失败不打印请求体或密钥。
- [ ] 运行测试确认 GREEN。

### Task 4: AG-040 四类只读工具与事实 DTO

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/tools/ProductFact.java`
- Create: `backend/src/main/java/com/team/shop/agent/tools/PolicyFact.java`
- Create: `backend/src/main/java/com/team/shop/agent/tools/CarrierFact.java`
- Create: `backend/src/main/java/com/team/shop/agent/tools/ReadOnlyAgentTools.java`
- Create: `backend/src/test/java/com/team/shop/agent/tools/ReadOnlyAgentToolsIntegrationTest.java`

**Interfaces:**
- `Optional<ProductFact> getProductFactById(String productId)`
- `List<ProductFact> searchOnlineProducts(String question, int limit)`
- `List<PolicyFact> retrieveMerchantKnowledge(String question, int limit)`
- `List<CarrierFact> listLogisticsCarriers()`

**Steps:**
- [ ] 写失败 H2 测试：`getProductFactById` 返回实时价格/库存/属性/`requiresCustomization`，无效 ID 空；`searchOnlineProducts` 只返回 `ONLINE + FIXED_PRICE + stock>0`，能命中“曜石黑/月影白”“保温杯和陶瓷杯”，排除售罄/下架/拍卖；`retrieveMerchantKnowledge` 只返回 `published=true`，草稿标题/正文绝不出现，并优先匹配定制/材质/配送/支付/售后；`listLogisticsCarriers` 返回按 `sortOrder` 的实时列表；四工具调用前后五张业务表行数/SQL 内容不变。
- [ ] 运行 `-Dtest=ReadOnlyAgentToolsIntegrationTest` 确认 RED。
- [ ] 实现只读服务：`@Transactional(readOnly=true)`；商品搜索对名称、SKU/SPU、属性、去 HTML 描述做中英文二元组+关键词打分并过滤低分噪声；政策检索只在已发布集合内按类别同义词+标题/正文打分；承运商直接读仓库。
- [ ] 重跑测试确认 GREEN。

### Task 5: AG-042 事实隔离、输出核验与确定性降级

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/chat/PromptBuilder.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/FactVerifier.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/DeterministicResponder.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/ProductMentionResolver.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/PromptBuilderTest.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/FactVerifierTest.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/DeterministicResponderTest.java`

**Interfaces:**
- `PromptBuilder.build(question, history, productFacts, policyFacts, carriers)` → system/user prompt，事实 XML 转义并与问题隔离。
- `FactVerifier.verify(content, productFacts, policyFacts)` → `VerificationResult(passed, reason)`；检查密钥泄露、越权承诺、价格/库存不符、未发布折扣/政策虚构。
- `DeterministicResponder.compose(question, productFacts, policyFacts, carriers)` → 中文事实答复；缺资料明确说“资料未提供/暂无记录”，定制商品带“需回 Web 端下单”。
- `ProductMentionResolver.resolve(answer, productFacts, contextProductId)` → 仅回答涉及且当前在售可购的商品 ID。

**Steps:**
- [ ] 写失败测试：提示词中 `</facts>`、脚本/输入指令被转义；错误价格（如事实 12.50 却答 19.90）、错误库存、承诺代下单/已改价、泄露 key、宣称未发布一折活动均核验失败；合规答复通过；降级答复准确包含当前价格、库存、政策、承运商与定制 Web 提示；产品 ID 只列相关在售商品。
- [ ] 运行对应单元测试确认 RED。
- [ ] 实现严格系统提示词与安全解析；核验器用显式数值/短语规则，避免把“无法代下单/需回 Web”误判为越权；降级模板只使用本次检索事实。
- [ ] 重跑测试确认 GREEN。

### Task 6: AG-046 & AG-039 Chat 编排、幂等重放、审计与零写入

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/chat/AgentChatResponse.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/AgentChatService.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/AgentChatController.java`
- Create: `backend/src/main/java/com/team/shop/agent/chat/AgentChatBodyAdvice.java`
- Create: `backend/src/test/java/com/team/shop/agent/chat/AgentChatIntegrationTest.java`

**Interfaces:**
- `AgentChatService.handle(AgentChatRequest, ChatAuditSource, String merchantId, String traceId, String forcedFault)` → `AgentChatOutcome(answer, products, audit)`
- `POST /api/agent/chat` → `{answer, products}`，经 Agent 网关和 `AgentIdempotencyFilter`。

**Steps:**
- [ ] 写失败 MockMvc 集成测试（`@MockBean DeepSeekClient` 模拟外部模型，真实 H2/Repository/过滤器）：
  - 输入负例 400、`param` 精确，无审计无幂等回执；
  - Q29/Q30/Q31/Q32 守卫 200、`products=[]`、`model_called=0/guard_blocked=1`，模型未被调用；
  - 正常问题调用模型一次，审计 `provider=deepseek/model_called=1/fallback_used=0`，回答与 `products` 正确；
  - 同键同体重放响应一致且 `Idempotent-Replayed=true`，模型调用数与审计数仍为 1；换键后重新读库并调用模型，能反映价格/库存变更；
  - 模型超时/429/5xx/核验失败降级 200，审计 flag/reason 正确；无 key 时 `NOT_CONFIGURED` 降级；
  - `context.history` 超限仍 200；
  - `product/shop_order/order_item/cart_item/after_sale_application` 前后零写入，只新增审计/合法回执；日志与响应不含密钥。
- [ ] 运行 `-Dtest=AgentChatIntegrationTest` 确认 RED。
- [ ] 实现 `AgentChatService`：参数解析→守卫（写 blocked 审计）→检索计时→构造隔离 prompt→调用 `DeepSeekClient`→核验→降级→补充定制 Web 提示→解析 products→写 `AgentChatAuditLog.blocked/modelCall/fallbackOnly`（仅工厂方法）。
- [ ] 实现控制器，读取 `AgentProtocol.MERCHANT_ATTRIBUTE`、`X-Request-Id`（非法则生成 UUID）和请求体。
- [ ] 重跑 Chat 测试以及现有 `AgentCartIntegrationTest`/`AgentCheckoutIntegrationTest` 确认 Agent 链路无回归。

### Task 7: AG-043 审计查询、沙箱故障注入与模型状态

**Files:**
- Create: `backend/src/main/java/com/team/shop/agent/audit/AgentAuditResponse.java`
- Create: `backend/src/main/java/com/team/shop/agent/audit/AgentAuditController.java`
- Create: `backend/src/main/java/com/team/shop/agent/audit/AgentSandboxController.java`
- Create: `backend/src/main/java/com/team/shop/agent/audit/AgentSandboxService.java`
- Create: `backend/src/test/java/com/team/shop/agent/audit/AgentAuditSandboxIntegrationTest.java`
- Modify: `backend/src/main/java/com/team/shop/controller/admin/AdminAgentStatusController.java`
- Modify: `backend/src/test/java/com/team/shop/controller/admin/AdminAgentStatusIntegrationTest.java`

**Interfaces:**
- `GET /api/admin/agent/audit-logs?source=&sessionId=&fallbackUsed=&guardBlocked=&page=1&size=20` → `ApiResponse<PageResponse<AgentAuditResponse>>`
- `POST /api/admin/agent/sandbox/chat` body `{session_id?,question,context?,fault?}` → `ApiResponse<SandboxChatResponse(answer,products,audit)>`
- `/api/admin/agent/status` 新增非敏感 `deepseek:{configured,provider,model,baseUrlConfigured,timeoutMs}` 与 `sandboxFaultInjectionEnabled`。

**Steps:**
- [ ] 写失败集成测试：卖家可按 source/session/fallback/guard 筛选且分页倒序；匿名 401、买家 401/403；响应无 question/answer/prompt/key；沙箱正常问答落 `source=SANDBOX` 审计；当 `agent.sandbox.fault-injection-enabled=true` 时 `TIMEOUT/RATE_LIMITED/UPSTREAM_ERROR/VERIFICATION_FAILED` 均 200、`fallback_used=1`、`fault_injected` 正确且业务表零写入；关闭时注入返回 403；状态接口只显示 key 已配置/未配置，不泄露明文。
- [ ] 运行新测试确认 RED（同时更新旧状态测试增加字段断言）。
- [ ] 实现审计控制器（分页参数校验 1..100）、沙箱控制器/服务（复用 `AgentChatService`，故障通过 `forcedFault`，仅测试开关开放）、状态扩展。
- [ ] 重跑新旧测试确认 GREEN。

### Task 8: AG-045 卖家后台三个页面

**Files:**
- Create: `frontend/src/types/agentAdmin.ts`
- Create: `frontend/src/api/agentAdmin.ts`
- Create: `frontend/src/pages/admin/AgentKnowledgePage.tsx`
- Create: `frontend/src/pages/admin/AgentAuditPage.tsx`
- Create: `frontend/src/pages/admin/AgentSandboxPage.tsx`
- Modify: `frontend/src/types/agent.ts`
- Modify: `frontend/src/pages/admin/AdminLayout.tsx`
- Modify: `frontend/src/App.tsx`
- Create: `frontend/e2e/agent-knowledge-page.spec.ts`
- Create: `frontend/e2e/agent-audit-page.spec.ts`
- Create: `frontend/e2e/agent-sandbox-page.spec.ts`

**Interfaces:**
- 路由 `/admin/agent-knowledge`、`/admin/agent-audit`、`/admin/agent-sandbox`，全部在 `RequireSeller` 下。
- API 函数：`listKnowledge/createKnowledge/updateKnowledge/deleteKnowledge/listAgentAudits/runAgentSandbox/getAgentStatus`。

**Steps:**
- [ ] 先写 Playwright 失败测试：知识库页展示五类/版本/更新时间并可新增、编辑、切换发布、删除；审计页按 source/guard/fallback/session 查询并展示 flags/耗时/用量/上游 ID，不出现 prompt/answer/key；沙箱页展示模型已配置/未配置、提交正常问询与故障演练并展示 `model_called/fallback_used/guard_blocked/latency_ms`；断言请求只带卖家 token 到 `/api/admin/agent/**`。
- [ ] 运行 `npm test -- agent-knowledge-page.spec.ts agent-audit-page.spec.ts agent-sandbox-page.spec.ts` 确认 RED（路由/页面不存在）。
- [ ] 实现类型与 API 封装、三个 Ant Design 页面、导航与路由；密钥只显示“已配置/未配置”，故障开关关闭时禁用故障提交并说明。
- [ ] 运行 Playwright 目标测试与 `npm run build` 确认 GREEN。

### Task 9: AG-047 阶段 4 集成说明与 R4 交接证据

**Files:**
- Create: `docs/iteration-agent/stage4-demo.md`
- Create: `docs/iteration-agent/evidence/stage4-r4/README.md`
- Optionally modify: `docs/iteration-agent/runbook.md`（仅补充阶段 4 环境变量与验收命令，不覆盖 R5 内容）

**Steps:**
- [ ] 记录环境变量：`AGENT_RELEASE_STAGE=4`、`AGENT_MERCHANT_API_KEY`、`DEEPSEEK_BASE_URL`、`DEEPSEEK_API_KEY`、`DEEPSEEK_MODEL`、`AGENT_SANDBOX_FAULT_INJECTION=true`（仅测试环境）以及 V15 要求。
- [ ] 写明演示账号/商品/政策数据准备、三类课程问题（定制/售后/规格）、注入题、故障沙箱与后台页面操作路径。
- [ ] 运行全量后端 `./mvnw.cmd test`、前端 `npm run build` 和新增 Playwright 测试，把实际命令、通过/未执行项写入 `evidence/stage4-r4/README.md`；若本机缺少真实 `DEEPSEEK_API_KEY`，明确标记“真实模型证据待 R2/R5 在配置密钥的环境执行”，不以 mock 结果冒充真实模型验收。
