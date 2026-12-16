package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.Rows.DirectoryUserRow;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Mono;

/** 统一身份组织树、成员目录和用户资料查询. */
@Service
public class ReactiveIdentityDirectoryService {
  private final UserR2dbcRepository users;
  private final AuthorizationR2dbcRepository repository;
  private final ReactiveAccessPolicy access;
  private final ReactiveDataGuard guard;

  /**
   * 注入用户仓储、部门仓储、权限检查和验签组件.
   *
   * @param users 用户 R2DBC 仓储
   * @param repository 部门与授权关系仓储
   * @param access 权限检查组件
   * @param guard 解密与验签组件
   */
  public ReactiveIdentityDirectoryService(
      UserR2dbcRepository users,
      AuthorizationR2dbcRepository repository,
      ReactiveAccessPolicy access,
      ReactiveDataGuard guard) {
    this.users = users;
    this.repository = repository;
    this.access = access;
    this.guard = guard;
  }

  /**
   * 分页查询根部门或指定父部门的一层子部门.
   *
   * @param actor 当前身份
   * @param parentId 父部门编号，根层为 null
   * @param keyword 关键词，空串匹配全部
   * @param page 从 1 开始的页号
   * @param pageSize 每页记录数
   * @return 部门目录分页
   */
  public Mono<Data.Page<Data.DirectoryDepartment>> departments(
      Data.Identity actor, Long parentId, String keyword, int page, int pageSize) {
    String cleaned = keyword.strip();
    return require(actor, "department.manage")
        .then(
            Mono.zip(
                repository
                    .directoryDepartments(parentId, cleaned, pageSize, (long) (page - 1) * pageSize)
                    .map(
                        row ->
                            new Data.DirectoryDepartment(
                                row.id(), row.code(), row.name(), row.parentId(), row.hasChildren()))
                    .collectList(),
                repository.countDirectoryDepartments(parentId, cleaned),
                (items, total) -> new Data.Page<>(items, page - 1, pageSize, total)));
  }

  /**
   * 分页查询指定部门的直接成员身份.
   *
   * @param actor 当前身份
   * @param departmentId 部门编号
   * @param keyword 关键词，空串匹配全部
   * @param page 从 1 开始的页号
   * @param pageSize 每页记录数
   * @return 成员身份分页
   */
  public Mono<Data.Page<Data.DirectoryUser>> users(
      Data.Identity actor, Long departmentId, String keyword, int page, int pageSize) {
    String cleaned = keyword.strip();
    return require(actor, "user.view")
        .then(
            repository
                .findDepartment(departmentId)
                .switchIfEmpty(
                    Mono.error(
                        new BusinessException(
                            404, "IDENTITY_DEPARTMENT_NOT_FOUND", "统一身份认证系统中没有找到该部门")))
                .then(scopePlatform(actor, departmentId)))
        .then(
            Mono.zip(
                users
                    .directoryUsers(departmentId, cleaned, pageSize, (long) (page - 1) * pageSize)
                    .concatMap(this::directoryUser)
                    .collectList(),
                users.countDirectoryUsers(departmentId, cleaned),
                (items, total) -> new Data.Page<>(items, page - 1, pageSize, total)));
  }

  /**
   * 验签并解密目录用户行.
   *
   * @param row 目录用户行
   * @return 身份目录用户
   */
  private Mono<Data.DirectoryUser> directoryUser(DirectoryUserRow row) {
    return guard
        .verifyUser(row.user())
        .map(
            user ->
                new Data.DirectoryUser(
                    user.id().toString(),
                    user.username(),
                    user.name(),
                    user.departmentId(),
                    row.departmentName()));
  }

  /**
   * 按外部身份标识查找用户，当前标识取自账号主键.
   *
   * @param actor 当前身份
   * @param userId 用户标识
   * @return 目标用户
   */
  public Mono<Data.User> lookup(Data.Identity actor, String userId) {
    return require(actor, "user.view")
        .then(
            Mono.defer(
                () -> {
                  long id;
                  try {
                    id = Long.parseLong(userId);
                    if (!Long.toString(id).equals(userId)) {
                      throw new IllegalArgumentException("非规范编号");
                    }
                  } catch (IllegalArgumentException e) {
                    return Mono.error(identityUserNotFound());
                  }
                  return users
                      .findById(id)
                      .switchIfEmpty(Mono.error(identityUserNotFound()))
                      .flatMap(guard::verifyUser)
                      .flatMap(
                          user ->
                              scopePlatform(actor, user.departmentId()).thenReturn(user));
                }));
  }

  /**
   * 使用目标系统的目录权限检查访问，失败直接返回 403.
   *
   * @param actor 当前身份
   * @param platformCode 平台目录权限码
   * @return 通过时完成
   */
  private Mono<Void> require(Data.Identity actor, String platformCode) {
    String code = "course-project-management".equals(actor.systemKey()) ? "TEC" : platformCode;
    return access
        .allowed(actor.userId(), actor.systemKey(), code)
        .flatMap(allowed -> allowed ? Mono.empty() : Mono.error(BusinessException.forbidden()));
  }

  /**
   * 对平台访问检查操作者和目标的部门归属.
   *
   * @param actor 当前身份
   * @param departmentId 目标部门编号
   * @return 通过时完成
   */
  private Mono<Void> scopePlatform(Data.Identity actor, Long departmentId) {
    if ("rbac".equals(actor.systemKey())) {
      return access.scope(actor, departmentId);
    }
    return Mono.empty();
  }

  /**
   * 创建用户不存在错误.
   *
   * @return 404 业务异常
   */
  private static BusinessException identityUserNotFound() {
    return new BusinessException(404, "IDENTITY_USER_NOT_FOUND", "统一身份认证系统中没有找到该用户");
  }
}
