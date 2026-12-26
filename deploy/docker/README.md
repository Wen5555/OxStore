# OxStore Docker 交付版 0.1.0-iteration5-agent.1

本包用于软件工程实践课程的容器交付和本机演示，包含 Linux/amd64 的前端、后端和 MySQL 镜像。Windows 使用 Docker Desktop 的 Linux 容器模式；Linux 使用 Docker Engine。ARM 主机、正式公网部署及长期运行未在本轮验收。

本包是 Agent+（智能体架构升级）的部署版本（镜像标签 `0.1.0-iteration5-agent.1`），数据库结构为 V15、39 张表。包内仍带 B、C 期升级工具：更早版本的数据库要先用它们升到挑战 C，再用 `scripts/migrate_agent.py` 升到 Agent+。用本地构建的其他标签验证时，在 `.env` 中显式设置 `OXSTORE_VERSION`。

## 1. 文件

- `images.tar.gz`：三服务完整镜像，离线导入后无需 Maven、Node.js 或联网拉取镜像。
- `compose.yml`、`.env.example`、`init-env.ps1`、`init-env.sh`：启动配置与本地初始化。
- `compose.https.yml`、`nginx.https.conf`、`init-tls.ps1`、`init-tls.sh`：挑战 C 的 HTTPS 入口（第 6 节）；支付写入口只接受 HTTPS，验收必须使用。
- `database/`：新库 schema（Agent+ 结构，39 张表）、`migrations/`（V2～V15）与随包文档（含 `agent-runbook.md`、`agent-migrations.md`、`agent-demo-data.md`）。首次启动只对空数据卷建表。
- `scripts/`：升级工具 `migrate_agent.py`（C → Agent+）与 `migrate_challenge_c.py`（B/更早版本 → C）、容器验证脚本、公网只读探测 `check_agent_public.py`、演示数据 `seed_agent_demo.py`。
- `build/`：本次镜像中实际运行的后端 JAR、前端静态文件压缩包。
- `build-guide.md`：后续打包版本附带的完整构建手册，含工具安装、构建命令、产物与重新打包步骤。
- `evidence/`：本次构建与容器验证结果。范围以验证报告为准。
- `manifest.json`、`SHA256SUMS`：版本、镜像身份和文件校验值。

## 2. 安装与启动

本轮实测 Docker Engine 29.8.2 / Compose 5.5.1；兼容版本需支持 `docker compose up --wait`。Windows 初始化脚本要求 PowerShell 7；Linux 初始化脚本要求 sh 和 openssl。

先下载完整 ZIP 并解压到本地目录，再从该目录执行。Windows：

```powershell
./init-env.ps1
docker load -i images.tar.gz
docker compose config -q
docker compose up --no-build --pull never --wait --wait-timeout 240
docker compose ps
```

Linux 将首行替换为 `sh ./init-env.sh`，其余 Docker 命令相同。初始化脚本仅在 `.env` 不存在时生成独立随机配置，不重置已有配置。首次管理员密码在本地 `.env` 的 `ADMIN_INITIAL_PASSWORD` 查看，用户名为 `admin`。

买家：<http://127.0.0.1:8088/>；卖家：<http://127.0.0.1:8088/admin/login>。端口冲突时修改 `.env` 中 `APP_PORT`。默认仅本机可访问，数据库和后端没有宿主机端口。

## 3. 停止、日志与数据

```powershell
docker compose logs --tail 100 backend
docker compose down
docker compose up --no-build --pull never --wait --wait-timeout 240
```

`down` 保留数据库和上传图片的数据卷；不要使用 `down -v` 删除真实业务数据。重建容器时保留相同 `COMPOSE_PROJECT_NAME`、数据卷和 `.env`；随意改变项目名称会连接到另一组新数据卷。

后端使用非 root 用户运行。前端待后端健康后启动；后端健康检查会查询数据库。Nginx 请求上限为 46 MiB，以容纳最多 9 张、单张不超过 5 MiB 的商品图片及 multipart 开销（挑战 C 起 Nginx 与后端 multipart 均不再设上限，售后附件不套用此规则，见第 6 节；商品图片的 5 MiB/格式规则仍由后端校验）。

## 4. 备份、升级与恢复

