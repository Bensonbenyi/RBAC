package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.CardinalityParameterParser;
import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterException;
import cn.edu.xmu.rbac.core.constraint.ConstraintSupport;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 基数约束：限制关系集合中一侧成员的数量上限. */
@Component
public class CardinalityConstraint implements RelationConstraint {
  /** 约束类型标识. */
  public static final String TYPE = CardinalityParameterParser.TYPE;

  /**
   * 返回约束类型.
   *
   * @return 约束类型标识
   */
  @Override
  public String type() {
    return TYPE;
  }

  /**
   * 度量必须与关系类型匹配，系统作用域只适用于角色权限关系.
   *
   * @param definition 待校验的约束定义
   */
  @Override
  public void validateDefinition(ConstraintDefinition definition) {
    String measure = (String) definition.parameters().get("measure");
    if (!compatible(measure, definition.relationType())) {
      throw new ConstraintParameterException("measure", "与关系类型不匹配：" + measure);
    }
    if ("SYSTEM".equals(definition.scopeType())
        && !"ROLE_PERMISSION".equals(definition.relationType())) {
      throw new ConstraintParameterException("scopeType", "系统作用域只适用于角色权限约束");
    }
  }

  /**
   * 判断基数度量是否适用于关系类型.
   *
   * @param measure 基数度量
   * @param relationType 关系类型
   * @return 适用时为 true
   */
  private static boolean compatible(String measure, String relationType) {
    switch (measure) {
      case "ROLES_PER_USER", "USERS_PER_ROLE":
        return "USER_ROLE".equals(relationType);
      case "PERMISSIONS_PER_ROLE", "ROLES_PER_PERMISSION":
        return "ROLE_PERMISSION".equals(relationType);
      default:
        return false;
    }
  }

  /**
   * 按度量选取相关一侧，计算变更后的数量是否超过上限.
   *
   * @param definition 约束定义
   * @param snapshot 当前关系集合快照
   * @param change 准备写入的变更
   * @param context 范围上下文
   * @return 违反时返回判定结果，否则为空
   */
  @Override
  public Optional<ConstraintViolation> check(
      ConstraintDefinition definition,
      RelationSnapshot snapshot,
      ProposedChange change,
      ConstraintContext context) {
    String measure = (String) definition.parameters().get("measure");
    long max = ((Number) definition.parameters().get("max")).longValue();
    boolean primary = "ROLES_PER_USER".equals(measure) || "PERMISSIONS_PER_ROLE".equals(measure);
    Set<Long> members =
        primary
            ? ConstraintSupport.visibleMembers(definition, snapshot)
            : snapshot.counterpartIds();
    Long changedId = primary ? change.memberId() : change.subjectId();
    boolean present = members.contains(changedId);
    long delta = change.kind() == ChangeKind.ADD ? (present ? 0 : 1) : (present ? -1 : 0);
    long after = members.size() + delta;
    if (delta <= 0 || after <= max) {
      return Optional.empty();
    }
    return Optional.of(
        ConstraintSupport.violation(
            definition,
            Map.of(
                "measure",
                measure,
                "max",
                max,
                "current",
                members.size(),
                "after",
                after,
                "proposed",
                changedId)));
  }
}
