package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/** 约束实现共享的集合范围过滤. */
public final class ConstraintSupport {
  /** 隐藏工具类构造入口. */
  private ConstraintSupport() {}

  /**
   * 按系统作用域过滤主体一侧的当前成员.
   *
   * @param definition 约束定义
   * @param snapshot 当前关系集合快照
   * @return 参与该约束求值的成员集合
   */
  public static Set<Long> visibleMembers(
      ConstraintDefinition definition, RelationSnapshot snapshot) {
    if (!"SYSTEM".equals(definition.scopeType())) {
      return snapshot.memberIds();
    }
    return snapshot.memberIds().stream()
        .filter(id -> Objects.equals(snapshot.systemIds().get(id), definition.scopeRef()))
        .collect(Collectors.toUnmodifiableSet());
  }

  /**
   * 构造统一的约束违规结果.
   *
   * @param definition 约束定义
   * @param details 结构化判定细节
   * @return 约束违规结果
   */
  public static ConstraintViolation violation(
      ConstraintDefinition definition, Map<String, Object> details) {
    return new ConstraintViolation(
        definition.id(), definition.key(), definition.type(), "违反约束：" + definition.name(), details);
  }
}
