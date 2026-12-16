package cn.edu.xmu.rbac.full.security;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRequestContext;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.full.service.ReactiveAuthService;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import io.r2dbc.spi.R2dbcException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.WebFilter;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** 校验 Bearer 令牌、会话、用户签名和目标系统登录许可的响应式过滤器. */
public class ReactiveBearerFilter implements WebFilter {
  /** 交换属性中保存当前身份的键. */
  public static final String IDENTITY_ATTR = "rbac.full.identity";

  private static final Logger log = LoggerFactory.getLogger(ReactiveBearerFilter.class);
  private final ReactiveJwtDecoder decoder;
  private final SessionR2dbcRepository sessions;
  private final UserR2dbcRepository users;
  private final ReactiveDataGuard guard;
  private final ReactiveAuthzCache cache;
  private final ReactiveAuditRecorder audit;
  private final JsonMapper json = JsonMapper.builder().build();

  /**
   * 注入令牌解码、会话、用户、验签、缓存和审计组件.
   *
   * @param decoder 响应式 JWT 解码器
   * @param sessions 会话 R2DBC 仓储
   * @param users 用户 R2DBC 仓储
   * @param guard 解密与验签组件
   * @param cache 响应式授权缓存
   * @param audit 审计记录器
   */
  public ReactiveBearerFilter(
      ReactiveJwtDecoder decoder,
      SessionR2dbcRepository sessions,
      UserR2dbcRepository users,
      ReactiveDataGuard guard,
      ReactiveAuthzCache cache,
      ReactiveAuditRecorder audit) {
    this.decoder = decoder;
    this.sessions = sessions;
    this.users = users;
    this.guard = guard;
    this.cache = cache;
    this.audit = audit;
  }

  /**
   * 为请求建立审计关联上下文并执行鉴权.
   *
   * @param exchange 当前交换
   * @param chain 后续过滤器链
   * @return 响应完成信号
   */
  @Override
  public Mono<Void> filter(ServerWebExchange exchange, WebFilterChain chain) {
    ReactiveAuditRequestContext.RequestInfo info = ReactiveAuditRequestContext.from(exchange);
    return handle(exchange, chain)
        .contextWrite(context -> ReactiveAuditRequestContext.with(context, info));
  }

  /**
   * 判断是否无需认证的公开路径.
   *
   * @param path 请求路径
   * @return 公开路径时为 true
   */
  private static boolean open(String path) {
    return path.equals("/auth/login")
        || path.equals("/actuator/health")
        || path.startsWith("/actuator/health/");
  }

  /**
   * 处理公开路径、预检请求和需要认证的请求.
   *
   * @param exchange 当前交换
   * @param chain 后续过滤器链
   * @return 响应完成信号
   */
  private Mono<Void> handle(ServerWebExchange exchange, WebFilterChain chain) {
    var request = exchange.getRequest();
    String path = request.getPath().pathWithinApplication().value();
    if (open(path) || preflight(request)) {
      return chain.filter(exchange);
    }
    return authenticate(exchange, path)
        .onErrorResume(error -> writeFailure(exchange, error, path).then(Mono.empty()))
        .flatMap(
            identity -> {
              exchange.getAttributes().put(IDENTITY_ATTR, identity);
              return chain.filter(exchange);
            });
  }

  /**
   * 判断是否为跨域预检请求.
   *
   * @param request 当前请求
   * @return 预检请求时为 true
   */
  private static boolean preflight(org.springframework.http.server.reactive.ServerHttpRequest request) {
    return request.getMethod() == HttpMethod.OPTIONS
        && request.getHeaders().getFirst(HttpHeaders.ORIGIN) != null
        && request.getHeaders().getFirst(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD) != null;
  }

  /**
   * 验证令牌、会话、用户和目标系统许可，返回可信身份.
   *
   * @param exchange 当前交换
   * @param path 请求路径
   * @return 已认证身份
   */
  private Mono<Data.Identity> authenticate(ServerWebExchange exchange, String path) {
    var request = exchange.getRequest();
    String header = request.getHeaders().getFirst(HttpHeaders.AUTHORIZATION);
    if (header == null || !header.startsWith("Bearer ")) {
      return Mono.error(ReactiveAuthService.unauthenticated());
    }
    return decoder
        .decode(header.substring(7))
        .onErrorMap(error -> ReactiveAuthService.unauthenticated())
        .flatMap(
            token -> {
              if (token.getAudience().isEmpty()
                  || token.getId() == null
                  || token.getExpiresAt() == null) {
                return Mono.error(ReactiveAuthService.unauthenticated());
              }
              return sessions
                  .findCheck(token.getId())
                  .switchIfEmpty(Mono.error(ReactiveAuthService.unauthenticated()))
                  .flatMap(
                      session -> {
                        if (session.revoked()
                            || session.expired()
                            || !Objects.equals(session.userId().toString(), token.getSubject())) {
                          return Mono.error(ReactiveAuthService.unauthenticated());
                        }
                        return users
                            .findById(session.userId())
                            .switchIfEmpty(Mono.error(ReactiveAuthService.unauthenticated()))
                            .flatMap(guard::verifyUser)
                            .flatMap(user -> authorize(request, path, token, user));
                      });
            });
  }

