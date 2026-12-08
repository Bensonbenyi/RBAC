package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.service.port.Data;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Map;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** RBAC2 关系约束定义的持久化映射. */
@Entity
@Table(name = "rbac_constraint")
public class RbacConstraintEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  @Column(name = "constraint_key")
  String constraintKey;

  String name;

  @Column(name = "constraint_type")
  String constraintType;

  @Column(name = "relation_type")
  String relationType;

  @Column(name = "scope_type")
  String scopeType;

  @Column(name = "scope_ref")
  Long scopeRef;

  @JdbcTypeCode(SqlTypes.JSON)
  Map<String, Object> parameters;

  boolean enabled;
  String description;

  /** 供 Hibernate 加载持久化实体. */
  protected RbacConstraintEntity() {}

  /**
   * 构造待插入的约束记录.
   *
   * @param constraint 约束数据，编号忽略
   */
  public RbacConstraintEntity(Data.Constraint constraint) {
    constraintKey = constraint.key();
    apply(constraint);
  }

  /**
   * 更新名称、参数、启用状态和说明，稳定标识保持不变.
   *
   * @param constraint 包含完整新值的约束数据
   */
  public void apply(Data.Constraint constraint) {
    name = constraint.name();
    constraintType = constraint.type();
    relationType = constraint.relationType();
    scopeType = constraint.scopeType();
    scopeRef = constraint.scopeRef();
    parameters = constraint.parameters();
    enabled = constraint.enabled();
    description = constraint.description();
  }

  /**
   * 将实体转换为管理接口使用的数据快照.
   *
   * @return 目标约束的数据
   */
  public Data.Constraint toData() {
    return new Data.Constraint(
        id,
        constraintKey,
        name,
        constraintType,
        relationType,
        scopeType,
        scopeRef,
        parameters,
        enabled,
        description);
  }

  /**
   * 将实体转换为约束内核使用的定义.
   *
   * @return 约束内核定义
   */
  public ConstraintDefinition toDefinition() {
    return new ConstraintDefinition(
        id,
        constraintKey,
        name,
        constraintType,
        relationType,
        scopeType,
        scopeRef,
        parameters,
        enabled);
  }
}
