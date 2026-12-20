package cn.edu.xmu.rbac.infrastructure.persistence.adapter;

import cn.edu.xmu.rbac.core.crypto.BcryptHashes;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.DepartmentEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.DepartmentRoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.PermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RoleInheritanceEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.SystemEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.DepartmentJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.DepartmentRoleJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.PermissionJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RoleInheritanceJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RoleJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RolePermissionJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.SystemJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserRoleJpaRepository;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.RelationFactStore;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 将管理端口委托给 Spring Data JPA 仓储；在此转换持久化实体和业务 Data. */
@Repository
@Transactional
public class JpaManagementStore implements ManagementStore, RelationFactStore {
  private final UserJpaRepository users;
  private final DepartmentJpaRepository departments;
  private final DepartmentRoleJpaRepository departmentRoles;
  private final SystemJpaRepository systems;
  private final PermissionJpaRepository permissions;
  private final RoleJpaRepository roles;
  private final UserRoleJpaRepository userRoles;
  private final RolePermissionJpaRepository rolePermissions;
  private final RoleInheritanceJpaRepository inheritance;
  private final HmacSigner signer;
  private final DataIntegrityGuard guard;

  /**
   * 注入业务实体、授权关系仓储和签名组件.
   *
   * @param users 用户 JPA 仓储
   * @param departments 部门 JPA 仓储
   * @param departmentRoles 部门可分配角色 JPA 仓储
   * @param systems 业务系统 JPA 仓储
   * @param permissions 权限 JPA 仓储
   * @param roles 角色 JPA 仓储
   * @param userRoles 用户角色关联的 JPA 仓储
   * @param rolePermissions 角色权限关联的 JPA 仓储
   * @param inheritance 角色继承关联的 JPA 仓储
   * @param signer HMAC 签名器
   * @param guard 用户和关系签名校验器
   */
  public JpaManagementStore(
      UserJpaRepository users,
      DepartmentJpaRepository departments,
      DepartmentRoleJpaRepository departmentRoles,
      SystemJpaRepository systems,
      PermissionJpaRepository permissions,
      RoleJpaRepository roles,
      UserRoleJpaRepository userRoles,
      RolePermissionJpaRepository rolePermissions,
      RoleInheritanceJpaRepository inheritance,
      HmacSigner signer,
      DataIntegrityGuard guard) {
    this.users = users;
    this.departments = departments;
    this.departmentRoles = departmentRoles;
    this.systems = systems;
    this.permissions = permissions;
    this.roles = roles;
    this.userRoles = userRoles;
    this.rolePermissions = rolePermissions;
    this.inheritance = inheritance;
    this.signer = signer;
    this.guard = guard;
  }

  /**
   * 验签后转换为业务数据.
   *
   * @param entity 已加载用户实体
   * @return 解密后的用户数据
   */
  private Data.User toData(UserEntity entity) {
    guard.verifyUser(entity);
    return entity.toData();
  }

  /**
   * 取出仓储查询结果.
   *
   * @param <T> 共享数据项的类型
   * @param value 仓储查询返回的可选记录
   * @return 查询到的持久化记录
   */
  private static <T> T require(Optional<T> value) {
    return value.orElseThrow(BusinessException::missing);
  }

  /**
   * 创建按主键升序排列的分页请求.
   *
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return JPA 分页请求
   */
  private static PageRequest request(int page, int size) {
    return PageRequest.of(page, size, Sort.by("id"));
  }

  /**
   * 保留分页元数据并转换为共享分页契约.
   *
   * @param <T> 共享数据项的类型
   * @param result JPA 查询分页结果
   * @return 用例层使用的分页结果
   */
  private static <T> Data.Page<T> page(Page<T> result) {
    return new Data.Page<>(
        result.getContent(), result.getNumber(), result.getSize(), result.getTotalElements());
  }

  /**
   * 按编号读取用户.
   *
   * @param id 用户编号
   * @return 目标用户的数据
   */
  @Override
  public Data.User user(Long id) {
    return toData(require(users.findById(id)));
  }

  /**
   * 按用户名查找账号.
   *
   * @param username 唯一登录账号
   * @return 目标用户的数据
   */
  @Override
  public Data.User userByUsername(String username) {
    return credentials(username).user();
  }

  /**
   * 读取登录校验所需的资料和密码哈希.
   *
   * @param username 唯一登录账号
   * @return 用户资料和密码哈希
   */
  @Override
  public Data.Credential credentials(String username) {
    return credential(require(users.findByUsername(username)));
  }

  /**
   * 按编号读取当前用户资料和密码哈希.
   *
   * @param id 用户编号
   * @return 用户资料和密码哈希
   */
  @Override
  public Data.Credential credential(Long id) {
    return credential(require(users.findById(id)));
  }

