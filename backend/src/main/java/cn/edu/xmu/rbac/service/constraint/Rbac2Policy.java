package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.Set;

/** 业务服务接入 RBAC2 约束的领域策略端口. */
public interface Rbac2Policy {
  /**
   * 校验用户角色关系的一次变更.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param user 关系主体用户
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param change 准备写入的变更
   */
  void checkUserRole(
      Data.Identity actor, Data.User user, Set<Long> currentRoleIds, ProposedChange change);

  /**
   * 校验角色权限关系的一次变更.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param role 关系主体角色
   * @param systemId 变更权限所属系统
   * @param currentPermissionIds 角色当前直接持有的权限编号
   * @param change 准备写入的变更
   */
  void checkRolePermission(
      Data.Identity actor,
      Data.Role role,
      Long systemId,
      Set<Long> currentPermissionIds,
      ProposedChange change);
}
