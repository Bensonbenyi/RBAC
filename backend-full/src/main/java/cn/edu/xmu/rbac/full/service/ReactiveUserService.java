package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveCacheInvalidator;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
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

/** 用户查询与角色分配/撤销的响应式事务脚本. */
@Service
public class ReactiveUserService {
  private final UserR2dbcRepository users;
  private final AuthorizationR2dbcRepository authorization;
  private final ReactiveAccessPolicy access;
  private final ReactiveConstraintPolicy constraints;
  private final ReactiveDataGuard guard;
  private final ReactiveAuditRecorder audit;
  private final ReactiveCacheInvalidator invalidator;
  private final TransactionalOperator transactions;

  /**
   * 注入用户仓储、授权策略、审计与事务组件.
   *
   * @param users 用户 R2DBC 仓储
   * @param authorization 授权关系 R2DBC 仓储
   * @param access 权限检查组件
   * @param constraints RBAC2 约束策略
   * @param guard 解密与验签组件
   * @param audit 审计记录器
   * @param invalidator 缓存探活与版本递增
   * @param transactions 响应式事务操作器
   */
  public ReactiveUserService(
      UserR2dbcRepository users,
      AuthorizationR2dbcRepository authorization,
      ReactiveAccessPolicy access,
      ReactiveConstraintPolicy constraints,
      ReactiveDataGuard guard,
      ReactiveAuditRecorder audit,
      ReactiveCacheInvalidator invalidator,
      TransactionalOperator transactions) {
    this.users = users;
    this.authorization = authorization;
    this.access = access;
    this.constraints = constraints;
    this.guard = guard;
    this.audit = audit;
    this.invalidator = invalidator;
    this.transactions = transactions;
  }

