package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

/** 部门可分配角色的持久化映射. */
@Entity
@Table(name = "department_role")
public class DepartmentRoleEntity implements Persistable<DepartmentRoleEntity.Key> {
  /**
   * 部门可分配角色关联表的组合主键.
   *
   * @param departmentId 部门编号
   * @param roleId 角色编号
   */
  @Embeddable
  public record Key(Long departmentId, Long roleId) {}

  @EmbeddedId Key id;

  /** 供 Hibernate 加载持久化实体. */
  protected DepartmentRoleEntity() {}

  /**
   * 构造待插入的部门角色关联.
   *
   * @param departmentId 部门编号
   * @param roleId 角色编号
   */
  public DepartmentRoleEntity(Long departmentId, Long roleId) {
    id = new Key(departmentId, roleId);
  }

  /**
   * 读取关联实体的复合主键.
   *
   * @return 关联记录的复合主键
   */
  @Override
  public Key getId() {
    return id;
  }

  /**
   * 告知 Spring Data JPA 此关联需要执行插入.
   *
   * @return 始终为 true，使新增关联执行数据库插入
   */
  @Override
  public boolean isNew() {
    return true;
  }
}
