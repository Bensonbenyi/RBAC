package cn.edu.xmu.rbac.service.ddd.domain;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.role.RoleHierarchy;
import java.util.Set;

/** 角色领域对象，维护同部门、无环继承和关系约束. */
public class Role {
  private final Data.Role data;

  /**
   * 注入角色所需的协作组件.
   *
   * @param data 构造领域对象时使用的共享数据快照
   */
  public Role(Data.Role data) {
    this.data = data;
  }

  /**
   * 基础角色必须在当前部门可分配集合内，且不能经继承关系到达当前角色.
   *
   * @param baseRole 拟继承的基础角色
   * @param assignable 部门是否允许分配该基础角色
   * @param reachableRoles 从基础角色出发可到达的角色编号集合
   * @throws BusinessException 越出部门可分配范围或形成继承环
   */
  public void requireBaseRole(Data.Role baseRole, boolean assignable, Set<Long> reachableRoles) {
    if (!assignable) {
      throw BusinessException.forbidden();
    }
    RoleHierarchy.requireAcyclic(reachableRoles, data.id());
  }

  /**
   * 授予权限：交给约束策略判定后再由应用服务写入关联.
   *
   * @param target 拟授予的权限
   * @param systemId 目标权限所属系统
   * @param currentPermissionIds 角色当前直接持有的权限编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void grant(
      Data.Permission target,
      Long systemId,
      Set<Long> currentPermissionIds,
      Rbac2Policy policy,
      Data.Identity actor) {
    policy.checkRolePermission(
        actor,
        data,
        systemId,
        currentPermissionIds,
        new ProposedChange(ChangeKind.ADD, data.id(), target.id()));
  }

  /**
   * 撤销权限：交给约束策略判定后再由应用服务删除关联.
   *
   * @param target 拟撤销的权限
   * @param systemId 目标权限所属系统
   * @param currentPermissionIds 角色当前直接持有的权限编号
   * @param policy 关系约束策略
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  public void revoke(
      Data.Permission target,
      Long systemId,
      Set<Long> currentPermissionIds,
      Rbac2Policy policy,
      Data.Identity actor) {
    policy.checkRolePermission(
        actor,
        data,
        systemId,
        currentPermissionIds,
        new ProposedChange(ChangeKind.REMOVE, data.id(), target.id()));
  }
}
