package cn.edu.xmu.rbac.infrastructure.cache;

import cn.edu.xmu.rbac.infrastructure.persistence.adapter.JpaEffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.security.AuthzRequestCache;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.context.annotation.Primary;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;

/** 在高频鉴权读取前增加版本化 Redis 缓存，读失败时回退数据库. */
@Primary
@Component
public class CachedEffectiveAccessStore implements EffectiveAccessStore {
  private static final Logger log = LoggerFactory.getLogger(CachedEffectiveAccessStore.class);
  private static final String PERMISSIONS_CACHE = "perm";
  private static final String ROLES_CACHE = "roles";
  private final JpaEffectiveAccessStore delegate;
  private final AuthzVersionStore versions;
  private final CacheManager caches;
  private final CacheGuard guard;
  private final InFlightLoads flights;
  private final ObjectProvider<AuthzRequestCache> requestCaches;
  private final MeterRegistry metrics;

  /**
   * 装饰数据库读取，不改动继承展开和角色配置页的低频查询.
   *
   * @param delegate 直接查询 MySQL 的读取实现
   * @param versions 读取用户版本和目录版本
   * @param caches 带版本前缀的权限与角色缓存
   * @param guard 读路径熔断状态
   * @param flights 同一键的单飞加载器
   * @param requestCaches 请求作用域的结果复用
   * @param metrics 记录命中、回源和加载耗时的指标注册表
   */
  public CachedEffectiveAccessStore(
      JpaEffectiveAccessStore delegate,
      AuthzVersionStore versions,
      CacheManager caches,
      CacheGuard guard,
      InFlightLoads flights,
      ObjectProvider<AuthzRequestCache> requestCaches,
      MeterRegistry metrics) {
    this.delegate = delegate;
    this.versions = versions;
    this.caches = caches;
    this.guard = guard;
    this.flights = flights;
    this.requestCaches = requestCaches;
    this.metrics = metrics;
  }

  /**
   * 继承展开依赖入参集合且管理端低频，不进入读缓存.
   *
   * @param roots 开始查询的直接角色编号
   * @return 包含起点的去重可达角色编号集合
   */
  @Override
  public Set<Long> reachableRoles(Collection<Long> roots) {
    return delegate.reachableRoles(roots);
  }

  /**
   * 角色配置页低频读取，不进入读缓存.
   *
   * @param roleId 角色的唯一编号
   * @return 满足查询条件的权限列表
   */
  @Override
  public List<Data.Permission> effectiveRolePermissions(Long roleId) {
    return delegate.effectiveRolePermissions(roleId);
  }

  /**
   * 读取用户在当前系统内的有效权限码，先查请求缓存，再查版本化 Redis.
   *
   * @param userId 用户的唯一编号
   * @param systemKey 当前业务系统的唯一标识
   * @return 已验签的权限码列表
   */
  @Override
  public List<String> permissionsForUser(Long userId, String systemKey) {
    return cached(
        PERMISSIONS_CACHE,
        userId + ":" + systemKey,
        userId,
        () -> delegate.permissionsForUser(userId, systemKey));
  }

  /**
   * 读取用户可达角色名，与权限共用同一组版本号.
   *
   * @param userId 用户的唯一编号
   * @return 角色名称列表
   */
  @Override
  public List<String> rolesForUser(Long userId) {
    return cached(ROLES_CACHE, String.valueOf(userId), userId, () -> delegate.rolesForUser(userId));
  }

