package cn.edu.xmu.rbac.full.persistence;

import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import java.util.function.BiFunction;

/** R2DBC 查询行记录，只保存数据库原始列，验签和解密由服务层完成. */
public final class Rows {
  private Rows() {}

  /**
   * 用户行，name/phone 为密文列.
   *
   * @param id 用户编号
   * @param username 唯一登录账号
   * @param name AES 密文或历史明文
   * @param phone AES 密文或历史明文
   * @param passwordHash BCrypt 哈希
   * @param userHmac 用户资料签名
   * @param departmentId 所属部门编号
   */
  public record UserRow(
      Long id,
      String username,
      String name,
      String phone,
      String passwordHash,
      String userHmac,
      Long departmentId) {}

  /**
   * 身份目录用户行，附带所属部门名称.
   *
   * @param user 用户行
   * @param departmentName 所属部门显示名称
   */
  public record DirectoryUserRow(UserRow user, String departmentName) {}

  /**
   * 会话校验行，撤销和过期由数据库时钟计算.
   *
   * @param id 会话标识
   * @param userId 用户编号
   * @param revoked 是否已撤销
   * @param expired 是否已过期
   */
  public record SessionRow(String id, Long userId, boolean revoked, boolean expired) {}

  /**
   * 部门行.
   *
   * @param id 部门编号
   * @param name 部门名称
   * @param parentId 父部门编号
   */
  public record DepartmentRow(Long id, String name, Long parentId) {}

  /**
   * 身份目录部门行.
   *
   * @param id 部门编号
   * @param code 目录编码
   * @param name 部门名称
   * @param parentId 父部门编号
   * @param hasChildren 是否存在直接子部门
   */
  public record DirectoryDepartmentRow(
      Long id, String code, String name, Long parentId, boolean hasChildren) {}

  /**
   * 业务系统行.
   *
   * @param id 系统编号
   * @param systemKey 系统标识
   * @param name 系统名称
   */
  public record SystemRow(Long id, String systemKey, String name) {}

  /**
   * 权限行.
   *
   * @param id 权限编号
   * @param systemId 所属系统编号
   * @param code 权限编码
   * @param name 权限名称
   */
  public record PermissionRow(Long id, Long systemId, String code, String name) {}

  /**
   * 角色行.
   *
   * @param id 角色编号
   * @param name 角色名称
   * @param departmentId 所属部门编号
   */
  public record RoleRow(Long id, String name, Long departmentId) {}

  /**
   * 用户角色关系行.
   *
   * @param userId 用户编号
   * @param roleId 角色编号
   * @param hmac 关系签名
   */
  public record UserRoleRow(Long userId, Long roleId, String hmac) {}

  /**
   * 用户角色联表行，附带角色资料.
   *
   * @param roleId 角色编号
   * @param hmac 关系签名
   * @param roleName 角色名称
   * @param departmentId 角色所属部门编号
   */
  public record UserRoleLinkRow(Long roleId, String hmac, String roleName, Long departmentId) {}

  /**
   * 角色权限关系行.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @param hmac 关系签名
   */
  public record RolePermissionRow(Long roleId, Long permissionId, String hmac) {}

  /**
   * 角色权限联表行，附带权限资料.
   *
   * @param permissionId 权限编号
   * @param hmac 关系签名
   * @param systemId 权限所属系统编号
   * @param code 权限编码
   * @param name 权限名称
   */
  public record RolePermissionLinkRow(
      Long permissionId, String hmac, Long systemId, String code, String name) {}

  /**
   * 有效权限查询行，携带两条关系签名.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @param hmac 角色权限关系签名
   * @param code 权限编码
   */
  public record EffectivePermissionRow(
      Long roleId, Long permissionId, String hmac, String code) {}

  /**
   * 角色权限并集查询行，携带关系签名.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @param hmac 角色权限关系签名
   * @param systemId 权限所属系统编号
   * @param code 权限编码
   * @param name 权限名称
   */
  public record EffectiveRolePermissionRow(
      Long roleId,
      Long permissionId,
      String hmac,
      Long systemId,
      String code,
      String name) {}

  /**
   * 约束定义行.
   *
   * @param id 约束编号
   * @param key 稳定标识
   * @param name 展示名称
   * @param type 约束类型
   * @param relationType 关系类型
   * @param scopeType 作用域类型
   * @param scopeRef 作用域编号
   * @param parametersJson JSON 参数字符串
   * @param enabled 是否启用
   * @param description 说明
   */
  public record ConstraintRow(
      Long id,
      String key,
      String name,
      String type,
      String relationType,
      String scopeType,
      Long scopeRef,
      String parametersJson,
      boolean enabled,
      String description) {}

  /**
   * 读取可空字符串列.
   *
   * @param row 结果行
   * @param column 列名
   * @return 列值或 null
   */
  public static String string(Row row, String column) {
    return row.get(column, String.class);
  }

  /**
   * 读取可空编号列.
   *
   * @param row 结果行
   * @param column 列名
   * @return 编号或 null
   */
  public static Long number(Row row, String column) {
    Object value = row.get(column);
    if (value == null) {
      return null;
    }
    if (value instanceof Number number) {
      return number.longValue();
    }
    return Long.parseLong(value.toString());
  }

