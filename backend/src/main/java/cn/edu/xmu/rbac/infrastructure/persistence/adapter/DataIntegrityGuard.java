package cn.edu.xmu.rbac.infrastructure.persistence.adapter;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 校验用户资料和两类授权关系的 HMAC；失败记录审计并拒绝读取. */
@Component
public class DataIntegrityGuard {
  private static final Logger log = LoggerFactory.getLogger(DataIntegrityGuard.class);

  private final HmacSigner signer;
  private final AuditRecorder audit;

  /**
   * 注入签名器和审计端口.
   *
   * @param signer HMAC 签名器
   * @param audit 审计事件写入端口
   */
  public DataIntegrityGuard(HmacSigner signer, AuditRecorder audit) {
    this.signer = signer;
    this.audit = audit;
  }

  /**
   * 校验用户资料签名.
   *
   * @param user 已加载用户实体
   */
  public void verifyUser(UserEntity user) {
    check(user.hmacMatches(signer), "USER", String.valueOf(user.getId()));
  }

  /**
   * 校验用户角色关系签名.
   *
   * @param link 已加载用户角色关联
   */
  public void verifyUserRole(UserRoleEntity link) {
    UserRoleEntity.Key key = link.getId();
    check(link.hmacMatches(signer), "USER_ROLE", key.userId() + ":" + key.roleId());
  }

  /**
   * 校验角色权限关系签名.
   *
   * @param link 已加载角色权限关联
   */
  public void verifyRolePermission(RolePermissionEntity link) {
    RolePermissionEntity.Key key = link.getId();
    check(link.hmacMatches(signer), "ROLE_PERMISSION", key.roleId() + ":" + key.permissionId());
  }

  /**
   * 失败时只记录对象类型和主键，不记录字段值.
   *
   * @param valid 签名是否匹配
   * @param targetType 目标类型
   * @param targetId 目标主键
   */
  private void check(boolean valid, String targetType, String targetId) {
    if (!valid) {
      try {
        audit.record(
            AuditEvent.builder()
                .event(AuditEventTypes.INTEGRITY_VIOLATION, AuditEventTypes.ERROR)
                .action("verifyIntegrity")
                .target(targetType, targetId)
                .reason("DATA_INTEGRITY_VIOLATION")
                .build());
      } catch (RuntimeException e) {
        // 审计不可用时仍必须拒绝数据，不能把完整性失败降级成其他错误。
        log.warn(
            "审计写入失败 targetType={} targetId={} error={}",
            targetType,
            targetId,
            e.getClass().getName());
      }
      throw new DataIntegrityException("数据完整性校验失败");
    }
  }
}
