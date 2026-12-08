package cn.edu.xmu.rbac.core.constraint;

import java.util.Optional;

/** 一种关系约束的参数校验与求值策略. */
public interface RelationConstraint {
  /**
   * 返回该策略处理的约束类型.
   *
   * @return 约束类型标识
   */
  String type();

  /**
   * 校验已规范化参数与关系、作用域是否兼容.
   *
   * @param definition 待校验的约束定义
   */
  void validateDefinition(ConstraintDefinition definition);

  /**
   * 判定一次变更是否违反约束.
   *
   * @param definition 约束定义
   * @param snapshot 当前关系集合快照
   * @param change 准备写入的变更
   * @param context 范围上下文
   * @return 违反时返回判定结果，否则为空
   */
  Optional<ConstraintViolation> check(
      ConstraintDefinition definition,
      RelationSnapshot snapshot,
      ProposedChange change,
      ConstraintContext context);
}
