# DEF-AG-001：R1 后端修复与 R4 交接

基线：`develop@28eb2c5`（含阶段 1 的 PR #63/#64/#65）。修复分支向 `develop` 提 PR；R5 在复验后统一同步至 `main` 并锁定候选 SHA。

## 后台接口

`GET /api/admin/agent/config`，兼容别名 `GET /api/admin/agent/status`。

- 使用已有卖家 JWT；匿名/无效 JWT 返回 401，买家 JWT 返回 403。
- 返回既有 Web `ApiResponse` 封装（`code/message/data`），不需要浏览器携带商户 key 或 API-Version。
- 每次读取执行一次有超时限制的本机发现接口 GET 自检，服务端注入商户凭据与协议版本；不建单、不扣库存、不写业务表。
- `lastProbe` 是本次读取完成时的真实结果，不是硬编码状态，也不承诺跨重启保存历史。

`data` 字段：

| 字段 | 类型 | 含义 |
| --- | --- | --- |
| publicBaseUrl | string | 与发现文档同源的公网配置 |
| releaseStage | number | 当前发现文档发布阶段 |
| merchantKeyConfigured | boolean | 只表示是否配置，不返回原值 |
| discovery | object | 与真实受保护发现端点一致的文档 |
| lastProbe.success | boolean | HTTP 200 且返回文档与运行时配置一致 |
| lastProbe.httpStatus | number/null | 实际 HTTP 状态；未连接或未配置时为 null |
| lastProbe.checkedAt | string | UTC ISO 8601 时间 |
| lastProbe.message | string | 固定的脱敏结果说明 |

本机自检固定访问 `127.0.0.1:<实际服务端口>/.well-known/acp.json`，不接受客户端目标地址、不跟随重定向。不返回上游响应体、异常原文、请求头或商户密钥。**本机自检通过不代表公网 TLS/Nginx/课程平台验收通过**，后者仍由 R5/R2 执行。

## R4 页面接入

1. 发现卡与状态卡调用已有 `request({url: '/admin/agent/config'})`，使用其自动注入的卖家 JWT；读取 `data.discovery`、配置与 `lastProbe`。删除浏览器匿名 fetch 发现端点的旧逻辑。
2. Feed JSON 卡调用现有 `/api/products/agent-feed?page=1&size=50`，展示真实分页 JSON；该接口不要求商户 key。
3. 加载失败显示失败结果；不得将占位 Tag 或旧成功数据当成最新探测通过。

`GET /.well-known/acp.json` 的商户鉴权保持不变，匿名仍返回 `401 UNAUTHORIZED`。不向前端增加商户密钥。

## 复验

新增 `AgentAdminStatusIntegrationTest` 使用真实随机端口 HTTP + JWT + H2，验证管理员/买家/匿名权限、真实本机自检、空密钥/服务不可达的失败结果、凭据不泄漏及主要业务表行数不变。同时运行 Feed、公开预览与既有 Web 权限回归。

实测：定向 23 项通过；`mvn -B -ntp -f backend/pom.xml clean verify` 全量 222 项通过（0 失败、0 错误），JAR 打包成功。未执行公网部署、课程平台登记或 R4 浏览器页面复验。

后端修复就绪不等于 DEF-AG-001 整项关闭：仍需 R4 接好三张卡，R2 复测后台页面、凭据隔离和匿名发现 401 后关闭；G1 还需完成公网/部署/平台登记证据。
