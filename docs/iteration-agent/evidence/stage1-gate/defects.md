# 阶段 1 缺陷回派单（模板 E）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 E 正式落盘。本轮未修改任何队友业务代码，全部缺陷均通过真实后端 + 真实 MySQL 8 + 真实 Chrome 浏览器复现并附原始证据。

---

## DEF-AG-001：`AG-038` 卖家后台 `/admin/agent-config` 发现文档探测必败（401 / 404），且 Feed 预览与平台配置状态接口缺失

| 字段 | 内容 |
|---|---|
| **缺陷编号** | `DEF-AG-001` |
| **严重等级** | **Blocker**（阻断 `G1` 门禁中 `AG-038` 验收与卖家后台自检闭环） |
| **发现人 / 时间** | R2（`YanPeng240607`），`2026-12-21 11:30 CST (UTC+8)` |
| **归属任务与关联用例** | `AG-038`（PR #63）、`AG-020`（PR #65）；关联 `PB-AG01-AC1-POS`、`AG-049`、`AG-060` |
| **被测基准 SHA** | `28eb2c5ae2dcc6ee7e7104a234b289091268a445` |
| **建议回派对象** | **R5 / R1（后端）** + **R4（前端）** 协同修复 |
| **状态** | `OPEN`（待修复并重测） |

### 1. 现象与影响
卖家登录后台并访问 `/admin/agent-config`（「Agent+ 接入配置」页面）时，页面三大核心卡片均无法正常工作：
1. **发现文档探测必然失败**：
   - 在 **Vite 开发代理环境**（`http://127.0.0.1:5173`）下，页面发起 `fetch('/.well-known/acp.json')` 返回 **`HTTP 404 Not Found`**（`frontend/vite.config.ts` 仅代理了 `/api` 和 `/uploads`，未代理 `/.well-known`），页面直接显示红标「`失败`」与红色 Alert「`发现文档读取失败：请求 http://127.0.0.1:5173/.well-known/acp.json 失败：HTTP 404`」。
   - 即使部署在 **Nginx / 直连后端**（`http://127.0.0.1:8080`），由于前端 `fetch('/.well-known/acp.json', { headers: { Accept: 'application/json' } })` **未携带 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>` 和 `API-Version: 2026-01-30`**，而后端 `AgentSecurityFilter` 强制要求 `/.well-known/acp.json` 必须校验商户 Bearer Token，请求必然返回 **`HTTP 401 UNAUTHORIZED`**（且按安全要求浏览器前端**严禁**持有或发送 `AGENT_MERCHANT_API_KEY`）。
2. **「Feed JSON 预览」卡片仍为静态占位提示**：页面未调用 PR #64 已合入的后端安全接口 `/api/products/agent-feed`，仅渲染静态蓝色提示「`等待安全的服务端预览接口`」。
3. **「平台登记配置与最近探测」卡片缺少后端接口**：页面“公网基础地址”与“最近探测结果”均硬编码显示占位标签 `<Tag>待 AG-020 状态接口</Tag>` 与 `<Tag>待后端接口</Tag>`，后端目前不存在对应的 `/api/admin/agent/...` 状态或发现文档代理接口。

### 2. 精确复现步骤
1. 启动本地后端（`AGENT_RELEASE_STAGE=1`，监听 `:8080`）与前端（`npm run dev`，监听 `:5173`）。
2. 直接复现匿名发现文档请求：
   ```bash
   curl -i -H "Accept: application/json" http://127.0.0.1:8080/.well-known/acp.json
   curl -i -H "Accept: application/json" http://127.0.0.1:5173/.well-known/acp.json
   ```
3. 使用卖家管理员账号登录前端，在顶部导航栏点击「`Agent+ 接入`」（跳转 `/admin/agent-config`），观察三个卡片渲染状态与 Network 面板。

### 3. 实际结果 vs 预期结果
- **实际结果**：
  - 直连后端 `:8080/.well-known/acp.json` 返回 `HTTP 401`：
    ```json
    {
      "type": "invalid_request_error",
      "code": "UNAUTHORIZED",
      "message": "Missing or invalid Authorization Bearer token",
      "param": "$.headers.Authorization"
    }
    ```
  - Vite 前端 `:5173/.well-known/acp.json` 返回 `HTTP 404`。
  - `/admin/agent-config` 页面呈现「发现文档读取失败」、Feed 占位 Alert 与两处 `待后端接口` 占位 Tag。
- **预期结果**：
  - 在严守「浏览器绝不持有/明文暴露 `AGENT_MERCHANT_API_KEY`」的前提下，卖家管理员登录 `/admin/agent-config` 后，应通过带管理员 JWT 鉴权的后端接口（如 `GET /api/admin/agent/config` 或 `/api/admin/agent/discovery`）安全获取：① 发现文档内容与探测状态（成功）、② 当前服务端 `PLATFORM_BASE_URL` / 发布阶段 `stage` / 密钥已配置状态（脱敏）、③ 真实的 Agent Feed JSON 预览（复用 `/api/products/agent-feed` 或同类管理员预览接口）。

### 4. 问题代码定位
- `frontend/src/pages/admin/AgentConfigPage.tsx:45-48`：浏览器端直接 `fetch('/.well-known/acp.json', { headers: { Accept: 'application/json' } })`（无 Bearer，无 `API-Version`）。
- `frontend/src/pages/admin/AgentConfigPage.tsx:111-140`：Feed 预览卡片为静态占位 Alert；公网基础地址与最近探测结果为静态 `<Tag>待 AG-020 状态接口</Tag>` / `<Tag>待后端接口</Tag>`。
- `backend/src/main/java/com/oxstore/security/AgentSecurityFilter.java:39-51`：`/.well-known/acp.json` 处于 Agent 安全链中，强制校验 `Authorization: Bearer <AGENT_MERCHANT_API_KEY>`（符合 `PB-AG01-AC2-AUTH` 契约，**不应放松匿名访问**）。
- `frontend/vite.config.ts:10-16`：开发代理仅配置了 `/api` 和 `/uploads`，未配置 `/.well-known`（仅作开发态补充说明；根本方案仍是后端提供带管理员 JWT 鉴权的 `/api/admin/agent/...` 接口）。

### 5. 建议修复方案
1. **后端（R1 / R5，保持 `/.well-known/acp.json` Bearer 鉴权不变）**：新增管理员 JWT 鉴权的只读接口（例如 `GET /api/admin/agent/status` 或 `GET /api/admin/agent/config`），服务端内部组装并返回：
   - 脱敏配置状态：`publicBaseUrl`、`releaseStage`、`merchantKeyConfigured: true/false`（绝不返回明文密钥）；
   - 当前 `acp.json` 发现文档结构与服务端自检探测结果/时间戳。
2. **前端（R4）**：
   - 将 `AgentConfigPage.tsx` 改为通过带管理员 JWT 的 `apiClient` 调用上述 `/api/admin/agent/...` 接口展示发现文档、公网基础地址与探测状态；
   - 将「Feed JSON 预览」卡片接入已有接口 `/api/products/agent-feed`（分页预览真实 JSON，不暴露商户密钥）。

### 6. 实测证据索引
- 接口复现 JSON：[`json/AG038-repro.json`](./json/AG038-repro.json)
- 浏览器自动化断言 JSON：[`json/ui-verification.json`](./json/ui-verification.json)
- 真实浏览器截图：[`screenshots/ag038-agent-config-defect.png`](./screenshots/ag038-agent-config-defect.png)
