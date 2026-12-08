package cn.edu.xmu.rbac.service.port;

/** 约束定义的查询与维护用例契约. */
public interface ConstraintUseCase {
  /**
   * 分页查询约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param relationType 关系类型过滤；null 表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  Data.Page<Data.Constraint> list(
      Data.Identity actor, String relationType, Boolean enabled, int page, int size);

  /**
   * 读取单条约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   * @return 目标约束的数据
   */
  Data.Constraint get(Data.Identity actor, Long id);

  /**
   * 创建约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param command 包含完整新值的约束数据
   * @return 已保存的约束数据
   */
  Data.Constraint create(Data.Identity actor, Data.Constraint command);

  /**
   * 修改名称、参数、启用状态或说明.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   * @param command 可替换字段
   */
  void update(Data.Identity actor, Long id, Data.ConstraintPatch command);

  /**
   * 删除约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   */
  void delete(Data.Identity actor, Long id);
}
