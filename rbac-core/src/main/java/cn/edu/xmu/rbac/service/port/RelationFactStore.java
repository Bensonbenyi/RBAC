package cn.edu.xmu.rbac.service.port;

import java.util.Collection;
import java.util.Map;
import java.util.Set;

/** 约束求值需要的反向关系与权限系统归属查询. */
public interface RelationFactStore {
  /**
   * 读取角色当前分配到的用户.
   *
   * @param roleId 角色的唯一编号
   * @return 用户编号集合
   */
  Set<Long> usersOfRole(Long roleId);

  /**
   * 读取权限当前被哪些角色直接持有.
   *
   * @param permissionId 权限的唯一编号
   * @return 角色编号集合
   */
  Set<Long> rolesOfPermission(Long permissionId);

  /**
   * 批量读取权限所属系统.
   *
   * @param permissionIds 权限编号集合
   * @return 权限编号到系统编号的映射
   */
  Map<Long, Long> permissionSystems(Collection<Long> permissionIds);
}
