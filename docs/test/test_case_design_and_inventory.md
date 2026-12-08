# OxStore 测试用例设计及清单

更新日期：2026-12-08。本文档以当前接口、测试源码和自动化测试资产为依据，按需求和验证入口说明覆盖范围。测试条数不等同于需求覆盖率；执行结果以对应的测试报告和退出码为准。命令与环境准备见[自动化测试执行手册](automation_runbook.md)。

## 1. 范围与判定

测试资产分为后端 JUnit、真实容器/API 验证、数据库专项验证、前端模拟 API 交互、真实浏览器 Selenium 冒烟及 JMeter 性能/并发验证。

- 后端当前有 23 个测试类、151 个 JUnit 测试方法；执行结果须以本次 Surefire XML 和 Maven 退出码为准。
- `scripts/verify_docker_release.py` 通过 Nginx 调用真实 Java/MySQL 服务，执行容器和 API 场景；覆盖计数以该次运行输出为准。
- `scripts/verify_database.py` 使用隔离数据库验证表结构、约束、迁移、交易记录和持久化。
- `frontend/e2e/buyer-seller-flows.spec.ts` 使用模拟 API 验证前端交互，不等同于真实服务端到端验证。
- Selenium 用例 UI-001 使用真实 Chrome 和运行中的前后端，已完成并通过一条业务闭环；完整 UI 失败路径与页面覆盖仍待补。
- 性能及并发测试使用 JMeter；测试结果和具体负载条件见项目 `outputs/` 下相应报告。写入型场景只能在隔离测试库运行。
- 人工录屏不由自动化测试代替；是否完成以实际交付的视频证据为准。

## 2. 功能与自动化对应

需求编号使用 Wiki《需求规格说明书V1》的 B/S 用例编号。

| 用例 | 功能与预期 | 自动化入口与检查点 |
| --- | --- | --- |
| B-001～B-003 | 展示在售/冻结商品；无商品时返回空数据并提示 | 容器 D04、D08、D10、D18；前端页面显示另行核对 |
| B-004 | 姓名/电话有效且商品可售时成功排队，返回个人口令与位次 | 容器 D12、D13、D26；冻结期间拒绝新增 |
| B-005 | 原码查询本人状态、重排后仍可查询；终态与无效码拒绝 | 容器 D13、D14、D16、D18、D24、D25 |
| B-006 | 排队中修改姓名和电话，位次不变；交易中拒绝修改 | 容器 D14、D15 |
| B-007 | 排队中撤销后退出，原码失效；交易中拒绝撤销 | 容器 D14、D15 |
| S-001 | 登录成功取得 JWT；错误密码和未登录访问拒绝 | 容器 D05、D06、D20；Selenium UI-001 检查错误密码与成功登录 |
| S-002 | 修改密码后旧密码失效，新密码与重启后记录保留 | 容器 D20、D21 |
| S-003 | 发布商品及主图；拒绝第二件活跃商品和超限图片 | 容器 D07～D09；图片类型/多文件另由 JUnit 验证；Selenium UI-001 发布测试商品 |
| S-004 | 后台查看当前商品，内容与发布结果一致 | 容器 D22 |
| S-005、S-006 | 手动冻结/解冻；交易冻结不能手动解冻 | 容器 D10、D11、D15 |
| S-007、S-008 | 展示排队及交易中意向，仅队首开始交易 | 容器 D13、D15、D24；Selenium UI-001 处理队首 |
| S-009 | 成交下架，相关口令失效，完整记录保留 | 容器 D18～D21；Selenium UI-001 确认成交并验证商品下架 |
| S-010 | REQUEUE 保留原码并移到队尾；DISCARD 使码失效；自动递补或恢复在售 | 容器 D16、D24～D26；数据库 DB-10～DB-16 |
| S-011 | 历史列表按 1 起始分页，展示已售商品 | 容器 D19、D23 |
| S-012 | 历史详情与完整记录一致，保留全部意向/尝试/状态事件 | 容器 D18、D19、D21、D23、D25 |

### 2.1 Selenium UI 冒烟用例

| 用例 | 覆盖流程 | 数据影响 | 状态 |
| --- | --- | --- | --- |
| UI-001：卖家发布、买家排队并完成交易 | 错误密码不能登录；卖家成功登录；发布唯一命名商品；买家提交意向并取得查询口令；凭口令查看排队状态；卖家处理队首并成交；验证队列清空且商品不再显示 | 创建商品、意向及交易记录；不会自动清理 | 已自动化并通过：1 个测试，0 失败、0 错误，Maven `BUILD SUCCESS` |

