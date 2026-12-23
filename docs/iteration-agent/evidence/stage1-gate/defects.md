# 阶段 1 缺陷回派与复测关闭记录（模板 E）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 E 落盘与更新。初测与复测均在真实后端 + 真实 MySQL 8.0.46 + 真实 Chrome 浏览器中执行（零 Mock），未修改任何队友业务代码。

---

## DEF-AG-001：`AG-038` 卖家后台 `/admin/agent-config` 发现文档探测必败（401 / 404），且 Feed 预览与平台配置状态接口缺失

| 字段 | 内容 |
|---|---|
| **缺陷编号** | `DEF-AG-001` |
| **严重等级** | **Blocker**（初测阻断 `G1` 门禁中 `AG-038` 验收与卖家后台自检闭环） |
| **发现人 / 初测时间** | R2（`YanPeng240607`），`2026-12-21 11:30 CST (UTC+8)` |
| **归属任务与关联用例** | `AG-038`（PR #63）、`AG-020`（PR #65）；关联 `PB-AG01-AC1-POS`、`AG-049`、`AG-060` |
| **初测基准 SHA** | `28eb2c5ae2dcc6ee7e7104a234b289091268a445` |
| **修复 PR / 复测基准 SHA** | PR #68（合并提交 `e2a672e`，由 R5 `Wen5555` 修复）；R2 复测基线 `develop@1e5bdbc50cfed87f24f3e5a82fe3ee0a6f1be1dd`（分支 `agent/stage1-retest`） |
| **回派对象** | R5 / R1（后端）+ R4（前端） |
| **当前状态** | **`CLOSED / VERIFIED`**（R2 于 `2026-12-21 22:01 CST (UTC+8)` 真实环境复测通过并关闭） |

### 1. 初测现象与影响（2026-12-21 11:30 CST）
卖家登录后台并访问 `/admin/agent-config`（「Agent+ 接入配置」页面）时，页面三大核心卡片均无法正常工作：
1. **发现文档探测必然失败**：
   - 在 **Vite 开发代理环境**（`http://127.0.0.1:5173`）下，页面发起 `fetch('/.well-known/acp.json')` 返回 **`HTTP 404 Not Found`**（`frontend/vite.config.ts` 仅代理了 `/api` 和 `/uploads`，未代理 `/.well-known`），页面直接显示红标「`失败`」与红色 Alert「`发现文档读取失败：请求 http://127.0.0.1:5173/.well-known/acp.json 失败：HTTP 404`」。
   - 即使部署在 **Nginx / 直连后端**（`http://127.0.0.1:8080`），由于前端 `fetch('/.well-known/acp.json', { headers: { Accept: 'application/json' } })` **未携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 和 `API-Version: 2026-11-19`**，而后端 `AgentSecurityFilter` 强制要求 `/.well-known/acp.json` 必须校验商户 Bearer Token，请求必然返回 **`HTTP 401 UNAUTHORIZED`**（且按安全要求浏览器前端**严禁**持有或发送 `AGENT_MERCHANT_API_KEY`）。
2. **「Feed JSON 预览」卡片仍为静态占位提示**：页面未调用 PR #64 已合入的后端安全接口 `/api/products/agent-feed`，仅渲染静态蓝色提示「`等待安全的服务端预览接口`」。
3. **「平台登记配置与最近探测」卡片缺少后端接口**：页面“公网基础地址”与“最近探测结果”均硬编码显示占位标签 `<Tag>待 AG-020 状态接口</Tag>` 与 `<Tag>待后端接口</Tag>`，后端缺失对应 admin 状态查询接口。

### 2. 复现步骤与初测实际结果（含 3 处初测文案勘误更正）
1. 启动本地后端（`AGENT_RELEASE_STAGE=1`，监听 `:8080`）与前端（`npm run dev`，监听 `:5173`）。
2. 匿名请求发现文档：
   ```bash
   curl -i -H "Accept: application/json" http://127.0.0.1:8080/.well-known/acp.json
   curl -i -H "Accept: application/json" http://127.0.0.1:5173/.well-known/acp.json
   ```
