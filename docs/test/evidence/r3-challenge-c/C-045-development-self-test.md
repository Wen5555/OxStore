# C-045 开发自测证据

- 日期：2026-12-07
- 任务：买家组件联调与交互缺陷自测（R3）
- 当前结论：**本机 Docker 环境下已运行开发自测；本记录不是 R2 独立验收结论。真实 HTTPS 环境未验证。**

## 本次准备与变更

- 新增 `frontend/e2e/challenge-c-fullstack.spec.ts` 和独立 Playwright 配置。测试不使用 `page.route` Mock，覆盖地址缺失固定提示、收货地址、购物车结算、支付、卖家履约/物流、买家确认收货及售后结果读取；严格 HTTPS 阶段可通过 `OXSTORE_C_EXPECT_HTTPS=1` 断言“请通过HTTPS支付”原文。
- Vite API 代理支持通过 `OXSTORE_API_PROXY_TARGET` 指定目标；未设置时仍使用原来的 `http://localhost:8080`。
- 默认模拟 API E2E 套件排除独立全栈用例，避免将 Mock 测试结果与真实联调混算。
- 后端配置文件保持原样；`ChallengeCCommandController` 对 `payment.require-https` 的默认值为 true。

## 已执行并通过

| 检查 | 结果 |
| --- | --- |
| `mvn.cmd -B -ntp -f backend\pom.xml verify` | 151 项通过，0 失败、0 错误、0 跳过；`BUILD SUCCESS` |
| `npm.cmd run build` | TypeScript 检查与 Vite 生产构建通过；仍有既存的大 chunk 警告 |
| 新增 Playwright 用例及配置 TypeScript 检查 | 通过（包括 HTTPS 固定提示分支） |
| `npx.cmd playwright test buyer-seller-flows.spec.ts` | 30 项通过；该套件使用 Mock，不代替 C-045 真实全栈自测 |
| `npx.cmd playwright test --config playwright.challenge-c-fullstack.config.ts --list` | 独立配置成功发现 1 项全栈用例；仅验证发现，不代表用例执行 |

## 本机 Docker 自测

- Docker 本机环境启动正常；使用本地 HTTP 自测配置（`PAYMENT_REQUIRE_HTTPS=false`）可运行非真实 HTTPS 的主链路，真实 HTTPS 支付未能验证。
- 浏览器截图显示支付页可打开：订单状态为“待支付”、金额为 ¥100.00、已选支付宝，并显示“支付处理中”。截图佐证到达支付处理中页面，但本身不证明模拟支付完成或后续履约、收货和售后步骤均通过。

## HTTPS 验证边界

- 当前开发环境未配置真实 HTTPS 支付入口，因此没有验证经真实 HTTPS 访问的支付流程。
- `OXSTORE_C_EXPECT_HTTPS=1` 分支用于在 HTTP 请求被 HTTPS 策略拒绝时检查固定提示“请通过HTTPS支付”，它不等于验证了真实 HTTPS。
- 真实 HTTPS 部署/验收及 R2 独立验收仍需由对应环境和验收人员完成。


