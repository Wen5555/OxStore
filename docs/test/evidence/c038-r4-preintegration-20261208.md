# C-038 R4 预集成候选验证记录

- 日期：2026-12-08（Asia/Shanghai）
- 分支：`topic/r4-challenge-c`
- 被验证提交：`bbd018588db7322ad1217c4d17174082398af8bf`
- 结论：R4 本地构建与适用自动化测试通过；此记录不是 C-038 最终集成/验收通过证明。

## 构建和自动化结果

| 阶段 | 命令/环境 | 实际结果 | 分类与限制 |
| --- | --- | --- | --- |
| 后端 | Temurin Java 17.0.20.1、Maven 3.9.16；`mvn -B -ntp -f backend/pom.xml clean verify` | 23 个测试类、151 项通过，0 失败、0 错误、0 跳过；`BUILD SUCCESS`。`ChallengeCR4IntegrationTest` 6/6 | JUnit/H2 与 HTTP 集成；不等同于 MySQL 验收 |
| 前端生产构建 | Node.js 24.16.0、npm 11.13.0；`npm.cmd --prefix frontend run build` | TypeScript 检查通过；Vite 构建成功，3127 modules | 有 chunk 大于 500 kB 的警告，构建退出成功 |
| 前端 Playwright | `npm.cmd --prefix frontend test -- --workers=4` | 39/39 通过 | 模拟 API；不等同于 C-045 无 mock 联调 |
| 容器/数据库候选 | Docker Desktop 4.93.0 / Engine 29.8.1，linux/amd64 | 镜像基础层从可访问的 `mirror.gcr.io` 拉取；Compose schema 已补齐 | 独立 Compose 项目中 MySQL、后端、前端均健康；前端 HTTP 200；新库 30 张表（含 2 张售后相关表）；重启后端后仍健康。镜像运行层已验证，但原始多阶段 Dockerfile 的依赖联网构建仍受限，详见下文 |

Maven 测试汇总从本次 `backend/target/surefire-reports/TEST-*.xml` 逐份累计；此目录由构建生成且在 `.gitignore` 中，不作为版本控制文件提交。Playwright 总数来自本次运行输出 `39 passed`。本次没有用先前分支或其它提交的测试结果替代当前提交验证。

## 候选输入及配置指纹

构建/测试运行时源码版本为 `0.1.0`。以下 SHA-256 是该次验证前输入指纹，不能代替镜像或部署产物校验：

| 文件 | SHA-256 | 用途 |
| --- | --- | --- |
| `backend/src/main/resources/db/schema.sql` | `e77ba5f3ac50dd33bbc7d2e0e7b77415d5781477caafd1c75edef49198625167` | 新库完整 schema |
| `deploy/docker/database/schema.sql` | `e77ba5f3ac50dd33bbc7d2e0e7b77415d5781477caafd1c75edef49198625167` | Compose 初始化 schema，与后端权威 schema 字节一致 |
| `backend/src/main/resources/db/migrations/V9__challenge_c_order_payment_address_aftersale.sql` | `30e6c734b9d950d3215dbba62711dcbff0b6b6a289b90c7c8a3d9b9ed9621100` | Challenge C 增量迁移 |
| `backend/src/main/resources/application.yml` | `9996d64eae1014004f40de2c37bcd317ab1801f928a41ae0d1e30a691a6e992e` | Spring 运行配置 |
| `deploy/docker/compose.yml` | `a34625ed38601e7a31de35b623f69a09b0b22f0f109ce0f39183b01892e94061` | 当前 compose 输入；默认镜像 tag 为 `c039-dev` |
| `backend/pom.xml` | `324c56180d835c80ecdb11eb69a9d102e778a3fbe756d6ce1b8175e0bfb982ca` | 后端版本 `0.1.0`、Java 17 配置 |
| `frontend/package.json` | `599a77de024ede24d54583ae0eb907192e72737efaa0a9ebf441eb2b01f8e43b` | 前端版本 `0.1.0` |

