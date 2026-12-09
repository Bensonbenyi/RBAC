package cn.edu.xmu.rbac.infrastructure.cache;

import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import java.util.List;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/** 使用 Redis 字符串保存无 TTL 的用户版本与目录版本. */
@Component
public class RedisAuthzVersionStore implements AuthzVersionStore {
  static final String USER_VERSION_PREFIX = "rbac:authz:uv:";
  static final String CATALOG_VERSION_KEY = "rbac:authz:cv";
  private final StringRedisTemplate redis;

  /**
   * 注入字符串模板，所有版本号都以十进制整数保存.
   *
   * @param redis Spring Boot 自动配置的 Redis 字符串模板
   */
  public RedisAuthzVersionStore(StringRedisTemplate redis) {
    this.redis = redis;
  }

  /**
   * 用一次 MGET 取两个版本号；缺失时只用 SET NX 初始化，随后重读.
   *
   * @param userId 用户的唯一编号
   * @return 当前用户版本与目录版本
   */
  @Override
  public Version read(Long userId) {
    String userKey = USER_VERSION_PREFIX + userId;
    List<String> values = readBoth(userKey);
    Long user = parse(values.get(0));
    Long catalog = parse(values.get(1));
    if (user == null || catalog == null) {
      if (user == null) {
        redis.opsForValue().setIfAbsent(userKey, "0");
      }
      if (catalog == null) {
        redis.opsForValue().setIfAbsent(CATALOG_VERSION_KEY, "0");
      }
      values = readBoth(userKey);
      user = parse(values.get(0));
      catalog = parse(values.get(1));
      if (user == null) {
        throw new IllegalStateException("Redis 用户授权版本键初始化失败");
      }
      if (catalog == null) {
        throw new IllegalStateException("Redis 目录版本键初始化失败");
      }
    }
    return new Version(user, catalog);
  }

  /**
   * 读取用户版本键和目录版本键，Redis 返回空列表时按连接失败处理.
   *
   * @param userKey 当前用户的版本键
   * @return 依次为用户版本和目录版本的原始字符串
   */
  private List<String> readBoth(String userKey) {
    List<String> values = redis.opsForValue().multiGet(List.of(userKey, CATALOG_VERSION_KEY));
    if (values == null) {
      throw new IllegalStateException("Redis 未返回授权版本");
    }
    return values;
  }

  /**
   * 把版本字符串解析为整数；空值保持为 null 交给初始化流程.
   *
   * @param value 版本字符串
   * @return 解析后的版本号或 null
   */
  private static Long parse(String value) {
    return value == null ? null : Long.parseLong(value);
  }

  /**
   * 递增指定用户的授权版本.
   *
   * @param userId 用户的唯一编号
   */
  @Override
  public void bumpUser(Long userId) {
    redis.opsForValue().increment(USER_VERSION_PREFIX + userId);
  }

  /** 递增全局目录版本，使所有用户旧键失效. */
  @Override
  public void bumpCatalog() {
    redis.opsForValue().increment(CATALOG_VERSION_KEY);
  }

  /** 向 Redis 发送 PING，非 PONG 视为不可用. */
  @Override
  public void ping() {
    String pong = redis.execute((RedisCallback<String>) connection -> connection.ping());
    if (!"PONG".equalsIgnoreCase(pong)) {
      throw new IllegalStateException("Redis PING 未返回 PONG");
    }
  }
}
