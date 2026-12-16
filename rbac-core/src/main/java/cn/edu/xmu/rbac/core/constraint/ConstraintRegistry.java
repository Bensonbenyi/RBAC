package cn.edu.xmu.rbac.core.constraint;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 约束求值策略注册表，按类型查找而不修改调用方. */
public final class ConstraintRegistry {
  private final Map<String, RelationConstraint> constraints;

  /**
   * 收集全部策略；同一类型只能注册一次.
   *
   * @param implementations 容器中的全部约束策略
   */
  public ConstraintRegistry(List<RelationConstraint> implementations) {
    constraints =
        implementations.stream()
            .collect(Collectors.toUnmodifiableMap(RelationConstraint::type, Function.identity()));
  }

  /**
   * 按类型取出策略.
   *
   * @param type 约束类型
   * @return 对应类型的求值策略
   * @throws UnknownConstraintTypeException 类型没有注册实现
   */
  public RelationConstraint require(String type) {
    RelationConstraint constraint = constraints.get(type);
    if (constraint == null) {
      throw new UnknownConstraintTypeException(type);
    }
    return constraint;
  }
}
