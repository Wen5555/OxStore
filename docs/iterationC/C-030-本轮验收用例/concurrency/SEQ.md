# C-030 并发 SEQ（可运行栅栏）

## 环境（必须）

```bash
cd docs/iterationC/C-030-本轮验收用例
set -a; source runs/.env.local; set +a
python3 scripts/prepare_fixtures.py && source scripts/env_from_fixtures.sh
```

工具：`python3 scripts/barrier_runner.py --seq SEQ-XX --mode {a_first|b_first|simultaneous} --a-cmd '...' --b-cmd '...'`

全部 SEQ 状态：**待执行**。支付/售后路径已按 C-000 §3 对齐；时钟入口不存在，边界用 C-046。只改 PATH/字段/表名，不改断言语义。

## SEQ-C01 取消 vs 支付（高风险 · C031）

| 项 | 内容 |
|---|---|
| 映射用例 | `PB-C01-AC7-CON`、`PB-C01-AC7-CON2` |
| Fixtures | 待支付单；A=取消，B=支付+simulate-result SUCCESS |
| 模式 | `simultaneous` / `a_first` / `b_first` |
| A 命令意图 | `POST /api/me/orders/{id}/cancel`（已有 B 路径） |
| B 命令意图 | `POST .../payments` + `.../simulate-result`（C-000 §3） |
| 合法结果 | 取消先成功→已取消 + 支付侧「订单已取消」+ 回补一次无退款；支付先成功→已支付，其后取消走已支付退款规则 |
| 观察点 | HTTP message；shop_order.status；payment_attempt/payment_success/payment_provider_event__STALE；stock；refund |

## SEQ-C02 售后申请 vs 商家整单取消（高风险 · C033/C034）

| 项 | 内容 |
|---|---|
| 映射 | `PB-C04-AC5-CON` |
| Fixtures | 开始发货且无售后；A=客户申请售后，B=商家 cancel |
| A | `POST .../items/{orderItemId}/after-sales`（C-000 §3） |
| B | `POST /api/admin/orders/{id}/cancel` |
| 合法结果 | 申请先成功→商家取消 message=`订单已有售后申请，不可取消`；取消先成功→申请 `当前订单状态不可申请售后`；库存按最终单一结果变化 |

## SEQ-C03 24 小时时钟边界（C031/C034）

| 项 | 内容 |
|---|---|
| 映射 | `PB-C03-AC1-BND`、`PB-C03-AC2-BND`、`PB-C03-AC3-BND`（及 `PB-C03-AC3-POS`） |
| 注入 | `POST /api/test/clock` **不存在**（C-000 未定义）；改用 C-046 `add-boundary-order --due-in-seconds N` + 扫描；**禁止**改正式 24h 配置、**禁止**页面改 created_at 充当官方计时 |
| 步骤 | 1) now=placedAt+23:59:59 扫描→仍待支付 2) now=placedAt+24h 扫描→已取消回补一次无退款 3) 支付成功后再 +25h→不取消 |
| 断言 | deadline 起点=下单成功瞬间；回补一次；已支付不受该次超时取消 |

## SEQ-C04 支付成功通知重放（C031）

| 项 | 内容 |
|---|---|
| 映射 | `PB-C01-AC6-CON` |
| 模式 | 同 attemptId 连续两次 SUCCESS 通知 |
| 合法结果 | 只一笔已支付；库存/车不变 |

## SEQ-C05 双方取消已支付单（C031）

| 项 | 内容 |
|---|---|
| 映射 | `PB-C04-AC4-CON` |
| A/B | 客户 cancel vs 商家 cancel（状态在双方均允许取消的窗口） |
| 合法结果 | 先成功已取消+已退款+回补一次；后到「订单已取消」；不双倍回补/退款 |

## SEQ-C06 客户取消 vs 商家发货（备货完成窗 · C031/C032）

| 项 | 内容 |
|---|---|
| Fixtures | 备货完成 |
| A | 客户 cancel |
| B | 商家 SHIP（服务商+运单） |
| 合法结果 | 先成功；后到拒绝；库存只按终态变一次 |

## 记录模板

结果 JSON：`runs/SEQ-XX-<mode>.json`；另存 SQL 快照与 `C030_SUT_SHA`。未跑不标通过。
