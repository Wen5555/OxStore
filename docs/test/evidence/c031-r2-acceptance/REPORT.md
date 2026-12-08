# C-031 独立验收结果（API + MySQL）

- 时间（Asia/Singapore）：2026-12-08T23:21:32+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- 分支：`docs/c030-align-c000`
- Base URL：`https://127.0.0.1:8443`（PAYMENT_REQUIRE_HTTPS=true）
- 镜像标签：`oxstore/backend:c030-r2` / `oxstore/frontend-https:c030-r2` / `oxstore/mysql-c030:c030-r2`
- Compose 项目：`oxstore-c030-r2`；HTTP `8088` HTTPS `8443` MySQL host `3310`→容器 `3306`；DB=`oxstore_c030_local`
- 证据目录：`runs/c031/20261208-231040`
- 汇总：PASS=45 FAIL=0 BLOCKED=0

## 逐案

| case_id | status | detail |
|---|---|---|
| PB-C01-AC1-NEG | PASS | offline_http=400 msg=支付方式无效 |
| PB-C01-AC1-POS | PASS | status=PAID stock_same=True |
| PB-C01-AC2-NEG | PASS | visa_http=400 |
| PB-C01-AC2-POS | PASS | creates_ok=True final=PAID |
| PB-C01-AC3-NEG | PASS | seller=403 b=403 status=PENDING_PAYMENT |
| PB-C01-AC3-POS | PASS | missing_http=400 status=PAID |
| PB-C01-AC4-NEG | PASS | msg='支付失败，请重试' final=PAID |
| PB-C01-AC4-POS | PASS | status=PAID stock_same=True |
| PB-C01-AC5-NEG | PASS | http=409 msg=订单已取消 |
| PB-C01-AC5-POS | PASS | http=409 msg=订单已支付，请勿重复支付 |
| PB-C01-AC5-POS2 | PASS | get_payment=200 |
| PB-C01-AC6-CON | PASS | success_rows=1 status=PAID |
| PB-C01-AC6-NEG | PASS | status=PAID downgrade_http=409 |
| PB-C01-AC6-POS | PASS | replay_http=200 status=PAID |
| PB-C01-AC7-CON | PASS | final_status=CANCELLED |
| PB-C01-AC7-CON2 | PASS | final_status=CANCELLED |
| PB-C02-AC1-NEG | PASS | http=409 status=PAID |
| PB-C02-AC1-POS | PASS | actions_ok=True status=COMPLETED receipt_http=200 |
| PB-C02-AC2-NEG | PASS | http=409 msg=订单尚未支付，无法确认 |
| PB-C02-AC2-NEG2 | PASS | http=409 |
| PB-C02-AC2-POS | PASS | http=201 |
| PB-C02-AC3-NEG | PASS | http=409 msg=当前订单状态不可确认收货 |
| PB-C02-AC3-POS | PASS | delivered=True receipt=200 status=COMPLETED |
| PB-C02-AC4-NEG | PASS | http=409 |
| PB-C02-AC4-NEG2 | PASS | http=403 |
| PB-C02-AC4-POS | PASS | status=PENDING_PAYMENT |
| PB-C02-AC5-POS | PASS | http=200 |
| PB-C03-AC1-BND | PASS | still_open=True system=SYSTEM secs=86403 |
| PB-C03-AC1-POS | PASS | status=PENDING_PAYMENT |
| PB-C03-AC2-BND | PASS | still_open=True system=SYSTEM secs=86401 |
| PB-C03-AC3-BND | PASS | still_open=True system=SYSTEM secs=86404 |
| PB-C03-AC3-POS | PASS | status=PAID |
| PB-C04-AC1-NEG | PASS | http=400 msg=不支持部分取消 |
| PB-C04-AC1-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC2-NEG | PASS | http=409 msg=订单已开始发货，不可取消 |
| PB-C04-AC2-NEG2 | PASS | http=409 msg=订单已完成，不可取消 |
| PB-C04-AC2-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC3-NEG | PASS | http=409 msg=订单已完成，不可取消 |
| PB-C04-AC3-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC4-CON | PASS | refunds=1 stock 10->10 |
| PB-C04-AC4-POS | PASS | refunds=1 stock 10->10 |
| PB-C04-AC4-POS2 | PASS | refunds=0 stock_restored=True |
| PB-C04-AC5-CON | PASS | as=201 cancel=409 status=SHIPPED |
| PB-C04-AC5-POS | PASS | as=201 cancel=409 msg=订单已有售后申请，不可取消 |
| PB-C04-AC6-POS | PASS | http=200 after={'stock': '1', 'status': 'ONLINE', 'offline_reason': None} |

## 环境说明

- Docker daemon 经 `tcp://127.0.0.1:2375` 可用；本机无 docker 二进制，使用静态 CLI + compose/buildx 插件。
- daemon 与 box 不共享 `/workspace` bind mount，故用无 bind 的 compose：schema/证书打进镜像。
- 未改组仓；旧 B demo（3307/8080/8081/5174/5175）未停。
- PB-C03 BND：无 C-046 风格 SQL 直插边界订单（c030 客户/商品），等待 ChallengeCJobs（C_JOBS_DELAY_MS=5000）。
- 开发自测 ≠ 独立验收：本报告为 R2 独立 API/DB 验收驱动结果。
