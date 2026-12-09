# C-039 配置、HTTPS、图片卷与模拟器运行交接

任务：C-039（R5）。依赖 C-000、C-017。交接对象：R1/R4（按本文启动与配置）、R2（C-037）、R5 自己的 C-041。

本文只写运行与部署侧；业务规则以 [C-000](./C-000-公共开发约定.md) 为准，数据库见 [C-040](./C-040-数据库字典与升级运维说明.md)。

## 1. 先看结论

| 完成标准 | 做法 | 证据 |
|---|---|---|
| 配置示例无真实密钥 | `deploy/docker/.env.example` 中密钥项留空；证书与私钥只在本机生成，`certs/` 已加入 `.gitignore` | 见第 7 节 |
| R1/R4 可按说明启动 | 第 3 节三条命令 | 验证脚本从零起栈 |
| HTTPS 链路可验证 | Nginx 终止 TLS 并覆盖 `X-Forwarded-Proto`，后端用 Tomcat 可信代理识别安全请求 | `H01`～`H07` |
| 框架/代理不悄悄套用商品图上限 | Nginx `client_max_body_size 0`、Spring multipart `-1B`，应用层售后存储无大小/格式校验 | `U01`～`U06`（12 MiB、40 MiB 非图片文件） |
| 模拟器重启状态可追踪 | 状态全部在数据库，重启后按库内状态续跑；第 5 节给出查询 | `R03`～`R06` |
| 模拟与真实外部通道明确标识 | 配置项 `payment.provider=simulated`；不开发真实通道 | 第 5.4 节 |

## 2. 运行参数

| 环境变量（Compose） | 应用属性 | 默认 | 作用与注意 |
|---|---|---|---|
| `PAYMENT_PROVIDER` | `payment.provider` | `simulated` | 只有 `simulated` 开放“模拟支付结果”入口，其他值关闭；当前没有任何真实资金通道 |
| `PAYMENT_REQUIRE_HTTPS` | `payment.require-https` | `true` | 支付写入口拒绝明文 HTTP，提示“请通过HTTPS支付”。**验收必须为 true**；仅本机开发可改 false |
| `C_JOBS_DELAY_MS` | `shop.challenge-c.jobs.delay-ms` | 30000 | 支付事件重放与 24 小时到期补扫的周期（毫秒）。技术参数，不是产品时限 |
| `C_LOGISTICS_DELAY_MS` | `shop.challenge-c.logistics-simulator.delay-ms` | 30000 | 物流模拟每步推进的周期（毫秒） |
| `AFTER_SALE_ORPHAN_RETENTION` | `shop.after-sale.orphan-retention` | `PT24H` | 已上传但未绑定申请的附件保留时长，超时由清理任务删除 |
| `SERVER_TOMCAT_REMOTEIP_INTERNAL_PROXIES` | `server.tomcat.remoteip.internal-proxies` | Tomcat 默认内网段 | 可信代理地址的正则；默认仅 10/8、172.16/12、192.168/16、127/8、::1 等。一般不用改 |
| `APP_HTTPS_PORT` | — | 8443 | `compose.https.yml` 发布的 HTTPS 端口 |

另有首次延迟 `shop.challenge-c.jobs.initial-delay-ms`（默认 10000）和 `shop.challenge-c.logistics-simulator.initial-delay-ms`（默认 15000），未接入 Compose，测试用 `SHOP_CHALLENGE_C_*` 环境变量可覆盖。

**24 小时到期阈值写在代码里，不可配置。** 演示超时不要靠改它，见 [C-046](./C-046-测试环境与演示数据说明.md)。

## 3. 启动

在 `deploy/docker/` 目录（离线包同名目录）：

```powershell
./init-env.ps1
./init-tls.ps1
docker compose -f compose.yml -f compose.https.yml up --no-build --pull never --wait --wait-timeout 240
```

Linux 把前两行换成 `sh ./init-env.sh` 和 `sh ./init-tls.sh`。入口：买家/卖家 `https://127.0.0.1:8443/`（自签证书，浏览器需手动信任）。`http://127.0.0.1:8088/` 仍能打开页面，但支付会被拒绝。

只用 `compose.yml`（无叠加文件）时没有 HTTPS 入口，所有支付写入口都会返回“请通过HTTPS支付”；这是预期行为，不是故障。

## 4. HTTPS 链路

```
浏览器 ──HTTPS:8443──▶ Nginx(前端容器) ──HTTP(内网)──▶ 后端容器(无宿主机端口) ──▶ MySQL(无宿主机端口)
                      覆盖 X-Forwarded-Proto
```

