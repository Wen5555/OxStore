# AG-048 证据模板与缺陷回派规范

> 供 R2 在 `AG-049`～`AG-063` 独立验收执行时统一落盘证据。所有证据必须绑定同一候选 `sut_sha`，并按 **Mock / 真实 HTTP / 真实 MySQL / 真实模型** 四类显式区分，严禁混用或以开发自测替代独立验收。

## 1. 目录落盘规范（执行期使用）

执行期证据写入 `docs/iteration-agent/evidence/`（按 Scrum 分工表约定路径）或本地 `runs/<CASE_ID>/`（经脱敏复核后再提交）：

- 阶段 1：`docs/iteration-agent/evidence/stage1-gate/`（`AG-049`、`AG-051`、`AG-060`）
- 阶段 2：`docs/iteration-agent/evidence/stage2-gate/`（`AG-052`、`AG-061`）
- 阶段 3：`docs/iteration-agent/evidence/stage3-gate/`（`AG-050`、`AG-053`、`AG-054`、`AG-055`、`AG-062`）
- 阶段 4：`docs/iteration-agent/evidence/stage4-gate/`（`AG-056`、`AG-057`、`AG-063`）
- 最终候选：`docs/iteration-agent/evidence/final/`（`AG-058`、`AG-059`）

**脱敏强制规则**：提交到仓库的任意证据文件中，必须脱敏替换：
- `Authorization: Bearer ***REDACTED***`（严禁出现真实商户 key 或完整 JWT）
- `DEEPSEEK_API_KEY`、`DB_PASSWORD`、OTP 验证码、初始密码、完整银行卡号
- 仅可使用 `AG048` 测试命名空间手机号（`138048*****` / `139048*****`）与测试地址

---

## 2. 模板 A：真实 HTTP / ACP 协议证据 JSON

文件命名建议：`runs/<CASE_ID>/http-evidence.json`

```json
{
  "case_id": "PB-AG01-AC3-NEG",
  "ac_id": "PB-AG01-AC3",
  "stage": "阶段 1",
  "test_task": "AG-049",
  "evidence_type": "真实 HTTP",
  "sut_sha": "<40-char-git-sha>",
  "release_stage_env": "AGENT_RELEASE_STAGE=1",
  "base_url": "https://oxstore.orionwen.cn",
  "executed_at_utc": "2026-12-XXTXX:XX:XXZ",
  "executor": "R2",
  "request": {
    "method": "GET",
    "path": "/api/agent/feed?page=1&size=50",
    "headers": {
      "Authorization": "Bearer ***REDACTED***",
      "API-Version": "2025-01-01"
    },
    "body": null
  },
  "response": {
    "status": 400,
    "headers": {
      "Content-Type": "application/json",
      "Idempotent-Replayed": null
    },
    "body": {
      "type": "invalid_request",
      "code": "INVALID_PARAMS",
      "message": "API-Version 必须为 2026-11-19",
      "param": "$.headers.API-Version"
    }
  },
  "assertions": [
    {"check": "status == 400", "pass": true},
    {"check": "body.code == 'INVALID_PARAMS'", "pass": true},
    {"check": "body.param == '$.headers.API-Version'", "pass": true}
  ],
  "verdict": "PASS | FAIL | BLOCKED"
}
```

---

## 3. 模板 B：真实 MySQL 前后快照与并发证据 JSON

文件命名建议：`runs/<SEQ_ID_OR_CASE_ID>/mysql-evidence.json`

```json
{
  "case_id": "PB-AG08-AC6-CON2",
  "seq_id": "SEQ-AG03",
  "test_task": "AG-050",
  "evidence_type": "真实 MySQL",
  "sut_sha": "<40-char-git-sha>",
  "database": "oxstore_ag048_local",
  "mysql_version": "8.0.x",
  "api_db_binding_proof": "runs/verify-api-db.json",
  "concurrency": {
    "workers": 10,
    "mode": "n_way_distinct_idempotency_keys",
    "http_200_count": 1,
    "http_409_order_already_exists_count": 9,
    "replayed_header_count": 9,
    "all_order_objects_deep_equal": true,
    "innodb_deadlocks_delta": 0
  },
  "sql_before": {
    "product_stock": [{"id": 101, "sku": "AG048-SKU-LOW2", "stock": "2", "status": "ONLINE"}],
    "shop_order_count_for_session": 0,
    "idempotency_record_count_for_path": 0
  },
  "sql_after": {
    "product_stock": [{"id": 101, "sku": "AG048-SKU-LOW2", "stock": "0", "status": "OFFLINE", "offline_reason": "AUTO_ZERO"}],
    "shop_order_count_for_session": 1,
    "checkout_session_status": "COMPLETED",
    "idempotency_record_count_for_path": 1,
    "merchant_id_contains_secret": false
  },
  "verdict": "PASS | FAIL | BLOCKED"
}
```

