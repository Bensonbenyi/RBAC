package cn.edu.xmu.rbac.infrastructure.cache;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/** 按实例维护的 Redis 读路径熔断状态. */
@Component
public class CacheGuard {
  private static final Logger log = LoggerFactory.getLogger(CacheGuard.class);
  private final long bypassNanos;
  private final MeterRegistry metrics;
  private final LongSupplier nanoClock;
  private final AtomicBoolean open = new AtomicBoolean();
  private final AtomicLong openUntilNanos = new AtomicLong();

  /**
   * 创建按实例生效、到期后跳过 Redis 的读路径熔断器.
   *
   * @param properties 熔断持续时长配置
   * @param metrics 记录熔断状态的指标注册表
   */
  @Autowired
  public CacheGuard(AuthzCacheProperties properties, MeterRegistry metrics) {
    this(properties, metrics, System::nanoTime);
  }

  /**
   * 供测试注入可控时钟的构造器.
   *
   * @param properties 熔断持续时长配置
   * @param metrics 记录熔断状态的指标注册表
   * @param nanoClock 单调递增的纳秒时钟
   */
  CacheGuard(AuthzCacheProperties properties, MeterRegistry metrics, LongSupplier nanoClock) {
    this.bypassNanos = properties.bypassDuration().toNanos();
    this.metrics = metrics;
    this.nanoClock = nanoClock;
    Gauge.builder("rbac.cache.bypass.active", this, guard -> guard.bypassing() ? 1 : 0)
        .register(metrics);
  }

  /**
   * 判断本次读请求是否应跳过 Redis；熔断打开期间一直跳过，避免窗口到期后并发探测.
   *
   * @return 熔断打开时为 true
   */
  public boolean bypassing() {
    return open.get();
  }

  /**
   * 判断熔断是否已超过最短跳过窗口，可以由定时探测尝试恢复.
   *
   * @return 熔断打开且已过跳过窗口时为 true
   */
  public boolean probeDue() {
    return open.get() && nanoClock.getAsLong() >= openUntilNanos.get();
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
   * 打开熔断并重新计算跳过窗口；重复失败不会重复记录打开日志.
   *
   * @param error 触发熔断的异常
   */
  public void open(Throwable error) {
    boolean first = open.compareAndSet(false, true);
    openUntilNanos.set(nanoClock.getAsLong() + bypassNanos);
    if (first) {
      log.warn("RBAC 授权缓存熔断打开，后续读请求回源数据库", error);
    }
  }

  /** 关闭熔断；一次成功的 Redis 操作即可恢复. */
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
    metrics.counter("rbac.cache.write.error").increment();
    log.warn("RBAC 授权缓存写入失败，本次结果仍返回", error);
  }
}
