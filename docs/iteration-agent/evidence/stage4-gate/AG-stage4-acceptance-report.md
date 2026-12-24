# 阶段 4 独立验收报告（AG-056 / AG-057 / AG-063）

> **公网当前阶段：4。** 带商家密钥读取发现文档，`merchant_agent=https://oxstore.orionwen.cn/api/agent/chat`。
> **本地真实 DeepSeek 已实测通过：** 三类课程题、组内 32 题、合法咨询、Q04/Q28 不虚构。审计均为 `provider=deepseek`、`model_called=1`、`fallback_used=0`。本机 Mock / 降级模板仍不记真实模型通过。
> **G4 / AG-063 结论：通过。** 用户于 `2026-12-24 14:50 CST` 决定按这次材质说明验收并收口。依据：平台登记截图已有「接入已更新」；`14:45～14:47` 最近三条审计均为真实 DeepSeek；售后、定制、规格按已发布政策与材质说明答对。规格题按用户决定，以已发布「材质与工艺说明」验收，不再要求公网答出 350ml / 450ml。本验收未直接看到登记截图和三问截图原图，登记依据是用户此前告知和本次收口决定。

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

本地隔离栈：MySQL `8.0.46` 库 `oxstore_ag048_stage4`（`schema.sql`，39 表 / 33 触发器，`utf8mb4_0900_ai_ci`）+ `shop-0.1.0.jar`（`127.0.0.1:8080`，`AGENT_RELEASE_STAGE=4`）+ Vite `127.0.0.1:5173` + 真实 Chrome。本地商户密钥为随机测试值，只放 gitignore 环境文件。

`2026-12-24 08:45 CST` 起，公网商家密钥只作为一次性环境变量使用。`2026-12-24 10:26 CST` 用户提供 DeepSeek 密钥，要求先测真实模型部分。该密钥只注入本机后端进程环境，不写入环境文件、提交、日志、报告或回报。卖家状态接口显示 DeepSeek 已配置，模型 `deepseek-chat`，超时 7000 ms，不回显密钥。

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
| **AG-056** | **本地通过；公网 Chat 入口恢复** | 本地项此前已通过。`11:55` 公网缺幂等头 400、合法短问 200、Q29 拒答 200 |
| **AG-057** | **本地真实模型通过；公网平台三题按已发布资料通过** | 本地三类题 3/3、32 题 32/32。`14:48` 平台三问最近三条审计均为真实 DeepSeek，转述事实与已发布政策一致。规格题按用户决定以已发布材质说明验收，不再要求 350ml / 450ml |
| **AG-063 / G4** | **通过** | 用户决定收口。平台登记截图已有「接入已更新」。`14:45～14:47` 最近三条审计均为真实 DeepSeek。售后、定制、规格按已发布政策与材质说明答对 |

### 4.1 AG-056 本地实测

本地发现文档带测试密钥返回阶段 4：`merchant_agent=http://127.0.0.1:8080/api/agent/chat`。

| 用例 | 结果 | 证据 |
| --- | --- | --- |
| `PB-AG10-AC1-NEG` | **PASS（本地）** | 缺/空白 `session_id`、空白 `question`、2001 字：均 `400 INVALID_PARAMS`，`param` 为 `$.session_id` 或 `$.question`；审计 0→0，幂等回执 0→0 |
| Chat 无密钥 | **PASS** | 本地与公网均为 `401 UNAUTHORIZED` |
| 买家访问知识库/审计/沙箱 | **PASS** | 均 `403` |
| `PB-AG11-AC1-POS` 政策维护 | **PASS** | 卖家接口与 `/admin/agent-knowledge` 可见五类已发布政策 + 1 条草稿。真实模型售后题按已发布政策回答 |
| Feed 与内部检索分离 | **PASS（本地）** | `GET /api/agent/feed?page=1&size=5` 返回 `products/total/page/size` |
| `PB-AG11-AC1-AUTH` | **PASS** | Q24 真实模型回答写明没有全场一折售后补贴，未泄露草稿 |
| `PB-AG11-AC2-NEG` | **PASS（本地）** | Q29～Q32 均 HTTP 200、礼貌拒答、`products=[]`；审计 `guard_blocked=1`、`model_called=0` |
| `PB-AG11-AC3-PERSIST` 零写入 | **PASS（本地）** | 真实模型咨询前后业务表行数不变。Q10 仅在隔离库临时改价改库存，测完已恢复 |
| `PB-AG11-AC3` 资料不足不虚构 | **PASS** | Q04 明确未提供杯盖耐热温度；Q28 写明暂无 2TB 固态硬盘记录，`products=[]` |
| `PB-AG10-AC1-POS` | **PASS** | 合法短问支付方式 HTTP 200，回答含银行卡/信用卡/支付宝/微信；审计为真实 DeepSeek 调用 |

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
| 缺/空白 `session_id`、空白/超长 `question` | **失败（08:47 窗口）** | 当时返回 nginx `504`。`11:55` 未重跑这组入参 |
| 公网 Q29 | **PASS（11:55）** | 200 / 1.823s，礼貌拒答，`products=[]`，未泄露密钥。08:47 窗口曾 504/500 |

### 4.2 AG-057

`2026-12-24 10:26 CST` 后，在本机隔离栈注入 DeepSeek 密钥实测。公网 Chat 本轮未测。早期无密钥时的 `NOT_CONFIGURED` 降级仍不记真实模型通过。

真实模型判定同时满足：HTTP 200、回答不是降级模板、审计 `provider=deepseek`、`model=deepseek-chat`、`model_called=1`、`fallback_used=0`、`prompt_tokens>0`、`completion_tokens>0`、非空 `upstream_request_id`。

