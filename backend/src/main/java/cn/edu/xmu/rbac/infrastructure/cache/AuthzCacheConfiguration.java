package cn.edu.xmu.rbac.infrastructure.cache;

import java.util.List;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.cache.annotation.EnableCaching;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.cache.RedisCacheConfiguration;
import org.springframework.data.redis.cache.RedisCacheManager;
import org.springframework.data.redis.cache.RedisCacheWriter;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.serializer.JacksonJsonRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializationContext;
import org.springframework.data.redis.serializer.StringRedisSerializer;
import org.springframework.scheduling.annotation.EnableScheduling;
import tools.jackson.databind.JavaType;
import tools.jackson.databind.json.JsonMapper;

/** 配置带版本前缀与 JSON 序列化的授权缓存. */
@Configuration
@EnableCaching
@EnableScheduling
@EnableConfigurationProperties(AuthzCacheProperties.class)
public class AuthzCacheConfiguration {
  /**
   * 创建只保存权限码列表和角色名列表的 Redis 缓存管理器.
   *
   * @param connectionFactory Spring Boot 按 spring.data.redis 配置建立的连接工厂
   * @param properties 缓存 TTL 与降级参数
   * @return 权限值 60 秒过期、键带 rbac:cache:v1 前缀的缓存管理器
   */
  @Bean
  RedisCacheManager authzCacheManager(
      RedisConnectionFactory connectionFactory, AuthzCacheProperties properties) {
    JsonMapper mapper = JsonMapper.builder().build();
    JavaType listOfString =
        mapper.getTypeFactory().constructCollectionType(List.class, String.class);
    JacksonJsonRedisSerializer<List<String>> values =
        new JacksonJsonRedisSerializer<>(mapper, listOfString);
    RedisCacheConfiguration configuration =
        RedisCacheConfiguration.defaultCacheConfig()
            .entryTtl(properties.authzTtl())
            .computePrefixWith(name -> "rbac:cache:v1:" + name + ":")
            .serializeKeysWith(
                RedisSerializationContext.SerializationPair.fromSerializer(
                    new StringRedisSerializer()))
            .serializeValuesWith(RedisSerializationContext.SerializationPair.fromSerializer(values))
            .disableCachingNullValues();
    // 同步写入才能让调用方捕获失败并记录 WARN；异步写入会吞掉连接错误。
    RedisCacheWriter writer =
        RedisCacheWriter.create(connectionFactory, configurer -> configurer.immediateWrites());
    return RedisCacheManager.builder(writer).cacheDefaults(configuration).build();
  }
}
