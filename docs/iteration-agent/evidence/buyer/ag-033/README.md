# AG-033 真实 API 联调与旧 Web/拍卖回归（R3）

> 任务：`AG-033`（PB-AG01～09，前端，R3，5h，复核人 R1 / R4）。
> 执行日期：2026-12-23。分支：`agent/ag-034-buyer-security`（代码基线 `096d365`，本证据随本分支提交）。
> 证据性质：**真实后端 + MySQL + Vite**，不是 Mock；Mock 回归单独列在文末。

## 1. 被测环境

| 项 | 值 |
| --- | --- |
| 后端 JAR | 由本分支代码 `mvnw -q -DskipTests package` 打包的 `backend/target/shop-0.1.0.jar` |
| 后端地址 | `http://127.0.0.1:8080`（首次联调时 8080 被占改跑 8081，结论等价） |
| 数据库 | 隔离 Docker 容器 `oxstore-ag033-mysql`（MySQL 8.0.46，映射 3310），已执行 `schema.sql` + `V2～V14` 迁移（V2/V4 带幂等保护，重复执行会提示已存在） |
| 前端 | Vite dev `http://127.0.0.1:4174`，`OXSTORE_API_PROXY_TARGET=http://127.0.0.1:8080` |
| 网关配置 | `AGENT_RELEASE_STAGE=3`、`PLATFORM_BASE_URL=http://127.0.0.1:4174`、`SMS_OUTBOX_DIR=<scratch>/sms`（验证码落 `<手机号>.txt`） |
| 账号 | 卖家 `admin`（仓库 `.env` 的初始密码）、买家手机号 A `13800000001` / B `13800000002` |
| 说明 | 商户密钥只在本地环境变量，未写入仓库或证据；后端不要加 `--spring.jpa.hibernate.ddl-auto=validate`（`agent_idempotency_record.response_status` 为 SMALLINT，与实体 int 不等，校验必然失败，默认 `none` 即可） |

启动方式（本地复跑）：

```powershell
# 1) 打包后端
cd backend; .\mvnw.cmd -q -DskipTests package

# 2) 启动隔离 MySQL（口令取仓库 .env 的 DB_PASSWORD，勿写入命令历史）
docker run -d --name oxstore-ag033-mysql -e MYSQL_ROOT_PASSWORD=$env:DB_PASSWORD -e MYSQL_DATABASE=shop -p 3310:3306 mysql:8.0
# 等待就绪后依次执行 backend/src/main/resources/db/schema.sql 与 migrations/V2..V14

# 3) 启动后端（stage 3）
$env:DB_HOST='127.0.0.1'; $env:DB_PORT='3310'; $env:DB_NAME='shop'; $env:DB_USERNAME='root'
$env:AGENT_MERCHANT_API_KEY='<本地随机密钥>'; $env:AGENT_RELEASE_STAGE='3'
$env:PLATFORM_BASE_URL='http://127.0.0.1:4174'; $env:SMS_OUTBOX_DIR='<本地空目录>'
java -jar backend/target/shop-0.1.0.jar --server.address=127.0.0.1 --server.port=8080

# 4) 启动 Vite（代理到 8080）
cd frontend; $env:OXSTORE_API_PROXY_TARGET='http://127.0.0.1:8080'; npm run dev -- --host 127.0.0.1 --port 4174 --strictPort

# 5) 跑 AG-033 真实联调
$env:OXSTORE_FULLSTACK_BASE_URL='http://127.0.0.1:4174'; $env:OXSTORE_BACKEND_URL='http://127.0.0.1:8080'
$env:SMS_OUTBOX_DIR='<同上>'; $env:ADMIN_INITIAL_PASSWORD='<仓库 .env 值>'; $env:AGENT_MERCHANT_API_KEY='<同上>'
npx playwright test --config=playwright.agent-033.config.ts --reporter=line
```

## 2. 真实链路结果

### 2.1 主链路（`agent-033-real-api.spec.ts`，6/6 通过）

| 用例 | 断言 | 结果 |
| --- | --- | --- |
| 真实后端全链路：Feed → Cart → Checkout → 订单 → 本人手机号登录查看 | `continue_url = PLATFORM_BASE_URL/cart/{id}`；创建会话不扣库存；`complete` 扣库存 2；`permalink_url` 打开先跳登录；手机号验证码登录回到该订单并显示本人收货信息 | PASS |
| 非本人登录后打开 permalink | 真实后端 403（40302），页面只显示「订单不存在或无权查看」，不出现收货人、电话、地址 | PASS |
| PB-AG06 真实导入（成功） | 买家账号登录后在 `/cart/:id` 点「导入到我的 Web 购物车」：`POST /api/cart-previews/{id}/import` 200、跳 `/me/cart` 并出现该商品 | PASS |
| PB-AG06 真实未登录（失败） | 未登录点「登录并导入」只跳 `/login?returnTo=%2Fcart%2F{id}%3Fimport%3D1`，不自动导入 | PASS |
| 真实 40101 | 伪造 token 请求 `/api/me/orders/{id}` 得 401/40101：令牌被清、跳 `/login?returnTo=%2Forders%2F{id}`、提示「请重新登录」 | PASS |
| 真实图片升级 HTTPS | 真实上传图片商品后，Feed 返回 `http://127.0.0.1:4174/api/images/...`，页面 `<img src>` 为 `https://...` | PASS（本地无 TLS 证书，截图里该图会裂图，生产 https 正常，见 `real-api-image-https.json` 说明） |

### 2.2 真实 JWT 过期（`agent-033-token-expiry.spec.ts`，1/1 通过）

