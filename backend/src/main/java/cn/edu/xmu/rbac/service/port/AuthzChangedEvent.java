package cn.edu.xmu.rbac.service.port;

/**
 * 授权关系变化事件；应用服务在事务内发布，监听器在提交后递增版本.
 *
 * @param userId 用户编号；目录级变化使用 {@code null}
 */
public record AuthzChangedEvent(Long userId) {
  /**
   * 创建用户授权变化事件.
   *
   * @param userId 用户的唯一编号
   * @return 用户级事件
   */
  public static AuthzChangedEvent user(Long userId) {
    return new AuthzChangedEvent(userId);
  }

  /**
   * 创建角色目录变化事件.
   *
   * @return 目录级事件
   */
  public static AuthzChangedEvent catalog() {
    return new AuthzChangedEvent(null);
  }
}
