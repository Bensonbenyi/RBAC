package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.service.port.BusinessException;
import java.util.Map;

/** 业务写入违反 RBAC2 约束；响应体额外携带约束标识和判定细节. */
public class RbacConstraintViolationException extends BusinessException {
  private final String constraintKey;
  private final String constraintType;
  private final Map<String, Object> details;

  /**
   * 构造约束违规异常.
   *
   * @param constraintKey 约束稳定标识
   * @param constraintType 约束类型
   * @param message 面向调用方的业务消息
   * @param details 结构化判定细节
   */
  public RbacConstraintViolationException(
      String constraintKey, String constraintType, String message, Map<String, Object> details) {
    super(409, "RBAC_CONSTRAINT_VIOLATION", message);
    this.constraintKey = constraintKey;
    this.constraintType = constraintType;
    this.details = details;
  }

  /**
   * 从约束内核的判定结果构造异常.
   *
   * @param violation 约束内核判定结果
   * @return 约束违规异常
   */
  public static RbacConstraintViolationException from(ConstraintViolation violation) {
    return new RbacConstraintViolationException(
        violation.constraintKey(), violation.type(), violation.message(), violation.details());
  }

  /**
   * 读取约束稳定标识.
   *
   * @return 约束稳定标识
   */
  public String constraintKey() {
    return constraintKey;
  }

  /**
   * 读取约束类型.
   *
   * @return 约束类型
   */
  public String constraintType() {
    return constraintType;
  }

  /**
   * 读取结构化判定细节.
   *
   * @return 判定细节
   */
  public Map<String, Object> details() {
    return details;
  }
}