3. 初测实际结果：
   - 直连后端 `:8080/.well-known/acp.json` 返回 `HTTP 401`（与 [`json/AG038-repro.json`](./json/AG038-repro.json) 原始抓包一致）：
     ```json
     {
       "type": "invalid_request",
       "code": "UNAUTHORIZED",
       "message": "商户认证失败",
       "param": "$.headers.Authorization"
     }
     ```
   - Vite 前端 `:5173/.well-known/acp.json` 返回 `HTTP 404`。
   - `/admin/agent-config` 页面呈现「发现文档读取失败」、Feed 占位 Alert 与两处 `待后端接口` 占位 Tag。
4. **初测问题代码定位**（已同步更正 [`R5-fix-evidence.md`](./R5-fix-evidence.md) §4 指出的 3 处文案勘误）：
   - `frontend/src/pages/admin/AgentConfigPage.tsx:45-48, 111-140`（初测版本）：浏览器匿名 `fetch('/.well-known/acp.json')` 及 Feed / 配置状态占位渲染。
   - `backend/src/main/java/com/team/shop/agent/AgentSecurityFilter.java`（勘误更正：初测文档曾误写为 `com/oxstore/security/AgentSecurityFilter.java`；实际类路径在 `com.team.shop.agent` 包下；协议版本实际为 `2026-11-19`，401 错误体实际为 `type="invalid_request"` / `message="商户认证失败"`）。
   - `frontend/vite.config.ts:10-16`：开发代理仅配置 `/api` 与 `/uploads`。

### 3. 修复落地与 R2 真实环境复测验证（2026-12-21 21:56 ~ 22:01 CST，基线 `develop@1e5bdbc`）
- **修复内容（PR #68，合并提交 `e2a672e`）**：
  - 后端新增 `AdminAgentStatusController`（`GET /api/admin/agent/status`，位于 Web 管理员 JWT 链），服务端构造同一份发现文档并返回脱敏配置与三项实时自检（`MERCHANT_KEY`、`PLATFORM_BASE_URL`、`FEED_ENDPOINT`），不返回商户密钥，不放松 `/.well-known/acp.json` 的 Bearer 校验。
  - 前端 `AgentConfigPage.tsx` 改调带管理员 JWT 的 `GET /api/admin/agent/status` 与公开只读预览 `GET /api/products/agent-feed?page=1&size=3`，移除全部占位标签与匿名 `/.well-known/acp.json` 请求。
- **真实后端 API 复测（MySQL 8.0.46 + Spring Boot `:8080`，见 [`json/retest-api-results.json`](./json/retest-api-results.json)）**：
  - 匿名访问 `GET /api/admin/agent/status` → **`HTTP 401`**（`code=40101`，`请先登录`）。
  - 买家 JWT 访问 `GET /api/admin/agent/status` → **`HTTP 403`**（`code=40301`，`角色无权访问`）。
  - 商户 API Key 访问 `GET /api/admin/agent/status` → **`HTTP 401`**（`code=40101`，双链隔离完好）。
  - 卖家 JWT 访问 `GET /api/admin/agent/status` → **`HTTP 200`**，完整返回 `discoveryUrl`、`publicBaseUrl`、`releaseStage=1`、`merchantId="acp-platform"`、`merchantKeyConfigured=true`、`allChecksPassed=true`、3 项自检全 `ok=true` 及 `discovery` 对象（与带商户 Key 实调 `GET /.well-known/acp.json` 字节级 100% 一致）。
  - `GET /.well-known/acp.json` 匿名与卖家 JWT 调用均仍返回 **`HTTP 401 UNAUTHORIZED`**（未放松商户鉴权）。
  - 脱敏与零副作用：`/api/admin/agent/status` 响应、`/api/products/agent-feed` 响应与后端启动日志均为 **0 泄露**；15 张业务/Agent 表调用前后行数完全不变。