已有数据库不能直接用新库 schema 覆盖。**从挑战 C 升级到本版（Agent+）**：停写后执行 `python scripts/migrate_agent.py --container <MySQL 容器名> --database shop`，它先识别结构、备份并证明备份可恢复，再执行 V10～V15，最后核对旧数据逐行未变、结构与新建库一致；步骤与回退见 `database/agent-runbook.md`。升级前停止业务写入，备份数据库、图片和 `.env`，并在副本验证恢复。`TOKEN_LOOKUP_KEY` 随有效买家口令保持稳定。**旧版数据库升级到本版（挑战需求 C）请使用随包 `scripts/migrate_challenge_c.py`**（需要 Python 3 和 Docker；容器内须有 `MYSQL_ROOT_PASSWORD`）：它先识别库的当前版本（挑战 B 及更早都可以）、停写检查、备份并证明备份可恢复，再执行 V9（更早的版本先执行各自的 B 期迁移），最后核对历史数据逐行未变；历史订单保持合同版本 B，不受 24 小时未付自动取消影响。步骤、异常与恢复见 `database/C-040-数据库字典与升级运维说明.md`。下面一段是更早的 B 期升级说明，仍然适用于它所述的 V4～V8 部分：旧版数据库升级到挑战需求 B 请使用随包 `scripts/migrate_challenge_b.py`（需要 Python 3 和 Docker；容器内须有 `MYSQL_ROOT_PASSWORD`，如官方 mysql 镜像）：它先识别库的当前版本、备份，再按需执行 V4～V8，部分结构会被拒绝。V6 将既有商品设为一口价并新增拍卖表；V7 新增订单、收藏、购物车等表并把库存改为文本；V8 关闭一口价旧意向。**已有数据卷不会因为换镜像或重启而升级表**：必须先停写、运行该工具，再用新镜像启动。步骤、异常处理与恢复见 `database/B-042-数据库字典与升级运维说明.md`。V2/V3 的适用条件及迁移与回退边界参见随包 `database/database-guide.md` 与 `database/runbook.md`。

更新程序镜像不自动执行数据库迁移。应用镜像回退和数据库恢复分别处理；DDL 隐式提交，不能假定换回旧镜像即可回退数据。

## 5. 构建复现与课程成果

完整构建手册位于源码 `docs/build.md`；2026-10-18 起使用更新后打包脚本制作的离线包同时提供 `build-guide.md`。已发布的旧包保留原文件，使用本节简要步骤。

从 GitHub Release 下载同版本源码 ZIP，安装 Docker 后，在源码根目录执行：

```powershell
docker build --platform linux/amd64 -t oxstore/backend:0.1.0-iteration5-agent.1 backend
docker build --platform linux/amd64 -t oxstore/frontend:0.1.0-iteration5-agent.1 frontend
```

后端构建镜像使用 Maven 3.9 / Java 17 并执行全部 JUnit 测试；前端使用 Node.js 20 和锁文件安装并执行 TypeScript/Vite 构建。上游基础标签可能更新，本次实际构建 digest 和运行镜像 ID 留在构建日志及 manifest；下载包包含本次确定镜像。

前端默认沿用锁文件和本机已验证的 `https://registry.npmmirror.com` 下载源；可用 `--build-arg NPM_REGISTRY=https://registry.npmjs.org` 显式覆盖。容器实测中官方 npm 源连接被重置，镜像源安装成功，没有关闭 TLS 校验。

可复现的容器验收脚本在 `scripts/verify_docker_release.py`，仅访问脚本新建的独立项目和数据卷，不连接已有实例。运行需要 Python 3.10+ 标准库和 Docker：

```powershell
python scripts/verify_docker_release.py --bundle . --output evidence/retest
```

真实页面录屏可通过 `scripts/verify_docker_ui.ps1` 和同目录模板复现；需 PowerShell 7、Node.js/npx、Google Chrome及可下载的 Playwright CLI 0.1.22。该脚本会发布测试商品并完成交易，仅用于无活跃商品的独立测试实例：

```powershell
./scripts/verify_docker_ui.ps1 -BaseUrl http://127.0.0.1:8088 -OutputDirectory evidence/ui-retest
```

运行时在掩码提示中输入该测试实例当前管理员密码。程序不使用模拟 API，视频与截图保存至指定输出目录。

实际执行结果、录屏和限制见 `evidence/verification.md`。本包证明该版本已验证的容器场景，不代表所有课程功能、正式服务器或全部性能指标均已验收。

## 6. 挑战 C：HTTPS 入口、运行参数与模拟器（C-039）

挑战 C 的支付写入口（发起支付、模拟支付结果）默认只接受 HTTPS，明文 HTTP 会得到“请通过HTTPS支付”。因此挑战 C 验收必须通过 HTTPS 入口访问，使用叠加文件 `compose.https.yml`：

```powershell
./init-tls.ps1
docker compose -f compose.yml -f compose.https.yml up --no-build --pull never --wait --wait-timeout 240
```

Linux 将第一行换为 `sh ./init-tls.sh`。证书是自签的（CN=localhost，SAN 含 127.0.0.1，365 天），只用于课程演示与验收，浏览器需手动信任；私钥生成在 `certs/`，不入库、不打包。入口：`https://127.0.0.1:8443/`（`.env` 中 `APP_HTTPS_PORT` 可改）；`http://127.0.0.1:8088/` 仍可访问页面，但支付会被拒绝。

要点：