UI-001 运行真实 Chrome 和真实前后端，不模拟 API。每次运行必须使用一次性隔离测试数据库；不可连接生产库或日常开发库。UI-001 只在业务流程中验证了错误密码和成功登录，不代表其他页面、表单错误及未登录后台访问等失败路径均已覆盖。

## 3. 接口清单

以下为当前 19 个业务接口。表中“覆盖”指至少执行一项对应检查，不表示所有异常输入组合均已穷举。容器验证的脱敏路由、状态码与覆盖计数以对应结果 JSON 为准。

| 编号 | 方法 | 路径 | 核心检查 |
| --- | --- | --- | --- |
| API-01 | GET | `/api/products/current` | 空库、在售、冻结、恢复及售出后空数据 |
| API-02 | POST | `/api/admin/auth/login` | 正确/错误密码与改密后登录 |
| API-03 | PUT | `/api/admin/auth/password` | 修改密码并跨重启保留 |
| API-04 | GET | `/api/admin/products/current` | 后台当前商品 |
| API-05 | POST | `/api/admin/products` | 正常发布、超限主图、重复活跃商品 |
| API-06 | POST | `/api/admin/products/current/freeze` | 手动冻结 |
| API-07 | POST | `/api/admin/products/current/unfreeze` | 手动恢复与交易冻结拒绝 |
| API-08 | GET | `/api/admin/products/history` | 历史列表与分页 |
| API-09 | GET | `/api/admin/products/history/{id}` | 未售商品拒绝、售出后完整详情 |
| API-10 | GET | `/api/admin/products/{id}/records` | 任意状态商品的完整记录 |
| API-11 | POST | `/api/intents` | 合法提交、冻结拒绝、姓名/电话校验 |
| API-12 | GET | `/api/intents/{code}` | 有效码、重排码、无效码和终态码 |
| API-13 | PUT | `/api/intents/{code}` | 姓名/电话修改、位次保持、交易中拒绝 |
| API-14 | DELETE | `/api/intents/{code}` | 撤销与交易中拒绝 |
| API-15 | GET | `/api/admin/intents` | 队列与当前交易尝试 ID |
| API-16 | POST | `/api/admin/intents/{id}/start` | 队首开始交易 |
| API-17 | POST | `/api/admin/intents/{id}/success` | 成交、缺少尝试 ID 和旧尝试拒绝 |
| API-18 | POST | `/api/admin/intents/{id}/fail` | REQUEUE、DISCARD、单人重排与空队列 |
| API-19 | GET | `/api/images/{filename}` | 上传图片可取回，重建容器后内容一致 |

## 4. JUnit 清单

路径均位于 `backend/src/test/java/com/team/shop/`。

| 测试类 | 测试数 | 主要内容 |
| --- | ---: | --- |
| ChallengeBCheckoutIntegrationTest | 19 | 挑战 B 结账及 HTTP 集成 |
| ChallengeBCheckoutPublicApiConcurrencyTest | 2 | 公开结账 API 并发 |
| ChallengeBInventoryIntegrationTest | 4 | 挑战 B 库存集成 |
| ChallengeBMoveConcurrencyIntegrationTest | 20 | 库存移动并发 |
| ChallengeBR4CartFavoriteIntegrationTest | 10 | 购物车、收藏及 R4 回归 |
| ChallengeCR1IntegrationTest | 11 | 挑战 C R1 订单与支付集成 |
| ChallengeCR4IntegrationTest | 6 | R4 地址并发、订单查询、售后附件/结果、发货与物流及取消竞争集成 |
| controller/admin/AdminProductControllerTest | 4 | 多图数量与 multipart 契约 |
| domain/ProductStateMachineTest | 3 | 商品状态迁移、库存与交易约束 |
| domain/IntentStateMachineTest | 1 | 意向状态迁移约束 |
| dto/PhoneAndTradeRequestTest | 2 | 顾客注册字段、交易失败动作 |
| entity/AuctionSessionTest | 6 | 出价边界、领先者变化、结拍及提醒 |
| entity/ChallengeBInventoryTest | 5 | 挑战 B 库存规则 |
| entity/TradeHistoryTest | 3 | 重排保留凭证/首次时间、终态清空、结果不可覆盖 |
| Iteration2ApiIntegrationTest | 12 | H2 HTTP 流程、一口价回归、拍卖结拍及 SSE |
| repository/AuctionRepositoryTest | 5 | 拍卖/出价持久化、幂等与截止扫描 |
| repository/ChallengeBRepositoryTest | 10 | 挑战 B 数据访问 |
| repository/ChallengeCRepositoryTest | 16 | 挑战 C 数据访问 |
| security/ChallengeBSecurityIntegrationTest | 4 | 挑战 B 安全集成 |
| security/JwtUtilTest | 2 | 密钥约束与 JWT 验证 |
| service/ImageStorageServiceTest | 1 | 有效图片、伪造或类型不符拒绝 |
| service/TradeServiceImplTest | 4 | 交易库存递补、终态与拍卖失败分支 |
| exception/GlobalExceptionHandlerBugFixTest | 1 | 错误 HTTP 方法返回 405 |
| **合计** | **151** | JUnit 不等同于真实 MySQL、完整 UI 或全接口验收 |

