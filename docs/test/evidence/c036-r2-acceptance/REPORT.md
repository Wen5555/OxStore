# C-036 独立验收结果（基础能力 / 旧B / 拍卖防回归）

- 时间（Asia/Singapore）：2026-12-09T10:27:57+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- 分支：`docs/c030-align-c000`
- Base URL：`https://127.0.0.1:8443`（PAYMENT_REQUIRE_HTTPS=true）
- Compose：`oxstore-c030-r2`；HTTPS `8443` HTTP `8088` MySQL host `3310`；DB=`oxstore_c030_local`
- 证据目录：`runs/c036/20261209-102257`
- 汇总：PASS=10 FAIL=0 BLOCKED=0

## 范围说明（非全量 C-030 AC）

按 `execution/C036.md` 与 Sprint Backlog done-when，只做防回归，不把未修订 AC 当成新的 C AC 清单：
1. **V3 未改写**：收藏/购物车仍可用；商家不可查看（`ChallengeBR4CartFavoriteIntegrationTest` + live API）
2. **废除断言不恢复**：拒绝 `OFFLINE` 支付；拒绝商家 `COMPLETE`（`ChallengeCR1IntegrationTest` + live）
3. **拍卖不套 C 一口价状态机**：一口价拒拍卖快照/出价；可发布拍卖商品竞价且不可入购物车（`Iteration2ApiIntegrationTest` + live）
4. **旧意向/历史与 TradeService**：一口价意向队列正式关闭（40917 归档文案）；`/api/me/order-history` 可读；`TradeService` 路由仍挂载；**不得**为通过旧测试重开一口价意向
5. **旧 B 只读**：C-046 `LEGACY_B_PLACED` 风格插入 `contract_version=B`；写入口拒绝；不受 24h 取消（C-000 §7）

## 逐案

| case_id | status | detail |
|---|---|---|
| C036-V3-FAVORITES | PASS | idempotent=True seller_cart=403 seller_fav=403 |
| C036-V3-CART | PASS | qty=3 patch=200 del=200 |
| C036-NO-OFFLINE-PAYMENT | PASS | http=400 msg=支付方式无效 |
| C036-NO-MERCHANT-COMPLETE | PASS | paid=409:订单不允许跳步、回退或重复推进 confirmed=409:订单不允许跳步、回退或重复推进 |
| C036-AUCTION-FIXEDPRICE-REJECT | PASS | snap=409:普通商品不支持拍卖快照 bid=409:普通商品不能出价 |
| C036-AUCTION-PATH-NOT-C-SM | PASS | pid=6 snap=LIVE bid=201 cart=409 |
| C036-OLD-INTENT-HISTORY-PATH | PASS | history=200 fixed_intents=409:一口价旧购买意向已关闭，请查看只读归档 trade_start=404 |
| C036-LEGACY-B-READONLY | PASS | db=PLACED/B writes pay=409 cancel=409 act=409 complete=409 actions=[] |
| C036-MVN-SELECTIVE | PASS | ChallengeBR4CartFavorite+CR1+AuctionSession/Repo+IntentSM+TradeHistory: Tests run: 36, Failures: 0 |
| C036-MVN-ITERATION2 | PASS | Iteration2ApiIntegrationTest: Tests run: 12, Failures: 0 (fixed-price reject auction + auction settle/SSE) |

## 命令

- Live：`python3 /workspace/oxstore-c036-run/run_c036.py`
- Maven selective：`mvn -B -ntp -f backend/pom.xml -Dtest=ChallengeBR4CartFavoriteIntegrationTest,IntentStateMachineTest,AuctionSessionTest,TradeHistoryTest,AuctionRepositoryTest,ChallengeCR1IntegrationTest test` → 36/36
- Maven Iteration2：`mvn -B -ntp -f backend/pom.xml -Dtest=Iteration2ApiIntegrationTest test` → 12/12

## 环境说明

- 未改组仓；未推 fork（本轮按指示跳过推送）。
- 未改产品代码以迁就旧断言。
- `verify_auction_database.py` 需一次性 MySQL 容器，本轮以 H2 Iteration2 + live HTTPS SUT 拍卖路径代替；未声称 disposable MySQL 脚本已跑。
