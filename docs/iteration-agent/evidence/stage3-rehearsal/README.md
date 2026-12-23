# 阶段 3 部署演练（2026-12-23 18:33）

`0.1.0-agent-stage2.0`（V13，阶段 2）→ `0.1.0-agent-stage3.0`（V15，阶段 3），MySQL 8.0.46，一次性 Compose 项目，HTTPS 用自签证书，结束即删。没有接触线上环境。

结果：**12/12**

| 检查 | 结果 |
| --- | --- |
| 1.1 a buyer registers on the old version | 通过 |
| 1.2 a product with an image is published | 通过 |
| 1.3 public probe passes at stage 2 (https rule aside) | 通过 |
| 2.1 migrate_agent.py applies V14 and V15, backup restorable, equals a fresh install | 通过 |
| 2.2 no business row changed | 通过 |
| 3.1 public probe passes at stage 3 over https, 19 checks | 通过 |
| 3.2 the buyer registered before the upgrade still logs in | 通过 |
| 3.3 concurrency self-test through Nginx over https, codes read from the container's outbox | 通过 |
| 3.4 buyer walk in a real browser over https (payment requires https here) | 通过 |
| 4.1 the old images run on the V15 database and pass the stage 2 probe | 通过 |
| 4.2 the old images can still write | 通过 |
| 5.1 stage 3 comes back | 通过 |

新版本镜像由 `develop` `98efb8e` 构建（与线上部署的是同一份）。脚本：`scripts/verify_agent_stage3_rehearsal.py`。
