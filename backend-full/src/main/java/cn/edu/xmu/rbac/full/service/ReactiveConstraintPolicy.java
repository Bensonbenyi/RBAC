package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ConstraintR2dbcRepository;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 响应式 RBAC2 约束策略：读取启用定义与关系事实并交给共享内核求值. */
@Component
public class ReactiveConstraintPolicy {
  private static final String USER_ROLE = "USER_ROLE";
  private static final String ROLE_PERMISSION = "ROLE_PERMISSION";

  private final ConstraintRegistry registry;
  private final ConstraintR2dbcRepository definitions;
  private final AuthorizationR2dbcRepository authorization;

  /**
   * 注入约束内核注册表、定义仓储和关系仓储.
   *
   * @param registry 约束策略注册表
   * @param definitions 约束定义仓储
   * @param authorization 关系事实查询仓储
   */
  public ReactiveConstraintPolicy(
      ConstraintRegistry registry,
      ConstraintR2dbcRepository definitions,
      AuthorizationR2dbcRepository authorization) {
    this.registry = registry;
    this.definitions = definitions;
    this.authorization = authorization;
  }

  /**
   * 校验用户角色关系的一次变更.
   *
   * @param actor 当前身份
   * @param user 关系主体用户
   * @param currentRoleIds 当前直接持有的角色编号
   * @param change 准备写入的变更
   * @return 通过时完成，否则发出约束违规异常
   */
  public Mono<Void> checkUserRole(
      Data.Identity actor, Data.User user, Set<Long> currentRoleIds, ProposedChange change) {
    return Mono.defer(
        () -> {
          Set<Long> current = Set.copyOf(currentRoleIds);
          return definitions
              .definitions(USER_ROLE)
              .collectList()
              .flatMap(
                  defs ->
                      authorization
                          .usersOfRole(change.memberId())
                          .collectList()
                          .flatMap(
                              users -> {
                                RelationSnapshot snapshot =
                                    new RelationSnapshot(
                                        USER_ROLE, current, Set.copyOf(users), Map.of());
                                ConstraintContext context =
                                    new ConstraintContext(user.departmentId(), null);
                                return evaluate(defs, context, snapshot, change);
                              }));
        });
  }

  /**
   * 校验角色权限关系的一次变更.
   *
   * @param actor 当前身份
   * @param role 关系主体角色
   * @param systemId 变更权限所属系统
   * @param currentPermissionIds 当前直接持有的权限编号
   * @param change 准备写入的变更
   * @return 通过时完成，否则发出约束违规异常
   */
  public Mono<Void> checkRolePermission(
      Data.Identity actor,
      Data.Role role,
      Long systemId,
      Set<Long> currentPermissionIds,
      ProposedChange change) {
    return Mono.defer(
        () -> {
          Set<Long> current = Set.copyOf(currentPermissionIds);
          return definitions
              .definitions(ROLE_PERMISSION)
              .collectList()
              .flatMap(
                  defs ->
                      authorization
                          .rolesOfPermission(change.memberId())
                          .collectList()
                          .flatMap(
                              roles ->
                                  authorization
                                      .permissionSystems(current)
                                      .flatMap(
                                          systems -> {
                                            RelationSnapshot snapshot =
                                                new RelationSnapshot(
                                                    ROLE_PERMISSION,
                                                    current,
                                                    Set.copyOf(roles),
                                                    systems);
                                            ConstraintContext context =
                                                new ConstraintContext(actor.departmentId(), systemId);
                                            return evaluate(defs, context, snapshot, change);
                                          })));
        });
  }

  /**
   * 按定义编号顺序求值，返回第一条违规.
   *
   * @param definitions 启用的约束定义
   * @param context 范围上下文
   * @param snapshot 当前关系快照
   * @param change 准备写入的变更
   * @return 通过时完成，否则发出约束违规异常
   */
  private Mono<Void> evaluate(
      java.util.List<ConstraintDefinition> definitions,
      ConstraintContext context,
      RelationSnapshot snapshot,
      ProposedChange change) {
    return Flux.fromIterable(definitions)
        .concatMap(
            definition -> {
              if (!applies(definition, context)) {
                return Mono.empty();
              }
              Optional<ConstraintViolation> violation =
                  registry.require(definition.type()).check(definition, snapshot, change, context);
              if (violation.isPresent()) {
                return Mono.error(
                    RbacConstraintViolationException.from(violation.get()));
              }
              return Mono.empty();
            })
        .then();
  }

  /**
   * 判断定义的作用域是否覆盖本次变更.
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
