# 城际通 · 铁路订票前端

Vue 3 + Vite + Element Plus + Pinia + Vue Router，接口全部对应 `smart-city-traffic` 后端真实 Controller。

## 启动

```bash
cd frontend
npm install
npm run dev      # http://localhost:5173，/api 已代理到 http://localhost:8081
npm run build    # 产物在 dist/
```

后端依赖：MySQL（localhost:3306/smart-city-traffic）、Redis 集群（默认 192.168.175.100:7000-7005）、RocketMQ。
演示账号：`admin / 123456`（ADMIN，可进运维控制台）。

### 本机起后端（已验证可用）

```powershell
# 1) 虚拟机上的 Redis 集群：6 个容器
ssh root@192.168.175.100 "docker start redis-7000 redis-7001 redis-7002 redis-7003 redis-7004 redis-7005"
# 确认 cluster_state:ok 且 16384 槽全覆盖
ssh root@192.168.175.100 "docker exec redis-7000 redis-cli -p 7000 cluster info"

# 2) 打包（本机 Maven：D:\maven\apache-maven-3.9.9）
D:\maven\apache-maven-3.9.9\bin\mvn.cmd -B -DskipTests package

# 3) 启动（application.yml 的 datasource URL 已带 allowPublicKeyRetrieval=true，直接用配置即可）
java -jar target\smart-city-traffic-0.0.1-SNAPSHOT.jar
```

注意：`target/` 里旧 jar 是集群改造前打的（Redis 连单实例、Lua 脚本无 hash tag），直接跑会报 `Unable to connect to 192.168.175.100:6379` 和 `non local key`，重新 package 才行。

## 页面与接口对照

| 页面 | 路由 | 接口 |
|---|---|---|
| 登录/注册 | `/login` | `POST /api/auth/login`、`/register`、`GET /api/auth/me`、`POST /api/auth/logout` |
| 车票预订 | `/search` | `GET /api/ticket/stations`、`/search`、`POST /api/orders`、`GET /api/orders/{orderNo}` |
| 收银台 | `/checkout/:orderNo` | `POST /api/pay/prepay`、`/api/pay/mock/confirm`、`GET /api/pay/status/{orderNo}`、`POST /api/orders/{orderNo}/cancel` |
| 我的订单 | `/orders` | `GET /api/orders/my`、`POST /api/orders/{orderNo}/refund`、`GET /api/orders/{orderNo}/refund` |
| 乘车人 | `/passengers` | `/api/passengers` 增删改查（身份证脱敏展示，编辑需重填完整号） |
| 语音购票 | `/voice` | `POST /api/voice/recognize`、`POST /api/voice/interpret` |
| 运维控制台 | `/admin` | `/api/instances/window|ensure|preheat|cleanup`、`POST /api/orders/preheat`（仅 ADMIN） |

## 几个和后端对齐的口径

- 余票与票价：`SeatOffer.remain <= 0` 或 `price == null` 都置灰，避免下无效单。
- 下单返回 `UNKNOWN` 时前端继续查 `GET /api/orders/{orderNo}`，不把 UNKNOWN 当成功。
- 支付成功只认 `GET /api/pay/status` 的 `orderStatus = 已支付`，不做乐观判断。
- 订单状态取值：待确认 / 已确认 / 已支付 / 退款中 / 已退款 / 已取消。
- 乘车人类型：1 成人、2 学生、3 儿童；身份证 18 位，末位可为 X。