测试数来自 2026-12-08 生成的 23 份 Surefire XML；`mvn -B -ntp -f backend/pom.xml clean verify` 在 Java 17 上为 151 项全通过。每次新增或删除测试，应同步本表并核对 Surefire XML 和 Maven 退出码。

## 5. 重点边界

- 商品图支持 JPG/PNG，业务上限 5 MiB；代理允许 multipart 开销。
- 联系电话为 11 位数字，姓名最多 20 字；提交意向只收姓名、电话。备注字段争议由缺陷库跟踪。
- 无当前商品：`GET /api/products/current` 返回 HTTP 200、`data=null`；不能把旧 404 记录当成现行预期。
- 交易确认必须携带队列返回的 `currentTradeAttemptId`，请求字段名为 `tradeAttemptId`；缺失返回 400，旧尝试返回 409。
- `submittedAt` 保留首次时间，重排使用独立 `queue_seq`；动态位次从 1 起，后台交易中意向显示 0。
- 重新排队原口令有效；作废、撤销、成交、未成交等终态使相应口令失效。
- Selenium UI-001 会创建并成交测试数据，不会自动清理；每轮运行前应新建隔离数据库。

## 6. 结果与待补

- 容器/API、数据库专项及 JUnit 结果以[验收核对报告](acceptance-2026-10-18.md)、[数据库验证报告](db-validation.md)及各自本次生成的报告为准。
- JUnit 当前源码清单为 151 个测试方法；实际通过与否必须以本次 Surefire XML 和退出码判定。
- Selenium UI-001 主流程已通过；全量页面真实浏览器覆盖、独立 UI 失败路径仍待补。
- JMeter 性能及并发测试报告保留在 `outputs/`，结果仅适用于报告记录的环境和负载，不构成生产容量保证。
- 本次人工录屏及教师意见由实际交付证据填写；不得以截图、JSON 或旧视频替代。
- BUG-002 等待需求确认事项按缺陷库状态跟踪。

> 19 个接口的基本场景覆盖不等于所有异常条件、页面路径或并发条件均已通过验收。

## 7. 拍卖与一口价回归（R4）

| Task | 场景与断言 | 自动化证据 |
| --- | --- | --- |
| P-A17 | 一口价商品不暴露拍卖快照/出价能力；买家仍可提交意向，卖家按原队列完成交易并生成 SUCCESS 历史 | `Iteration2ApiIntegrationTest.fixedPriceProductsKeepTheIntentFlowAndRejectAuctionOperations` |
| P-A18 | 普通商品列表/详情保持购买意向入口，不请求拍卖快照；购买历史继续按现有成功/失败终态展示 | Playwright `一口价商品仍走购买意向流程且不请求拍卖快照`、`买家购买历史按后端订单字段展示成功和失败终态` |
| P-A19 | 两个买家递增出价及竞价 SSE；结拍 SSE；获胜者提醒、卖家提醒、拍卖管理记录；使用既有中标意向履约并生成订单历史 | `Iteration2ApiIntegrationTest.auctionBidsSettleThroughExistingTradeAndPublishSseNotifications` |
| P-A19 | 浏览器根据出价/结拍事件更新领先状态、成交状态和提醒列表 | Playwright `拍卖 SSE 更新领先状态并在结拍后禁用出价`、`买家拍卖提醒页通过通知 SSE 显示结拍提醒` |

前端 Playwright 场景使用模拟 API；后端集成场景使用 H2 与真实 HTTP/SSE。二者不能替代隔离 MySQL 的 V6 迁移验证或 Docker 部署验收。当前 R4 运行结果和未完成环境项见[R4 验收报告](auction-r4-validation.md)。

## 8. 个性化拍卖 R2 验收（P-A12～P-A16）

