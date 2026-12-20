package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.RoleEntity;
import jakarta.persistence.LockModeType;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

/** Spring Data JPA 的角色仓储. */
public interface RoleJpaRepository extends JpaRepository<RoleEntity, Long> {

  /**
   * 以排他行锁读取角色.
   *
   * @param id 角色编号
   * @return 存在时包含角色实体的可选值
   */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select r from RoleEntity r where r.id = :id")
  Optional<RoleEntity> lockById(Long id);

  /**
   * 按部门可分配范围筛选角色，按编号升序.
   *
   * @param departmentId 部门编号
   * @param pageable JPA 分页及排序条件
   * @return 包含当前页记录及总数的分页结果
   */
  @Query(
      value =
          """
          select r from RoleEntity r
          where r.id in (
            select link.id.roleId from DepartmentRoleEntity link
            where link.id.departmentId = :departmentId
          )
          order by r.id
          """,
      countQuery =
          """
          select count(r) from RoleEntity r
          where r.id in (
            select link.id.roleId from DepartmentRoleEntity link
            where link.id.departmentId = :departmentId
          )
          """)
  Page<RoleEntity> findAssignableToDepartment(Long departmentId, Pageable pageable);

  /**
   * 判断角色名称是否已存在.
   *
   * @param name 角色名称
   * @return 已存在时为 true
   */
  boolean existsByName(String name);

  /**
   * 按编号集合取角色并按编号升序排列.
   *
   * @param ids 参与查询的角色编号集合
   * @return 满足查询条件的角色列表
   */
  List<RoleEntity> findByIdInOrderById(Collection<Long> ids);
}
