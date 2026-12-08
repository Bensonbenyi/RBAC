package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import java.util.Collection;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data JPA 的角色权限仓储. */
public interface RolePermissionJpaRepository
    extends JpaRepository<RolePermissionEntity, RolePermissionEntity.Key> {

  /**
   * 读取直接持有该权限的角色编号.
   *
   * @param permissionId 权限的唯一编号
   * @return 角色编号列表
   */
  @Query("select r.id.roleId from RolePermissionEntity r where r.id.permissionId = :permissionId")
  List<Long> roleIds(Long permissionId);

  /**
   * 读取角色的全部权限关联，包含待校验的签名.
   *
   * @param roleId 角色的唯一编号
   * @return 满足范围条件的角色权限关联
   */
  List<RolePermissionEntity> findByIdRoleId(Long roleId);

  /**
   * 批量读取角色的全部权限关联，包含待校验的签名.
   *
   * @param roleIds 角色编号集合
   * @return 满足范围条件的角色权限关联
   */
  List<RolePermissionEntity> findByIdRoleIdIn(Collection<Long> roleIds);

  /**
   * 按复合主键删除授权关联.
   *
   * @param key 标识关联记录的复合主键
   */
  @Modifying
  @Query("delete from RolePermissionEntity link where link.id = :key")
  void remove(RolePermissionEntity.Key key);

  /**
   * 回填时只更新关系签名，避免 Persistable 的恒新增语义触发重复插入.
   *
   * @param key 标识关联记录的复合主键
   * @param hmac 重新计算的关系签名
   */
  @Modifying
  @Query("update RolePermissionEntity link set link.hmac = :hmac where link.id = :key")
  void updateHmac(@Param("key") RolePermissionEntity.Key key, @Param("hmac") String hmac);
}
