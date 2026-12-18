package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.service.auth.OperationPermissions;
import cn.edu.xmu.rbac.service.auth.PasswordPolicy;
import cn.edu.xmu.rbac.service.auth.UiPermissions;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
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
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 响应式认证会话、身份查询和权限决策. */
@Service
public class ReactiveAuthService {
  private final UserR2dbcRepository users;
  private final SessionR2dbcRepository sessions;
  private final ReactiveAuthzCache cache;
  private final ReactiveDataGuard guard;
  private final ReactiveAuditRecorder audit;
  private final TransactionalOperator transactions;
  private final PasswordEncoder passwords;
  private final JwtEncoder encoder;
  private final Duration lifetime;
  private final String issuer;

  /**
   * 装配认证所需的仓储、缓存、审计和令牌签发组件.
   *
   * @param users 用户 R2DBC 仓储
   * @param sessions 会话 R2DBC 仓储
   * @param cache 响应式授权缓存
   * @param guard 解密与验签组件
   * @param audit 审计记录器
   * @param transactions 响应式事务操作器
   * @param passwords 密码编码器
   * @param encoder JWT 签发器
   * @param lifetime 令牌有效时长
   * @param issuer 受信任的签发方
   */
  public ReactiveAuthService(
      UserR2dbcRepository users,
      SessionR2dbcRepository sessions,
      ReactiveAuthzCache cache,
      ReactiveDataGuard guard,
      ReactiveAuditRecorder audit,
      TransactionalOperator transactions,
      PasswordEncoder passwords,
      JwtEncoder encoder,
      @Value("${app.jwt.lifetime}") Duration lifetime,
      @Value("${app.jwt.issuer}") String issuer) {
    this.users = users;
    this.sessions = sessions;
    this.cache = cache;
    this.guard = guard;
    this.audit = audit;
    this.transactions = transactions;
    this.passwords = passwords;
    this.encoder = encoder;
    this.lifetime = lifetime;
    this.issuer = issuer;
  }

  /**
   * 登录成功响应.
   *
   * @param accessToken 访问令牌
   * @param tokenType 凭据类型 Bearer
   * @param expiresIn 以秒计的有效期
   */
  public record LoginResult(String accessToken, String tokenType, long expiresIn) {}

  /**
   * 当前身份结果.
   *
   * @param subject 身份标识
   * @param no 工号或学号
   * @param name 解密后的姓名
   * @param departmentId 所属部门编号
   * @param roles 角色名称列表
   * @param permissions 界面权限码列表
   */
  public record CurrentUserResult(
      String subject,
      String no,
      String name,
      Long departmentId,
      List<String> roles,
      List<String> permissions) {}

  /**
   * 验证凭据与登录许可后签发令牌和会话.
   *
   * @param username 唯一登录账号
   * @param password 登录密码
   * @param systems 目标系统列表
   * @return 登录结果
   */
  public Mono<LoginResult> login(String username, String password, List<String> systems) {
    return Mono.defer(
        () -> {
          PasswordPolicy.requireValid(password);
          long start = System.nanoTime();
          Mono<Data.Credential> credential =
              users
                  .findByUsername(username)
                  .flatMap(guard::verifyCredential)
                  .switchIfEmpty(
                      Mono.defer(
                          () ->
                              auditLoginFailure(
                                      username,
                                      systems,
                                      null,
                                      "INVALID_CREDENTIALS",
                                      start)
                                  .then(Mono.error(badCredentials()))));
          return credential.flatMap(
              cred -> {
                String hash = cred.passwordHash();
                Mono<Boolean> matches =
                    PasswordPolicy.isSupportedHash(hash)
                        ? Mono.fromCallable(() -> passwords.matches(password, hash))
                            .subscribeOn(Schedulers.boundedElastic())
                        : Mono.just(false);
                return matches.flatMap(
                    ok -> {
                      if (!ok) {
                        return auditLoginFailure(
                                username,
                                systems,
                                cred.user(),
                                "INVALID_CREDENTIALS",
                                start)
                            .then(Mono.error(badCredentials()));
                      }
                      Data.User user = cred.user();
                      return Flux.fromIterable(systems)
                          .concatMap(
                              system ->
                                  cache
                                      .permissionsForUser(user.id(), system)
                                      .map(permissions -> permissions.contains("login")))
                          .all(Boolean::booleanValue)
                          .flatMap(
                              allowed -> {
                                if (!allowed) {
                                  return auditLoginFailure(
                                          username, systems, user, "LOGIN_NOT_ALLOWED", start)
                                      .then(Mono.error(BusinessException.forbidden()));
                                }
                                return issue(user, systems, start);
                              });
                    });
              });
        });
  }

