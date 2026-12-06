package com.videonest.module.interaction.service.impl;

import com.videonest.infrastructure.redis.RedisKeys;
import com.videonest.module.interaction.service.LikeCountService;
import com.videonest.module.video.mapper.VideoMapper;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 点赞计数：Redis 权威值 + 增量批量落库。
 *
 * <p>与播放量共用同一套“抢占增量—批量更新—失败回滚”的模式，但 key 完全独立。
 * 常态下一次点赞只产生两次 Redis 往返（读总数 key 的存在性由 Lua 内部判断），
 * 不再对 video 行做 UPDATE，因此不会持有行锁，也不会占着数据库连接等提交。</p>
 */
@Service
@Slf4j
public class LikeCountServiceImpl implements LikeCountService {

    /** Redis 总数 key 首次缺失时，Lua 返回这个哨兵，Java 侧回源一次数据库拿基数。 */
    private static final long NEED_DATABASE_BASELINE = -9_000_000_000_000_000L;

    private static final int MAX_ROUNDS_PER_FLUSH = 100;

    /**
     * KEYS[1]：点赞总数（权威值，无 TTL）
     * KEYS[2]：待落库增量（无 TTL，刷库时 DEL）
     * KEYS[3]：脏集合
     * ARGV[1]：本次 delta
     * ARGV[2]：数据库基数；-1 表示“如果 key 缺失就返回哨兵，让 Java 回源”
     * ARGV[3]：videoId
     */
    private static final DefaultRedisScript<Long> APPLY_DELTA_SCRIPT =
            new DefaultRedisScript<>("""
                    if redis.call('EXISTS', KEYS[1]) == 0 then
                        if tonumber(ARGV[2]) < 0 then
                            return -9000000000000000
                        end
                        -- 库里的基数是"上次刷库后"的值，可能还有未落库的增量挂在 KEYS[2] 上。
                        -- 只写裸基数会让这批增量被重复加一次，所以基线上先补上待落库增量。
                        local pending = tonumber(redis.call('GET', KEYS[2]) or '0')
                        redis.call('SET', KEYS[1], tonumber(ARGV[2]) + pending)
                    end
                    local total = redis.call('INCRBY', KEYS[1], ARGV[1])
                    if tonumber(total) < 0 then
                        redis.call('SET', KEYS[1], '0')
                        total = '0'
                    end
                    local delta = redis.call('INCRBY', KEYS[2], ARGV[1])
                    if tonumber(delta) < 0 then
                        redis.call('SET', KEYS[2], '0')
                    end
                    redis.call('SADD', KEYS[3], ARGV[3])
                    return tonumber(total)
                    """, Long.class);

    /**
     * 原子抢走增量：有增量就 DEL 增量 key 并从脏集合移除；没有就只清理脏集合成员。
     * KEYS[1]：增量 key；KEYS[2]：脏集合；ARGV[1]：videoId
     */
    private static final DefaultRedisScript<Long> CLAIM_DELTA_SCRIPT =
            new DefaultRedisScript<>("""
                    local delta = redis.call('GET', KEYS[1])
                    if not delta or tonumber(delta) == 0 then
                        redis.call('SREM', KEYS[2], ARGV[1])
                        return 0
                    end
                    redis.call('DEL', KEYS[1])
                    redis.call('SREM', KEYS[2], ARGV[1])
                    return tonumber(delta)
                    """, Long.class);

    /** 刷库失败时把抢走的增量放回去，保证不丢计数。 */
    private static final DefaultRedisScript<Long> RESTORE_DELTA_SCRIPT =
            new DefaultRedisScript<>("""
                    local delta = redis.call('INCRBY', KEYS[1], ARGV[1])
                    redis.call('SADD', KEYS[2], ARGV[2])
                    return delta
                    """, Long.class);

    private final StringRedisTemplate stringRedisTemplate;
    private final VideoMapper videoMapper;

    @Value("${like-count.batch-size:100}")
    private int batchSize;

    @Value("${like-count.max-flush-milliseconds:3000}")
    private long maxFlushMilliseconds;

    public LikeCountServiceImpl(
            StringRedisTemplate stringRedisTemplate,
            VideoMapper videoMapper,
            MeterRegistry meterRegistry
    ) {
        this.stringRedisTemplate = stringRedisTemplate;
        this.videoMapper = videoMapper;
        // 脏集合持续上涨说明刷库跟不上写入，这个 gauge 比单看 QPS 更早暴露问题。
        Gauge.builder("videonest.video.like.dirty.size", this, LikeCountServiceImpl::dirtySize)
                .description("Pending video ids waiting for like_count flush")
                .register(meterRegistry);
    }

    @Override
    public long applyLikeDelta(Long videoId, int delta) {
        Long total = executeApply(videoId, delta, -1L);
        if (total != null && total == NEED_DATABASE_BASELINE) {
            Long persisted = videoMapper.selectLikeCountById(videoId);
            long baseline = persisted == null ? 0L : persisted;
            total = executeApply(videoId, delta, baseline);
        }
        if (total == null) {
            throw new IllegalStateException("Redis did not return like count for video " + videoId);
        }
        return Math.max(0L, total);
    }

