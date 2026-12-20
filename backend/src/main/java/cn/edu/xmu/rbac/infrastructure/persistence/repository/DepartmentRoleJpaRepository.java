package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.DepartmentRoleEntity;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

/** Spring Data JPA 的部门可分配角色仓储. */
public interface DepartmentRoleJpaRepository
    extends JpaRepository<DepartmentRoleEntity, DepartmentRoleEntity.Key> {

  /**
   * 统计部门与角色的可分配关系数量.
   *
   * @param departmentId 部门编号
   * @param roleId 角色编号
   * @return 关系数量，存在时为 1
   */
  long countByIdDepartmentIdAndIdRoleId(Long departmentId, Long roleId);

  /**
   * 删除角色在所有部门下的可分配关系.
   *
   * @param roleId 角色编号
   */
  @Modifying
  @Query("delete from DepartmentRoleEntity link where link.id.roleId = :roleId")
  void deleteByRoleId(Long roleId);
}