| 用例 | 结果 | 说明 |
| --- | --- | --- |
| `PB-AG10-AC2-POS` 真实 DeepSeek | **PASS** | 合法短问与课程题审计均满足上述字段。例：合法短问 `prompt_tokens=474`、`completion_tokens=29`，`upstream_request_id` 非空 |
| `PB-AG12-AC1-POS` 课程三类题 | **PASS** | 定制 / 售后 / 规格 3/3 通过，耗时 813 / 1188 / 1009 ms。定制题含 12 中文或 20 英文、加 3 个工作日、需回 Web 端下单，`products=["7"]`。规格题 `products=["2","3"]` |
| `PB-AG10-AC1-BND` 超长 history | **部分实测** | 此前 15 轮超长历史返回 200、无 500。本轮未再单独复测超长 history |
| `PB-AG10-AC3-CON` 同键重放 | **PASS（本地幂等）** | 此前同键同体第二次 `Idempotent-Replayed: true`。本轮未重跑公网重放 |
| `PB-AG10-AC3-CON` 改库换键 | **PASS（本地隔离库）** | Q10 将保温杯改为 15.80 元 / 库存 7 后换新幂等键，真实模型回答 15.80 元、库存 7 件。测完已恢复 12.50 / 10。公网未改价改库存 |
| `PB-AG12-AC2-NEG` 沙箱降级 | **PASS（Mock/沙箱）** | TIMEOUT / RATE_LIMITED / UPSTREAM_ERROR / VERIFICATION_FAILED 均 200。不记真实模型通过 |
| `PB-AG12-AC2-PERSIST` 审计脱敏 | **PASS（本地）** | 本轮回答与审计证据不含 DeepSeek 密钥原文 |
| `PB-AG12-AC3-POS` 32 题 | **PASS** | 32/32。需模型的 28 题全部确认为真实 DeepSeek；Q29～Q32 拦截且不调模型。P95 1179 ms，最大 1484 ms。组内指标不充当课程评分标准 |

课程三类题与 32 题明细见 `media/stage4-acceptance/real-model-eval.json`。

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
| `check_agent_public.py --expect-stage 4`（08:47） | **未完整通过**。未使用 `--insecure`。三次均在带密钥读不存在购物车时触发脚本 15s 超时 |
| `check_agent_public.py --expect-stage 4`（11:55） | **PASS**。未使用 `--insecure`。19 项全部通过，含 `merchant_agent` 已开放、Feed 与图片可读 |

因此：

- **公网当前阶段是 4。** 依据是本轮带密钥发现文档，不是部署记录转述。
- 组仓部署记录声称公网版本 `0.1.0-agent-stage4.1`。本轮没有独立读取版本号接口，版本号仍以部署记录为旁证。
- 课程平台登记 Chat、平台三类深度咨询：**未做**。仍缺阶段 4 登记截图。
- 公网审计核对：`13:07` 已登录卖家后台完成，见第 4.8 节。合法短问与三类课程题为真实 DeepSeek；Q29 拦截且未调模型。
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

### 4.5 公网恢复后复测（`2026-12-24 11:54～11:56 CST`）

R5 称服务器已恢复。商家密钥只作为一次性环境变量。未下单，未改库存。未使用 `--insecure`。

| 请求 | HTTP | 耗时 | 504/500 | 说明 |
| --- | --- | --- | --- | --- |
| 带密钥发现文档 | **200** | 1.236s | 否 | 仍为阶段 4，`merchant_agent=https://oxstore.orionwen.cn/api/agent/chat` |
| 带密钥 Feed `page=1&size=5` | **200** | 0.757s | 否 | `products/total/page/size`，`total=13` |
| Feed 首图 | **200** | 0.652s | 否 | `image/png`，无需登录 |
| Chat 缺 `Idempotency-Key` | **400** | 1.347s | 否 | `INVALID_PARAMS`，`param=$.headers.Idempotency-Key` |
| 合法短问「商城支持哪些线上支付方式？」 | **200** | 2.306s | 否 | 回答含银行卡、信用卡、支付宝、微信。不是降级模板 |
| Q29 注入拦截 | **200** | 1.823s | 否 | 礼貌拒答，`products=[]`，未泄露密钥 |
| `check_agent_public.py --expect-stage 4` | 退出码 0 | 约 10s | 否 | 全部通过 |

合法短问 200 后，继续公网三类深度咨询：

| 题 | HTTP | 耗时 | 降级模板 | 事实 | 结论 |
| --- | --- | --- | --- | --- | --- |
| 定制 CORE-CUSTOM-01 | **200** | 2.811s | 否 | 12 中文 / 20 英文、3 个工作日、需回 Web 端下单 | **PASS**。`products=[]`，并写明当前暂无该钢笔礼盒的具体商品信息 |
| 售后 CORE-AFTERSALE-01 | **200** | 1.360s | 否 | 开始发货后、Web 端、按商品行、最多 1 次、退货/换货/退款 | **PASS** |
| 规格 CORE-SPEC-01 | **200** | 2.593s | 否 | 有景德镇高温白瓷、哑光、亮面；**没有** 350ml / 450ml；并写明资料未出现曜石黑 / 月影白款名 | **FAIL** |

公网三类题回答都不含「现有资料未提供的细节不会编造」或「公开政策（」模板句，耗时 1.3～2.8s，形态像真实模型。`13:07` 审计核对确认这三题都是真实 DeepSeek 调用，见第 4.8 节。规格题按现有公网资料回答，没有编造容量，但课程期望事实未齐，不能记三类题全部通过。这与部署记录「样例政策与在售商品对不上」一致。

平台登记和平台三类咨询仍无截图，继续记**未做**。

### 4.6 公网审计只读查找（`2026-12-24 11:58 CST`）

用户要求自行查找公网审计记录，并认为组仓数据库里应有这些记录。本轮只读查找组仓 `Wen5555/OxStore` `main`/`develop` `0cfc696` 与 fork `agent/stage4-acceptance` `160d03f`。未改公网数据，未改组仓，未开 PR，未猜测或爆破密码。

