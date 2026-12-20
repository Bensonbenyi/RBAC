package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import cn.edu.xmu.rbac.service.port.ConstraintStore;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.RelationFactStore;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 取定义、筛作用域、调用注册表并抛出违规的约束策略实现. */
@Component
public class DefaultRbac2Policy implements Rbac2Policy {
  private static final String USER_ROLE = "USER_ROLE";
  private static final String ROLE_PERMISSION = "ROLE_PERMISSION";

  private final ConstraintRegistry registry;
  private final ConstraintStore definitions;
  private final RelationFactStore facts;

  /**
   * 注入约束注册表和关系事实查询.
   *
   * @param registry 约束求值策略注册表
   * @param definitions 约束定义持久化端口
   * @param facts 反向关系与权限系统归属查询
   */
  public DefaultRbac2Policy(
      ConstraintRegistry registry, ConstraintStore definitions, RelationFactStore facts) {
    this.registry = registry;
    this.definitions = definitions;
    this.facts = facts;
  }

  /**
   * 校验用户角色关系的一次变更.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param user 关系主体用户
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param change 准备写入的变更
   */
  @Override
  public void checkUserRole(
      Data.Identity actor, Data.User user, Set<Long> currentRoleIds, ProposedChange change) {
    RelationSnapshot snapshot =
        new RelationSnapshot(
            USER_ROLE, Set.copyOf(currentRoleIds), facts.usersOfRole(change.memberId()), Map.of());
    check(USER_ROLE, new ConstraintContext(user.departmentId(), null), snapshot, change);
  }

  /**
   * 校验角色权限关系的一次变更.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param role 关系主体角色
   * @param systemId 变更权限所属系统
   * @param currentPermissionIds 角色当前直接持有的权限编号
   * @param change 准备写入的变更
   */
  @Override
  public void checkRolePermission(
      Data.Identity actor,
      Data.Role role,
      Long systemId,
      Set<Long> currentPermissionIds,
      ProposedChange change) {
    RelationSnapshot snapshot =
        new RelationSnapshot(
            ROLE_PERMISSION,
            Set.copyOf(currentPermissionIds),
            facts.rolesOfPermission(change.memberId()),
            facts.permissionSystems(currentPermissionIds));
    check(ROLE_PERMISSION, new ConstraintContext(actor.departmentId(), systemId), snapshot, change);
  }

  /**
   * 按定义编号顺序求值，返回第一条违规.
   *
   * @param relationType 关系类型
   * @param context 范围上下文
   * @param snapshot 当前关系集合快照
   * @param change 准备写入的变更
   * @throws RbacConstraintViolationException 任意一条约束拒绝本次变更
   */
  private void check(
      String relationType,
      ConstraintContext context,
      RelationSnapshot snapshot,
      ProposedChange change) {
    for (ConstraintDefinition definition : definitions.definitions(relationType)) {
      if (!applies(definition, context)) {
        continue;
      }
      Optional<ConstraintViolation> violation =
          registry.require(definition.type()).check(definition, snapshot, change, context);
      if (violation.isPresent()) {
        throw RbacConstraintViolationException.from(violation.get());
      }
    }
  }

  /**
   * 判断定义的作用域是否覆盖本次变更.
   *
   * <p>作用域只决定定义是否参与本次求值：GLOBAL 始终参与，DEPARTMENT 按主体部门匹配，SYSTEM 按目标权限所属系统匹配。成员计数的范围过滤只发生在 SYSTEM
   * 作用域，由 {@link cn.edu.xmu.rbac.core.constraint.ConstraintSupport#visibleMembers} 完成。
   *
   * @param definition 约束定义
   * @param context 范围上下文
   * @return 覆盖时为 true
   */
  private static boolean applies(ConstraintDefinition definition, ConstraintContext context) {
    return switch (definition.scopeType()) {
      case "GLOBAL" -> true;
      case "DEPARTMENT" -> Objects.equals(definition.scopeRef(), context.departmentId());
      case "SYSTEM" -> Objects.equals(definition.scopeRef(), context.systemId());
      default -> false;
    };
  }
}
