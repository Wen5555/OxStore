# 阶段 1 验收交付总览（AG-049 / AG-051 / AG-060 / G1）

- **测试分支**：`agent/stage1-test-ag049-ag051-ag060`
- **被测候选基准 SHA**：`28eb2c5ae2dcc6ee7e7104a234b289091268a445`（上游 `Wen5555/OxStore` `develop`，已合入 PR #63 `[AG-036][AG-038]`、PR #64 `[AG-025]`、PR #65 `[AG-020]`）
- **测试执行角色**：R2（`YanPeng240607`）
- **执行时间**：`2026-12-21 10:30 ~ 11:50 CST (UTC+8)`
- **运行环境**：本地全真实测试栈（MySQL `8.0.46-0ubuntu0.24.04.6` 独立库 `oxstore_ag048_local`、Spring Boot `http://127.0.0.1:8080` 且 `AGENT_RELEASE_STAGE=1`、Vite 前端 `http://127.0.0.1:5173`、无头 Chrome 147 Playwright）
- **本轮执行方案**：按用户确认的**方案 A** 执行——完成本地全部可验证 API / DB / 前端 UI 实测；**不修改任何队友业务代码**；对 `AG-038` 问题按模板 E 出具正式缺陷回派单；对无公网 HTTPS、无 Docker、无课程平台测试连接及阶段 2/3 跨阶段子步骤如实标注 `BLOCKED`，并出具客观的 `G1 (AG-060)` 门禁结论与解锁清单。

---

## 一、核心统计汇总

| 归属任务 | 覆盖用例范围 | 用例总数 | PASS | FAIL | BLOCKED | 附加前端 UI 实测 | 结论 |
|---|---|---:|---:|---:|---:|---|---|
| **AG-049** | `PB-AG01`（7）+ `PB-AG02`（9） | 16 | 7 | 0 | 9 | `AgentConfigPage`（`AG-038`）：**FAIL**（`DEF-AG-001`） | 本地网关核心全通；外网 HTTPS / Docker / 阶段 2–3 幂等用例 `BLOCKED`；关联页面 `AG-038` 阻断 |
| **AG-051** | `PB-AG03`（7）+ `PB-AG04`（8） | 15 | 14 | 0 | 1 | `AgentFeedPage`（`/agent`）：**PASS**；`ProductEditPage`（`/admin/products/1/edit`）：**PASS** | 本地 V10 数据库、商品/变体、全量 Feed 与 UI 核心全通；`PB-AG03-AC3-NEG` 跨阶段 `BLOCKED` |
| **阶段 1 合计** | `PB-AG01` ~ `PB-AG04` | **31** | **21** | **0** | **10** | 2 PASS / 1 FAIL（`DEF-AG-001`） | **AG-060 / G1：NOT PASSED（BLOCKED，暂不解锁阶段 2）** |

> 自动化基线验证：后端 `./mvnw test` **219/219 PASS**；前端 `npm run build` **PASS**；`scripts/verify_agent_v10_database.py` **24/24 PASS**；`scripts/test_check_agent_public.py` **5/5 PASS**；`AG-048` 静态自审 `self_review.py` 输出 **`PASS_STATIC_REVIEW`**（43 AC / 82 用例 / 0 errors）。

---

## 二、本目录交付清单

| 文件路径 | 说明 |
|---|---|
| [`AG049-acceptance-report.md`](./AG049-acceptance-report.md) | `AG-049` 网关鉴权、版本校验、双链隔离、发现文档与阶段发布策略验收报告 |
| [`AG051-acceptance-report.md`](./AG051-acceptance-report.md) | `AG-051` V10 数据库升级幂等、多变体/定制商品、全量 Feed 与前端 UI 验收报告 |
| [`defects.md`](./defects.md) | 缺陷回派单（模板 E）：`DEF-AG-001`（`AG-038` `/admin/agent-config` 匿名 401/404 与后端接口缺失） |
| [`gate-record.md`](./gate-record.md) | `AG-060 / G1` 阶段 1 门禁验收记录（模板 D）、外部依赖状态与解锁条件清单 |
| [`json/`](./json/) | 25 份脱敏后的逐用例 HTTP + MySQL + UI 实测 JSON 原始证据（零明文密钥/JWT/密码） |
| [`screenshots/`](./screenshots/) | 3 张真实 Chrome 浏览器截图：`ag051-agent-feed-page.png`、`ag051-product-edit-page.png`、`ag038-agent-config-defect.png` |