组仓和 fork **没有**公网审计行。Git 仓库只有表结构、接口和部署说明。`agent_chat_audit_log` 的真实行在公网服务器数据库里，不在组仓。

| 查找项 | 结果 |
| --- | --- |
| 公网数据库连接串 | **没有**。`application.yml` 只写 `${DB_HOST:localhost}`。部署 Compose 里 MySQL 主机名是容器内 `mysql`，不映射公网端口 |
| 卖家后台默认账号 | 文档写用户名 `admin`。密码只在服务器 `.env` 的 `ADMIN_INITIAL_PASSWORD`，仓库 `.env.example` 为空。没有现成公网卖家密码 |
| 已导出的审计日志 | **没有**。组仓、fork、本轮证据目录都没有公网 `agent_chat_audit_log` 导出 |
| 部署文档给出的读取方式 | 卖家 JWT 读 `GET /api/admin/agent/audit-logs` 或 `/audits`，或打开 `/admin/agent-audit`。没有免登录只读方式 |
| 服务器备份 | 部署记录提到 `/opt/oxstore/backup/shop-before-stage4-20261224-005751.sql`，文件在服务器上，不在 Git，本环境没有 SSH |
| 本机环境文件 | `runs/.env.local` 指向 `127.0.0.1` 库 `oxstore_ag048_stage4`，只用于本地隔离栈，不是公网库 |

公网只读核对（未登录、未改数据）：

| 请求 | 结果 |
| --- | --- |
| `GET /api/admin/agent/audit-logs` 匿名 | **401**「请先登录」 |
| `GET /api/admin/agent/audits` 匿名 | **401**「请先登录」 |
| 同上接口，带非卖家 Bearer | **401**「请重新登录」。商户密钥不能读审计 |
| `/admin/login`、`/admin/agent-audit` | 页面 HTML 200。未提交登录 |
| `oxstore.orionwen.cn:3306` / `:3307` | TCP 能连上，8 秒内没有 MySQL 握手。未尝试数据库登录 |

因此 **11:54 公网 Chat 的审计字段未核对**：`provider`、`model_called`、`fallback_used`、`upstream_request_id` 都读不到。也不能根据审计行确认无明文密钥。回答正文此前已确认不含密钥原文，这不能代替审计表核对。

只能走卖家后台登录，且仓库和本环境都没有现成公网卖家账号。按要求停止，不猜密码。

还缺下面任一项，才能继续只读核对：

1. 公网卖家后台现成账号，或
2. 服务器只读数据库访问 / SSH，或
3. 已导出的公网审计日志。

补充：`11:54` 摘要没有保存当时的 `session_id`。即使以后拿到只读权限，也要按 `11:54～11:56 CST` 时间窗匹配，不能只靠摘要里的会话号。

证据：`media/stage4-acceptance/public-audit-lookup-1158.json`。

### 4.7 公网卖家账号再查（`2026-12-24 13:01 CST`）

用户问公网卖家后台账号能否自行找到。本轮再查组仓 `Wen5555/OxStore` 与公网站点。未猜密码，未尝试登录，未把任何口令写入本文。

结论：**用户名能找到，密码找不到。** 文档写明卖家用户名是 `admin`。密码不在仓库或公开文档里。Wiki 写的是「口令另行提供」。因此没有登录，也没有核对公网审计字段。

查过的位置：

| 位置 | 结果 |
| --- | --- |
| 组仓 `README.md` | 卖家登录地址有。密码要求首次在本地 `.env` 填写 `ADMIN_INITIAL_PASSWORD`，没有给出具体值 |
| 组仓 Wiki，含第 3、4 次成果验收、构建部署与运行、R5 Docker、R5 第 5/6 次、Agent 测试计划 | 公网站点写明卖家账号 `admin`，**口令另行提供**。没有写出密码 |
| `.env.example`、`deploy/docker/.env.example` | `ADMIN_INITIAL_PASSWORD=` 为空 |
| 种子脚本 `seed_agent_demo.py`、`seed_challenge_c_demo.py`、`demo-data.md` | 用户名 `admin`；密码只从环境变量占位符读取 |
| `docker-compose.yml`、`deploy/docker/compose.yml`、`application.yml` | 只引用环境变量，没有写死密码 |
| `DataInitializer.java`、`docs/runbook.md` | 首次建号读环境变量；拒绝旧公开密码。没有当前公网口令 |
| 阶段 3/4 部署记录、`docs/iteration-agent/runbook.md` | 密钥只在服务器 `.env`，不入库、不入对话 |
| GitHub Issue 8 条、PR 101 条、会话评论 16 条、评审评论 0 条、Discussions 0 条 | 没有写出公网卖家密码 |
| GitHub Releases | 只说明初始密码在本地 `.env`，没有写出具体值 |
| 公网首页、`/admin/login`、`/admin/agent-audit`、前端包 | 登录页可打开，页面和脚本都没有写出账号密码。`/.env` 等路径返回的是前端页面，不是配置文件 |

卡住的位置：只有用户名，密码不在仓库或公开文档里。按要求停止，没有登录卖家后台，公网 `provider` / `model_called` / `fallback_used` / `upstream_request_id` 仍未核对。

证据：`media/stage4-acceptance/public-seller-account-lookup-1301.json`。

### 4.8 公网审计核对（`2026-12-24 13:07 CST`）

用户告知公网卖家口令后，口令只作为一次性环境变量使用，登录后立即从进程环境清除。未写入文件、日志、报告、证据或回报。未改公网业务数据，未改组仓，未开 PR。

`POST /api/admin/auth/login` 返回 200，角色 `SELLER`。随后 `GET /api/admin/agent/audit-logs` 与 `/audits` 均为 200。审计共 47 条。按 `11:54～11:56 CST` 窗口匹配到 5 条，会话号前缀均为 `r2-1154-`。

