package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.CoexistenceParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintSupport;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 共现约束：主体成员存在时，依赖成员必须同时存在. */
@Component
public class CoexistenceConstraint implements RelationConstraint {
  /** 约束类型标识. */
  public static final String TYPE = CoexistenceParameterParser.TYPE;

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
   * 参数在解析阶段已完成校验，类型本身没有额外定义规则.
   *
   * @param definition 待校验的约束定义
   */
  @Override
  public void validateDefinition(ConstraintDefinition definition) {
    // 主体编号和依赖列表由 CoexistenceParameterParser 校验。
  }

  /**
   * 加入主体时检查依赖是否齐全；移除依赖时检查主体是否仍在.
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
    Set<Long> members = ConstraintSupport.visibleMembers(definition, snapshot);
    long ifMemberId = ((Number) definition.parameters().get("ifMemberId")).longValue();
    List<Long> required =
        ((List<?>) definition.parameters().get("requireMemberIds"))
            .stream().map(value -> ((Number) value).longValue()).toList();
    if (change.kind() == ChangeKind.ADD) {
      if (!Long.valueOf(ifMemberId).equals(change.memberId())) {
        return Optional.empty();
      }
      List<Long> missing = required.stream().filter(id -> !members.contains(id)).toList();
      if (missing.isEmpty()) {
        return Optional.empty();
      }
      return Optional.of(
          ConstraintSupport.violation(
              definition,
              Map.of("ifMemberId", ifMemberId, "missing", missing, "proposed", change.memberId())));
    }
    if (Long.valueOf(ifMemberId).equals(change.memberId())
        || !required.contains(change.memberId())
        || !members.contains(ifMemberId)) {
      return Optional.empty();
    }
    return Optional.of(
        ConstraintSupport.violation(
            definition, Map.of("ifMemberId", ifMemberId, "removed", change.memberId())));
  }
}
