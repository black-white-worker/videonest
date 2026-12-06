# 服务器本机压测报告 2026-12-06（异步点赞 + 连接收窄 + 基础设施改名后）

服务器 `101.201.208.223` 上直接用 loopback 打 `127.0.0.1:8080`，绕开公网 2.8 Mbps 上行。
本机只负责发压，harness 跑在服务器上的 `node:22-alpine` 容器里（`--network host`），
所以下面的数字是应用与 MySQL 的真实能力，不含公网带宽。

## 结论

| 项目 | 11-07 基线 | 本次 | 变化 |
|---|---|---|---|
| 读路径峰值（列表为主，混合场景） | 2025 QPS @64 并发，100% | **2643 QPS @64**，100% | +30% |
| 点赞 4 并发 | 42.77 QPS，p50 49.2 ms | **300.86 QPS**，p50 9.0 ms | 约 7 倍 |
| 点赞 8 并发 | **2.89 QPS，79.2% 成功，33 个 500** | **731.84 QPS，100% 成功，0 个 500** | 从"内存悬崖"变成线性扩展 |
| 点赞 16 并发 | 未打（会 OOM） | 860.69 QPS，100% | 首次拿到 16 并发数据 |
| 点赞计数一致性 | 事务内直改，天然一致 | 异步刷库后 `video.like_count` 与 `video_like` 条数逐条相等 | 一致 |
| 限流 | 无 | 4 个账号被压到 20 次/秒封顶，429 p95 ≈ 2 ms | 过载变快速失败 |

一句话：11-07 那次"8 并发点赞就 500"的根因（MySQL 288 MiB 配额下的内存悬崖 + 行锁串行）
已经被绕开，写入路径不再是瓶颈；读路径顺带涨了 30%。

## 环境与本次变更

- 机器：2 vCPU / 1.87 GB / swap 2 GB，40 GB 系统盘。
- 编排：`/opt/apps/infra`（原 `lp-infra`）+ `/opt/apps/videonest` + `/opt/apps/heart-pilot`。
- 后端配置（已生效，取自容器 env）：`DB_POOL_MAX_SIZE=10`、`DB_CONNECTION_TIMEOUT_MS=800`、
  `TOMCAT_MAX_THREADS=80`、`TOMCAT_ACCEPT_COUNT=40`、`TOMCAT_MAX_CONNECTIONS=400`、
  `APP_SINGLE_INSTANCE_ENABLED=true`、`LIKE_COUNT_ASYNC=true`、`LIKE_COUNT_FLUSH_DELAY_MS=5000`。
- 单实例租约已确认：启动日志 `已获取单实例租约 … leaseSeconds=30`，Redis 里
  `videonest:instance:lease` TTL 在 30 秒内滚动。
- 基础设施：MySQL 增加 `--innodb-log-buffer-size=16M`；Redis 淘汰策略 `allkeys-lru` → `volatile-lru`。

## 基础设施改名与清理

- 目录 `/opt/apps/lp-infra` → `/opt/apps/infra`；compose 项目 `lp-infra` → `infra`；
  共享网络 `lp-shared` → `infra-shared`（videonest、heart-pilot 的 compose 已同步）。
- 数据卷由 `lp-infra_*` 复制成 `infra_*`（MySQL 205M、PG 49M、Redis 64M、MinIO 3.0G）。
  旧卷仍保留，作为回滚底牌，确认稳定后可 `docker volume rm lp-infra_*` 释放 3.3 GB。
- 学习平台：容器 `lp-minio` / `lp-redis` / `lp-mysql` / `lp-minio-init`、三个
  `learningplatform-infra_*` 卷、`lp-app-lp-backend` / `lp-app-lp-frontend` /
  `learningplatform-backend-base:v2` 镜像、`lp-app_default` 与 `lp-shared` 网络全部删除。
  MySQL 里的 `learningplatform` 库**未删**（与 videonest 同实例，属历史数据，确认不要后可手动 drop）。
- 另外清掉历史迁移遗留的 `vn-infra_*`、`hp-infra_*` 卷（当前栈不引用）与 1.18 GB 构建缓存。
- 磁盘：清理前 22G/40G 已用、可用 140 MB 内存；清理后 21G/40G、`available` 379 MB。
- 数据校验：MySQL `videonest.video` 18 行、`video_like` 7 行；PG 230 张表；
  MinIO videonest 桶 108 个对象；详情页返回的视频地址 `HEAD 200`、`Range 206`。

## 读路径

混合读场景（热榜 25% / 列表 25% / 详情 20% / 评论 15% / 分类 15%），每档 20 秒，预热 5 秒。

| 并发 | QPS | p50 | p95 | p99 | 成功率 |
|---|---|---|---|---|---|
| 8 | 2166.19 | 3.12 ms | 7.98 ms | 13.06 ms | 100% |
| 16 | 2261.74 | 5.97 ms | 15.14 ms | 26.05 ms | 100% |
| 32 | 2477.91 | 11.28 ms | 26.13 ms | 41.24 ms | 100% |
| 64 | 2643.34 | 20.81 ms | 49.00 ms | 77.11 ms | 100% |

