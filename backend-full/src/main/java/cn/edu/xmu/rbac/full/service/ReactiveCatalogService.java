package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** 部门、系统、权限目录读取及授权表单候选项. */
@Service
public class ReactiveCatalogService {
  private final AuthorizationR2dbcRepository repository;
  private final ReactiveAccessPolicy access;
  private final ReactiveAuthzCache cache;

  /**
   * 注入目录仓储、权限检查和授权缓存.
   *
   * @param repository 目录与授权关系仓储
   * @param access 权限检查组件
   * @param cache 授权缓存
   */
  public ReactiveCatalogService(
      AuthorizationR2dbcRepository repository,
      ReactiveAccessPolicy access,
      ReactiveAuthzCache cache) {
    this.repository = repository;
    this.access = access;
    this.cache = cache;
  }

  /**
   * 分页查询部门.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 部门分页
   */
  public Mono<Data.Page<Data.Department>> departments(Data.Identity actor, int page, int size) {
    return access
        .require(actor, "department.manage")
        .then(
            Mono.zip(
                repository
                    .pageDepartments(size, (long) page * size)
                    .map(row -> new Data.Department(row.id(), row.name(), row.parentId()))
                    .collectList(),
                repository.countDepartments(),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 分页查询业务系统.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 系统分页
   */
  public Mono<Data.Page<Data.System>> systems(Data.Identity actor, int page, int size) {
    return access
        .require(actor, "system.manage")
        .then(
            Mono.zip(
                repository
                    .pageSystems(size, (long) page * size)
                    .map(row -> new Data.System(row.id(), row.systemKey(), row.name()))
                    .collectList(),
                repository.countSystems(),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 分页查询某个系统的权限.
   *
   * @param actor 当前身份
   * @param systemId 系统编号
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 权限分页
   */
  public Mono<Data.Page<Data.Permission>> permissions(
      Data.Identity actor, Long systemId, int page, int size) {
    return access
        .require(actor, "permission.manage")
        .then(ensureSystem(systemId))
        .then(
            Mono.zip(
                repository
                    .pagePermissions(systemId, size, (long) page * size)
                    .map(
                        row ->
                            new Data.Permission(
                                row.id(), row.systemId(), row.code(), row.name()))
                    .collectList(),
                repository.countPermissions(systemId),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 查询授权表单可选的当前部门角色.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 角色分页
   */
  public Mono<Data.Page<Data.Role>> roleOptions(Data.Identity actor, int page, int size) {
    return access
        .require(actor, "user.role.assign")
        .then(
            Mono.zip(
                repository
                    .pageRoles(actor.departmentId(), size, (long) page * size)
                    .map(row -> new Data.Role(row.id(), row.name(), row.departmentId()))
                    .collectList(),
                repository.countRoles(actor.departmentId()),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 查询授权和权限目录表单可选的系统.
   *
   * @param actor 当前身份
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 系统分页
   */
  public Mono<Data.Page<Data.System>> systemOptions(Data.Identity actor, int page, int size) {
    if (!"rbac".equals(actor.systemKey())) {
      return Mono.error(BusinessException.forbidden());
    }
    return cache
        .permissionsForUser(actor.userId(), "rbac")
        .flatMap(
            permissions -> {
              if (!permissions.contains("role.manage")
                  && !permissions.contains("permission.manage")) {
                return Mono.error(BusinessException.forbidden());
              }
              return Mono.zip(
                  repository
                      .pageSystems(size, (long) page * size)
                      .map(row -> new Data.System(row.id(), row.systemKey(), row.name()))
                      .collectList(),
                  repository.countSystems(),
                  (items, total) -> new Data.Page<>(items, page, size, total));
            });
  }

  /**
   * 查询角色授权表单可选的系统权限.
   *
   * @param actor 当前身份
   * @param systemId 系统编号
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 权限分页
   */
  public Mono<Data.Page<Data.Permission>> permissionOptions(
      Data.Identity actor, Long systemId, int page, int size) {
    return access
        .require(actor, "role.manage")
        .then(ensureSystem(systemId))
        .then(
            Mono.zip(
                repository
                    .pagePermissions(systemId, size, (long) page * size)
                    .map(
                        row ->
                            new Data.Permission(
                                row.id(), row.systemId(), row.code(), row.name()))
                    .collectList(),
                repository.countPermissions(systemId),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 要求系统存在.
   *
   * @param systemId 系统编号
   * @return 系统存在时完成，否则 404
   */
  private Mono<Void> ensureSystem(Long systemId) {
    return repository
        .findSystem(systemId)
        .switchIfEmpty(Mono.error(BusinessException.missing()))
        .then();
  }
}
