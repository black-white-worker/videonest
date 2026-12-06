package com.videonest.module.interaction.service.impl;

import com.videonest.infrastructure.redis.RedisKeys;
import com.videonest.module.video.mapper.VideoMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * 点赞计数每日对账。
 *
 * <p>按 id 游标分批扫描 video 表，用点赞中间表重算 like_count，并把 Redis 权威值
 * 校正成同一个数、清掉残留增量。分批是硬要求：1 万视频在 288 MiB 的共享 MySQL 上
 * 跑一条全表子查询会直接贴到内存悬崖。</p>
 */
@Service
@Slf4j
public class LikeCountReconciliationService {

    private final VideoMapper videoMapper;
    private final StringRedisTemplate stringRedisTemplate;

    public LikeCountReconciliationService(
            VideoMapper videoMapper,
            StringRedisTemplate stringRedisTemplate
    ) {
        this.videoMapper = videoMapper;
        this.stringRedisTemplate = stringRedisTemplate;
    }

    @Value("${like-count.reconcile-enabled:true}")
    private boolean enabled;

    @Value("${like-count.reconcile-batch-size:500}")
    private int batchSize;

    @Scheduled(cron = "${like-count.reconcile-cron:0 30 4 * * ?}")
    public void reconcileDaily() {
        if (!enabled) {
            return;
        }
        long afterId = 0L;
        int processed = 0;
        while (true) {
            List<Long> videoIds = videoMapper.selectVideoIdsForLikeReconcile(afterId, batchSize);
            if (videoIds == null || videoIds.isEmpty()) {
                break;
            }
            for (Long videoId : videoIds) {
                reconcileOne(videoId);
            }
            processed += videoIds.size();
            afterId = videoIds.get(videoIds.size() - 1);
        }
        log.info("点赞计数对账完成，扫描视频数={}", processed);
    }

    private void reconcileOne(Long videoId) {
        try {
            videoMapper.reconcileLikeCount(videoId);
            Long databaseCount = videoMapper.selectLikeCountById(videoId);
            long value = databaseCount == null ? 0L : databaseCount;
            // 校正 Redis 权威值并清掉可能残留的增量/脏标记，避免下一次刷库把旧增量再加一遍。
            stringRedisTemplate.opsForValue()
                    .set(RedisKeys.videoLikeCount(videoId), Long.toString(value));
            stringRedisTemplate.delete(RedisKeys.videoLikeDelta(videoId));
            stringRedisTemplate.opsForSet()
                    .remove(RedisKeys.VIDEO_LIKE_DIRTY_KEY, videoId.toString());
        } catch (RuntimeException e) {
            // 单条失败不阻断整轮；下一轮对账会再次校正。
            log.warn("点赞计数对账单条失败，videoId={}", videoId, e);
        }
    }
}
