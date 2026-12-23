# Agent+ 运维手册：数据库升级、公网探测、回滚（AG-019 / AG-020）

> 范围：把已在线的挑战 C 数据库升到 Agent+ 结构（V10 商品目录、V11 幂等回执与结算会话、V12 Agent 订单契约 A、V13 ACP 购物车、V14 手机号归属与验证码、V15 政策知识库与对话审计），
> 以及升级后的公网核对。不含密钥、口令。阶段 2 的购物车表（V13）在阶段 1 门禁通过前不要升到线上：阶段 1 升级用 `--through V12`。

## 1. 升级工具

`scripts/migrate_agent.py`：按“先备份再改”升级 **一个明确指定的** Docker MySQL 库。

```bash
python3 scripts/migrate_agent.py --container <mysql容器名> --database <库名> --backup-dir <备份目录> [--through V12|V13|V14|V15] [--check-only]
```

`--through V12` 在 V12 停下（阶段 1 的线上升级用它，购物车表不会被创建）；默认升到最新（V15，详见 [migrations.md](migrations.md)；新后端依赖 V14，阶段 4 功能依赖 V15）。库已经高于 `--through` 时会拒绝，
工具不降级。库所处阶段：`challenge_c`（待升级）、`agent_partial`（被打断的一次升级，重跑即可）、`agent_v12`（V10～V12 完整）、`agent_cart`（V13 也完整）、`agent_phone`（V14 也完整）、`agent_knowledge`（V15 也完整）。

做的事（第 4 步之前不改任何数据）：

1. 识别库的阶段；比挑战 C 更旧的库拒绝并提示先跑 `migrate_challenge_c.py`；不认识的结构拒绝。
2. 对“必须保留的数据”按**升级前已有的列**取每表行数和 SHA-256。
3. 写非空备份，并把备份恢复进临时库、核对摘要一致后删除临时库。
4. 依次执行 V10 → V11 → V12 → V13 → V14 → V15，到 `--through` 为止（均可重复执行；DDL 会隐式提交，失败不会自动回滚，按提示恢复备份）。
5. 核对：旧数据逐字节不变；各合同版本订单数、各状态订单数不变；每个商品都有唯一 SKU/SPU；Agent 表为空；
   **升级后的结构（列、索引、CHECK、外键、触发器）与用 `schema.sql` 新建的库完全一致**（只在升到最新版本时比较，
   因为 `schema.sql` 描述的是最新结构；停在 V12 时报告 `schema_equals_fresh_install: null`）。

有其他连接时拒绝执行：先停后端（所有写入），再升级。`--check-only` 只分类、不改任何东西。

验证：`python scripts/verify_agent_migration.py`（需要 Docker；在一次性 MySQL 8.0.46 容器里造挑战 C 库，先 `--through V12` 再升到最新，
另一个库一步到最新，另查 V14 冲突清单）。`verify_agent_v10/v11/v12/v13_database.py` 在 MySQL 8.0.46 上分别 24/24、56/56、47/47、55/55。

## 2. 升级步骤（以阿里云演示站为例）

1. 本机构建并保存镜像，上传到服务器 `incoming/`（只新增文件），在服务器上 `sha256sum -c SHA256SUMS`。
2. **演练**：把线上库 `mysqldump` 成副本，恢复到临时库（如 `shop_rehearsal`），对它跑 `migrate_agent.py`，通过后删临时库和临时文件。
3. 备份 `.env`、`compose.yml`、`nginx.https.conf`；加载镜像；写入新配置（`OXSTORE_VERSION`、`PLATFORM_BASE_URL`、
   `AGENT_MERCHANT_API_KEY`（服务器上随机生成）、`AGENT_MERCHANT_ID`、`AGENT_RELEASE_STAGE`）；`docker compose config -q`。
4. `docker stop <后端容器>` → `migrate_agent.py --through V12`（正式库；阶段 1）→ `docker compose up -d --no-build --pull never --wait`。
   MySQL 容器与数据卷不重建；站点中断约 1 分钟。
5. 公网核对：`python3 scripts/check_agent_public.py --base-url https://<域名>`（密钥从环境变量读，不打印），再抽查首页、商品接口。

## 3. 回滚

升级前的备份都在服务器 `/opt/oxstore/backup/`：`shop-before-agent-<时间>-<随机>.sql`（数据库）、
`env-before-agent-<时间>`、`compose.yml.before-agent-<时间>`、`nginx.https.conf.before-agent-<时间>`（配置）。

1. `docker compose -f compose.yml -f compose.https.yml -f compose.override.yml stop backend frontend`
2. 把三个配置备份拷回原位（`.env` 保持 600 权限），`OXSTORE_VERSION` 即回到旧版本。
3. 需要回退数据库时：把 `shop-before-agent-*.sql` 恢复到新建库后切换，或在停写后 drop 并重建 `shop` 再导入（先再备份一次当前库）。
   旧版本后端不认识 Agent 新增的列和约束，**不要**只回滚镜像而保留已升级的库后继续写入。
4. `docker compose ... up -d --no-build --pull never --wait`，核对首页与商品接口。
5. 旧镜像 `oxstore/*:0.1.0-iteration4-challenge-c.1` 仍保留在服务器上。

## 4. 记录：2026-12-21 阿里云 oxstore.orionwen.cn 升级到 `0.1.0-agent-stage1.1`