需求依据：上游 Wiki「迭代2‐个性化需求·产品待办」PB-A01～PB-A04，以及仓内 [P-A00 拍卖增量契约](../auction/P-A00-拍卖增量契约.md)。执行入口：`python -X utf8 scripts/run_r2_personalized_verification.py`。机器结果索引：[evidence/r2-personalized/INDEX.json](evidence/r2-personalized/INDEX.json)。共享套件只计一次，按下表映射，不重复计通过。

| Task | 场景 | 自动化入口 | 证据分层 |
| --- | --- | --- | --- |
| P-A12 | 空库/旧库 V6、重复迁移、索引、金额 DECIMAL(10,2)、幂等、重启保留 | `scripts/verify_auction_database.py`（S/M/R/U/Q 组）；回归 `scripts/verify_iteration2_database.py` | 隔离 Docker MySQL，不可用 H2 代替 |
| P-A13 | 未登录/卖家自出价、金额精度与过低、截止拒单、并发开拍出价、一口价回归、发布字段互斥 | `Iteration2ApiIntegrationTest` 新增权限/并发/发布校验；既有 `fixedPriceProductsKeepTheIntentFlowAndRejectAuctionOperations`；实体层 `AuctionSessionTest` | H2 HTTP；金额列与唯一约束以 P-A12 MySQL 为准 |
| P-A14 | 中标→交易中→成功/失败、流拍提醒、重复扫描幂等 | 既有结拍成功/失败履约测试；新增 `expiredLiveAuctionRejectsBidAndDueScanSettlesUnsoldOnce`、`snapshotReportsOutbidAndSseReconnectReplaysSnapshot` 的重复结拍断言；MySQL U02/W03/W04 | H2 HTTP + 隔离 MySQL |
| P-A15 | 买家出价、OUTBID、SSE 更新/断流重连/快照、截止拒单 | 新增 Playwright `auction-r2-p-a15.spec.ts`（模拟 API）；既有 SSE/结拍禁用出价；JUnit 快照 OUTBID 与 SSE 重连；全栈 `auction-r2-fullstack.spec.ts` | 模拟 API ≠ 全链路 |
| P-A16 | 卖家模式发布、结果、提醒、履约入口、流拍展示 | 新增 Playwright `auction-r2-p-a16.spec.ts`（模拟 API）；全栈发布后的拍卖管理/履约 | 模拟 API ≠ 全链路 |
| 补测 | 真实全栈无人出价流拍（定时结拍、无中标意向、卖家流拍展示与提醒、重复扫描幂等） | `scripts/run_auction_fullstack_e2e.py --scenario unsold` + `frontend/e2e/auction-r2-fullstack-unsold.spec.ts` | 隔离 Docker MySQL + JAR + 无头浏览器；证据与教师报告在 `evidence/r2-personalized/fullstack-unsold/`，不与旧轮 131/129/2 混算。2026-11-10 实际执行：结拍/库表/卖家列表与提醒/幂等通过；公开详情流拍文案失败（OFFLINE 商品买家接口 404），未修业务 |

长报告不入库。Wiki 正文由本轮 artifact 提供，仓库只保留用例、脚本和本轮证据。

## 9. 挑战需求 C Sprint 4（R4 / C-038）

### 9.1 R4 自动化覆盖

