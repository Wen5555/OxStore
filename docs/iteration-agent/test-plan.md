# Agent+ 智能体架构升级 · 测试与验收计划（AG-048）

> 本文件为 Scrum 分工表 `AG-048` 指定的总入口，完整可执行验收材料、全量 AC 映射、测试数据目录、并发栅栏时序、执行入口脚本与证据模板均位于 [./AG-048-本轮验收用例/](./AG-048-本轮验收用例/)。

- **任务编号**：`AG-048`（M0 公共准备 · R2 独立测试与验收，复核人：R1 / R4，前置：`AG-000`）
- **覆盖范围**：`PB-AG01`～`PB-AG12` 全部 **43** 条 AC、验收场景 `V19`～`V30`、组内决策 `D-U01`～`D-U30`、外部依赖 `E-01`～`E-05`、四阶段门禁 `G1`～`G4`（`AG-060`～`AG-063`）、挑战 C 回归（`REG-C-01`）、拍卖防回归（`REG-A-01`）与最终候选发布回归（`REL-01`）。
- **状态纪律**：AG-048 仅交付可执行验收设计与静态自审；所有业务用例默认 **待执行**，静态自审通过（`PASS_STATIC_REVIEW`）不等于业务验收通过；开发自测不抵 R2 独立验收。

## 目录导航

| 路径 | 内容 |
| --- | --- |
| [AG-048-本轮验收用例/README.md](./AG-048-本轮验收用例/README.md) | 验收范围、四阶段门禁纪律、被测栈与快速命令 |
| [AG-048-本轮验收用例/00-索引.md](./AG-048-本轮验收用例/00-索引.md) | 全量 AC ↔ `case_id` ↔ 阶段 ↔ V19～V30 ↔ D-U01～D-U30 ↔ 任务 ↔ 证据分类 |
| [AG-048-本轮验收用例/cases/](./AG-048-本轮验收用例/cases/) | `PB-AG01.md`～`PB-AG12.md` 可执行用例与 `manifest.json` |
| [AG-048-本轮验收用例/fixed-messages.md](./AG-048-本轮验收用例/fixed-messages.md) | ACP 协议错误码 / `param` 路径 / 必含提示与禁止项清单 |
| [AG-048-本轮验收用例/concurrency/SEQ.md](./AG-048-本轮验收用例/concurrency/SEQ.md) | `SEQ-AG01`～`SEQ-AG10` 并发栅栏与 24h 边界时序 |
| [AG-048-本轮验收用例/fixtures/](./AG-048-本轮验收用例/fixtures/) | `catalog.json`、`chat-eval-32.json`、`env.example`、`seed.png`、数据准备与清理 |
| [AG-048-本轮验收用例/execution/](./AG-048-本轮验收用例/execution/) | `AG049.md`～`AG063.md`（R2 后续 15 项执行与四阶段门禁入口） |
| [AG-048-本轮验收用例/review/](./AG-048-本轮验收用例/review/) | 静态自审清单、`self-review.json`、`evidence-templates.md`、`NOTES.md` |
| [AG-048-本轮验收用例/scripts/](./AG-048-本轮验收用例/scripts/) | `prepare_fixtures.py`、`reset_namespace.py`、`barrier_runner.py`、`run_helper_ag.py`、`self_review.py` 等 |