  /**
   * 分页查询当前部门用户，整页任一签名失败即失败.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 用户分页
   */
  public Mono<Data.Page<Data.User>> list(Data.Identity actor, int page, int size) {
    return access
        .require(actor, "user.view")
        .then(
            Mono.zip(
                users
                    .pageByDepartment(actor.departmentId(), size, (long) page * size)
                    .concatMap(guard::verifyUser)
                    .collectList(),
                users.countByDepartment(actor.departmentId()),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 查询用户已分配的直接角色.
   *
   * @param actor 当前身份
   * @param id 用户编号
   * @return 角色列表
   */
  public Mono<List<Data.Role>> roles(Data.Identity actor, Long id) {
    return access
        .require(actor, "user.role.assign")
        .then(scopedUser(actor, id))
        .then(userRoles(id));
  }

  /**
   * 读取用户并校验部门范围.
   *
   * @param actor 当前身份
   * @param id 用户编号
   * @return 用户资料
   */
  private Mono<Data.User> scopedUser(Data.Identity actor, Long id) {
    return users
        .findById(id)
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(guard::verifyUser)
        .flatMap(
            user -> access.scope(actor, user.departmentId()).thenReturn(user));
  }

  /**
   * 读取用户直接角色并校验每条关系签名.
   *
   * @param userId 用户编号
   * @return 角色列表
   */
  private Mono<List<Data.Role>> userRoles(Long userId) {
    return authorization
        .userRoleLinks(userId)
        .concatMap(
            link ->
                guard
                    .verifyUserRoleLink(userId, link)
                    .thenReturn(
                        new Data.Role(link.roleId(), link.roleName())))
        .collectList();
  }

  /**
   * 在本部门范围内分配角色，先锁用户再锁角色并求值约束.
   *
   * @param actor 当前身份
   * @param userId 用户编号
   * @param roleId 角色编号
   * @return 完成信号
   */
  public Mono<Void> assign(Data.Identity actor, Long userId, Long roleId) {
    return access
        .require(actor, "user.role.assign")
        .then(invalidator.requireWritable())
        .then(transactions.transactional(assignTransaction(actor, userId, roleId, true)))
        .then(Mono.defer(() -> invalidator.bumpUser(userId)));
  }

  /**
   * 撤销用户角色关联，存在共现约束时移除被依赖角色会被拒绝.
   *
   * @param actor 当前身份
   * @param userId 用户编号
   * @param roleId 角色编号
   * @return 完成信号
   */
  public Mono<Void> revoke(Data.Identity actor, Long userId, Long roleId) {
    return access
        .require(actor, "user.role.assign")
        .then(invalidator.requireWritable())
        .then(transactions.transactional(assignTransaction(actor, userId, roleId, false)))
        .then(Mono.defer(() -> invalidator.bumpUser(userId)));
  }

  /**
   * 事务内完成加锁、范围校验、约束求值、写入与审计.
   *
   * @param actor 当前身份
   * @param userId 用户编号
   * @param roleId 角色编号
   * @param add true 为分配，false 为撤销
   * @return 完成信号
   */
  private Mono<Void> assignTransaction(
      Data.Identity actor, Long userId, Long roleId, boolean add) {
    return users
        .lockById(userId)
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(guard::verifyUser)
        .flatMap(
            user ->
                access
                    .scope(actor, user.departmentId())
                    .then(
                        authorization
                            .lockRole(roleId)
                            .switchIfEmpty(Mono.error(BusinessException.missing())))
                    .flatMap(
                        roleRow ->
                            authorization
                                .roleAssignableToDepartment(user.departmentId(), roleId)
                                .flatMap(
                                    assignable ->
                                        access
                                            .requireRoleAssignable(actor, roleId, assignable)
                                            .then(currentRoleIds(userId))
                                            .flatMap(
                                                current ->
                                                    changeRelation(
                                                        actor, user, roleId, current, add)))));
  }

  /**
   * 读取并验签用户当前直接角色编号集合.
   *
   * @param userId 用户编号
   * @return 角色编号集合
   */
  private Mono<Set<Long>> currentRoleIds(Long userId) {
    return authorization
        .userRoleRows(userId)
        .concatMap(
            row ->
                guard.verifyUserRole(row.userId(), row.roleId(), row.hmac())
                    .thenReturn(row.roleId()))
        .collect(Collectors.toSet());
  }

  /**
   * 在约束校验通过后写入或删除关系，并写入成功或拒绝审计.
   *
   * @param actor 当前身份
   * @param user 目标用户
   * @param roleId 目标角色编号
   * @param current 变更前角色编号集合
   * @param add true 为分配，false 为撤销
   * @return 完成信号
   */
  private Mono<Void> changeRelation(
      Data.Identity actor,
      Data.User user,
      Long roleId,
      Set<Long> current,
      boolean add) {
    ProposedChange change =
        new ProposedChange(add ? ChangeKind.ADD : ChangeKind.REMOVE, user.id(), roleId);
    Mono<Void> check = constraints.checkUserRole(actor, user, current, change);
    Mono<Void> write =
        add
            ? authorization.insertUserRole(
                user.id(), roleId, guard.signUserRole(user.id(), roleId))
            : authorization.deleteUserRole(user.id(), roleId);
    return check
        .then(write)
        .then(
            recordUserRole(actor, user, roleId, current, add, null))
        .onErrorResume(
            RbacConstraintViolationException.class,
            violation ->
                recordUserRole(actor, user, roleId, current, add, violation)
                    .then(Mono.error(violation)));
  }

  /**
   * 写入用户角色变更审计，约束拒绝时前后集合相同.
   *
   * @param actor 当前身份
   * @param user 目标用户
   * @param roleId 目标角色编号
   * @param current 变更前角色集合
   * @param add 是否为添加关系
   * @param violation 约束拒绝；成功时为 null
   * @return 审计写入完成信号
   */
  private Mono<Void> recordUserRole(
      Data.Identity actor,
      Data.User user,
      Long roleId,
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
        changed.add(roleId);
      } else {
        changed.remove(roleId);
      }
      after = List.copyOf(changed);
    }
    return actorUsername(actor)
        .flatMap(
            username ->
                audit.record(
                    AuditEvent.builder()
                        .event(
                            add
                                ? AuditEventTypes.USER_ROLE_ASSIGNED
                                : AuditEventTypes.USER_ROLE_REVOKED,
                            violation == null ? AuditEventTypes.SUCCESS : AuditEventTypes.DENY)
                        .actor(actor.userId(), username, actor.departmentId())
                        .targetSystem(actor.systemKey())
                        .scope(user.departmentId())
                        .action(add ? "assignRole" : "revokeRole")
                        .target("USER_ROLE", user.id() + ":" + roleId)
                        .changes(Map.of("roleIds", before), Map.of("roleIds", after))
                        .reason(violation == null ? null : violation.constraintKey())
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
