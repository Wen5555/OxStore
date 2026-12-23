# 阶段 3 公网部署记录（2026-12-23）

部署由配置经理 Wen5555 授权后执行。**这是部署记录，不是 G3 验收**：`AG-062` 仍未通过。

## 1. 结果

| 项 | 内容 |
| --- | --- |
| 站点 | `https://oxstore.orionwen.cn` |
| 版本 | `0.1.0-agent-stage3.0`，源码 `develop` `98efb8e` |
| 切换前 | `0.1.0-agent-stage2.0`，V13，`AGENT_RELEASE_STAGE=2`，14 个商品、订单 B 7 张 / C 2 张 |
| 数据库 | V14、V15 依次成功；备份可恢复；结构与新建库一致；商品数和订单合同版本不变 |
| 切换后 | `AGENT_RELEASE_STAGE=3`，`SMS_OUTBOX_DIR=/tmp/sms-outbox`；MySQL 容器未重建 |
| 停机 | 后端停止 117 秒 |

配置改动只有两处：`compose.yml` 增加 `SMS_OUTBOX_DIR`；`.env` 改版本号、发布阶段并加上该变量。

## 2. 部署前

- 本地演练 [12/12](../stage3-rehearsal/README.md)（同一镜像，含回退到阶段 2）。
- 线上库副本预演通过后删除了副本库。

## 3. 部署后验证

- `check_agent_public.py --expect-stage 3`：全部通过（19 项）；`merchant_agent` 未开放。
- 公网接口走完：结算 → 缺址下单 → `permalink_url` → 验证码登录 → 支付 → 补址 → 取消，库存回到下单前。
- 后端日志 0 条 ERROR，未出现商户密钥；同机 `orionwen.cn` 正常。

公网上没有用真实浏览器点页面（浏览器走查只在本地演练做过），课程平台测试未做。

验证留下的数据：一个虚构号码 `13800000099` 的自动账号、一张已取消订单（含模拟退款记录）。

## 4. 需要知道的

- **号码冲突**：1 个手机号被 2 个账号使用，迁移没有自动归属。这个号码不能用于注册、验证码登录和下单归户；两个账号仍可用用户名密码登录。处理办法见 [migrations.md](../../migrations.md) §3。
- **取验证码**：`docker compose -f compose.yml -f compose.https.yml -f compose.override.yml exec backend cat /tmp/sms-outbox/<手机号>.txt`。能进服务器的人可以登录任意手机号账号。
- **内存**：部署后 MySQL 375 MB / 上限 450 MB，整机可用约 276 MB。

## 5. 回滚

`.env` 改回 `OXSTORE_VERSION=0.1.0-agent-stage2.0`、`AGENT_RELEASE_STAGE=2` 后 `up -d --no-build --pull never --wait`。旧镜像可在 V15 库上读写（演练已验证），不用恢复数据库。

备份在服务器 `/opt/oxstore/backup/`：`shop-before-agent-20261223-184000-*.sql`、`env-before-stage3-20261223-183933`、`compose.yml.before-stage3-20261223-183933`、`nginx.https.conf.before-stage3-20261223-183933`。
