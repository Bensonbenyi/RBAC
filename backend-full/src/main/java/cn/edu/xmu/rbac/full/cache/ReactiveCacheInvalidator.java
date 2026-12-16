package cn.edu.xmu.rbac.full.cache;

import cn.edu.xmu.rbac.service.port.CacheUnavailableException;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** 写前探活与提交后的版本递增；与 MVC 共用 rbac:authz:uv 与 rbac:authz:cv 键. */
@Component
public class ReactiveCacheInvalidator {
  /** 用户版本键前缀. */
  public static final String USER_VERSION_PREFIX = "rbac:authz:uv:";

  /** 目录版本键. */
  public static final String CATALOG_VERSION_KEY = "rbac:authz:cv";

  private static final Logger log = LoggerFactory.getLogger(ReactiveCacheInvalidator.class);
  private static final long[] RETRY_DELAYS_MILLIS = {50, 100, 200};

  private final ReactiveStringRedisTemplate redis;
  private final ReactiveCacheGuard guard;

  /**
   * 注入响应式字符串模板和熔断状态.
   *
   * @param redis 响应式 Redis 字符串模板
   * @param guard 熔断状态
   */
  public ReactiveCacheInvalidator(ReactiveStringRedisTemplate redis, ReactiveCacheGuard guard) {
    this.redis = redis;
    this.guard = guard;
  }

  /**
   * 写前 PING，失败时打开熔断并抛 503.
   *
   * @return 探活完成信号
   */
  public Mono<Void> requireWritable() {
    return ping()
        .onErrorResume(
            error -> {
              if (!guard.isOpen()) {
                guard.open(error);
              }
              return Mono.error(new CacheUnavailableException());
            });
  }

  /**
   * 向 Redis 发送 PING 并校验 PONG.
   *
   * @return 探活完成信号
   */
  public Mono<Void> ping() {
    return redis
        .execute(connection -> connection.ping())
        .collectList()
        .flatMap(
            results -> {
              String pong = results.isEmpty() ? null : results.getFirst();
              if (!"PONG".equalsIgnoreCase(pong)) {
                return Mono.error(new IllegalStateException("Redis PING 未返回 PONG"));
              }
              return Mono.empty();
            });
  }

  /**
   * 递增指定用户的授权版本，提交后调用；最终失败只打开熔断并记录日志.
   *
   * @param userId 用户编号
   * @return 递增尝试完成的信号
   */
  public Mono<Void> bumpUser(Long userId) {
    return bump(
            "user",
            redis.opsForValue().increment(USER_VERSION_PREFIX + userId),
            null,
            false)
        .then();
  }

  /**
   * 递增全局目录版本，提交后调用；最终失败只打开熔断并记录日志.
   *
   * @return 递增尝试完成的信号
   */
  public Mono<Void> bumpCatalog() {
    return bump("catalog", redis.opsForValue().increment(CATALOG_VERSION_KEY), null, false)
        .then();
  }

  /**
   * 恢复尝试：成功递增目录版本后关闭熔断.
   *
   * @return 是否恢复成功
   */
  public Mono<Boolean> recover() {
    return bump("catalog", redis.opsForValue().increment(CATALOG_VERSION_KEY), null, true)
        .map(Boolean::booleanValue);
  }

  /**
   * 带固定退避重试的递增操作；全部失败时打开熔断并返回 false.
   *
   * @param kind 版本类型 user 或 catalog
   * @param action 递增动作
   * @param userId 用户编号，仅日志使用
   * @param closeOnSuccess 成功后是否关闭熔断
   * @return 是否成功
   */
  private Mono<Boolean> bump(
      String kind, Mono<Long> action, Long userId, boolean closeOnSuccess) {
    return attempt(kind, action, userId, closeOnSuccess, new AtomicInteger());
  }

  /**
   * 执行一次递增，失败时按退避数组重试.
   *
   * @param kind 版本类型
   * @param action 递增动作
   * @param userId 用户编号，仅日志使用
   * @param closeOnSuccess 成功后是否关闭熔断
   * @param attempt 当前尝试序号
   * @return 是否成功
   */
  private Mono<Boolean> attempt(
      String kind,
      Mono<Long> action,
      Long userId,
      boolean closeOnSuccess,
      AtomicInteger attempt) {
    int index = attempt.get();
    return action
        .then(Mono.fromSupplier(() -> true))
        .doOnNext(
            success -> {
              if (closeOnSuccess) {
                guard.close();
              }
            })
        .onErrorResume(
            error -> {
              if (index >= RETRY_DELAYS_MILLIS.length) {
                if (!guard.isOpen()) {
                  guard.open(error);
                }
                log.error("RBAC 授权缓存失效失败 kind={} userId={}", kind, userId, error);
                return Mono.just(false);
              }
              attempt.incrementAndGet();
              return Mono.delay(Duration.ofMillis(RETRY_DELAYS_MILLIS[index]))
                  .then(attempt(kind, action, userId, closeOnSuccess, attempt));
            });
  }
}
