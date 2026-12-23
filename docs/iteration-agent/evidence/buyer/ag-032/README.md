# AG-032 页面 DoD 证据（页面状态、截图与控制台）

> 这是 R3 的开发自测证据，**不是** R2 的独立验收；AG-032 的复核人是 R2。

## 范围

对应 Scrum 表 `AG-032`（`PB-AG04` / `PB-AG05`，R3，4h）的完成标准与交接项：

- 完成标准：加载、空数据、过期、冲突、重放和网络恢复有清晰状态；键盘可操作；不把幂等重放误显示为重复订单。
- 交接项：作为页面 DoD；截图和浏览器控制台无阻断错误。

## 环境与复跑

- 分支：`topic/r3`（AG-031/AG-032 改动，基线 `0749b75`）。
- 本机 Windows；Playwright（chromium 项目，本机 Chrome）；dev server 由 Playwright 自动启动（`npm run dev -- --host 127.0.0.1 --port 4173 --strictPort`），接口用 `page.route` Mock，不依赖后端、MySQL 或 Docker。
- 复跑命令（在 `frontend/` 下）：

```powershell
cd frontend
npx playwright test e2e/agent-032-evidence.spec.ts --reporter=line
```

- 默认写到不入库的 `frontend/test-results/ag-032/`，日常跑全量测试不会改动本目录；要更新本目录的证据，先设置
  `$env:AG032_EVIDENCE_DIR = '../docs/iteration-agent/evidence/buyer/ag-032'` 再运行。
- 本次结果：**10 passed**，生成下列全部截图与控制台报告。

## 截图清单

| 截图 | 对应完成标准 |
| --- | --- |
| [01-feed-loading.png](./screenshots/01-feed-loading.png) | 加载中（`/agent`） |
| [02-feed-empty.png](./screenshots/02-feed-empty.png) | 空数据（Feed 空页） |
| [03-feed-error-retry.png](./screenshots/03-feed-error-retry.png) | 服务端错误原因与重试 |
| [04-cart-expired.png](./screenshots/04-cart-expired.png) | 过期/失效（`/cart/<id>`） |
| [05-cart-import-replay-hint.png](./screenshots/05-cart-import-replay-hint.png) | 冲突原因 + 重试沿用同一幂等键、不重复导入 |
| [06-checkout-in-progress.png](./screenshots/06-checkout-in-progress.png) | 结算进行中（`/agent/checkout/<id>`） |
| [07-checkout-completed.png](./screenshots/07-checkout-completed.png) | 已下单，同一会话不显示重复订单 |
| [08-checkout-network-error.png](./screenshots/08-checkout-network-error.png) | 网络异常提示与重试入口 |
| [09-cart-console-conflict.png](./screenshots/09-cart-console-conflict.png) | 卖家控制台冲突保留原展示并展示原因 |
| [10-feed-keyboard-focus.png](./screenshots/10-feed-keyboard-focus.png) | 键盘焦点可见（详情链接） |

## 浏览器控制台结论

`console/` 下每个场景一个 JSON，字段为 `pageErrors`（未捕获异常）、`consoleErrors`、`expectedResourceErrors`、`unexpectedErrors`。

- 全部 10 个场景 **`pageErrors` = 0**（无未捕获异常 / 组件崩溃）。
- 全部场景 **`unexpectedErrors` = 0**（无阻断性控制台错误）。
- 负例场景（`03`、`04`、`05`、`08`、`09`）会出现浏览器对故意返回的 4xx / 断网的 `Failed to load resource` 日志，已单独归入 `expectedResourceErrors`，不属于阻断错误。

## 未被本证据覆盖

- 真实后端 / 真实 MySQL / 公网部署下的页面与 `online` 事件，不在本证据内。
- R2 的独立验收与复核尚未执行；本证据不把 AG-032 标为“已完成”。