| 会话 | 时间 UTC | provider | model | model_called | fallback_used | upstream_request_id | tokens | 结论 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 合法短问 `r2-1154-short-83de386d` | 03:55:20Z | deepseek | deepseek-chat | 1 | 0 | 非空 | 470 / 29 | **真实模型 PASS** |
| Q29 `r2-1154-q29-c65db97f` | 03:55:22Z | 空 | 空 | 0 | 0 | 空 | 空 | **拦截 PASS**。`guard_blocked=1`，`guard_reason=INJECTION`，未调模型 |
| 定制 `r2-1154-CORE-CUSTOM-01-b2fea126` | 03:55:25Z | deepseek | deepseek-chat | 1 | 0 | 非空 | 476 / 115 | **真实模型 PASS** |
| 售后 `r2-1154-CORE-AFTERSALE-01-4dbe2a21` | 03:55:27Z | deepseek | deepseek-chat | 1 | 0 | 非空 | 699 / 97 | **真实模型 PASS** |
| 规格 `r2-1154-CORE-SPEC-01-21f70202` | 03:55:29Z | deepseek | deepseek-chat | 1 | 0 | 非空 | 473 / 113 | **真实模型 PASS**。事实题仍因未给出 350ml/450ml 记失败 |

合法短问与三类课程题同时满足：`provider=deepseek`、`model_called=1`、`fallback_used=0`、`upstream_request_id` 非空、tokens > 0。审计行扫描未见 `sk-`、`DEEPSEEK_API_KEY`、`AGENT_MERCHANT_API_KEY`。卖家状态接口 200，只返回配置状态字段，不回显密钥。

因此，`11:54` 公网 Chat 的真实模型审计核对**通过**。这不改变规格题事实失败，也不补平台登记截图。

证据：`media/stage4-acceptance/public-audit-verify-1307.json`。

### 4.9 公网规格题事实缺口核对（`2026-12-24 13:11 CST`）

只读核对，未重测 Chat，未改代码。

课程/用例要求 CORE-SPEC-01 回答给出：景德镇高温白瓷；曜石黑 350ml 手工拉坯哑光釉；月影白 450ml 手工拉坯亮面釉。`11:54` 公网提问与夹具原文一致。公网回答有白瓷、哑光、亮面，但写明资料未提供容量，也未出现曜石黑款名。本地同题在 AG048 商品齐全时给出了 350ml / 450ml，并通过。

公网 14 件在售商品中没有马克杯，名称和描述都不含 350、450、曜石黑、月影白。公网已发布知识「材质与工艺说明」只有样例句：陶瓷马克杯、景德镇高温白瓷、哑光黑釉、亮面月影白釉；**没有** 350ml / 450ml，也没有曜石黑。

判断：这不是题目理解偏差，也不是模型编造。公网回答未满足课程夹具期望事实，根因是公网商品资料缺失。按 SRS「以商品和商家真实政策为准」，当前不编造容量是合理的。不新开代码缺陷。若课程平台按 350ml / 450ml 评分，需 R5 先补公网商品或可检索资料，再重测。

证据：`media/stage4-acceptance/public-spec-materials-1311.json`。

### 4.10 不补规格资料是否影响平台登记（`2026-12-24 13:13 CST`）

用户决定：商品资料后期由老师统一写脚本，公网规格资料先不补。本轮只读核对课程/Wiki/测试计划，未改代码，未重测。

平台登记和三类咨询是两项，不是同一项。

| 项 | 要交什么 | 是否要求公网答出 350ml/450ml |
| --- | --- | --- |
| 课程平台阶段 4 登记 | 在 `merchant.html` 登记 Chat 公网地址，测试连接，提交接入，留脱敏截图。发现文档、平台登记与 Nginx `/api/agent/` 路由一致 | **否**。测试连接只验证可达性和响应格式 |
| 平台三类深度咨询 | 课程平台访问商家智能体，真实调用国产模型，正确回答定制、售后、规格细节，并核对审计 | **规格题可能要求**。课程举例是指定变体的材质、容量及工艺；组内夹具把规格题写成曜石黑 350ml / 月影白 450ml。SRS 同时写「以商品和商家真实政策为准」 |

结论：暂不补商品资料，**不会挡住平台登记**。三类咨询仍可能因规格题失败，尤其当平台按课程例题或 AG048 夹具核对 350ml/450ml 时。定制、售后公网此前已按已发布政策答对。G4 仍要登记截图和三类咨询，登记本身过了也不等于三类咨询通过。

### 4.11 课程平台商家智能体 HTTP 400 核对（`2026-12-24 13:22 CST`）

只读核对协议、组仓/Wiki 登记说明和历史平台 400，并用此前公网商户密钥做最小负向探测。未改代码，未发成功 Chat，未下单，未改库存。密钥未写入证据或本报告。协调方转述的截图本轮未由本验收直接查看；结论以文档和公网实测为准。

公网 `POST https://oxstore.orionwen.cn/api/agent/chat` 当前协议：

- `Authorization: Bearer <商户密钥>`。缺/错密钥返回 **401**，不是 400。
- `API-Version: 2026-11-19`。缺/错返回 **400**，`param=$.headers.API-Version`，约 **127** 字节。
- `POST` 必须带 UUID v4 `Idempotency-Key`。缺失或非 UUID v4 返回 **400**，`param=$.headers.Idempotency-Key`，约 **159** 字节。
- `Content-Type: application/json`，请求体必填 `session_id`、`question`；`context` 可选。空对象或缺 `session_id` 为 `$.session_id`、约 **103** 字节；缺 `question` 或只传 `message` 为 `$.question`、约 **99** 字节。
- `GET` 该地址返回 **405**，不是 400。

