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
| **G1 正式关闭时间 / 候选 SHA** | `2026-12-22 16:35 CST (UTC+8)`（基于 `upstream/develop` = `63f4e8286c21461945afd1e456f1815a8c38c847`，分支 `agent/g1-close`） |
| **公网根地址 / `AGENT_RELEASE_STAGE`** | `https://oxstore.orionwen.cn` / `AGENT_RELEASE_STAGE=1` |
| **平台登记地址清单（`merchant.html`）** | `group-11` / `小组11·OxStore`；`feed`: `https://oxstore.orionwen.cn/api/agent/feed`；因平台表单前端将 `carts` 与 `checkout_sessions` 标为必填 `*`，如实填写了真实地址 `https://oxstore.orionwen.cn/carts`、`https://oxstore.orionwen.cn/checkout_sessions`；`商家智能体地址`与`能力标签`留空；`API Key` 已打码 |
| **发现文档一致性核对** | **PASS**：公网 `GET /.well-known/acp.json`（`200`）仅开放 `product_feed="https://oxstore.orionwen.cn/api/agent/feed"`，`carts`/`checkout_sessions`/`merchant_agent` 均为 `""`，与 Nginx 路由及 `AGENT_RELEASE_STAGE=1` 一致（见 [`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)） |
| **平台「测试连接」与接入结果** | **阶段 1 通过并接入成功**（见 [`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)）：`feed` 通（首个商品 `id=1`，`price=429900` 分，含图片）、`鉴权检查` 正常（无 key 返 401）、底部提示「接入成功！你的商城已注册到平台智能体。」；`carts` 与 `checkout_sessions` 返回 `HTTP 400` 係因线上发布阶段仍为 `1`（阶段 2/3 未开放），属预期且不作为阶段 1 失败；0 真实订单、0 库存扣减 |
| **阶段 1 门禁最终结论** | **`PASS（G1 / AG-060 正式关闭）`**（代码、本地真栈、公网 16/16 带密钥探测与课程平台阶段 1 接入全部闭环，0 Blocker） |

---

## 二、阶段 1 验收项汇总（G1 收口更新后）

| 分类 | 总数 | PASS | FAIL | BLOCKED | 详细报告与收口证据 |
|---|---:|---:|---:|---:|---|
| `AG-049`（`PB-AG01` 7 + `PB-AG02` 9） | 16 | **8** | 0 | 8 | [`AG049-acceptance-report.md`](./AG049-acceptance-report.md)（含公网带密钥 16/16 探测与课程平台阶段 1 接入 PASS） |
| `AG-051`（`PB-AG03` 7 + `PB-AG04` 8） | 15 | **14** | 0 | 1 | [`AG051-acceptance-report.md`](./AG051-acceptance-report.md)（含 `AG-036` 并发 SKU 409 复测 PASS） |
| **阶段 1 全部用例合计** | **31** | **22** | **0** | **9** | [`json/`](./json/)（含 3 份复测 JSON + 1 份公网带密钥收口 JSON） |
| 前端真实 Chrome UI 实测（`AG-025`/`AG-036`/`AG-038`） | 3 | **3** | **0** | 0 | `AgentConfigPage`（`AG-038`）复测 **FAIL → PASS**；见 [`json/retest-ui-results.json`](./json/retest-ui-results.json)、[`screenshots/`](./screenshots/) |
| 自动化回归基线（`./mvnw test` + V10 DB + 公网脚本单测） | 270 | **270** | **0** | 0 | `241 + 24 + 5` 全部 PASS（`self_review.py` 输出 `PASS_STATIC_REVIEW`） |

### BLOCKED 用例分类说明（共 9 条，均不阻断 G1）
1. **外部容器演练引用（1 条，已由 CI 与 R5 补齐证据）**：
   - `PB-AG01-AC4-PERSIST`：本地无 Docker，但 CI `docker-check`（`scripts/check_nginx_routes.sh` 42/42）与 R5 的 `ag-018`（23/23）/ `ag-019`（28 项真实镜像 + MySQL 8.0.46 升级/重启/备份恢复演练）证据已合并至 `develop`，可供 G1 正式签收引用。
   - *(注：`PB-AG01-AC4-POS` 已随本次公网带密钥 16/16 探测与课程平台接入截图核验转为 **PASS**。)*
