# 2026-12 改造后的压测与上线验证方案

这份方案只验证本轮改动（P0–P3）是否真的把问题挪走了，不重复 11-07 / 11-15 的容量摸底。
基线数据取自 [performance-test-2026-11-07.md](performance-test-2026-11-07.md) 与
[performance-test-2026-11-15-local.md](performance-test-2026-11-15-local.md)，对比阈值都写在同一张表里。

## 一、先说结论性的预期

改动的目标不是提高点赞 QPS 的数字，而是把三种失败模式换掉：

| 失败模式（改造前） | 改造后的预期 |
|---|---|
| 8 并发点赞时 MySQL memcg OOM，建连失败，33 个 500 | 点赞不碰 `video` 行锁，写放大从 4 次 DB 往返降到 1 次 insert + Redis，8 并发不再触碰内存悬崖 |
| 过载时请求堆在连接池前等 2 秒，前端只看到超时 | `DB_CONNECTION_TIMEOUT_MS=800` + 限流 429，快速失败，错误可见 |
| 转码 2 线程 medium 抢满 CPU，接口长尾 | 单线程 veryfast + nice 19，CPU 让位给在线请求，代价是转码变慢（可接受，异步链路） |

## 二、环境与前置

- 目标机：`101.201.208.223`（2 核 1.87 GB，swap 约 2 GB），编排用 `docker-compose.server.yml`，压测叠层 `docker-compose.bench.yml`。
- 压测发起端在本机，**不要**在服务器上跑 harness —— 2 核机器上 Node 自己就会抢 CPU，测出来的是 harness 的瓶颈。
- 前置检查（每次开压前执行一遍，否则数据不可比）：

```bash
docker stats --no-stream            # 确认 vn-backend 常驻 < 400 MiB，MySQL < 288 MiB
free -m                             # swap 使用量记下来，压完再对比
docker exec infra-mysql mysql -uroot -p -e "SHOW GLOBAL STATUS LIKE 'Threads_connected'"
```

- 每个场景开压前清一次热缓存，否则第一档并发测的是缓存预热：

```bash
docker exec infra-redis redis-cli -a "$REDIS_PASSWORD" -n 1 FLUSHDB
```

## 三、P1 验证：点赞/收藏链路

用现成 harness 的 `like-toggle` 场景（`docs/performance-results/2026-11-15-local/harness/`），
它已经在 POST/DELETE 之间交替，正好压到点赞与取消两条路径。

```bash
node bench.js --config=scenarios.json --out=raw --label=like-async \
  --suite=write --scenario=like-toggle --secs=30 --ladder=4,8,16,32 --tokens=tokens.json
```

判读标准：

- 4 并发：QPS 不低于改造前的 42.8，p95 不高于 329 ms。低于这个说明异步化引入了额外往返，先查 Redis 而不是查 MySQL。
- 8 并发：**不允许出现 500**。改造前这一档是 79.2% 成功、33 个 500。出现 500 先看 `docker inspect infra-mysql` 的 OOMKilled 与 `videonest.interaction.rate_limit{result="rejected"}`。
- 16 并发：允许出现 429（限流生效），但不允许出现 500。429 比例本身就是“限流阈值是否合理”的证据：如果 16 并发下 429 超过 20%，说明 `per-user-per-second=5` 对真实连点偏紧，需要上调；如果 429 为 0 而 QPS 掉到个位数，说明瓶颈已经转移到别处（此时看 Tomcat 排队数而不是 MySQL）。
- 一致性抽查：压测结束后等 10 秒（一个刷库周期 + 余量），比对

```sql
SELECT id, like_count FROM video WHERE id IN (14,16,17,23);
```

与点赞表实际条数是否一致：

```sql
SELECT video_id, COUNT(*) FROM video_like WHERE video_id IN (14,16,17,23) GROUP BY video_id;
```

不一致就说明刷库任务有丢失，查 `videonest.video.like.dirty.size` 是否长期不归零。

## 四、P0/P1 验证：连接与线程收窄后的读路径

```bash
node bench.js --config=scenarios.json --out=raw --label=read-narrow \
  --suite=read --secs=20 --ladder=16,32,64
```

判读标准：

- 32 并发：QPS 不低于 11-15 本机基线的 3145 的 70%（约 2200），p99 不高于 1.5 s。
- 64 并发：允许 QPS 低于 32 并发（闭式并发下的排队现象），但 **5xx 必须为 0**。Tomcat 线程 80、accept-count 40、max-connections 400 的组合下，超出部分应该在 Nginx 层被限流或在内核队列等待，而不是打到应用里 OOM。
- 关键反证：如果 64 并发出现 503 且日志里是 `Connection is not available, request timed out after 800ms`，说明 10 条连接对当前读路径不够，优先查慢查询而不是直接加连接（MySQL 侧没有余量）。

## 五、P0 验证：单实例租约

这条不能靠压测，靠手动演练，两次就够：

1. 正常启动，确认日志出现 `已获取单实例租约`，且 `redis-cli -n 1 GET videonest:instance:lease` 有值、TTL 在 30 秒内滚动。
2. 在容器运行时手动再起一份后端进程（直接 `docker run` 同镜像、同环境变量），确认第二份**启动失败退出**，日志是 `单实例租约已被占用`，而不是两份都在跑。
3. `docker kill -9` 当前容器，立刻重启，确认新容器在 30 秒内反复重启、30 秒后启动成功 —— 这是预期行为，不是崩溃循环，验收时不要误判。

## 六、P2 验证：Redis 淘汰策略

改成 `volatile-lru` 之后，需要确认两件事：

- 带 TTL 的键还能被淘汰：压列表接口把 48 MB 打满，观察 `redis-cli INFO stats | grep evicted_keys` 增长，且接口不报错。
- 无 TTL 的点赞计数不被淘汰：`redis-cli -n 1 --scan --pattern 'videonest:video:like:count:*' | wc -l` 在打满前后不变。

如果打满时出现 `OOM command not allowed when used memory > 'maxmemory'`，说明无 TTL 键已经吃掉大部分配额，此时要么给计数键加长 TTL（7 天，允许被淘汰后从 DB 重建），要么把 `maxmemory` 抬到 64 MB —— 后者要先确认宿主机余量。

## 七、P5 验收：文档与对外口径

- README 的“当前部署边界”三条要与实测一致：重启 45–90 秒、新投稿最高 720P、单实例租约 30 秒。
- 详情接口响应里不应再出现 `video1080pUrl` / `video1080pSizeBytes`：

```bash
curl -s http://127.0.0.1:8080/api/videos/14 | grep -o '1080' | wc -l   # 期望 0
```

- 前端详情页清晰度只有 480P / 720P 两项，切到历史 1080P 视频时仍能播放（走 720 地址），不能出现空白播放器。

## 八、记录方式

每次压测把 `raw/*.json` 与 `docker stats`、`free -m` 快照一起落到
`docs/performance-results/<日期>-after-async-like/`，报告正文只写三件事：与基线的差值、是否出现 5xx、失败时的第一现场（OOMKilled / Hikari 超时 / 429 比例）。不做没有对照组的“优化后更快”结论。
