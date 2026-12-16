package cn.edu.xmu.rbac.full.cache;

import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 按实例维护的 Redis 读路径熔断状态. */
@Component
public class ReactiveCacheGuard {
  private static final Logger log = LoggerFactory.getLogger(ReactiveCacheGuard.class);
  private final long bypassNanos;
  private final AtomicBoolean open = new AtomicBoolean();
  private final AtomicLong openUntilNanos = new AtomicLong();

  /**
   * 创建按实例生效的读路径熔断器.
   *
   * @param properties 熔断持续时长配置
   * @param metrics 记录熔断状态的指标注册表
   */
  public ReactiveCacheGuard(ReactiveAuthzCacheProperties properties, MeterRegistry metrics) {
    this.bypassNanos = properties.bypassDuration().toNanos();
    MeterRegistry registry = metrics;
    registry.gauge("rbac.cache.bypass.active", this, guard -> guard.bypassing() ? 1 : 0);
  }

  /**
   * 判断本次读请求是否跳过 Redis.
   *
   * @return 熔断打开时为 true
   */
  public boolean bypassing() {
    return open.get();
  }

  /**
   * 判断是否已超过最短跳过窗口，可以尝试恢复探测.
   *
   * @return 可以探测时为 true
   */
  public boolean probeDue() {
    return open.get() && System.nanoTime() >= openUntilNanos.get();
  }

  /**
   * 熔断状态，供恢复探测定时检查.
   *
   * @return 熔断打开时为 true
   */
  public boolean isOpen() {
    return open.get();
  }

  /**
   * 打开熔断并重新计算跳过窗口.
   *
   * @param error 触发熔断的异常
   */
  public void open(Throwable error) {
    boolean first = open.compareAndSet(false, true);
    openUntilNanos.set(System.nanoTime() + bypassNanos);
    if (first) {
      log.warn("RBAC 授权缓存熔断打开，后续读请求回源数据库", error);
    }
  }

  /** 关闭熔断. */
  public void close() {
    if (open.compareAndSet(true, false)) {
      log.info("RBAC 授权缓存熔断恢复");
    }
  }

  /**
   * 记录不影响本次结果的缓存写入失败.
   *
   * @param error 缓存写入异常
   */
  public void warn(Throwable error) {
    log.warn("RBAC 授权缓存写入失败，本次结果仍返回", error);
  }
}
