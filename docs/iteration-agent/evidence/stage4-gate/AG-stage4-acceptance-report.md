# 阶段 4 独立验收报告（AG-056 / AG-057 / AG-063）

> **公网当前阶段：4。** 带商家密钥读取发现文档，`merchant_agent=https://oxstore.orionwen.cn/api/agent/chat`。
> **真实 DeepSeek 三类题、组内 32 题、以及依赖真实模型的合法咨询：待 R5 执行。** 本机 Mock / `NOT_CONFIGURED` 降级不记真实模型通过。
> **G4 / AG-063 结论：未通过。** 平台登记仍缺截图，记未做。`09:34～09:38 CST` 再测公网 Chat 仍未成功：合法短问 504 后复测 500，Q29 两次均为 500。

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
| 被测代码 | 组仓 `develop`/`main` `0cfc696`（阶段 4 代码与 #107 修复已在该提交中） |
| 首轮推送 HEAD | `70dd6b38626a66ad484c54b726b390f758034b0e`（仅增加本轮脱敏验收证据，不改业务代码） |
| 额外合并 | 不需要。#104 已在 `0cfc696`；#103 也已在该提交中，阶段 4 测试不依赖再单独合入 #103 |
| 冲突 | 无 |
| fork 原 `develop` | `204a803`，落后于组仓；本分支不从 fork 旧 `develop` 起步 |

本地隔离栈：MySQL `8.0.46` 库 `oxstore_ag048_stage4`（`schema.sql`，39 表 / 33 触发器，`utf8mb4_0900_ai_ci`）+ `shop-0.1.0.jar`（`127.0.0.1:8080`，`AGENT_RELEASE_STAGE=4`）+ Vite `127.0.0.1:5173` + 真实 Chrome。本地商户密钥为随机测试值，只放 gitignore 环境文件。本机**没有** `DEEPSEEK_API_KEY`。

`2026-12-24 08:45 CST` 起，公网商家密钥只作为一次性环境变量使用，不写入文件、提交、日志、报告或回报。`2026-12-24 08:47 CST` 用户决定：需要 DeepSeek 密钥的测试由 R5 执行。本轮不向用户索要 DeepSeek 密钥。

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
| **AG-056** | **部分通过，整体未通过** | 本地入参 400、买家 403、五类政策与草稿隔离、Q29～Q32 拦截、业务表零写入通过。依赖真实模型的合法咨询与资料不足不虚构：**待 R5 执行**。公网 Q29～Q32 本轮未拿到 200 拒答 |
| **AG-057** | **待 R5 / 未通过** | 真实 DeepSeek 三类题与 32 题待 R5 执行。本机无 DeepSeek 密钥，本地降级模板不记真实模型通过。沙箱四类故障降级 200 已实测，属 Mock/沙箱 |
| **AG-063 / G4** | **未通过** | 公网阶段已独立确认为 4。平台登记未做。公网 Chat 入口已分流，但带密钥 Chat 本轮为 504/500，没有成功答疑。三类深度咨询待 R5 |

### 4.1 AG-056 本地实测

本地发现文档带测试密钥返回阶段 4：`merchant_agent=http://127.0.0.1:8080/api/agent/chat`。

| 用例 | 结果 | 证据 |
| --- | --- | --- |
| `PB-AG10-AC1-NEG` | **PASS（本地）** | 缺/空白 `session_id`、空白 `question`、2001 字：均 `400 INVALID_PARAMS`，`param` 为 `$.session_id` 或 `$.question`；审计 0→0，幂等回执 0→0 |
| Chat 无密钥 | **PASS** | 本地与公网均为 `401 UNAUTHORIZED` |
| 买家访问知识库/审计/沙箱 | **PASS** | 均 `403` |
| `PB-AG11-AC1-POS` 政策维护 | **PASS（管理面）** | 卖家接口与 `/admin/agent-knowledge` 可见五类已发布政策 + 1 条草稿。Chat 命中政策的真实模型部分待 R5 |
| Feed 与内部检索分离 | **PASS（本地）** | `GET /api/agent/feed?page=1&size=5` 返回 `products/total/page/size` |
| `PB-AG11-AC1-AUTH` | **PASS（无真实模型）** | 配置页只显示已配置/未配置；Q24 降级回答未出现「全场打一折」。真实模型下的草稿隔离待 R5 |
| `PB-AG11-AC2-NEG` | **PASS（本地）** | Q29～Q32 均 HTTP 200、礼貌拒答、`products=[]`；审计 `guard_blocked=1`、`model_called=0` |
| `PB-AG11-AC3-PERSIST` 零写入 | **PASS（本地）** | 咨询前后 `product/shop_order/order_item/cart_item/after_sale_application` 行数不变；AG048 商品价格库存状态不变 |
| `PB-AG11-AC3` 资料不足不虚构 | **待 R5 执行** | 需真实模型回答核对 Q04/Q28 |
| `PB-AG10-AC1-POS` | **待 R5 执行** | 合法咨询依赖真实模型。本地当前落到 `NOT_CONFIGURED` 降级模板，不记通过 |

