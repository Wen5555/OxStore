# AG-035 买家端自测、交接截图与页面证据索引（R3）

> 任务：`AG-035`（PB-AG04～09，前端，R3，5h，复核人 R2，依赖 AG-033 / AG-034）。
> 执行日期：2026-12-23。分支：`agent/ag-034-buyer-security`（代码基线 `096d365`，本索引随本分支提交）。
> 口径：本目录只做**失败态**页面证据（Mock 路由）与索引；成功态真实服务证据在 `../ag-033/`，页面状态证据在 `../ag-032/`，隐私专项在 `ag-034` 的 Playwright 用例。
> R2 不把本自测当独立验收；证据绑定同一候选版本（见下文 SHA 与环境）。

## 1. 环境与版本

| 项 | 值 |
| --- | --- |
| 代码基线 | 分支 `agent/ag-034-buyer-security`，`096d365`（AG-034 提交）；AG-033/AG-035 随本分支后续提交 |
| 前端 | React 18 + Vite 5 + antd 5，TypeScript；`npx tsc -b` 通过 |
| 真实后端 | 本分支打包 JAR（8081）、MySQL 8.0.46 隔离容器（3310）、Vite 4174 代理，`AGENT_RELEASE_STAGE=3` |
| 浏览器 | Playwright 1.63 + Chrome（`channel: chrome`） |
| 时间 | 2026-12-23（本地时区 +08:00） |

## 2. 证据矩阵（PB-AG04～09，成功 + 失败）

| 需求 | 成功证据 | 失败证据 |
| --- | --- | --- |
| **PB-AG04** 商品 Feed 分页同步 | 真实：[`../ag-033/screenshots/01-agent-feed.png`](../ag-033/screenshots/01-agent-feed.png) + [`../ag-033/network/real-api-chain.json`](../ag-033/network/real-api-chain.json)；Mock 状态：[`../ag-032/screenshots/01-feed-loading.png`](../ag-032/screenshots/01-feed-loading.png) 等 10 张 | Mock：[`screenshots/pb-ag04-failure-feed-error.png`](screenshots/pb-ag04-failure-feed-error.png)（Feed 接口 500，展示「商品 Feed 加载失败」与重试）；Mock 状态：[`../ag-032/screenshots/03-feed-error-retry.png`](../ag-032/screenshots/03-feed-error-retry.png) |
| **PB-AG05** 购物车生命周期 | 真实：[`../ag-033/screenshots/02-agent-cart.png`](../ag-033/screenshots/02-agent-cart.png)（真实 `cart_…` 与估价） | Mock：[`screenshots/pb-ag05-failure-cart-gone.png`](screenshots/pb-ag05-failure-cart-gone.png)（404 已取消/过期 →「购物车已失效」）；[`../ag-032/screenshots/04-cart-expired.png`](../ag-032/screenshots/04-cart-expired.png) |
| **PB-AG06** Web 购物车接续（可选） | **真实**：[`../ag-033/screenshots/07-cart-import-success.png`](../ag-033/screenshots/07-cart-import-success.png) + [`../ag-033/network/cart-import.json`](../ag-033/network/cart-import.json)（`POST /api/cart-previews/{id}/import` 200、跳 `/me/cart`）；Mock：[`../ag-032/screenshots/05-cart-import-replay-hint.png`](../ag-032/screenshots/05-cart-import-replay-hint.png) | **真实**：[`../ag-033/screenshots/08-cart-import-requires-login.png`](../ag-033/screenshots/08-cart-import-requires-login.png)（未登录只跳登录页）；Mock：[`screenshots/pb-ag06-failure-import-requires-login.png`](screenshots/pb-ag06-failure-import-requires-login.png) |
| **PB-AG07** 权威结算会话 | 真实：[`../ag-033/screenshots/03-agent-checkout-in-progress.png`](../ag-033/screenshots/03-agent-checkout-in-progress.png)、[`../ag-033/screenshots/04-agent-checkout-completed.png`](../ag-033/screenshots/04-agent-checkout-completed.png)；Mock：[`../ag-032/screenshots/06-checkout-in-progress.png`](../ag-032/screenshots/06-checkout-in-progress.png)、[`07-checkout-completed.png`](../ag-032/screenshots/07-checkout-completed.png) | Mock：[`screenshots/pb-ag07-failure-checkout-missing.png`](screenshots/pb-ag07-failure-checkout-missing.png)（会话不存在 →「结算会话读取失败」+ 重试） |
| **PB-AG08** 手机号归属与原子下单 | 真实：[`../ag-033/screenshots/05-order-detail-owner.png`](../ag-033/screenshots/05-order-detail-owner.png)（本人手机号登录后看到本人订单），库存 `20→18` 见 `../ag-033/real-api-result.json` | **真实**：[`../ag-033/screenshots/06-order-detail-not-owner.png`](../ag-033/screenshots/06-order-detail-not-owner.png) + [`../ag-033/network/not-owner-order.json`](../ag-033/network/not-owner-order.json)（真实后端 40302，只显示「订单不存在或无权查看」，不泄露收货人/电话/地址） |
| **PB-AG09** 取消会话、手机号登录与发货校验 | 真实：[`../ag-033/screenshots/05-order-detail-owner.png`](../ag-033/screenshots/05-order-detail-owner.png)（手机号验证码登录并回到 permalink）；Mock：[`../ag-032/screenshots/08-checkout-network-error.png`](../ag-032/screenshots/08-checkout-network-error.png) | 真实：[`../ag-033/screenshots/09-token-invalid-redirect-login.png`](../ag-033/screenshots/09-token-invalid-redirect-login.png)、[`11-token-expired-redirect-login.png`](../ag-033/screenshots/11-token-expired-redirect-login.png)；Mock：[`screenshots/pb-ag09-failure-otp-rejected.png`](screenshots/pb-ag09-failure-otp-rejected.png)（验证码错误 40103，保持未登录） |

