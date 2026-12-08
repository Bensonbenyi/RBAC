package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintSupport;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.MutualExclusionParameterParser;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 互斥约束：同一关系集合中列出的成员不能同时存在. */
@Component
public class MutualExclusionConstraint implements RelationConstraint {
  /** 约束类型标识. */
  public static final String TYPE = MutualExclusionParameterParser.TYPE;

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
    // 成员列表的数量、重复和编号合法性由 MutualExclusionParameterParser 校验。
  }

  /**
   * 加入成员时检查集合中是否已经存在另一个互斥成员；移除不会制造冲突.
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
    if (change.kind() == ChangeKind.REMOVE) {
      return Optional.empty();
    }
    Set<Long> members = ConstraintSupport.visibleMembers(definition, snapshot);
    List<?> raw = (List<?>) definition.parameters().get("memberIds");
    List<Long> excluded = raw.stream().map(value -> ((Number) value).longValue()).toList();
    if (!excluded.contains(change.memberId())) {
      return Optional.empty();
    }
    Long existing =
        excluded.stream()
            .filter(id -> !id.equals(change.memberId()))
            .filter(members::contains)
            .findFirst()
            .orElse(null);
    if (existing == null) {
      return Optional.empty();
    }
    return Optional.of(
        ConstraintSupport.violation(
            definition, Map.of("existing", existing, "proposed", change.memberId())));
  }
}