    private Long executeApply(Long videoId, int delta, long baseline) {
        return stringRedisTemplate.execute(
                APPLY_DELTA_SCRIPT,
                List.of(
                        RedisKeys.videoLikeCount(videoId),
                        RedisKeys.videoLikeDelta(videoId),
                        RedisKeys.VIDEO_LIKE_DIRTY_KEY
                ),
                Integer.toString(delta),
                Long.toString(baseline),
                videoId.toString()
        );
    }

    /**
     * 每轮从脏集合随机取一批视频，按批把增量落库；单轮总时长有上限，
     * 剩余部分留到下一轮，避免一次刷库把 MySQL 和 Web 请求一起拖慢。
     */
    @Scheduled(
            fixedDelayString = "${like-count.flush-delay-milliseconds:10000}",
            initialDelayString = "${like-count.flush-delay-milliseconds:10000}"
    )
    public void flushPendingLikes() {
        long deadline = System.currentTimeMillis() + Math.max(200L, maxFlushMilliseconds);
        for (int round = 0; round < MAX_ROUNDS_PER_FLUSH; round++) {
            if (System.currentTimeMillis() >= deadline) {
                return;
            }
            Set<String> videoIds = stringRedisTemplate.opsForSet()
                    .distinctRandomMembers(
                            RedisKeys.VIDEO_LIKE_DIRTY_KEY,
                            Math.max(1, batchSize)
                    );
            if (videoIds == null || videoIds.isEmpty()) {
                return;
            }
            Map<Long, Long> claimed = claimDeltas(videoIds);
            if (claimed.isEmpty()) {
                continue;
            }
            try {
                videoMapper.increaseLikeCounts(claimed);
            } catch (RuntimeException e) {
                restoreDeltas(claimed);
                log.error("点赞增量刷库失败，已把 {} 条增量放回 Redis", claimed.size(), e);
                return;
            }
            if (claimed.size() < batchSize) {
                return;
            }
            sleepBetweenBatches();
        }
    }

    private Map<Long, Long> claimDeltas(Set<String> videoIds) {
        List<String> validIds = new ArrayList<>(videoIds.size());
        for (String rawVideoId : videoIds) {
            try {
                Long.valueOf(rawVideoId);
                validIds.add(rawVideoId);
            } catch (NumberFormatException e) {
                stringRedisTemplate.opsForSet().remove(RedisKeys.VIDEO_LIKE_DIRTY_KEY, rawVideoId);
                log.warn("点赞脏集合里出现非法 videoId，已移除：{}", rawVideoId);
            }
        }
        if (validIds.isEmpty()) {
            return Map.of();
        }

        byte[] scriptBytes = CLAIM_DELTA_SCRIPT.getScriptAsString()
                .getBytes(StandardCharsets.UTF_8);
        List<Object> results = stringRedisTemplate.executePipelined(
                new org.springframework.data.redis.core.RedisCallback<>() {
                    @Override
                    public Object doInRedis(
                            org.springframework.data.redis.connection.RedisConnection connection
                    ) {
                        for (String rawVideoId : validIds) {
                            byte[] deltaKey = RedisKeys.videoLikeDelta(Long.valueOf(rawVideoId))
                                    .getBytes(StandardCharsets.UTF_8);
                            byte[] dirtyKey = RedisKeys.VIDEO_LIKE_DIRTY_KEY
                                    .getBytes(StandardCharsets.UTF_8);
                            byte[] arg = rawVideoId.getBytes(StandardCharsets.UTF_8);
                            connection.eval(
                                    scriptBytes,
                                    org.springframework.data.redis.connection.ReturnType.INTEGER,
                                    2,
                                    deltaKey, dirtyKey, arg
                            );
                        }
                        return null;
                    }
                }
        );

        Map<Long, Long> claimed = new LinkedHashMap<>();
        for (int i = 0; i < validIds.size() && i < results.size(); i++) {
            Object result = results.get(i);
            if (result instanceof Long delta && delta != 0L) {
                claimed.put(Long.valueOf(validIds.get(i)), delta);
            }
        }
        return claimed;
    }

    private void restoreDeltas(Map<Long, Long> claimed) {
        claimed.forEach((videoId, delta) -> {
            try {
                stringRedisTemplate.execute(
                        RESTORE_DELTA_SCRIPT,
                        List.of(
                                RedisKeys.videoLikeDelta(videoId),
                                RedisKeys.VIDEO_LIKE_DIRTY_KEY
                        ),
                        delta.toString(),
                        videoId.toString()
                );
            } catch (RuntimeException e) {
                log.error("点赞增量回滚失败，videoId={}，delta={}", videoId, delta, e);
            }
        });
    }

    private void sleepBetweenBatches() {
        try {
            Thread.sleep(20L);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private double dirtySize() {
        try {
            Long size = stringRedisTemplate.opsForSet().size(RedisKeys.VIDEO_LIKE_DIRTY_KEY);
            return size == null ? 0D : size.doubleValue();
        } catch (RuntimeException e) {
            return 0D;
        }
    }
}
