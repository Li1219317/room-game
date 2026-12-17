# room-game · 房间型实时对战（五子棋）

一个用于学习/面试讲解的「房间型实时对战」后端骨架：玩家登录 → 创建/加入房间 → WebSocket 长连接 → 双方轮流落子 → 服务端判胜 → 断线重连恢复棋局。

借用了 IM 系统里「发消息」那套基础能力（Nacos 注册发现、网关鉴权、Netty WebSocket、Redis 做状态），但把「点对点消息」换成了「房间内共享对局状态」，重点演示**状态存哪里、谁写谁读**。

## 技术栈

| 组件 | 版本/说明 |
|---|---|
| Spring Boot | 2.6.13 |
| Spring Cloud / Alibaba | 2021.0.5 / 2021.0.5.0 |
| Nacos | 2.x（注册中心，HTTP 端口 +1000 的 gRPC 端口也要通） |
| Netty | 4.1.x（`room-realtime` 的 WebSocket 服务，不依赖 Tomcat） |
| MySQL | 8.x（房间、座位、事件日志） |
| Redis | 6/7（对局权威状态 + 在线集合 + Pub/Sub 广播） |
| 前端 | 原生 JS + Canvas（一个 HTML，无构建） |

## 模块划分

| 模块 | 端口 | 职责 |
|---|---|---|
| `room-gateway` | 8085 | Spring Cloud Gateway：路由 + JWT 全局鉴权，转发 HTTP 与 WebSocket |
| `room-service` | 8086 | 登录、建房、加入房间、房间详情；同时托管五子棋联调页 |
| `room-realtime` | 8087 | 纯 Netty WebSocket 服务：落子、判胜、广播、断线重连 |

服务名（Nacos）：`room-gateway`、`room-service`、`room-realtime-ws`（Netty 手动注册，metadata `protocol=websocket`）。

网关路由按 `order` 从小到大匹配：

| order | 路由 | 说明 |
|---|---|---|
| -4 | `/`, `/index.html` → `lb://room-service` | 静态联调页，经网关同源访问，避开跨域 |
| -3 | `/api/v1/auth/**`, `/api/v1/room/**` → `lb://room-service` | 业务接口 |
| -2 | `/api/v1/ws`, `/api/v1/ws/**` → `lb:ws://room-realtime-ws` | WebSocket 长连接 |

## 状态归属：谁存、谁写、谁读

这是整个项目的核心设计，一张表说清：

| 数据 | 存放位置 | 唯一写入方 | 读取方 | 为什么 |
|---|---|---|---|---|
| 房间、座位 | MySQL `room` / `room_member` | `room-service` | `room-service`、`room-realtime` | 低频、要持久化、靠唯一索引防并发抢座 |
| 对局状态（棋盘/回合/胜负/序号） | Redis Hash `room:{id}:state` | **只有** `room-realtime` | `room-realtime` | 高频读写，必须单点权威，避免双写冲突 |
| 在线玩家 | Redis Set `room:{id}:online` | `room-realtime` | `room-realtime` | 多实例共享的在线视图 |
| 事件日志 | MySQL `room_event` | `room-realtime` | `room-realtime`（重连补帧） | 只用于补帧，写失败不影响对局 |
| 本机连接 | 进程内 `Map<roomId, Set<Channel>>` | `room-realtime` | `room-realtime` | Channel 无法跨进程序列化，只能本机持有 |
| 房间广播 | Redis Pub/Sub `room:event:{id}` | 任一实例 | 所有订阅了该房间的实例 | 多节点时把一条消息扩散到各节点的本机连接 |

关键约定：

- 棋盘/回合/胜负**只由 `room-realtime` 写**，`room-service` 完全不碰，从源头消灭双写不一致
- Redis 里的座位信息（`blackUserId`/`whiteUserId`）**以 MySQL 为准**，每次玩家 JOIN 都会覆盖同步；棋盘、`seq`、胜负等只初始化一次（`HSETNX`），不会被后加入的玩家重置
- 玩家 ID 对外一律用字符串下发，避免 JS 长整型精度丢失

## 落子为什么用 Lua

一次落子要同时完成 6 件事，任何一步被并发打断都会产生脏状态，所以整段放进 Redis Lua 原子执行：

1. 校验对局状态是否 PLAYING
2. 校验是否轮到本人
3. 校验目标格是否为空
4. 写棋盘字符串对应位置
5. `seq` 自增（用于事件排序与补帧）
6. 四方向五连判定 → 切换回合或结束对局

返回 `{seq|错误码, win}`：`-1` 未开始/已结束、`-2` 未轮到你、`-3` 位置已有棋子。错误只回给本人，不广播。

## WebSocket 协议

连接：`ws://localhost:8085/api/v1/ws?token=<JWT>`（浏览器无法自定义握手请求头，token 放查询参数，由 Netty 在握手阶段验签）。

