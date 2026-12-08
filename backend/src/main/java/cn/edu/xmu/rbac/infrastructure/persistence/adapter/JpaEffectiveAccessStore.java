package cn.edu.xmu.rbac.infrastructure.persistence.adapter;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.PermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.PermissionJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RoleInheritanceJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RoleJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RolePermissionJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserRoleJpaRepository;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 批量读取当前继承边，验签后合并直接角色和可达角色的权限. */
@Repository
@Transactional(readOnly = true)
public class JpaEffectiveAccessStore implements EffectiveAccessStore {
  private final UserRoleJpaRepository userRoles;
  private final RoleInheritanceJpaRepository inheritance;
  private final RoleJpaRepository roles;
  private final PermissionJpaRepository permissions;
  private final RolePermissionJpaRepository rolePermissions;
  private final DataIntegrityGuard guard;

  /**
   * 组装直接角色、继承边、权限目录和签名校验组件.
   *
   * @param userRoles 用户角色关联的 JPA 仓储
   * @param inheritance 角色继承关联的 JPA 仓储
   * @param roles 角色 JPA 仓储
   * @param permissions 权限 JPA 仓储
   * @param rolePermissions 角色权限关联的 JPA 仓储
   * @param guard 关系签名校验器
   */
  public JpaEffectiveAccessStore(
      UserRoleJpaRepository userRoles,
      RoleInheritanceJpaRepository inheritance,
      RoleJpaRepository roles,
      PermissionJpaRepository permissions,
      RolePermissionJpaRepository rolePermissions,
      DataIntegrityGuard guard) {
    this.userRoles = userRoles;
    this.inheritance = inheritance;
    this.roles = roles;
    this.permissions = permissions;
    this.rolePermissions = rolePermissions;
    this.guard = guard;
  }

  /**
   * 查询角色直接权限和继承权限的并集.
   *
   * @param roleId 角色的唯一编号
   * @return 满足查询条件的权限列表
   */
  @Override
  public List<Data.Permission> effectiveRolePermissions(Long roleId) {
    Set<Long> effectiveRoles = reachableRoles(List.of(roleId));
    rolePermissions.findByIdRoleIdIn(effectiveRoles).forEach(guard::verifyRolePermission);
    return permissions.forRoles(effectiveRoles).stream().map(PermissionEntity::toData).toList();
  }

  /**
   * 查询用户在指定系统内的有效权限码.
   *
   * @param userId 用户的唯一编号
   * @param systemKey 当前业务系统的唯一标识
   * @return 满足范围条件的编号或权限编码列表
   */
  @Override
  public List<String> permissionsForUser(Long userId, String systemKey) {
    Set<Long> effectiveRoles = signedRoles(userId);
    if (effectiveRoles.isEmpty()) {
      return List.of();
    }
    rolePermissions.findByIdRoleIdIn(effectiveRoles).forEach(guard::verifyRolePermission);
    return permissions.codesForRoles(effectiveRoles, systemKey);
  }

  /**
   * 读取用户可达角色的名称.
   *
   * @param userId 用户的唯一编号
   * @return 满足查询条件的角色列表
   */
  @Override
  public List<String> rolesForUser(Long userId) {
    return roles.findByIdInOrderById(signedRoles(userId)).stream()
        .map(role -> role.toData().name())
        .toList();
  }

  /**
   * 逐条校验用户角色关联签名后展开可达角色.
   *
   * @param userId 用户的唯一编号
   * @return 包含起点的去重可达角色编号集合
   */
  private Set<Long> signedRoles(Long userId) {
    List<UserRoleEntity> links = userRoles.findByIdUserId(userId);
    links.forEach(guard::verifyUserRole);
    return reachableRoles(links.stream().map(link -> link.getId().roleId()).toList());
  }

  /**
   * 逐层遍历继承边并去重.
   *
   * @param roots 开始查询的直接角色编号
   * @return 包含起点的去重可达角色编号集合
   */
  @Override
  public Set<Long> reachableRoles(Collection<Long> roots) {
    Set<Long> reached = new HashSet<>(roots);
    Collection<Long> frontier = roots;
    while (!frontier.isEmpty()) {
      // 一次查询当前一层的全部基础角色；多路径到达的角色只展开一次。
      frontier = inheritance.juniorIds(frontier).stream().filter(reached::add).toList();
    }
    return reached;
  }
}
