# AG-019 空库、旧库升级、重复迁移、备份恢复与重启演练

- 执行人：R5；开始 2026-12-21 17:37；真实镜像 `0.1.0-iteration4-challenge-c.1` → `0.1.0-agent-stage1.1`，MySQL 8.0.46，一次性 Compose 项目 `oxstore-test-agentdrill`（结束即删），未触碰任何线上环境
- 结果：**28/28 项通过**

| 检查 | 结果 | 备注 |
| --- | --- | --- |
| A1 the empty database starts with the complete schema (agent + cart tables present) | 通过 |  |
| A2 the tool classifies a new database as agent_cart | 通过 |  |
| A3 the Feed answers on an empty store (200, 0 products) | 通过 |  |
| A4 the Feed without the key is refused (401) | 通过 |  |
| B1 the challenge-C dataset is seeded (orders, payments, logistics) | 通过 |  |
| B2 the old stack serves and the seller can log in | 通过 |  |
| B3 a product with a real image is published through the API | 通过 |  |
| B4 the image is served byte for byte | 通过 |  |
| B5 the dataset has history to lose (orders, payments, logistics, customers, products all non-empty) | 通过 |  |
| B6 a buyer can log in before the upgrade | 通过 |  |
| B7 migrate_agent.py upgrades C -> latest (V10..V13), backup restorable, equals a fresh install | 通过 |  |
| B8 no row of history was lost or added (same counts in every table) | 通过 |  |
| B9 the new images start on the upgraded database | 通过 |  |
| B10 every product on sale is in the Feed with a unique SKU | 通过 |  |
| B11 the uploaded image is still served byte for byte by the new images | 通过 |  |
| B12 seller and buyer still log in | 通过 |  |
| B13 the new backend's own recovery settles the stored provider event: exactly that payment_success is added, nothing else moves | 通过 |  |
| C1 receipt, session, cart and line are all still there after restarting every service | 通过 |  |
| C2 history and images are still there after the restart | 通过 |  |
| D1 the backup (database dump + uploads archive) is non-empty | 通过 |  |
| D2 the project's volumes are gone (a real loss, not a restart) | 通过 |  |
| D3 the restored database has exactly the data it had (same counts) | 通过 |  |
| D4 the Agent rows are back, byte for byte | 通过 |  |
| D5 the restored uploads serve the image byte for byte | 通过 |  |
| D6 the restored database classifies as agent_cart | 通过 |  |
| D7 the restored stack serves logins and the Feed | 通过 |  |
| E1 run 1: repeatable, nothing changes (rows, SKUs, schema equals a fresh install) | 通过 |  |
| E2 run 2: repeatable, nothing changes (rows, SKUs, schema equals a fresh install) | 通过 |  |

## 说明（给复核的人）

- 种子数据（`seed_challenge_c_demo.py`）有订单、支付、物流，**没有退款和售后记录**；这两张表照常统计，升级前后行数必须一致，但不要求非空。
- 种子里有一条已存下的服务商“支付成功”事件，状态是待处理。新后端启动后会自己处理它，使 `payment_success` 恰好多 1 行；这是后端的正常恢复，不是迁移造成的。B13 等它处理完并断言“只多这 1 行、其他表不动”，C、D、E 对照这个稳定后的基线。
- 本演练的第一版曾在 D3/E 因为这个时机问题时好时坏地失败；原因查清后才改成 B13 的写法，没有放宽任何一项断言。

命令：`python scripts/verify_agent_upgrade_drill.py --old-version <旧版本> --new-version <新版本> --evidence-dir <目录>`
