package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.RbacConstraintEntity;
import java.util.List;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

/** Spring Data JPA 的约束定义仓储. */
public interface RbacConstraintJpaRepository extends JpaRepository<RbacConstraintEntity, Long> {

  /**
   * 判断稳定标识是否已存在.
   *
   * @param constraintKey 稳定标识
   * @return 存在时为 true
   */
  boolean existsByConstraintKey(String constraintKey);

  /**
   * 按关系类型和启用状态筛选.
   *
   * @param relationType 关系类型
   * @param enabled 启用状态
   * @param pageable JPA 分页及排序条件
   * @return 包含当前页记录及总数的分页结果
   */
  Page<RbacConstraintEntity> findByRelationTypeAndEnabled(
      String relationType, boolean enabled, Pageable pageable);

  /**
   * 按关系类型筛选.
   *
   * @param relationType 关系类型
   * @param pageable JPA 分页及排序条件
   * @return 包含当前页记录及总数的分页结果
   */
  Page<RbacConstraintEntity> findByRelationType(String relationType, Pageable pageable);

  /**
   * 按启用状态筛选.
   *
   * @param enabled 启用状态
   * @param pageable JPA 分页及排序条件
   * @return 包含当前页记录及总数的分页结果
   */
  Page<RbacConstraintEntity> findByEnabled(boolean enabled, Pageable pageable);

  /**
   * 读取某类关系的全部启用约束，按编号升序.
   *
   * @param relationType 关系类型
   * @return 按编号升序排列的约束定义
   */
  List<RbacConstraintEntity> findByRelationTypeAndEnabledTrueOrderByIdAsc(String relationType);
}
