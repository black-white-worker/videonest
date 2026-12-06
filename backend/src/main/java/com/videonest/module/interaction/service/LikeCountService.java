package com.videonest.module.interaction.service;

/**
 * 点赞计数的 Redis 权威值。
 *
 * <p>异步开关打开后，点赞/取消点赞只写 Redis，数据库由后台任务按增量批量落库；
 * 读取端继续读 Redis，页面无需改动。</p>
 */
public interface LikeCountService {

    /**
     * 原子调整某视频的点赞总数，并把“有待落库的增量”记进脏集合。
     *
     * @param videoId 视频 id
     * @param delta +1 点赞，-1 取消点赞
     * @return 调整后的 Redis 总数
     */
    long applyLikeDelta(Long videoId, int delta);
}
