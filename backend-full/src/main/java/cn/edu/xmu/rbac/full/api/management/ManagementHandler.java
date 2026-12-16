package cn.edu.xmu.rbac.full.api.management;

import cn.edu.xmu.rbac.full.api.auth.vo.IdentityVOs;
import cn.edu.xmu.rbac.full.api.shared.AuditVOs;
import cn.edu.xmu.rbac.full.api.shared.ManagementDTOs;
import cn.edu.xmu.rbac.full.api.shared.ManagementVOs;
import cn.edu.xmu.rbac.full.api.support.RequestSupport;
import cn.edu.xmu.rbac.full.service.ReactiveAuditService;
import cn.edu.xmu.rbac.full.service.ReactiveCatalogService;
import cn.edu.xmu.rbac.full.service.ReactiveConstraintManagementService;
import cn.edu.xmu.rbac.full.service.ReactiveIdentityDirectoryService;
import cn.edu.xmu.rbac.full.service.ReactiveRoleService;
import cn.edu.xmu.rbac.full.service.ReactiveUserService;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.Data;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.BodyInserters;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.reactive.function.server.ServerResponse;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 身份目录、管理后台和审计接口的 WebFlux 函数式处理器. */
@Component
public class ManagementHandler {
  private static final MediaType CSV = new MediaType("text", "csv", StandardCharsets.UTF_8);

  private final ReactiveIdentityDirectoryService identityDirectory;
  private final ReactiveUserService users;
  private final ReactiveRoleService roles;
  private final ReactiveCatalogService catalog;
  private final ReactiveConstraintManagementService constraints;
  private final ReactiveAuditService audits;
  private final RequestSupport support;

  /**
   * 注入各用例服务和请求校验支持.
   *
   * @param identityDirectory 身份目录服务
   * @param users 用户服务
   * @param roles 角色服务
   * @param catalog 目录服务
   * @param constraints 约束管理服务
   * @param audits 审计查询服务
   * @param support 请求校验支持
   */
  public ManagementHandler(
      ReactiveIdentityDirectoryService identityDirectory,
      ReactiveUserService users,
      ReactiveRoleService roles,
      ReactiveCatalogService catalog,
      ReactiveConstraintManagementService constraints,
      ReactiveAuditService audits,
      RequestSupport support) {
    this.identityDirectory = identityDirectory;
    this.users = users;
    this.roles = roles;
    this.catalog = catalog;
    this.constraints = constraints;
    this.audits = audits;
    this.support = support;
  }

