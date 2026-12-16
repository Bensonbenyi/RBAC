package cn.edu.xmu.rbac.full;

import reactor.blockhound.BlockHound;
import reactor.blockhound.integration.BlockHoundIntegration;

/** 放行 Mongo 驱动在事件循环内生成服务器会话标识时的系统熵读取. */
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
  }
}