  /**
   * 执行一次带请求内去重、版本校验和单飞的缓存读取.
   *
   * @param cacheName 缓存名 perm 或 roles
   * @param suffix 用户与系统组成的键后缀
   * @param userId 用户的唯一编号，用于读取版本
   * @param loader 回源数据库的函数
   * @return 权限码或角色名列表
   */
  private List<String> cached(
      String cacheName, String suffix, Long userId, Supplier<List<String>> loader) {
    AuthzRequestCache request = requestCache();
    String requestKey = cacheName + ":" + suffix;
    if (request != null) {
      List<String> hit = request.get(requestKey);
      if (hit != null) {
        return hit;
      }
    }
    if (guard.bypassing()) {
      metrics.counter("rbac.cache.bypass.count").increment();
      return loadDirect(cacheName, request, requestKey, loader);
    }
    AuthzVersionStore.Version version;
    try {
      version = versions.read(userId);
      if (version == null) {
        throw new IllegalStateException("Redis 授权版本为空");
      }
    } catch (RuntimeException e) {
      log.warn("RBAC 授权版本读取失败 cache={} userId={}", cacheName, userId, e);
      metrics.counter("rbac.cache." + metricName(cacheName) + ".error").increment();
      guard.open(e);
      return loadDirect(cacheName, request, requestKey, loader);
    }
    Cache cache = caches.getCache(cacheName);
    if (cache == null) {
      guard.open(new IllegalStateException("没有配置授权缓存 " + cacheName));
      return loadDirect(cacheName, request, requestKey, loader);
    }
    String redisKey = version.user() + ":" + version.catalog() + ":" + suffix;
    try {
      Cache.ValueWrapper wrapper = cache.get(redisKey);
      Object cachedValue = wrapper == null ? null : wrapper.get();
      if (cachedValue != null) {
        List<String> hit = cast(cachedValue);
        metrics.counter("rbac.cache." + metricName(cacheName) + ".hit").increment();
        putRequest(request, requestKey, hit);
        return hit;
      }
    } catch (RuntimeException e) {
      guard.open(e);
      metrics.counter("rbac.cache." + metricName(cacheName) + ".error").increment();
      return loadDirect(cacheName, request, requestKey, loader);
    }
    metrics.counter("rbac.cache." + metricName(cacheName) + ".miss").increment();
    List<String> value =
        flights.load(
            redisKey,
            () -> {
              List<String> loaded = loadDirect(cacheName, null, null, loader);
              try {
                cache.put(redisKey, loaded);
              } catch (RuntimeException e) {
                guard.warn(e);
                metrics.counter("rbac.cache." + metricName(cacheName) + ".error").increment();
              }
              return loaded;
            });
    putRequest(request, requestKey, value);
    return value;
  }

  /**
   * 直接回源数据库并记录回源指标，失败不打开熔断.
   *
   * @param cacheName 缓存名
   * @param request 当前请求的缓存；非请求线程为 null
   * @param requestKey 当前请求的键；非请求线程为 null
   * @param loader 回源数据库的函数
   * @return 数据库读取结果
   */
  private List<String> loadDirect(
      String cacheName,
      AuthzRequestCache request,
      String requestKey,
      Supplier<List<String>> loader) {
    metrics.counter("rbac.cache." + metricName(cacheName) + ".load").increment();
    long start = System.nanoTime();
    List<String> value = List.copyOf(loader.get());
    metrics
        .timer("rbac.cache.load.duration")
        .record(System.nanoTime() - start, TimeUnit.NANOSECONDS);
    putRequest(request, requestKey, value);
    return value;
  }

  /**
   * 读取当前请求作用域缓存；非 HTTP 请求线程返回 null.
   *
   * @return 当前请求的缓存或 null
   */
  private AuthzRequestCache requestCache() {
    if (RequestContextHolder.getRequestAttributes() == null) {
      return null;
    }
    return requestCaches.getIfAvailable();
  }

  /**
   * 把结果写入当前请求缓存.
   *
   * @param request 当前请求的缓存
   * @param key 请求内键
   * @param value 查询结果
   */
  private static void putRequest(AuthzRequestCache request, String key, List<String> value) {
    if (request != null) {
      request.put(key, value);
    }
  }

  /**
   * 把缓存反序列化结果转换为权限码或角色名列表.
   *
   * @param value 缓存中的值
   * @return 字符串列表
   */
  @SuppressWarnings("unchecked")
  private static List<String> cast(Object value) {
    return (List<String>) value;
  }

  /**
   * 权限缓存使用复数指标名，与验收指标保持一致.
   *
   * @param cacheName 缓存名
   * @return 指标中的缓存名
   */
  private static String metricName(String cacheName) {
    return PERMISSIONS_CACHE.equals(cacheName) ? "permissions" : cacheName;
  }
}
