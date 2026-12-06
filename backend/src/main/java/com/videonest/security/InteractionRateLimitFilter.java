package com.videonest.security;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * 点赞 / 收藏写接口的本机令牌桶限流。
 *
 * <p>目的不是提升吞吐，而是把过载变成快速失败：请求超过阈值时立刻返回 429 +
 * {@code Retry-After: 1}，而不是堆在连接池前等两秒超时。限流器是纯内存实现，
 * 不发 Redis 往返，单实例前提下足够；多实例时会各算各的，这一点写进文档。</p>
 *
 * <p>过滤器挂在 {@link JwtAuthenticationFilter} 之后，拿得到当前用户；未登录请求
 * 直接放行，交给后面的安全链返回 401，不在这里抢职责。</p>
 */
@Component
@Slf4j
public class InteractionRateLimitFilter extends OncePerRequestFilter {

    /** 只匹配 /api/videos/{id}/like 和 /api/videos/{id}/favorite。 */
    private static final Pattern INTERACTION_PATH =
            Pattern.compile("^/api/videos/\\d+/(?:like|favorite)$");

    private static final String RETRY_AFTER_SECONDS = "1";

    private final InteractionRateLimitProperties properties;
    private final SecurityErrorResponseWriter responseWriter;
    private final Counter accepted;
    private final Counter rejected;

    /** userId -> 当前秒的计数桶；每秒第一次请求时重建。 */
    private final Map<Long, Bucket> userBuckets = new ConcurrentHashMap<>();

    private final Object globalLock = new Object();
    private long globalWindowSecond = -1L;
    private int globalCount;

    public InteractionRateLimitFilter(
            InteractionRateLimitProperties properties,
            SecurityErrorResponseWriter responseWriter,
            MeterRegistry meterRegistry
    ) {
        this.properties = properties;
        this.responseWriter = responseWriter;
        this.accepted = Counter.builder("videonest.interaction.rate_limit")
                .tag("result", "accepted")
                .register(meterRegistry);
        this.rejected = Counter.builder("videonest.interaction.rate_limit")
                .tag("result", "rejected")
                .register(meterRegistry);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.isEnabled()) {
            return true;
        }
        String method = request.getMethod();
        if (!"POST".equals(method) && !"DELETE".equals(method)) {
            return true;
        }
        return !INTERACTION_PATH.matcher(request.getServletPath()).matches();
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Long userId = currentUserId();
        if (userId == null) {
            // 未登录交给 Spring Security 统一返回 401，限流器不参与鉴权。
            filterChain.doFilter(request, response);
            return;
        }

        long currentSecond = System.currentTimeMillis() / 1000L;
        if (!allowUser(userId, currentSecond) || !allowGlobal(currentSecond)) {
            rejected.increment();
            response.setHeader("Retry-After", RETRY_AFTER_SECONDS);
            responseWriter.write(response, 429, "操作过于频繁，请稍后再试");
            return;
        }

        accepted.increment();
        filterChain.doFilter(request, response);
    }

    private Long currentUserId() {
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        Object principal = authentication.getPrincipal();
        if (principal instanceof LoginUser loginUser) {
            return loginUser.userId();
        }
        return null;
    }

    private boolean allowUser(Long userId, long currentSecond) {
        Bucket bucket = userBuckets.compute(userId, (key, existing) ->
                existing == null || existing.second() != currentSecond
                        ? new Bucket(currentSecond, 1)
                        : new Bucket(currentSecond, existing.count() + 1)
        );
        return bucket.count() <= properties.getPerUserPerSecond();
    }

    private boolean allowGlobal(long currentSecond) {
        synchronized (globalLock) {
            if (globalWindowSecond != currentSecond) {
                globalWindowSecond = currentSecond;
                globalCount = 0;
            }
            return ++globalCount <= properties.getGlobalPerSecond();
        }
    }

    /** 定期清掉一分钟内不再活跃的用户桶，避免 userId 无限堆积。 */
    @Scheduled(fixedDelayString = "${interaction-rate-limit.cleanup-interval-milliseconds:60000}")
    public void evictStaleBuckets() {
        long currentSecond = System.currentTimeMillis() / 1000L;
        userBuckets.entrySet().removeIf(entry ->
                currentSecond - entry.getValue().second() > 60L
        );
    }

    private record Bucket(long second, int count) {
    }
}
