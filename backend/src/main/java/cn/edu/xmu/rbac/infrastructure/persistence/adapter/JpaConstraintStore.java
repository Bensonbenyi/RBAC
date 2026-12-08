package cn.edu.xmu.rbac.infrastructure.persistence.adapter;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RbacConstraintEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RbacConstraintJpaRepository;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.ConstraintStore;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

/** 将约束定义端口委托给 Spring Data JPA 仓储. */
@Repository
@Transactional
public class JpaConstraintStore implements ConstraintStore {
  private final RbacConstraintJpaRepository constraints;

  /**
   * 注入约束定义仓储.
   *
   * @param constraints 约束定义的 JPA 仓储
   */
  public JpaConstraintStore(RbacConstraintJpaRepository constraints) {
    this.constraints = constraints;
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
   * @param result JPA 查询分页结果
   * @return 用例层使用的分页结果
   */
  private static Data.Page<Data.Constraint> page(Page<RbacConstraintEntity> result) {
    return new Data.Page<>(
        result.getContent().stream().map(RbacConstraintEntity::toData).toList(),
        result.getNumber(),
        result.getSize(),
        result.getTotalElements());
  }

  /**
   * 按关系类型和启用状态组合筛选.
   *
   * @param relationType 关系类型过滤；null 表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.Constraint> constraints(
      String relationType, Boolean enabled, int page, int size) {
    PageRequest request = request(page, size);
    if (relationType != null && enabled != null) {
      return page(constraints.findByRelationTypeAndEnabled(relationType, enabled, request));
    }
    if (relationType != null) {
      return page(constraints.findByRelationType(relationType, request));
    }
    if (enabled != null) {
      return page(constraints.findByEnabled(enabled, request));
    }
    return page(constraints.findAll(request));
  }

  /**
   * 按编号读取约束定义.
   *
   * @param id 约束编号
   * @return 目标约束的数据
   */
  @Override
  public Data.Constraint constraint(Long id) {
    return constraints.findById(id).orElseThrow(BusinessException::missing).toData();
  }

  /**
   * 判断稳定标识是否已存在.
   *
   * @param key 稳定标识
   * @return 已存在时为 true
   */
  @Override
  public boolean constraintKeyExists(String key) {
    return constraints.existsByConstraintKey(key);
  }

  /**
   * 保存新建的约束定义.
   *
   * @param constraint 约束数据，编号忽略
   * @return 已保存的约束数据
   */
  @Override
  public Data.Constraint createConstraint(Data.Constraint constraint) {
    return constraints.saveAndFlush(new RbacConstraintEntity(constraint)).toData();
  }

  /**
   * 更新可修改字段.
   *
   * @param constraint 包含编号和完整新值的约束数据
   */
  @Override
  public void updateConstraint(Data.Constraint constraint) {
    constraints.findById(constraint.id()).orElseThrow(BusinessException::missing).apply(constraint);
  }

  /**
   * 删除约束定义.
   *
   * @param id 约束编号
   */
  @Override
  public void deleteConstraint(Long id) {
    constraints.deleteById(id);
  }

  /**
   * 读取某类关系的全部启用约束，按编号升序.
   *
   * @param relationType 关系类型
   * @return 按编号升序排列的约束定义
   */
  @Override
  public List<ConstraintDefinition> definitions(String relationType) {
    return constraints.findByRelationTypeAndEnabledTrueOrderByIdAsc(relationType).stream()
        .map(RbacConstraintEntity::toDefinition)
        .toList();
  }
}