  /**
   * 创建会话、写入成功审计并签发 JWT；审计失败时事务回滚会话.
   *
   * @param user 已认证用户
   * @param systems 目标系统列表
   * @param start 登录开始时的纳秒时刻
   * @return 登录结果
   */
  private Mono<LoginResult> issue(Data.User user, List<String> systems, long start) {
    return Mono.fromCallable(UUID::randomUUID)
        .subscribeOn(Schedulers.boundedElastic())
        .flatMap(
            sessionId -> {
              String id = sessionId.toString();
              Instant now = Instant.now();
              Instant end = now.plus(lifetime);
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
                              JwsHeader.with(SignatureAlgorithm.RS256).keyId("rbac-v3").build(),
                              claims))
                      .getTokenValue();
              AuditEvent event =
                  AuditEvent.builder()
                      .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
                      .actor(user.id(), user.username(), user.departmentId())
                      .targetSystem(systems.getFirst())
                      .scope(user.departmentId())
                      .action("login")
                      .target("USER", user.id().toString())
                      .duration(millis(start))
                      .build();
              return transactions.transactional(
                  sessions
                      .save(id, user.id(), lifetime.toSeconds())
                      .then(audit.record(event))
                      .thenReturn(new LoginResult(token, "Bearer", lifetime.toSeconds())));
            });
  }

  /**
   * 记录登录失败事件.
   *
   * @param username 提交的账号
   * @param systems 目标系统列表
   * @param user 已确认身份的用户，不存在时为 null
   * @param reason 失败原因码
   * @param start 登录开始时的纳秒时刻
   * @return 审计写入完成信号
   */
  private Mono<Void> auditLoginFailure(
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
    return audit.record(builder.build());
  }

  /**
   * 计算经过的毫秒数.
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
   * @param actor 当前身份
   * @param currentPassword 当前密码
   * @param newPassword 新密码
   * @return 更新完成信号
   */
  public Mono<Void> changePassword(
      Data.Identity actor, String currentPassword, String newPassword) {
    return transactions.transactional(
        users
            .lockById(actor.userId())
            .switchIfEmpty(Mono.error(BusinessException.missing()))
            .flatMap(row -> changePasswordFor(actor, row, currentPassword, newPassword)));
  }

  /**
   * 校验当前密码并写入新哈希、会话撤销和审计.
   *
   * @param actor 当前身份
   * @param row 已锁定用户行
   * @param currentPassword 当前密码
   * @param newPassword 新密码
   * @return 更新完成信号
   */
  private Mono<Void> changePasswordFor(
      Data.Identity actor,
      cn.edu.xmu.rbac.full.persistence.Rows.UserRow row,
      String currentPassword,
      String newPassword) {
    return guard
        .verifyCredential(row)
        .flatMap(
            credential -> {
              String hash = credential.passwordHash();
              Mono<Boolean> matches =
                  currentPassword != null && PasswordPolicy.isSupportedHash(hash)
                      ? Mono.fromCallable(() -> passwords.matches(currentPassword, hash))
                          .subscribeOn(Schedulers.boundedElastic())
                      : Mono.just(false);
              return matches.flatMap(
                  ok -> {
                    if (!ok) {
                      return audit
                          .record(
                              passwordEvent(
                                  actor,
                                  credential.user().username(),
                                  AuditEventTypes.DENY,
                                  "INVALID_CREDENTIALS"))
                          .then(Mono.error(badCredentials()));
                    }
                    PasswordPolicy.requireValid(newPassword);
                    if (currentPassword.equals(newPassword)) {
                      return Mono.error(
                          new BusinessException(
                              400, "INVALID_PASSWORD", "新密码不能与当前密码相同"));
                    }
                    return Mono.fromCallable(() -> passwords.encode(newPassword))
                        .subscribeOn(Schedulers.boundedElastic())
                        .flatMap(
                            newHash ->
                                users
                                    .updatePassword(
                                        actor.userId(),
                                        newHash,
                                        guard.signUser(credential.user(), newHash))
                                    .then(
                                        sessions.revokeAllForUser(
                                            actor.userId(), actor.sessionId()))
                                    .then(
                                        audit.record(
                                            passwordEvent(
                                                actor,
                                                credential.user().username(),
                                                AuditEventTypes.SUCCESS,
                                                null)))
                                    .then());
                  });
            });
  }

  /**
   * 构造改密审计事件.
   *
   * @param actor 当前身份
   * @param username 账号名称
   * @param outcome 结果
   * @param reason 失败原因，成功为 null
   * @return 审计事件
   */
  private static AuditEvent passwordEvent(
      Data.Identity actor, String username, String outcome, String reason) {
    AuditEvent.Builder builder =
        AuditEvent.builder()
            .event(AuditEventTypes.PASSWORD_CHANGED, outcome)
            .actor(actor.userId(), username, actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action("changePassword")
            .target("USER", actor.userId().toString());
    if (reason != null) {
      builder.reason(reason);
    }
    return builder.build();
  }

  /**
   * 读取本人资料、目标系统角色及界面权限.
   *
   * @param actor 当前身份
   * @return 当前身份结果
   */
  public Mono<CurrentUserResult> me(Data.Identity actor) {
    return users
        .findById(actor.userId())
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .flatMap(guard::verifyUser)
        .flatMap(
            user ->
                Mono.zip(
                        roles(actor),
                        cache
                            .permissionsForUser(user.id(), actor.systemKey())
                            .map(
                                permissions ->
                                    permissions.stream()
                                        .filter(
                                            code ->
                                                UiPermissions.contains(actor.systemKey(), code))
                                        .toList()))
                    .map(
                        pair ->
                            new CurrentUserResult(
                                user.id().toString(),
                                user.username(),
                                user.name(),
                                user.departmentId(),
                                pair.getT1(),
                                pair.getT2())));
  }

  /**
   * 按目标系统投影角色名称.
   *
   * @param actor 当前身份
   * @return 角色名称列表
   */
  private Mono<List<String>> roles(Data.Identity actor) {
    return cache
        .rolesForUser(actor.userId())
        .map(
            names -> {
              if (!"course-project-management".equals(actor.systemKey())) {
                return names;
              }
              return names.stream()
                  .map(name -> name.equals("reviewer") || name.equals("viewer") ? "teacher" : name)
                  .filter(List.of("admin", "teacher", "student")::contains)
                  .distinct()
                  .toList();
            });
  }

  /**
   * 撤销当前会话并写入审计.
   *
   * @param actor 当前身份
   * @return 完成信号
   */
  public Mono<Void> logout(Data.Identity actor) {
    AuditEvent event =
        AuditEvent.builder()
            .event(AuditEventTypes.LOGOUT, AuditEventTypes.SUCCESS)
            .actor(actor.userId(), null, actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(actor.departmentId())
            .action("logout")
            .target("SESSION", null)
            .build();
    return transactions.transactional(
        sessions.revoke(actor.sessionId()).then(audit.record(event)).then());
  }

  /**
   * 判断界面权限码是否在目标系统目录内且账号拥有该权限.
   *
   * @param actor 当前身份
   * @param permission 界面权限码
   * @return 允许时为 true
   */
  public Mono<Boolean> uiAllowed(Data.Identity actor, String permission) {
    if (!UiPermissions.contains(actor.systemKey(), permission)) {
      return Mono.just(false);
    }
    return cache
        .permissionsForUser(actor.userId(), actor.systemKey())
        .map(permissions -> permissions.contains(permission));
  }

  /**
   * 解析 API 操作并判断账号是否拥有对应权限.
   *
   * @param actor 当前身份
   * @param operationOrAuthority API 操作标识或权限码
   * @return 允许时为 true
   */
  public Mono<Boolean> apiAllowed(Data.Identity actor, String operationOrAuthority) {
    if ("rbac".equals(actor.systemKey()) && "system.options".equals(operationOrAuthority)) {
      return cache
          .permissionsForUser(actor.userId(), actor.systemKey())
          .map(
              permissions ->
                  permissions.contains("role.manage") || permissions.contains("permission.manage"));
    }
    String code = OperationPermissions.code(actor.systemKey(), operationOrAuthority);
    if (code == null) {
      return Mono.error(
          new BusinessException(404, "API_OPERATION_NOT_FOUND", "没有找到对应的 API 操作"));
    }
    return cache
        .permissionsForUser(actor.userId(), actor.systemKey())
        .map(permissions -> permissions.contains(code));
  }

  /**
   * 列出当前账号在目标系统中可调用的全部 API 全局权限码.
   *
   * @param actor 当前身份
   * @return API 全局权限码列表
   */
  public Mono<List<String>> apiPermissions(Data.Identity actor) {
    return cache
        .permissionsForUser(actor.userId(), actor.systemKey())
        .map(permissions -> OperationPermissions.apiCodes(actor.systemKey(), permissions));
  }

  /**
   * 创建账号凭据错误.
   *
   * @return 401 业务异常
   */
  public static BusinessException badCredentials() {
    return new BusinessException(401, "UNAUTHORIZED", "账号或密码错误");
  }

  /**
   * 创建未认证错误.
   *
   * @return 401 业务异常
   */
  public static BusinessException unauthenticated() {
    return new BusinessException(401, "UNAUTHORIZED", "凭据无效或登录已过期");
  }
}
