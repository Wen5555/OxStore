# C-030 本轮验收材料（挑战需求 C）

任务：**C-030 需求覆盖、测试数据与验收用例设计**（R2）。本目录为可执行验收设计，**不是** C-031～C-037 / C-043 的已跑通报告。

**勿宣称 C-030 业务验收完成**：全量 AC 默认 **待执行**；静态自审通过 ≠ 验收通过。

## 范围

- 挑战 C 产品待办 `PB-C01`～`PB-C10` 共 **56** 条 AC，展开为可执行用例（角色/会话/fixture/API 意图/断言/SQL/清理）
- 固定提示原文仅摘自 SRS **5.3.7** 与待办已裁定句；无固定原文处写「须明确拒绝，无固定原文」，**不编造**
- 并发步骤与 24 小时边界：C-000 **无**测试时钟/手动扫描 HTTP；用 C-046 边界订单 + 扫描兜底（禁止改正式超时常量 / 禁止页面改 created_at）
- 每条用例标注证据分类：Mock / 真实后端 / 真实MySQL
- **C-000**：全文已在 develop（`docs/iterationC/C-000-公共开发约定.md`）；**§8 五人评审未留痕**。本目录 PATH/字段/表名已按 C-000 §3 / V9 对齐。登录/购物车/结算/下单/取消/商家 actions 等仍沿用 B 路径；支付须走 HTTPS（见 fixtures/env.example）

## 被测栈

独立库名必须 `oxstore_c030_*` / `oxstore_test_*`。记录 `C030_SUT_SHA`。支付类用例 Base URL 用 HTTPS `:8443`（`PAYMENT_REQUIRE_HTTPS=true` 时明文 HTTP 会 400）；非支付可读 `:8080`。FE 例 `:5173`。

## 目录

| 路径 | 用途 |
|---|---|
| [00-索引.md](./00-索引.md) | AC ↔ case_id ↔ 任务 ↔ 证据分类 |
| [cases/](./cases/) | PB-C01…PB-C10 可执行用例 |
| [fixtures/](./fixtures/) | catalog / env.example / seed.png / 数据准备 |
| [scripts/](./scripts/) | prepare / reset / helpers / env_from_fixtures / self_review / barrier |
| [concurrency/SEQ.md](./concurrency/SEQ.md) | 支付vs取消、售后vs商家取消、24h 边界等 |
| [execution/C031.md](./execution/C031.md) … [C037.md](./execution/C037.md)、[C043.md](./execution/C043.md) | 后续 R2 执行入口（非完成报告） |
| [review/](./review/) | 自审清单；dry-run/evidence 初始为空 |
| [runs/](./runs/) | 本地密钥与原始输出（gitignore） |

## 快速命令

```bash
cd docs/iterationC/C-030-本轮验收用例
cp fixtures/env.example runs/.env.local   # 编辑 DB/密码/SUT SHA
set -a; source runs/.env.local; set +a
python3 scripts/self_review.py
# 下列命令在 C 端点未就绪时可能无法连真实 SUT；helpers 已命名，禁止悬空 helper 引用:
python3 scripts/prepare_fixtures.py       # 必须 ready=true（需可连库/API）
source scripts/env_from_fixtures.sh
python3 scripts/verify_api_db.py
```

## 状态纪律

- 用例默认 **待执行**
- 未跑不标通过；不编造运行证据
- 已废弃口径不得作为期望：支付已取消；订单已有售后记录，不可取消；商家点击交易完成；线下付款；当面交付
