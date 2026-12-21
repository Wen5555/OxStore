# AG-018 Agent+ 数据库专项验证（MySQL 8.0.46）

- 执行时间：2026-12-21T17:12:37+08:00；执行人：R5；一次性 MySQL 容器，临时库用后即删，未触碰任何线上库
- 结果：**23/23 项通过**

## 一、分版本验证（V10～V13）

| 脚本 | 通过 | 说明 |
| --- | --- | --- |
| `verify_agent_v10_database.py` | 24/24 | 全部通过 |
| `verify_agent_v11_database.py` | 56/56 | 全部通过 |
| `verify_agent_v12_database.py` | 47/47 | 全部通过 |
| `verify_agent_v13_database.py` | 55/55 | 全部通过 |

## 二、事务、并发与不变量专项

| # | 检查 | 结果 | 备注 |
| --- | --- | --- | --- |
| 1 | stock '-1' is refused (CHECK 3819) | 通过 |  |
| 2 | stock '01' is refused (CHECK 3819) | 通过 |  |
| 3 | stock '' is refused (CHECK 3819) | 通过 |  |
| 4 | stock '1.5' is refused (CHECK 3819) | 通过 |  |
| 5 | stock 'abc' is refused (CHECK 3819) | 通过 |  |
| 6 | stock ' 1' is refused (CHECK 3819) | 通过 |  |
| 7 | stock 0 and a 30-digit stock are accepted exactly | 通过 |  |
| 8 | 8 concurrent first requests with one key: exactly one receipt is stored, the rest are refused (1062) | 通过 | [(1, 1062), (0, 0), (1, 1062), (1, 1062), (1, 1062), (1, 1062), (1, 1062), (1, 1062)] |
| 9 | the receipt count is 1 and its response is unchanged | 通过 |  |
| 10 | a stored response cannot be edited (replay returns the first answer forever, 1644) | 通过 |  |
| 11 | 8 concurrent completes of one session: exactly one order, the rest refused (1062) | 通过 | [(1, 1062), (1, 1062), (1, 1062), (1, 1062), (1, 1062), (0, 0), (1, 1062), (1, 1062)] |
| 12 | the session has exactly one order | 通过 |  |
| 13 | 8 concurrent saves of one SKU: exactly one wins, the rest get 1062 | 通过 | [(1, 1062), (0, 0), (1, 1062), (1, 1062), (1, 1062), (1, 1062), (1, 1062), (1, 1062)] |
| 14 | exactly one product has that SKU | 通过 |  |
| 15 | a failed replacement is refused (1062) | 通过 |  |
| 16 | the failed replacement left the old lines exactly as they were (atomic) | 通过 |  |
| 17 | while a writer replaces the list 60 times, a reader only ever sees a complete list (2 or 3 lines, never 0/1) | 通过 |  |
| 18 | cancel wins, the replacement that waited is refused (1644: a cancelled cart cannot change) | 通过 |  |
| 19 | the cancelled cart's snapshot is unchanged and the cart is CANCELED | 通过 |  |

## 三、使用的并发与事务 SQL（节选）

**same idempotency scope inserted by 8 connections at once**

```sql
INSERT INTO agent_idempotency_record(merchant_id,http_method,resource_path,idempotency_key,request_digest,response_status,response_body) VALUES ('acp-platform','POST','/carts','11111111-1111-4111-8111-111111111111','aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa',201,'{"id":"cart_1"}')
```

**8 connections turning checkout session 1 into an order**

```sql
INSERT INTO shop_order(order_no,customer_id,status,total_amount,created_at,contract_version,checkout_session_id) VALUES ('00000001-0000-4000-8000-000000000000',1,'PENDING_PAYMENT','10.00','2026-12-21 10:00:00.000000','A',1)  -- x8, different order_no
```

**8 sellers saving the same SKU on 8 different products**

```sql
UPDATE product SET sku='SKU-RACE' WHERE id=3  -- x8, different id
```

**a replacement whose last line is invalid (duplicate product)**

```sql
START TRANSACTION; DELETE FROM agent_cart_item WHERE cart_id=1;INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (10,1,0,1,'p1',1000,'9');INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (11,1,1,2,'p2',1000,'9');INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (12,1,2,2,'p2',1000,'9'); COMMIT;
```

**writer: 60 x (BEGIN; DELETE; INSERT 2 or 3 lines; COMMIT) on cart 2**

```sql
START TRANSACTION;DELETE FROM agent_cart_item WHERE cart_id=2;INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (1010,2,0,1,'p1',1000,'1');INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (1011,2,1,2,'p2',1000,'1');INSERT INTO agent_cart_item(id,cart_id,position,produc ...
```

**reader: 600 x SELECT COUNT(*) FROM agent_cart_item WHERE cart_id=2 while the writer runs**

```sql
SELECT COUNT(*) FROM agent_cart_item WHERE cart_id=2;SELECT COUNT(*) FROM agent_cart_item WHERE cart_id=2;SELECT COUNT(* ...
```

**cancel (holds the cart row 2 s) racing a replacement that waits for the row lock**

```sql
START TRANSACTION; SELECT id FROM agent_cart WHERE id=3 FOR UPDATE; SELECT SLEEP(2);UPDATE agent_cart SET status='CANCELED', canceled_at='2026-12-21 10:00:00.000000', version=1 WHERE id=3; COMMIT;
SELECT SLEEP(0.5); START TRANSACTION; SELECT id FROM agent_cart WHERE id=3 FOR UPDATE;DELETE FROM agent_cart_item WHERE cart_id=3;INSERT INTO agent_cart_item(id,cart_id,position,product_id,product_name_snapshot,unit_price_cents,quantity) VALUES (2001,3,0,2,'p2',1000,'7'); COMMIT;
```

## 四、覆盖的任务要求（AG-018）

| 要求 | 验证位置 |
| --- | --- |
| 唯一键 | v10 SKU 唯一；v11 会话编号、幂等范围、订单一单一会话；v13 购物车编号、一车一品、一车一位；本脚本并发验证 |
| 非负库存 | 本脚本：库存只接受规范非负整数（含 30 位数） |
| 会话状态 | v11：只能以进行中创建、终态冻结、完成必须指向本会话的订单 |
| 回执重放 | v11 保留期与不可改；本脚本：8 连接同键只存一份、响应不可改 |
| 购物车原子替换 | v13 全量替换；本脚本：失败整体回滚、并发读者只见完整列表、取消与替换竞争 |
| 订单一单一会话 | v11；本脚本：8 连接同时完成同一会话只产生 1 单 |
| 索引 | v13：`EXPLAIN` 确认走唯一索引；v10/v11 的键与索引形状 |
