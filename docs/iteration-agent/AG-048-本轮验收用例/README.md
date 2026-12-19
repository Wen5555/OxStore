# AG-048 本轮验收材料（Agent+ 智能体架构升级）

任务：**AG-048 全量 AC 映射、测试数据、并发时序和证据模板**（R2，复核：R1 / R4）。本目录为可执行验收设计，**不是** AG-049～AG-063 的已跑通验收报告。

**勿宣称 Agent+ 业务验收完成**：全量 AC 默认 **待执行**；静态自审通过（`PASS_STATIC_REVIEW`）≠ 业务验收通过；开发自测不抵 R2 独立验收。

## 范围与裁决依据

1. 裁决顺序遵循 [AG-000-公共开发约定.md](../AG-000-公共开发约定.md)：课程正式需求与补充澄清（`API-Version: 2026-11-19`） → `agent-srs.md` / `agent-backlog.md` / `agent-pseudocode.md` / `agent-ac-clarifications.md` → `AG-000` / `AG-001` → 组仓已合并代码现状（基线 `main@1d66b72`：含 `AG-013` V10、`AG-015` V11、`AG-003/004/005` 网关与 `AG-024` 前端契约）。
2. 产品待办 `PB-AG01`～`PB-AG12` 共 **43** 条 AC，展开为正/反/边界/权限/并发/持久化可执行用例（`POS` / `NEG` / `BND` / `AUTH` / `CON` / `PERSIST`）。
3. 全量覆盖验收场景 `V19`～`V30`、组内决策 `D-U01`～`D-U30`、外部依赖 `E-01`～`E-05`、四阶段门禁 `G1`～`G4`（`AG-060`～`AG-063`）、挑战 C 七态回归（`REG-C-01`）、拍卖防回归（`REG-A-01`）与最终候选构建/重启/恢复回归（`REL-01`）。
4. 每条用例显式标注四类证据分类：`Mock` / `真实 HTTP` / `真实 MySQL` / `真实模型`（严禁以静态截图、契约 Mock 或异常降级模板冒充真实后端、真实 MySQL 或真实国产大模型证据）。
5. 严格遵守**四阶段顺序解锁门禁**：
   - `M0` 公共准备：允许编写契约 Mock 与测试用例，不得提前真实登记或验收后阶段能力。
   - `G1 / AG-060` 通过并由经理记录后，才解锁阶段 2（Cart）。
   - `G2 / AG-061` 通过并由经理记录后，才解锁阶段 3（Checkout / 完整下单链路）。
   - `G3 / AG-062` 通过并由经理记录后，才解锁阶段 4（商家智能体与真实 DeepSeek 调用）。
   - `G4 / AG-063` 通过后，方可在同一候选 SHA 上进入最终候选交付（`AG-058` / `AG-059`）。

## 被测栈

- 独立测试库名必须匹配 `oxstore_ag048_*` 或 `oxstore_test_*`，严禁指向生产库或执行 `DROP DATABASE`。
- 每次执行记录 `AG048_SUT_SHA` 与 `AGENT_RELEASE_STAGE`；支付与外网联调用例使用公网 HTTPS（`AG048_PUBLIC_BASE_URL` / `:8443`）；本地网关调试可读 `AG048_BASE_URL`（如 `:8080` 或 `:8443`），前端默认 `:5173`。
- 商户密钥（`AGENT_MERCHANT_API_KEY`）、模型密钥（`DEEPSEEK_API_KEY`）、买家验证码与 JWT 均仅放 `runs/.env.local`（已 gitignore），严禁提交到仓库、响应体或审计日志。

## 目录

| 路径 | 用途 |
| --- | --- |
| [00-索引.md](./00-索引.md) | AC ↔ `case_id` ↔ 阶段 ↔ V19～V30 ↔ D-U01～D-U30 ↔ 任务 ↔ 证据分类 |
| [acs.json](./acs.json) | 43 条 AC 机器可读原文与元数据 |
| [fixed-messages.md](./fixed-messages.md) | ACP 协议错误码、`param` JSON 路径、必含提示与禁止项 |
| [cases/](./cases/) | `PB-AG01.md`～`PB-AG12.md` 可执行用例与 `manifest.json` |
| [fixtures/](./fixtures/) | `catalog.json`、`chat-eval-32.json`、`env.example`、`seed.png`、数据准备与清理 |
| [scripts/](./scripts/) | `prepare_fixtures.py`、`reset_namespace.py`、`barrier_runner.py`、`run_helper_ag.py`、`env_from_fixtures.sh`、`verify_api_db.py`、`self_review.py` |
| [concurrency/SEQ.md](./concurrency/SEQ.md) | `SEQ-AG01`～`SEQ-AG10` 幂等并发、10 线程下单、锁序、取消/补址/超时竞争与 24h 边界 |
| [execution/](./execution/) | `AG049.md`～`AG063.md`（R2 后续 15 项验收与四阶段门禁入口，非完成报告） |
| [review/](./review/) | 静态自审清单、`self-review.json`、`evidence-templates.md`、`NOTES.md`、`dry-run-log.md`；`evidence/` 初始为空 |
| [runs/](./runs/) | 本地密钥、fixture ID 与原始执行输出（gitignore） |

## 快速命令

```bash
cd docs/iteration-agent/AG-048-本轮验收用例
cp fixtures/env.example runs/.env.local   # 编辑 DB / 商户密钥 / 商家密码 / DeepSeek 密钥 / SUT SHA
set -a; source runs/.env.local; set +a
python3 scripts/self_review.py            # 静态自审（应输出 PASS_STATIC_REVIEW，退出码 0）
# 下列命令需连独立测试库与已启动后端（各阶段按门禁逐步开放端点）：
python3 scripts/prepare_fixtures.py       # 必须 ready=true
source scripts/env_from_fixtures.sh
python3 scripts/verify_api_db.py
```

## 状态纪律

- 全量用例默认 **待执行**；未跑不标通过，不编造运行证据。
- 严格区分四类证据：Mock / 真实 HTTP / 真实 MySQL / 真实模型。
- 禁止事项：`buyer` 字段不得当认证凭证；`shipping_address.phone` 不得替代 `buyer.phone` 判定归属；禁止使用 `reserved_stock` 预占库存；禁止以纯规则/模板或降级结果冒充阶段 4 真实国产大模型答疑；禁止恢复挑战 C 已废弃文案（「支付已取消」「订单已有售后记录，不可取消」「商家点击交易完成」「线下付款」「当面交付」）。
