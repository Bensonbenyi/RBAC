package cn.edu.xmu.rbac.infrastructure.cache;

import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import cn.edu.xmu.rbac.service.port.CacheUnavailableException;
import cn.edu.xmu.rbac.service.security.AuthzRequestCache;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;

/** 在事务提交后递增版本；递增失败只打开熔断，不回滚已提交的业务写. */
@Component
public class TransactionalAuthzInvalidator implements AuthzInvalidator {
  private static final Logger log = LoggerFactory.getLogger(TransactionalAuthzInvalidator.class);
  private static final long[] RETRY_DELAYS_MILLIS = {50, 100, 200};
  private final AuthzVersionStore versions;
  private final CacheGuard guard;
  private final ObjectProvider<AuthzRequestCache> requestCaches;
  private final MeterRegistry metrics;

  /**
   * 装配版本存储、熔断状态和请求内缓存清理.
   *
   * @param versions 递增用户版本和目录版本
   * @param guard 失效失败的熔断状态
   * @param requestCaches 当前请求的授权查询缓存
   * @param metrics 记录失效、重试和失败次数的指标注册表
   */
  public TransactionalAuthzInvalidator(
      AuthzVersionStore versions,
      CacheGuard guard,
      ObjectProvider<AuthzRequestCache> requestCaches,
      MeterRegistry metrics) {
    this.versions = versions;
    this.guard = guard;
    this.requestCaches = requestCaches;
    this.metrics = metrics;
  }

  /** 写前 PING；失败时抛 503，让调用方事务回滚. */
  @Override
  public void requireWritable() {
    try {
      versions.ping();
    } catch (RuntimeException e) {
      if (!guard.isOpen()) {
        guard.open(e);
      }
      throw new CacheUnavailableException();
    }
  }

  /**
   * 事务提交后递增用户版本；没有事务时立即执行.
   *
   * @param userId 用户的唯一编号
   */
  @Override
  public void afterUserChange(Long userId) {
    afterCommit(() -> applyUser(userId));
  }

  /** 事务提交后递增目录版本；没有事务时立即执行. */
  @Override
  public void afterCatalogChange() {
    afterCommit(this::applyCatalog);
  }

  /**
   * 立即递增用户版本，不登记事务回调.
   *
   * @param userId 用户的唯一编号
   */
  @Override
  public void applyUser(Long userId) {
    invalidate("user", () -> versions.bumpUser(userId), userId, false);
  }

  /** 立即递增目录版本，不登记事务回调. */
  @Override
  public void applyCatalog() {
    invalidate("catalog", versions::bumpCatalog, null, false);
  }

  /** 执行一次目录版本递增，成功后才关闭熔断. */
  @Override
  public boolean recover() {
    return invalidate("catalog", versions::bumpCatalog, null, true);
  }

  /**
   * 把版本递增挂到当前事务提交之后；没有事务时直接执行.
   *
   * @param action 提交后要执行的动作
   */
  private void afterCommit(Runnable action) {
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.registerSynchronization(
          new TransactionSynchronization() {
            @Override
            public void afterCommit() {
              action.run();
            }
          });
    } else {
      action.run();
    }
  }

  /**
   * 执行递增并重试三次；全部失败后保持熔断并记录错误.
   *
   * @param kind 版本类型 user 或 catalog
   * @param action 递增动作
   * @param userId 用户编号；目录级为 null
   * @param closeOnSuccess 成功后是否关闭熔断；只有恢复递增为 true
   * @return 递增成功时为 true
   */
  private boolean invalidate(String kind, Runnable action, Long userId, boolean closeOnSuccess) {
    for (int attempt = 0; ; attempt++) {
      try {
        action.run();
        if (closeOnSuccess) {
          guard.close();
        }
        metrics.counter("rbac.cache.invalidation." + kind).increment();
        clearRequestCache();
        return true;
      } catch (RuntimeException e) {
        if (attempt >= RETRY_DELAYS_MILLIS.length || !sleep(RETRY_DELAYS_MILLIS[attempt])) {
          metrics.counter("rbac.cache.invalidation.failed").increment();
          if (!guard.isOpen()) {
            guard.open(e);
          }
          log.error("RBAC 授权缓存失效失败 kind={} userId={}", kind, userId, e);
          clearRequestCache();
          return false;
        }
        metrics.counter("rbac.cache.invalidation.retry").increment();
      }
    }
  }

  /**
   * 等待下一次重试；被中断时恢复中断标记并让调用方结束重试.
   *
   * @param millis 等待毫秒数
   * @return 未被打断时为 true
   */
  private static boolean sleep(long millis) {
    try {
      Thread.sleep(millis);
      return true;
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      return false;
    }
  }

  /** 写请求提交后清空当前请求的授权查询缓存. */
  private void clearRequestCache() {
    if (RequestContextHolder.getRequestAttributes() == null) {
      return;
    }
    AuthzRequestCache cache = requestCaches.getIfAvailable();
    if (cache != null) {
      cache.clear();
    }
  }
}
