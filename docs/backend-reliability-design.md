# VideoNest 后端可靠性边界

## HTTP 与认证

- 业务错误同时使用真实 HTTP 状态码和统一的 `ApiResponse` 响应体。
- Spring Security 的未登录与无权限响应分别为 JSON 格式的 HTTP 401 和 403。
- 登录、注册按客户端 IP 使用 Redis Lua 原子计数限流。Redis 故障时限流降级为放行并记录错误日志，避免认证入口整体不可用。
- JWT 包含唯一 `jti`。退出登录后，`jti` 会按令牌剩余有效期写入 Redis 黑名单。黑名单检查故障时认证失败关闭，避免已撤销令牌被接受。
- JWT 仍是无状态访问令牌：修改密码、封禁用户后的全部历史令牌不会自动批量失效。如需该能力，可在用户表增加 `token_version` 并在认证时校验。

## 数据库迁移

- Flyway 是数据库结构版本的唯一执行入口，迁移文件位于 `backend/src/main/resources/db/migration`。
- 全新空数据库依次执行 V1 到最新版本。
- 已有且没有 Flyway 历史表的旧数据库以 V6 建立基线，再执行 V7 及之后的迁移。部署前必须确认旧数据库已经执行原有的 V1 到 V6 SQL。
- Docker Compose 不再把 SQL 文件挂载到 MySQL 初始化目录，避免“仅首次初始化执行”和重复加列造成的环境差异。
- `sql` 目录保留为历史学习与人工部署参考，后续结构变更必须新增 Flyway 版本，不能修改已经部署过的迁移文件。

## RabbitMQ 一致性与 Outbox

核心的视频转码事件和站内通知事件采用 Transactional Outbox：

1. 业务数据和 `outbox_event` 在同一个 MySQL 事务中提交。
2. 后台调度器竞争领取待发送事件并投递 RabbitMQ。
3. 收到 Broker Confirm 后标记 `SENT`；失败按指数退避重试。
4. 发送进程中断超过五分钟的 `PROCESSING` 记录会被自动恢复。
5. MQ 可能在“Broker 已收到、数据库尚未标记 SENT”时重复投递，因此消费者仍必须依靠业务唯一键保持幂等。

这解决了原先“数据库已提交、进程却在发送 MQ 前崩溃”的丢消息窗口，但不承诺严格 exactly-once。

审核超时和资源延迟清理仍依赖 RabbitMQ 延迟交换机，并保留死信记录和人工重投机制。它们当前没有纳入通用 Outbox 的延迟投递模型；这是已知边界，不应宣称所有消息都具备完全相同的一致性保证。

## 单实例与共享资源

- 生产拓扑是“一台 2 核 1.87 GB 机器 + 一份共享 MySQL/Redis/MinIO”，后端**只能跑一个进程**。这条约束现在由 `SingleInstanceGuard` 兜住：启动时抢一把 30 秒租约（看门狗自动续期），抢不到直接抛异常退出，而不是让两份进程同时消费转码消息、各跑一遍定时任务。
- 单实例是刻意的边界，不是能力缺失：点赞限流器、本地列表缓存、热榜本地副本都是进程内状态，多实例会各算各的。真要多实例，这三处必须先换成 Redis 或一致性哈希。
- 连接预算是被共享方卡死的：MySQL `max_connections=120`，要分给 learningplatform，所以 videonest 的 Hikari 上限是 10、建连超时 800 ms。这决定了过载时的表现是**快速 503 而不是排队**，前端需要能处理 503。
- Redis 只给 48 MB，淘汰策略是 `volatile-lru`：带 TTL 的缓存可以被淘汰，无 TTL 的点赞计数不会被静默丢掉。内存打满时写入会报 OOM 而不是丢数据，这是有意的取舍。

## 点赞计数一致性

- 默认（`like.count.async=true`）点赞只做两件事：插入 `video_like` 唯一键 + Redis 原子增减。`video.like_count` 由后台任务每 5 秒按增量批量更新，接口路径不再持有 `video` 行锁。
- Redis 里的计数是**权威值**，数据库是最终一致的副本。因此：
  - 写缓存只能用 `SETNX`，不能用 `SET` 绝对值，否则会用滞后的数据库值吞掉增量。
  - 异步模式下点赞后不得回写计数绝对值，只更新“谁点过”的状态位。
- 失败补偿：刷库失败会把增量写回 Redis 并保留脏标记，下个周期重试；进程崩溃最多丢 5 秒增量（Redis 未落库的增量随 AOF 保留，除非 Redis 本身丢数据）。
- 每日 4:30 按 `video_like` 重算一次 `like_count` 并校正 Redis。对账能修掉计数漂移，但在途点赞可能被覆盖，这是已知取舍；`like.count.async=false` 可一键回到事务内直接更新。

## 测试边界

- 普通单元测试不依赖本机 MySQL、Redis 或 RabbitMQ。
- Testcontainers 测试会在 Docker 可用时启动 MySQL 8.4，验证 Flyway 能从空库迁移到当前版本。
- Docker 不可用时容器测试会明确标记为 skipped，不能把 skipped 当作迁移已经通过。
