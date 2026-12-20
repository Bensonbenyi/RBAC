package cn.edu.xmu.rbac.service.ddd.domain;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.Set;

/** 用户聚合，校验可分配角色的部门与关系约束. */
public class User {
  private final Data.User data;

  /**
   * 注入用户所需的协作组件.
   *
   * @param data 构造领域对象时使用的共享数据快照
   */
  public User(Data.User data) {
    this.data = data;
  }

  /**
   * 角色必须属于用户部门可分配集合，关联唯一性由数据库保证.
   *
   * @param assignable 部门与角色的可分配关系是否存在
   * @throws BusinessException 角色不在用户部门的可分配范围
   */
  public void requireRoleAssignable(boolean assignable) {
    if (!assignable) {
      throw BusinessException.forbidden();
    }
  }

  /**
   * 分配角色：先校验部门，再交给约束策略判定.
   *
   * @param target 拟分配的角色
   * @param assignable 部门是否允许分配该角色
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void assign(
      Data.Role target,
      boolean assignable,
      Set<Long> currentRoleIds,
      Rbac2Policy policy,
      Data.Identity actor) {
    requireRoleAssignable(assignable);
    policy.checkUserRole(
        actor, data, currentRoleIds, new ProposedChange(ChangeKind.ADD, data.id(), target.id()));
  }

  /**
   * 撤销角色：先校验部门，再交给约束策略判定.
   *
   * @param target 拟撤销的角色
   * @param assignable 部门是否允许分配该角色
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void revoke(
      Data.Role target,
      boolean assignable,
      Set<Long> currentRoleIds,
      Rbac2Policy policy,
      Data.Identity actor) {
    requireRoleAssignable(assignable);
    policy.checkUserRole(
        actor, data, currentRoleIds, new ProposedChange(ChangeKind.REMOVE, data.id(), target.id()));
  }
}
