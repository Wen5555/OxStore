# G1 阶段门禁验收记录（AG-060，模板 D）

> 按 `docs/iteration-agent/AG-048-本轮验收用例/review/evidence-templates.md` 模板 D 与 `execution/AG060.md` 编写与更新。本记录为 **R2 独立验收记录**（配置经理“有条件解锁阶段 2 开发”的豁免决定另见 [`G1-unlock-decision.md`](./G1-unlock-decision.md)）。

---

## 一、门禁基本信息

| 项目 | 内容 |
|---|---|
| **门禁编号 / 任务** | **`G1` / `AG-060`**（阶段 1 基础设施 + 目录 Feed 收口门禁） |
| **评审与汇总人** | R2（`YanPeng240607`） |
| **初测评审时间** | `2026-12-21 11:45 CST (UTC+8)`（初测基准 `28eb2c5ae2dcc6ee7e7104a234b289091268a445`） |
| **复测更新时间** | `2026-12-21 22:02 CST (UTC+8)`（复测基准 `1e5bdbc50cfed87f24f3e5a82fe3ee0a6f1be1dd`，`develop` 已合入 PR #66～#71） |
| **复测分支** | `agent/stage1-retest`（初测分支 `agent/stage1-test-ag049-ag051-ag060` 已通过 PR #66 合入 `develop`） |
| **阶段 1 门禁当前结论** | **`PARTIAL PASS / 暂不正式关闭`（代码与本地验证全部 PASS、无 Blocker 缺陷；仍缺 2 项外部凭据/平台核对后方可正式签收关闭）** |

---

## 二、阶段 1 验收项汇总（复测更新后）

| 分类 | 总数 | PASS | FAIL | BLOCKED | 详细报告与复测证据 |
|---|---:|---:|---:|---:|---|
| `AG-049`（`PB-AG01` 7 + `PB-AG02` 9） | 16 | 7 | 0 | 9 | [`AG049-acceptance-report.md`](./AG049-acceptance-report.md)（线上公开只读探测已 PASS，带密钥外网探测与平台连接待凭据） |
| `AG-051`（`PB-AG03` 7 + `PB-AG04` 8） | 15 | 14 | 0 | 1 | [`AG051-acceptance-report.md`](./AG051-acceptance-report.md)（含 `AG-036` 并发 SKU 409 复测 PASS） |
| **阶段 1 全部用例合计** | **31** | **21** | **0** | **10** | [`json/`](./json/)（含 3 份复测 JSON） |
| 前端真实 Chrome UI 实测（`AG-025`/`AG-036`/`AG-038`） | 3 | **3** | **0** | 0 | `AgentConfigPage`（`AG-038`）复测 **FAIL → PASS**；见 [`json/retest-ui-results.json`](./json/retest-ui-results.json)、[`screenshots/`](./screenshots/) |
| 自动化回归基线（`./mvnw test` + V10 DB + 公网脚本单测） | 270 | **270** | **0** | 0 | `241 + 24 + 5` 全部 PASS（`self_review.py` 输出 `PASS_STATIC_REVIEW`） |

### BLOCKED 用例分类说明（共 10 条）
1. **外部部署/平台依赖（2 条，其中 E-03 已由 CI 与 R5 补齐证据，E-01 公开部分已通过，仅剩带密钥外网复跑与 E-02 平台测试连接）**：
   - `PB-AG01-AC4-POS`：线上 `https://oxstore.orionwen.cn` Let's Encrypt 证书、HTTP 308 跳 HTTPS、Nginx 分流 401、公开 Feed 与公网图片匿名直达 `200` 均已由 R2 独立验证通过；**仍缺**线上 `AGENT_MERCHANT_API_KEY` 供 R2 独立复跑 `scripts/check_agent_public.py` 以及课程平台 `merchant.html` 阶段 1 登记与「测试连接」截图。
   - `PB-AG01-AC4-PERSIST`：本地无 Docker，但 CI `docker-check`（`scripts/check_nginx_routes.sh` 42/42）与 R5 的 `ag-018`（23/23）/ `ag-019`（28 项真实镜像 + MySQL 8.0.46 升级/重启/备份恢复演练）证据已合并至 `develop@1e5bdbc`，可供 G1 最终签收引用。
2. **跨阶段业务端点依赖（8 条，按测试计划归属阶段 2/3 解锁后执行，不阻断 G1）**：
   - `PB-AG02-AC2-POS`、`PB-AG02-AC2-BND`、`PB-AG02-AC2-CON`、`PB-AG02-AC3-BND`、`PB-AG02-AC3-NEG`、`PB-AG02-AC4-NEG`、`PB-AG02-AC4-NEG2`（7 条：依赖阶段 2/3 真实写端点）。
   - `PB-AG03-AC3-NEG`（1 条：向 `POST /carts`、`POST /checkout_sessions` 传入定制商品 `P-CUSTOM` 测 400 拒绝）。

---

## 三、外部依赖就绪状态（`E-01` ~ `E-03`，复测更新）

