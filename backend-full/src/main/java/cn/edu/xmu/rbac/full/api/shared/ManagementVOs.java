package cn.edu.xmu.rbac.full.api.shared;

import cn.edu.xmu.rbac.service.port.Data;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

/** 管理后台响应，编号用字符串传输以保留精度. */
public final class ManagementVOs {
  private ManagementVOs() {}

  /**
   * 用户账号资料.
   *
   * @param id 用户编号
   * @param username 唯一登录账号
   * @param name 姓名
   * @param departmentId 所属部门编号
   */
  public record UserVO(String id, String username, String name, String departmentId) {}

  /**
   * 部门及其上级编号.
   *
   * @param id 部门编号
   * @param name 部门名称
   * @param parentId 父部门编号
   */
  public record DepartmentVO(String id, String name, String parentId) {}

  /**
   * 业务系统登记资料.
   *
   * @param id 系统编号
   * @param systemKey 系统标识
   * @param name 系统名称
   */
  public record SystemVO(String id, String systemKey, String name) {}

  /**
   * 角色及其所属部门.
   *
   * @param id 角色编号
   * @param name 角色名称
   * @param departmentId 所属部门编号
   */
  public record RoleVO(String id, String name, String departmentId) {}

  /**
   * 某个业务系统内的权限.
   *
   * @param id 权限编号
   * @param systemId 所属系统编号
   * @param code 权限编码
   * @param name 权限名称
   */
  public record PermissionVO(String id, String systemId, String code, String name) {}

  /**
   * RBAC2 关系约束定义.
   *
   * @param id 约束编号
   * @param key 稳定标识
   * @param name 展示名称
   * @param type 约束类型
   * @param relationType 关系类型
   * @param scopeType 作用域类型
   * @param scopeRef 作用域编号
   * @param parameters 规范化参数
   * @param enabled 是否启用
   * @param description 说明
   */
  public record ConstraintVO(
      String id,
      String key,
      String name,
      String type,
      String relationType,
      String scopeType,
      String scopeRef,
      Map<String, Object> parameters,
      boolean enabled,
      String description) {}

  /**
   * 管理后台从第 0 页开始的分页.
   *
   * @param <T> 数据项类型
   * @param items 当前页记录
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @param total 记录总数
   */
  public record PageVO<T>(List<T> items, int page, int size, long total) {}

  /**
   * 转换用户资料.
   *
   * @param user 用户数据
   * @return 用户响应
   */
  public static UserVO user(Data.User user) {
    return new UserVO(
        user.id().toString(), user.username(), user.name(), user.departmentId().toString());
  }

  /**
   * 转换部门资料.
   *
   * @param department 部门数据
   * @return 部门响应
   */
  public static DepartmentVO department(Data.Department department) {
    Long parent = department.parentId();
    return new DepartmentVO(
        department.id().toString(), department.name(), parent == null ? null : parent.toString());
  }

  /**
   * 转换系统资料.
   *
   * @param system 系统数据
   * @return 系统响应
   */
  public static SystemVO system(Data.System system) {
    return new SystemVO(system.id().toString(), system.systemKey(), system.name());
  }

  /**
   * 转换角色资料.
   *
   * @param role 角色数据
   * @return 角色响应
   */
  public static RoleVO role(Data.Role role) {
    return new RoleVO(role.id().toString(), role.name(), role.departmentId().toString());
  }

  /**
   * 转换权限资料.
   *
   * @param permission 权限数据
   * @return 权限响应
   */
  public static PermissionVO permission(Data.Permission permission) {
    return new PermissionVO(
        permission.id().toString(),
        permission.systemId().toString(),
        permission.code(),
        permission.name());
  }

  /**
   * 转换约束定义.
   *
   * @param constraint 约束数据
   * @return 约束响应
   */
  public static ConstraintVO constraint(Data.Constraint constraint) {
    Long scopeRef = constraint.scopeRef();
    return new ConstraintVO(
        constraint.id().toString(),
        constraint.key(),
        constraint.name(),
        constraint.type(),
        constraint.relationType(),
        constraint.scopeType(),
        scopeRef == null ? null : scopeRef.toString(),
        constraint.parameters(),
        constraint.enabled(),
        constraint.description());
  }

  /**
   * 转换分页元素并保留页码和总数.
   *
   * @param <T> 数据项类型
   * @param <V> 响应项类型
   * @param page 数据分页
   * @param mapper 转换函数
   * @return 响应分页
   */
  public static <T, V> PageVO<V> page(Data.Page<T> page, Function<T, V> mapper) {
    return new PageVO<>(
        page.items().stream().map(mapper).toList(), page.page(), page.size(), page.total());
  }
}
