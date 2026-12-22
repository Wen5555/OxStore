# G1 阶段门禁：配置经理的“有条件解锁阶段 2”决定

> 这是配置经理的决定记录，**不是** R2 的验收结论。R2 的结论仍是 [`gate-record.md`](./gate-record.md)（2026-12-21 11:45，NOT PASSED）。
> 本文件说明：在哪些事实之上、附带什么条件、阶段 1 还有什么没有关闭，以及这些各由谁来关闭。

## 一、决定

| 项 | 内容 |
| --- | --- |
| 决定人 | 配置经理 Wen5555（R5） |
| 决定时间 | 2026-12-21（上海时间），在 R5 把 DEF-AG-001 修复、公网部署和探测完成之后 |
| 决定 | **允许阶段 2（Cart，AG-007/008/014/026/027/052/061）开始开发与联调** |
| 性质 | 有条件解锁。AG-000 规定“前一阶段门禁未通过不得开发后一阶段”，此处由配置经理对开发开工作出豁免；**G1 本身仍未被 R2 判定通过**，AG-060 仍是未关闭任务 |

## 二、做出决定时的事实

R2 在 `gate-record.md` 里列出的阻塞，截至本文件的状态：

| 阻塞 | R2 记录时 | 现在 | 证据 | 还需要谁确认 |
| --- | --- | --- | --- | --- |
| `DEF-AG-001`（Blocker）后台接入页读发现文档必败 | OPEN | **代码已修复并合并**（PR #68，`e2a672e` 之后） | [`R5-fix-evidence.md`](./R5-fix-evidence.md) 第 1 节 | R2 复测并在 `defects.md` 关闭 |
| E-01 公网可信 CA HTTPS 部署与探测 | NOT READY | **已部署** `https://oxstore.orionwen.cn`（Let's Encrypt，到 2027-03-01）；R5 在服务器上跑 `check_agent_public.py` 13/13 通过 | `R5-fix-evidence.md` 第 2 节 | R2 对公网地址重跑并记录 |
| E-03 Docker/Nginx 路由、重启、备份恢复 | NOT READY | CI 里 `check_nginx_routes.sh` 42/42 通过；升级、重启、备份恢复演练见 AG-019 证据 | `R5-fix-evidence.md` 第 3 节；`../ag-019/` | R2 可直接引用，不必在无 Docker 的 VM 上重做 |
| E-02 课程平台 `merchant.html` 阶段 1 登记与“测试连接” | NOT READY | **仍未完成**（需要课程平台账号） | — | 配置经理登记并截图，交 R2 核对 |

另外，阶段 2 的数据库前置件已就绪：V13（`agent_cart`、`agent_cart_item`，AG-014）已合并，MySQL 8.0.46 上 55/55 通过；AG-018 专项验证 23/23 通过。

## 三、解锁的范围与条件

允许：R1 的 AG-007、AG-008，R3 的 AG-026、AG-027，R2 的 AG-052 在 `develop` 上开发和测试。

条件：

1. **公网升到阶段 2 有前提**（2026-12-22 修订）：**G1 正式关闭且 AG-052 通过**之后，才把公网实例升到 `AGENT_RELEASE_STAGE=2`（先做 V13 迁移，部署另行授权），供 R2 做 AG-061；阶段 2 的平台登记作为 AG-061 的一部分进行。在此之前线上保持 `AGENT_RELEASE_STAGE=1`，发现文档里 `carts` 保持空字符串。AG-061 不通过则把发布阶段退回 1（V13 的表保留）。
   - 修订原因：原文写的是“AG-061 通过后才部署和登记”，但 [AG061 执行入口](../../AG-048-本轮验收用例/execution/AG061.md) 要求在公网 `AGENT_RELEASE_STAGE=2` 的环境上验收，照原文执行无法通过。
2. **G1 的未关闭项继续关闭**：R2 复测并关闭 `DEF-AG-001`；R2 对公网地址重跑探测；配置经理完成课程平台登记与“测试连接”并把截图交给 R2；R2 据此更新 `gate-record.md`。
3. **阶段 2 的合入不得改动阶段 1 的行为**：`/api/agent/feed`、`/.well-known/acp.json`、`/api/products/agent-feed`、`/api/admin/agent/status` 的契约不变；回归由 R2 在 AG-052/AG-061 一并核对。
4. **不得因此提前动阶段 3、4**：AG-016、AG-009 起的任务仍按各自的门禁（G2、G3）处理。
5. 若 G1 复审发现阶段 1 有阻断问题，阶段 2 的合入暂停，先修阶段 1。

## 四、开工提示（给各 R）

- 分支基线：从最新 `develop` 开分支，PR 目标 `develop`（最后统一合并到 `main`）。
- R1：AG-007 从 `AgentCart`、`AgentCartItem`、`AgentCartRepository`、`AgentCartItemRepository` 开始；锁顺序见 AG-000 §6（回执 → 购物车/会话 → 手机号/顾客 → 商品按编号升序）；PUT 先 `findByMerchantIdAndPublicIdForUpdate`，再 `deleteAllByCartId` 后写新行。字段字典和索引说明见 `../../runbook.md` 第 5 节。
- R3、R2：在 AG-007/AG-008 合并前，AG-027/AG-026/AG-052 可先按契约（`agent-srs.md` §5.1.1）写页面和用例。
- R1、R4：`fix/def-ag-001-admin-status`、`topic/AG-036-038-r4` 两个分支与已合并的 PR #68 冲突，请不要直接开 PR；基于最新 `develop` 对照 #68，只提交 #68 没有的部分。
