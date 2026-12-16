package cn.edu.xmu.rbac.full.config;

import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCacheProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** 响应式 Redis 缓存配置：启用定时恢复探测和缓存参数绑定. */
@Configuration
@EnableScheduling
@EnableConfigurationProperties(ReactiveAuthzCacheProperties.class)
public class ReactiveRedisConfiguration {}
