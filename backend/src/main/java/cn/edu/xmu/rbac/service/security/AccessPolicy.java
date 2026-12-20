package cn.edu.xmu.rbac.service.security;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import java.util.Arrays;
import java.util.Objects;
import org.springframework.stereotype.Component;

/** 实时 RBAC 检查及本部门范围约束. */
@Component
public class AccessPolicy {
  private final EffectiveAccessStore effectiveAccess;
  private final AuditRecorder audit;

  /**
   * 注入当前模块所需的协作组件.
   *
   * @param effectiveAccess 查询角色继承与有效权限的端口
   * @param audit 审计事件写入端口
   */
  public AccessPolicy(EffectiveAccessStore effectiveAccess, AuditRecorder audit) {
    this.effectiveAccess = effectiveAccess;
    this.audit = audit;
  }

  /**
   * 要求操作者持有平台目标权限，并实时查询有效授权.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param code 当前系统的权限编码
   * @throws BusinessException 目标系统或所需权限不符合用例要求
   */
  public void require(Data.Identity actor, String code) {
    if (!"rbac".equals(actor.systemKey()) || !allowed(actor.userId(), "rbac", code)) {
      throw deny(actor, "require", "PERMISSION", code, "PERMISSION_DENIED");
    }
  }

  /**
   * 要求操作者持有任一指定平台权限.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param codes 满足其一即可的权限编码
   * @throws BusinessException 目标系统或全部权限不符合用例要求
   */
  public void requireAny(Data.Identity actor, String... codes) {
    boolean permitted =
        "rbac".equals(actor.systemKey())
            && Arrays.stream(codes).anyMatch(code -> allowed(actor.userId(), "rbac", code));
    if (!permitted) {
      throw deny(actor, "requireAny", "PERMISSION", String.join(",", codes), "PERMISSION_DENIED");
    }
  }

  /**
   * 检查指定权限是否有效.
   *
   * @param userId 用户的唯一编号
   * @param systemKey 当前业务系统的唯一标识
   * @param code 当前系统的权限编码
   * @return 符合目标系统的许可条件时为 true
   */
  public boolean allowed(Long userId, String systemKey, String code) {
    return effectiveAccess.permissionsForUser(userId, systemKey).contains(code);
  }

  /**
   * 要求目标部门与操作者所属部门相同.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param departmentId 所属部门编号
   * @throws BusinessException 操作者没有所属部门或目标属于其他部门
   */
  public void scope(Data.Identity actor, Long departmentId) {
    if (actor.departmentId() == null || !Objects.equals(actor.departmentId(), departmentId)) {
      throw deny(
          actor, "scope", "DEPARTMENT", String.valueOf(departmentId), "DEPARTMENT_SCOPE_DENIED");
    }
  }

  /**
   * 要求角色属于操作者部门可分配集合.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param roleId 角色编号
   * @param assignable 部门可分配关系是否存在
   * @throws BusinessException 角色不在本部门可分配范围
   */
  public void requireRoleAssignable(Data.Identity actor, Long roleId, boolean assignable) {
    if (!assignable) {
      throw deny(
          actor, "scope", "ROLE_DEPARTMENT", String.valueOf(roleId), "DEPARTMENT_SCOPE_DENIED");
    }
  }

  /**
   * 写入拒绝事件并按部门范围归档.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param action 触发检查的动作
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param reason 原因码
   * @return 调用方直接抛出的 403 异常
   */
  private BusinessException deny(
      Data.Identity actor, String action, String targetType, String targetId, String reason) {
    audit.record(
        AuditEvent.builder()
            .event(AuditEventTypes.AUTHORIZATION_DENIED, AuditEventTypes.DENY)
            .actor(actor.userId(), null, actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action(action)
            .target(targetType, targetId)
            .reason(reason)
            .build());
    return BusinessException.forbidden();
  }
}
