# AG-048 自审清单（静态）

- [ ] `00-索引.md` 与 `cases/manifest.json` 中 `PB-AG01`～`PB-AG12` 全部 **43** 条 AC 均有至少 1 条可执行用例覆盖
- [ ] 每条 AC 按语义拆分 `POS` / `NEG` / `BND` / `AUTH` / `CON` / `PERSIST`（覆盖正/反/边界/权限/并发/持久化）
- [ ] 验收场景 `V19`～`V30`、组内决策 `D-U01`～`D-U30`、外部依赖 `E-01`～`E-05` 全部显式映射
- [ ] 四阶段门禁（`G1/AG-060`、`G2/AG-061`、`G3/AG-062`、`G4/AG-063`）与三大回归（`REG-C-01`、`REG-A-01`、`REL-01`）均有独立执行入口与映射用例
- [ ] 每条用例明确标注实现任务、测试任务与四类证据分类（`Mock` / `真实 HTTP` / `真实 MySQL` / `真实模型`）
- [ ] `fixed-messages.md` 精确对齐 `AG-000` / `agent-srs.md §5.1.2` / 已合入代码错误契约；未给定整句处不编造文案；已废弃口径未作为期望
- [ ] `concurrency/SEQ.md` 覆盖同键并发、10 线程同键/异键 `complete`、并发手机号建号、反向锁序防死锁、`complete` vs `cancel`、补址 vs 发货、24h 超时 vs 支付、回执保留边界与 Chat 并发重放/实时刷新
- [ ] `fixtures/chat-eval-32.json` 完整包含课程 3 类核心问题（定制/售后/规格细节）与组内 8 类 32 题，且明确区分课程判定与组内门槛
- [ ] `review/evidence-templates.md` 提供四类证据模板、阶段门禁提交清单与缺陷回派模板
- [ ] 全部用例状态均为 **待执行**，不含任何伪造通过证据、原始 JWT 或明文密钥
- [ ] `review/evidence/` 保持空（仅 `.gitkeep`），未复制 B-030 / C-030 运行截图或日志
- [ ] `python3 scripts/self_review.py` 退出码为 `0` 且输出 `PASS_STATIC_REVIEW`

> 静态自审通过（`PASS_STATIC_REVIEW`）≠ 业务验收通过。
