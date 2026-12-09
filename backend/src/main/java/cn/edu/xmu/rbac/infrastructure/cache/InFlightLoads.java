package cn.edu.xmu.rbac.infrastructure.cache;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.springframework.stereotype.Component;

/** 同一缓存键的并发回源只执行一次，等待超时后各自回源. */
@Component
public class InFlightLoads {
  private final ConcurrentMap<String, CompletableFuture<List<String>>> flights =
      new ConcurrentHashMap<>();
  private final Duration waitTimeout;
  private final MeterRegistry metrics;

  /**
   * 创建基于缓存键的单飞加载器.
   *
   * @param properties 等待上限配置
   * @param metrics 记录等待与超时的指标注册表
   */
  public InFlightLoads(AuthzCacheProperties properties, MeterRegistry metrics) {
    this.waitTimeout = properties.loadTimeout();
    this.metrics = metrics;
  }

  /**
   * 加载缓存值；同一键已有加载时等待其完成.
   *
   * @param key 已包含版本号的缓存键
   * @param loader 回源数据库并解析权限码或角色名的函数
   * @return 同一键的唯一次加载结果
   */
  public List<String> load(String key, Supplier<List<String>> loader) {
    CompletableFuture<List<String>> mine = new CompletableFuture<>();
    CompletableFuture<List<String>> running = flights.putIfAbsent(key, mine);
    if (running == null) {
      try {
        List<String> value = loader.get();
        mine.complete(value);
        return value;
      } catch (RuntimeException e) {
        mine.completeExceptionally(e);
        throw e;
      } catch (Error e) {
        mine.completeExceptionally(e);
        throw e;
      } finally {
        flights.remove(key, mine);
      }
    }
    metrics.counter("rbac.cache.singleflight.wait").increment();
    try {
      return running.get(waitTimeout.toMillis(), TimeUnit.MILLISECONDS);
    } catch (TimeoutException e) {
      metrics.counter("rbac.cache.singleflight.timeout").increment();
      return loader.get();
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("等待授权缓存加载时被中断", e);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException runtime) {
        throw runtime;
      }
      throw new IllegalStateException("授权缓存加载失败", cause);
    }
  }
}