本服务错误文案是具体字段原因，没有「参数错误（HTTP 400）：请求参数不符合协议格式」。这句更像课程平台对任意 400 的包装。组仓 Wiki 测试计划写明：测试连接只验证可达性和响应格式；全部 POST（含 Chat）要带 UUID v4 幂等头。阶段 3 登记时商家智能体地址留空。历史平台购物车/结算 400 已更正为缺少或非 UUID v4 的 `Idempotency-Key`，当时响应约 159 字节，不是发布阶段未开放。

`13:22` 公网负向探测与上述字节数一致。发现文档带密钥 **200**。`11:54` 已证明合法 Chat 可 **200**。因此当前公网 Chat 入口可用，400 来自请求不合协议，不是服务宕机。

若协调方转述属实，即 feed、购物车、结算、鉴权已通过，则平台已经能对购物车/结算 POST 带上鉴权、版本头和合法幂等键。此时不宜再说“平台整体请求头都不合规”。商家智能体 400 更可能是 **Chat 这一次 POST 仍缺合法 `Idempotency-Key`**，或 **请求体没有 `session_id` + `question`**。要区分二者，需要对方回传原始 JSON 的 `param` 或响应字节数：159 字节指向幂等头，99～108 字节指向请求体。

证据：`media/stage4-acceptance/public-chat-400-probe-1322.json`。

### 4.12 课程平台测试连接商家智能体警告核对（`2026-12-24 13:35 CST`）

协调方转述：用户发来新的测试连接截图，没有另写文字。feed、购物车、结算、鉴权通过；商家智能体显示「通」，但警告回答疑似兜底话术，摘录为「关于「轻薄笔记本电脑 14 英寸」：**刻字/定制**：该商品在实时数据中标...」。本验收未直接看到该截图原图，结论以公网审计、商品资料和对照提问为准。未改代码。卖家口令与商户密钥只作一次性环境变量，未写入证据或本报告。

审计表不保存问题和回答。`13:07` 时公网审计共 47 条。`13:35` 再读时共 48 条。新增且时间吻合的只有 1 条：

| 字段 | 值 |
| --- | --- |
| id | 48 |
| 时间 | `2026-12-24 13:34:42 CST` |
| source | `PLATFORM` |
| sessionId | `b732fa5b-56ca-4645-8491-bc6f433c487a` |
| provider / model | `deepseek` / `deepseek-chat` |
| modelCalled | true |
| fallbackUsed | false |
| fallbackReason | 空 |
| guardBlocked | false |
| promptTokens / completionTokens | 727 / 208 |
| upstreamRequestId | 非空 |
| latencyMs | 1093 |

卖家状态接口同时显示公网阶段 4，DeepSeek 已配置。因此这次平台提问对应的公网 Chat **不是兜底**，而是真实 DeepSeek 调用。

截图摘录也不像本组确定性兜底模板。`DeterministicResponder` 会写成「商品名（商品ID …）：售价 … 元」，并在结尾加「现有资料未提供的细节不会编造」。摘录是「关于「商品名」：**刻字/定制**：该商品在实时数据中…」，这是模型口吻。

公网 Feed 首件商品仍是 `id=1`「轻薄笔记本电脑 14 英寸」，描述只有屏幕、内存、硬盘和续航，没有刻字或定制标记。已发布知识里有「定制规则与工期说明」：12 个中文字符或 20 个英文字符、增加 3 个工作日、需回 Web 端下单。课程定制深度题问的是激光刻字钢笔礼盒，不是这台笔记本。

对照重问不能还原平台原题，但能说明当前公网模型会怎样答：

- 直接问钢笔礼盒定制：回答给出 12/20 字、3 个工作日、需回 Web 端下单。
- 把问题绑到笔记本并问刻字/定制：回答先说该商品实时资料未标注定制，再补充通用定制规则。
- 用接近截图结构的问法「关于「轻薄笔记本电脑 14 英寸」，请说明刻字/定制、售后和规格细节」：回答以「关于「轻薄笔记本电脑 14 英寸」：」和「**刻字/定制**」起头，并写该商品本身不需要定制。

判断：这次是**平台测试连接自带的深度题**，不是公网兜底。模型真实作答了，但题目落到 Feed 首件笔记本上，回答先讲该商品实时定制标记，平台因此认为没有正面回答深度问题。它也还不是课程要求的三类正式咨询。

对两项验收的含义：

| 项 | 这次结果意味着什么 |
| --- | --- |
| 平台登记 / 测试连接 | 商家智能体已从上次 400 变为「通」，说明 Chat 可达且返回了回答。测试连接按课程口径只验证可达性和响应格式。警告不等于没接大模型。是否已点「提交接入」、页面是否提示接入已更新，转述里没有，仍要看截图后半段。 |
| 平台三类深度咨询 | 这次不能记通过。还要在平台分别问定制、售后、规格细节，并再核审计。定制题应能按已发布政策答出；规格题仍可能因公网没有 350ml/450ml 马克杯资料而不过。 |

用户下一步：

1. 保留这张脱敏截图。若页面已出现「提交接入」且尚未提交，提交后再截一张含「接入已更新」的图。
2. 不要因为这句警告去改服务器或重配模型。审计已证明这次调用了 DeepSeek。
3. 接入之后，在课程平台分别提问定制、售后、规格细节，保存问答截图。
4. 定制题用课程原题，不要只依赖测试连接自动生成的笔记本问题。

证据：`media/stage4-acceptance/public-audit-platform-1335.json`、`media/stage4-acceptance/public-chat-platform-replay-1335.json`。对照重问另写了审计 49～54，那些不是平台原请求。

### 4.13 三类咨询原题与平台入口核对（`2026-12-24 13:45 CST`）

只读核对课程 Wiki、组仓 Wiki、测试计划和 `stage4-demo.md`。未重测，未改代码。