仓库源码包含 schema 和 V2～V9 迁移文件。本次已构建并运行本地 `c039-dev` 开发验证镜像，但**未生成可分发的正式 C 候选镜像/离线包**。本地 Compose、`.env.example` 和初始化脚本默认 tag 为 R5 C-039 验证使用的 `c039-dev`；该 tag 不是正式 C 候选版本。Docker 打包脚本仍为 B 期清单，C 候选的完整配置/打包由 R5 后续交付。

## 后续配置修正

- 经用户确认，本地 R4 工作区的 Compose、`.env.example` 与两个初始化脚本默认值已改为 `c039-dev`；README 说明该 tag 是 C-039 开发验证用，不是正式发布版本。
- `docker compose --env-file deploy/docker/.env.example -f deploy/docker/compose.yml config -q` 通过；渲染结果确认前后端镜像均为 `c039-dev`。此检查不需要 Docker Engine，不证明镜像已构建或容器可运行。
- 修正后的 `deploy/docker/compose.yml` SHA-256：`a34625ed38601e7a31de35b623f69a09b0b22f0f109ce0f39183b01892e94061`。

## Docker Engine 恢复后的验证

- 2026-12-08 15:41：`docker version` 成功连接 Docker Desktop 4.93.0，Linux Engine 29.8.1（linux/amd64）。
- Docker Hub 认证端点 `auth.docker.io:443` 不可达；通过 `mirror.gcr.io` 拉取并本地标记了所需 Maven、Temurin、Node、Nginx、MySQL 基础镜像，没有修改 Docker Desktop daemon 配置。
- 原始后端多阶段 `docker build` 的 Maven 下载在容器内遇到 TLS handshake 失败。改用容器内 Maven 3.9 / Java 17，挂载本机已有 Maven 依赖缓存并按其 `aliyun-public` repository id 离线执行 `mvn clean verify`：151 项通过、0 失败/错误/跳过。随后用该 JAR 和同版 JRE 组装后端运行镜像。前端在主机 Node.js 24 上 `npm run build` 成功（3127 modules），再用该构建产物组装 Nginx 运行镜像；容器内 `npm ci --offline` 因缺少 `yallist` tarball 缓存而未通过。因此运行镜像和应用已验证，但原始 Dockerfile 的完整联网构建链仍未验证。
- Compose 所需 `deploy/docker/database/schema.sql` 已从权威文件 `backend/src/main/resources/db/schema.sql` 补齐，SHA-256 均为 `e77ba5f3ac50dd33bbc7d2e0e7b77415d5781477caafd1c75edef49198625167`。
- 使用隔离项目 `oxstore-c039-r4check-20261208` 和随机临时凭据启动 Compose：MySQL 8.0.46 初始化成功，数据库有 30 张表、其中 2 张售后相关表；MySQL、后端、前端 healthcheck 均通过，`http://127.0.0.1:18088/` 返回 HTTP 200。重启后端容器后健康检查仍通过，数据库表仍可读。
- 这些是本地预集成运行验证，不覆盖旧数据卷 V9 升级演练、C-045 无 mock 主链路、正式离线包构建或 R2 独立验收。

## 未满足的 C-038 关闭条件

1. R5 的部署产物、正式 C 候选打包和同一最终候选提交上的部署验证仍待按分工完成；本次使用的是本地 `c039-dev` 开发验证镜像。
2. C-045 的无 mock 主链路和 R2 独立验收没有由上述 Playwright Mock suite 覆盖。
3. R2 最终复验和签署尚需按课程分工完成。
4. 按用户要求，本地候选分支保持在 `bbd0185`，未整合之后的 R3/R5 提交或修改其分支/文件。

因此，这份证据可用于 R4 预集成和交接，但不能把 Sprint Backlog 中的 C-038 标成整体完成。