| 需求 | 当前自动化证据 | 范围边界 |
| --- | --- | --- |
| C-013 地址及默认地址规则 | `addressDefaultsArePerCustomerAndForeignAddressesAreForbidden` 覆盖 CRUD/归属；`concurrentAddressCreationAndDefaultChangesKeepExactlyOneDefault` 覆盖并发首条地址及默认切换 | H2 HTTP 并发集成通过；未替代真实 MySQL 并发验收 |
| C-014 订单查询 DTO | `ChallengeCR4IntegrationTest.attachmentsAfterSaleIdempotencyQueriesAndResultAreConsistent`；校验订单售后标记、明细关联、支付事实 | R3/R1 的完整列表和历史页面流程仍须以最终端到端验收为准 |
| C-015、C-016 发货与物流 | `ChallengeCR4IntegrationTest.shippingTrackingCorrectionAndLogisticsSimulationUseOrderLifecycle`；校验发货、运单更正、模拟物流推进和买家越权拒绝 | H2 HTTP 集成；未验证真实部署定时运行 |
| C-017 售后附件 | `attachmentsAfterSaleIdempotencyQueriesAndResultAreConsistent` 覆盖大于 5 MiB 任意类型、绑定与越权；`attachmentFailureLeavesNoApplicationAndStoredFileSurvivesStorageRecreation` 覆盖失败不留空申请及新存储实例读取文件 | H2/本机文件系统通过；新实例读取不等同于进程重启后 MySQL 元数据与持久化卷验收 |
| C-018 申请与取消互斥 | `sellerCancellationAndAfterSaleSubmissionSerializeOnTheSameOrder` 并发提交售后和商家取消，断言恰有一项成功 | H2 竞争集成通过；真实 MySQL 锁行为仍需环境验收 |
| C-019 售后查询 | `attachmentsAfterSaleIdempotencyQueriesAndResultAreConsistent` 覆盖商家列表、买家越权、重复结果拒绝 | H2 HTTP 集成通过；买家本人详情等边界仍需完整验收 |
| C-021～C-026（R3 实现、R4 复核） | 既有 `buyer-seller-flows.spec.ts` 27/27 通过；后端 R4 集成测试覆盖部分地址/订单/物流/售后服务契约 | Playwright 使用模拟 API，未覆盖本轮买家页面的真实服务端流程；仍需按 R4 复核职责和 R2 场景验收 |
| C-027、C-028 商家订单履约及售后页面 | `admin-orders.spec.ts` 与 `admin-challenge-c-r4.spec.ts` 的浏览器交互测试共 3/3 通过；全套 Playwright 39/39 通过 | 页面测试使用模拟 API；真实 API 联调仍未执行 |
| C-045（R3 实现、R4 复核） | 买家流程 Playwright 27/27 通过 | 使用模拟 API，不能证明“移除 mock 后主链路可走”；R4 复核与真实联调仍待完成 |

### 9.2 C-038 候选构建记录

| 项目 | 实际结果 |
| --- | --- |
| 后端 | 2026-12-08，Temurin Java 17.0.20.1、Maven 3.9.16，`mvn -B -ntp -f backend/pom.xml clean verify`：23 个测试类、151 项通过，0 失败、0 错误、0 跳过，`BUILD SUCCESS`；其中 `ChallengeCR4IntegrationTest` 为 6/6 通过 |
| 前端 | 2026-12-08，Node.js 24.16.0、npm 11.13.0，`npm.cmd --prefix frontend run build`：TypeScript 检查及 Vite 生产构建成功（3127 modules）；有 chunk 大于 500 kB 的警告，不影响构建退出状态 |
| 前端交互 | `npm.cmd --prefix frontend test -- --workers=4`：39/39 通过。该 suite 使用模拟 API；不能作为 C-045 无 mock 联调或 R2 独立验收证据 |
| 候选源码 | 当前 R4 分支 `topic/r4-challenge-c`，提交 `bbd018588db7322ad1217c4d17174082398af8bf`；本记录的构建和测试均针对该提交。分支工作区在验证前干净 |
| 版本与候选输入 | `backend/pom.xml` 与 `frontend/package.json` 版本均为 `0.1.0`。源码含 `backend/src/main/resources/db/schema.sql` 及 V2～V9 增量迁移；V9 为 `V9__challenge_c_order_payment_address_aftersale.sql`。运行配置在 `application.yml`。各输入 SHA-256 及实际结果见 [C-038 R4 预集成证据](evidence/c038-r4-preintegration-20261208.md) |
| 部署配置边界 | 本地 Compose 默认 tag 为 R5 C-039 验证使用的 `c039-dev`；Docker Hub 认证不可达时已通过镜像源取得基础镜像，本地预集成栈验证通过。Compose 所需 `deploy/docker/database/schema.sql` 已从后端权威 schema 补齐并校验哈希一致。该 tag 不代表正式 C 候选版本；Docker 打包脚本仍为 B 期清单，完整 C 候选打包仍由 R5 后续交付 |
| 未执行/阻塞 | 本地 `c039-dev` 运行镜像的构建和 Compose 启动已验证；原始 Dockerfile 的完整联网依赖构建仍受 Docker/Maven/npm 容器网络限制，故不能据此宣称可在干净网络环境复现镜像构建。未运行旧数据卷 V9 升级演练。C-045 无 mock 测试及 R2 的 C-031～C-037 最终复验不在本次 39 项 Mock suite 之内；R5 部署同一最终候选提交、C 候选打包配置和 R2 最终验收仍须按分工完成 |

本次完成的是 R4 分支上的候选源码构建、可运行自动化测试和结果归档；**C-038 整体尚不能标为完成**。阻塞点为 Docker 部署/数据库验收、C-045 与 R2 独立最终复验，以及 R5 的同一候选版本打包/部署。依照用户要求，本次没有把最新 R3/R5 变更整合到 R4 候选分支，也没有改动其他分支。没有创建提交或 PR。
