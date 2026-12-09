# 直播弹幕系统教学 Demo

配套博客《百万并发直播弹幕系统设计全解：看懂了扇出，你就看懂了高并发的八成》的**可运行教学演示项目**。
把博客里的核心设计——五层架构、三级削峰、聚合下发、推拉结合、分级降级——全部落成了真实代码，
并内置压测机器人和全链路指标大盘，方便课堂演示与动手实验。

> 教学定位：单机零中间件即可运行。Kafka / Redis 用**同语义的内存实现**替代，
> 接口边界与生产一致，代码注释中标注了每处对应的生产替换点。

## 技术栈与开源协议

| 组件 | 技术 | 协议 |
|---|---|---|
| 后端框架 | Spring Boot 3.3 | Apache-2.0 |
| 长连接网关 | Netty 4.1 | Apache-2.0 |
| 无锁队列 | JCTools（MPSC） | Apache-2.0 |
| JSON | Jackson | Apache-2.0 |
| 前端框架 | Vue 3.5 | MIT |
| 前端构建 | Vite 5 + TypeScript 5.6 | MIT / Apache-2.0 |

运行环境：JDK 17+、Maven 3.8+、Node 18+。

## 快速开始

**1. 启动后端**（REST 8080 + Netty WebSocket 网关 8899）：

```bash
cd danmaku-server
mvn package -DskipTests
java -jar target/danmaku-server-1.0.0.jar
```

> 也可以用 `mvn spring-boot:run`；但若项目路径包含中文等非 ASCII 字符，
> 该命令 fork 的子进程可能因 classpath 编码问题报 ClassNotFoundException，
> 此时请用上面的 `java -jar` 方式（已验证）。

**2. 启动前端**（http://localhost）：

```bash
cd danmaku-web
npm install
npm run dev
```

打开浏览器访问 `http://localhost`（80 端口），进入房间即可发弹幕。

**3. 课堂演示脚本（推荐顺序）：**

1. 发一条弹幕，观察"本地回显立即出现"——博客第 ⑤ 步：ACK 不等下发结果；
2. 连续快速刷屏 → 触发用户级滑动窗口限流（5 条/10 秒），提示"发送太频繁"；
3. 输入含"违禁词"的内容 → 触发 AC 自动机敏感词拦截；
4. 点"送礼物 / 系统公告" → P0 消息居中高亮、永不采样；
5. 启动 200~500 个压测机器人 → 观察右侧大盘：
   - **聚合批次数**远小于**累计写入**（一次 write 发 N 条的杠杆比）；
   - 上行 QPS 涨而系统稳定（三级削峰生效）；
   - 端到端延迟 P50/P99 曲线；
6. 把机器人调到 1000+、间隔 100ms → 观察采样/背压丢弃计数上涨，系统依然不垮；
7. 切换房间，观察不同房间的采样率分级（1/1、1/2、1/5、1/20）。

## 架构与博客章节对照

```
客户端层   danmaku-web (Vue3+TS)
           └─ 心跳 / 指数退避重连 / seq去重窗口 / 本地回显 / 渲染限速
接入层     gateway 包 (Netty WebSocket, 端口 8899)          —— 博客第三章
           └─ 主从Reactor / 心跳空闲剔除 / 业务线程池隔离
业务逻辑层 service + filter + ratelimit + idempotent + seq  —— 博客第四、五、七、八章
           └─ 幂等 → 限流(滑动窗口+令牌桶) → AC自动机 → 号段发号
消息分发层 mq + dispatch 包                                  —— 博客第四、六章
           └─ 内存MQ(roomId分区/消费组广播) → 加权采样 → 稳定分桶
           └─ DanmuFlusher: 脏连接队列 + MPSC无锁队列 + 30ms时间窗聚合
存储层     cache 包                                          —— 博客第九章
           └─ 热弹幕定长缓存(拉取补偿) + 冷存储归档消费组
```

