# C-037 独立验收结果（权限、支付传输和持久化）

- 时间（Asia/Singapore）：2026-12-09T14:49:17+08:00
- SUT SHA：`64e7680bd2e5a5f48d3ca9460a9ca0b404625654`
- Base URL：`https://127.0.0.1:8443`；Compose `oxstore-c030-r2`；MySQL host `3310`；DB=`oxstore_c030_local`
- 证据目录（runs）：`/workspace/oxstore-c030/docs/iterationC/C-030-本轮验收用例/runs/c037/20261209-144859`
- 证据目录（tracked 预备）：`/workspace/oxstore-c030/docs/test/evidence/c037-r2-acceptance`
- 汇总：PASS=10 FAIL=0 BLOCKED=0

## Sprint done-when

| done-when | status |
|---|---|
| 商家不能代付/代申请/改地址 | PASS |
| HTTPS证据可核验 | PASS |
| 问题图片持久卷重启可读 | PASS |
| 精确金额未被JS/DB截断 | PASS |
| 不新增性能数值门槛 | PASS |

## 逐案

| case_id | status | detail |
|---|---|---|
| PB-C01-AC3-NEG | PASS | seller=403:角色无权访问 other=403:无权操作该订单 status=PENDING_PAYMENT probes=[(400, '订单动作或状态格式不正确'), (500, '服务器内部错误'), (403, '角色无权访问')] |
| PB-C08-AC5-NEG2 | PASS | other=403:无权操作 seller=403:无权操作 |
| PB-C06-AC3-NEG2 | PASS | put=403:无权操作 list=403:无权操作 unchanged=True |
| C037-HTTPS-HANDSHAKE | PASS | tls=TLSv1.3 sha256=d40c030f7bc01d5b591cbd8e315c0b63ede14412652ca534b62fbb845e311834 san_ok=True verify=Verify return code: 18 (self-signed certificate) |
| C037-HTTPS-PAYMENT-ENFORCE | PASS | http=400:请通过HTTPS支付 forged=400:请通过HTTPS支付 https_status=PAID |
| PB-C01-AC6-NEG-SENSITIVE | PASS | create=400:请求包含未知字段 sentinel_hits=0 schema_card_cols=0 |
| C037-IMAGE-PERSIST-RESTART | PASS | upload=201 as=201 before=200/f14cf7f4f09493341e753fa8c691ee11dd73c200aa47f66ca0b31d5a08d54c2d after=200/f14cf7f4f09493341e753fa8c691ee11dd73c200aa47f66ca0b31d5a08d54c2d equal=True  |
| C037-EXACT-MONEY | PASS | api_total='37.50' db_total='37.50' ps='37.50' json_str=True/True/True fe_ok=True |
| C037-EXACT-MONEY-3.30 | PASS | api='3.30' db='3.30' |
| C037-NO-PERF-THRESHOLD | PASS | hits=0 checked=['docs/iterationC/C-030-本轮验收用例/execution/C037.md', 'docs/iterationC/C-030-本轮验收用例/00-索引.md', 'docs/iterationC/C-030-本轮验收用例/fixed-messages.md', 'docs/iterationC/C-000- |

## 说明

- 仅改本地验收库 `oxstore_c030_local`；未改项目库 `shop`。
- 图片持久化：仅 `docker restart` 后端容器，保留卷 `oxstore-c030-r2_uploads`。
- 未 git commit / 未 push；未开始 C-043。
- C-039 部署脚本不是本独立验收；本轮按 C-030 用例对 live SUT 复核。
