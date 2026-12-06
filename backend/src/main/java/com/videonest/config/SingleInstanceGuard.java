package com.videonest.config;

import com.videonest.infrastructure.redis.RedisKeys;
import com.videonest.infrastructure.redis.RenewableRedisLock;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

import java.lang.management.ManagementFactory;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

/**
 * 单实例启动守卫。
 *
 * <p>把“只跑一个进程”从隐含假设变成显式约束：启动时向 Redis 抢一把带看门狗的租约，
 * 抢不到就 fail-fast 拒绝启动。这样以后误起第二个进程时，不会出现定时任务跑两遍、
 * 缓存互相脏、计数互相覆盖却查不出原因的情况。</p>
 *
 * <p>租约复用 {@link RenewableRedisLock}，由看门狗续期；进程被 kill 后不再续期，
 * 租约在 {@code lease-seconds} 内自然释放，不会留下永久僵尸锁。首次启动若撞上
 * 上一进程尚未过期的租约，容器会重启并在租约过期后自动恢复。</p>
 *
 * <p>默认关闭，只有生产编排显式打开；本地开发、单元测试不依赖 Redis 也能启动。</p>
 */
@Component
@ConditionalOnProperty(prefix = "app.single-instance", name = "enabled", havingValue = "true")
@Slf4j
public class SingleInstanceGuard implements ApplicationRunner, AutoCloseable {

    private final RenewableRedisLock redisLock;
    private final long leaseSeconds;

    private RenewableRedisLock.LockHandle handle;

    public SingleInstanceGuard(
            RenewableRedisLock redisLock,
            @Value("${app.single-instance.lease-seconds:30}") long leaseSeconds
    ) {
        this.redisLock = redisLock;
        this.leaseSeconds = leaseSeconds;
    }

    @Override
    public void run(ApplicationArguments args) {
        Optional<RenewableRedisLock.LockHandle> acquired = redisLock.tryAcquire(
                RedisKeys.INSTANCE_LEASE,
                leaseSeconds,
                TimeUnit.SECONDS
        );
        if (acquired.isEmpty()) {
            String instance = instanceId();
            log.error(
                    "单实例租约已被占用，拒绝启动：instance={}，key={}，leaseSeconds={}。"
                            + "如果是上一个进程刚被 kill，等待租约自然过期后容器会自动重启成功。",
                    instance,
                    RedisKeys.INSTANCE_LEASE,
                    leaseSeconds
            );
            throw new IllegalStateException(
                    "Another videonest instance already holds " + RedisKeys.INSTANCE_LEASE
            );
        }
        this.handle = acquired.get();
        log.info(
                "已获取单实例租约：instance={}，key={}，leaseSeconds={}",
                instanceId(),
                RedisKeys.INSTANCE_LEASE,
                leaseSeconds
        );
    }

    /** 进程正常退出时立即释放租约，缩短下一次启动的等待时间。 */
    @Override
    @PreDestroy
    public void close() {
        if (handle != null) {
            handle.close();
            handle = null;
            log.info("已释放单实例租约：instance={}", instanceId());
        }
    }

    private String instanceId() {
        String runtimeName = ManagementFactory.getRuntimeMXBean().getName();
        return runtimeName == null || runtimeName.isBlank() ? "unknown" : runtimeName;
    }
}
