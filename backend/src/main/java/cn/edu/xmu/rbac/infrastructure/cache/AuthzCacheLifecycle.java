package cn.edu.xmu.rbac.infrastructure.cache;

import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** 启动时丢弃全部旧键，并在熔断期间定时探测 Redis 恢复. */
@Component
public class AuthzCacheLifecycle implements SmartLifecycle {
  private static final Logger log = LoggerFactory.getLogger(AuthzCacheLifecycle.class);
  private final AuthzInvalidator invalidator;
  private final AuthzVersionStore versions;
  private final CacheGuard guard;
  private volatile boolean running;

  /**
   * 注入版本递增、版本读取和熔断状态.
   *
   * @param invalidator 执行目录版本递增
   * @param versions 执行 Redis PING
   * @param guard 当前实例的熔断状态
   */
  public AuthzCacheLifecycle(
      AuthzInvalidator invalidator, AuthzVersionStore versions, CacheGuard guard) {
    this.invalidator = invalidator;
    this.versions = versions;
    this.guard = guard;
  }

  /** 在 Web 服务器开始接受请求之前递增目录版本，覆盖崩溃窗口. */
  @Override
  public void start() {
    invalidator.applyCatalog();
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
   * 晚于 Redis 连接工厂启动、早于 Web 服务器生命周期，保证启动递增先于对外服务.
   *
   * @return 生命周期阶段
   */
  @Override
  public int getPhase() {
    return 1;
  }

  /** 跳过窗口到期后每五秒探测一次，恢复后递增目录版本并关闭熔断. */
  @Scheduled(fixedDelayString = "${app.cache.probe-interval:5s}")
  public void probeWhenOpen() {
    if (!guard.probeDue()) {
      return;
    }
    try {
      versions.ping();
    } catch (RuntimeException e) {
      log.debug("RBAC 授权缓存仍未恢复", e);
      return;
    }
    invalidator.recover();
  }
}
