package cn.edu.xmu.rbac.service.ddd;

import cn.edu.xmu.rbac.service.constraint.Rbac2Policy;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.ddd.domain.Role;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.AuthzChangedEvent;
import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.RoleUseCase;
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

/** Role 用例的 DDD 应用服务实现. */
@Service
@Transactional
@ConditionalOnProperty(name = "app.backend-strategy", havingValue = "ddd")
public class DddRoleService implements RoleUseCase {
  private final ManagementStore store;
  private final EffectiveAccessStore effectiveAccess;
  private final AccessPolicy access;
  private final Rbac2Policy policy;
  private final AuditRecorder audit;
  private final AuthzInvalidator invalidator;
  private final ApplicationEventPublisher events;

  /**
   * 组装角色写入、有效权限查询、部门范围校验和关系约束.
   *
   * @param store 管理数据读写端口
   * @param effectiveAccess 查询角色继承与有效权限的端口
   * @param access 检查目标许可和部门归属的组件
   * @param policy 校验关系约束的领域策略
   * @param audit 审计事件写入端口
   * @param invalidator 写前探活
   * @param events 发布提交后失效的领域事件
   */
  public DddRoleService(
      ManagementStore store,
      EffectiveAccessStore effectiveAccess,
      AccessPolicy access,
      Rbac2Policy policy,
      AuditRecorder audit,
      AuthzInvalidator invalidator,
      ApplicationEventPublisher events) {
    this.store = store;
    this.effectiveAccess = effectiveAccess;
    this.access = access;
    this.policy = policy;
    this.audit = audit;
    this.invalidator = invalidator;
    this.events = events;
  }

  /**
   * 读取并校验当前操作者可管理的角色.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @return 目标角色的数据
   */
  private Data.Role scoped(Data.Identity actor, Long id) {
    Data.Role role = store.role(id);
    access.requireRoleAssignable(
        actor, id, store.roleAssignableToDepartment(actor.departmentId(), id));
    return role;
  }

  /**
   * 分页查询角色.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  public Data.Page<Data.Role> list(Data.Identity actor, int page, int size) {
    access.require(actor, "role.manage");
    return store.roles(actor.departmentId(), page, size);
  }

  /**
   * 校验输入后创建对象.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param command 包含角色名称的用例输入
   * @return 目标角色的数据
   */
  public Data.Role create(Data.Identity actor, Data.Name command) {
    access.require(actor, "role.manage");
    invalidator.requireWritable();
    Data.Role role = store.createRole(actor.departmentId(), command.name());
    events.publishEvent(AuthzChangedEvent.catalog());
    return role;
  }

