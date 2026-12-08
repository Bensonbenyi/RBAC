package cn.edu.xmu.rbac.service.port;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import java.util.List;

/** 约束定义的持久化端口. */
public interface ConstraintStore {
  /**
   * 分页查询约束定义，按编号升序.
   *
   * @param relationType 关系类型过滤；null 表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  Data.Page<Data.Constraint> constraints(String relationType, Boolean enabled, int page, int size);

  /**
   * 按编号读取约束定义.
   *
   * @param id 约束编号
   * @return 目标约束的数据
   */
  Data.Constraint constraint(Long id);

  /**
   * 判断稳定标识是否已存在.
   *
   * @param key 稳定标识
   * @return 已存在时为 true
   */
  boolean constraintKeyExists(String key);

  /**
   * 保存新建的约束定义.
   *
   * @param constraint 约束数据，编号忽略
   * @return 已保存的约束数据
   */
  Data.Constraint createConstraint(Data.Constraint constraint);

  /**
   * 更新可修改字段.
   *
   * @param constraint 包含编号和完整新值的约束数据
   */
  void updateConstraint(Data.Constraint constraint);

  /**
   * 删除约束定义.
   *
   * @param id 约束编号
   */
  void deleteConstraint(Long id);

  /**
   * 读取某类关系的全部启用约束，按编号升序.
   *
   * @param relationType 关系类型
   * @return 按编号升序排列的约束定义
   */
  List<ConstraintDefinition> definitions(String relationType);
}
