package cn.edu.xmu.rbac.full.api.management;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.reactive.function.server.RequestPredicate;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;

/** 已知路径但请求方法不匹配时返回 405，字段与 MVC 错误映射一致. */
@Configuration
public class MethodNotAllowedRoutes {
  private static final List<String> PATHS =
      List.of(
          "/auth/login",
          "/auth/me",
          "/auth/permissions/[^/]+",
          "/auth/api-permissions",
          "/auth/api-permissions/[^/]+",
          "/auth/logout",
          "/auth/password",
          "/auth/departments",
          "/auth/departments/[^/]+/users",
          "/auth/users/[^/]+",
          "/api/users",
          "/api/users/[^/]+/roles",
          "/api/users/[^/]+/roles/[^/]+",
          "/api/roles",
          "/api/roles/options",
          "/api/roles/[^/]+",
          "/api/roles/[^/]+/permissions",
          "/api/roles/[^/]+/permissions/[^/]+",
          "/api/roles/[^/]+/inherited-roles",
          "/api/roles/[^/]+/inherited-roles/[^/]+",
          "/api/roles/[^/]+/effective-permissions",
          "/api/departments",
          "/api/systems",
          "/api/systems/options",
          "/api/systems/[^/]+/permissions",
          "/api/permissions/options",
          "/api/constraints",
          "/api/constraints/[^/]+",
          "/api/audit-logs",
          "/api/audit-logs/export");

  private static final List<Pattern> PATTERNS =
      PATHS.stream().map(path -> Pattern.compile('^' + path + '$')).toList();

  /**
   * 为已知路径注册兜底 405 路由.
   *
   * @return 405 路由函数
   */
  @Bean
  @Order(100)
  RouterFunction<ServerResponse> methodNotAllowedRouter() {
    RequestPredicate knownPath = request -> matches(request.path());
    return RouterFunctions.route(
        knownPath,
        request ->
            ServerResponse.status(HttpStatus.METHOD_NOT_ALLOWED)
                .contentType(MediaType.APPLICATION_JSON)
                .bodyValue(
                    Map.of(
                        "code",
                        "METHOD_NOT_ALLOWED",
                        "message",
                        "请求路径、方法或必要参数不符合接口定义")));
  }

  /**
   * 判断路径是否匹配任何已知路由模板.
   *
   * @param path 请求路径
   * @return 匹配时为 true
   */
  private static boolean matches(String path) {
    return PATTERNS.stream().anyMatch(pattern -> pattern.matcher(path).matches());
  }
}