  /**
   * 修改白名单字段并保持归属不变.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @param command 包含角色名称的用例输入
   */
  public void update(Data.Identity actor, Long id, Data.Name command) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    invalidator.requireWritable();
    store.renameRole(id, command.name());
    events.publishEvent(AuthzChangedEvent.catalog());
  }

  /**
   * 检查引用关系后删除对象.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   */
  public void delete(Data.Identity actor, Long id) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    invalidator.requireWritable();
    store.deleteRole(id);
    events.publishEvent(AuthzChangedEvent.catalog());
  }

  /**
   * 查询角色已授予权限.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @return 满足查询条件的权限列表
   */
  public List<Data.Permission> permissions(Data.Identity actor, Long id) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    return store.rolePermissions(id);
  }

  /**
   * 写入直接授权，先锁角色再读取当前集合并交给聚合方法.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @param permissionId 权限的唯一编号
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void grant(Data.Identity actor, Long id, Long permissionId) {
    access.require(actor, "role.manage");
    invalidator.requireWritable();
    store.lockRole(id);
    Data.Role roleData = scoped(actor, id);
    Role role = new Role(roleData);
    store.lockPermission(permissionId);
    Data.Permission permission = store.permission(permissionId);
    Set<Long> current =
        store.rolePermissions(id).stream().map(Data.Permission::id).collect(Collectors.toSet());
    try {
      role.grant(permission, permission.systemId(), current, policy, actor);
    } catch (RbacConstraintViolationException e) {
      recordPermission(actor, roleData, permissionId, current, true, e);
      throw e;
    }
    store.grantPermission(id, permissionId);
    events.publishEvent(AuthzChangedEvent.catalog());
    recordPermission(actor, roleData, permissionId, current, true, null);
  }

  /**
   * 撤销指定授权关联，存在共现约束时移除被依赖权限会被拒绝.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @param permissionId 权限的唯一编号
   */
  @Transactional(isolation = Isolation.READ_COMMITTED)
  public void revoke(Data.Identity actor, Long id, Long permissionId) {
    access.require(actor, "role.manage");
    invalidator.requireWritable();
    store.lockRole(id);
    Data.Role roleData = scoped(actor, id);
    Role role = new Role(roleData);
    store.lockPermission(permissionId);
    Data.Permission permission = store.permission(permissionId);
    Set<Long> current =
        store.rolePermissions(id).stream().map(Data.Permission::id).collect(Collectors.toSet());
    try {
      role.revoke(permission, permission.systemId(), current, policy, actor);
    } catch (RbacConstraintViolationException e) {
      recordPermission(actor, roleData, permissionId, current, false, e);
      throw e;
    }
    store.revokePermission(id, permissionId);
    events.publishEvent(AuthzChangedEvent.catalog());
    recordPermission(actor, roleData, permissionId, current, false, null);
  }

  /**
   * 查询直接基础角色，归属与其他角色操作一致.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 高级角色的编号
   * @return 满足查询条件的角色列表
   */
  public List<Data.Role> inheritedRoles(Data.Identity actor, Long id) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    return store.inheritedRoles(id);
  }

  /**
   * 权限并集包含所有可达基础角色，删除继承边后下次查询即生效.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 角色编号
   * @return 满足查询条件的权限列表
   */
  public List<Data.Permission> effectivePermissions(Data.Identity actor, Long id) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    return effectiveAccess.effectiveRolePermissions(id);
  }

  /**
   * 校验同部门并检查添加继承边后是否形成环.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 高级角色的编号
   * @param juniorId 基础角色的唯一编号
   */
  public void inherit(Data.Identity actor, Long id, Long juniorId) {
    access.require(actor, "role.manage");
    invalidator.requireWritable();
    var role = new Role(scoped(actor, id));
    var junior = store.role(juniorId);
    role.requireBaseRole(
        junior,
        store.roleAssignableToDepartment(actor.departmentId(), juniorId),
        effectiveAccess.reachableRoles(List.of(juniorId)));
    store.inheritRole(id, juniorId);
    events.publishEvent(AuthzChangedEvent.catalog());
    recordInheritance(actor, id, juniorId, AuditEventTypes.ROLE_INHERITANCE_ADDED);
  }

  /**
   * 移除一条直接继承边；其他继承路径仍然有效，重复移除保持幂等.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 高级角色的编号
   * @param juniorId 基础角色的唯一编号
   */
  public void uninherit(Data.Identity actor, Long id, Long juniorId) {
    access.require(actor, "role.manage");
    scoped(actor, id);
    scoped(actor, juniorId);
    invalidator.requireWritable();
    store.removeInheritance(id, juniorId);
    events.publishEvent(AuthzChangedEvent.catalog());
    recordInheritance(actor, id, juniorId, AuditEventTypes.ROLE_INHERITANCE_REMOVED);
  }

  /**
   * 写入角色权限变更；约束拒绝时前后集合相同.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param role 目标角色
   * @param permissionId 目标权限编号
   * @param current 变更前权限集合
   * @param add 是否为授予关系
   * @param violation 约束拒绝；成功时为 null
   */
  private void recordPermission(
      Data.Identity actor,
      Data.Role role,
      Long permissionId,
      Set<Long> current,
      boolean add,
      RbacConstraintViolationException violation) {
    List<Long> before = current.stream().sorted().toList();
    List<Long> after;
    if (violation != null) {
      after = before;
    } else {
      Set<Long> changed = new TreeSet<>(current);
      if (add) {
        changed.add(permissionId);
      } else {
        changed.remove(permissionId);
      }
      after = List.copyOf(changed);
    }
    audit.record(
        AuditEvent.builder()
            .event(
                add
                    ? AuditEventTypes.ROLE_PERMISSION_GRANTED
                    : AuditEventTypes.ROLE_PERMISSION_REVOKED,
                violation == null ? AuditEventTypes.SUCCESS : AuditEventTypes.DENY)
            .actor(actor.userId(), store.user(actor.userId()).username(), actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action(add ? "grantPermission" : "revokePermission")
            .target("ROLE_PERMISSION", role.id() + ":" + permissionId)
            .changes(Map.of("permissionIds", before), Map.of("permissionIds", after))
            .reason(violation == null ? null : violation.constraintKey())
            .build());
  }

  /**
   * 写入角色继承边变更.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param seniorId 高级角色编号
   * @param juniorId 基础角色编号
   * @param eventType 事件类型
   */
  private void recordInheritance(
      Data.Identity actor, Long seniorId, Long juniorId, String eventType) {
    audit.record(
        AuditEvent.builder()
            .event(eventType, AuditEventTypes.SUCCESS)
            .actor(actor.userId(), store.user(actor.userId()).username(), actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action(
                eventType.equals(AuditEventTypes.ROLE_INHERITANCE_ADDED)
                    ? "inheritRole"
                    : "uninheritRole")
            .target("ROLE_INHERITANCE", seniorId + ":" + juniorId)
            .changes(null, Map.of("seniorRoleId", seniorId, "juniorRoleId", juniorId))
            .build());
  }
}
