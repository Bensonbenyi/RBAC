package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.cache.ReactiveCacheInvalidator;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.PermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/** 角色 CRUD、权限授予、继承与有效权限查询的响应式事务脚本. */
@Service
public class ReactiveRoleService {
  private final AuthorizationR2dbcRepository authorization;
  private final UserR2dbcRepository users;
  private final ReactiveAuthzCache cache;
  private final ReactiveAccessPolicy access;
  private final ReactiveConstraintPolicy constraints;
  private final ReactiveDataGuard guard;
  private final ReactiveAuditRecorder audit;
  private final ReactiveCacheInvalidator invalidator;
  private final TransactionalOperator transactions;

  /**
   * 注入角色所需的仓储、策略、审计与事务组件.
   *
   * @param authorization 授权关系仓储
   * @param users 用户仓储
   * @param cache 响应式授权缓存
   * @param access 权限检查组件
   * @param constraints RBAC2 约束策略
   * @param guard 解密与验签组件
   * @param audit 审计记录器
   * @param invalidator 缓存探活与版本递增
   * @param transactions 响应式事务操作器
   */
  public ReactiveRoleService(
      AuthorizationR2dbcRepository authorization,
      UserR2dbcRepository users,
      ReactiveAuthzCache cache,
      ReactiveAccessPolicy access,
      ReactiveConstraintPolicy constraints,
      ReactiveDataGuard guard,
      ReactiveAuditRecorder audit,
      ReactiveCacheInvalidator invalidator,
      TransactionalOperator transactions) {
    this.authorization = authorization;
    this.users = users;
    this.cache = cache;
    this.access = access;
    this.constraints = constraints;
    this.guard = guard;
    this.audit = audit;
    this.invalidator = invalidator;
    this.transactions = transactions;
  }