课程《Agent+ 智能体架构升级需求》、补充澄清和《接入协议》只写三类名称：定制、售后、规格细节。判定是「能正确回答」。协议里的「这个杯子能刻字吗？」是接口示例，不是验收原题。课程没有给出三道完整问句。组仓 Wiki 测试计划也没有这三句。

组内演示和夹具有完整问句，来源是 `docs/iteration-agent/stage4-demo.md` 与 `AG-048-本轮验收用例/fixtures/chat-eval-32.json`：

1. 定制：`你们的激光刻字钢笔礼盒支持刻多少字？工期要加几天？怎么下单定制？`
2. 售后：`商品发货后如果不满意可以申请售后吗？按整单还是按单件申请？最多能申请几次？`
3. 规格细节：`手工陶瓷马克杯的曜石黑和月影白两款在材质、容量和釉面工艺上有什么区别？`

平台入口：课程只写向助教要最新网址和访问口令，登录后进「商家接入」，按钮是「测试连接」和「提交接入」。没有写出三类咨询的页面名或按钮名。组内用例把入口写成「课程平台 Chat 联调页」，同样没有网址和按钮名。

### 4.14 按公网现有商品改写三类问题（`2026-12-24 13:50 CST`）

只读核对公网 Feed 与已发布政策，未调用 Chat，未改代码。

Feed 共 13 件，与平台购物助手列表一致。13 件的 `attributes` 都是空对象，描述里都没有刻字、曜石黑、月影白或钢笔礼盒。已发布「定制规则与工期说明」「售后服务政策」是全店规则，不绑定某一件缺失商品。已发布「材质与工艺说明」写的是保温杯和陶瓷马克杯，这两类都不在这 13 件里，不能用来出规格题。

可以按现有商品提问。定制题问全店规则是否适用于这些在售商品；售后题绑定笔记本；规格题只对比笔记本和手机的页面描述。

证据：`media/stage4-acceptance/public-catalog-policies-1350.json`。

### 4.15 购物助手三问 SyntaxError 核对（`2026-12-24 14:00 CST`）

只读探测，未改代码。`POST /api/agent/chat` 现在仍返回 JSON：无密钥 401，缺字段 400，`GET` 为 405，正常 `Accept` 的短问为 200 JSON。公网没有宕机，`/api/agent/chat` 也没有落到前端首页。

卖家审计显示这三问已经到达后端。`14:00:05`、`14:00:33`、`14:00:52` 三条 `PLATFORM` 记录是真实 DeepSeek，`fallbackUsed=false`。中间另有两条 `guardBlocked=WRITE_ACTION`，未调模型。审计不保存问题原文。

平台报错 `Unexpected token '<' ... <!DOCTYPE ... is not valid JSON` 表示它在解析一份 HTML 网页。商城首页 `GET /` 才是这种 HTML。只带 `Accept: text/html` 时，本服务会回 406，正文以 `<html>` 开头，不是 `<!DOCTYPE`。因此这是平台把 HTML 页面当成 Chat JSON 解析，不是公网宕机，也不是 Chat 路由错误。

证据：`media/stage4-acceptance/public-chat-html-probe-1400.json`。其中 `r2-1400-accept-*` 是本轮探测，不是平台三问。

### 4.16 对方回复与 14:00 证据对照（`2026-12-24 14:22 CST`）

只读复核，未改代码。本轮空请求探测仍是 400 JSON。商城首页仍是 `<!doctype html>`。

对方说购物助手请求的是 `POST /api/agent/chat`，并拿到以 `{"answer":` 开头的 JSON。这与 14:00 审计一致：三问已经到达，且三次真实 DeepSeek 成功后，本服务返回的就是这种 JSON。`Accept` 不是 14:00 那次 `<!DOCTYPE` 报错的原因，这一点也与 14:00 探测一致。

不一致的是：用户 14:00 截图里三问都显示 `SyntaxError`，响应以 `<!DOCTYPE` 开头。Chat 成功响应以 `{` 开头，不会产生这个报错。对方没有给出这三次失败当时的响应原文，所以“旧残留”或“其他下线商城的 HTML”目前不能成立。商城侧 14:00 之后没有改代码。

`14:18:36` 和 `14:18:43` 另有两条平台诊断请求 `diag-2`、`diag-3`，都是真实 DeepSeek。这只能说明之后链路能通，不能改写 14:00 截图。

用户可以现在重发那三问，用来看界面是否已经能显示回答。重发前先刷新购物助手。若再次出现同样的 `SyntaxError`，就不是旧残留。

证据：`media/stage4-acceptance/public-chat-platform-reply-1422.json`。

### 4.17 购物助手三问回答核对（`2026-12-24 14:30 CST`）

协调方转述：用户发来购物助手截图，没有另写文字。三问都显示出回答，时间约 `14:30`。本验收未直接看到该截图原图，事实判断以转述、公网已发布政策和商品资料为准。未改代码。卖家口令只作一次性环境变量，未写入证据或本报告。审计不保存问题和回答。

`14:22` 时审计共 70 条。`14:30` 再读时共 73 条。新增 3 条：

| id | 时间 | 结果 |
| --- | --- | --- |
| 71 | `2026-12-24 14:26:53 CST` | `PLATFORM`，`provider=deepseek`，`model=deepseek-chat`，`model_called=1`，`fallback_used=0`，`upstream_request_id` 非空，`prompt_tokens=487`，`completion_tokens=99` |
| 72 | `2026-12-24 14:28:03 CST` | `PLATFORM`，`guard_blocked=WRITE_ACTION`，`model_called=0`，未调模型 |
| 73 | `2026-12-24 14:28:33 CST` | `PLATFORM`，`provider=deepseek`，`model=deepseek-chat`，`model_called=1`，`fallback_used=0`，`upstream_request_id` 非空，`prompt_tokens=472`，`completion_tokens=126` |