  /**
   * 只对格式合法的密码哈希执行用户验签；空值或损坏哈希交给登录流程返回 401.
   *
   * @param entity 已加载用户实体
   * @return 用户资料和密码哈希
   */
  private Data.Credential credential(UserEntity entity) {
    String passwordHash = entity.getPasswordHash();
    if (!BcryptHashes.isSupported(passwordHash)) {
      return new Data.Credential(entity.toData(), passwordHash);
    }
    return new Data.Credential(toData(entity), passwordHash);
  }

  /**
   * 更新密码哈希并重算用户签名.
   *
   * @param id 用户编号
   * @param passwordHash 新的 BCrypt 哈希
   */
  @Override
  public void updatePassword(Long id, String passwordHash) {
    UserEntity entity = require(users.findById(id));
    entity.setPasswordHash(passwordHash);
    entity.sign(signer);
  }

  /**
   * 分页查询用户.
   *
   * @param departmentId 所属部门编号
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.User> users(Long departmentId, int page, int size) {
    return page(users.findByDepartmentId(departmentId, request(page, size)).map(this::toData));
  }

  /**
   * 按编号读取部门.
   *
   * @param id 部门编号
   * @return 目标部门的数据
   */
  @Override
  public Data.Department department(Long id) {
    return require(departments.findById(id)).toData();
  }

  /**
   * 分页查询部门.
   *
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.Department> departments(int page, int size) {
    return page(departments.findAll(request(page, size)).map(DepartmentEntity::toData));
  }

  /**
   * 分页查询给定父部门的直接子部门.
   *
   * @param parentId 父部门编号，根层使用 null
   * @param keyword 目录搜索词，空串表示查询当前层全部记录
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.DirectoryDepartment> directoryDepartments(
      Long parentId, String keyword, int page, int size) {
    return page(departments.directory(parentId, keyword, PageRequest.of(page, size)));
  }

  /**
   * 分页查询给定部门的直接成员.
   *
   * @param departmentId 所属部门编号
   * @param keyword 目录搜索词，空串表示查询当前层全部记录
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.DirectoryUser> directoryUsers(
      Long departmentId, String keyword, int page, int size) {
    Page<Object[]> result = users.directory(departmentId, keyword, PageRequest.of(page, size));
    return new Data.Page<>(
        result.getContent().stream().map(this::directoryUser).toList(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements());
  }

  /**
   * 验签后转换目录行，避免返回未校验的姓名.
   *
   * @param row 用户实体和部门名称
   * @return 目录用户数据
   */
  private Data.DirectoryUser directoryUser(Object[] row) {
    UserEntity user = (UserEntity) row[0];
    Data.User data = toData(user);
    return new Data.DirectoryUser(
        data.id().toString(), data.username(), data.name(), data.departmentId(), (String) row[1]);
  }

  /**
   * 分页查询业务系统.
   *
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.System> systems(int page, int size) {
    return page(systems.findAll(request(page, size)).map(SystemEntity::toData));
  }

  /**
   * 按编号读取权限.
   *
   * @param id 权限编号
   * @return 目标权限的数据
   */
  @Override
  public Data.Permission permission(Long id) {
    return require(permissions.findById(id)).toData();
  }

  /**
   * 查询权限.
   *
   * @param systemId 权限所属的业务系统编号
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.Permission> permissions(Long systemId, int page, int size) {
    require(systems.findById(systemId));
    return page(
        permissions.findBySystemId(systemId, request(page, size)).map(PermissionEntity::toData));
  }

  /**
   * 按编号读取角色.
   *
   * @param id 角色编号
   * @return 目标角色的数据
   */
  @Override
  public Data.Role role(Long id) {
    return require(roles.findById(id)).toData();
  }

  /**
   * 查询已分配角色.
   *
   * @param departmentId 所属部门编号
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.Role> roles(Long departmentId, int page, int size) {
    return page(
        roles
            .findAssignableToDepartment(departmentId, request(page, size))
            .map(RoleEntity::toData));
  }

  /**
   * 新建全局角色并登记部门可分配关系.
   *
   * @param departmentId 允许分配该角色的部门编号
   * @param name 角色名称
   * @return 目标角色的数据
   */
  @Override
  public Data.Role createRole(Long departmentId, String name) {
    if (roles.existsByName(name)) {
      throw new BusinessException(409, "CONFLICT", "存在关联或重复数据");
    }
    Data.Role role = roles.save(new RoleEntity(name)).toData();
    departmentRoles.save(new DepartmentRoleEntity(departmentId, role.id()));
    return role;
  }

  /**
   * 判断角色是否属于指定部门可分配集合.
   *
   * @param departmentId 部门编号
   * @param roleId 角色编号
   * @return 部门可分配该角色时为 true
   */
  @Override
  public boolean roleAssignableToDepartment(Long departmentId, Long roleId) {
    return departmentRoles.countByIdDepartmentIdAndIdRoleId(departmentId, roleId) > 0;
  }

  /**
   * 更新角色名称.
   *
   * @param id 角色编号
   * @param name 角色名称
   */
  @Override
  public void renameRole(Long id, String name) {
    require(roles.findById(id)).rename(name);
  }