  /**
   * 读取 MySQL 0/1 标志列.
   *
   * @param row 结果行
   * @param column 列名
   * @return 非零时为 true
   */
  public static boolean flag(Row row, String column) {
    Object value = row.get(column);
    if (value instanceof Boolean bool) {
      return bool;
    }
    if (value instanceof Number number) {
      return number.intValue() != 0;
    }
    return value != null && !"0".equals(value.toString()) && !"false".equalsIgnoreCase(value.toString());
  }

  /**
   * 读取第一列自增值.
   *
   * @param row 结果行
   * @return 自增主键
   */
  public static long lastInsertId(Row row) {
    Object value = row.get(0);
    if (value instanceof Number number) {
      return number.longValue();
    }
    return Long.parseLong(value.toString());
  }

  /**
   * 用户行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, UserRow> userMapper() {
    return (row, meta) ->
        new UserRow(
            number(row, "id"),
            string(row, "username"),
            string(row, "name"),
            string(row, "phone"),
            string(row, "password_hash"),
            string(row, "user_hmac"),
            number(row, "department_id"));
  }

  /**
   * 目录用户行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, DirectoryUserRow> directoryUserMapper() {
    var user = userMapper();
    return (row, meta) ->
        new DirectoryUserRow(user.apply(row, meta), string(row, "department_name"));
  }

  /**
   * 会话行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, SessionRow> sessionMapper() {
    return (row, meta) ->
        new SessionRow(
            string(row, "id"),
            number(row, "user_id"),
            flag(row, "revoked"),
            flag(row, "expired"));
  }

  /**
   * 部门行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, DepartmentRow> departmentMapper() {
    return (row, meta) ->
        new DepartmentRow(number(row, "id"), string(row, "name"), number(row, "parent_id"));
  }

  /**
   * 目录部门行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, DirectoryDepartmentRow> directoryDepartmentMapper() {
    return (row, meta) ->
        new DirectoryDepartmentRow(
            number(row, "id"),
            string(row, "code"),
            string(row, "name"),
            number(row, "parent_id"),
            flag(row, "has_children"));
  }

  /**
   * 系统行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, SystemRow> systemMapper() {
    return (row, meta) ->
        new SystemRow(number(row, "id"), string(row, "system_key"), string(row, "name"));
  }

  /**
   * 权限行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, PermissionRow> permissionMapper() {
    return (row, meta) ->
        new PermissionRow(
            number(row, "id"), number(row, "system_id"), string(row, "code"), string(row, "name"));
  }

  /**
   * 角色行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, RoleRow> roleMapper() {
    return (row, meta) ->
        new RoleRow(number(row, "id"), string(row, "name"), number(row, "department_id"));
  }

  /**
   * 用户角色关系行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, UserRoleRow> userRoleMapper() {
    return (row, meta) ->
        new UserRoleRow(number(row, "user_id"), number(row, "role_id"), string(row, "hmac"));
  }

  /**
   * 用户角色联表行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, UserRoleLinkRow> userRoleLinkMapper() {
    return (row, meta) ->
        new UserRoleLinkRow(
            number(row, "role_id"),
            string(row, "hmac"),
            string(row, "role_name"),
            number(row, "department_id"));
  }

  /**
   * 角色权限关系行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, RolePermissionRow> rolePermissionMapper() {
    return (row, meta) ->
        new RolePermissionRow(
            number(row, "role_id"), number(row, "permission_id"), string(row, "hmac"));
  }

  /**
   * 角色权限联表行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, RolePermissionLinkRow> rolePermissionLinkMapper() {
    return (row, meta) ->
        new RolePermissionLinkRow(
            number(row, "permission_id"),
            string(row, "hmac"),
            number(row, "system_id"),
            string(row, "code"),
            string(row, "name"));
  }

  /**
   * 有效权限行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, EffectivePermissionRow> effectivePermissionMapper() {
    return (row, meta) ->
        new EffectivePermissionRow(
            number(row, "role_id"),
            number(row, "permission_id"),
            string(row, "hmac"),
            string(row, "code"));
  }

  /**
   * 角色权限并集行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, EffectiveRolePermissionRow>
      effectiveRolePermissionMapper() {
    return (row, meta) ->
        new EffectiveRolePermissionRow(
            number(row, "role_id"),
            number(row, "permission_id"),
            string(row, "hmac"),
            number(row, "system_id"),
            string(row, "code"),
            string(row, "name"));
  }

  /**
   * 约束定义行映射器.
   *
   * @return 行映射函数
   */
  public static BiFunction<Row, RowMetadata, ConstraintRow> constraintMapper() {
    return (row, meta) ->
        new ConstraintRow(
            number(row, "id"),
            string(row, "constraint_key"),
            string(row, "name"),
            string(row, "constraint_type"),
            string(row, "relation_type"),
            string(row, "scope_type"),
            number(row, "scope_ref"),
            string(row, "parameters"),
            flag(row, "enabled"),
            string(row, "description"));
  }
}
