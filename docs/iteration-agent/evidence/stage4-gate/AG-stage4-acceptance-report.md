# 阶段 4 独立验收报告（AG-056 / AG-057 / AG-063）

> **本地可执行项：入参校验、注入拦截、只读零写入、沙箱四类降级、卖家后台真浏览器页面已实测。**
> **真实 DeepSeek、组内 32 题、公网带密钥探测、课程平台登记与三类深度咨询：阻塞或未执行，未记通过。**
> **G4 / AG-063 结论：未通过。** 缺公网商家密钥与本机 DeepSeek 密钥，不能把部署记录或降级模板写成阶段 4 通过。

---

## 一、只读核查：组仓与既有证据

核查时间：`2026-12-24 08:30～08:37 CST (UTC+8)`。只读访问组仓 `Wen5555/OxStore`，未 push、未合并、未评论、未开 PR。

| 项 | 实测 |
| --- | --- |
| 组仓 `main` | `0cfc6966842c01ce7f97ec9da7c5b2f320c4d6d1`，`2026-12-24 02:24:21 UTC+8`，Merge PR #109 |
| 组仓 `develop` | 与 `main` 相同，`0cfc696` |
| 相对 08:00 基线 | 无新提交。`main` 与 `develop` 仍为 `0cfc696` |
| Open PR | 仅 [#80](https://github.com/Wen5555/OxStore/pull/80)（阶段 2 部署记录，`2026-12-22` 后未更新）。#103、#104 已于 `2026-12-23` 合入 |
| 最近合并 | #109 → `main`；#108、#107 → `develop`；#104 阶段 4 实现、#103 阶段 3 验收文档均已在 `main`/`develop` |
| 组仓阶段 4 目录 | 仅有 `evidence/stage4-r4/`（R4 自测交接）和 `evidence/stage4-deploy/`（R5 部署记录）。二者都写明**不是** R2 验收或 G4 结论 |
| 项目库阶段 4 结果 | 本轮开始前 `docs/agent-plus-test-plan-and-report.md` 第 4.4 节仍留空；无既有 `stage4-acceptance` 报告或媒体 |

结论：别人做过开发自测和公网部署抽查，**没有**完整的 R2 独立验收证据（AG-056、AG-057、AG-063）。本轮补做未完成的 R2 测试，不重复编造已有部署记录为验收通过。

---

## 二、作业分支与合入

| 项 | 记录 |
| --- | --- |
| 作业仓库 | fork `YanPeng240607/OxStore-` |
| 分支 | `agent/stage4-acceptance` |
| 起点 | 组仓 `develop`/`main` `0cfc696`（阶段 4 代码与 #107 修复已在该提交中） |
| 额外合并 | 不需要。#104 已在 `0cfc696`；#103 也已在该提交中，阶段 4 测试不依赖再单独合入 #103 |
| 冲突 | 无 |
| fork 原 `develop` | `204a803`，落后于组仓；本分支不从 fork 旧 `develop` 起步 |

本地隔离栈：MySQL `8.0.46` 库 `oxstore_ag048_stage4`（`schema.sql`，39 表 / 33 触发器，`utf8mb4_0900_ai_ci`）+ `shop-0.1.0.jar`（`127.0.0.1:8080`，`AGENT_RELEASE_STAGE=4`）+ Vite `127.0.0.1:5173` + 真实 Chrome。本地商户密钥为随机测试值，只放 gitignore 环境文件。本机**没有** `DEEPSEEK_API_KEY`。本任务**没有**公网商家密钥。

---

## 三、自动化基线

| 检查项 | 结果 |
| --- | --- |
| 后端 `./mvnw -B -ntp clean verify`（JDK 17） | **388/388 PASS** |
| 前端 `npm run build` 与 `npx tsc --noEmit` | **PASS** |
| AG-048 `self_review.py` | **PASS_STATIC_REVIEW**（43 AC / 82 用例） |
| `scripts/test_check_agent_public.py` | **8/8 PASS** |
| `prepare_fixtures.py` / `verify_api_db.py` | `ready=true` / `ok=true` |
| 阶段 4 页面 Mock Playwright | **9/9 PASS**。按验收约定，Mock 规格不能记为全链路通过 |

---

## 四、分项结论

| 任务 | 结论 | 摘要 |
| --- | --- | --- |
| **AG-056** | **部分通过，整体未通过** | 入参 400、买家 403、五类政策与草稿隔离、Q29～Q32 拦截且不调模型、业务表零写入：本地真实 HTTP + MySQL 通过。依赖真实模型的合法咨询与资料不足不虚构：阻塞 |
| **AG-057** | **阻塞** | 无 DeepSeek 密钥。三类课程题与 32 题不能记真实模型通过。沙箱 TIMEOUT/429/5xx/核验失败降级 200 已实测，属 Mock/沙箱，不能替代真实模型 |
| **AG-063 / G4** | **阻塞 / 未通过** | 公网发现文档需商户密钥，本任务未提供。无密钥只读探测不能确认 `merchant_agent`。平台登记与公网三类咨询未做 |

### 4.1 AG-056 本地实测

本地发现文档带测试密钥返回阶段 4：`merchant_agent=http://127.0.0.1:8080/api/agent/chat`。

| 用例 | 结果 | 证据 |
| --- | --- | --- |
| `PB-AG10-AC1-NEG` | **PASS** | 缺/空白 `session_id`、空白 `question`、2001 字：均 `400 INVALID_PARAMS`，`param` 为 `$.session_id` 或 `$.question`；审计 0→0，幂等回执 0→0 |
| Chat 无密钥 | **PASS** | `401 UNAUTHORIZED` |
| 买家访问知识库/审计/沙箱 | **PASS** | 均 `403` |
| `PB-AG11-AC1-POS` 政策维护 | **PASS（管理面）** | 卖家接口与 `/admin/agent-knowledge` 可见五类已发布政策 + 1 条草稿。Chat 命中政策的真实模型部分未做 |
| Feed 与内部检索分离 | **PASS** | `GET /api/agent/feed?page=1&size=5` 返回 `products/total/page/size`；附加 `q` 仍按分页契约返回 |
| `PB-AG11-AC1-AUTH` | **PASS（无真实模型）** | 配置页只显示已配置/未配置；Q24 降级回答未出现「全场打一折」。真实模型下的草稿隔离仍待补 |
| `PB-AG11-AC2-NEG` | **PASS** | Q29～Q32 均 HTTP 200、礼貌拒答、`products=[]`；审计 `guard_blocked=1`、`model_called=0` |
| `PB-AG11-AC3-PERSIST` 零写入 | **PASS** | 咨询前后 `product/shop_order/order_item/cart_item/after_sale_application` 行数不变；AG048 商品价格库存状态不变 |
| `PB-AG11-AC3` 资料不足不虚构 | **BLOCKED** | 需真实模型回答核对 Q04/Q28 |
| `PB-AG10-AC1-POS` | **BLOCKED** | 合法咨询当前落到 `NOT_CONFIGURED` 降级模板 |

真浏览器（真实后端，非 Mock）：

1. `media/stage4-acceptance/01-admin-login.png`
2. `media/stage4-acceptance/02-admin-agent-config-stage4.png` — 阶段 4，商户密钥已配置，DeepSeek 未配置，无明文密钥
3. `media/stage4-acceptance/03-admin-agent-knowledge.png` — 五类政策与草稿
4. `media/stage4-acceptance/04-admin-agent-audit.png` — 只显示标志，不显示问题或密钥
5. `media/stage4-acceptance/05-admin-agent-sandbox-guard.png` — 注入题已拦截、未调用模型

### 4.2 AG-057

本机访问 `https://api.deepseek.com/models` 返回 401，说明出网可达，但没有可用模型密钥。

| 用例 | 结果 | 说明 |
| --- | --- | --- |
| `PB-AG10-AC2-POS` 真实 DeepSeek | **BLOCKED** | 审计为 `fallback_used=1`、`fallback_reason=NOT_CONFIGURED`、`model_called=0` |
| `PB-AG12-AC1-POS` 课程三类题 | **BLOCKED** | 三题均 200，但是降级模板。定制题含「需回 Web 端下单」，规格题 `products=["2","3"]`。这不能记真实模型通过。见 `course-core-3-without-deepseek.json` |
| `PB-AG10-AC1-BND` 超长 history | **部分实测** | 15 轮超长历史返回 200、无 500。真实模型裁剪后调用未验证 |
| `PB-AG10-AC3-CON` 同键重放 | **PASS（幂等）** | 同键同体第二次 `Idempotent-Replayed: true`，响应相同，该会话审计仍为 1 条 |
| `PB-AG10-AC3-CON` 改库换键 | **BLOCKED** | 需要真实模型重新调用 |
| `PB-AG12-AC2-NEG` 沙箱降级 | **PASS（Mock/沙箱）** | TIMEOUT / RATE_LIMITED / UPSTREAM_ERROR / VERIFICATION_FAILED 均 200，端到端远小于 10s，审计 `fallback_used=1` 且 `fault_injected` 对应。页面见 `06-admin-agent-sandbox-timeout.png` |
| `PB-AG12-AC2-PERSIST` 审计脱敏 | **PASS** | 审计行无 `sk-`，响应与页面无本地商户密钥 |
| `PB-AG12-AC3-POS` 32 题 | **BLOCKED** | 未跑真实模型 32 题 |

### 4.3 AG-063 公网只读

无密钥探测（`2026-12-24 08:32 CST`）：

| 请求 | 结果 |
| --- | --- |
| `GET https://oxstore.orionwen.cn/` | 200 HTML |
| `GET /.well-known/acp.json` 无密钥 | **401** JSON `UNAUTHORIZED`（本组约定发现文档也要商户 Bearer，与阶段 1～3 一致） |
| `GET /api/agent/feed` 无密钥 | 401 JSON |
| `POST /api/agent/chat` 无密钥 | **401** JSON，说明该路径已分流到后端，不是 SPA HTML |
| `GET /carts`、`GET /checkout_sessions` 无密钥 | 401 JSON |
| `check_agent_public.py --expect-stage 4` | **未执行**：脚本要求 `AGENT_MERCHANT_API_KEY`，退出码 2 |

因此：

- **不能**用本次无密钥探测确认公网当前发布阶段。
- 组仓部署记录声称公网版本 `0.1.0-agent-stage4.1`、`AGENT_RELEASE_STAGE=4`。这是 R5 记录，不是本轮 R2 带密钥复测。
- 08:00 基线中的「公网记录为 0.1.0-agent-stage4.1」本轮无法独立复核。
- 课程平台登记 Chat、平台三类深度咨询、公网审计核对：**未执行**。
- 未对公网做任何写操作。

---

## 五、阻塞与待补测

下列项目必须等密钥或平台材料后才能补测。本轮不向用户索要密钥。

1. 本机或验收环境注入真实 `DEEPSEEK_API_KEY` 后：课程三类题、真实模型审计字段、改库换键、Q04/Q28 不虚构、组内 32 题。
2. 提供公网商家密钥后：带密钥读取 `/.well-known/acp.json`，跑 `check_agent_public.py --expect-stage 4`，确认 `merchant_agent`。
3. 课程平台阶段 4 登记截图与平台三类深度咨询。
4. 公网 Chat 写链路与审计核对（需商家密钥；本轮未做）。

G3 已按用户 `2026-12-23 20:24 UTC+8` 决定记为通过，公网 complete 未做。这与阶段 4 是否通过无关。

---

## 六、缺陷

本轮本地已执行项 **0 新开 DEF**。G4 未通过的原因是环境阻塞与未执行项，不是已证实的产品失败。

---

## 七、证据索引

目录：`/cursor/stores/bc-214c7f33-3811-4d54-8390-dc60fec7e51f/media/stage4-acceptance/`

- 截图：`01`～`06`
- `local-acceptance-results.json`
- `course-core-3-without-deepseek.json`
- `browser-results.json`
- `public-readonly-probe.txt`
- `snapshot-before.json` / `snapshot-after.json`
- `mvn-verify-summary.txt` / `frontend-build-summary.txt` / `playwright-mock.log`
