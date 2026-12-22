# 阶段 2 购物车系统独立验收与门禁交付总览（AG-052 / AG-061 / G2）

- **交付分支 / 基线 SHA**：`agent/g2-ag052`（基于 `upstream/develop` = `63f4e8286c21461945afd1e456f1815a8c38c847`，已含 PR #74～#79；PR #80 仍为 OPEN 未合入）
- **测试执行角色**：R2（`YanPeng240607`）
- **测试时间**：`AG-052`：`2026-12-22 15:53 ～ 16:15 CST (UTC+8)`；`AG-061`：`2026-12-22 16:37 ～ 16:43 CST (UTC+8)`
- **运行环境（零 Mock）**：MySQL `8.0.46-0ubuntu0.24.04.6`（独立测试库 `oxstore_ag048_stage2`，含 V13 迁移与 6 触发器）+ Spring Boot `shop-0.1.0.jar`（`http://127.0.0.1:8080`，`AGENT_RELEASE_STAGE=2`）+ Vite 5.4.21（`http://127.0.0.1:5173`）+ 真实 Chrome Playwright（headless，`Asia/Shanghai`）+ 公网演示站 `https://oxstore.orionwen.cn` 只读公开端点与真浏览器探测。

---

## 一、核心统计与门禁结论汇总

| 任务 / 维度 | 通过 | 失败 | 阻塞 | 结论 |
| --- | ---: | ---: | ---: | --- |
| 后端全量测试（`./mvnw -B -ntp clean verify`） | 277 | 0 | 0 | PASS |
| 前端构建与类型检查（`npm run build && npx tsc --noEmit`） | PASS | 0 | 0 | PASS |
| 静态自审（`scripts/self_review.py`） | 43 AC / 82 用例 | 0 | 0 | `PASS_STATIC_REVIEW` |
| 探测脚本单测（`scripts/test_check_agent_public.py`） | 8 | 0 | 0 | PASS |
| V13 数据库验证（`scripts/verify_agent_v13_database.py`，真实 MySQL 8） | 55 | 0 | 0 | PASS |
| Cart API 真实 MySQL 脚本复跑（`scripts/verify_agent_cart_api.py`） | 24 | 0 | 0 | PASS |
| 仓库自带前端 Playwright 规格（Mocked 单元级） | 12 | 0 | 0 | PASS |
| **`AG-052` 零 Mock 独立 API / 并发 / 无锁预览 / DB 全栈实测** | **57** | **1（非阻塞 Minor `DEF-AG-002`）** | **0** | **PASS（0 Blocker / 0 Critical / 0 Major）** |
| **`AG-052` 零 Mock 真 Chrome Playwright 端到端实测** | **8** | **0** | **0** | **PASS（8 张截图全部验证）** |
| **`AG-061` 公网只读 HTTPS / 分流 / V13 预部署 / 真浏览器核验** | **全部只读项 PASS** | **0** | **4 项（公网阶段 2 未切换 + G1 未闭环 + 缺线上密钥 + 缺平台登记）** | **`BLOCKED`（暂不关闭 G2）** |
| **敏感信息与密钥泄露扫描** | **0 泄露** | **0** | **0** | **PASS** |

- **`AG-052` 验收结论**：**`PASS`**（0 阻断缺陷、0 严重缺陷、0 密钥泄露；仅 1 项非阻塞 Minor `DEF-AG-002` + 2 项 Trivial 建议）。
- **`AG-061`（G2 公网门禁）结论**：**`BLOCKED`**（暂不关闭 G2）——公网 `https://oxstore.orionwen.cn` 当前虽已预部署阶段 2 代码与 V13 表，但仍为 `AGENT_RELEASE_STAGE=1` 且 G1 未闭环、缺线上商户密钥与课程平台阶段 2 登记/模拟调用；须由 R5 在 G1 闭环后将公网切换至 `AGENT_RELEASE_STAGE=2`，再由 R2 补齐公网带密钥与平台验收后关闭 G2。

---

## 二、本目录交付清单

| 路径 | 说明 |
| --- | --- |
| [`AG052-acceptance-report.md`](./AG052-acceptance-report.md) | `AG-052` 完整独立验收报告（含逐条矩阵、回归基线与缺陷清单） |
| [`gate-record.md`](./gate-record.md) | **`AG-061` / `G2` 阶段 2 公网门禁验收记录（模板 D）**，当前结论 `BLOCKED` 并列出明确关闭路径 |
| [`screenshots/`](./screenshots/) | 10 张真 Chrome 截图（`01`～`08` 为 `AG-052` 本地零 Mock 全流程；`09`～`10` 为 `AG-061` 公网只读页面实测） |
| [`json/`](./json/) | 7 份脱敏 JSON 证据（5 份 `AG-052` 实测 JSON + 2 份 `AG-061` 公网只读探测与浏览器检查 JSON） |
| [`logs/`](./logs/) | 12 份脱敏自动化验证与运行日志（`.txt`） |
