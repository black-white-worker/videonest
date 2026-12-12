# VideoNest

**在线体验**：<http://101.201.208.223:8082>

[![Java](https://img.shields.io/badge/Java-21-orange)]()
[![Spring Boot](https://img.shields.io/badge/Spring%20Boot-4.1-green)]()
[![Vue](https://img.shields.io/badge/Vue-3.x-42b883)]()
[![TypeScript](https://img.shields.io/badge/TypeScript-5.x-3178c6)]()
[![MySQL](https://img.shields.io/badge/MySQL-8.4-blue)]()
[![Redis](https://img.shields.io/badge/Redis-7.4-red)]()
[![RabbitMQ](https://img.shields.io/badge/RabbitMQ-4.2-ff6600)]()
[![MinIO](https://img.shields.io/badge/MinIO-object%20storage-yellow)]()
[![Docker](https://img.shields.io/badge/Docker%20Compose-ready-2496ed)]()
[![PRs Welcome](https://img.shields.io/badge/PRs-welcome-brightgreen)]()

> 一个面向学习、作品展示与小型社区的全栈视频平台：从上传、转码、审核到播放、互动、资源治理的完整闭环。

VideoNest 以 **Vue 3 + Spring Boot** 为核心，采用模块化单体架构，覆盖视频从上传、转码、审核到发布、播放、互动和资源清理的完整生命周期。首页提供轮换视觉横幅、关键词搜索、分区筛选和热门内容流；创作者与管理员分别在个人中心和管理后台完成后续操作。

后端的 HTTP 状态码、JWT 撤销、认证限流、Flyway 与 Transactional Outbox 设计边界见 [后端可靠性设计](docs/backend-reliability-design.md)。

## 目录

- 概览：[界面预览](#界面预览)｜[亮点](#亮点)｜[架构](#架构)｜[功能一览](#功能一览)｜[页面与角色](#页面与角色)
- 上手：[技术栈](#技术栈)｜[快速开始](#快速开始)｜[服务地址](#服务地址)｜[本地开发](#本地开发)｜[常用命令](#常用命令)
- 深入：[API 模块](#api-模块)｜[配置说明](#配置说明)｜[性能验证](#性能验证)｜[项目结构](#项目结构)
- 参考：[技术文档](#技术文档)｜[当前边界](#当前边界)｜[安全提示](#安全提示)

## 界面预览

![VideoNest 首页](docs/images/home.jpg)

![VideoNest 投稿发布页](docs/images/upload.jpg)

![VideoNest 视频详情页](docs/images/video-detail.jpg)

## 亮点

- 完整视频链路：上传原视频、RabbitMQ 异步转码（FFmpeg 单线程 veryfast、nice 降优先级）、审核发布、多清晰度播放与延迟清理，封面支持选填。
- 多级缓存读路径：视频列表 Caffeine 本地缓存 + 版本号失效 + 分片锁防击穿、SWR 异步刷新、Redis ZSet 热榜与本地短缓存、播放量 Redis 原子累计与 MySQL 批量回写、MinIO 直连播放。
- 可靠异步任务：Transactional Outbox 事务发件箱、发布确认、消费重试、死信队列、事件幂等、可续期 Redis 锁（看门狗自动续期）、转码卡死兜底扫描与人工重投。
- 过载保护与降级：Nginx 层 API 限流（1000 r/s 快速失败）、XFF 伪造防护、数据库事务开启失败时返回 503 降级、内存闸门阈值自动检测与友好提示。
- 社区与管理：注册登录、JWT 鉴权与撤销、认证限流、点赞收藏（唯一键幂等）、点赞 Redis 异步计数 + 定时对账、嵌套评论与回复、关注通知、视频二维码/链接/QQ 分享、管理员用户管理与密码重置、死信与内容审核后台。
- 创作者效率：创作者状态统计（单条聚合查询替代四次 COUNT）、稿件管理、回收站与延迟清理、未投稿文件定时清理。
- 资源治理：上传后未投稿文件定时清理、回收站延迟清理、MinIO staging 前缀生命周期过期。
- 一键运行：Docker Compose 编排前端、后端、MySQL、Redis、RabbitMQ、MinIO 与 Nginx，支持 CDN 加速域名配置。

## 架构

```mermaid
flowchart LR
    U["浏览器"] --> N["Nginx / Vue 3"]
    N --> B["Spring Boot API"]
    B --> DB["MySQL"]
    B --> R["Redis"]
    B --> MQ["RabbitMQ"]
    B --> O["MinIO"]
    MQ --> W["转码、通知、延迟任务消费者"]
    W --> F["FFmpeg"]
    W --> DB
    W --> R
    W --> O
    U -->|"临时签名 URL"| O
```

项目采用模块化单体：认证、视频、上传、互动、关注、通知、管理等模块运行在一个 Spring Boot 应用中；转码和通知通过消息队列解耦。读路径采用 Caffeine 本地缓存 + Redis 分布式缓存的多级结构，热榜与视频列表均支持异步刷新（SWR），通过版本号失效 + 分片锁防止缓存击穿；点赞计数走 Redis 增量 + 批量落库 + 每日对账，接口路径不再争抢视频行锁；启动时抢 Redis 单实例租约，防止双进程同时消费转码。异步任务通过 Transactional Outbox 保证事件不丢，可续期 Redis 锁防止并发转码，卡死兜底扫描器自动重投长时间未动的任务。Nginx 层实现 API 请求限流与过载快速失败，配合 XFF 伪造防护与事务失败 503 降级，形成多层级的稳定性保护。这个形态便于本地部署，也为后续拆分独立 Worker 留出空间。

## 功能一览

| 模块 | 能力 |
|---|---|
| 用户与认证 | 注册、登录、JWT 鉴权与撤销、认证限流、XFF 伪造防护、普通用户/管理员权限、个人主页、密码重置申请 |
| 视频发现 | 首页推荐轮播、热门榜、分类筛选、关键词搜索、分页列表、缓存版本号失效与分片锁防击穿 |
| 投稿与播放 | 封面选填上传、480P/720P 多清晰度转码（FFmpeg 单线程 veryfast，nice 降优先级）、自动截帧、Thumbnailator 封面处理、清晰度切换、MinIO 直连播放（支持 CDN 域名）。新投稿不再生成 1080P：2 核机器上第三档转码只增加 CPU 与磁盘开销，公网 2.8 Mbps 也放不出 1080P 的码率；历史 1080P 文件保留可直接播放，不影响旧链接 |
| 审核与创作 | 投稿状态、审核通过/驳回、创作者视频管理、状态统计（单条聚合查询）、回收站与延迟清理、未投稿文件定时清理 |
| 社区互动 | 点赞、收藏（唯一键幂等）、嵌套评论与回复、关注、粉丝列表。点赞计数默认走 Redis 增量 + 每 5 秒批量落库，接口路径不再 `UPDATE video` 抢行锁；每日凌晨按点赞表对账一次，可关开关回退到事务内直接更新 |
| 通知与运维 | 互动通知、未读数、管理员用户管理与密码重置、死信查看/忽略/重投、评论与视频管理；启动时抢 Redis 单实例租约，占不到就退出，防止双进程同时消费转码 |
| 过载保护 | Nginx 层 API 限流、点赞/收藏单机限流（默认每用户 5 次/秒、全局 200 次/秒）、事务开启失败 503 降级、Tomcat 线程池与连接池按共享 MySQL 收窄（10 连接 / 80 线程 / 800ms 建连超时） |

视频状态流转：

```text
上传 → PROCESSING → PENDING → PUBLISHED
                  ├→ PROCESS_FAILED
                  └→ REJECTED
```

## 页面与角色

| 页面 | 当前体验 |
|---|---|
| 首页 | 轮换视觉横幅、搜索、分区筛选、推荐列表与热门榜单；热门榜支持分页浏览。 |
| 视频详情 | 多清晰度播放（以转码结果为准）、播放参数展示、点赞、收藏、关注、嵌套评论与回复，以及二维码、QQ、QQ 空间、系统和链接分享。 |
| 创作与个人中心 | 预签名直传、视频投稿、转码/审核状态、稿件编辑与删除；查看点赞、收藏、关注/粉丝，并可申请密码重置。 |
| 消息与管理 | 登录用户可查看未读互动通知；管理员可审核投稿、管理评论和回收站、处理死信、查看用户及处理密码重置申请。 |

前端路由会将需要登录的页面重定向到登录页。管理操作还由后端权限校验保护，不能仅依赖前端入口隐藏。

## 技术栈

| 层级 | 技术 |
|---|---|
| 前端 | Vue 3、TypeScript、Vite、Vue Router、Axios、Element Plus |
| 后端 | Java 21、Spring Boot 4、Spring Security、JWT、MyBatis-Plus、HikariCP、Caffeine、Flyway |
| 数据与缓存 | MySQL 8.4、Redis 7.4、Lua、Redis ZSet、Redis Pipeline |
| 异步与存储 | RabbitMQ、MinIO、FFmpeg、Thumbnailator |
| 部署 | Docker Compose、Nginx、Maven、npm |

## 快速开始

### 前置条件

推荐通过 Docker Compose 启动全部服务：

- Docker Desktop / Docker Engine 与 Docker Compose v2
- 至少 4 GB 可用内存；首次启动需能够下载镜像

本地源码开发还需要 JDK 21、Node.js 20+、Maven 3.9+ 和 FFmpeg。

### 1. 配置环境变量

```powershell
Copy-Item deploy/server.env.example .env
```

仓库的环境变量模板位于 [`deploy/server.env.example`](deploy/server.env.example)，不在根目录提交 `.env.example`。编辑复制得到的 `.env`，替换所有示例密码和 `JWT_SECRET`；本地首次运行可保留其中的本机地址设置。不要提交包含真实密钥的 `.env`。

### 2. 启动服务

```powershell
docker compose up -d --build
docker compose ps
```

如果不希望 MySQL 暴露到宿主机端口（例如纯容器内压测、或避免与本地 MySQL 冲突），使用本项目提供的覆盖配置。它只移除 MySQL 的宿主机端口映射，容器间连接不受影响：

```powershell
docker compose -f docker-compose.yml -f docker-compose.benchmark.yml up -d --build
```

停止服务：

```powershell
docker compose down
```

### 部署到服务器（产物模式）

本机编译、服务器只复制产物。为什么之前的构建慢、改造前后的实测数据见 [docs/build-speed.md](docs/build-speed.md)。

```powershell
.\deploy.cmd
```

做的事：本机 `mvn package`（默认跳过测试）+ `npm run build` → 打包上传约 80MB → 服务器执行
`deploy/server/redeploy.sh`：确保 `videonest-backend-base:latest`（JRE + ffmpeg，只建一次）→
只 COPY jar/dist 生成两个镜像（约 1 秒）→ 重启 → 等健康检查。

常用参数（`deploy.cmd` 会把参数原样传给 `scripts/deploy.ps1`）：

```powershell
.\deploy.cmd -SkipBuild                     # 产物没变，只上传/重建
.\deploy.cmd -SkipUpload                    # 不重传，用服务器上已有产物重建
.\deploy.cmd -RunTests                      # 部署前跑后端测试（需要本机 Docker）
.\deploy.cmd -PublicSiteUrl "http://101.201.208.223:8082"
.\deploy.cmd -Server 1.2.3.4 -RemoteUser root -RemoteDir /opt/apps/videonest -IdentityFile C:\keys\server.pem
```

默认部署到 `101.201.208.223` 的 `/opt/apps/videonest`，线上入口为 <http://101.201.208.223:8082>。`.env.prod` 需自行准备（脚本不会上传它）。
如果必须在服务器上全量源码编译，叠加 `docker-compose.source.yml`，详见 [deploy/README-server.md](deploy/README-server.md)。

当前部署边界（都是实测，不是估算）：

- 重启不是秒级：`docker compose up -d` 到健康检查通过约 45–90 秒（JVM 冷启动 + Flyway 校验 + 首次访问预热）。`healthcheck.start_period` 是 60 秒、`retries` 20 次，所以部署脚本不会误判失败，但期间请求会 502。
- 单实例是硬约束：`APP_SINGLE_INSTANCE_ENABLED=true` 时第二个后端会在启动阶段抢租约失败并退出。进程被 `kill -9` 时租约最长残留 30 秒，这期间重启的容器会反复重启等待，属预期行为，不是崩溃循环。
- 新投稿最高 720P。历史 1080P 文件与数据库列都保留，详情接口不再返回这两列，前端也没有 1080P 选项。


### 服务地址

线上实例：<http://101.201.208.223:8082>。前端 nginx 是页面与接口的统一入口，`/api` 反代到 `vn-backend:8080`；视频与封面通过 MinIO 预签名 URL 直接访问。

本机 Docker Compose 默认端口：

| 服务 | 地址 |
|---|---|
| 本地 VideoNest | `http://127.0.0.1` |
| 后端 API | `http://127.0.0.1:8080` |
| RabbitMQ 管理台 | `http://127.0.0.1:15672` |
| MinIO API / 管理台 | `http://127.0.0.1:9010` / `http://127.0.0.1:9011` |
| MySQL / Redis | `127.0.0.1:3307` / `127.0.0.1:6380` |

使用 `docker-compose.benchmark.yml` 覆盖配置时，MySQL 仅在 Docker 网络内可访问，不会监听宿主机端口。

首次启动后，后端会通过 Flyway 自动执行 `backend/src/main/resources/db/migration` 中的版本化迁移。一键部署会在迁移前备份数据库，并对历史迁移异常做兼容性检查；生产部署前仍建议自行确认备份可用。

## 本地开发

三种循环都收在 `scripts/local.ps1` 里（根目录 `local.cmd` 是薄包装），详见 [docs/local-dev.md](docs/local-dev.md)：

```powershell
.\local.cmd                          # 本地部署：jar+dist→镜像→容器，http://127.0.0.1:8082
.\local.cmd dev                      # 起中间件 + 后端 8080 + vite 5173（改代码即时生效）
.\local.cmd infra                    # 只起中间件，后端放 IDE 里跑
```

`-Action dev` 会新开两个窗口执行下面的手动步骤；也可以自己来：

先启动基础设施：

```powershell
docker compose up -d mysql redis rabbitmq minio minio-init
```

启动后端：

```powershell
cd backend
mvn spring-boot:run
```

启动前端：

```powershell
cd frontend
npm install
npm run dev
```

开发前端默认监听 `http://127.0.0.1:5173`，并将 `/api` 代理到后端。

> 登录态说明：access token 只存在内存里，刷新后由 HttpOnly 的 refresh Cookie 换回，
> localStorage 里没有 `token` 键。页面判断是否登录请统一用 `utils/auth.ts` 的
> `isAuthenticated()` / `isAdmin()`（或 `utils/session-guard.ts` 的 `requireLogin` / `requireAdmin`），
> 受保护路由由 `router/guard.ts` 依据 `meta.requiresAuth` / `meta.requiresAdmin` 统一拦截。

## 常用命令

```powershell
# 后端测试与打包
cd backend
mvn test
mvn package

# 前端构建
cd ../frontend
npm run build

# 前端单元测试（vitest：会话守卫、路由权限、消息中心 / 管理后台回归用例）
npm test

# 构建全部容器镜像
cd ..
docker compose build
```

## API 模块

| 模块 | 接口前缀 | 示例能力 |
|---|---|---|
| 认证 | `/api/auth` | 注册、登录、密码重置申请 |
| 视频与分类 | `/api/videos`、`/api/categories` | 列表、详情、热门榜、分类 |
| 互动与评论 | `/api/videos/{videoId}`、`/api/videos/{videoId}/comments` | 点赞、收藏、嵌套评论、回复 |
| 上传与创作 | `/api/files`、`/api/creator` | 文件上传、投稿、创作者视频 |
| 用户关系与通知 | `/api/users`、`/api/notifications` | 关注、粉丝、通知、未读数 |
| 管理后台 | `/api/admin/videos`、`/api/admin/comments`、`/api/admin/dead-letters`、`/api/admin/users` | 审核、回收站、评论与死信管理、用户管理与密码重置 |

所有接口统一返回 `ApiResponse`。需登录的接口通过 `Authorization: Bearer <token>` 传递 JWT。

## 配置说明

完整模板见 [`deploy/server.env.example`](deploy/server.env.example)。常用变量如下：

| 分类 | 变量 |
|---|---|
| MySQL | `DB_NAME`、`DB_USERNAME`、`DB_PASSWORD`、`MYSQL_ROOT_PASSWORD`、`DB_POOL_MAX_SIZE`、`DB_POOL_MIN_IDLE` |
| Redis | `REDIS_USERNAME`、`REDIS_PASSWORD`、`REDIS_POOL_MAX_ACTIVE`、`REDIS_POOL_MAX_IDLE`、`REDIS_POOL_MIN_IDLE` |
| RabbitMQ | `RABBITMQ_USERNAME`、`RABBITMQ_PASSWORD` |
| MinIO | `MINIO_ACCESS_KEY`、`MINIO_SECRET_KEY`、`MINIO_BUCKET`、`MINIO_ENDPOINT`、`MINIO_PUBLIC_ENDPOINT`、`MINIO_CDN_ENDPOINT`、`MINIO_PUBLIC_READ_PREFIXES` |
| 缓存 | `HOT_RANK_REFRESH_INTERVAL_MS`、`HOT_RANK_LOCAL_CACHE_MILLISECONDS`、`VIDEO_LIST_CACHE_TTL_SECONDS`、`VIDEO_LIST_CACHE_LOCAL_MAX_SIZE`、`VIDEO_LIST_CACHE_LOCAL_SOFT_TTL_SECONDS`、`COMMENT_LIST_CACHE_TTL_SECONDS` |
| 安全 | `JWT_SECRET`、`ANTIVIRUS_COMMAND`、`ANTIVIRUS_REQUIRED`、`UPLOAD_SCAN_TIMEOUT_SECONDS` |
| 视频处理 | `VIDEO_PROCESS_CONSUMER_CONCURRENCY`、`FFPROBE_PATH`、`VIDEO_VIEW_DEDUP_WINDOW_SECONDS` |
| 业务规则 | `VIDEO_REVIEW_TIMEOUT_MILLISECONDS`、`RESOURCE_RETENTION_DAYS`、`ANONYMOUS_VIEW_LIMIT_PER_MINUTE` |
| 服务器 | `HTTP_PORT`、`TOMCAT_MAX_THREADS`、`TOMCAT_MIN_SPARE_THREADS` |

生产环境应配置强密码、HTTPS、对象存储与 RabbitMQ/MySQL 的网络访问限制、上传病毒扫描、限流、日志脱敏及备份策略。

## 性能验证

项目附带可复现的只读并发压测脚本：

```powershell
# 完整套件：约 7 分钟
node scripts/run-performance-suite.js

# 快速回归：约 100 秒
node scripts/run-performance-suite.js --quick
```

完整套件覆盖首页、热门视频、视频列表、分类、评论和 100/200/400 并发混合流量。它先进行健康预检，再生成 Markdown 报告和原始 JSON；不会调用写接口。

### 服务器本机压测（loopback，2026-12-06，异步点赞改造后）

发压位置同为服务器本机 loopback，资源档与 11-07 一致（2 核 1.87 GB）。本轮在异步点赞计数、连接线程收窄、基础设施改名与清理后复测。

| 场景 | 结果 |
|---|---|
| 混合读 64 并发 | 2643 QPS，100% 成功，P95 49 ms |
| 点赞 4 并发 | 301 QPS，100% 成功 |
| 点赞 8 并发 | 732 QPS，100% 成功（11-07 同档为 2.89 QPS、79.2%） |
| 点赞 16 并发 | 861 QPS，100% 成功 |
| 默认限流 | 4 账号被压到 20 次/秒封顶，429 P95 约 2 ms |
| 点赞一致性 | 压测停止后 `video.like_count` 与 `video_like` 实际条数逐条相等 |

**核心结论**：读路径 2643 QPS（较 11-07 的 2025 提升约 30%）；点赞写路径从 8 并发 2.89 QPS、79.2% 成功提升到 732 QPS、零失败，不再触发共享 MySQL 的内存悬崖。完整报告见 [服务器压测报告 2026-12-06](docs/performance-test-2026-12-06-server.md)。

### 服务器本机压测（loopback，2026-11-07，改造前基线）

发压位置为服务器本机 loopback（非公网），资源档为当前 idle 生产档（2 核 1.87 GB，三套 demo 共用一套 infra）。

| 场景 | 结果 |
|---|---|
| 视频列表（64 并发） | 2025 QPS，100% 成功 |
| 热门视频（128 并发） | 2077 QPS，100% 成功 |
| 视频列表拐点 | 128 并发（1542 QPS）；192 并发开始崩塌 |
| 点赞写入（4 并发） | 42.8 QPS，p50 49 ms，100% 成功；8 并发出现 MySQL 连接失败 |
| 业务限流 | 匿名播放恰好 30 次后全部 429；评论恰好 20 次后全部 429 |
| 失效模式 | 列表路径全程零 5xx，失败全是客户端超时 → Tomcat 排队而非快速失败 |

**核心结论**：缓存命中路径能扛到 ~2000 QPS，但当时任何写入压力在 8 并发左右就会把共享 MySQL 推到内存悬崖；瓶颈是主机内存（可用常年 95–215 MB），不是 SQL、不是索引。该内存悬崖已在 12-06 的异步点赞改造与基础设施清理后消除（见上方 12-06 结果）。

### 公网压测（2026-11-09）

发压位置为本地客户端（青岛）直连公网入口，测试真实公网链路下的表现。

| 接口 | QPS 峰值 | 带宽占用 |
|---|---|---|
| 视频列表 | 80–94 QPS | ~340 KB/s |
| 热榜 | 91–115 QPS | ~360 KB/s |
| 视频详情 | 293 QPS | ~220 KB/s |
| 分类列表 | 352 QPS | ~260 KB/s |

**公网上行带宽约 360 KB/s（~2.8 Mbps）**，列表和热榜的 QPS 已完全被带宽卡住。经 Nginx gzip 后响应缩小 80–90%，实际生产吞吐会更高。视频详情和分类列表因响应体小，QPS 远高于带宽上限对应的理论值。

### 历史压测记录

- 2026-09-04 只读压测（经 Nginx 入口，旧服务器）：热门视频 100 并发 319 QPS、P99 777 ms；视频列表 100 并发 107 QPS、P99 6041 ms。该次 QPS 受公网带宽与旧服务器制约，已被 11 月 loopback 测试推翻"MySQL 查询天花板"的旧归因。
- 更早的本机 Docker 热缓存基线见 [压测报告 2026-08-02](docs/performance-test-2026-08-02.md)。

以上结果仅代表对应测试环境，不构成生产容量承诺；生产评估应使用独立发压机、接近生产的数据规模以及 10～30 分钟以上的读写混合流量。

### 写链路压测资产

`benchmark/` 保存 JMeter 5.6.3 测试计划，覆盖注册、登录、热门榜、上传预签名、上传完成回调和投稿发布。其中写接口会创建或读取测试数据，必须只在隔离环境执行；仓库提供的 `docker-compose.test.yml` 会切换到测试 MySQL 库、Redis DB、RabbitMQ vhost 与 MinIO bucket，并关闭认证限流以便测量服务自身吞吐。不要将该配置用于公网或生产环境。

当前认证密码编码器使用 BCrypt cost 8（`2^8` 轮）以降低注册、登录的 CPU 压力。若用于真实生产账号，应结合机器规格、攻击面、限流和延迟目标重新评估该成本，而非把压测配置直接视为安全基线。

## 项目结构

```text
videonest/
├─ backend/                     # Spring Boot 后端
│  ├─ src/main/java/com/videonest/
│  │  ├─ module/                # 业务模块：auth、video、category、upload、interaction、follow、notification、user
│  │  ├─ infrastructure/        # 基础设施层：mq、oss、outbox、redis
│  │  ├─ common/                # 公共：api 响应、全局异常处理
│  │  ├─ config/                # 配置类
│  │  └─ security/              # 安全：JWT、权限校验
│  ├─ src/main/resources/        # 配置、MyBatis Mapper 与 Flyway 迁移脚本（V1–V11）
│  └─ src/test/                 # 自动化测试
├─ frontend/                    # Vue 3 前端与 Nginx 配置
├─ deploy/                      # 独立基础设施部署文件与环境变量模板
│  ├─ server.env.example        # 环境变量模板（复制为根目录 .env）
│  └─ server/                   # 服务器部署脚本、nginx.conf、redeploy.sh
├─ benchmark/                   # JMeter 写链路压测计划
├─ docs/                        # 截图、压测报告、可靠性设计文档
│  ├─ performance-results/      # 原始压测数据（CSV/JSON/脚本）
│  └─ images/                   # README 截图
├─ scripts/                     # 可复现压测脚本、部署脚本与本地启动脚本
│  └─ local.ps1                 # 本地三模式开发脚本（部署/开发/纯中间件）
├─ sql/                         # 初始化与增量 SQL
├─ docker-compose.yml           # 完整服务编排
├─ docker-compose.benchmark.yml # 本机端口冲突覆盖配置
├─ docker-compose.jar.yml        # 服务器仅复制产物的覆盖配置
├─ docker-compose.server.yml    # 生产服务器完整编排（含内存限制）
└─ docker-compose.test.yml      # 隔离环境写链路压测配置
```

## 技术文档

| 文档 | 说明 |
|---|---|
| [后端可靠性设计](docs/backend-reliability-design.md) | HTTP 状态码、JWT 撤销、认证限流、Flyway、Transactional Outbox |
| [数据库查询并发优化评审](docs/database-query-concurrency-review-2026-11-06.md) | 缓存失效模式、分片锁、索引优化、连接池配比与落地改动 |
| [服务器本机压测报告 2026-11-07](docs/performance-test-2026-11-07.md) | loopback 全接口压测、内存瓶颈定位、写入极限与安全测试 |
| [公网压测报告 2026-11-09](docs/performance-test-2026-11-09-public.md) | 公网带宽实测、各接口 QPS 与 gzip 优化空间 |
| [工程加固记录 2026-08-02](docs/engineering-hardening-2026-08-02.md) | 上线前的工程化治理项 |
| [性能监控方案](docs/performance-monitoring.md) | 监控指标与采集方式 |
| [2026-12 压测与上线验证方案](docs/performance-test-plan-2026-12.md) | 异步点赞、连接收窄、单实例租约、Redis 淘汰策略的验证口径与阈值 |
| [服务器压测报告 2026-12-06](docs/performance-test-2026-12-06-server.md) | 改造后 loopback 实测：读 2643 QPS、点赞 8 并发 731 QPS 零失败、限流与一致性核对 |
| [构建速度优化](docs/build-speed.md) | 产物模式部署改造与实测对比 |

## 当前边界

- 当前为单实例模块化单体，未提供服务级高可用。
- 转码会受单机 CPU、内存和 FFmpeg 并发限制；大量投稿会在队列中排队。
- 小规格服务器（2 核 1.87 GB）下，读路径 loopback 约 2600 QPS，点赞写路径异步化后约 700 QPS（8 并发）；读写与转码共用同一台机器时仍会互相争抢 CPU 与内存，生产容量需用独立发压机与生产数据规模另行验证。
- 标题搜索为 MySQL 模糊匹配；大规模全文检索可接入 Elasticsearch。
- 播放与封面可通过 `MINIO_CDN_ENDPOINT` 指向 CDN 加速域名（上行直传仍走 `MINIO_PUBLIC_ENDPOINT`）；未配置时保持源站直连，受单机公网出口带宽限制（实测约 2.8 Mbps）。
- 写接口、登录与上传/转码需要在隔离环境中独立进行容量与故障恢复测试。

## 安全提示

- 不要提交 `.env`、真实密码、JWT 密钥或 MinIO 密钥。
- 生产环境必须替换所有示例凭据，并限制数据库、消息队列和对象存储的公网访问。
- 上传接口应启用病毒扫描；公网部署应启用 HTTPS、限流、CORS 白名单与审计日志。
- Nginx 层已配置 API 请求限流（1000 r/s 快速失败）与 XFF 伪造防护，防止认证限流被伪造 IP 绕过。
- 数据库事务开启失败时自动返回 503 降级，避免请求在线程队列中排队到客户端超时。
