# 阶段 1 验收与复测交付总览（AG-049 / AG-051 / AG-060 / G1）

- **初测分支 / 基线 SHA**：`agent/stage1-test-ag049-ag051-ag060`（基线 `28eb2c5ae2dcc6ee7e7104a234b289091268a445`，已通过 PR #66 合入 `develop`）
- **复测分支 / 基线 SHA**：`agent/stage1-retest`（基于 `upstream/develop` = `1e5bdbc50cfed87f24f3e5a82fe3ee0a6f1be1dd`，已合入 PR #66～#71，PR #73 合入 `develop`）
- **G1 收口分支 / 基线 SHA**：`agent/g1-close`（基于 `upstream/develop` = `63f4e8286c21461945afd1e456f1815a8c38c847`，含 PR #76～#79）
- **测试执行角色**：R2（`YanPeng240607`）
- **初测时间**：`2026-12-21 10:30 ~ 11:50 CST (UTC+8)`
- **复测时间**：`2026-12-21 21:52 ~ 22:02 CST (UTC+8)`
- **G1 公网复跑与收口时间**：`2026-12-22 15:54 ~ 16:35 CST (UTC+8)`
- **运行环境（零 Mock）**：本地全真实测试栈（MySQL `8.0.46-0ubuntu0.24.04.6` 独立库 `oxstore_ag048_local`、Spring Boot `http://127.0.0.1:8080` 且 `AGENT_RELEASE_STAGE=1`、Vite 前端 `http://127.0.0.1:5173`、无头 Chrome Playwright）+ 线上演示站 `https://oxstore.orionwen.cn` 带密钥独立探测（16/16 PASS）+ 课程公共测试平台 `merchant.html` 阶段 1 登记与接入核验。

---

## 一、核心统计汇总（G1 收口更新后）

| 归属任务 | 覆盖用例范围 | 用例总数 | PASS | FAIL | BLOCKED | 附加前端 UI / 专项实测 | 结论 |
|---|---|---:|---:|---:|---:|---|---|
| **AG-049** | `PB-AG01`（7）+ `PB-AG02`（9） | 16 | **8** | 0 | 8 | `AgentConfigPage`（`AG-038`）：**FAIL → PASS**（`DEF-AG-001` 已关闭）；公网带密钥 16/16 探测 **PASS**；平台 `merchant.html` 阶段 1 接入 **PASS** | 阶段 1 范围全部 PASS（剩余 7 条跨阶段幂等用例 + 1 条引用 CI/R5 容器演练 `E-03`） |
| **AG-051** | `PB-AG03`（7）+ `PB-AG04`（8） | 15 | **14** | 0 | 1 | `AgentFeedPage`（`/agent`）：**PASS**；`ProductEditPage`（`/admin/products/1/edit`）：**PASS**；`AG-036` 并发 SKU 409：**PASS** | 阶段 1 范围全部 PASS（仅 `PB-AG03-AC3-NEG` 跨阶段 `BLOCKED`） |
| **阶段 1 合计** | `PB-AG01` ~ `PB-AG04` | **31** | **22** | **0** | **9** | **3 PASS / 0 FAIL**（`DEF-AG-001` 已关闭） | **AG-060 / G1：`PASS / 正式关闭`（代码、公网 16/16 与平台接入全部闭环，0 Blocker）** |

> 复测自动化基线：后端 `./mvnw test` **241/241 PASS**；前端 `npm run build` **PASS**；`scripts/verify_agent_v10_database.py` **24/24 PASS**；`scripts/test_check_agent_public.py` **5/5 PASS**；线上公网 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 1` **16/16 PASS（退出码 0）**；`AG-048` 静态自审 `self_review.py` 输出 **`PASS_STATIC_REVIEW`**（43 AC / 82 用例 / 0 errors）。

---

## 二、本目录交付清单

| 文件路径 | 归属 | 说明 |
|---|---|---|
| [`AG049-acceptance-report.md`](./AG049-acceptance-report.md) | R2 | `AG-049` 网关鉴权、版本与幂等头校验、双链隔离、发现文档、公网带密钥 16/16 探测及平台接入验收报告 |
| [`AG051-acceptance-report.md`](./AG051-acceptance-report.md) | R2 | `AG-051` V10 数据库、多变体/定制商品、`AG-036` 并发 SKU 409、全量 Feed 与前端 UI 验收/复测报告 |
| [`defects.md`](./defects.md) | R2 | 缺陷回派与复测关闭单（模板 E）：`DEF-AG-001` 已置为 **`CLOSED / VERIFIED`**，含 3 处勘误更正及 `AG-036`/`OPT-AG-001`/`OPT-AG-002` 复核记录 |
| [`gate-record.md`](./gate-record.md) | R2 | `AG-060 / G1` 阶段 1 门禁验收记录（模板 D）：更新为 **`PASS（G1 / AG-060 正式关闭）`** |
| [`json/`](./json/) | R2 | 29 份脱敏 JSON 实测证据（25 份初测 + 3 份复测 + 1 份 G1 公网带密钥收口探测 `g1-public-stage1-probe.json`） |
| [`screenshots/`](./screenshots/) | R2 | 7 张脱敏截图（3 张初测 + 3 张复测 + 1 张课程平台 `E-02` 阶段 1 登记与接入成功截图 `e02-platform-stage1-connect.jpg`） |
| [`G1-unlock-decision.md`](./G1-unlock-decision.md) | R5 | 配置经理关于“有条件解锁阶段 2 开发”的决定记录（非 R2 门禁结论） |
| [`R5-fix-evidence.md`](./R5-fix-evidence.md) | R5 | R5 对阶段 1 阻塞项的修复与线上探测自证记录 |