后端支付写入口用 `request.isSecure()` 判断。TLS 在 Nginx 终止，后端看到的是明文，所以需要两层配合，缺一不可：

1. **Nginx 无条件覆盖** `X-Forwarded-Proto`（取实际入口协议 `$scheme`），不能透传客户端自带的值。否则明文请求带 `X-Forwarded-Proto: https` 就能绕过检查。`frontend/nginx.conf` 与 `deploy/docker/nginx.https.conf` 都已设置，两个文件的 `location /api/` 要同步修改。
2. **后端只信任可信代理**：`server.forward-headers-strategy=native`（Tomcat RemoteIpValve）。只有直连对端地址命中 `internal-proxies`（默认仅内网段）时才采信该请求头，其他来源的同名请求头被忽略。因此后端容器**不得发布宿主机端口**，否则公网来源若恰好落在内网段会被误信。

更换反向代理（例如换成云负载均衡）时必须保持两条：代理覆盖而非透传该请求头；后端只对代理可达。

故障现象与原因：

| 现象 | 原因 |
|---|---|
| 通过 HTTPS 入口支付仍提示“请通过HTTPS支付” | 代理没有设置 `X-Forwarded-Proto`，或后端看到的代理地址不在 `internal-proxies` 内（例如自定义了网段） |
| HTTP 入口支付提示“请通过HTTPS支付” | 预期行为，改用 8443 入口 |
| `nginx` 容器起不来，日志提示找不到证书 | 没有运行 `init-tls`，`certs/` 为空 |

## 5. 售后附件、卷与模拟器

### 5.1 上传不套用商品图上限

| 层 | 配置 | 说明 |
|---|---|---|
| Nginx | `client_max_body_size 0` | 不限请求体 |
| Spring multipart | `max-file-size: -1B`、`max-request-size: -1B` | 不限 |
| 应用 | `AfterSaleAttachmentStorage` | 只拒绝空文件；无大小、格式、张数校验；文件名由服务端生成，不执行脚本内容 |
| 商品图片 | `ImageStorageService` | 5 MiB、JPG/PNG 的原规则不变，本任务未改动 |

### 5.2 持久化

售后附件保存在 `/app/uploads/after-sale/`，与商品图片共用 Compose 命名卷 `uploads`。`docker compose down` 不删卷；**不要对真实实例使用 `down -v`**。已验证后端重启和容器重建（卷保留）后文件逐字节一致。未绑定申请的附件在 `AFTER_SALE_ORPHAN_RETENTION`（默认 24 小时）后由清理任务删除，这是上传暂存，不是售后草稿。

### 5.3 重启后状态如何追踪

模拟器没有内存状态，全部在数据库：

| 模拟器 | 状态位置 | 重启后的行为 |
|---|---|---|
| 支付结果 | `payment_provider_event`（`processed_at` 为空表示未落账） | 周期任务重放未处理事件，同一事件只生效一次 |
| 24 小时到期 | `shop_order.created_at` + 24 小时 | 启动后首轮扫描补取消；支付、确认等写命令内也会兜底判断，不依赖扫描间隔 |
| 物流 | `order_logistics.status`、`status_time` | 从库内状态继续，只前进不回退；`status` 为空 = “暂无物流跟踪信息” |

排查用只读 SQL：

```sql
-- 支付事件收件箱
SELECT e.id, o.order_no, e.outcome, e.occurred_at, e.processed_at, e.process_result, e.ignore_reason
FROM payment_provider_event e JOIN shop_order o ON o.id = e.order_id ORDER BY e.id;

-- 物流模拟进度
SELECT o.order_no, l.status, l.status_time, l.updated_at
FROM order_logistics l JOIN shop_order o ON o.id = l.order_id ORDER BY l.id;

-- 系统到期取消（cancelled_at 必须不早于 created_at + 24 小时，数据库约束保证）
SELECT order_no, status, created_at, created_at + INTERVAL 24 HOUR AS due_at, cancelled_at
FROM shop_order WHERE cancelled_by = 'SYSTEM' ORDER BY id;
```

扫描任务只在单个订单处理失败时写 WARN 日志（`C payment replay`、`C expiry`、`C logistics progression failed`），正常推进没有日志，状态以数据库为准。

### 5.4 模拟与真实的边界

- 支付：只有“课程模拟”通道，由 `payment.provider=simulated` 开放结果入口，页面展示“模拟支付”；不收集卡号等信息，不连接真实资金。未来真实回调不应接受客户 JWT 充当提供方认证（见 C-000 5.3）。
- 物流：由内部 `LogisticsSimulator` 周期推进；没有商家手改轨迹的接口。
- 以上都不是真实外部资金或物流，对外材料不要写成已接入真实通道。

