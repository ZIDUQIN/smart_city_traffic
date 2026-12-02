# AGENTS.md

## 项目文档规范（硬性）

1. 本项目所有 Markdown 文档，单个文件不得超过 **800 行**（含标题、表格、代码块和空行）。
2. 新建文档在交付前必须检查行数；超过 800 行时，应拆分主题或删减次要内容，不得靠压缩排版、合并长行规避限制。
3. 修改已有文档时，若该文件已经超过 800 行，本次修改必须至少降到 800 行以内，不允许继续增长。
4. 当前存量超限文件：无。原 1100 行的 `docs/方言语音购票提示词.md` 已于 2026-12-02 拆分为 `-v1-实施规格.md`（749 行）与 `-v1-实测记录.md`（357 行），原文只保留归档索引。
5. 800 行是项目文档的基本交付标准，不是建议值；技术方案、测试报告、设计说明均适用。

## 快速核对命令

```powershell
(Get-Content 'docs\文件名.md' | Measure-Object -Line).Lines
```

## 项目基础事实

- 项目根：`D:\IDEAproject\smart-city-traffic`
- 技术栈：JDK 21、Spring Boot 4.1.2、MyBatis XML、MySQL 8、Redis Cluster、RocketMQ 事务消息、Caffeine、Spring AI + DeepSeek、讯飞方言听写。
- 主服务端口：8081；测试环境使用 8083；双实例验证使用 8081/8082。
- 库存逻辑：`stock` 表为权威数据，Redis 为同一份库存的投影与原子扣减层；班次实例编号为 `{trainNo}-{yyyyMMdd}`。
- 语音接口：`POST /api/voice/recognize`、`POST /api/voice/interpret`，全链路只读，不直接下单。
- 下单写操作必须由用户点击确认后触发；模型不得生成候选外站名、不得判断余票/金额、不得直接下单。