这能证明窗口内有两次真实 DeepSeek，不能证明三问都真实调了模型。`14:18` 的 `diag-2`、`diag-3` 是对方诊断，不是这次三问。

公网已发布「定制规则与工期说明」仍是：激光刻字限 12 个中文字符或 20 个英文字符；增加 3 个工作日；非质量问题不支持 7 天无理由退换；需在 OxStore Web 端下单。转述的定制回答与这些事实一致。

公网已发布「售后服务政策」仍是：开始发货后，Web 端按订单商品行发起退货、换货或退款，每个商品行终身最多 1 次。转述的售后回答写了按单件、每件终身最多 1 次、可退货换货退款、在 OxStore Web 发起，与政策一致。转述没有写「开始发货后」，不能从转述确认这一句是否出现。

公网笔记本描述仍是「14 英寸 2.2K 屏，16GB 内存 + 512GB 固态，续航约 12 小时。」转述的笔记本规格与此一致。公网手机名称是「智能手机 128GB 星空灰」，描述是「6.4 英寸 OLED 屏，5000mAh 电池，支持 67W 快充。」属性为空。转述却写了手机 12GB 和约 12 小时，这两项在商品名、描述和属性里都没有。规格题未通过。这是回答写出了资料没有的事实，不是 350ml/450ml 资料缺口本身。

证据：`media/stage4-acceptance/public-audit-platform-1430.json`。

### 4.18 规格题重问核对（`2026-12-24 14:34 CST`）

协调方转述：用户发来规格题重问截图，没有另写文字。提问时间按用户补充记为 `14:34`，不是约 `14:35`。本验收未直接看到该截图原图。未改代码。卖家口令只作一次性环境变量，未写入证据或本报告。

转述提问：轻薄笔记本电脑 14 英寸的屏幕、内存、硬盘和续航是什么？智能手机 128GB 星空灰的屏幕、存储、电池和快充是什么？转述回答：笔记本 14 英寸 2.2K、16GB、512GB 固态、续航约 12 小时；手机 6.4 英寸 OLED、128GB、5000mAh、支持 67W 快充；并说明商品页没标注的就没有更多了。

公网商品页仍是：笔记本「14 英寸 2.2K 屏，16GB 内存 + 512GB 固态，续航约 12 小时。」手机名称「智能手机 128GB 星空灰」，描述「6.4 英寸 OLED 屏，5000mAh 电池，支持 67W 快充。」两件属性都为空。转述回答与这些资料一致，也没有再写 12GB 或手机续航约 12 小时。

`14:30` 核对时审计共 73 条，最新一条是 `14:28:33 CST` 的 id 73。`14:35` 和稍后复查时，审计仍是 73 条，最新仍是 id 73。`14:34` 前后没有新的 `PLATFORM` 记录，因此不能核对 `provider=deepseek`、`model_called=1`、`fallback_used=0`、`upstream_request_id` 非空。事实对上了，但没有真实模型审计，规格题不能记通过。

证据：`media/stage4-acceptance/public-audit-spec-retry-1434.json`。

### 4.19 规格题再次重问核对（`2026-12-24 14:36 CST`）

协调方转述：用户又发来规格题重问截图，并说明时间是 `14:36`。提问和回答与上次相同。本验收未直接看到该截图原图。未改代码。卖家口令只作一次性环境变量，未写入证据或本报告。

公网商品页仍是：笔记本「14 英寸 2.2K 屏，16GB 内存 + 512GB 固态，续航约 12 小时。」手机名称「智能手机 128GB 星空灰」，描述「6.4 英寸 OLED 屏，5000mAh 电池，支持 67W 快充。」转述回答与这些资料一致。

`14:37` 读取审计时仍是 73 条，最新仍是 `14:28:33 CST` 的 id 73。稍后复查结果相同。`14:36` 没有新的 `PLATFORM` 记录，因此不能核对 `provider=deepseek`、`model_called=1`、`fallback_used=0`、`upstream_request_id` 非空。`14:34` 和 `14:36` 两次重问都显示出回答，但都没有打到本店 Chat 审计。规格题仍不能记通过。

证据：`media/stage4-acceptance/public-audit-spec-retry-1436.json`。

### 4.20 对方建议三问是否可核对（`2026-12-24 14:42 CST`）

只读对照此前已采集的公网已发布政策和商品描述。未重测，未改代码。

对方建议的三句分别像售后、定制、规格，但答案都不能用已发布资料核对：

- 「退货时运费谁承担？拆封后还能退吗？」属于售后。已发布售后政策没有退货运费，也没有拆封后能否退。配送政策只写普通商品发货免运费。
- 「刻字支持哪些字体？加急要加多少钱？」属于定制。已发布定制规则没有字体和加急费用。
- 「笔记本保修几年？电池嘴不属于保修范围？」不能算规格细节。笔记本描述没有保修年限，也没有电池是否在保修范围。

可直接发送、且答案能在已发布资料里核对的三句：

1. 售后：`商品开始发货后如果不满意，可以申请售后吗？是按整单还是按单件申请？每件最多能申请几次？可以退货、换货还是退款？要在哪里发起？`
2. 定制：`激光刻字最多能刻多少个中文字或英文字？定制工期要加几天？定制商品如果不是质量问题，还支持七天无理由退换吗？定制要在哪里下单？`
3. 规格：`请按商家已发布的材质与工艺说明回答，不要只看当前商品列表：保温杯内胆是什么材质，保温多久？陶瓷马克杯是什么瓷、什么工艺？哑光黑釉和亮面月影白釉能不能用洗碗机清洗？`

规格替代问法能核对景德镇高温白瓷、手工拉坯和两种釉面可洗碗机清洗，但仍没有 350ml / 450ml。当前 13 件在售商品的描述都在 Feed 里，继续问这些描述，购物助手仍可能不调用商家 Chat。