| 博客知识点 | 代码位置 |
|---|---|
| 网关启动参数（SO_BACKLOG/TCP_NODELAY/池化内存） | `gateway/DanmakuGatewayServer.java` |
| 本地房间表 + CAS 双参删除 | `room/RoomRegistry.java` |
| 环形缓冲聚合器（位运算取模/CAS/满则丢） | `aggregator/DanmakuAggregator.java` |
| Kafka 分区保序 + 独立消费组广播 | `mq/InMemoryMq.java` |
| 聚合下发（脏连接队列/MPSC/背压） | `dispatch/DanmuFlusher.java` |
| 一次编码百万人共享（retainedDuplicate） | `room/OnlineBroadcaster.java` |
| 稳定分桶采样 / 房间热度分级 | `dispatch/Sampler.java` |
| 100ms 窗口加权采样 | `dispatch/WeightedSampler.java` |
| AC 自动机敏感词（fail 指针） | `filter/SensitiveWordFilter.java` |
| 滑动窗口限流 / 令牌桶 | `ratelimit/SlidingWindowLimiter.java`、`TokenBucket.java` |
| 号段模式发号器 | `seq/SegmentSeqGenerator.java` |
| 热弹幕定长缓存（进房补全/断线拉取） | `cache/HotDanmakuCache.java` + `/api/danmaku/pull` |
| HyperLogLog 在线 UV 统计 | `util/HyperLogLog.java` |
| 分级可靠（礼物/公告永不丢） | `model/DanmakuMsg.java#isReliable` + `DanmuFlusher#offer` |
| 客户端指数退避重连 + 去重窗口 | `danmaku-web/src/composables/useDanmaku.ts` |
| 压测 + 端到端延迟统计 | `loadgen/RobotLoadGenerator.java` |

## 主要 REST 接口

| 接口 | 说明 |
|---|---|
| `GET /api/rooms` | 房间列表（在线数 / UV / 采样率） |
| `GET /api/danmaku/pull?roomId=&sinceSeq=&limit=` | 增量拉取（推拉结合的"拉"） |
| `GET /api/stats` | 全链路指标大盘 |
| `POST /api/loadgen/start` `{robots, roomId, intervalMs}` | 启动压测机器人 |
| `POST /api/loadgen/stop` | 停止压测 |
| `POST /api/message/gift` / `/api/message/system` | 注入 P0 礼物 / 系统公告 |

## WebSocket 协议（JSON 文本帧）

```
上行: {"type":"JOIN","roomId":1001,"userId":"u1","nickname":"小明"}
     {"type":"DANMAKU","roomId":1001,"clientMsgId":"uuid","content":"666","level":0}
     {"type":"HEARTBEAT"}
下行: {"type":"WELCOME","onlineCount":..,"lastSeq":..,"history":[..]}
     {"type":"ACK","clientMsgId":"..","ok":true,"seq":123,"reason":""}
     {"type":"BATCH","roomId":1001,"items":[{seq,nickname,content,level,ts},..]}
     {"type":"ONLINE","roomId":1001,"count":1024}
```

生产建议替换为 Protobuf / 自定义二进制协议（体积可压缩 60%+）。

## 走向生产：内存实现的替换点

| Demo 内存实现 | 生产替换 | 位置 |
|---|---|---|
| `InMemoryMq` | Kafka / RocketMQ（roomId 做分区键，网关节点各用独立消费组） | `mq/InMemoryMq.java` |
| `SlidingWindowLimiter` / `IdempotencyService` | Redis ZSet+Lua / SETNX+PEXPIRE | `ratelimit/`、`idempotent/` |
| `HotDanmakuCache` | Redis List（rightPush + trim 定长） | `cache/HotDanmakuCache.java` |
| `SegmentSeqGenerator` 的 globalCounter | Redis INCRBY 或 Leaf | `seq/SegmentSeqGenerator.java` |
| 冷存储计数消费组 | ClickHouse / HBase + OSS 归档 | `dispatch/DispatchService.java#onColdBatch` |

## 目录结构

```
danmaku-demo/
├── danmaku-server/                 # Spring Boot + Netty 服务端
│   └── src/main/java/com/rain/danmaku/
│       ├── gateway/                # 接入层：Netty WebSocket 网关
│       ├── service/                # 上行链路编排
│       ├── filter/ ratelimit/ idempotent/ seq/   # 业务逻辑层
│       ├── aggregator/             # 三级削峰第一级：环形缓冲聚合
│       ├── mq/                     # 内存 MQ（模拟 Kafka 分区/消费组）
│       ├── dispatch/               # 分发：采样 + 聚合下发器
│       ├── room/ cache/            # 房间表 / 热缓存 / 在线广播
│       ├── metrics/ util/          # 指标 / HyperLogLog
│       ├── loadgen/                # 压测机器人
│       └── web/                    # REST 接口
└── danmaku-web/                    # Vue3 + TS 前端
    └── src/
        ├── composables/useDanmaku.ts   # WS 客户端：心跳/重连/去重/回显
        └── components/                 # 舞台/发送/房间/压测/统计面板
```

仅用于教学演示，请勿直接用于生产环境。
