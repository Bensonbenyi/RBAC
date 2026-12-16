package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.BcryptHashes;
import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRoleLinkRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRow;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.Data;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** 解密用户资料并校验用户、用户角色与角色权限签名；失败写审计后拒绝读取. */
@Component
public class ReactiveDataGuard {
  private static final Logger log = LoggerFactory.getLogger(ReactiveDataGuard.class);

  private final AesGcmCipher cipher;
  private final HmacSigner signer;
  private final ReactiveAuditRecorder audit;

  /**
   * 注入加密原语与审计记录器.
   *
   * @param cipher AES-GCM 编解码器
   * @param signer HMAC 签名器
   * @param audit 响应式审计记录器
   */
  public ReactiveDataGuard(
      AesGcmCipher cipher, HmacSigner signer, ReactiveAuditRecorder audit) {
    this.cipher = cipher;
    this.signer = signer;
    this.audit = audit;
  }

  /**
   * 解密并校验用户资料签名.
   *
   * @param row 数据库用户行
   * @return 验签并解密后的用户
   */
  public Mono<Data.User> verifyUser(UserRow row) {
    return Mono.defer(
        () -> {
          String name;
          String phone;
          try {
            name = cipher.decrypt(row.name());
            phone = cipher.decrypt(row.phone());
          } catch (DataIntegrityException e) {
            return failure("USER", String.valueOf(row.id()));
          }
          String expected =
              signer.signUser(
                  row.id(), row.username(), name, phone, row.departmentId(), row.passwordHash());
          if (!signer.matches(expected, row.userHmac())) {
            return failure("USER", String.valueOf(row.id()));
          }
          return Mono.just(
              new Data.User(
                  row.id(), row.username(), name, phone, row.departmentId()));
        });
  }

  /**
   * 校验登录凭据；密码哈希格式不支持时与 MVC 一致跳过用户签名，交给登录流程返回 401.
   *
   * @param row 数据库用户行
   * @return 用户资料与密码哈希
   */
  public Mono<Data.Credential> verifyCredential(UserRow row) {
    return Mono.defer(
        () -> {
          String name;
          String phone;
          try {
            name = cipher.decrypt(row.name());
            phone = cipher.decrypt(row.phone());
          } catch (DataIntegrityException e) {
            return failure("USER", String.valueOf(row.id()));
          }
          if (BcryptHashes.isSupported(row.passwordHash())) {
            String expected =
                signer.signUser(
                    row.id(),
                    row.username(),
                    name,
                    phone,
                    row.departmentId(),
                    row.passwordHash());
            if (!signer.matches(expected, row.userHmac())) {
              return failure("USER", String.valueOf(row.id()));
            }
          }
          return Mono.just(
              new Data.Credential(
                  new Data.User(row.id(), row.username(), name, phone, row.departmentId()),
                  row.passwordHash()));
        });
  }

  /**
   * 校验用户角色关系签名.
   *
   * @param userId 用户编号
   * @param roleId 角色编号
   * @param hmac 数据库中的关系签名
   * @return 验签完成信号；失败时发出完整性异常
   */
  public Mono<Void> verifyUserRole(Long userId, Long roleId, String hmac) {
    String expected = signer.signUserRole(userId, roleId);
    if (signer.matches(expected, hmac)) {
      return Mono.empty();
    }
    return failure("USER_ROLE", userId + ":" + roleId);
  }

  /**
   * 校验用户角色联表行签名.
   *
   * @param userId 用户编号
   * @param link 联表行
   * @return 验签完成信号
   */
  public Mono<Void> verifyUserRoleLink(Long userId, UserRoleLinkRow link) {
    return verifyUserRole(userId, link.roleId(), link.hmac());
  }

  /**
   * 校验角色权限关系签名.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @param hmac 数据库中的关系签名
   * @return 验签完成信号
   */
  public Mono<Void> verifyRolePermission(Long roleId, Long permissionId, String hmac) {
    String expected = signer.signRolePermission(roleId, permissionId);
    if (signer.matches(expected, hmac)) {
      return Mono.empty();
    }
    return failure("ROLE_PERMISSION", roleId + ":" + permissionId);
  }

  /**
   * 计算包含新字段的用户签名.
   *
   * @param user 用户资料
   * @param passwordHash 新的 BCrypt 哈希
   * @return 用户签名
   */
  public String signUser(Data.User user, String passwordHash) {
    return signer.signUser(
        user.id(),
        user.username(),
        user.name(),
        user.phone(),
        user.departmentId(),
        passwordHash);
  }

  /**
   * 生成用户角色签名.
   *
   * @param userId 用户编号
   * @param roleId 角色编号
   * @return 关系签名
   */
  public String signUserRole(Long userId, Long roleId) {
    return signer.signUserRole(userId, roleId);
  }

  /**
   * 生成角色权限签名.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @return 关系签名
   */
  public String signRolePermission(Long roleId, Long permissionId) {
    return signer.signRolePermission(roleId, permissionId);
  }

  /**
   * 尽力记录完整性失败审计后发出完整性异常；审计失败不能把完整性失败降级.
   *
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param <T> 任意返回类型
   * @return 发出完整性异常的错误信号
   */
  private <T> Mono<T> failure(String targetType, String targetId) {
    return audit
        .record(
            AuditEvent.builder()
                .event(AuditEventTypes.INTEGRITY_VIOLATION, AuditEventTypes.ERROR)
                .action("verifyIntegrity")
                .target(targetType, targetId)
                .reason("DATA_INTEGRITY_VIOLATION")
                .build())
        .onErrorResume(
            error -> {
              log.warn(
                  "审计写入失败 targetType={} targetId={} error={}",
                  targetType,
                  targetId,
                  error.getClass().getName());
              return Mono.empty();
            })
        .then(Mono.error(new DataIntegrityException("数据完整性校验失败")));
  }
}