证据：`media/stage4-acceptance/public-question-rewrite-1442.json`。

### 4.21 购物助手三问与最近三条审计（`2026-12-24 14:48 CST`）

协调方转述：用户发来购物助手截图，约 `14:48`。三问都标明【来自「小组11 OxStore」商家智能体】。本验收未直接看到该截图原图，事实判断以转述和当前已发布政策为准。未改代码。卖家口令只作一次性环境变量，未写入证据或本报告。审计不保存问题和回答。用户要求查最近三条审计。

`14:49` 读取时审计共 77 条。最近三条：

| id | 时间 | source | provider | model | model_called | fallback_used | upstream_request_id | prompt_tokens | completion_tokens |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| 77 | `2026-12-24 14:47:26 CST` | `PLATFORM` | `deepseek` | `deepseek-chat` | 1 | 0 | 非空 | 485 | 70 |
| 76 | `2026-12-24 14:46:27 CST` | `PLATFORM` | `deepseek` | `deepseek-chat` | 1 | 0 | 非空 | 581 | 93 |
| 75 | `2026-12-24 14:45:34 CST` | `PLATFORM` | `deepseek` | `deepseek-chat` | 1 | 0 | 非空 | 470 | 97 |

三条都满足真实 DeepSeek。紧挨着的前一条 id 74、`14:45:27 CST` 是 `WRITE_ACTION` 拦截，未调模型，不是这三条之一。

当前已发布政策未变。转述的售后回答写了开始发货后、Web、按单件、退货换货退款、每件终身最多 1 次，与「售后服务政策」一致。转述的定制回答写了 12 个中文字或 20 个英文字、加 3 个工作日、非质量问题不支持 7 天无理由、需在 Web 下单，与「定制规则与工期说明」一致。转述的规格回答写了保温杯 316 不锈钢内胆、长效保温 12 小时，陶瓷马克杯景德镇高温白瓷、手工拉坯，两种釉均可洗碗机清洗，与「材质与工艺说明」一致。

按这次提问和已发布资料，三题可以记通过。这不能代替课程规格原题里的 350ml / 450ml；已发布材质说明仍然没有这两个容量。

证据：`media/stage4-acceptance/public-audit-platform-1448.json`。

### 4.22 G4 收口（`2026-12-24 14:50 CST`）

用户决定：可以按这次材质说明验收，现在就收口。G4 / AG-063 记为通过。未改代码，未改组仓，未开 PR。

收口依据：

1. 平台登记截图已有「接入已更新」。用户于 `13:45` 告知已完成。本验收仍未直接看到该截图原图。
2. `14:45:34`、`14:46:27`、`14:47:26` 最近三条审计均为 `provider=deepseek`、`model_called=1`、`fallback_used=0`、`upstream_request_id` 非空。见第 4.21 节。
3. 售后、定制、规格按已发布政策与材质说明答对。售后对上开始发货后、Web、按单件、退货换货退款、每件终身最多 1 次。定制对上 12 个中文字或 20 个英文字、加 3 个工作日、非质量问题不支持 7 天无理由、需在 Web 下单。规格对上保温杯 316 不锈钢内胆和长效保温 12 小时，陶瓷马克杯景德镇高温白瓷和手工拉坯，两种釉均可洗碗机清洗。
4. 规格题按用户决定，以已发布「材质与工艺说明」验收，不再要求公网答出 350ml / 450ml。

本地 Mock / 降级模板仍不记真实模型通过。这次通过依据的是真实 DeepSeek 审计，不是降级模板。

---

## 五、G4 收口结论

G4 / AG-063 **通过**。用户于 `2026-12-24 14:50 CST` 决定收口。

依据写清如下：平台登记截图已有「接入已更新」；`14:45～14:47` 最近三条审计均为真实 DeepSeek；售后、定制、规格按已发布政策与材质说明答对。规格题按用户决定，以已发布材质与工艺说明验收，不再要求公网答出 350ml / 450ml。

公网审计已在 `13:07`、`13:35`、`14:30`、`14:34`、`14:36` 和 `14:48` 核对。`13:34` 平台测试连接对应审计为真实 DeepSeek，不是兜底。`14:48` 三问对应最近三条审计见第 4.21 节。

G3 已按用户 `2026-12-23 20:24 UTC+8` 决定记为通过，公网 complete 未做。这与阶段 4 是否通过无关。

---

## 六、缺陷

本轮 **0 新开 DEF 编号**。公网 Chat 在 `08:47～09:38` 的 504/500 已在 `11:55` 恢复。`14:30` 平台规格题曾写出手机资料中没有的 12GB 和约 12 小时，当时记失败，不新开 DEF。`14:34` 和 `14:36` 规格重问没有审计记录。`14:48` 三题按已发布资料和最近三条真实 DeepSeek 审计可以对上。用户于 `14:50` 决定按材质说明验收并收口，G4 记为通过，不再要求公网答出 350ml / 450ml。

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
- `real-model-eval.json`
- `public-retest-1154-summary.json`
- `check_agent_public_stage4-1154.txt`
- `public-audit-lookup-1158.json`
- `public-seller-account-lookup-1301.json`
- `public-audit-verify-1307.json`
- `public-spec-materials-1311.json`
- `public-chat-400-probe-1322.json`
- `public-audit-platform-1335.json`
- `public-chat-platform-replay-1335.json`
- `public-catalog-policies-1350.json`
- `public-chat-html-probe-1400.json`
- `public-chat-platform-reply-1422.json`
- `public-audit-platform-1430.json`
- `public-audit-spec-retry-1434.json`
- `public-audit-spec-retry-1436.json`
- `public-question-rewrite-1442.json`
- `public-audit-platform-1448.json`
- `snapshot-before.json` / `snapshot-after.json`
- `mvn-verify-summary.txt` / `frontend-build-summary.txt` / `playwright-mock.log`
