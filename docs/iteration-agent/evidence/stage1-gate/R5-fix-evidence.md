# R5 对阶段 1 阻塞项的修复证据（供 R2 复测引用）

> 对应 R2 的 [`gate-record.md`](./gate-record.md) 与 [`defects.md`](./defects.md)。这里只记录 R5 做了什么、怎么验证的、R2 可以怎样复测；
> 通过与否由 R2 判定。不含密钥与口令。

## 1. DEF-AG-001（`/admin/agent-config` 读发现文档必败）

**原因**：页面由浏览器直接请求 `/.well-known/acp.json`。该文档需要商户密钥（浏览器不得持有），所以直连后端 401、Vite 开发代理 404；
Feed 预览和配置状态也只是占位。（R5 在评审 #63 时漏看了这一点。）

**修复**（PR #68，合并提交 `e2a672e`）：

- 后端新增 `GET /api/admin/agent/status`：卖家 JWT、只读。服务端生成同一份发现文档，返回公网地址、阶段、商户标识、
  密钥“是否已配置”和三项实时自检（密钥、`PLATFORM_BASE_URL` 格式、Feed 地址在入口之下）。**不返回密钥**。`/.well-known/acp.json` 的 Bearer 校验没有放松。
- 前端 `AgentConfigPage` 读该接口；Feed JSON 预览读公开接口 `/api/products/agent-feed`（PR #64 引入，响应体与带密钥的 Feed 相同）；去掉占位。

**验证**：

| 验证 | 结果 |
| --- | --- |
| `AdminAgentStatusIntegrationTest`（H2，真实安全链）4 项：匿名与买家被拒；卖家可读且响应不含密钥；`/.well-known/acp.json` 仍需密钥且卖家 JWT 不能代替；只读 | 通过 |
| `agent-config-page.spec.ts` 2 项 Playwright：不请求 `/.well-known/`、不请求 `/api/agent/`、只带卖家 JWT 到 admin 接口；状态接口失败时其他卡片不受影响 | 通过 |
| 本机真实镜像 + MySQL 8.0.46 + 真实 Nginx（`0.1.0-agent-stage1.1`）：卖家登录后读 `/api/admin/agent/status` → `allChecksPassed=true`，三项自检 `MERCHANT_KEY`、`PLATFORM_BASE_URL`、`FEED_ENDPOINT` 全部 true；匿名读该接口 401；公开预览 `/api/products/agent-feed` 200 | 通过 |
| 后端启动日志只写“密钥已配置（值不显示）”，`AgentLogRedactionTest` 在最详细日志级别下验证真实密钥和被猜测的错误密钥都不进入日志 | 通过 |

**R2 复测建议**（沿用 `defects.md` §2 的步骤）：

1. 直接 `curl -i https://oxstore.orionwen.cn/.well-known/acp.json`：仍是 `401`（预期，密钥校验未放松）。
2. 卖家登录后访问 `/admin/agent-config`：三个卡片都应有真实内容——发现地址与 Feed 地址、Feed JSON 预览、公网地址与自检结论；没有“待后端接口”占位。
3. 浏览器网络面板不应出现 `Authorization: Bearer <商户密钥>`，也不应出现对 `/.well-known/acp.json` 的请求。

## 2. E-01 公网可信 CA HTTPS 部署与探测

- 站点：`https://oxstore.orionwen.cn`（阿里云杭州，Let’s Encrypt，有效期到 2027-03-01，80 端口 308 跳转 443）。
- 版本：`0.1.0-agent-stage1.1`，源码 `develop` `e2a672e`。升级方式、演练、备份与回滚见 [`../../runbook.md`](../../runbook.md)。
- 升级结果：V10、V11、V12 依次成功；备份可恢复；订单合同版本（7 张 B、2 张 C）和 14 个商品不变；升级后的结构与新建库完全一致。
- 公网探测（在服务器上对公网域名运行，密钥来自服务器 `.env`，不打印）：

```text
PASS 入口为 https
PASS 发现文档无密钥 -> 401 JSON（已分流到后端）
PASS /carts 已分流到后端（JSON，不是前端页面）
PASS /checkout_sessions 已分流到后端（JSON，不是前端页面）
PASS 发现文档（带密钥）-> 200 JSON
PASS 协议名 acp 且支持 2026-11-19
PASS product_feed 为本入口下的 /api/agent/feed
PASS 所有已开放端点都在 PLATFORM_BASE_URL 之下
PASS 错误密钥 -> 401
PASS 缺 API-Version -> 400
PASS Feed（带密钥）-> 200 且含 products/total/page/size
PASS 图片地址为 https 且在入口之下
PASS 图片可公开读取（无需登录）
全部通过
```

- 抽查：首页 200 `text/html`；`/api/products?page=1&size=3` 200 JSON；`/me/cart` 200（前端页面）；`/.well-known/acp.json`、`/carts` 无密钥 401 JSON；`http://` 跳转 `https://`；同机 `orionwen.cn` 仍 200。
- 一条商品的 Feed 示例：`id=1, sku=OX-00000001, price=429900（分）, stock=12, images=[https://oxstore.orionwen.cn/api/images/….png], created_at=2026-12-01T15:40:54Z`。

**R2 复测**：`AGENT_MERCHANT_API_KEY=<由配置经理安全交付> python scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn`（不加 `--insecure`）。

## 3. E-03 Nginx 路由与重启、备份恢复

- `scripts/check_nginx_routes.sh` 由 CI（`docker-check`）真实启动两份 Nginx 配置并断言：`/.well-known/acp.json`、`/api/agent/…`、`/carts…`、`/checkout_sessions…`、`/api/…` 进后端，`/`、`/me/cart`、`/products/1`、`/cartsfoo`、`/checkout_sessionsx`、`/.well-known/other` 走前端页面；三种入口共 42 条，全部通过（PR #65 的 CI 日志）。
- 升级、重启、备份恢复演练（空库、挑战 C 完整数据升级、全服务重启、备份销毁后恢复、重复迁移）见 [`../ag-019/README.md`](../ag-019/README.md)。
- MySQL 8.0.46 上 `verify_agent_v10/v11/v12/v13_database.py` 分别 24/24、56/56、47/47、55/55；AG-018 专项（并发、事务、不变量）见 [`../ag-018/README.md`](../ag-018/README.md)。

## 4. 对 R2 缺陷单的几处勘误（不影响结论，建议更正）

`defects.md` 的原始证据 JSON 是真实的，但文字里有几处与代码不符：

| 缺陷单写的 | 实际 |
| --- | --- |
| 后端文件 `backend/src/main/java/com/oxstore/security/AgentSecurityFilter.java:39-51` | `backend/src/main/java/com/team/shop/agent/AgentSecurityFilter.java` |
| `API-Version: 2026-01-30` | `2026-11-19` |
| 401 的 `message` 为 `Missing or invalid Authorization Bearer token`，`type` 为 `invalid_request_error` | `商户认证失败`，`type` 为 `invalid_request`（与同文件里 `AG038-repro.json` 的实测一致） |

## 5. 自 R2 记录以来 R5 还修了

- 两位卖家同时保存同一 SKU 时，后到者得到 `409` 而不是 `500`（MySQL 8.0.46 上 8 个连接并发保存同一 SKU，恰好 1 个成功）。
- 阶段 1 评审遗留的 #63 问题（Nginx 不转发发现文档）已由 PR #65 修复。