2. **跨阶段业务端点依赖（8 条，按测试计划归属阶段 2/3 解锁后执行，不阻断 G1）**：
   - `PB-AG02-AC2-POS`、`PB-AG02-AC2-BND`、`PB-AG02-AC2-CON`、`PB-AG02-AC3-BND`、`PB-AG02-AC3-NEG`、`PB-AG02-AC4-NEG`、`PB-AG02-AC4-NEG2`（7 条：依赖阶段 2/3 真实写端点）。
   - `PB-AG03-AC3-NEG`（1 条：向 `POST /carts`、`POST /checkout_sessions` 传入定制商品 `P-CUSTOM` 测 400 拒绝）。

---

## 三、外部依赖就绪状态（`E-01` ~ `E-03`，G1 收口更新）

| 依赖项 | 说明 | 初测状态 | G1 收口后状态 | 说明与证据索引 |
|---|---|---|---|---|
| `E-01` | 公网可信 CA HTTPS 域名、`https://oxstore.orionwen.cn` 候选实例与 `scripts/check_agent_public.py` 外网探测 | NOT READY | **`VERIFIED（16/16 PASS）`** | R2 于 `2026-12-22 15:54:48 CST (UTC+8)` 基于 `upstream/develop@63f4e82` 在无 `--insecure` 下独立运行 `AGENT_MERCHANT_API_KEY=***REDACTED*** python3 scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 1`，退出码 `0`、**16/16 全部 PASS**：Let's Encrypt 证书有效（至 `2027-03-01 22:35:44 CST (UTC+8)`）、`/.well-known/acp.json` 200 仅开放 `product_feed`（`carts`/`checkout_sessions`/`merchant_agent` 均为空串）、错密钥 401、缺 `API-Version` 400、带密钥 Feed 200（`total=13`）、首图匿名可读 `200 image/png`（见 [`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)）。 |
| `E-02` | 课程公共测试平台 `merchant.html` 阶段 1 登记、「测试连接」与接入成功核验 | NOT READY | **`VERIFIED（阶段 1 通过并接入成功）`** | 证据见 [`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)（API Key 已打码）：登记 `group-11` / `小组11·OxStore`，`feed`=`https://oxstore.orionwen.cn/api/agent/feed`（页面表单将 `carts`/`checkout_sessions` 标为必填 `*`，已如实填真实路径）。测试连接：**商品 feed 接口通（首个商品 `id=1`，`price=429900` 分，含图片）**、**鉴权检查正常（无 key 返 401）**、提示「**接入成功！你的商城已注册到平台智能体。**」；`carts`/`checkout_sessions` 返 `HTTP 400` 系因线上 `AGENT_RELEASE_STAGE=1`（阶段 2/3 未开放），属预期且不计为阶段 1 失败。注：未另附独立商品同步视图截图，以本截图中的 feed 通过结果与接入成功为准；全程 0 真实订单、0 库存扣减。 |
| `E-03` | 同 SHA 候选部署包在 Docker/Nginx 环境通过 `scripts/check_nginx_routes.sh`、持久卷重启与备份恢复演练 | NOT READY | **`VERIFIED BY CI & R5 DRILL（可引用）`** | CI `docker-check` 42/42 全绿；PR #71 已落盘真实镜像 + MySQL 8.0.46 演练证据（`docs/iteration-agent/evidence/ag-018/`、`ag-019/`）。 |

---

## 四、缺陷清单状态（G1 收口更新）

| 缺陷编号 | 等级 | 归属任务 | 摘要 | 状态 | 是否阻断 G1 |
|---|---|---|---|---|---|
| [`DEF-AG-001`](./defects.md) | **Blocker** | `AG-038` / `AG-020` | 卖家后台 `/admin/agent-config` 匿名请求 401/404、Feed 预览与状态接口缺失（PR #68 修复） | **`CLOSED / VERIFIED`** | **已解除** |
| `AG-036` 并发 SKU 竞态 | Major | `AG-036` | 双卖家并发保存同一 SKU 返 500 改为 409（PR #71 修复） | **`CLOSED / VERIFIED`** | **已解除** |
| `OPT-AG-001` | Trivial | `AG-025` | `/agent` 页面第 122 行长属性 Tag 仍超出卡片右边界 `+81.4px` | `OPEN` | 否（非阻塞） |

---

## 五、G1（`AG-060`）门禁最终结论与关闭清单

### 门禁结论
**`PASS（G1 / AG-060 正式关闭）`**：
- **代码、本地全真栈与自动化基线**：阶段 1 唯一 Blocker `DEF-AG-001` 与 `AG-036` 并发 SKU 冲突均已复测关闭；前端 3 个页面与自动化基线（`241/241` 单测 + `24/24` V10 DB + `5/5` 脚本单测）全通，无阻断缺陷。
- **公网与课程平台外部闭环（`E-01`～`E-03`）**：R2 独立带密钥复跑 `scripts/check_agent_public.py --base-url https://oxstore.orionwen.cn --expect-stage 1` **16/16 PASS（退出码 0）**；课程平台 `merchant.html` 阶段 1 登记、测试连接（feed 通过 + 鉴权 401 通过）与「接入成功」截图已核验归档（`carts`/`checkout_sessions` 400 为 `AGENT_RELEASE_STAGE=1` 预期行为，不作阶段 1 失败）；`E-03` 已有 CI 42/42 与 R5 真实镜像演练证据支撑。
- **R2 签收结论**：**阶段 1 门禁 `G1 / AG-060` 正式判定 PASS 并关闭**；满足 [`G1-unlock-decision.md`](./G1-unlock-decision.md) 第 1 条中“G1 正式关闭”前提，待 `AG-052` 通过并获部署授权后即可按流程推进阶段 2 公网开放与 `AG-061`。

### 关闭清单（全部完成）
- [x] ~~**关闭项 1（`DEF-AG-001` 复测关闭）**：已完成真实 API + Chrome 浏览器复测，置为 `CLOSED / VERIFIED`。~~
- [x] ~~**关闭项 2（`E-03` Docker/Nginx 路由与重启/备份恢复演练）**：已由 CI `docker-check`（42/42）及 R5 真实镜像演练证据（`ag-018`/`ag-019`）补齐。~~
- [x] ~~**关闭项 3（`E-01` 线上带密钥独立复跑 `check_agent_public.py`）**：R2 已于 `2026-12-22 15:54:48 CST (UTC+8)` 独立复跑 `--expect-stage 1`，退出码 `0`、16/16 PASS，脱敏证据见 [`json/g1-public-stage1-probe.json`](./json/g1-public-stage1-probe.json)。~~
- [x] ~~**关闭项 4（`E-02` 课程平台 `merchant.html` 阶段 1 登记与「测试连接」）**：已完成平台登记、feed/鉴权测试连接通过并提示「接入成功」，脱敏截图见 [`screenshots/e02-platform-stage1-connect.jpg`](./screenshots/e02-platform-stage1-connect.jpg)（未另附商品同步视图，以本截图中的 feed 通过结果与接入成功为准；`carts`/`checkout_sessions` 400 为阶段 1 预期行为）。~~

---

## 六、配置经理更正（R5，2026-12-22）

本节更正上文及 [`AG049-acceptance-report.md`](./AG049-acceptance-report.md) 中的同一表述。R2 的记录正文保留不改，`G1 / AG-060` 的 `PASS` 结论不变。

1. **`carts` / `checkout_sessions` 返回 400 的原因。** 上文写作“线上 `AGENT_RELEASE_STAGE=1`（阶段 2/3 未开放）所致、属预期”，该原因不成立：发布阶段只决定发现文档公布哪些端点（`AgentDiscoveryController`），后端没有按发布阶段拒绝 `/carts` 请求的逻辑。
   - 同日 17:23（公网已切到阶段 2）平台测试的 `POST /carts`、`POST /checkout_sessions` 仍返回 400，响应 159 字节，与本服务“`Idempotency-Key` 缺失或不是 UUID v4”的错误响应一致（缺 `API-Version` 时为 127 字节）。按检查顺序，鉴权与版本头此时已通过。
   - 阶段 1 接入时那次请求的日志未单独核对。现有日志不记录请求头，分不清平台是没带该头还是格式不对。
   - 课程《接入协议》第 0 节要求所有 `POST` 携带 UUID v4 `Idempotency-Key`，本组的拒绝行为保持不变。
   - `checkout_sessions` 属阶段 3，尚未实现；即使请求头齐全也返回 404。
   - 平台购物车测试未通过一事仍待处理（向助教确认测试请求携带的请求头），不能以“发布阶段未开放”结案。
2. **“0 真实订单、0 库存扣减”** 未附数据库前后查询结果（`PB-AG01-AC4-POS` 步骤 3 要求核对 SQL 快照），不视为已由数据库验证。
