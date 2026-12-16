package cn.edu.xmu.rbac.service.port;

/** 写用例在修改授权数据前探活，并在事务提交后登记版本递增. */
public interface AuthzInvalidator {
  /** 在修改任何授权数据之前确认 Redis 可用；失败抛 503 并回滚事务. */
  void requireWritable();

  /**
   * 登记用户授权变化；当前事务提交后递增用户版本.
   *
   * @param userId 用户的唯一编号
   */
  void afterUserChange(Long userId);

  /** 登记角色目录变化；当前事务提交后递增目录版本. */
  void afterCatalogChange();

  /**
   * 立即递增用户版本，不登记事务回调.
   *
   * @param userId 用户的唯一编号
   */
  void applyUser(Long userId);

  /** 立即递增目录版本，不登记事务回调. */
  void applyCatalog();

  /**
   * 执行一次恢复递增：成功递增目录版本后关闭熔断，失败保持熔断打开.
   *
   * @return 目录版本递增成功时为 true
   */
  boolean recover();
}