  /**
   * 检查令牌受众、目标系统和登录许可.
   *
   * @param request 当前请求
   * @param path 请求路径
   * @param token 已验签令牌
   * @param user 已验证用户
   * @return 可信身份
   */
  private Mono<Data.Identity> authorize(
      org.springframework.http.server.reactive.ServerHttpRequest request,
      String path,
      Jwt token,
      Data.User user) {
    String target = request.getHeaders().getFirst("X-Target-System");
    if (target == null) {
      target = token.getAudience().getFirst();
    }
    boolean logout = path.equals("/auth/logout") && request.getMethod() == HttpMethod.POST;
    if (!token.getAudience().contains(target)) {
      return denied(user, target, request, path, "TARGET_NOT_ALLOWED");
    }
    String system = target;
    Mono<Boolean> allowed =
        logout
            ? Mono.just(true)
            : cache
                .permissionsForUser(user.id(), system)
                .map(permissions -> permissions.contains("login"));
    return allowed.flatMap(
        permitted -> {
          if (!permitted) {
            return denied(user, system, request, path, "LOGIN_NOT_ALLOWED");
          }
          return Mono.just(
              new Data.Identity(user.id(), user.departmentId(), system, token.getId()));
        });
  }

  /**
   * 记录目标系统或登录许可拒绝事件后发出 403.
   *
   * @param user 已认证用户
   * @param target 目标系统
   * @param request 当前请求
   * @param path 请求路径
   * @param reason 原因码
   * @param <T> 返回类型
   * @return 403 错误信号
   */
  private <T> Mono<T> denied(
      Data.User user,
      String target,
      org.springframework.http.server.reactive.ServerHttpRequest request,
      String path,
      String reason) {
    return audit
        .record(
            AuditEvent.builder()
                .event(AuditEventTypes.AUTHORIZATION_DENIED, AuditEventTypes.DENY)
                .actor(user.id(), user.username(), user.departmentId())
                .targetSystem(target)
                .scope(user.departmentId())
                .action(request.getMethod().name() + " " + path)
                .target("SYSTEM", target)
                .reason(reason)
                .build())
        .then(Mono.error(BusinessException.forbidden()));
  }

  /**
   * 按过滤层错误契约写入 JSON 响应.
   *
   * @param exchange 当前交换
   * @param error 原始异常
   * @param path 请求路径
   * @return 写入完成信号
   */
  private Mono<Void> writeFailure(ServerWebExchange exchange, Throwable error, String path) {
    if (exchange.getResponse().isCommitted()) {
      return Mono.error(error);
    }
    if (error instanceof BusinessException business) {
      return writeError(exchange, business.status(), business.code(), business.getMessage());
    }
    if (error instanceof DataIntegrityException || DataIntegrityException.isPresent(error)) {
      return writeError(exchange, 500, "DATA_INTEGRITY_VIOLATION", "数据完整性校验失败");
    }
    if (error instanceof DataAccessException || error instanceof R2dbcException) {
      String code =
          path.startsWith("/auth/") ? "IDENTITY_SERVICE_UNAVAILABLE" : "SERVICE_UNAVAILABLE";
      return writeError(exchange, 503, code, "身份服务暂不可用");
    }
    log.error("满血模型过滤器未处理异常", error);
    return writeError(exchange, 500, "INTERNAL_ERROR", "服务处理失败");
  }

  /**
   * 写入固定 JSON 错误体.
   *
   * @param exchange 当前交换
   * @param status HTTP 状态码
   * @param code 业务错误码
   * @param message 错误说明
   * @return 写入完成信号
   */
  private Mono<Void> writeError(
      ServerWebExchange exchange, int status, String code, String message) {
    var response = exchange.getResponse();
    response.setStatusCode(HttpStatus.valueOf(status));
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    byte[] bytes =
        json.writeValueAsString(Map.of("code", code, "message", message))
            .getBytes(StandardCharsets.UTF_8);
    DataBuffer buffer = response.bufferFactory().wrap(bytes);
    return response.writeWith(Mono.just(buffer));
  }
}
