package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.Arrays;
import java.util.Objects;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 响应式 RBAC 检查、部门范围约束和授权拒绝审计. */
@Component
public class ReactiveAccessPolicy {
  private final ReactiveAuthzCache cache;
  private final ReactiveAuditRecorder audit;

  /**
   * 注入授权缓存和审计记录器.
   *
   * @param cache 响应式授权缓存
   * @param audit 审计记录器
   */
  public ReactiveAccessPolicy(ReactiveAuthzCache cache, ReactiveAuditRecorder audit) {
    this.cache = cache;
    this.audit = audit;
  }

  /**
   * 要求操作者持有平台目标权限.
   *
   * @param actor 当前已认证身份
   * @param code 权限编码
   * @return 通过时完成，否则记录审计并发出 403
   */
  public Mono<Void> require(Data.Identity actor, String code) {
    if (!"rbac".equals(actor.systemKey())) {
      return deny(actor, "require", "PERMISSION", code, "PERMISSION_DENIED");
    }
    return allowed(actor.userId(), "rbac", code)
        .flatMap(
            permitted ->
                permitted
                    ? Mono.empty()
                    : deny(actor, "require", "PERMISSION", code, "PERMISSION_DENIED"));
  }

  /**
   * 要求操作者持有任一指定平台权限.
   *
   * @param actor 当前已认证身份
   * @param codes 满足其一即可的权限编码
   * @return 通过时完成，否则记录审计并发出 403
   */
  public Mono<Void> requireAny(Data.Identity actor, String... codes) {
    if (!"rbac".equals(actor.systemKey())) {
      return deny(
          actor, "requireAny", "PERMISSION", String.join(",", codes), "PERMISSION_DENIED");
    }
    return Flux.fromArray(codes)
        .concatMap(code -> allowed(actor.userId(), "rbac", code))
        .any(Boolean::booleanValue)
        .flatMap(
            permitted ->
                permitted
                    ? Mono.empty()
                    : deny(
                        actor,
                        "requireAny",
                        "PERMISSION",
                        String.join(",", codes),
                        "PERMISSION_DENIED"));
  }

  /**
   * 检查指定权限是否有效.
   *
   * @param userId 用户编号
   * @param systemKey 系统标识
   * @param code 权限编码
   * @return 拥有该权限时为 true
   */
  public Mono<Boolean> allowed(Long userId, String systemKey, String code) {
    return cache.permissionsForUser(userId, systemKey).map(list -> list.contains(code));
  }

  /**
   * 要求目标部门与操作者所属部门相同.
   *
   * @param actor 当前已认证身份
   * @param departmentId 目标部门编号
   * @return 通过时完成，否则记录审计并发出 403
   */
  public Mono<Void> scope(Data.Identity actor, Long departmentId) {
    if (actor.departmentId() == null || !Objects.equals(actor.departmentId(), departmentId)) {
      return deny(
          actor,
          "scope",
          "DEPARTMENT",
          String.valueOf(departmentId),
          "DEPARTMENT_SCOPE_DENIED");
    }
    return Mono.empty();
  }

  /**
   * 要求角色属于操作者部门可分配集合.
   *
   * @param actor 当前已认证身份
   * @param roleId 角色编号
   * @param assignable 部门可分配关系是否存在
   * @return 通过时完成，否则记录审计并发出 403
   */
  public Mono<Void> requireRoleAssignable(
      Data.Identity actor, Long roleId, boolean assignable) {
    if (assignable) {
      return Mono.empty();
    }
    return deny(
        actor,
        "scope",
        "ROLE_DEPARTMENT",
        String.valueOf(roleId),
        "DEPARTMENT_SCOPE_DENIED");
  }

  /**
   * 写入拒绝事件并按当前部门归档.
   *
   * @param actor 当前已认证身份
   * @param action 触发检查的动作
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param reason 原因码
   * @param <T> 任意返回类型
   * @return 记录审计后发出的 403 错误
   */
  private <T> Mono<T> deny(
      Data.Identity actor, String action, String targetType, String targetId, String reason) {
    return audit
        .record(
            AuditEvent.builder()
                .event(AuditEventTypes.AUTHORIZATION_DENIED, AuditEventTypes.DENY)
                .actor(actor.userId(), null, actor.departmentId())
                .targetSystem(actor.systemKey())
                .scope(actor.departmentId())
                .action(action)
                .target(targetType, targetId)
                .reason(reason)
                .build())
        .then(Mono.error(BusinessException.forbidden()));
  }
}