  /**
   * 分页查询当前部门角色.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 角色分页
   */
  public Mono<Data.Page<Data.Role>> list(Data.Identity actor, int page, int size) {
    return access
        .require(actor, "role.manage")
        .then(
            Mono.zip(
                authorization
                    .pageRoles(actor.departmentId(), size, (long) page * size)
                    .map(row -> new Data.Role(row.id(), row.name()))
                    .collectList(),
                authorization.countRoles(actor.departmentId()),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 创建当前部门角色并递增目录版本.
   *
   * @param actor 当前身份
   * @param command 角色名称
   * @return 新角色
   */
  public Mono<Data.Role> create(Data.Identity actor, Data.Name command) {
    return access
        .require(actor, "role.manage")
        .then(authorization.roleNameExists(command.name()))
        .flatMap(
            exists ->
                exists
                    ? Mono.error(
                        new BusinessException(409, "CONFLICT", "存在关联或重复数据"))
                    : invalidator
                        .requireWritable()
                        .then(
                            transactions.transactional(
                                authorization
                                    .createRole(actor.departmentId(), command.name())
                                    .map(id -> new Data.Role(id, command.name()))))
                        .flatMap(role -> invalidator.bumpCatalog().thenReturn(role)));
  }

  /**
   * 修改角色名称并递增目录版本.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @param command 新名称
   * @return 完成信号
   */
  public Mono<Void> update(Data.Identity actor, Long id, Data.Name command) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(invalidator.requireWritable())
        .then(transactions.transactional(authorization.renameRole(id, command.name())))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 删除角色并递增目录版本.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @return 完成信号
   */
  public Mono<Void> delete(Data.Identity actor, Long id) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(invalidator.requireWritable())
        .then(transactions.transactional(authorization.deleteRole(id)))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 读取并校验当前操作者可管理的角色.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @return 角色行
   */
  private Mono<RoleRow> scopedRole(Data.Identity actor, Long id) {
    return authorization
        .findRole(id)
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(
            role ->
                authorization
                    .roleAssignableToDepartment(actor.departmentId(), id)
                    .flatMap(
                        assignable ->
                            access.requireRoleAssignable(actor, id, assignable).thenReturn(role)));
  }

  /**
   * 查询角色直接权限并逐条验签.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @return 权限列表
   */
  public Mono<List<Data.Permission>> permissions(Data.Identity actor, Long id) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(
            authorization
                .rolePermissionLinks(id)
                .concatMap(
                    link ->
                        guard
                            .verifyRolePermission(id, link.permissionId(), link.hmac())
                            .thenReturn(
                                new Data.Permission(
                                    link.permissionId(),
                                    link.systemId(),
                                    link.code(),
                                    link.name())))
                .collectList());
  }

  /**
   * 授予角色直接权限；约束通过后写入关系与审计，提交后递增目录版本.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @param permissionId 权限编号
   * @return 完成信号
   */
  public Mono<Void> grant(Data.Identity actor, Long id, Long permissionId) {
    return access
        .require(actor, "role.manage")
        .then(invalidator.requireWritable())
        .then(transactions.transactional(changePermission(actor, id, permissionId, true)))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 撤销角色直接权限；约束通过后删除关系与审计，提交后递增目录版本.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @param permissionId 权限编号
   * @return 完成信号
   */
  public Mono<Void> revoke(Data.Identity actor, Long id, Long permissionId) {
    return access
        .require(actor, "role.manage")
        .then(invalidator.requireWritable())
        .then(transactions.transactional(changePermission(actor, id, permissionId, false)))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 事务内锁定角色与权限、求值约束、写入并审计.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @param permissionId 权限编号
   * @param grant true 为授予，false 为撤销
   * @return 完成信号
   */
  private Mono<Void> changePermission(
      Data.Identity actor, Long id, Long permissionId, boolean grant) {
    return authorization
        .lockRole(id)
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(
            roleRow ->
                authorization
                    .roleAssignableToDepartment(actor.departmentId(), id)
                    .flatMap(
                        assignable ->
                            access
                                .requireRoleAssignable(actor, id, assignable)
                                .then(
                                    authorization
                                        .lockPermission(permissionId)
                                        .switchIfEmpty(Mono.error(BusinessException.missing())))
                                .flatMap(
                                    permission ->
                                        currentPermissionIds(id)
                                            .flatMap(
                                                current ->
                                                    applyPermissionChange(
                                                        actor,
                                                        roleRow,
                                                        permission,
                                                        current,
                                                        grant)))));
  }

  /**
   * 读取并验签角色当前直接权限编号集合.
   *
   * @param roleId 角色编号
   * @return 权限编号集合
   */
  private Mono<Set<Long>> currentPermissionIds(Long roleId) {
    return authorization
        .rolePermissionRows(roleId)
        .concatMap(
            row ->
                guard
                    .verifyRolePermission(row.roleId(), row.permissionId(), row.hmac())
                    .thenReturn(row.permissionId()))
        .collect(Collectors.toSet());
  }

  /**
   * 求值约束后写入或删除关系并写入审计.
   *
   * @param actor 当前身份
   * @param role 目标角色
   * @param permission 目标权限
   * @param current 变更前权限编号集合
   * @param grant true 为授予，false 为撤销
   * @return 完成信号
   */
  private Mono<Void> applyPermissionChange(
      Data.Identity actor,
      RoleRow role,
      PermissionRow permission,
      Set<Long> current,
      boolean grant) {
    Data.Role dataRole = new Data.Role(role.id(), role.name());
    ProposedChange change =
        new ProposedChange(
            grant ? ChangeKind.ADD : ChangeKind.REMOVE, role.id(), permission.id());
    Mono<Void> write =
        grant
            ? authorization.insertRolePermission(
                role.id(),
                permission.id(),
                guard.signRolePermission(role.id(), permission.id()))
            : authorization.deleteRolePermission(role.id(), permission.id());
    return constraints
        .checkRolePermission(
            actor, dataRole, permission.systemId(), current, change)
        .then(write)
        .then(recordPermission(actor, dataRole, permission.id(), current, grant, null))
        .onErrorResume(
            RbacConstraintViolationException.class,
            violation ->
                recordPermission(actor, dataRole, permission.id(), current, grant, violation)
                    .then(Mono.error(violation)));
  }

  /**
   * 查询直接继承的基础角色.
   *
   * @param actor 当前身份
   * @param id 高级角色编号
   * @return 基础角色列表
   */
  public Mono<List<Data.Role>> inheritedRoles(Data.Identity actor, Long id) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(
            authorization
                .inheritedRoles(id)
                .map(row -> new Data.Role(row.id(), row.name()))
                .collectList());
  }

  /**
   * 查询直接与继承权限的去重并集，包含关系验签.
   *
   * @param actor 当前身份
   * @param id 角色编号
   * @return 有效权限列表
   */
  public Mono<List<Data.Permission>> effectivePermissions(Data.Identity actor, Long id) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(cache.effectiveRolePermissions(id));
  }

  /**
   * 新增继承边，校验同部门与防环后写入并审计.
   *
   * @param actor 当前身份
   * @param id 高级角色编号
   * @param juniorId 基础角色编号
   * @return 完成信号
   */
  public Mono<Void> inherit(Data.Identity actor, Long id, Long juniorId) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(scopedRole(actor, juniorId))
        .then(invalidator.requireWritable())
        .then(
            transactions.transactional(
                lockInheritanceRoles(id, juniorId)
                    .then(
                        cache
                            .reachableRoleIds(juniorId)
                            .collectList()
                            .flatMap(
                                reachable -> {
                                  if (reachable.contains(id)) {
                                    return Mono.error(
                                        new BusinessException(
                                            409, "ROLE_CYCLE", "角色继承不能形成环"));
                                  }
                                  return authorization
                                      .inheritRole(id, juniorId)
                                      .then(
                                          recordInheritance(
                                              actor,
                                              id,
                                              juniorId,
                                              AuditEventTypes.ROLE_INHERITANCE_ADDED));
                                }))))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 按编号升序锁定继承两端角色，串行化并发防环检查与写入.
   *
   * @param firstId 一端角色编号
   * @param secondId 另一端角色编号
   * @return 加锁完成信号
   */
  private Mono<Void> lockInheritanceRoles(Long firstId, Long secondId) {
    long low = Math.min(firstId, secondId);
    long high = Math.max(firstId, secondId);
    Mono<Void> lowLock =
        authorization
            .lockRole(low)
            .switchIfEmpty(Mono.error(BusinessException.missing()))
            .then();
    if (low == high) {
      return lowLock;
    }
    return lowLock.then(
        authorization
            .lockRole(high)
            .switchIfEmpty(Mono.error(BusinessException.missing()))
            .then());
  }

  /**
   * 删除直接继承边并写入审计.
   *
   * @param actor 当前身份
   * @param id 高级角色编号
   * @param juniorId 基础角色编号
   * @return 完成信号
   */
  public Mono<Void> uninherit(Data.Identity actor, Long id, Long juniorId) {
    return access
        .require(actor, "role.manage")
        .then(scopedRole(actor, id))
        .then(scopedRole(actor, juniorId))
        .then(invalidator.requireWritable())
        .then(
            transactions.transactional(
                authorization
                    .removeInheritance(id, juniorId)
                    .then(
                        recordInheritance(
                            actor,
                            id,
                            juniorId,
                            AuditEventTypes.ROLE_INHERITANCE_REMOVED))))
        .then(Mono.defer(() -> invalidator.bumpCatalog()));
  }

  /**
   * 写入角色权限变更审计，约束拒绝时前后集合相同.
   *
   * @param actor 当前身份
   * @param role 目标角色
   * @param permissionId 目标权限编号
   * @param current 变更前权限集合
   * @param grant 是否为授予关系
   * @param violation 约束拒绝；成功时为 null
   * @return 审计写入完成信号
   */
  private Mono<Void> recordPermission(
      Data.Identity actor,
      Data.Role role,
      Long permissionId,
      Set<Long> current,
      boolean grant,
      RbacConstraintViolationException violation) {
    List<Long> before = current.stream().sorted().toList();
    List<Long> after;
    if (violation != null) {
      after = before;
    } else {
      Set<Long> changed = new TreeSet<>(current);
      if (grant) {
        changed.add(permissionId);
      } else {
        changed.remove(permissionId);
      }
      after = List.copyOf(changed);
    }
    return actorUsername(actor)
        .flatMap(
            username ->
                audit.record(
                    AuditEvent.builder()
                        .event(
                            grant
                                ? AuditEventTypes.ROLE_PERMISSION_GRANTED
                                : AuditEventTypes.ROLE_PERMISSION_REVOKED,
                            violation == null ? AuditEventTypes.SUCCESS : AuditEventTypes.DENY)
                        .actor(actor.userId(), username, actor.departmentId())
                        .targetSystem(actor.systemKey())
                        .scope(actor.departmentId())
                        .action(grant ? "grantPermission" : "revokePermission")
                        .target("ROLE_PERMISSION", role.id() + ":" + permissionId)
                        .changes(Map.of("permissionIds", before), Map.of("permissionIds", after))
                        .reason(violation == null ? null : violation.constraintKey())
                        .build()));
  }

  /**
   * 写入角色继承边变更审计.
   *
   * @param actor 当前身份
   * @param seniorId 高级角色编号
   * @param juniorId 基础角色编号
   * @param eventType 事件类型
   * @return 审计写入完成信号
   */
  private Mono<Void> recordInheritance(
      Data.Identity actor, Long seniorId, Long juniorId, String eventType) {
    return actorUsername(actor)
        .flatMap(
            username ->
                audit.record(
                    AuditEvent.builder()
                        .event(eventType, AuditEventTypes.SUCCESS)
                        .actor(actor.userId(), username, actor.departmentId())
                        .targetSystem(actor.systemKey())
                        .scope(actor.departmentId())
                        .action(
                            eventType.equals(AuditEventTypes.ROLE_INHERITANCE_ADDED)
                                ? "inheritRole"
                                : "uninheritRole")
                        .target("ROLE_INHERITANCE", seniorId + ":" + juniorId)
                        .changes(
                            null, Map.of("seniorRoleId", seniorId, "juniorRoleId", juniorId))
                        .build()));
  }

  /**
   * 读取当前操作者账号名称.
   *
   * @param actor 当前身份
   * @return 账号名称
   */
  private Mono<String> actorUsername(Data.Identity actor) {
    return users
        .findById(actor.userId())
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(guard::verifyUser)
        .map(Data.User::username);
  }
}
