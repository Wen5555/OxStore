# 阶段 4 公网部署记录（2026-12-24）

部署由配置经理 Wen5555 授权后执行。**这是部署记录，不是 G4 验收**：`AG-056`、`AG-057`、`AG-063` 由 R2 执行，本记录不含它们的结论。

## 1. 结果

| 项 | 内容 |
| --- | --- |
| 站点 | `https://oxstore.orionwen.cn` |
| 版本 | `0.1.0-agent-stage4.0`，代码与 `develop` `27f0645` 一致（镜像内 `schema.sql` 不含其后加的 `SET NAMES`，应用不执行它） |
| 切换前 | `0.1.0-agent-stage3.0`，V15，`AGENT_RELEASE_STAGE=3` |
| 数据库 | 不需要迁移；写入五类政策知识库样例 6 条（其中 1 条草稿） |
| 切换后 | `AGENT_RELEASE_STAGE=4`，发现文档出现 `merchant_agent` |
| 停机 | 后端约 1 分钟。换版总耗时约 7.5 分钟，主要是服务器解包镜像，期间旧版本仍在服务 |

配置改动：

- `compose.yml` 增加 `DEEPSEEK_TIMEOUT_MS`、`AGENT_SANDBOX_FAULT_INJECTION`（保持 `false`）。
- `.env` 增加 `DEEPSEEK_API_KEY`（只在服务器上），改版本号和发布阶段。
- 主机 `/etc/sysctl.conf` 的 `net.ipv4.ip_forward` 由 0 改为 1（见第 3 节）。

## 2. 部署后验证（开发方核对）

- `check_agent_public.py --expect-stage 4`：19 项全部通过。
- 真实 DeepSeek 抽查：经过模型的提问没有超时或核验降级，耗时约 0.3～1.9 秒；越权提问被拒且不调用模型；同键重放返回缓存。
- 商品数、库存合计、订单数、账号数与换版前一致；后端 0 条 ERROR；两个密钥均未出现在后端日志；同机 `orionwen.cn` 正常。

## 3. 部署中遇到的问题：容器出不了外网

换版后第一次抽查，模型调用全部 7 秒超时并降级。服务器本机访问 `api.deepseek.com` 正常，后端容器访问任何外网都超时。原因是 `/etc/sysctl.conf` 写着 `net.ipv4.ip_forward= 0`。网站能访问是因为入站端口经 Docker 代理，这个问题在此之前不会暴露。

部署前只在宿主机上测过模型接口，没有在容器内测，所以漏掉了。以后需要出网的版本，部署前在容器内执行：

```bash
docker exec oxstore-backend-1 curl -s -o /dev/null -m 10 -w '%{http_code}\n' https://api.deepseek.com/models
```

返回 `401`（未带密钥）说明网络通；`000` 说明不通。

## 4. 需要知道的

- **样例政策与在售商品对不上**：知识库里是课程样例政策，提到保温杯、陶瓷马克杯、刻字钢笔，公网商城没有这些商品。问到材质时会照样例回答，卖家应在“知识库”页改成实际商品的说法。
- `0.1.0-agent-stage4.0` 里，“能退吗”“不想要了”这类口语问法检索不到售后政策；已由 `0.1.0-agent-stage4.1` 修复（第 6 节）。
- 抽查在公网留下约 30 条对话审计记录（`session_id` 为 `deploy-check`、`deploy-real-check`）。
- **内存**：换版后整机可用约 280 MB。

## 5. 回滚

```bash
/opt/oxstore/incoming/OxStore-0.1.0-agent-stage4.0/srv-deploy.sh rollback
```

回到 `0.1.0-agent-stage3.0` 和阶段 3 开关，数据库不用恢复（阶段 3 版本本来就用 V15）。只想关掉发现入口时，把 `.env` 的 `AGENT_RELEASE_STAGE` 改回 3 后重建后端即可。

还原主机转发设置：用 `/opt/oxstore/backup/sysctl.conf.before-ipforward-20261224-012201` 覆盖 `/etc/sysctl.conf`，再执行 `sysctl -w net.ipv4.ip_forward=0`（之后模型调用会失败）。

备份在服务器 `/opt/oxstore/backup/`：`shop-before-stage4-20261224-005751.sql`、`env-before-stage4-20261224-005751`、`compose.yml.before-stage4-20261224-005751`。

## 6. 修复版 0.1.0-agent-stage4.1（同日）

| 项 | 内容 |
| --- | --- |
| 内容 | 售后政策检索补口语问法（[PR #107](https://github.com/Wen5555/OxStore/pull/107)），代码与 `develop` `b3bbf79` 一致 |
| 做法 | 后端镜像在 stage4.0 上叠一层新 jar（本地按 `backend/Dockerfile` 构建后取出，服务器上校验 SHA-256）；前端镜像不变，只加标签 |
| 停机 | 后端约 1 分钟 |
| 验证 | 阶段 4 公网探测全部通过；“这款买了不满意能退吗”“收到以后不想要了，可以退掉吗”按售后政策回答，无降级；后端 0 条 ERROR |

回到 stage4.0（阶段开关不动）：

```bash
/opt/oxstore/incoming/OxStore-0.1.0-agent-stage4.1/srv-patch.sh rollback
```
