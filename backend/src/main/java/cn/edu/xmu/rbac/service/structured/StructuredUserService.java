package cn.edu.xmu.rbac.service.structured;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.UserUseCase;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** User 用例的结构化事务脚本实现. */
@Service
@Transactional
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "structured")
public class StructuredUserService implements UserUseCase {
  private final ManagementStore store;
  private final AccessPolicy access;
  private final Rbac2Policy policy;

  /**
   * 注入用户所需的协作组件.
   *
   * @param store 管理数据读写端口
   * @param access 检查目标许可和部门归属的组件
   * @param policy 校验关系约束的领域策略
   */
  public StructuredUserService(ManagementStore store, AccessPolicy access, Rbac2Policy policy) {
    this.store = store;
    this.access = access;
    this.policy = policy;
  }

  /**
   * 读取并校验当前操作者可管理的用户.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 用户编号
   * @return 目标用户的数据
   */
  private Data.User scoped(Data.Identity actor, Long id) {
    Data.User user = store.user(id);
    access.scope(actor, user.departmentId());
    return user;
  }

  /**
   * 分页查询用户.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  public Data.Page<Data.User> list(Data.Identity actor, int page, int size) {
    access.require(actor, "user.view");
    return store.users(actor.departmentId(), page, size);
  }

  /**
   * 查询用户已分配角色.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 用户编号
   * @return 满足查询条件的角色列表
   */
  public List<Data.Role> roles(Data.Identity actor, Long id) {
    access.require(actor, "user.role.assign");
    scoped(actor, id);
    return store.userRoles(id);
  }

  /**
   * 在本部门范围内分配角色，先锁用户再读取当前集合并求值.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void assign(Data.Identity actor, Long userId, Long roleId) {
    access.require(actor, "user.role.assign");
    store.lockUser(userId);
    Data.User user = scoped(actor, userId);
    store.lockRole(roleId);
    Data.Role role = store.role(roleId);
    access.scope(actor, role.departmentId());
    Set<Long> current =
        store.userRoles(userId).stream().map(Data.Role::id).collect(Collectors.toSet());
    policy.checkUserRole(actor, user, current, new ProposedChange(ChangeKind.ADD, userId, roleId));
    store.assignRole(userId, roleId);
  }

  /**
   * 撤销指定授权关联，存在共现约束时移除被依赖角色会被拒绝.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void revoke(Data.Identity actor, Long userId, Long roleId) {
    access.require(actor, "user.role.assign");
    store.lockUser(userId);
    Data.User user = scoped(actor, userId);
    store.lockRole(roleId);
    Data.Role role = store.role(roleId);
    access.scope(actor, role.departmentId());
    Set<Long> current =
        store.userRoles(userId).stream().map(Data.Role::id).collect(Collectors.toSet());
    policy.checkUserRole(
        actor, user, current, new ProposedChange(ChangeKind.REMOVE, userId, roleId));
    store.revokeRole(userId, roleId);
  }
}
