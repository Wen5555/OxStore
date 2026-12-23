# 阶段 2 购物车系统独立验收与门禁交付总览（AG-052 / AG-061 / G2）

- **交付分支 / 基线 SHA**：`agent/g2-ag052`（基于 `upstream/develop` = `63f4e8286c21461945afd1e456f1815a8c38c847`，已含 PR #74～#79）
- **测试执行角色**：R2（`YanPeng240607`）
- **验收与收口时间**：`AG-052`：`2026-12-22 15:53 ～ 16:15 CST (UTC+8)`；`AG-061` 公网复测：`2026-12-22 17:10 ～ 17:14 CST (UTC+8)`；`AG-061` 平台收口与 G2 正式关闭：**`2026-12-22 21:03 CST (UTC+8)`**
- **前置门禁状态**：R2 已在 fork 分支 `agent/g1-close`（commit `aa43bf4`）完成 G1（`AG-060`）收口并记为 PASS，待合入 `upstream/develop`；公网 `https://oxstore.orionwen.cn` 已切换至 `AGENT_RELEASE_STAGE=2` 并完成课程平台阶段 2 接入刷新。

---

## 一、核心统计与门禁结论汇总

| 任务 / 维度 | 通过 | 失败 | 待补 | 结论 |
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
| **`AG-061` 公网 `check_agent_public.py --expect-stage 2`** | **19** | **0** | **0** | **PASS（19/19）** |
| **`AG-061` 公网带密钥 Cart 四端点 + 公开预览真浏览器 + 零库存变更** | **12** | **0** | **0** | **PASS（12/12）** |
| **`AG-061` 课程平台 `merchant.html` 阶段 2 登记、测试连接与提交接入（`E-02`）** | **1** | **0** | **0** | **PASS（截图 `12-ag061-platform-stage2-connect.jpg` 已入库）** |
| **敏感信息与密钥泄露扫描** | **0 泄露** | **0** | **0** | **PASS** |

- **`AG-052` 结论**：**`PASS`**。
- **`AG-061`（G2 公网与平台门禁）结论**：**`PASS`（已正式通过并关闭）**——公网技术验收（19/19 + 12/12）与课程平台阶段 2 测试连接及接入提交全部通过（`feed` 含图通过、`carts` 创建 `cart_de587a357e1d485e960f3cfc5f7e3fd1` 通过、鉴权 401 通过；阶段 3 `checkout` 返回预期 404 不判失败），0 失败、0 阻断缺陷、0 明文密钥泄露。
- **口径更正**：更正此前「400 是因为发布阶段为 1」的说法——R5 日志与 R2 复现已确认 `2026-12-22 17:23 CST` 时的 400 系缺少或非 UUID v4 的 `Idempotency-Key` 触发 `AgentSecurityFilter` 校验所致；当前平台购物车测试已通过。

---

## 二、本目录交付清单

| 路径 | 说明 |
| --- | --- |
| [`AG052-acceptance-report.md`](./AG052-acceptance-report.md) | `AG-052` 本地全栈零 Mock 独立验收报告 |
| [`AG061-acceptance-report.md`](./AG061-acceptance-report.md) | **`AG-061` / `G2` 阶段 2 公网与平台门禁独立验收报告（PASS / 正式关闭）** |
| [`gate-record.md`](./gate-record.md) | **`AG-061` / `G2` 阶段 2 公网门禁验收记录（模板 D，PASS / 正式关闭）** |
| [`screenshots/`](./screenshots/) | 12 张证据截图（`01`～`08` 为 `AG-052` 本地零 Mock；`09`～`11` 为 `AG-061` 公网真浏览器实测；`12-ag061-platform-stage2-connect.jpg` 为课程平台阶段 2 测试连接与接入更新脱敏截图） |
| [`json/`](./json/) | 8 份脱敏 JSON 证据（5 份 `AG-052` + 3 份 `AG-061` 公网探测与带密钥 Cart 全流程 E2E） |
| [`logs/`](./logs/) | 13 份脱敏日志（含 `ag061-public-stage2-probe.txt` 19/19 探测输出） |