信封统一为 `{"type":"...","data":{...}}`：

| 方向 | type | 说明 |
|---|---|---|
| C→S | `JOIN` | 进入房间（服务端会校验是否真的坐在这个房间） |
| S→C | `JOINED` | 单发给本人，携带完整快照（断线重连靠它恢复整盘棋） |
| S→C | `GAME_START` | 双方首次同时在线的开局事件 |
| C→S | `MOVE` | 落子 `{roomId,x,y}` |
| S→C | `MOVE` | 落子广播（含 `seq`、`lastMove`、`win`、`turnUserId`） |
| S→C | `PRESENCE` | 上下线通知 |
| C→S | `SYNC` | 断线重连补帧 `{roomId,sinceSeq}` |
| S→C | `EVENTS` / `SYNC` | 增量事件回放 + 当前快照 |
| C→S / S→C | `PING` / `PONG` | 心跳 |
| S→C | `ERROR` | 业务错误（越序、占位、不在房间等） |

## 数据表

`room-service/src/main/resources/db/schema.sql`（首次启动前执行一次）：

- `game_user`：演示登录用户
- `room`：房间，`room_code` 唯一
- `room_member`：座位，`(room_id,user_id)` 与 `(room_id,seat)` 双唯一索引防并发抢座
- `room_event`：对局事件日志，`(room_id,seq)` 唯一，用于重连补帧

## 快速开始

### 1. 准备中间件

| 组件 | 默认地址 | 说明 |
|---|---|---|
| MySQL | `127.0.0.1:3306` | 先执行 `schema.sql`，会建库 `room_game` |
| Redis | `127.0.0.1:59000` | 对局状态与广播 |
| Nacos | `127.0.0.1:18375` | 注册中心；gRPC 端口 = HTTP 端口 + 1000，要一起映射 |

### 2. 配置（全部可用环境变量覆盖，仓库里不含真实口令）

| 环境变量 | 默认值 | 作用 |
|---|---|---|
| `DB_HOST` / `DB_PORT` / `DB_USER` / `DB_PASSWORD` | `127.0.0.1` / `3306` / `root` / `123456` | MySQL |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | `127.0.0.1` / `59000` / 空 | Redis；带密码的实例请设置 `REDIS_PASSWORD` |
| `NACOS_ADDR` | `127.0.0.1:18375` | 注册中心地址 |
| `JWT_SECRET_KEY` | 示例值 | 三个模块必须一致，否则网关/Netty 验签失败 |

### 3. 启动顺序

`RoomServiceApplication`(8086) → `RealtimeApplication`(8087) → `RoomGatewayApplication`(8085)

启动成功的标志：

- `room-service`：`Tomcat started on port 8086`
- `room-realtime`：`Netty WebSocket 服务启动成功，端口: 8087`、`Netty 服务已注册到 Nacos: room-realtime-ws`
- `room-gateway`：`Netty started on port 8085`
- Nacos 控制台 `http://127.0.0.1:18375/nacos/` 服务列表中能看到上面三个服务

### 4. 联调

浏览器打开 `http://localhost:8085/`：

1. 窗口 A 登录 → 创建房间，记下 6 位房间码
2. 窗口 B（**无痕窗口**，否则两个标签页共用 localStorage 会被当成同一个人）用另一个昵称登录 → 输入房间码加入
3. 两人名字旁带「（你）」标记，各执黑白，黑方先手
4. 落子后对方实时同步；刷新任一窗口会自动重连并恢复棋盘

## 已验证

- 网关鉴权：无 token 访问业务接口返回 401 JSON；登录接口白名单放行
- 登录 / 建房 / 加入 / 详情四个 HTTP 接口，经网关走通
- WebSocket 经网关 `lb:ws://` 转发到 Netty，token 在握手阶段验签
- 双人开局、轮流落子、广播同步、越序与占位被 Lua 原子拒绝、五连判胜
- 刷新页面（断线重连）后棋盘与回合完整恢复

## 尚未实现（不在本仓库范围内）

- 观战、房间列表、匹配
- 退出/解散房间（座位目前不会释放，房间满员后只能新建）
- 再来一局、离线判负、走子计时
- 压测数据与多实例部署验证

## 目录结构

```
room-game
├── pom.xml                 父 pom（依赖版本统一管理）
├── room-gateway            网关：路由 + JWT 鉴权
├── room-service            业务：登录、房间、静态联调页、DDL
└── room-realtime           实时：Netty WebSocket + Redis 权威状态 + Pub/Sub 广播
    ├── websocket           Netty 装配、握手验签、消息处理
    ├── state               对局状态（含落子 Lua 脚本）
    ├── broadcast           Pub/Sub 发布订阅与房间订阅管理
    ├── manage              本机 Channel 表
    └── event               事件日志与补帧
```
