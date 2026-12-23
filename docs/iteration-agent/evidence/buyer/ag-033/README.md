# AG-033 真实 API 联调与旧 Web/拍卖回归（R3）

> 任务：`AG-033`（PB-AG01～09，前端，R3，5h，复核人 R1 / R4）。
> 执行日期：2026-12-23。分支：`agent/ag-034-buyer-security`（代码基线 `096d365`，本证据随本分支提交）。
> 证据性质：**真实后端 + MySQL + Vite**，不是 Mock；Mock 回归单独列在文末。

## 1. 被测环境

| 项 | 值 |
| --- | --- |
| 后端 JAR | 由本分支代码 `mvnw -q -DskipTests package` 打包的 `backend/target/shop-0.1.0.jar` |
| 后端地址 | `http://127.0.0.1:8081`（8080 被本机其他项目占用，故用 8081） |
| 数据库 | 隔离 Docker 容器 `oxstore-ag033-mysql`（MySQL 8.0.46，映射 3310），已执行 `schema.sql` + `V2～V14` 迁移 |
| 前端 | Vite dev `http://127.0.0.1:4174`，`OXSTORE_API_PROXY_TARGET=http://127.0.0.1:8081` |
| 网关配置 | `AGENT_RELEASE_STAGE=3`、`PLATFORM_BASE_URL=http://127.0.0.1:4174`、`SMS_OUTBOX_DIR=<scratch>/sms`（验证码落 `<手机号>.txt`） |
| 账号 | 卖家 `admin`（仓库 `.env` 的初始密码）、买家手机号 A `13800000001` / B `13800000002` |
| 说明 | 商户密钥只在本地环境变量，未写入仓库或证据 |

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
java -jar backend/target/shop-0.1.0.jar --server.address=127.0.0.1 --server.port=8081

# 4) 启动 Vite（代理到 8081）
cd frontend; $env:OXSTORE_API_PROXY_TARGET='http://127.0.0.1:8081'; npm run dev -- --host 127.0.0.1 --port 4174 --strictPort

# 5) 跑 AG-033 真实联调
$env:OXSTORE_FULLSTACK_BASE_URL='http://127.0.0.1:4174'; $env:OXSTORE_BACKEND_URL='http://127.0.0.1:8081'
$env:SMS_OUTBOX_DIR='<同上>'; $env:ADMIN_INITIAL_PASSWORD='<仓库 .env 值>'; $env:AGENT_MERCHANT_API_KEY='<同上>'
npx playwright test --config=playwright.agent-033.config.ts --reporter=line
```

## 2. 真实链路结果（2/2 通过）

| 用例 | 断言 | 结果 |
| --- | --- | --- |
| 真实后端全链路：Feed → Cart → Checkout → 订单 → 本人手机号登录查看 | `continue_url = PLATFORM_BASE_URL/cart/{id}`；创建会话不扣库存；`complete` 扣库存 2；`permalink_url` 打开先跳登录；手机号验证码登录回到该订单并显示本人收货信息 | PASS |
| 非本人登录后打开 permalink | 真实后端 403（40302），页面只显示「订单不存在或无权查看」，不出现收货人、电话、地址 | PASS |

服务端证据（`real-api-result.json`）：

- `continue_url` = `http://127.0.0.1:4174/cart/cart_fc77…`，与 `PLATFORM_BASE_URL` 一致；
- 商品库存 `20 → 18`（创建会话后仍为 20，`complete` 后为 18）；
- 会话 `links` 含 `self` / `complete` / `continue`（`continue` 指向 `/agent/checkout/{id}`）；
- 订单 `permalink_url = http://127.0.0.1:4174/orders/2`（路径为订单主键；`order.id` 为订单号）。

证据文件：

| 文件 | 内容 |
| --- | --- |
| `real-api-result.json` | 本次真实链路的 id、库存前后、链接、校验结论 |
| `network/real-api-chain.json` | 浏览器真实 Network（`/api/**` 的 URL、状态码、响应体） |
| `network/not-owner-order.json` | 非本人访问订单的 Network（含 403 响应） |
| `screenshots/01-agent-feed.png` | 真实 Feed 页（公开只读预览） |
| `screenshots/02-agent-cart.png` | 真实购物车预览页 |
| `screenshots/03-agent-checkout-in-progress.png` | 真实结算会话进行中 |
| `screenshots/04-agent-checkout-completed.png` | 会话完成、展示「订单已生成」 |
| `screenshots/05-order-detail-owner.png` | 本人登录后订单详情（含收货人/电话/地址） |
| `screenshots/06-order-detail-not-owner.png` | 非本人只看到无权提示 |

## 3. 旧 Web / 拍卖回归

| 范围 | 命令 | 结果 |
| --- | --- | --- |
| 全量 Mock 套件（旧挑战 C 支付/物流/售后、挑战 B 库存、买卖家流程、拍卖 p-a15/p-a16、Agent 页面、AG-034 隐私用例、AG-035 失败态用例） | `cd frontend; npx playwright test --reporter=line` | **102 passed**（其中 `agent-api-contract` 一次因加载态文案并发命中出现 strict mode 抖动，单独重跑通过，属既有用例） |
| 真实挑战 C 全栈用例 | `OXSTORE_C_FULLSTACK=1` + `playwright.challenge-c-fullstack.config.ts`（指向 8081） | **仍未在本轮跑完**：首次尝试卡在 `getByRole('button', { name: '注册' })`，实际可访问名是「注 册」（antd 双字按钮自动插空格），属既有用例选择器问题。已在同分支修正该文件所有双字按钮选择器（登录/注册/下单/详情/关闭 → 正则），改动后该用例需按隔离 Docker + JAR + 8080 的整栈脚本复跑，建议由 R2/环境主责复跑 |

> 说明：Mock 套件运行时会重写 `docs/test/evidence/r2-personalized/**` 截图，跑完已执行 `git restore docs/test/evidence/r2-personalized`，不混入本次证据。

## 4. Mock 与真实证据分开

- **真实**：本目录（`ag-033`）全部文件，来自真实后端 + MySQL + Vite。
- **Mock**：`ag-032`（页面状态与网络恢复）、`ag-034` 用例（`agent-034-buyer-privacy.spec.ts`）与 `ag-035` 的失败态截图，均为 Mock 路由，不冒充真实服务证据。

## 5. 已知缺口 / 待复核

- 旧挑战 C / 拍卖的真实全栈回归本轮用 Mock 套件覆盖页面与路由；`challenge-c-fullstack` 与 `auction-r2-fullstack` 需隔离 Docker + JAR + 端口 8080 的整套脚本环境，建议由 R2/环境主责按 `scripts/run_auction_fullstack_e2e.py` 复跑。
- 复核人 R1 / R4 复核本目录证据与 `frontend/e2e/agent-033-real-api.spec.ts`。
