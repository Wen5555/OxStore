# C-033 独立验收结果（API + MySQL）

- 时间（Asia/Singapore）：2026-12-09T10:11:42+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- 分支：`docs/c030-align-c000`
- Base URL：`https://127.0.0.1:8443`（PAYMENT_REQUIRE_HTTPS=true）
- 镜像标签：`oxstore/backend:c030-r2` / `oxstore/frontend-https:c030-r2` / `oxstore/mysql-c030:c030-r2`
- Compose 项目：`oxstore-c030-r2`；HTTP `8088` HTTPS `8443` MySQL host `3310`→容器 `3306`；DB=`oxstore_c030_local`
- 证据目录：`runs/c033/20261209-100959`
- 汇总：PASS=38 FAIL=0 BLOCKED=0

## 逐案

| case_id | status | detail |
|---|---|---|
| PB-C04-AC1-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC1-NEG | PASS | http=400 msg=不支持部分取消 |
| PB-C04-AC2-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC2-NEG | PASS | http=409 msg=订单已开始发货，不可取消 |
| PB-C04-AC2-NEG2 | PASS | http=409 msg=订单已完成，不可取消 |
| PB-C04-AC3-POS | PASS | http=200 status=CANCELLED |
| PB-C04-AC3-NEG | PASS | http=409 msg=订单已完成，不可取消 |
| PB-C04-AC4-POS | PASS | refunds=1 stock 10->10 |
| PB-C04-AC4-POS2 | PASS | refunds=0 stock_restored=True |
| PB-C04-AC4-CON | PASS | refunds=1 stock 10->10 |
| PB-C04-AC5-POS | PASS | as=201 cancel=409 msg=订单已有售后申请，不可取消 |
| PB-C04-AC5-CON | PASS | as=201 cancel=409 status=SHIPPED |
| PB-C04-AC6-POS | PASS | auto=True manual=True after={'id': 3, 'name': 'C030-低库存-1', 'stock': '1', 'status': 'ONLINE', 'offline_reason': None} |
| PB-C08-AC1-POS | PASS | as=201 att=5 rows=1 |
| PB-C08-AC2-POS | PASS | shipped=201 completed=201 |
| PB-C08-AC2-NEG | PASS | msgs=PENDING_PAYMENT:409:当前订单状态不可申请售后,PAID:409:当前订单状态不可申请售后,CONFIRMED:409:当前订单状态不可申请售后,PREPARED:409:当前订单状态不可申请售后,CANCELLED:409:订单已取消 |
| PB-C08-AC3-POS | PASS | a1=201 a2=201 rows=2 |
| PB-C08-AC3-NEG | PASS | a2=该商品已申请过售后 a3=该商品已申请过售后 |
| PB-C08-AC4-BND | PASS | eq=201 part=201 |
| PB-C08-AC4-NEG | PASS | http=400 msg=售后数量不能超过购买数量 |
| PB-C08-AC5-NEG | PASS | http=401 msg=请先登录 |
| PB-C08-AC5-NEG2 | PASS | b=403:无权操作 s=403:无权操作 |
| PB-C08-AC6-POS | PASS | status=PENDING stock_same=True |
| PB-C09-AC1-POS | PASS | title_only=201 |
| PB-C09-AC2-NEG | PASS | blank=请填写标题 missing=请填写标题 |
| PB-C09-AC3-POS | PASS | att=6 images=1 link_http=400 link_ok=True |
| PB-C09-AC4-POS | PASS | title=no-draft probes_reject=True |
| PB-C09-AC5-POS | PASS | status=SHIPPED stock_same=True |
| PB-C10-AC1-POS | PASS | found=True status=PENDING list=200 |
| PB-C10-AC2-POS | PASS | keys_ok=True target_keys=['afterSaleId', 'orderId', 'orderNo', 'orderItemId', 'productId', 'productName', 'customerId', 'customerName', 'quantity', 'title', 'description', 'images', 'status', 'submittedAt', 'result', 'processedAt', 'refund'] |
| PB-C10-AC2-NEG | PASS | status=PENDING rejects=True |
| PB-C10-AC3-POS | PASS | results=RETURN:200,REFUND:200,EXCHANGE:200,RETURN_REFUND:200 |
| PB-C10-AC4-POS | PASS | before=PENDING after=PROCESSED |
| PB-C10-AC4-NEG | PASS | second=409 msg=售后结果已登记 |
| PB-C10-AC5-POS | PASS | return_stock=8->10 rr=4->5 |
| PB-C10-AC5-POS2 | PASS | refund_stock_same=True exchange_same=True |
| PB-C10-AC6-POS | PASS | statuses=COMPLETED,COMPLETED,COMPLETED |
| PB-C10-AC7-POS | PASS | auto=True manual=True |

## 环境说明

- Docker daemon 经 `tcp://127.0.0.1:2375` 可用；本机无 docker 二进制，使用静态 CLI + compose/buildx 插件。
- 未改组仓；旧 demo 栈未停；SUT 为 `oxstore-c030-r2`。
- PB-C04 在本轮对 live SUT 重跑（含 AC5 待处理阻止商家取消），未复制 C-031 结果。
- 重点已覆盖：待处理阻止商家取消；重复登记「售后结果已登记」；无草稿/撤回接口；登记结果后原订单状态不变。
- admin after-sales 列表分页：`page>=1`（C-000/实现约束）。
- 开发自测 ≠ 独立验收：本报告为 R2 独立 API/DB 验收驱动结果。
