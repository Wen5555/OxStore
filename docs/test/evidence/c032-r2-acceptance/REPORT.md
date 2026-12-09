# C-032 独立验收结果（地址、配送与物流）

- 时间（Asia/Singapore）：2026-12-09T11:10:03+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- 分支：`docs/c030-align-c000`
- Base URL：`https://127.0.0.1:8443`；Compose `oxstore-c030-r2`；MySQL host `3310`；DB=`oxstore_c030_local`
- 证据目录：`runs/c032/20261209-110901`
- 汇总：PASS=31 FAIL=0 BLOCKED=0

## 范围

按 `execution/C032.md`：覆盖 PB-C05（12）+ PB-C06（11）+ PB-C07（8）= 31 案。
**物流模拟用 Mock**（SQL 推进 `order_logistics.status` / `exception_message`）；**发货与地址用真实后端 + MySQL**（C-000：`PUT /me/addresses`、`carrierCode`/`trackingNo`、`shop_order.delivery_*` 固化快照、`order_logistics`）。

Sprint done-when 核对：V14～V16 全 AC；地址变更不改订单；未付不能发货；签收不完成（物流 DELIVERED ≠ 订单 COMPLETED）；物流查询无副作用；完成后可查、取消后不可查。

## 逐案

| case_id | status | detail |
|---|---|---|
| PB-C05-AC1-POS | PASS | http=200 status=SHIPPED carrier=SF |
| PB-C05-AC2-POS | PASS | http=200 total=20.50 status=SHIPPED |
| PB-C05-AC2-NEG | PASS | partial=400 item_path=500 status=PREPARED |
| PB-C05-AC3-NEG | PASS | msg=订单尚未支付，无法发货 status=PENDING_PAYMENT |
| PB-C05-AC3-NEG2 | PASS | paid=409 conf=409 status=CONFIRMED |
| PB-C05-AC3-NEG3 | PASS | http=400 status=PREPARED msg=请选择收货地址 |
| PB-C05-AC3-NEG4 | PASS | http=409 msg=订单已取消，不可发货 |
| PB-C05-AC4-POS | PASS | SF_in_list=True ship=200 status=SHIPPED |
| PB-C05-AC4-NEG | PASS | status=PREPARED msg_has_fixed=True |
| PB-C05-AC5-POS | PASS | http=200 tracking=NEW-TRACK |
| PB-C05-AC5-NEG | PASS | carrier=SF c2=500 c3=409 |
| PB-C05-AC6-POS | PASS | status=SHIPPED stock_same=True ex=配送异常，请等待商家处理 |
| PB-C06-AC1-POS | PASS | n=5 defaults=1 |
| PB-C06-AC1-POS2 | PASS | deleted=5 defaults_after=0 |
| PB-C06-AC2-POS | PASS | http=201 msg=ok |
| PB-C06-AC2-NEG | PASS | c1=400 c2=400 c3=400 |
| PB-C06-AC3-NEG | PASS | anon=401:无权操作 other=403:无权操作 |
| PB-C06-AC3-NEG2 | PASS | put=403 list=403 |
| PB-C06-AC4-POS | PASS | loc_changed_independent=True |
| PB-C06-AC5-POS | PASS | http=201 recipient=备选乙 |
| PB-C06-AC5-NEG | PASS | http=400 msg=请选择收货地址 |
| PB-C06-AC6-POS | PASS | snap_recipient=固化前 |
| PB-C06-AC6-NEG | PASS | put=500 patch=405 recipient=固化前 |
| PB-C07-AC1-POS | PASS | me=200 admin=200 side_effect_free=True |
| PB-C07-AC2-POS | PASS | confirm=200 status=COMPLETED logistics=200 |
| PB-C07-AC2-NEG | PASS | http=409 msg=订单尚未发货，暂无物流信息 |
| PB-C07-AC2-NEG2 | PASS | http=409 msg=订单已取消 |
| PB-C07-AC3-POS | PASS | msg=暂无物流跟踪信息 status=None carrier=SF |
| PB-C07-AC4-POS | PASS | statuses=['COLLECTED', 'IN_TRANSIT', 'OUT_FOR_DELIVERY', 'DELIVERED'] order=SHIPPED |
| PB-C07-AC5-POS | PASS | order_status=SHIPPED |
| PB-C07-AC5-NEG | PASS | http=403 msg=无权操作 |

## Mock vs 真实

| 能力 | 方式 | 用例 |
|---|---|---|
| 商家发货 SHIP / 运单更正 / 承运商列表 | 真实 HTTPS + MySQL | PB-C05 全部 |
| 地址簿 CRUD、下单固化、改簿不影响订单 | 真实 HTTPS + MySQL | PB-C06 全部 |
| 物流查询 GET（本人/商家） | 真实 HTTPS + MySQL 读 | PB-C07-AC1/AC2/AC3/AC5-NEG |
| 物流四态推进、配送异常文案 | **Mock SQL**（不靠 LogisticsSimulator 时钟） | PB-C05-AC6-POS、PB-C07-AC4-POS、PB-C07-AC5-POS |
| 客户默认交易地点 vs 收货地址独立 | 地点无公开 PUT → **Mock SQL** 改 `customer.location` | PB-C06-AC4-POS |

## 观察要点

- 未付 SHIP → `订单尚未支付，无法发货`；无固化地址（异常数据）→ `请选择收货地址`；已取消 → `订单已取消，不可发货`
- 缺 carrier/tracking → `请选择物流服务商并填写运单号`；发货后可覆盖 trackingNo，不可换 carrier
- 地址簿 PUT 后订单 `delivery_*` 不变；无改订单配送地址 API（PUT/PATCH 拒绝）
- 签收（confirm-receipt）使订单 COMPLETED 后仍可查物流；取消后查物流 409；发货前查 409
- Mock 推进到 DELIVERED 时订单仍为 SHIPPED（签收不自动完成）
- PB-C05-AC3-NEG3 为用例允许的异常数据：临时 DROP `trg_shop_order_guard` + `chk_shop_order_delivery` 清空 delivery_* 后立刻恢复守卫

## 环境说明

- 真实 MySQL + 真实后端 HTTPS；物流状态机 Mock。
- 未改产品规则；本轮不推送（本地提交，不 push；不推 Wen5555/OxStore）。