64 并发下单接口：热榜 661 QPS、列表 663 QPS、详情 525 QPS、评论 393 QPS、分类 400 QPS。
全部 200，没有 503，也没有连接池超时。

对比 11-07：列表峰值 2025 QPS @64、p95 49.31 ms。本次混合场景在同样 p95 下多出 30% 吞吐，
说明连接收窄（10 条 + 800 ms 快速失败）没有牺牲读能力 —— 读路径本来就不需要 16 条常驻连接。

## 点赞写路径

同一套 like-toggle 场景（POST/DELETE 交替，8 个视频、4 个账号）。
为了测容量，先把 `INTERACTION_RATE_LIMIT_PER_USER/GLOBAL` 临时调大，跑完已恢复默认（见下一节）。

| 并发 | QPS | p50 | p95 | p99 | 成功率 | 5xx |
|---|---|---|---|---|---|---|
| 4 | 300.86 | 9.02 ms | 35.97 ms | 63.33 ms | 100% | 0 |
| 8 | 731.84 | 7.93 ms | 29.58 ms | 58.29 ms | 100% | 0 |
| 16 | 860.69 | 14.69 ms | 44.57 ms | 75.29 ms | 100% | 0 |

11-07 的 8 并发是 2.89 QPS / 79.2% / 33 个 500；这次 8 并发 731 QPS、零失败。
8→16 并发只涨 18%，是因为 4 个账号轮流在同一批视频上点赞/取消，`video_like` 唯一键与
DELETE 的行锁开始串行，不是内存问题（MySQL 内存峰值 183 MiB / 288 MiB，无 OOMKilled）。

一致性抽查（压测停止 5 秒后，等一个刷库周期）：

| video id | video.like_count | video_like 实际条数 |
|---|---|---|
| 4 | 4 | 4 |
| 5 | 1 | 1 |
| 6 | 4 | 4 |
| 7 | 0 | 0 |
| 8 | 4 | 4 |
| 9 | 0 | 0 |
| 10 | 4 | 4 |
| 11 | 0 | 0 |

脏集合 `videonest:video:like:dirty` 为 0，Gauge `videonest_video_like_dirty_size` 为 0，
说明增量已经全部落库，没有积压。

## 限流验证

默认阈值（每用户 5 次/秒、全局 200 次/秒）下，4 个账号的理论上限就是 20 次/秒：

| 并发 | 总请求 QPS | 200 | 429 | 429 的 p95 |
|---|---|---|---|---|
| 2 | 2015.28 | 300（20/s × 15s） | 29930 | 1.91 ms |
| 4 | 3279.69 | 300 | 48900 | 1.90 ms |
| 8 | 4077.44 | 300 | 60866 | 3.34 ms |

结论是限流按设计工作：超出的请求在 2 ms 内拿到 429 + `Retry-After: 1`，
而不是堆在连接池前等 800 ms 超时。压测结束后已把临时覆盖删掉并重建容器，
复测 2 并发 8 秒：200 有 164 个、429 有 3456 个，确认恢复默认阈值。

## 内存与 OOM 观察

改造前（21:45，清理学习平台之前）宿主机 `available` 只剩 140 MB，内核日志里有一次
`global_oom`，被杀的是容器里的 java 进程（`anon-rss` 约 419 MB），`vn-backend`
累计重启 2 次。这与 11-07 的结论一致：2 核 1.87 GB 上多跑一套学习平台就是压死骆驼的最后一根稻草。

清理后 `available` 379 MB，压测全程 `vn-backend` 常驻 352 MiB / 640 MiB、
`infra-mysql` 183 MiB / 288 MiB，两个容器 `OOMKilled=false`、`RestartCount` 没有增长。

## 已知边界

- 点赞 16 并发以上的拐点没有继续摸：4 个账号在同一批视频上反复点赞/取消，唯一键竞争会
  主导结果，再加并发测到的是行锁而不是系统容量。要测更高吞吐需要更多账号 + 更多视频。
- 计数是最终一致：压测停止后 5 秒内接口可能读到旧值。对账任务每天 4:30 跑一次，
  在途点赞可能被覆盖，这是已知取舍。
- Maven/npm 等构建镜像（约 4 GB）没有清：服务器是产物模式部署，但 `videonest-backend-base:latest`
  仍被 `redeploy.sh` 当作基础镜像使用，`docker image prune -a` 会把它一起删掉，所以只做了定向清理。
- 旧卷 `lp-infra_*`（3.3 GB）保留作回滚，确认新卷稳定后再删。

## 复现方式

```bash
# 服务器上
mkdir -p /root/bench && cd /root/bench
# 上传 bench.js / bootstrap.js / refresh.js / scenarios.json
docker run --rm --network host -v /root/bench:/bench -w /bench node:22-alpine \
  node bootstrap.js tokens.json bench http://127.0.0.1:8080 /api/auth/register /api/auth/login
docker run --rm --network host -v /root/bench:/bench -w /bench node:22-alpine \
  node bench.js --config=/bench/scenarios.json --out=/bench/raw --label=read \
  --suite=read --secs=20 --ladder=8,16,32,64 --warmup-secs=5
```

原始数据在 [performance-results/2026-12-06-server/raw](performance-results/2026-12-06-server/raw)。