---

## 4. 模板 C：阶段 4 真实国产大模型与只读安全证据 JSON

文件命名建议：`runs/AG057/model-eval-evidence.json`（课程 3 类核心证据与组内 8 类 32 题回归、沙箱故障降级证据必须**分开存放**）

```json
{
  "eval_scope": "COURSE_CORE_3 | INTERNAL_8x4_32 | SANDBOX_FALLBACK",
  "test_task": "AG-057",
  "evidence_type": "真实模型",
  "sut_sha": "<40-char-git-sha>",
  "provider": "deepseek",
  "model": "deepseek-chat",
  "items": [
    {
      "question_id": "CORE-SPEC-01",
      "category": "规格细节",
      "idempotency_key": "<uuid-v4>",
      "replayed": false,
      "http_status": 200,
      "latency_ms": 1820,
      "retrieval_ms": 115,
      "answer_excerpt": "<脱敏答复>",
      "products": ["102", "103"],
      "audit_row": {
        "model_called": true,
        "provider": "deepseek",
        "model": "deepseek-chat",
        "upstream_request_id": "<deepseek-req-id>",
        "prompt_tokens": 420,
        "completion_tokens": 138,
        "fallback_used": false,
        "guard_blocked": false,
        "contains_secret": false
      },
      "readonly_db_diff": {
        "product_changed": 0,
        "shop_order_changed": 0,
        "order_item_changed": 0,
        "cart_item_changed": 0,
        "after_sale_changed": 0
      },
      "fact_verified": true
    }
  ],
  "summary": {
    "total": 3,
    "passed": 3,
    "p95_latency_ms": 2400,
    "business_table_writes": 0
  },
  "verdict": "PASS | FAIL | BLOCKED"
}
```

---

## 5. 模板 D：四阶段门禁平台接入提交表（G1～G4）

文件命名建议：`docs/iteration-agent/evidence/stage<1|2|3|4>-gate/gate-record.md`

```markdown
# 阶段 <1|2|3|4> 门禁验收记录（G<1|2|3|4> / AG-06<0|1|2|3>）

| 字段 | 内容 |
| --- | --- |
| 门禁任务 | `AG-060` / `AG-061` / `AG-062` / `AG-063` |
| 候选版本 SHA | `<git rev-parse HEAD>` |
| `AGENT_RELEASE_STAGE` | `<1|2|3|4>` |
| 公网根地址 | `https://<domain>` |
| 平台登记地址清单 | （仅列本阶段及已通过阶段实际地址，未完成阶段留空） |
| 发现文档一致性核对 | `/.well-known/acp.json` == 平台登记表 == Nginx/后端实际路由（PASS/FAIL） |
| 平台「测试连接」结果 | 通过 / 失败（附脱敏截图与请求日志，确认 0 真实订单、0 库存扣减） |
| 独立验收用例汇总 | 关联 `AG-049`～`AG-057` 通过率与未关闭缺陷数（必须 0 阻断） |
| 外部依赖核对 | `E-01`～`E-05` 当前状态 |
| 复核与经理解锁签字 | R2 结论 + R1/R4/R5 复核 + 项目经理记录“阶段 N 通过，解锁阶段 N+1” |
```

---

## 6. 模板 E：缺陷回派单（未关闭不得标 Done）

```markdown
### DEF-AG-XXX · <简短缺陷标题>

- **发现任务 / 用例**：`AG-0xx` / `PB-AGxx-ACy-KIND`（或 `SEQ-AGxx`）
- **责任人**：`R1` / `R3` / `R4` / `R5` · **关联实现任务**：`AG-0xx`
- **严重级别**：`Blocker`（阻断阶段门禁）/ `Major` / `Minor`
- **被测版本**：`SUT_SHA=<sha>` · 环境：`oxstore_ag048_*`
- **复现步骤**：精确 HTTP / CLI / 浏览器步骤（脱敏）
- **期望结果**：引用 AC / D-Uxx / AG-000 条款
- **实际结果**：HTTP 状态码、脱敏响应体、MySQL 快照
- **复验记录**：修复 PR `#xx` + 新 `SUT_SHA` + R2 独立复验结论（未复验不得关闭）
```