后端以 `--shop.jwt.expire-ms=3000` 启动并设置 `OXSTORE_TOKEN_EXPIRY_SHORT=1`：真实手机号登录拿到 3 秒 JWT → 过期后打开 `/orders/{id}` → 前端本地判定过期，清 token 并跳 `/login`，提示「登录状态已失效，请重新登录。」（`real-api-token-expiry.json`）。

### 2.3 服务端证据（`real-api-result.json`）

- `continue_url` = `http://127.0.0.1:4174/cart/{cartId}`，与 `PLATFORM_BASE_URL` 一致；
- 商品库存创建会话后不变、`complete` 后减 2；
- 会话 `links` 含 `self` / `complete` / `continue`（`continue` 指向 `/agent/checkout/{id}`）；
- 订单 `permalink_url` 路径为订单主键（数字），`order.id` 为订单号。

### 2.4 证据文件

| 文件 | 内容 |
| --- | --- |
| `real-api-result.json` | 真实链路 id、库存前后、链接、校验结论 |
| `real-api-token-expiry.json` | 真实 JWT 过期时间与本地清理结论 |
| `real-api-image-https.json` | Feed 原始 http 图片地址与页面渲染后的 https 地址 |
| `network/real-api-chain.json` | 主链路真实 Network（`/api/**` 的 URL、状态码、响应体） |
| `network/not-owner-order.json` | 非本人访问订单的 Network（含 403 响应） |
| `network/cart-import.json` | 真实购物车导入的 Network（含导入响应体） |
| `network/token-invalid-40101.json` | 真实 40101 的 Network |
| `screenshots/01～05` | 真实 Feed / 购物车预览 / 结算会话进行中 / 会话完成 / 本人订单详情 |
| `screenshots/06-order-detail-not-owner.png` | 非本人只看到无权提示 |
| `screenshots/07-cart-import-success.png` | 真实导入成功后的 Web 购物车 |
| `screenshots/08-cart-import-requires-login.png` | 未登录点导入跳登录页 |
| `screenshots/09-token-invalid-redirect-login.png` | 40101 回登录页 |
| `screenshots/10-feed-https-image.png` | 真实 Feed 页面（图片 src 已升级为 https） |
| `screenshots/11-token-expired-redirect-login.png` | 真实 JWT 过期回登录页 |
| `screenshots/c045-*.png` | 旧挑战 C 真实全栈回归截图（缺址提示、物流、售后结果） |

## 3. 旧 Web / 拍卖回归

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| 全量 Mock 套件（旧挑战 C 支付/物流/售后、挑战 B 库存、买卖家流程、拍卖 p-a15/p-a16、Agent 页面、AG-034 隐私用例、AG-035 失败态用例） | `cd frontend; npx playwright test --reporter=line` | **102 passed**（其中 `agent-api-contract` 一次因加载态文案并发命中出现 strict mode 抖动，单独重跑通过，属既有用例） |
| 真实挑战 C 全栈（旧 Web 下单/支付/物流/售后） | `OXSTORE_C_FULLSTACK=1` + `OXSTORE_C_ADMIN_PASSWORD` + `OXSTORE_C_API_BASE_URL=http://127.0.0.1:8080` + `playwright.challenge-c-fullstack.config.ts`，先建干净库 | **1 passed (23.7s)**。本分支顺手修了该用例 4 处既有问题：① antd 双字按钮可访问名带空格（登录/注册/下单/详情/关闭 → 正则）；② `下单成功` strict mode 重复匹配（改 `.first()`）；③ 售后表单改用 `getByLabel('售后数量')` / `getByLabel('标题（必填）')`；④ 提交后不再断言后端决定的 toast 文案，改为断言弹窗关闭 + 卖家接口核对 |
| 真实拍卖全栈 | 由 `scripts/run_auction_fullstack_e2e.py` 起独立 Docker + JAR + 8080 + 4174 并预置拍卖种子（`OXSTORE_FULLSTACK=1`） | **本轮未跑**：依赖脚本预置的拍卖商品/双买家种子与独立环境，建议由环境主责按脚本复跑 |

> 说明：本地跑真实挑战 C 支付需在后端启动参数加 `--payment.require-https=false`（默认 `payment.require-https=true` 是生产 HTTPS 校验，本地 http 会返 40002「请通过HTTPS支付」）；这只是本地复跑开关，**生产配置不变**。Mock 套件运行时会重写 `docs/test/evidence/r2-personalized/**` 截图，跑完已执行 `git restore docs/test/evidence/r2-personalized`，不混入本次证据。

## 4. Mock 与真实证据分开

- **真实**：本目录（`ag-033`）全部文件，来自真实后端 + MySQL + Vite。
- **Mock**：`ag-032`（页面状态与网络恢复）、`ag-034` 用例（`agent-034-buyer-privacy.spec.ts`）与 `ag-035` 的失败态截图，均为 Mock 路由，不冒充真实服务证据。

## 5. 已知缺口 / 待复核

- 真实拍卖全栈（`auction-r2-fullstack.spec.ts`）需脚本预置种子与独立环境，属验收矩阵 `REG-A-01`（负责人 R2）与 `AG-058`（测试/公共，R2，复核 R5），不在 AG-033（R3）范围；AG-033 要求的「拍卖页面和路由无回归」已由 Mock 套件（`auction-r2-p-a15.spec.ts`、`auction-r2-p-a16.spec.ts` 等）覆盖并通过。
- `agent-api-contract.spec.ts` 存在既有偶发抖动（加载态文案同时命中 `getByText('Agent 商品 Feed')`），不影响本次结论。
- 复核人 R1 / R4 复核本目录证据与 `frontend/e2e/agent-033-real-api.spec.ts`、`agent-033-token-expiry.spec.ts`。