## 3. 自测执行与结果

| 套件 | 命令 | 结果 |
| --- | --- | --- |
| 类型检查 | `cd frontend; npx tsc -b` | 通过 |
| 全量 Mock 套件（含 AG-034 隐私 7 条、AG-035 失败态 5 条） | `cd frontend; npx playwright test --reporter=line` | 102 passed（含本目录 5 条新增；`agent-api-contract` 一次加载态文案抖动，单独重跑通过） |
| AG-033 真实后端联调（含 PB-AG06 导入、40101、图片 HTTPS） | `cd frontend; npx playwright test --config=playwright.agent-033.config.ts e2e/agent-033-real-api.spec.ts --reporter=line` | 6 passed（证据见 `../ag-033/`） |
| AG-033 真实 JWT 过期（后端 `--shop.jwt.expire-ms=3000`） | `OXSTORE_TOKEN_EXPIRY_SHORT=1` + `npx playwright test --config=playwright.agent-033.config.ts e2e/agent-033-token-expiry.spec.ts --reporter=line` | 1 passed（`../ag-033/real-api-token-expiry.json`） |
| 旧挑战 C 真实全栈回归 | `OXSTORE_C_FULLSTACK=1` + `playwright.challenge-c-fullstack.config.ts`（本地后端加 `--payment.require-https=false`） | 1 passed (23.7s) |
| AG-035 失败态证据 | `cd frontend; npx playwright test e2e/agent-035-evidence.spec.ts --reporter=line` | 5 passed |

取证脚本默认写到不入库的 `frontend/test-results/ag-035/`；要更新本目录截图，先设置
`$env:AG035_EVIDENCE_DIR = '../docs/iteration-agent/evidence/buyer/ag-035'` 再运行。

## 4. Mock 与真实分开

| 类型 | 位置 | 说明 |
| --- | --- | --- |
| 真实服务 | `../ag-033/**` | 真实 JAR + MySQL + Vite，含 Network 响应体与库存前后 |
| Mock（本目录） | `screenshots/pb-ag0*-failure-*.png` | 仅验证前端异常提示与不泄露口径，非真实服务证据，不替代 R2 的 AG-054/AG-055 验收 |
| Mock（AG-032） | `../ag-032/**` | 页面状态（加载/空/过期/冲突/网络恢复/无障碍）截图与控制台记录 |

## 5. 交接说明与风险

- 本索引只覆盖 R3 买家端页面；服务端（ACP 幂等、并发、整单回滚、24h 超时）由 R2 的 AG-050/AG-053/AG-054/AG-055 独立验收。
- 真实全栈旧挑战 C / 拍卖回归的完整环境脚本（Docker + JAR + 8080）建议按 `scripts/run_auction_fullstack_e2e.py` 由环境主责复跑；本轮以 Mock 套件 + `ag-033` 真实链路覆盖页面与路由。
- 证据与代码绑定同一分支/SHA；若后续被 squash 合并，请在 PR 中注明合并 SHA。