- TLS 在前端容器的 Nginx 终止，Nginx 对 `X-Forwarded-Proto` 按实际入口协议无条件覆盖；后端仅信任来自内网段的该请求头（Tomcat `internal-proxies`），其他来源的同名请求头被忽略。**后端和数据库容器不得发布宿主机端口**，更换反向代理时必须保持“覆盖而非透传该请求头”。
- 运行参数（均在 `compose.yml` 的 backend 环境变量中，`.env` 可覆盖）：`PAYMENT_PROVIDER`（当前只有 `simulated`，不连接任何真实资金或物流通道）、`PAYMENT_REQUIRE_HTTPS`（验收必须为 `true`）、`C_JOBS_DELAY_MS` / `C_LOGISTICS_DELAY_MS`（扫描周期，毫秒，不是产品时限）、`AFTER_SALE_ORPHAN_RETENTION`（未绑定附件保留时长）。24 小时到期阈值写在代码里，不可配置。
- 售后附件与商品图片共用 `uploads` 数据卷（附件在 `/app/uploads/after-sale/`），`down` 不会删除；Nginx 与后端对售后附件不设大小上限。
- 完整说明、故障现象与排查、证据位置见源码 `docs/iterationC/C-039-配置HTTPS图片卷与模拟器运行交接.md`。


## 7. Agent+ 公网入口、密钥与探测（AG-020）

Agent+ 的对外协议入口都在同一个公网 HTTPS 域名下，由前端容器的 Nginx 分流：

| 路径 | 去向 | 说明 |
| --- | --- | --- |
| `= /.well-known/acp.json` | 后端 | 发现文档，阶段 1 |
| `/api/agent/…` | 后端 | Feed、Chat（被既有 `/api/` 规则覆盖） |
| `/carts…`、`/checkout_sessions…` | 后端 | 阶段 2、3；未发布时无密钥得 401，**不会**落到前端页面 |
| `/api/…` | 后端 | 既有 Web API |
| 其余 | 静态前端（SPA 回退） | 最后匹配 |

改 location 时必须同步三处：`frontend/nginx.conf`、`nginx.https.conf` 的两个 server；上线前跑下面的探测确认没有被 SPA 吞掉。

**环境变量**（只放 `.env`，已被 `.gitignore` 忽略；不要写进代码、日志、截图、PR）：

| 变量 | 含义 |
| --- | --- |
| `PLATFORM_BASE_URL` | 本商城自己的公网 HTTPS 入口，无结尾斜杠，如 `https://shop.example.com`。发现文档和商品图片地址由它生成；留空时发现文档只有相对路径，平台无法使用 |
| `AGENT_MERCHANT_API_KEY` | 商户密钥，在课程平台 `merchant.html` 登记同一个值。**留空 = 所有 Agent 接口一律 401**。`init-env` 会随机生成 |
| `AGENT_MERCHANT_ID` | 公开的商户标识（默认 `acp-platform`），幂等回执存的是它而不是密钥；不得等于密钥 |
| `AGENT_RELEASE_STAGE` | 已开放到第几阶段（1～4）。未通过门禁的阶段，发现文档里对应地址留空 |
| `DEEPSEEK_BASE_URL` / `DEEPSEEK_API_KEY` / `DEEPSEEK_MODEL` | 阶段 4 商家智能体真实模型调用；密钥只放 `.env`/部署环境，不入库、不打印；`base URL` 留空时使用 `https://api.deepseek.com` |
| `DEEPSEEK_TIMEOUT_MS` | 模型调用硬超时，默认 `7000`；客户端会把大于 `7000` 的值截断到 7000 ms |
| `AGENT_SANDBOX_FAULT_INJECTION` | 沙箱故障注入开关，默认 `false`；仅测试/演练环境设为 `true`，生产保持 `false`。Compose 已透传该变量，设置后需重启后端容器 |

后端启动时会在日志里写一行 Agent 配置摘要：是否配置了密钥（不打印密钥）、阶段、`PLATFORM_BASE_URL`，若地址为空、不是 https 或带结尾斜杠会给出 WARN。

**可信 CA 证书**：`init-tls` 生成的是自签证书，只用于本机演示。线上用可信 CA（如 Let’s Encrypt）时，把完整证书链和私钥分别放成 `deploy/docker/certs/server.crt`、`server.key`（`nginx.https.conf` 读取这两个文件名），用 `compose.https.yml` 启动；平台要求公网可达，宿主机防火墙/安全组需放行 443。证书与私钥不入库。

**探测**（只读，不创建订单、不扣库存）：

```powershell
$env:AGENT_MERCHANT_API_KEY = '<从 .env 读取，不要贴到聊天或日志>'
python scripts/check_agent_public.py --base-url https://shop.example.com
```

它检查：入口为 https；`/.well-known/acp.json`、`/carts`、`/checkout_sessions` 确实到了后端而不是前端页面；缺密钥/错密钥得 401，缺 `API-Version` 得 400；发现文档里的地址都在 `PLATFORM_BASE_URL` 之下；Feed 字段齐全；第一张商品图片无需登录即可读取。全部通过退出码为 0。自签证书的内部演示可加 `--insecure`，**验收不得使用**。

**日志脱敏**：后端不记录 `Authorization` 与请求体；`AgentLogRedactionTest` 在最详细日志级别下验证真实密钥和被猜测的错误密钥都不会进入日志。Nginx 保持默认访问日志格式（不含请求头），不要为 Agent 路径自定义去记录 `Authorization`。
