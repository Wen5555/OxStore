# 阶段 3 开发自测（2026-12-23）

> 这是开发侧自测，**不是** R2 的独立验收（AG-050、AG-053～055、AG-062 仍待执行）。

## 环境

- 代码：`a9aca16`（`agent/r5-stage3-web-ui`，含合并后的 `develop`）。
- 本机 Windows；打包后的 jar；临时 MySQL 8.0.46 容器（用 `schema.sql` 新建库）；Vite 开发服务器；本机 Chrome。
- 支付为课程模拟通道，本机关闭了 HTTPS 要求；验证码从模拟短信收件目录读取。测试手机号为虚构号码。

## 结果

| 项目 | 结果 |
| --- | --- |
| 后端全量测试（H2） | 331 项通过 |
| 前端 Playwright（接口 Mock） | 61 项通过 |
| 并发自测 `scripts/agent_stage3_selftest.py`（真实 HTTP + MySQL） | 6/6 |
| 浏览器买家链路（不使用 Mock） | 12/12 |
| 服务端 ERROR 日志 | 0 行 |

原始输出见 [result.txt](result.txt)。

并发自测覆盖：同键并发下单只建一单；异键并发一成九拒；末 5 件 10 人抢不超卖；同一新手机号并发下单只建一个账号；
并发补址只生效一次；补址与发货对撞 9 轮，没有出现“无地址已发货”。

浏览器链路（脚本 `scripts/agent_stage3_browser.js`）：结算页查看 → 下单后页面变为已下单 → 打开 `permalink_url` 跳登录 → 验证码登录并设密码 → 支付 →
缺址发货被拒 → 订单页补址 → 发货并查物流 → 订单历史进入订单页 → 他人账号看不到订单。截图 `01`～`11`。

## 没有覆盖

- 公网部署与课程平台测试（本版本没有部署）。
- 经 HTTPS 反向代理的支付、Docker 镜像内的短信收件目录：本节没有覆盖，随后的
  [部署演练](../stage3-rehearsal/README.md) 覆盖了。
- 售后申请流程（沿用挑战 C，只看到入口出现）。
- 24 小时超时取消：此前在 AG-011 评审时用改时间的方式在 MySQL 上验过，本次未重跑。

## 复跑并发自测

对一套本地或演练环境运行（会建订单、扣库存，不要对正式数据运行）：

```powershell
python scripts/agent_stage3_selftest.py --base http://127.0.0.1:8080 --product <库存充足商品ID> --limited <库存为5的商品ID>
```

环境变量 `AGENT_MERCHANT_API_KEY`、`ADMIN_INITIAL_PASSWORD`、`SMS_OUTBOX_DIR` 与后端一致。
