package cn.edu.xmu.rbac.service.ddd.domain;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.Objects;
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
   * 角色必须与用户属于同一部门，关联唯一性由数据库保证.
   *
   * @param role 拟分配的角色
   * @throws BusinessException 角色归属与用户所属部门不同
   */
  public void requireRoleInDepartment(Data.Role role) {
    if (!Objects.equals(data.departmentId(), role.departmentId())) {
      throw BusinessException.forbidden();
    }
  }

  /**
   * 分配角色：先校验部门，再交给约束策略判定.
   *
   * @param target 拟分配的角色
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void assign(
      Data.Role target, Set<Long> currentRoleIds, Rbac2Policy policy, Data.Identity actor) {
    requireRoleInDepartment(target);
    policy.checkUserRole(
        actor, data, currentRoleIds, new ProposedChange(ChangeKind.ADD, data.id(), target.id()));
  }

  /**
   * 撤销角色：先校验部门，再交给约束策略判定.
   *
   * @param target 拟撤销的角色
   * @param currentRoleIds 用户当前直接持有的角色编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void revoke(
      Data.Role target, Set<Long> currentRoleIds, Rbac2Policy policy, Data.Identity actor) {
    requireRoleInDepartment(target);
    policy.checkUserRole(
        actor, data, currentRoleIds, new ProposedChange(ChangeKind.REMOVE, data.id(), target.id()));
  }
}