| 项 | 内容 |
| --- | --- |
| 源码 | `develop` `e2a672e`（含 #63 ～ #68） |
| 升级前 | 挑战 C 结构，30 张表，14 个商品，订单 7 张 B、2 张 C |
| 演练 | 线上库副本，通过（`schema_equals_fresh_install=true`） |
| 正式升级 | V10、V11、V12 依次成功（当时的工具把 V12 完整记为 `agent`，现称 `agent_v12`）；备份可恢复；订单合同版本与商品数不变；结构与新建库一致 |
| 切换 | 后端停止约 40 秒，MySQL 容器未重建 |
| 公网核对 | `check_agent_public.py` 13/13 通过（含商品图片公开可读）；首页、商品接口、`/me/cart` 正常；`orionwen.cn` 不受影响 |
| 配置位置 | 服务器 `app-c/OxStore-0.1.0-iteration4-challenge-c.1/.env`（权限 600）；密钥只在此文件，不入库、不入对话 |

遇到过的一个差异：生产库由容器初始化脚本创建，CHECK 文本带 `_latin1` 引入符，新建库带 `_utf8mb4`；内容是 ASCII，语义相同。
工具对比结构时去掉该引入符，`verify_agent_migration.py` 也按 latin1 载入基线来覆盖这种情况。

## 5. V13（AG-014）：ACP 购物车表

`V13__agent_cart.sql` 新增 `agent_cart` 与 `agent_cart_item`（空表，应用不写入，AG-007/AG-008 之前不会有数据），不改任何已有表。

字段与索引：

| 表 | 关键字段 | 键与索引 | 用途 |
| --- | --- | --- | --- |
| `agent_cart` | `public_id`（对外编号 `cart_…`）、`merchant_id`、`status`（`IN_PROGRESS`/`CANCELED`）、`currency`（仅 CNY）、`buyer_json`（对象）、`expires_at`（空=不过期）、`version`、`created_at/updated_at/canceled_at` | 主键 `id`；`uk_agent_cart_public(public_id)`；`idx_agent_cart_merchant(merchant_id,id)`；`idx_agent_cart_expiry(status,expires_at)` | 查询一律按（商户，对外编号），商户之间互不可见；创建后 24 小时过期，成功替换续期 24 小时；“过期”不是状态，由 `expires_at` 推出 |
| `agent_cart_item` | `cart_id`、`position`（行序）、`product_id`、`product_name_snapshot`、`unit_price_cents`（分，>0）、`quantity`（规范正整数文本，不丢位） | 主键 `id`；`uk_agent_cart_item_product(cart_id,product_id)`；`uk_agent_cart_item_position(cart_id,position)`；`idx_agent_cart_item_product(product_id)` | 每车每商品一行；单价和名称是写入时的快照 |

规则（数据库强制）：购物车只能以 `IN_PROGRESS` 创建；`public_id`/`merchant_id`/`created_at` 不可改；`version` 不回退；取消后整车和所有行冻结，
购物车永不删除，所以取消响应返回的最终快照可以追溯；进行中的购物车可以全量替换（先删旧行再写新行，同一事务）。

并发：服务端对一辆车的替换、取消先 `SELECT … FOR UPDATE` 锁这一行（锁顺序：幂等回执 → 购物车/结算会话 → 手机号/顾客 → 商品按编号升序）；
锁住一辆车不阻塞其他车（`verify_agent_v13_database.py` 用 `NOWAIT` 验证）。查询走唯一索引（同脚本用 `EXPLAIN` 验证）。

## 阶段 2 部署（V12 → V13，AGENT_RELEASE_STAGE=2）

前提：G1 正式关闭且 AG-052 通过，部署另行授权（见 `evidence/stage1-gate/G1-unlock-decision.md` 第 1 条）。步骤、回退方法和本地演练结果（19/19）见 [evidence/stage2-rehearsal/README.md](evidence/stage2-rehearsal/README.md)。过期购物车不需要定时清理任务。

## 阶段 3 部署（V13 → V15，AGENT_RELEASE_STAGE=3）

**已于 2026-12-23 执行**，见[部署记录](evidence/stage3-deploy/README.md)。步骤同第 2 节，差别只有以下几项：

1. **必须先升库**：新后端依赖 V14。停后端后执行 `migrate_agent.py`（默认升到最新 V15，不加 `--through`；V15 只新增两张空表），正式库之前先在副本上演练；
   V14 会生成手机号冲突清单，有冲突的号码先人工核对（见 [migrations.md](migrations.md)）。
2. `.env`：`OXSTORE_VERSION` 换新版本号，`AGENT_RELEASE_STAGE=3`。
3. 是否开手机号验证码登录由 `SMS_OUTBOX_DIR` 决定。留空则关闭（`permalink_url` 打开后只能用用户名密码登录，
   下单时自动建的账号没有人知道密码，**买家无法付款**）。课程演示需要设为容器内目录，如 `/tmp/sms-outbox`，
   取码：`docker compose exec backend cat /tmp/sms-outbox/<手机号>.txt`。能进服务器的人可以登录任意手机号账号。
4. 公网核对：`check_agent_public.py --base-url https://<域名> --expect-stage 3`，再用测试手机号走一遍
   结算 → `permalink_url` → 验证码登录 → 支付 → 补址。
5. 回滚：`OXSTORE_VERSION` 改回阶段 2、`AGENT_RELEASE_STAGE=2` 后 `up -d` 即可，旧镜像在升级后的库上正常读写（12-23 的演练是 V14；V15 只新增表，部署前重跑演练确认），不必恢复数据库。
   回退期间注册的账号没有 `phone_normalized`，再次升级前重跑一次 V14 补齐（见 [migrations.md](migrations.md)）。

以上步骤已在本地用 Docker 镜像演练：[evidence/stage3-rehearsal](evidence/stage3-rehearsal/README.md)。
