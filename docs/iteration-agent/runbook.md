# Agent+ 运维手册：数据库升级、公网探测、回滚（AG-019 / AG-020）

> 范围：把已在线的挑战 C 数据库升到 Agent+ 结构（V10 商品目录、V11 幂等回执与结算会话、V12 Agent 订单契约 A），以及升级后的公网核对。
> 不含密钥、口令。阶段 2 的购物车表（V13，AG-014）和之后的迁移单独追加到本文。

## 1. 升级工具

`scripts/migrate_agent.py`：按“先备份再改”升级 **一个明确指定的** Docker MySQL 库。

```bash
python3 scripts/migrate_agent.py --container <mysql容器名> --database <库名> --backup-dir <备份目录> [--check-only]
```

做的事（第 4 步之前不改任何数据）：

1. 识别库的阶段；比挑战 C 更旧的库拒绝并提示先跑 `migrate_challenge_c.py`；不认识的结构拒绝。
2. 对“必须保留的数据”按**升级前已有的列**取每表行数和 SHA-256。
3. 写非空备份，并把备份恢复进临时库、核对摘要一致后删除临时库。
4. 依次执行 V10 → V11 → V12（均可重复执行；DDL 会隐式提交，失败不会自动回滚，按提示恢复备份）。
5. 核对：旧数据逐字节不变；各合同版本订单数、各状态订单数不变；每个商品都有唯一 SKU/SPU；Agent 表为空；
   **升级后的结构（列、索引、CHECK、外键、触发器）与用 `schema.sql` 新建的库完全一致**。

有其他连接时拒绝执行：先停后端（所有写入），再升级。`--check-only` 只分类、不改任何东西。

验证：`python scripts/verify_agent_migration.py`（需要 Docker；在一次性 MySQL 8.0.46 容器里造挑战 C 库并升级，14 项检查）。
`verify_agent_v10/v11/v12_database.py` 在 MySQL 8.0.46 上分别 24/24、56/56、47/47。

## 2. 升级步骤（以阿里云演示站为例）

1. 本机构建并保存镜像，上传到服务器 `incoming/`（只新增文件），在服务器上 `sha256sum -c SHA256SUMS`。
2. **演练**：把线上库 `mysqldump` 成副本，恢复到临时库（如 `shop_rehearsal`），对它跑 `migrate_agent.py`，通过后删临时库和临时文件。
3. 备份 `.env`、`compose.yml`、`nginx.https.conf`；加载镜像；写入新配置（`OXSTORE_VERSION`、`PLATFORM_BASE_URL`、
   `AGENT_MERCHANT_API_KEY`（服务器上随机生成）、`AGENT_MERCHANT_ID`、`AGENT_RELEASE_STAGE`）；`docker compose config -q`。
4. `docker stop <后端容器>` → `migrate_agent.py`（正式库）→ `docker compose up -d --no-build --pull never --wait`。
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
| 正式升级 | V10、V11、V12 依次成功；备份可恢复；订单合同版本与商品数不变；结构与新建库一致 |
| 切换 | 后端停止约 40 秒，MySQL 容器未重建 |
| 公网核对 | `check_agent_public.py` 13/13 通过（含商品图片公开可读）；首页、商品接口、`/me/cart` 正常；`orionwen.cn` 不受影响 |
| 配置位置 | 服务器 `app-c/OxStore-0.1.0-iteration4-challenge-c.1/.env`（权限 600）；密钥只在此文件，不入库、不入对话 |

遇到过的一个差异：生产库由容器初始化脚本创建，CHECK 文本带 `_latin1` 引入符，新建库带 `_utf8mb4`；内容是 ASCII，语义相同。
工具对比结构时去掉该引入符，`verify_agent_migration.py` 也按 latin1 载入基线来覆盖这种情况。
