# C-035 re-run 20261209-143933 (Asia/Singapore)

- SUT: oxstore-c030-r2 @ https://127.0.0.1:8443 (healthy)
- Branch HEAD: docs/c030-align-c000 (local checkout /workspace/oxstore-c030)
- Fixture: C030 catalog + C046 boundary prerequisites (c046v1_buyer1 / C046v1 商品B) on oxstore_c030_local only
- Playwright: 4 passed
- 证据从 gitignore 的 runs/c035/20261209-143933 复制到本目录以便提交。
- Project DB / Wen5555 group repo: untouched
- Local DB oxstore_c030_local: written via API (fixtures + C035 browser flow) and official `add-boundary-order` (plus one-time ensure of C046 buyer/product rows; no reset-seed / no DROP DATABASE)
- No C-037. C-043 skipped.

## Results
| Case | Status |
|---|---|
| E-V10-W13-payment | PASS |
| E-V15-W18-address-checkout | PASS |
| E-V14-W17-fulfill-ship | PASS |
| E-V16-W19-logistics-query | PASS |
| E-V11-W14-receipt-before-delivered | PASS |
| E-V11-W14-delivered-before-receipt | PASS |
| E-V17-W20-missing-title-keep | PASS |
| E-V17-W20-aftersale-submit | PASS |
| E-V18-W21-register-result | PASS (durable 已处理+详情; first success toast=`ok`) |
| E-MAIN-FLOW | PASS (buyer 售后申请详情 + 已处理 captured) |
| E-V13-W16-cancelled-pay | PASS (409 订单已取消) |
| E-UNAUTH-CROSS-ORDER | PASS (403 无权操作该订单) |
| E-FIXED-MSG-SPOT | PASS (all 5 messages actually observed; 售后结果已登记 via duplicate register 41012/409) |
| E-V12-W15-timeout | PASS (add-boundary-order + job scan; nearly stays PENDING; overdue SYSTEM cancel + stock restore once + no refund) |

## Fixes this run (test-side)
1. Removed stale “禁止直接写库 / BLOCKED” V12 stub; use `seed_challenge_c_demo.py add-boundary-order`.
2. E-FIXED-MSG-SPOT no longer auto-PASS; records per-message observations; duplicate register asserts 「售后结果已登记」.
3. Buyer result capture waits for 售后申请详情 and saves dialog + full-page shots showing 已处理.

## Product note (not a C-035 blocker)
First after-sale register success toast shows green `ok` because API success `message` is `ok` and frontend uses `response.message || '售后结果已登记'`. Fixed list text 「售后结果已登记」 is the duplicate-register rejection (41012).