  /**
   * 分页读取一层身份目录部门.
   *
   * @param request 当前请求
   * @return 部门响应
   */
  public Mono<ServerResponse> identityDepartments(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          Long parentId = support.optionalPositiveLongQuery(request, "parentId");
          String keyword = support.keyword(request);
          int page = support.intQuery(request, "page", 1, 1, Integer.MAX_VALUE);
          int pageSize = support.intQuery(request, "pageSize", 20, 1, 100);
          return identityDirectory
              .departments(identity, parentId, keyword, page, pageSize)
              .map(
                  result ->
                      new IdentityVOs.PageVO<>(
                          page,
                          pageSize,
                          result.total(),
                          result.items().stream()
                              .map(
                                  department ->
                                      new IdentityVOs.DepartmentVO(
                                          department.id(),
                                          department.code(),
                                          department.name(),
                                          department.parentId(),
                                          department.hasChildren()))
                              .toList()))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页读取部门直接成员.
   *
   * @param request 当前请求
   * @return 成员身份响应
   */
  public Mono<ServerResponse> identityDepartmentUsers(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long departmentId = support.positiveLongPath(request, "departmentId");
          String keyword = support.keyword(request);
          int page = support.intQuery(request, "page", 1, 1, Integer.MAX_VALUE);
          int pageSize = support.intQuery(request, "pageSize", 20, 1, 100);
          return identityDirectory
              .users(identity, departmentId, keyword, page, pageSize)
              .map(
                  result ->
                      new IdentityVOs.PageVO<>(
                          page,
                          pageSize,
                          result.total(),
                          result.items().stream()
                              .map(
                                  user ->
                                      new IdentityVOs.DepartmentUserVO(
                                          user.userId(),
                                          user.no(),
                                          user.name(),
                                          user.departmentId(),
                                          user.departmentName()))
                              .toList()))
              .flatMap(this::ok);
        });
  }

  /**
   * 按身份标识查询公开用户资料.
   *
   * @param request 当前请求
   * @return 用户响应
   */
  public Mono<ServerResponse> identityUser(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          String userId = request.pathVariable("userId");
          if (userId == null || userId.isBlank()) {
            return Mono.error(support.invalid(request));
          }
          return identityDirectory
              .lookup(identity, userId)
              .map(
                  user ->
                      new IdentityVOs.UserVO(
                          user.id().toString(), user.username(), user.name()))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页查询用户.
   *
   * @param request 当前请求
   * @return 用户分页响应
   */
  public Mono<ServerResponse> listUsers(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return users
              .list(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::user))
              .flatMap(this::ok);
        });
  }

  /**
   * 查询用户已分配角色.
   *
   * @param request 当前请求
   * @return 角色列表响应
   */
  public Mono<ServerResponse> userRoles(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return users
              .roles(identity, id)
              .map(list -> list.stream().map(ManagementVOs::role).toList())
              .flatMap(this::ok);
        });
  }

  /**
   * 为用户分配角色.
   *
   * @param request 当前请求
   * @return 201 响应
   */
  public Mono<ServerResponse> assignUserRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return support
              .body(request, ManagementDTOs.AssignRoleDTO.class)
              .flatMap(
                  body ->
                      users
                          .assign(identity, id, body.roleId())
                          .then(
                              ServerResponse.created(
                                      URI.create(
                                          "/api/users/" + id + "/roles/" + body.roleId()))
                                  .build()));
        });
  }

  /**
   * 撤销用户角色关联.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> revokeUserRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          long roleId = support.positiveLongPath(request, "roleId");
          return users
              .revoke(identity, id, roleId)
              .then(ServerResponse.noContent().build());
        });
  }

  /**
   * 查询角色候选项.
   *
   * @param request 当前请求
   * @return 角色分页响应
   */
  public Mono<ServerResponse> roleOptions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .roleOptions(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::role))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页查询角色.
   *
   * @param request 当前请求
   * @return 角色分页响应
   */
  public Mono<ServerResponse> listRoles(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return roles
              .list(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::role))
              .flatMap(this::ok);
        });
  }

  /**
   * 创建角色.
   *
   * @param request 当前请求
   * @return 201 角色响应
   */
  public Mono<ServerResponse> createRole(ServerRequest request) {
    return Mono.defer(
        () ->
            support
                .body(request, ManagementDTOs.NameDTO.class)
                .flatMap(body -> roles.create(support.identity(request), new Data.Name(body.name())))
                .flatMap(
                    role ->
                        ServerResponse.created(URI.create("/api/roles/" + role.id()))
                            .contentType(MediaType.APPLICATION_JSON)
                            .bodyValue(ManagementVOs.role(role))));
  }

  /**
   * 修改角色名称.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> updateRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return support
              .body(request, ManagementDTOs.NameDTO.class)
              .flatMap(
                  body ->
                      roles
                          .update(identity, id, new Data.Name(body.name()))
                          .then(ServerResponse.noContent().build()));
        });
  }

  /**
   * 删除角色.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> deleteRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return roles.delete(identity, id).then(ServerResponse.noContent().build());
        });
  }

  /**
   * 查询角色直接权限.
   *
   * @param request 当前请求
   * @return 权限列表响应
   */
  public Mono<ServerResponse> rolePermissions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return roles
              .permissions(identity, id)
              .map(list -> list.stream().map(ManagementVOs::permission).toList())
              .flatMap(this::ok);
        });
  }

  /**
   * 授予角色权限.
   *
   * @param request 当前请求
   * @return 201 响应
   */
  public Mono<ServerResponse> grantPermission(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return support
              .body(request, ManagementDTOs.GrantPermissionDTO.class)
              .flatMap(
                  body ->
                      roles
                          .grant(identity, id, body.permissionId())
                          .then(
                              ServerResponse.created(
                                      URI.create(
                                          "/api/roles/"
                                              + id
                                              + "/permissions/"
                                              + body.permissionId()))
                                  .build()));
        });
  }

  /**
   * 撤销角色权限.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> revokePermission(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          long permissionId = support.positiveLongPath(request, "permissionId");
          return roles
              .revoke(identity, id, permissionId)
              .then(ServerResponse.noContent().build());
        });
  }

  /**
   * 查询角色直接继承的基础角色.
   *
   * @param request 当前请求
   * @return 角色列表响应
   */
  public Mono<ServerResponse> inheritedRoles(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return roles
              .inheritedRoles(identity, id)
              .map(list -> list.stream().map(ManagementVOs::role).toList())
              .flatMap(this::ok);
        });
  }

  /**
   * 查询角色有效权限并集.
   *
   * @param request 当前请求
   * @return 权限列表响应
   */
  public Mono<ServerResponse> effectivePermissions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return roles
              .effectivePermissions(identity, id)
              .map(list -> list.stream().map(ManagementVOs::permission).toList())
              .flatMap(this::ok);
        });
  }

  /**
   * 添加角色继承边.
   *
   * @param request 当前请求
   * @return 201 响应
   */
  public Mono<ServerResponse> inheritRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return support
              .body(request, ManagementDTOs.InheritRoleDTO.class)
              .flatMap(
                  body ->
                      roles
                          .inherit(identity, id, body.juniorId())
                          .then(
                              ServerResponse.created(
                                      URI.create(
                                          "/api/roles/"
                                              + id
                                              + "/inherited-roles/"
                                              + body.juniorId()))
                                  .build()));
        });
  }

  /**
   * 解除指定角色继承关系.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> uninheritRole(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          long juniorId = support.positiveLongPath(request, "juniorId");
          return roles
              .uninherit(identity, id, juniorId)
              .then(ServerResponse.noContent().build());
        });
  }

  /**
   * 分页查询部门.
   *
   * @param request 当前请求
   * @return 部门分页响应
   */
  public Mono<ServerResponse> listDepartments(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .departments(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::department))
              .flatMap(this::ok);
        });
  }

  /**
   * 查询系统候选项.
   *
   * @param request 当前请求
   * @return 系统分页响应
   */
  public Mono<ServerResponse> systemOptions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .systemOptions(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::system))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页查询业务系统.
   *
   * @param request 当前请求
   * @return 系统分页响应
   */
  public Mono<ServerResponse> listSystems(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .systems(identity, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::system))
              .flatMap(this::ok);
        });
  }

  /**
   * 查询权限候选项.
   *
   * @param request 当前请求
   * @return 权限分页响应
   */
  public Mono<ServerResponse> permissionOptions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long systemId = support.requiredPositiveLongQuery(request, "systemId");
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .permissionOptions(identity, systemId, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::permission))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页查询某个系统的权限.
   *
   * @param request 当前请求
   * @return 权限分页响应
   */
  public Mono<ServerResponse> systemPermissions(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long systemId = support.positiveLongPath(request, "systemId");
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return catalog
              .permissions(identity, systemId, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::permission))
              .flatMap(this::ok);
        });
  }

  /**
   * 分页查询约束定义.
   *
   * @param request 当前请求
   * @return 约束分页响应
   */
  public Mono<ServerResponse> listConstraints(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          String relationType = support.optionalString(request, "relationType");
          Boolean enabled = support.optionalBoolean(request, "enabled");
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return constraints
              .list(identity, relationType, enabled, page, size)
              .map(result -> ManagementVOs.page(result, ManagementVOs::constraint))
              .flatMap(this::ok);
        });
  }

  /**
   * 读取单条约束定义.
   *
   * @param request 当前请求
   * @return 约束响应
   */
  public Mono<ServerResponse> getConstraint(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return constraints
              .get(identity, id)
              .map(ManagementVOs::constraint)
              .flatMap(this::ok);
        });
  }

  /**
   * 创建约束定义.
   *
   * @param request 当前请求
   * @return 201 约束响应
   */
  public Mono<ServerResponse> createConstraint(ServerRequest request) {
    return Mono.defer(
        () ->
            support
                .body(request, ManagementDTOs.ConstraintDTO.class)
                .flatMap(
                    body -> {
                      boolean enabled = body.enabled() == null || body.enabled();
                      Data.Identity identity = support.identity(request);
                      return constraints
                          .create(
                              identity,
                              new Data.Constraint(
                                  null,
                                  body.key(),
                                  body.name(),
                                  body.type(),
                                  body.relationType(),
                                  body.scopeType(),
                                  body.scopeRef(),
                                  body.parameters(),
                                  enabled,
                                  body.description()))
                          .flatMap(
                              created ->
                                  ServerResponse.created(
                                          URI.create("/api/constraints/" + created.id()))
                                      .contentType(MediaType.APPLICATION_JSON)
                                      .bodyValue(ManagementVOs.constraint(created)));
                    }));
  }

  /**
   * 修改约束定义.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> updateConstraint(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return support
              .body(request, ManagementDTOs.ConstraintPatchDTO.class)
              .flatMap(
                  body ->
                      constraints
                          .update(
                              identity,
                              id,
                              new Data.ConstraintPatch(
                                  body.name(),
                                  body.parameters(),
                                  body.enabled(),
                                  body.description()))
                          .then(ServerResponse.noContent().build()));
        });
  }

  /**
   * 删除约束定义.
   *
   * @param request 当前请求
   * @return 204 响应
   */
  public Mono<ServerResponse> deleteConstraint(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          long id = support.positiveLongPath(request, "id");
          return constraints
              .delete(identity, id)
              .then(ServerResponse.noContent().build());
        });
  }

  /**
   * 分页查询审计记录.
   *
   * @param request 当前请求
   * @return 审计分页响应
   */
  public Mono<ServerResponse> listAudit(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          Filter filter = auditFilter(request);
          int page = support.intQuery(request, "page", 0, 0, 1_000_000);
          int size = support.intQuery(request, "size", 20, 1, 100);
          return audits
              .list(identity, filter, page, size)
              .map(
                  result ->
                      new ManagementVOs.PageVO<>(
                          result.items().stream().map(AuditVOs::audit).toList(),
                          result.page(),
                          result.size(),
                          result.total()))
              .flatMap(this::ok);
        });
  }

  /**
   * 流式导出审计 CSV.
   *
   * @param request 当前请求
   * @return CSV 附件响应
   */
  public Mono<ServerResponse> exportAudit(ServerRequest request) {
    return Mono.defer(
        () -> {
          Data.Identity identity = support.identity(request);
          String format = request.queryParam("format").orElse("csv");
          if (!"csv".equals(format)) {
            return Mono.error(support.invalid(request));
          }
          Filter filter = auditFilter(request);
          var bufferFactory = request.exchange().getResponse().bufferFactory();
          return audits
              .export(identity, filter)
              .flatMap(
                  export -> {
                    Flux<DataBuffer> buffers =
                        export
                            .lines()
                            .map(
                                line ->
                                    bufferFactory.wrap(
                                        line.getBytes(StandardCharsets.UTF_8)));
                    return ServerResponse.ok()
                        .header(
                            HttpHeaders.CONTENT_DISPOSITION,
                            "attachment; filename=" + export.filename())
                        .contentType(CSV)
                        .body(BodyInserters.fromDataBuffers(buffers));
                  });
        });
  }

  /**
   * 解析审计筛选参数.
   *
   * @param request 当前请求
   * @return 审计筛选条件
   */
  private Filter auditFilter(ServerRequest request) {
    Instant from = support.optionalInstant(request, "from");
    Instant to = support.optionalInstant(request, "to");
    String eventType = support.optionalString(request, "eventType");
    String outcome = support.optionalString(request, "outcome");
    String actor = support.optionalString(request, "actor");
    String targetType = support.optionalString(request, "targetType");
    String targetId = support.optionalString(request, "targetId");
    return new Filter(from, to, eventType, outcome, actor, targetType, targetId, null);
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
