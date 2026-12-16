package cn.edu.xmu.rbac.full.cache;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * 满血模型授权读缓存的运行参数，与 MVC 服务共用键布局和 TTL 配置名.
 *
 * @param authzTtl 权限值与角色名缓存的存活时间
 * @param bypassDuration 熔断打开后跳过 Redis 的时长
 * @param probeInterval 熔断期间探测 Redis 的间隔
 */
@ConfigurationProperties(prefix = "app.cache")
public record ReactiveAuthzCacheProperties(
    @DefaultValue("60s") Duration authzTtl,
    @DefaultValue("30s") Duration bypassDuration,
    @DefaultValue("5s") Duration probeInterval) {}
