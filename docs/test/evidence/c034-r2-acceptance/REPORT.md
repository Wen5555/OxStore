# C-034 独立验收结果（MySQL 受控竞争与事务故障）

- 时间（Asia/Singapore）：2026-12-09T10:31:39+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- 分支：`docs/c030-align-c000`
- Base URL：`https://127.0.0.1:8443`；Compose `oxstore-c030-r2`；MySQL host `3310`；DB=`oxstore_c030_local`
- 证据目录：`runs/c034/20261209-103043`
- 汇总：PASS=16 FAIL=0 BLOCKED=0

## 范围

按 `execution/C034.md` + `concurrency/SEQ.md`：SEQ-C01/C02/C05/C06 受控竞争；SEQ-C03 用 C-046 boundary SQL + ChallengeCJobs（**无** test-clock HTTP，未改正式 24h）。
工具：Python `threading.Barrier`（与 `scripts/barrier_runner.py` 同模型）+ 一次官方 `barrier_runner.py` 冒烟。

## 逐案（含谁先成功）

| case_id | status | detail |
|---|---|---|
| SEQ-C01-a_first | PASS | winner=A status=CANCELLED success_rows=0 refunds=0 stock=10->10 a=200 b=409 |
| SEQ-C01-b_first | PASS | winner=B status=PAID success_rows=1 refunds=0 stock=10->9 a=409 b=200 |
| SEQ-C01-simultaneous | PASS | winner=B status=PAID success_rows=1 refunds=0 stock=10->9 a=409 b=200 |
| SEQ-C02-a_first | PASS | winner=A status=SHIPPED as_rows=1 refunds=0 a=201:ok b=409:订单已有售后申请，不可取消 |
| SEQ-C02-b_first | PASS | winner=B status=CANCELLED as_rows=0 refunds=1 a=409:订单已取消 b=200:ok |
| SEQ-C02-simultaneous | PASS | winner=A status=SHIPPED as_rows=1 refunds=0 a=201:ok b=409:订单已有售后申请，不可取消 |
| SEQ-C05-a_first | PASS | winner=A status=CANCELLED refunds=1 stock=10->10 a=200 b=409 |
| SEQ-C05-b_first | PASS | winner=B status=CANCELLED refunds=1 stock=10->10 a=409 b=200 |
| SEQ-C05-simultaneous | PASS | winner=B status=CANCELLED refunds=1 stock=10->10 a=409 b=200 |
| SEQ-C06-a_first | PASS | winner=A status=CANCELLED refunds=1 a=200:ok b=409:订单已取消，不可发货 |
| SEQ-C06-b_first | PASS | winner=B status=SHIPPED refunds=0 a=409:订单已开始发货，不可取消 b=200:ok |
| SEQ-C06-simultaneous | PASS | winner=A status=CANCELLED refunds=1 a=200:ok b=409:订单已取消，不可发货 |
| SEQ-C03-AC1-BND | PASS | still_open=True system=SYSTEM stock=10->10 refunds=0 |
| SEQ-C03-AC2-BND | PASS | system=SYSTEM status=CANCELLED stock=10->10 |
| SEQ-C03-AC3-BND | PASS | status=PAID cancelled_at=None stock=10->9 |
| SEQ-TOOL-barrier_runner-SEQ-C05 | PASS | barrier_runner_rc=0 status=CANCELLED refunds=1 |

## MySQL 观察要点

- 每案证据含 before/after 快照：`shop_order` / `payment_attempt` / `payment_success` / `refund_record` / `after_sale_application` / `product.stock`
- SEQ-C01：取消胜→无 payment_success、无退款、库存回补一次；支付胜→恰好 1 条 payment_success、库存保持扣减
- SEQ-C02：申请胜→SHIPPED + 售后行 + 取消 409「订单已有售后申请，不可取消」；取消胜→CANCELLED + 申请 409「订单已取消」+ 退款一次回补
- SEQ-C05：终态 CANCELLED，`refund_record` 恰好 1，库存回补一次；后到方 409
- SEQ-C06：取消胜→不可发货；发货胜→「订单已开始发货，不可取消」；库存/退款随终态一次变化
- SEQ-C03：未到期仍 PENDING_PAYMENT；到期 SYSTEM 取消回补无退款；已支付超龄不被未付超时取消

## 环境说明

- 真实 MySQL + 真实后端 HTTPS；随机压测未使用。
- 未改产品规则；本轮不推送（WaterProMax 无权写 fork）。
