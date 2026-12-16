package cn.edu.xmu.rbac.core.constraint;

/** 请求或数据库中的约束类型没有注册实现. */
public class UnknownConstraintTypeException extends IllegalArgumentException {
  private final String type;

  /**
   * 记录未注册的类型.
   *
   * @param type 未注册的约束类型
   */
  public UnknownConstraintTypeException(String type) {
    super("未注册的约束类型：" + type);
    this.type = type;
  }

  /**
   * 读取未注册的类型.
   *
   * @return 约束类型标识
   */
  public String type() {
    return type;
  }
}
