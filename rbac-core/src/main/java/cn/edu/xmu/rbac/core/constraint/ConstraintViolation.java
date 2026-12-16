package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;

/**
 * 一条约束的判定结果.
 *
 * @param constraintId 约束编号
 * @param constraintKey 约束稳定标识
 * @param type 约束类型
 * @param message 面向调用方的业务消息
 * @param details 结构化判定细节
 */
public record ConstraintViolation(
    Long constraintId,
    String constraintKey,
    String type,
    String message,
    Map<String, Object> details) {}