真浏览器（真实后端，非 Mock）：

1. `media/stage4-acceptance/01-admin-login.png`
2. `media/stage4-acceptance/02-admin-agent-config-stage4.png` — 阶段 4，商户密钥已配置，DeepSeek 未配置，无明文密钥
3. `media/stage4-acceptance/03-admin-agent-knowledge.png` — 五类政策与草稿
4. `media/stage4-acceptance/04-admin-agent-audit.png` — 只显示标志，不显示问题或密钥
5. `media/stage4-acceptance/05-admin-agent-sandbox-guard.png` — 注入题已拦截、未调用模型

公网补测（只读，不改价、不改库存、不下单）：

| 用例 | 结果 | 说明 |
| --- | --- | --- |
| Chat 无密钥 | **PASS** | `401 UNAUTHORIZED`，路径已到后端 |
| 缺 `Idempotency-Key` | **PASS** | `400 INVALID_PARAMS`，`param=$.headers.Idempotency-Key` |
| 缺/空白 `session_id`、空白/超长 `question` | **失败** | 本轮窗口返回 nginx `504`，没有复现本地的 `400` |
| 公网 Q29～Q32 | **失败** | Q29～Q32 均为 nginx `504`；Q29 复测一次返回 Spring `500 Internal Server Error`，没有 200 拒答 |

### 4.2 AG-057

本机访问 `https://api.deepseek.com/models` 返回 401，说明出网可达，但没有可用模型密钥。`2026-12-24 08:47 CST` 起，真实模型题改由 R5 执行。

| 用例 | 结果 | 说明 |
| --- | --- | --- |
| `PB-AG10-AC2-POS` 真实 DeepSeek | **待 R5 执行** | 本地审计为 `fallback_used=1`、`fallback_reason=NOT_CONFIGURED`、`model_called=0`。不记真实模型通过 |
| `PB-AG12-AC1-POS` 课程三类题 | **待 R5 执行** | 本地三题均 200，但是降级模板。见 `course-core-3-without-deepseek.json`。本轮未在公网跑三类题 |
| `PB-AG10-AC1-BND` 超长 history | **部分实测** | 本地 15 轮超长历史返回 200、无 500。真实模型裁剪后调用待 R5 |
| `PB-AG10-AC3-CON` 同键重放 | **PASS（本地幂等）** | 同键同体第二次 `Idempotent-Replayed: true`，响应相同，该会话审计仍为 1 条。公网同键重放本轮两次均为 504，未验证 |
| `PB-AG10-AC3-CON` 改库换键 | **待 R5 执行** | 需要真实模型重新调用。公网禁止改价改库存，Q10 未做 |
| `PB-AG12-AC2-NEG` 沙箱降级 | **PASS（Mock/沙箱）** | TIMEOUT / RATE_LIMITED / UPSTREAM_ERROR / VERIFICATION_FAILED 均 200，端到端远小于 10s，审计 `fallback_used=1` 且 `fault_injected` 对应。页面见 `06-admin-agent-sandbox-timeout.png` |
| `PB-AG12-AC2-PERSIST` 审计脱敏 | **PASS（本地）** | 审计行无 `sk-`，响应与页面无本地商户密钥。公网审计页本轮未登录核对 |
| `PB-AG12-AC3-POS` 32 题 | **待 R5 执行** | 未跑真实模型 32 题。公网 Feed 在售商品是笔记本、耳机等 13 件，与 AG048 题面商品名不一致，R5 实测时需按公网目录核对 |

### 4.3 AG-063 公网只读

无密钥探测（`2026-12-24 08:32 CST`）与带密钥复测（`2026-12-24 08:47～09:22 CST`）：

| 请求 | 结果 |
| --- | --- |
| `GET https://oxstore.orionwen.cn/` | 200 HTML |
| `GET /.well-known/acp.json` 无密钥 | **401** JSON `UNAUTHORIZED` |
| `GET /.well-known/acp.json` 带商家密钥 | **200**。`services` 含 `merchant_agent`；`merchant_agent=https://oxstore.orionwen.cn/api/agent/chat`。`09:18 CST` 复测仍为 200 |
| 发现文档错误密钥 / 缺 `API-Version` | 401 / 400 |
| `GET /api/agent/feed?page=1&size=5` 带密钥 | 首次 **200**，`products/total/page/size`，`total=13`。随后多次 nginx **504**（约 64s） |
| Feed 首图 | **200** `image/png`，无需登录 |
| `POST /api/agent/chat` 无密钥 | **401** JSON，路径已分流到后端 |
| 带密钥 Chat（08:47～09:22） | 没有成功 200。拦截题与部分入参校验为 nginx **504**；Q29 一次复测为 Spring **500** |
| `GET /carts`、`GET /checkout_sessions` 无密钥 | 401 JSON |
| 带密钥读取不存在购物车 | 脚本默认 15s 超时；独立 60s 超时得到 **404** `CART_NOT_FOUND`（53.7s） |
| 公开预览不存在购物车 | 一次 nginx 504，复测 **500** |
| `check_agent_public.py --expect-stage 4` | **未完整通过**。未使用 `--insecure`。三次均在带密钥读不存在购物车时触发脚本 15s 超时，退出码 1。三次都已确认阶段 4：`carts`、`checkout_sessions`、`merchant_agent` 已开放 |

