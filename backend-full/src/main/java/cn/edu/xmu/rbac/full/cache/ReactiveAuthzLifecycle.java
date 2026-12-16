package cn.edu.xmu.rbac.full.cache;

import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 启动时递增目录版本，并在熔断期间定时探测 Redis 恢复. */
@Component
public class ReactiveAuthzLifecycle implements SmartLifecycle {
  private static final Logger log = LoggerFactory.getLogger(ReactiveAuthzLifecycle.class);

  private final ReactiveCacheInvalidator invalidator;
  private final ReactiveCacheGuard guard;
  private volatile boolean running;

  /**
   * 注入版本递增与熔断状态组件.
   *
   * @param invalidator 版本递增组件
   * @param guard 读路径熔断状态
   */
  public ReactiveAuthzLifecycle(ReactiveCacheInvalidator invalidator, ReactiveCacheGuard guard) {
    this.invalidator = invalidator;
    this.guard = guard;
  }

  /** 在 Web 服务器开始接受请求之前递增目录版本，覆盖崩溃窗口. */
  @Override
  public void start() {
    try {
      invalidator.bumpCatalog().block(Duration.ofSeconds(5));
    } catch (RuntimeException e) {
      if (!guard.isOpen()) {
        guard.open(e);
      }
      log.warn("满血模型启动时未能递增目录版本，读路径将回源数据库", e);
    }
    running = true;
  }

  /** 上下文关闭时停止生命周期状态. */
  @Override
  public void stop() {
    running = false;
  }

  /**
   * 生命周期是否已启动.
   *
   * @return 已启动时为 true
   */
  @Override
  public boolean isRunning() {
    return running;
  }

  /**
   * 晚于 Redis 连接工厂启动、早于 Web 服务器启动.
   *
   * @return 生命周期阶段
   */
  @Override
  public int getPhase() {
    return 1;
  }

  /** 跳过窗口到期后定时探测 Redis，恢复时递增目录版本并关闭熔断. */
  @Scheduled(fixedDelayString = "${app.cache.probe-interval:5s}")
  public void probeWhenOpen() {
    if (!guard.probeDue()) {
      return;
    }
    invalidator
        .ping()
        .then(invalidator.recover())
        .subscribe(
            ignored -> {},
            error -> log.debug("满血模型授权缓存仍未恢复", error));
  }
}
