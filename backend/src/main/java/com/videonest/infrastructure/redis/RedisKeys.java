package com.videonest.infrastructure.redis;

/**
 * RedisKeys 后端组件。
 */
public final class RedisKeys {

    private RedisKeys() {
    }

    /**
     * 视频详情缓存：
     * videonest:video:detail:v2:100
     */
    public static final String VIDEO_DETAIL_PREFIX =
            "videonest:video:detail:v2:";

    /**
     * 视频点赞数量缓存：
     * videonest:video:like:count:100
     */
    public static final String VIDEO_LIKE_COUNT_PREFIX =
            "videonest:video:like:count:";

    /**
     * 视频收藏数量缓存：
     * videonest:video:favorite:count:100
     */
    public static final String VIDEO_FAVORITE_COUNT_PREFIX =
            "videonest:video:favorite:count:";

    /**
     * 用户是否点赞视频：
     * videonest:video:like:status:100:111
     */
    public static final String VIDEO_LIKE_STATUS_PREFIX =
            "videonest:video:like:status:";

    /**
     * 用户是否收藏视频：
     * videonest:video:favorite:status:100:111
     */
    public static final String VIDEO_FAVORITE_STATUS_PREFIX =
            "videonest:video:favorite:status:";

    /**
     * 用户评论限流：
     * videonest:comment:limit:111
     */
    public static final String COMMENT_RATE_LIMIT_PREFIX =
            "videonest:comment:limit:";

    public static final String COMMENT_FIRST_PAGE_PREFIX =
            "videonest:comment:first:v1:";

    public static final String COMMENT_CACHE_KEYS_PREFIX =
            "videonest:comment:cache-keys:v1:";

    /**
     * 用户是否关注另一位用户：
     * videonest:user:follow:status:100:111
     */
    public static final String USER_FOLLOW_STATUS_PREFIX =
            "videonest:user:follow:status:";

    /**
     * 热门视频 ZSet：
     * videonest:video:hot
     */
    public static final String VIDEO_HOT_RANK_KEY =
            "videonest:video:hot";

    public static final String VIDEO_HOT_BUCKET_PREFIX =
            "videonest:video:hot:hour:";

    /**
     * 后台任务预聚合后的当前热榜，在线请求只读取这个 ZSet。
     */
    public static final String VIDEO_HOT_CURRENT_KEY =
            "videonest:video:hot:current";

    /**
     * 已经补齐视频信息和访问地址的热榜卡片缓存。
     */
    public static final String VIDEO_HOT_CARDS_KEY =
            "videonest:video:hot:cards:v2";

    public static final String VIDEO_LIST_FIRST_PAGE_PREFIX =
            "videonest:video:list:first:v3:";

    public static final String VIDEO_LIST_CACHE_KEYS_KEY =
            "videonest:video:list:cache-keys:v2";

    /**
     * 视频列表缓存版本号。
     *
     * <p>任何改变列表内容的写操作只需 INCR 这个 key，所有缓存 key 随即整体切到新版本，
     * 旧 key 由 TTL 自然淘汰。相比“遍历 key 集合逐个 DEL”，失效是 O(1)、原子，
     * 也不存在“边删边写漏掉新 key”的竞态。</p>
     */
    public static final String VIDEO_LIST_VERSION_KEY =
            "videonest:video:list:ver:v3";

    public static final String VIDEO_HOT_REFRESH_LOCK =
            "videonest:lock:video-hot-refresh";

    public static final String VIDEO_DETAIL_LOCK_PREFIX =
            "videonest:lock:video-detail:";

    public static final String VIDEO_VIEW_DEDUP_PREFIX =
            "videonest:video:view:dedup:";

    public static final String ANONYMOUS_VIEW_RATE_PREFIX =
            "videonest:video:view:anonymous-rate:";

    public static final String UPLOAD_TICKET_PREFIX =
            "videonest:upload:ticket:";

    public static final String UPLOAD_CONFIRMED_PREFIX =
            "videonest:upload:confirmed:";

    /** 已完成校验但尚未被业务消费的正式对象索引。 */
    public static final String UPLOAD_CONFIRMED_INDEX_KEY =
            "videonest:upload:confirmed:index";

    public static final String UPLOAD_ORPHAN_CLEANUP_LOCK =
            "videonest:lock:upload-orphan-cleanup";

    public static final String UPLOAD_COMPLETE_LOCK_PREFIX =
            "videonest:lock:upload-complete:";

    public static final String VIDEO_VIEW_TOTAL_PREFIX =
            "videonest:video:view:total:";

    public static final String VIDEO_VIEW_DELTA_PREFIX =
            "videonest:video:view:delta:";

    public static final String VIDEO_VIEW_DIRTY_KEY =
            "videonest:video:view:dirty";

    /** 点赞增量：videonest:video:like:delta:{videoId}，由 Redis 计数异步落库。 */
    public static final String VIDEO_LIKE_DELTA_PREFIX =
            "videonest:video:like:delta:";

    /** 点赞待刷库的视频集合；每轮刷库按成员取增量。 */
    public static final String VIDEO_LIKE_DIRTY_KEY =
            "videonest:video:like:dirty";

    /** 单实例启动租约；由 RenewableRedisLock 持有并续期。 */
    public static final String INSTANCE_LEASE =
            "videonest:instance:lease";

