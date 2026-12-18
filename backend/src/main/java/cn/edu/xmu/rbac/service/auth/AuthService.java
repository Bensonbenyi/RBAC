package cn.edu.xmu.rbac.service.auth;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.SessionStore;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 认证会话、身份查询和独立权限决策. */
@Service
public class AuthService {
  private final ManagementStore store;
  private final EffectiveAccessStore effectiveAccess;
  private final SessionStore sessions;
  private final AccessPolicy access;
  private final JwtEncoder encoder;
  private final Duration lifetime;
  private final String issuer;
  private final PasswordEncoder passwords;
  private final AuditRecorder audit;

  /**
   * 装配当前授权查询、会话记录及令牌签发.
   *
   * @param store 管理数据读写端口
   * @param effectiveAccess 查询角色继承与有效权限的端口
   * @param sessions 查询和撤销登录会话的端口
   * @param access 检查目标许可和部门归属的组件
   * @param encoder 签发 JWT 的组件
   * @param lifetime 访问令牌有效时长
   * @param issuer 受信任的令牌签发方标识
   * @param passwords 密码哈希校验组件
   * @param audit 审计事件写入端口
   */
  public AuthService(
      ManagementStore store,
      EffectiveAccessStore effectiveAccess,
      SessionStore sessions,
      AccessPolicy access,
      JwtEncoder encoder,
      @Value("${app.jwt.lifetime}") Duration lifetime,
      @Value("${app.jwt.issuer}") String issuer,
      PasswordEncoder passwords,
      AuditRecorder audit) {
    this.store = store;
    this.effectiveAccess = effectiveAccess;
    this.sessions = sessions;
    this.access = access;
    this.encoder = encoder;
    this.lifetime = lifetime;
    this.issuer = issuer;
    this.passwords = passwords;
    this.audit = audit;
  }

  /**
   * 成功响应包含令牌、凭据类型和秒级有效期.
   *
   * @param accessToken 签发的访问令牌
   * @param tokenType 凭据类型 Bearer
   * @param expiresIn 以秒计的令牌有效时间
   */
  public record LoginResult(String accessToken, String tokenType, long expiresIn) {}

  /**
   * 当前身份及目标系统可用的界面权限.
   *
   * @param subject 登录账号的统一身份标识
   * @param no 统一身份目录中的工号或学号
   * @param name 用于展示的记录名称
   * @param departmentId 所属部门编号
   * @param roles 角色名称列表
   * @param permissions 目标系统有效的界面权限码列表
   */
  public record CurrentUserResult(
      String subject,
      String no,
      String name,
      Long departmentId,
      List<String> roles,
      List<String> permissions) {}

  /**
   * 验证账号和目标系统登录许可并签发身份凭据.
   *
   * @param username 唯一登录账号
   * @param password 登录密码，初始值等于手机号
   * @param systems 拟访问的系统标识列表，首项是默认目标
   * @return 签发的 Bearer 令牌及有效期
   * @throws BusinessException 账号凭据无效或账号未获目标系统登录许可
   */
  @Transactional
  public LoginResult login(String username, String password, List<String> systems) {
    PasswordPolicy.requireValid(password);
    long start = System.nanoTime();
    Data.Credential credential;
    try {
      credential = store.credentials(username);
    } catch (BusinessException e) {
      auditLoginFailure(username, systems, null, "INVALID_CREDENTIALS", start);
      throw badCredentials();
    }
    if (!PasswordPolicy.isSupportedHash(credential.passwordHash())
        || !passwords.matches(password, credential.passwordHash())) {
      auditLoginFailure(username, systems, credential.user(), "INVALID_CREDENTIALS", start);
      throw badCredentials();
    }
    Data.User user = credential.user();
    if (!systems.stream().allMatch(system -> access.allowed(user.id(), system, "login"))) {
      auditLoginFailure(username, systems, user, "LOGIN_NOT_ALLOWED", start);
      throw BusinessException.forbidden();
    }
    String id = UUID.randomUUID().toString();
    Instant now = Instant.now();
    Instant end = now.plus(lifetime);
    sessions.save(new SessionStore.Session(id, user.id(), end, null));
    JwtClaimsSet claims =
        JwtClaimsSet.builder()
            .issuer(issuer)
            .subject(user.id().toString())
            .audience(systems)
            .id(id)
            .issuedAt(now)
            .expiresAt(end)
            .build();
    String token =
        encoder
            .encode(
                JwtEncoderParameters.from(
                    JwsHeader.with(SignatureAlgorithm.RS256).keyId("rbac-v3").build(), claims))
            .getTokenValue();
    audit.record(
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
            .actor(user.id(), user.username(), user.departmentId())
            .targetSystem(systems.getFirst())
            .scope(user.departmentId())
            .action("login")
            .target("USER", user.id().toString())
            .duration(millis(start))
            .build());
    return new LoginResult(token, "Bearer", lifetime.toSeconds());
  }

