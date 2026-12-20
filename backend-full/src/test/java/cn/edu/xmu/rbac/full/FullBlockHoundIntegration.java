package cn.edu.xmu.rbac.full;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/** 放行 Mongo 与 Lettuce 驱动内部锁和系统熵读取，不覆盖应用业务代码. */
public class FullBlockHoundIntegration implements BlockHoundIntegration {
  /**
   * 注册驱动内部生成会话标识的放行规则.
   *
   * @param builder BlockHound 构建器
   */
  @Override
  public void applyTo(BlockHound.Builder builder) {
    builder.allowBlockingCallsInside(
        "com.mongodb.internal.session.ServerSessionPool", "createNewServerSessionIdentifier");
    builder.allowBlockingCallsInside("com.mongodb.internal.Locks", "withLock");
    builder.allowBlockingCallsInside("com.mongodb.internal.Locks", "checkedWithLock");
    builder.allowBlockingCallsInside("com.mongodb.internal.connection.ConcurrentPool", "release");
    // 多个并发请求共用一条响应式 Redis 连接时，Lettuce 在写入口使用内部可重入锁串行化命令。
    builder.allowBlockingCallsInside("io.lettuce.core.protocol.SharedLock", "incrementWriters");
    builder.allowBlockingCallsInside("io.lettuce.core.protocol.SharedLock", "decrementWriters");
    builder.allowBlockingCallsInside("io.lettuce.core.protocol.SharedLock", "lockWritersExclusive");
    builder.allowBlockingCallsInside("io.lettuce.core.protocol.SharedLock", "unlockWritersExclusive");
    builder.allowBlockingCallsInside("io.lettuce.core.protocol.SharedLock", "doExclusive");
    // Spring Data Redis 在共享响应式连接获取处使用可重入锁保护连接工厂字段。
    builder.allowBlockingCallsInside(
        "org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory", "doInLock");
  }
}
