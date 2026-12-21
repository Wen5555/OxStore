# G1 阶段门禁验收记录（AG-060，模板 D）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 D 与 `execution/AG060.md` 编写。

---

## 一、门禁基本信息

| 项目 | 内容 |
|---|---|
| **门禁编号 / 任务** | **`G1` / `AG-060`**（阶段 1 基础设施 + 目录 Feed 收口门禁） |
| **评审与汇总人** | R2（`YanPeng240607`） |
| **评审时间** | `2026-12-21 11:45 CST (UTC+8)` |
| **候选代码基准 SHA** | `28eb2c5ae2dcc6ee7e7104a234b289091268a445`（`Wen5555/OxStore` `develop`，已合入 PR #63 / #64 / #65） |
| **测试分支** | `agent/stage1-test-ag049-ag051-ag060` |
| **阶段 1 门禁最终结论** | **NOT PASSED / BLOCKED（不通过，暂不解锁阶段 2）** |

---

## 二、阶段 1 验收项汇总（31 条用例 + 3 个前端页面 + 自动化基线）

| 分类 | 总数 | PASS | FAIL | BLOCKED | 详细报告 |
|---|---:|---:|---:|---:|---|
| `AG-049`（`PB-AG01` 7 + `PB-AG02` 9） | 16 | 7 | 0 | 9 | [`AG049-acceptance-report.md`](./AG049-acceptance-report.md) |
| `AG-051`（`PB-AG03` 7 + `PB-AG04` 8） | 15 | 14 | 0 | 1 | [`AG051-acceptance-report.md`](./AG051-acceptance-report.md) |
| **阶段 1 全部用例合计** | **31** | **21** | **0** | **10** | [`json/`](./json/) |
| 前端真实 Chrome UI 实测（`AG-025`/`AG-036`/`AG-038`） | 3 | 2 | 1 | 0 | [`json/ui-verification.json`](./json/ui-verification.json)、[`screenshots/`](./screenshots/) |
| 后端 `./mvnw test` / V10 DB 脚本 / 公共脚本单测 | 248 | 248 | 0 | 0 | 219 + 24 + 5 全部 PASS |

### BLOCKED 用例分类说明（共 10 条）
1. **外部部署/环境依赖（2 条，阶段 1 门禁必须解锁）**：
   - `PB-AG01-AC4-POS`：缺公网可信 CA HTTPS 域名部署、外网图片直达实测及课程公共平台 `merchant.html` 阶段 1 登记与「测试连接」零副作用截图。
   - `PB-AG01-AC4-PERSIST`：当前测试 VM 无 Docker，未执行 `scripts/check_nginx_routes.sh` 及候选容器环境 Compose 持久卷重启与备份恢复演练。
2. **跨阶段业务端点依赖（8 条，按测试计划归属阶段 2/3 解锁后执行，不单独阻断 G1）**：
   - `PB-AG02-AC2-POS`、`PB-AG02-AC2-BND`、`PB-AG02-AC2-CON`、`PB-AG02-AC3-BND`、`PB-AG02-AC3-NEG`、`PB-AG02-AC4-NEG`、`PB-AG02-AC4-NEG2`（7 条：依赖阶段 2/3 真实 `POST /carts`、`POST /checkout_sessions` 写端点做幂等重放/并发/24h/409 实测）。
   - `PB-AG03-AC3-NEG`（1 条：向 `POST /carts`、`POST /checkout_sessions` 传入定制商品 `P-CUSTOM` 测 400 拒绝）。
   - 注：`PB-AG04-AC2-PERSIST`（拍卖传入 Cart/Checkout 子步骤）同样待阶段 2/3 复验；`PB-AG04-AC3-POS`（公网 `https://` 图片外网直达）与 `PB-AG04-AC4-POS`（课程平台同步视图核对）随公网部署与 `AG-060` 复验。

---

## 三、外部依赖就绪状态（`E-01` ~ `E-03`）

