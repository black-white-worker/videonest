package com.videonest.security;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 点赞 / 收藏写接口的本机限流配置。
 *
 * <p>只覆盖这两个“高频、廉价、可被脚本刷”的写接口；评论已有每用户 5 条/分钟、
 * 匿名播放已有 30 次/分钟，不在这里重复限流。</p>
 */
@Data
@ConfigurationProperties(prefix = "interaction-rate-limit")
public class InteractionRateLimitProperties {

    private boolean enabled = true;

    /** 单用户每秒允许的点赞/收藏请求数。 */
    private int perUserPerSecond = 5;

    /** 全机每秒允许的点赞/收藏请求数，防止大量账号同时刷。 */
    private int globalPerSecond = 200;

    /** 过期用户桶清理间隔（毫秒）。 */
    private long cleanupIntervalMilliseconds = 60_000L;
}
