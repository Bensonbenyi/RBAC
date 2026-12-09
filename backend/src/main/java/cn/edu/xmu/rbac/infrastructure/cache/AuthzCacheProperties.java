package cn.edu.xmu.rbac.infrastructure.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 授权读缓存的运行参数.
 *
 * @param authzTtl 权限值与角色名缓存的存活时间
 * @param bypassDuration 熔断打开后跳过 Redis 的时长
 * @param probeInterval 熔断期间探测 Redis 的间隔
 * @param loadTimeout 同一键的单飞等待上限
 */
@ConfigurationProperties(prefix = "app.cache")
public record AuthzCacheProperties(
    @DefaultValue("60s") Duration authzTtl,
    @DefaultValue("30s") Duration bypassDuration,
    @DefaultValue("5s") Duration probeInterval,
    @DefaultValue("1s") Duration loadTimeout) {}