  /**
   * 删除指定角色.
   *
   * @param id 角色编号
   */
  @Override
  public void deleteRole(Long id) {
    departmentRoles.deleteByRoleId(id);
    roles.deleteById(id);
  }

  /**
   * 查询高级角色直接继承的基础角色.
   *
   * @param roleId 角色的唯一编号
   * @return 满足查询条件的角色列表
   */
  @Override
  public List<Data.Role> inheritedRoles(Long roleId) {
    return roles.findByIdInOrderById(inheritance.juniorIds(List.of(roleId))).stream()
        .map(RoleEntity::toData)
        .toList();
  }

  /**
   * 写入高级角色到基础角色的直接关联.
   *
   * @param seniorId 高级角色的唯一编号
   * @param juniorId 基础角色的唯一编号
   */
  @Override
  public void inheritRole(Long seniorId, Long juniorId) {
    inheritance.save(new RoleInheritanceEntity(seniorId, juniorId));
  }

  /**
   * 删除指定的直接继承关联.
   *
   * @param seniorId 高级角色的唯一编号
   * @param juniorId 基础角色的唯一编号
   */
  @Override
  public void removeInheritance(Long seniorId, Long juniorId) {
    inheritance.remove(new RoleInheritanceEntity.Key(seniorId, juniorId));
  }

  /**
   * 读取用户直接获得的角色.
   *
   * @param userId 用户的唯一编号
   * @return 满足查询条件的角色列表
   */
  @Override
  public List<Data.Role> userRoles(Long userId) {
    List<UserRoleEntity> links = userRoles.findByIdUserId(userId);
    links.forEach(guard::verifyUserRole);
    return roles
        .findByIdInOrderById(links.stream().map(link -> link.getId().roleId()).toList())
        .stream()
        .map(RoleEntity::toData)
        .toList();
  }

  /**
   * 读取角色直接获得的权限.
   *
   * @param roleId 角色的唯一编号
   * @return 满足查询条件的权限列表
   */
  @Override
  public List<Data.Permission> rolePermissions(Long roleId) {
    rolePermissions.findByIdRoleId(roleId).forEach(guard::verifyRolePermission);
    return permissions.forRoles(List.of(roleId)).stream().map(PermissionEntity::toData).toList();
  }

  /**
   * 以排他行锁读取用户.
   *
   * @param id 用户编号
   */
  @Override
  public void lockUser(Long id) {
    require(users.lockById(id));
  }

  /**
   * 以排他行锁读取角色.
   *
   * @param id 角色编号
   */
  @Override
  public void lockRole(Long id) {
    require(roles.lockById(id));
  }

  /**
   * 以排他行锁读取权限.
   *
   * @param id 权限编号
   */
  @Override
  public void lockPermission(Long id) {
    require(permissions.lockById(id));
  }

  /**
   * 读取角色当前分配到的用户.
   *
   * @param roleId 角色的唯一编号
   * @return 用户编号集合
   */
  @Override
  public Set<Long> usersOfRole(Long roleId) {
    return Set.copyOf(userRoles.userIds(roleId));
  }

  /**
   * 读取权限当前被哪些角色直接持有.
   *
   * @param permissionId 权限的唯一编号
   * @return 角色编号集合
   */
  @Override
  public Set<Long> rolesOfPermission(Long permissionId) {
    return Set.copyOf(rolePermissions.roleIds(permissionId));
  }

  /**
   * 批量读取权限所属系统.
   *
   * @param permissionIds 权限编号集合
   * @return 权限编号到系统编号的映射
   */
  @Override
  public Map<Long, Long> permissionSystems(Collection<Long> permissionIds) {
    return permissions.findAllById(permissionIds).stream()
        .collect(
            Collectors.toUnmodifiableMap(
                permission -> permission.toData().id(),
                permission -> permission.toData().systemId()));
  }

  /**
   * 保存用户与角色的关联.
   *
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Override
  public void assignRole(Long userId, Long roleId) {
    userRoles.save(new UserRoleEntity(userId, roleId, signer.signUserRole(userId, roleId)));
  }

  /**
   * 删除用户与角色的关联.
   *
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Override
  public void revokeRole(Long userId, Long roleId) {
    userRoles.remove(new UserRoleEntity.Key(userId, roleId));
  }

  /**
   * 保存角色与权限的直接关联.
   *
   * @param roleId 角色的唯一编号
   * @param permissionId 权限的唯一编号
   */
  @Override
  public void grantPermission(Long roleId, Long permissionId) {
    rolePermissions.save(
        new RolePermissionEntity(
            roleId, permissionId, signer.signRolePermission(roleId, permissionId)));
  }

  /**
   * 删除角色与权限的直接关联.
   *
   * @param roleId 角色的唯一编号
   * @param permissionId 权限的唯一编号
   */
  @Override
  public void revokePermission(Long roleId, Long permissionId) {
    rolePermissions.remove(new RolePermissionEntity.Key(roleId, permissionId));
  }
}
