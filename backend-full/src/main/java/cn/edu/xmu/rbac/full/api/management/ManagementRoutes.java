package cn.edu.xmu.rbac.full.api.management;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.web.reactive.function.server.RouterFunction;
import org.springframework.web.reactive.function.server.RouterFunctions;
import org.springframework.web.reactive.function.server.ServerResponse;

/** 身份目录、管理后台和审计接口的函数式路由. */
@Configuration
public class ManagementRoutes {
  /**
   * 注册满血模型的全部管理与目录路由.
   *
   * @param handler 管理处理器
   * @return 管理路由函数
   */
  @Bean
  @Order(10)
  RouterFunction<ServerResponse> managementRouter(ManagementHandler handler) {
    return RouterFunctions.route()
        .GET("/auth/departments", handler::identityDepartments)
        .GET("/auth/departments/{departmentId}/users", handler::identityDepartmentUsers)
        .GET("/auth/users/{userId}", handler::identityUser)
        .GET("/api/users", handler::listUsers)
        .GET("/api/users/{id}/roles", handler::userRoles)
        .POST("/api/users/{id}/roles", handler::assignUserRole)
        .DELETE("/api/users/{id}/roles/{roleId}", handler::revokeUserRole)
        .GET("/api/roles/options", handler::roleOptions)
        .GET("/api/roles", handler::listRoles)
        .POST("/api/roles", handler::createRole)
        .PATCH("/api/roles/{id}", handler::updateRole)
        .DELETE("/api/roles/{id}", handler::deleteRole)
        .GET("/api/roles/{id}/permissions", handler::rolePermissions)
        .POST("/api/roles/{id}/permissions", handler::grantPermission)
        .DELETE("/api/roles/{id}/permissions/{permissionId}", handler::revokePermission)
        .GET("/api/roles/{id}/inherited-roles", handler::inheritedRoles)
        .GET("/api/roles/{id}/effective-permissions", handler::effectivePermissions)
        .POST("/api/roles/{id}/inherited-roles", handler::inheritRole)
        .DELETE("/api/roles/{id}/inherited-roles/{juniorId}", handler::uninheritRole)
        .GET("/api/departments", handler::listDepartments)
        .GET("/api/systems/options", handler::systemOptions)
        .GET("/api/systems", handler::listSystems)
        .GET("/api/permissions/options", handler::permissionOptions)
        .GET("/api/systems/{systemId}/permissions", handler::systemPermissions)
        .GET("/api/constraints", handler::listConstraints)
        .POST("/api/constraints", handler::createConstraint)
        .GET("/api/constraints/{id}", handler::getConstraint)
        .PATCH("/api/constraints/{id}", handler::updateConstraint)
        .DELETE("/api/constraints/{id}", handler::deleteConstraint)
        .GET("/api/audit-logs", handler::listAudit)
        .GET("/api/audit-logs/export", handler::exportAudit)
        .build();
  }
}
