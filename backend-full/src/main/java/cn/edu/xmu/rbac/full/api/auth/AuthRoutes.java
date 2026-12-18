package cn.edu.xmu.rbac.full.api.auth;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;

/** 高频认证链路的函数式路由. */
@Configuration
public class AuthRoutes {
  /**
   * 注册认证与会话路由.
   *
   * @param handler 认证处理器
   * @return 认证路由函数
   */
  @Bean
  @Order(0)
  RouterFunction<ServerResponse> authRouter(AuthHandler handler) {
    return RouterFunctions.route()
        .POST("/auth/login", handler::login)
        .GET("/auth/me", handler::me)
        .GET("/auth/permissions/{permission}", handler::uiPermission)
        .GET("/auth/api-permissions", handler::apiPermissions)
        .GET("/auth/api-permissions/{operationId}", handler::apiPermission)
        .POST("/auth/logout", handler::logout)
        .PUT("/auth/password", handler::changePassword)
        .build();
  }
}
