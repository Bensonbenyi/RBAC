package cn.edu.xmu.rbac.core.constraint;

/** 约束参数缺字段、类型错误或越界. */
public class ConstraintParameterException extends IllegalArgumentException {
  private final String field;

  /**
   * 记录出错字段并给出说明.
   *
   * @param field 出错的参数字段
   * @param message 面向调用方的说明
   */
  public ConstraintParameterException(String field, String message) {
    super(message);
    this.field = field;
  }

  /**
   * 读取出错字段.
   *
   * @return 参数字段名
   */
  public String field() {
    return field;
  }
}
