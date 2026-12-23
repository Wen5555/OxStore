# Agent+ 数据迁移：手机号归属与验证码（V14，AG-016）

V10～V13 的升级步骤见 [runbook.md](runbook.md)。本页只写 V14 带来的东西、冲突处理，以及给 AG-010、AG-029 的接口。
V15（政策知识库与对话审计，只新增两张表、不改现有数据）见 [AG-017-021-知识库与审计交接.md](AG-017-021-知识库与审计交接.md)。

## 1. V14 增加了什么

| 对象 | 用途 |
| --- | --- |
| `customer.phone_normalized`（唯一，可空） | 该账号拥有的 11 位大陆手机号；不是手机号或存在未处理冲突时为空。`customer.phone` 保持原样 |
| `customer_phone_conflict` | 不能自动归属的历史号码清单 |
| `phone_identity_lock` | 每个号码一行，事务内锁住，保证同一号码的注册、验证码登录、下单串行 |
| `phone_verification_code` | 登录验证码，只存哈希 |

手机号规范化（`MobilePhones`，V14 的 SQL 与它一致）：去掉空格、制表符、连字符，允许 `+86`、`0086`、`86` 前缀，
其后须为 `1[3-9]` 加 9 位数字。

## 2. 升级

**本版本后端依赖 V14：先升级数据库，再启动新后端。** 在 V13 库上启动新后端，顾客相关查询会报缺列。

```bash
python3 scripts/migrate_agent.py --container <mysql容器名> --database <库名> --backup-dir <备份目录>
```

结果里的 `phone_identity` 只给数量（冲突号码数、涉及账号数、已分配账号数），不输出号码。脚本可重复执行。
回退到旧后端后注册的账号没有 `phone_normalized`，再次升级前重跑一次 V14 即可补上。

## 3. 冲突处理（人工）

冲突有两种：`DUPLICATE_PHONE`（多个账号留了同一号码）、`USERNAME_TAKEN`（某账号的用户名是这个号码，但它的手机号不是）。
有未处理记录的号码：注册该号码返回 409（`40919`），下单与验证码登录不会把它归给任何账号。不按“第一条记录”选人，不自动合并。

查看（输出含个人信息，不要提交进仓库或发到群里）：

```sql
SELECT x.phone_normalized, x.reason, c.id, c.username, c.registered_at
  FROM customer_phone_conflict x JOIN customer c ON c.id = x.customer_id
 WHERE x.resolved_at IS NULL
 ORDER BY x.phone_normalized, c.id;
```

向当事人核实后，把号码给确认的账号，并关闭该号码的全部记录（`<号码>`、`<账号 id>`、`<说明>` 换成实际值）：

```sql
START TRANSACTION;
UPDATE customer SET phone_normalized = '<号码>' WHERE id = <账号 id>;
UPDATE customer_phone_conflict SET resolved_at = NOW(6), resolution_note = '<说明>'
 WHERE phone_normalized = '<号码>';
COMMIT;
```

重跑 V14 不会覆盖已处理的结果。

## 4. 给后续任务的接口

| 任务 | 用法 |
| --- | --- |
| AG-010（`complete` 归属） | 在下单事务里调 `PhoneIdentityService.resolveOrCreate(buyer.phone)`，返回已锁住的顾客行。事务须为 `READ_COMMITTED`，锁顺序：回执 → 会话 → 手机号/顾客 → 商品按编号升序。`PhoneIdentityConflictException` 转成 ACP 的 `409 INVALID_PARAMS`、`param=$.buyer.phone`；号码无效时先按协议返回 `400 INVALID_PARAMS`，不要依赖本服务的中文异常 |
| AG-029（验证码登录） | 发送：`PhoneCodeService.issue(phone)` 返回明文验证码，由调用方投递，**不得写日志或放进响应**；60 秒内重复发送返回 429。校验：`consume(phone, code)` 成功只返回一次 `true`；**先校验、后开事务**调用 `resolveOrCreate` |

验证码有效 5 分钟，错 5 次作废，只认最新一条。短信通道和发送接口的按来源限频不在 AG-016 范围内，AG-029 需要决定。

## 5. 已知边界

- 密码注册**不验证手机号归属**（原有行为）。先用某号码注册的账号会被当作该号码的账号，之后该号码的下单会归到它名下。
  要消除这一点，需要注册时也验码，属于需求变更。
- 账号自动创建时用户名为手机号、随机密码只存哈希；本人用验证码登录后设置密码。

## 6. 验证

- `PhoneIdentityIntegrationTest`：默认 H2；可用 `-Dox.phone.db.*` 指向 MySQL（见类注释）。
- `python scripts/verify_agent_migration.py`：一次性 MySQL 8.0.46 容器，含 V14 的冲突清单、重跑和中断续跑检查。