- **真实 Chrome Playwright 浏览器复测（`http://127.0.0.1:5173/admin/agent-config`，见 [`json/retest-ui-results.json`](./json/retest-ui-results.json)）**：
  - HTTP 4xx/5xx：**0**；`console.error`：**0**；`pageerror`：**0**；页面错误 Alert：**0**；占位文案：**0**；DOM 密钥泄露：**0**。
  - 浏览器仅请求 `/api/admin/agent/status`（`200`）与 `/api/products/agent-feed?page=1&size=3`（`200`），**0 次**请求 `/.well-known/*` 或 `/api/agent/*`。
  - 三张卡片完整展示真实发现文档 JSON、前 3 条真实 Feed 商品 JSON（`total=6`）与服务端实时自检结论（绿标「已读取」「已配置」「全部通过」）。
- **复测关闭结论**：**`CLOSED / VERIFIED`**。

### 4. 实测证据索引（初测对比 + 复测关闭）
- 初测复现 JSON：[`json/AG038-repro.json`](./json/AG038-repro.json)、[`json/ui-verification.json`](./json/ui-verification.json)
- 初测缺陷截图：[`screenshots/ag038-agent-config-defect.png`](./screenshots/ag038-agent-config-defect.png)
- 复测 API 证据 JSON：[`json/retest-api-results.json`](./json/retest-api-results.json)
- 复测浏览器断言 JSON：[`json/retest-ui-results.json`](./json/retest-ui-results.json)
- 复测通过截图：[`screenshots/retest-admin-agent-config.png`](./screenshots/retest-admin-agent-config.png)

---

## 二、关联修复复测与非阻塞观察项汇总（2026-12-21 复测记录）

| 编号 / 任务 | 级别 | 复测状态 | 实测现象与结论 | 证据索引 |
|---|---|---|---|---|
| **`AG-036` 并发 SKU 冲突修复**（PR #71） | Major（已修） | **`CLOSED / VERIFIED`** | 单元测试 `ProductServiceImplCatalogTest` 4/4 PASS；真实 MySQL 8.0.46 + Spring Boot 并发 `PATCH /api/admin/products/{id}` 实测：5 轮双卖家并发全部返回 `1×200 + 1×409`（`0×500`），1 轮 8 线程并发返回 `1×200 + 3×409 + 4×400`（`0×500`），MySQL 唯一性严格仅 1 条记录，409 提示明确。 | [`json/retest-api-results.json`](./json/retest-api-results.json) |
| **`OPT-AG-002`**（PR #67，`AG-025`/`AG-048`） | Info（非阻塞） | **`CLOSED / VERIFIED`** | `PB-AG03.md`（1 处）与 `PB-AG04.md`（3 处）已统一为 `/agent`，真实 Chrome 访问 `/agent` 正常渲染全部 6 条夹具商品，`self_review.py` 通过（`PASS_STATIC_REVIEW`）。 | [`json/retest-ui-results.json`](./json/retest-ui-results.json) |
| **`OPT-AG-001`**（PR #67，`AG-025`） | Trivial（非阻塞） | **`OPEN（不阻断 G1）`** | PR #67 仅给第 127 行金色短标签 `需回 Web 端下单` 加了折行样式（`white-space: normal; max-width: 100%`）；实测第 122 行商品属性标签 `customization：支持激光刻字（限12字），需回 Web 端下单`（宽 `344px`）仍为 `white-space: nowrap`，超出 `288px` 卡片右边界 **`+81.4px`**。建议后续 R3 为第 122 行属性 `<Tag>` 及第 114 行外层 `<Space>` 补齐限宽/折行样式。 | [`json/retest-ui-results.json`](./json/retest-ui-results.json)、[`screenshots/retest-agent-feed-page.png`](./screenshots/retest-agent-feed-page.png) |
| **未匹配后端路径返 500 观察**（`/api/admin/agent/config`） | Minor（既有非阻塞） | **`OBSERVED`** | 因 PR #72 仍 OPEN 冲突未合并，`develop@1e5bdbc` 无 `/api/admin/agent/config` 路由；实测请求该不存在路径时，`NoResourceFoundException` 被既有 `GlobalExceptionHandler` 兜底返回 `HTTP 500`（`code=50000`）而非 `404`。属既有全局异常映射行为、非本轮引入回归，建议后续补齐 404 映射；同时建议 R1/R5 协商收口冲突中的 PR #72。 | [`json/retest-api-results.json`](./json/retest-api-results.json) |