    public static final String VIDEO_PROCESS_LOCK_PREFIX =
            "videonest:lock:video-process:";

    public static final String RESOURCE_PURGE_LOCK_PREFIX =
            "videonest:lock:resource-purge:";

    public static final String RESOURCE_CLEANUP_JOB_LOCK =
            "videonest:lock:resource-cleanup-job";

    /** 转码超时兜底扫描任务锁，多实例部署时保证只有一台执行扫描。 */
    public static final String VIDEO_PROCESS_RECOVERY_JOB_LOCK =
            "videonest:lock:video-process-recovery-job";

    public static final String REVIEW_TIMEOUT_COUNT =
            "videonest:video:review:timeout:count";

    public static String videoDetail(Long videoId) {
        return VIDEO_DETAIL_PREFIX + videoId;
    }

    public static String videoListPage(Long categoryId, long page, long size, String version) {
        return VIDEO_LIST_FIRST_PAGE_PREFIX
                + "v" + (version == null || version.isBlank() ? "0" : version) + ":"
                + (categoryId == null ? "all" : categoryId)
                + ":" + page + ":" + size;
    }

    public static String videoViewTotal(Long videoId) {
        return VIDEO_VIEW_TOTAL_PREFIX + videoId;
    }

    public static String videoViewDelta(Long videoId) {
        return VIDEO_VIEW_DELTA_PREFIX + videoId;
    }

    public static String videoLikeDelta(Long videoId) {
        return VIDEO_LIKE_DELTA_PREFIX + videoId;
    }

    public static String videoDetailLock(Long videoId) {
        return VIDEO_DETAIL_LOCK_PREFIX + videoId;
    }

    public static String videoViewDedup(Long videoId, String viewerKey) {
        return VIDEO_VIEW_DEDUP_PREFIX + videoId + ":" + viewerKey;
    }

    public static String anonymousViewRate(String ipHash, long window) {
        return ANONYMOUS_VIEW_RATE_PREFIX + ipHash + ":" + window;
    }

    public static String uploadTicket(String uploadId) {
        return UPLOAD_TICKET_PREFIX + uploadId;
    }

    public static String confirmedUpload(String objectName) {
        return UPLOAD_CONFIRMED_PREFIX + objectName;
    }

    public static String uploadCompleteLock(String uploadId) {
        return UPLOAD_COMPLETE_LOCK_PREFIX + uploadId;
    }


    public static String videoLikeCount(Long videoId) {
        return VIDEO_LIKE_COUNT_PREFIX + videoId;
    }

    public static String videoFavoriteCount(Long videoId) {
        return VIDEO_FAVORITE_COUNT_PREFIX + videoId;
    }

    public static String videoLikeStatus(Long videoId, Long userId) {
        return VIDEO_LIKE_STATUS_PREFIX + videoId + ":" + userId;
    }

    public static String videoFavoriteStatus(Long videoId, Long userId) {
        return VIDEO_FAVORITE_STATUS_PREFIX + videoId + ":" + userId;
    }

    public static String commentRateLimit(Long userId) {
        return COMMENT_RATE_LIMIT_PREFIX + userId;
    }

    public static String commentFirstPage(Long videoId, long size) {
        return COMMENT_FIRST_PAGE_PREFIX + videoId + ":" + size;
    }

    public static String commentCacheKeys(Long videoId) {
        return COMMENT_CACHE_KEYS_PREFIX + videoId;
    }

    public static String userFollowStatus(Long followerId, Long followeeId) {
        return USER_FOLLOW_STATUS_PREFIX + followerId + ":" + followeeId;
    }

    public static String videoProcessLock(Long videoId) {
        return VIDEO_PROCESS_LOCK_PREFIX + videoId;
    }

    public static String resourcePurgeLock(Long videoId) {
        return RESOURCE_PURGE_LOCK_PREFIX + videoId;
    }

    /** 用户令牌版本号：改密 / 封号 / 全端下线时 INCR，在途 access token 立即失效。 */
    public static final String AUTH_TOKEN_VERSION_PREFIX =
            "videonest:auth:ver:";

    /** 刷新令牌：videonest:auth:refresh:{token} -> "userId|deviceId"。 */
    public static final String AUTH_REFRESH_PREFIX =
            "videonest:auth:refresh:";

    /** 用户设备索引（Hash）：field=deviceId，value=当前 refresh token。 */
    public static final String AUTH_REFRESH_INDEX_PREFIX =
            "videonest:auth:refresh:idx:";

    /** 轮换宽限：旧 refresh token -> "userId|deviceId|新token"，避免多标签页互相踢下线。 */
    public static final String AUTH_REFRESH_REUSE_PREFIX =
            "videonest:auth:refresh:reuse:";

    public static String authTokenVersion(Long userId) {
        return AUTH_TOKEN_VERSION_PREFIX + userId;
    }

    public static String authRefresh(String token) {
        return AUTH_REFRESH_PREFIX + token;
    }

    public static String authRefreshIndex(Long userId) {
        return AUTH_REFRESH_INDEX_PREFIX + userId;
    }

    public static String authRefreshReuse(String token) {
        return AUTH_REFRESH_REUSE_PREFIX + token;
    }
}