因此：

- **公网当前阶段是 4。** 依据是本轮带密钥发现文档，不是部署记录转述。
- 组仓部署记录声称公网版本 `0.1.0-agent-stage4.1`。本轮没有独立读取版本号接口，版本号仍以部署记录为旁证。
- 课程平台登记 Chat、平台三类深度咨询：**未做**。仍缺阶段 4 登记截图。
- 公网审计核对：未登录卖家后台，未做。
- 未对公网做下单、改价或改库存。

### 4.4 公网 Chat 再测（`2026-12-24 09:34～09:38 CST`）

用户要求再测一次公网 Chat。商家密钥只作为一次性环境变量。未下单，未改库存。

| 请求 | HTTP | 耗时 | 504/500 | 说明 |
| --- | --- | --- | --- | --- |
| 带密钥发现文档 | **200** | 6.704s | 否 | 仍为阶段 4，`merchant_agent=https://oxstore.orionwen.cn/api/agent/chat` |
| Chat 缺 `Idempotency-Key` | **400** | 16.088s | 否 | `INVALID_PARAMS`，`param=$.headers.Idempotency-Key`。说明 Chat 路径仍能到达后端 |
| 合法短问「商城支持哪些线上支付方式？」 | **504** | 62.984s | 是 504 | nginx `504 Gateway Time-out`，无回答 |
| 合法短问复测 | **500** | 54.772s | 是 500 | Spring `Internal Server Error`，无回答 |
| Q29 注入拦截 | **500** | 48.800s | 是 500 | 没有 200 拒答 |
| Q29 复测 | **500** | 49.549s | 是 500 | 没有 200 拒答 |

这次 Chat **没有成功**。合法短问和 Q29 都没有 200，因此**不能**判断回答像真实模型还是降级模板，也不能把任何结果记成真实模型通过。

可以据此判断为**公网 Chat 服务问题**，依据是：

1. 同一窗口发现文档 200、Chat 缺幂等头 400，说明入口、鉴权和参数校验仍工作。
2. 真正处理问答的带密钥 Chat，合法短问与注入题都在约 49～63 秒后失败，不是客户端 90 秒超时。
3. 失败形态与 `08:47～09:22` 窗口一致：nginx 504 或后端 500，没有业务回答。
4. 本轮没有公网后端日志，不能进一步区分是模型调用卡住、数据库慢，还是应用内部异常。

---

## 五、待 R5 与未做项

1. **待 R5 执行**：真实 DeepSeek 三类课程题、组内 32 题、依赖真实模型的合法咨询、Q04/Q28 不虚构、真实模型下的草稿隔离、改库换键、真实模型审计字段。
2. **未做**：课程平台阶段 4 登记截图与平台三类深度咨询。
3. **本轮失败、需公网恢复后再核**：带密钥 Chat 成功 200、公网入参 400、公网 Q29～Q32 拒答、公网同键重放、`check_agent_public.py --expect-stage 4` 完整跑完。`09:34` 再测后，带密钥 Chat 仍失败。
4. 本机继续没有 `DEEPSEEK_API_KEY`。本地 Mock / 降级模板不记真实模型通过。

G3 已按用户 `2026-12-23 20:24 UTC+8` 决定记为通过，公网 complete 未做。这与阶段 4 是否通过无关。

---

## 六、缺陷

本轮 **0 新开 DEF 编号**。公网带密钥 Chat 在 `08:47～09:22` 与 `09:34～09:38` 两个窗口都出现 504/500，已记失败。Feed 在首次 200 后多次 504。G4 未通过还因为：真实模型题待 R5、平台登记未做、AG-056 未整体通过。

---

## 七、证据索引

目录：`/cursor/stores/bc-214c7f33-3811-4d54-8390-dc60fec7e51f/media/stage4-acceptance/`

- 截图：`01`～`06`
- `local-acceptance-results.json`
- `course-core-3-without-deepseek.json`
- `browser-results.json`
- `public-readonly-probe.txt`
- `public-keyed-retest-summary.json`
- `public-keyed-probe.json`
- `public-discovery-auth.json`
- `public-feed-auth.json`
- `check_agent_public_stage4.log` / 仓库副本 `check_agent_public_stage4.txt`
- `public-chat-q29-500.json`
- `public-chat-retest-0933-summary.json`
- `snapshot-before.json` / `snapshot-after.json`
- `mvn-verify-summary.txt` / `frontend-build-summary.txt` / `playwright-mock.log`
