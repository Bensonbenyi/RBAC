package cn.edu.xmu.rbac.full.api.auth;

import cn.edu.xmu.rbac.full.api.auth.dto.LoginDTO;
import cn.edu.xmu.rbac.full.api.auth.dto.PasswordChangeDTO;
import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs.AllowedVO;
import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs.ApiAuthorityListVO;
import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs.ApiAuthorityVO;
import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs.CurrentUserVO;
import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs.LoginVO;
import cn.edu.xmu.rbac.full.api.support.RequestSupport;
import cn.edu.xmu.rbac.full.service.ReactiveAuthService;
import cn.edu.xmu.rbac.service.port.Data;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Mono;

/** 高频认证链路的 WebFlux 函数式处理器. */
@Component
public class AuthHandler {
  private final ReactiveAuthService auth;
  private final RequestSupport support;

  /**
   * 注入认证服务和请求校验支持.
   *
   * @param auth 响应式认证服务
   * @param support 请求校验与身份读取
   */
  public AuthHandler(ReactiveAuthService auth, RequestSupport support) {
    this.auth = auth;
    this.support = support;
  }

  /**
   * 登录并返回访问令牌.
   *
   * @param request 当前请求
   * @return 登录响应
   */
  public Mono<ServerResponse> login(ServerRequest request) {
    return Mono.defer(
        () ->
            support
                .body(request, LoginDTO.class)
                .flatMap(
                    body ->
                        auth.login(body.username(), body.password(), body.systems())
                            .flatMap(
                                result ->
                                    ok(
                                        new LoginVO(
                                            result.accessToken(),
                                            result.tokenType(),
                                            result.expiresIn())))));
  }

  /**
   * 查询当前身份、角色和界面权限.
   *
   * @param request 当前请求
   * @return 身份响应
   */
  public Mono<ServerResponse> me(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          return auth
              .me(identity)
              .map(
                  result ->
                      new CurrentUserVO(
                          result.subject(),
                          result.no(),
                          result.name(),
                          result.departmentId(),
                          result.roles(),
                          result.permissions()))
              .flatMap(this::ok);
        });
  }

  /**
   * 查询当前账号能否使用指定界面权限.
   *
   * @param request 当前请求
   * @return 许可响应
   */
  public Mono<ServerResponse> uiPermission(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          String permission = request.pathVariable("permission");
          if (permission == null || permission.isBlank()) {
            return Mono.error(support.invalid(request));
          }
          return auth
              .uiAllowed(identity, permission)
              .map(AllowedVO::new)
              .flatMap(this::ok);
        });
  }

  /**
   * 查询当前账号能否执行 API 操作.
   *
   * @param request 当前请求
   * @return 操作许可响应
   */
  public Mono<ServerResponse> apiPermission(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          String operation = request.pathVariable("operationId");
          if (operation == null || operation.isBlank() || operation.length() > 128) {
            return Mono.error(support.invalid(request));
          }
          return auth
              .apiAllowed(identity, operation)
              .map(allowed -> new ApiAuthorityVO(operation, allowed))
              .flatMap(this::ok);
        });
  }

  /**
   * 列出当前账号在目标系统中可调用的全部 API 全局权限码.
   *
   * @param request 当前请求
   * @return 权限码列表响应
   */
  public Mono<ServerResponse> apiPermissions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          return auth.apiPermissions(identity).map(ApiAuthorityListVO::new).flatMap(this::ok);
        });
  }

  /**
   * 撤销当前会话.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> logout(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          return auth.logout(identity).then(ServerResponse.noContent().build());
        });
  }

  /**
   * 修改密码并撤销其他会话.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> changePassword(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          return support
              .body(request, PasswordChangeDTO.class)
              .flatMap(
                  body ->
                      auth.changePassword(
                          identity, body.currentPassword(), body.newPassword()))
              .then(ServerResponse.noContent().build());
        });
  }

  /**
   * 构造 JSON 200 响应.
   *
   * @param body 响应对象
   * @return 响应信号
   */
  private Mono<ServerResponse> ok(Object body) {
    return ServerResponse.ok().contentType(MediaType.APPLICATION_JSON).bodyValue(body);
  }
}
