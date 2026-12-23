# AG-007 / AG-008 自测记录

执行日期：2026-12-21。基线：`origin/develop@1e5bdbc`，复用 AG-014 V13。

| 检查 | 环境 | 结果 |
|---|---|---|
| `mvn -B -ntp -f backend/pom.xml clean verify` | JDK 21，编译目标 Java 17；H2/MySQL 模式 | 253 项通过，0 失败/错误/跳过，打包成功 |
| `AgentCartIntegrationTest`（计入上行） | Spring Boot + MockMvc + H2 | 12 项通过：生命周期、24h 续期、实时价、buyer、错误定位、超大整数、回滚、商户隔离、过期、鉴权、并发、隐私预览 |
| `scripts/verify_agent_cart_api.py` | 原生 MySQL 8.0.25 + 完整 schema.sql/触发器 + 打包后端真实 HTTP | 24 项通过，详见 [mysql-cart-checks.json](mysql-cart-checks.json) |
| `git diff --check` / Python 脚本编译 | 本地 | 通过 |

MySQL 验证使用独立临时实例、随机 `oxstore_test_ag007_*` 新库。验证包含：十个同键创建均成功且只落一辆车、六个并发替换保持完整明细、六个并发取消仅一次成功、取消返回快照与 V13 冻结前落库价格一致、库存/订单/支付零变化。测试结束已停止本次启动的后端和临时 MySQL 实例。

复现：先打包后端，在可创建测试库的独立 MySQL 8.0.16+ 实例执行交接文档中的脚本命令；密码仅由 `MYSQL_PWD` 读取。自测未覆盖 R3 页面及公网 HTTPS 部署，不代替 R2 的 AG-052 或 AG-061/G2 验收。