## 6. 验证方法

```powershell
$env:OXSTORE_VERSION = 'c039-dev'   # 本地用其他标签构建时才需要；C 候选包的默认标签是 0.1.0-iteration4-challenge-c.1
python scripts/verify_challenge_c_deploy.py --output docs/test/evidence/r5-challenge-c-deploy
```

需要 Python 3.10+（运行时部分需要 `bcrypt` 包）、Docker 和已构建的 `oxstore/backend`、`oxstore/frontend` 镜像。脚本只启动并清理自己新建的随机项目（随机端口、新卷、每次运行的随机密钥和证书），只通过公开端口访问。后端另有测试 `TrustedProxyHttpsIntegrationTest`，在真实嵌入式 Tomcat 上验证可信代理逻辑。

## 7. 本次验证结果与证据

见 `docs/test/evidence/r5-challenge-c-deploy/`：`c039-deploy-results.json`（逐项结果，不含任何密钥）、`compose-operations.log`、`c046-dataset-manifest.json`。

**真实容器验证：33 项全部 PASS**（`c039-deploy-results.json`，运行时间 2026-12-07T23:14:14）。

| 组 | 项数 | 内容 |
|---|---|---|
| H 链路 | 12 | 只有前端发布 80/443；明文 HTTP 的发起支付、模拟结果都被拒绝；伪造 `X-Forwarded-Proto: https` 仍被拒绝；HTTPS 入口（按生成的证书校验，SAN 含 127.0.0.1）能走到业务层（订单不存在 404/40405）；HTTPS 下客户端自带 `X-Forwarded-Proto: http` 不会造成降级 |
| U 上传与卷 | 10 | 12 MiB、40 MiB 非图片文件经 HTTP 与 HTTPS 上传成功并逐字节读回；他人不能读取；文件在 `/app/uploads/after-sale`、命名卷存在；后端重启、容器全部移除重建（卷保留）后文件一致 |
| R 运行时 | 11 | 见下；含数据集 C046-v1（C-046）装载、系统到期取消、边界订单、支付事件重放、物流模拟器重启续跑、库存回补、对照订单不受影响 |

物流模拟器重启前后的状态轨迹（相对脚本开始时间；第一条状态出现后立即重启后端，重启后继续推进，没有回到空，也没有回退）：

| 时间 | 状态 | status_time |
|---|---|---|
| 9.9s | （空） | — |
| 13.4s | COLLECTED | 2026-12-07 23:15:54.869860 |
| 34.7s | IN_TRANSIT | 2026-12-07 23:16:15.747761 |
| 38.9s | OUT_FOR_DELIVERY | 2026-12-07 23:16:19.789151 |
| 43.1s | DELIVERED | 2026-12-07 23:16:23.819730 |

后端另有 `TrustedProxyHttpsIntegrationTest`（4 项，真实嵌入式 Tomcat）：默认配置下可信代理的 HTTPS 头被采信、`http` 或无头不安全、不可信来源伪造的头被忽略；反向检验（关闭 native 策略）时“采信”那一项按预期失败。

验证环境：Windows Docker Desktop（Docker 29.8.2），MySQL 8.0.46（`mysql:8.0.46`），后端和前端镜像为本机用 `docker build` 从本 PR 工作树构建的 `c039-dev`（基线 develop `18dfe1c`，后端构建过程已在容器内执行 `mvn verify`），镜像 ID 记录在结果文件中。

## 8. 交接与限制

- **给 R2（C-037）**：HTTPS 证据请按第 3 节用 8443 入口复核；上传与持久化请用真实浏览器和业务流程再验一遍。本文的脚本是 R5 部署验证，不是独立验收。
- **给 C-041（R5）**：打包脚本 `scripts/package_docker_release.py` 仍是 B 期版本号和文件清单，需要在 C-038 集成候选确定后纳入 `compose.https.yml`、`nginx.https.conf`、`init-tls.*`、V9 迁移工具与本文。
- **未覆盖**：自签证书在真实浏览器里的表现未测；没有 HSTS，也没有正式证书；只验证了单个 Nginx 终止 TLS 的拓扑；商品图片 5 MiB 规则本任务未复测；本机为 Docker Desktop 的单机环境，未在 Linux 主机上跑。
- **镜像标签**：验证用的是本地构建的 `c039-dev`，不是正式候选版本号。
