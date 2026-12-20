package cn.edu.xmu.rbac.service.ddd;

import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.ddd.domain.User;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.AuthzChangedEvent;
import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.UserUseCase;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** User 用例的 DDD 应用服务实现. */
@Service
@Transactional
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DddUserService implements UserUseCase {
  private final ManagementStore store;
  private final AccessPolicy access;
  private final Rbac2Policy policy;
  private final AuditRecorder audit;
  private final AuthzInvalidator invalidator;
  private final ApplicationEventPublisher events;

  /**
   * 注入用户所需的协作组件.
   *
   * @param store 管理数据读写端口
   * @param access 检查目标许可和部门归属的组件
   * @param policy 校验关系约束的领域策略
   * @param audit 审计事件写入端口
   * @param invalidator 写前探活
   * @param events 发布提交后失效的领域事件
   */
  public DddUserService(
      ManagementStore store,
      AccessPolicy access,
      Rbac2Policy policy,
      AuditRecorder audit,
      AuthzInvalidator invalidator,
      ApplicationEventPublisher events) {
    this.store = store;
    this.access = access;
    this.policy = policy;
    this.audit = audit;
    this.invalidator = invalidator;
    this.events = events;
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
   * 在本部门范围内分配角色，先锁用户再读取当前集合并交给聚合方法.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void assign(Data.Identity actor, Long userId, Long roleId) {
    access.require(actor, "user.role.assign");
    invalidator.requireWritable();
    store.lockUser(userId);
    Data.User userData = scoped(actor, userId);
    User user = new User(userData);
    store.lockRole(roleId);
    Data.Role role = store.role(roleId);
    Set<Long> current =
        store.userRoles(userId).stream().map(Data.Role::id).collect(Collectors.toSet());
    boolean assignable = store.roleAssignableToDepartment(userData.departmentId(), roleId);
    try {
      user.assign(role, assignable, current, policy, actor);
    } catch (RbacConstraintViolationException e) {
      record(actor, userData, roleId, current, AuditEventTypes.USER_ROLE_ASSIGNED, true, e);
      throw e;
    }
    store.assignRole(userId, roleId);
    events.publishEvent(AuthzChangedEvent.user(userId));
    record(actor, userData, roleId, current, AuditEventTypes.USER_ROLE_ASSIGNED, true, null);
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
    invalidator.requireWritable();
    store.lockUser(userId);
    Data.User userData = scoped(actor, userId);
    User user = new User(userData);
    store.lockRole(roleId);
    Data.Role role = store.role(roleId);
    Set<Long> current =
        store.userRoles(userId).stream().map(Data.Role::id).collect(Collectors.toSet());
    boolean assignable = store.roleAssignableToDepartment(userData.departmentId(), roleId);
    try {
      user.revoke(role, assignable, current, policy, actor);
    } catch (RbacConstraintViolationException e) {
      record(actor, userData, roleId, current, AuditEventTypes.USER_ROLE_REVOKED, false, e);
      throw e;
    }
    store.revokeRole(userId, roleId);
    events.publishEvent(AuthzChangedEvent.user(userId));
    record(actor, userData, roleId, current, AuditEventTypes.USER_ROLE_REVOKED, false, null);
  }

  /**
   * 写入用户角色变更结果；约束拒绝时前后集合相同.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param user 目标用户
   * @param roleId 目标角色编号
   * @param current 变更前角色集合
   * @param eventType 事件类型
   * @param add 是否为添加关系
   * @param violation 约束拒绝；成功时为 null
   */
  private void record(
      Data.Identity actor,
      Data.User user,
      Long roleId,
      Set<Long> current,
      String eventType,
      boolean add,
      RbacConstraintViolationException violation) {
    List<Long> before = current.stream().sorted().toList();
    List<Long> after;
    if (violation != null) {
      after = before;
    } else {
      Set<Long> changed = new TreeSet<>(current);
      if (add) {
        changed.add(roleId);
      } else {
        changed.remove(roleId);
      }
      after = List.copyOf(changed);
    }
    audit.record(
        AuditEvent.builder()
            .event(eventType, violation == null ? AuditEventTypes.SUCCESS : AuditEventTypes.DENY)
            .actor(actor.userId(), store.user(actor.userId()).username(), actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(user.departmentId())
            .action(add ? "assignRole" : "revokeRole")
            .target("USER_ROLE", user.id() + ":" + roleId)
            .changes(Map.of("roleIds", before), Map.of("roleIds", after))
            .reason(violation == null ? null : violation.constraintKey())
            .build());
  }
}
