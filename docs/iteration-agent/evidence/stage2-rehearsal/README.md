# 阶段 2 部署演练（本地，未触碰任何服务器）

- 执行人：R5；开始 2026-12-22 11:42；`0.1.0-agent-stage1.1`（线上现状）→ `0.1.0-agent-stage2.0-rc`，MySQL 8.0.46，一次性 Compose 项目，结束即删
- 结果：**19/19 项通过**

| 检查 | 结果 | 备注 |
| --- | --- | --- |
| 1.1 two products published through the API | 通过 |  |
| 1.2 the database has no cart tables yet | 通过 |  |
| 1.3 public probe passes at stage 1 (https rule aside) | 通过 |  |
| 2.1 migrate_agent.py applies only V13, backup restorable, equals a fresh install | 通过 |  |
| 2.2 no business row changed | 通过 |  |
| 3.1 public probe passes at stage 2, 18 checks (https rule aside) | 通过 |  |
| 3.2 create through Nginx -> 201 with integer-cent totals | 通过 |  |
| 3.3 same Idempotency-Key replays the same cart | 通过 |  |
| 3.4 PUT replaces the whole list | 通过 |  |
| 3.5 public preview answers without any credential and carries no buyer | 通过 |  |
| 3.6 with the cart row locked on real MySQL the preview still answers at once (the platform GET waits) | 通过 |  |
| 3.7 cancel, then 404 CART_NOT_FOUND | 通过 |  |
| 3.8 stock, orders and the web cart are untouched | 通过 |  |
| 3.9 seller status page: stage 2, checks pass, gateway self-check succeeds inside the container | 通过 |  |
| 4.1 the old stage 1 images run on the V13 database and pass the stage 1 probe | 通过 |  |
| 4.2 the old images can still write (a product is published) | 通过 |  |
| 5.1 discovery stops advertising carts | 通过 |  |
| 5.2 the cart routes themselves stay reachable at stage 1: the stage flag only controls what is advertised | 通过 |  |
| 6.1 the cart created before the rollback is still there | 通过 |  |

## 给部署的人

1. 停后端 → `python scripts/migrate_agent.py --container <mysql容器> --database shop --backup-dir <备份目录>`（只会执行 V13）。
2. 换阶段 2 镜像，`.env` 里 `AGENT_RELEASE_STAGE=2`，`docker compose up -d --wait`。
3. `AGENT_MERCHANT_API_KEY=… python scripts/check_agent_public.py --base-url <公网地址> --expect-stage 2`。
4. 回退：换回阶段 1 镜像和 `AGENT_RELEASE_STAGE=1` 即可，V13 的表保留，不需要回滚数据库。
5. 只把 `AGENT_RELEASE_STAGE` 改回 1 而保留新镜像时，`/carts` 接口仍然可以调用，只是发现文档不再公布。要彻底关闭须换回旧镜像。

演练用明文 http，探测脚本里“入口为 https”一项按预期失败、不计入；公网部署时它必须通过。