  /**
   * 登录失败同样写入安全事件；审计不可用时由记录器抛出 503.
   *
   * @param username 提交的登录账号
   * @param systems 目标系统列表
   * @param user 已确认身份的用户；账号不存在时为 null
   * @param reason 失败原因码
   * @param start 登录开始时的纳秒时刻
   */
  private void auditLoginFailure(
      String username, List<String> systems, Data.User user, String reason, long start) {
    AuditEvent.Builder builder =
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_FAILURE, AuditEventTypes.DENY)
            .actor(
                user == null ? null : user.id(),
                username,
                user == null ? null : user.departmentId())
            .targetSystem(systems.getFirst())
            .action("login")
            .target("USER", username)
            .reason(reason)
            .duration(millis(start));
    if (user != null) {
      builder.scope(user.departmentId());
    }
    audit.record(builder.build());
  }

  /**
   * 计算从开始时刻到现在的毫秒数.
   *
   * @param start 开始时的纳秒时刻
   * @return 经过的毫秒数
   */
  private static long millis(long start) {
    return (System.nanoTime() - start) / 1_000_000;
  }

  /**
   * 校验当前密码并更新哈希，撤销其他会话但保留当前会话.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param currentPassword 当前密码
   * @param newPassword 新密码
   * @throws BusinessException 当前密码错误或新密码不符合规则
   */
  @Transactional
  public void changePassword(Data.Identity actor, String currentPassword, String newPassword) {
    store.lockUser(actor.userId());
    Data.Credential credential = store.credential(actor.userId());
    if (currentPassword == null
        || !PasswordPolicy.isSupportedHash(credential.passwordHash())
        || !passwords.matches(currentPassword, credential.passwordHash())) {
      audit.record(
          AuditEvent.builder()
              .event(AuditEventTypes.PASSWORD_CHANGED, AuditEventTypes.DENY)
              .actor(actor.userId(), credential.user().username(), actor.departmentId())
              .targetSystem(actor.systemKey())
              .scope(actor.departmentId())
              .action("changePassword")
              .target("USER", actor.userId().toString())
              .reason("INVALID_CREDENTIALS")
              .build());
      throw badCredentials();
    }
    PasswordPolicy.requireValid(newPassword);
    if (currentPassword.equals(newPassword)) {
      throw new BusinessException(400, "INVALID_PASSWORD", "新密码不能与当前密码相同");
    }
    store.updatePassword(actor.userId(), passwords.encode(newPassword));
    sessions.revokeAllForUser(actor.userId(), actor.sessionId(), Instant.now());
    audit.record(
        AuditEvent.builder()
            .event(AuditEventTypes.PASSWORD_CHANGED, AuditEventTypes.SUCCESS)
            .actor(actor.userId(), credential.user().username(), actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action("changePassword")
            .target("USER", actor.userId().toString())
            .build());
  }

  /**
   * 读取本人资料及当前系统界面权限.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @return 当前账号资料、角色及目标系统界面权限
   */
  public CurrentUserResult me(Data.Identity actor) {
    Data.User user = store.user(actor.userId());
    return new CurrentUserResult(
        user.id().toString(),
        user.username(),
        user.name(),
        user.departmentId(),
        roles(actor),
        effectiveAccess.permissionsForUser(user.id(), actor.systemKey()).stream()
            .filter(code -> UiPermissions.contains(actor.systemKey(), code))
            .toList());
  }

  /**
   * 按目标系统投影角色，课程系统只接收契约定义的身份角色.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @return 转换后的角色名称
   */
  private List<String> roles(Data.Identity actor) {
    List<String> names = effectiveAccess.rolesForUser(actor.userId());
    if (!"course-project-management".equals(actor.systemKey())) {
      return names;
    }
    return names.stream()
        .map(name -> name.equals("reviewer") || name.equals("viewer") ? "teacher" : name)
        .filter(List.of("admin", "teacher", "student")::contains)
        .distinct()
        .toList();
  }

  /**
   * 撤销当前会话，所有目标系统共用同一令牌标识.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   */
  @Transactional
  public void logout(Data.Identity actor) {
    sessions.revoke(actor.sessionId(), Instant.now());
    audit.record(
        AuditEvent.builder()
            .event(AuditEventTypes.LOGOUT, AuditEventTypes.SUCCESS)
            .actor(actor.userId(), null, actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action("logout")
            .target("SESSION", null)
            .build());
  }

  /**
   * 界面检查只接受当前系统的界面码；API 码不会打开界面控件.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param permission 待检查的界面权限码
   * @return 符合目标系统的许可条件时为 true
   */
  public boolean uiAllowed(Data.Identity actor, String permission) {
    return UiPermissions.contains(actor.systemKey(), permission) && allowed(actor, permission);
  }

  /**
   * 授权入口在服务层；操作映射与界面权限各自独立.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param operationOrAuthority API 操作的唯一标识或课程系统 AuthorityCodes 权限码
   * @return 符合目标系统的许可条件时为 true
   * @throws BusinessException 目标系统未登记指定操作或权限码
   */
  public boolean apiAllowed(Data.Identity actor, String operationOrAuthority) {
    if ("rbac".equals(actor.systemKey()) && "system.options".equals(operationOrAuthority)) {
      return allowed(actor, "role.manage") || allowed(actor, "permission.manage");
    }
    String code = OperationPermissions.code(actor.systemKey(), operationOrAuthority);
    if (code == null) {
      throw new BusinessException(404, "API_OPERATION_NOT_FOUND", "没有找到对应的 API 操作");
    }
    return allowed(actor, code);
  }

  /**
   * 列出当前账号在目标系统中可调用的全部 API 全局权限码.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @return 剔除界面权限码后的 API 全局权限码，升序排列
   */
  public List<String> apiPermissions(Data.Identity actor) {
    return OperationPermissions.apiCodes(
        actor.systemKey(),
        effectiveAccess.permissionsForUser(actor.userId(), actor.systemKey()));
  }

  /**
   * 检查指定权限是否有效.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param permission 待检查的界面权限码
   * @return 符合目标系统的许可条件时为 true
   */
  private boolean allowed(Data.Identity actor, String permission) {
    return access.allowed(actor.userId(), actor.systemKey(), permission);
  }

  /**
   * 创建账号凭据验证错误.
   *
   * @return 对应业务失败原因的异常
   */
  private static BusinessException badCredentials() {
    return new BusinessException(401, "UNAUTHORIZED", "账号或密码错误");
  }

  /**
   * 无效或已撤销的令牌使用相同的身份错误.
   *
   * @return 对应业务失败原因的异常
   */
  public static BusinessException unauthenticated() {
    return new BusinessException(401, "UNAUTHORIZED", "凭据无效或登录已过期");
  }
}