| 依赖项 | 说明 | 当前状态 | 缺失原因 |
|---|---|---|---|
| `E-01` | 公网可信 CA HTTPS 域名、公网可访问商户候选实例与 `scripts/check_agent_public.py` 外网探测报告 | **NOT READY** | 仅完成本地 `127.0.0.1:8080` 验证，尚无公网 HTTPS 域名与正式候选部署 URL |
| `E-02` | 课程公共测试平台 `merchant.html` 阶段 1 登记、「测试连接」成功截图及库内零副作用核对 | **NOT READY** | 依赖 `E-01` 公网 URL 与课程平台管理员登记动作 |
| `E-03` | 同 SHA 候选部署包在 Docker/Nginx 环境通过 `scripts/check_nginx_routes.sh`、持久卷重启与备份恢复演练 | **NOT READY** | 当前云端 VM 无 Docker 守护进程，需在目标部署机/含 Docker 环境执行 |

---

## 四、未关闭缺陷清单

| 缺陷编号 | 等级 | 归属任务 | 摘要 | 是否阻断 G1 |
|---|---|---|---|---|
| [`DEF-AG-001`](./defects.md) | **Blocker** | `AG-038` / `AG-020` | 卖家后台 `/admin/agent-config` 匿名请求 `/.well-known/acp.json` 必返 `401`（直连后端）或 `404`（Vite dev），且 Feed 预览与公网配置/探测状态接口缺失 | **是（阻断）** |

---

## 五、G1 门禁结论与解锁清单（解锁条件全部满足后方可二次评审签字）

### 门禁结论
**不通过（NOT PASSED / BLOCKED）—— 严禁进入阶段 2 开发/合入解锁。**
本地后端网关安全、V10 数据库升级、多变体/定制商品模型、全量 Feed 及 `AgentFeedPage`/`ProductEditPage` 均已高质量通过验证；但当前仍存在 1 个 Blocker 缺陷（`DEF-AG-001`）与 3 项外部部署/联调门禁必检项（`E-01`/`E-02`/`E-03`）未闭合。

### 解锁清单（逐项勾齐后重跑 G1 复核）
- [ ] **解锁项 1（修复 `DEF-AG-001`，责任人：R5/R1 + R4）**：后端新增带管理员 JWT 鉴权的 Agent 状态/发现文档预览只读接口（不放松 `/.well-known/acp.json` Bearer 校验、不向浏览器暴露密钥）；前端 `AgentConfigPage.tsx` 接入该接口与 `/api/products/agent-feed`，消除 401/404 与占位标签，并经 R2 实测复验关闭缺陷。
- [ ] **解锁项 2（完成公网可信 CA HTTPS 部署与探测，责任人：R1/运维 + R2 复测）**：以同 SHA 部署公网可信 CA HTTPS 实例（`AGENT_RELEASE_STAGE=1`，`PLATFORM_BASE_URL=https://<公网域名>`），运行 `python3 scripts/check_agent_public.py --base-url https://<公网域名>`（不传 `-k`）验证 `/.well-known/acp.json`、`/api/agent/feed` 与商品图片公网直达 `200`，补齐 `PB-AG01-AC4-POS`、`PB-AG04-AC3-POS`（外网部分）。
- [ ] **解锁项 3（完成 Docker/Nginx 路由与持久化验证，责任人：R1/运维 + R2 复测）**：在含 Docker 的候选部署环境运行 `scripts/check_nginx_routes.sh`、Compose 持久卷重启不丢数与备份恢复演练，补齐 `PB-AG01-AC4-PERSIST`。
- [ ] **解锁项 4（完成课程平台阶段 1 登记与「测试连接」，责任人：团队对接人 + R2 复核）**：在课程公共平台 `merchant.html` 使用同公网 URL 与后端一致的商户密钥登记，点击「测试连接」并保存成功截图与商品同步视图，确认 OxStore 数据库零副作用（补齐 `PB-AG01-AC1-POS` 三方核对、`PB-AG01-AC4-POS`、`PB-AG04-AC4-POS` 平台视图核对）。