| 依赖项 | 说明 | 初测状态 | 本轮复测后状态 | 说明与剩余缺口 |
|---|---|---|---|---|
| `E-01` | 公网可信 CA HTTPS 域名、`https://oxstore.orionwen.cn` 候选实例与 `scripts/check_agent_public.py` 外网探测 | NOT READY | **PARTIALLY VERIFIED** | R2 已在无 `-k` 下独立实测通过：Let's Encrypt 证书（至 `2027-03-01 22:35:44 UTC+8`）、HTTP 308→HTTPS、`/.well-known/acp.json` / `/api/agent/feed` / `/carts` / `/checkout_sessions` / `/api/admin/agent/status` 匿名 401、公开 Feed 与公网图片匿名 200（见 [`json/retest-public-probe.json`](./json/retest-public-probe.json)）。**仅剩**：待配置经理安全交付线上 `AGENT_MERCHANT_API_KEY` 后由 R2 独立复跑 `scripts/check_agent_public.py`。 |
| `E-02` | 课程公共测试平台 `merchant.html` 阶段 1 登记、「测试连接」成功截图、商品同步视图及库内零副作用核对 | NOT READY | **BLOCKED（仍未完成）** | 尚缺课程平台账号登记操作与「测试连接」截图交 R2 核对。 |
| `E-03` | 同 SHA 候选部署包在 Docker/Nginx 环境通过 `scripts/check_nginx_routes.sh`、持久卷重启与备份恢复演练 | NOT READY | **VERIFIED BY CI & R5 DRILL（可引用）** | CI `docker-check` 42/42 全绿；PR #71 已落盘真实镜像 + MySQL 8.0.46 演练证据（`docs/iteration-agent/evidence/ag-018/`、`ag-019/`）。 |

---

## 四、缺陷清单状态（复测更新）

| 缺陷编号 | 等级 | 归属任务 | 摘要 | 状态 | 是否阻断 G1 |
|---|---|---|---|---|---|
| [`DEF-AG-001`](./defects.md) | **Blocker** | `AG-038` / `AG-020` | 卖家后台 `/admin/agent-config` 匿名请求 401/404、Feed 预览与状态接口缺失（PR #68 修复） | **`CLOSED / VERIFIED`** | **已解除** |
| `AG-036` 并发 SKU 竞态 | Major | `AG-036` | 双卖家并发保存同一 SKU 返 500 改为 409（PR #71 修复） | **`CLOSED / VERIFIED`** | **已解除** |
| `OPT-AG-001` | Trivial | `AG-025` | `/agent` 页面第 122 行长属性 Tag 仍超出卡片右边界 `+81.4px` | `OPEN` | 否（非阻塞） |

---

## 五、G1（`AG-060`）门禁结论与剩余关闭条件

### 门禁结论
**`PARTIAL PASS / 暂不正式关闭`**：
- **代码与本地功能层**：阶段 1 唯一 Blocker 缺陷 `DEF-AG-001` 与并发 SKU 冲突问题均已通过真实环境复测并关闭，前端 3 个页面（`AgentFeedPage` / `ProductEditPage` / `AgentConfigPage`）与自动化回归（`241/241` 单测 + `24/24` V10 DB + `5/5` 脚本单测）全部通过，**已无代码级阻断缺陷**。
- **G1 正式签收状态**：因外部闭环项仍剩 **2 项**未完成，R2 仍维持 `AG-060` 暂不正式关闭；对配置经理在 [`G1-unlock-decision.md`](./G1-unlock-decision.md) 中记录的“有条件允许阶段 2 开发（线上保持 `AGENT_RELEASE_STAGE=1`，未关闭 G1 前不对外登记阶段 2）”条件予以记录，待以下两项闭环后即可正式签收 `G1 / AG-060`：

### 剩余关闭清单（仅剩 2 项外部核对 + 分支收口建议）
- [x] ~~**关闭项 1（`DEF-AG-001` 复测关闭）**：已完成真实 API + Chrome 浏览器复测，置为 `CLOSED / VERIFIED`。~~
- [x] ~~**关闭项 2（`E-03` Docker/Nginx 路由与重启/备份恢复演练）**：已由 CI `docker-check`（42/42）及 R5 真实镜像演练证据（`ag-018`/`ag-019`）补齐。~~
- [ ] **剩余闭环项 1（线上带密钥独立复跑 `check_agent_public.py`，责任人：R5 提供密钥 + R2 执行）**：由配置经理通过安全渠道向 R2 交付线上 `AGENT_MERCHANT_API_KEY`（不入库、不入日志），R2 对 `https://oxstore.orionwen.cn` 独立运行 `python3 scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn`（不加 `--insecure`）补齐带密钥发现文档与 Feed 外网实测证据。
- [ ] **剩余闭环项 2（课程平台 `merchant.html` 阶段 1 登记与「测试连接」，责任人：R1 / R5 登记 + R2 核对）**：完成课程公共测试平台 `merchant.html` 阶段 1 登记并点击「测试连接」，保存成功截图、商品同步视图及库内零副作用核对证据交 R2 归档。
- *(流程建议，不阻塞测试但建议在最终锁版前收口)*：协商处理仍处于 `OPEN / CONFLICTING` 的 PR #72，并在 G1 正式关闭时将 `develop` 统一同步至 `main` 锁定同一候选 SHA。
