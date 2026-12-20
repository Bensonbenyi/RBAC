package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.full.persistence.Rows.DepartmentRow;
import cn.edu.xmu.rbac.full.persistence.Rows.DirectoryDepartmentRow;
import cn.edu.xmu.rbac.full.persistence.Rows.EffectivePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.EffectiveRolePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.PermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RolePermissionLinkRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RolePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.full.persistence.Rows.SystemRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRoleLinkRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRoleRow;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 角色、权限、部门、系统与授权关系的 R2DBC 查询. */
@Repository
public class AuthorizationR2dbcRepository {
  private static final String RECURSIVE_FROM_USER =
      """
      WITH RECURSIVE reachable AS (
        SELECT ur.role_id AS role_id FROM user_role ur WHERE ur.user_id = :userId
        UNION
        SELECT ri.junior_role_id FROM role_inheritance ri
        JOIN reachable reach ON ri.senior_role_id = reach.role_id
      )
      """;
  private static final String RECURSIVE_FROM_ROOT =
      """
      WITH RECURSIVE reachable AS (
        SELECT CAST(:root AS SIGNED) AS role_id
        UNION
        SELECT ri.junior_role_id FROM role_inheritance ri
        JOIN reachable reach ON ri.senior_role_id = reach.role_id
      )
      """;

  private final DatabaseClient db;

  /**
   * 注入响应式数据库客户端.
   *
   * @param db R2DBC 查询入口
   */
  public AuthorizationR2dbcRepository(DatabaseClient db) {
    this.db = db;
  }

  /**
   * 读取分页总数.
   *
   * @param sql 已绑定条件的计数 SQL
   * @return 总数
   */
  private Mono<Long> count(String sql) {
    return db.sql(sql).map((row, meta) -> Rows.number(row, "total")).one();
  }

  /**
   * 查询部门是否存在及资料.
   *
   * @param id 部门编号
   * @return 部门行；不存在时为空
   */
  public Mono<DepartmentRow> findDepartment(Long id) {
    return db.sql("SELECT id, name, parent_id FROM department WHERE id = :id")
        .bind("id", id)
        .map(Rows.departmentMapper())
        .one();
  }

  /**
   * 分页查询部门，按编号升序.
   *
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页部门行
   */
  public Flux<DepartmentRow> pageDepartments(int limit, long offset) {
    return db.sql("SELECT id, name, parent_id FROM department ORDER BY id LIMIT :limit OFFSET :offset")
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.departmentMapper())
        .all();
  }

  /**
   * 统计部门数量.
   *
   * @return 部门总数
   */
  public Mono<Long> countDepartments() {
    return count("SELECT COUNT(*) AS total FROM department");
  }

  /**
   * 分页查询一层身份目录部门，支持名称或编码关键词.
   *
   * @param parentId 父部门编号，根层为 null
   * @param keyword 关键词，空串匹配全部
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页目录部门行
   */
  public Flux<DirectoryDepartmentRow> directoryDepartments(
      Long parentId, String keyword, int limit, long offset) {
    String parent = parentId == null ? "d.parent_id IS NULL" : "d.parent_id = :parentId";
    String sql =
        "SELECT d.id AS id, CONCAT('D', d.id) AS code, d.name AS name, d.parent_id AS parent_id,"
            + " EXISTS(SELECT 1 FROM department c WHERE c.parent_id = d.id) AS has_children"
            + " FROM department d WHERE "
            + parent
            + " AND (LOCATE(:keyword, d.name) > 0 OR LOCATE(:keyword, CONCAT('D', d.id)) > 0)"
            + " ORDER BY d.id LIMIT :limit OFFSET :offset";
    var spec = db.sql(sql).bind("keyword", keyword).bind("limit", limit).bind("offset", offset);
    if (parentId != null) {
      spec = spec.bind("parentId", parentId);
    }
    return spec.map(Rows.directoryDepartmentMapper()).all();
  }

  /**
   * 统计一层身份目录部门数量.
   *
   * @param parentId 父部门编号，根层为 null
   * @param keyword 关键词，空串匹配全部
   * @return 部门总数
   */
  public Mono<Long> countDirectoryDepartments(Long parentId, String keyword) {
    String parent = parentId == null ? "d.parent_id IS NULL" : "d.parent_id = :parentId";
    String sql =
        "SELECT COUNT(*) AS total FROM department d WHERE "
            + parent
            + " AND (LOCATE(:keyword, d.name) > 0 OR LOCATE(:keyword, CONCAT('D', d.id)) > 0)";
    var spec = db.sql(sql).bind("keyword", keyword);
    if (parentId != null) {
      spec = spec.bind("parentId", parentId);
    }
    return spec.map((row, meta) -> Rows.number(row, "total")).one();
  }

  /**
   * 按编号读取业务系统.
   *
   * @param id 系统编号
   * @return 系统行；不存在时为空
   */
  public Mono<SystemRow> findSystem(Long id) {
    return db.sql("SELECT id, system_key, name FROM business_system WHERE id = :id")
        .bind("id", id)
        .map(Rows.systemMapper())
        .one();
  }

  /**
   * 分页查询业务系统，按编号升序.
   *
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页系统行
   */
  public Flux<SystemRow> pageSystems(int limit, long offset) {
    return db.sql(
            "SELECT id, system_key, name FROM business_system ORDER BY id LIMIT :limit OFFSET :offset")
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.systemMapper())
        .all();
  }

  /**
   * 统计业务系统数量.
   *
   * @return 系统总数
   */
  public Mono<Long> countSystems() {
    return count("SELECT COUNT(*) AS total FROM business_system");
  }

  /**
   * 按编号读取权限.
   *
   * @param id 权限编号
   * @return 权限行；不存在时为空
   */
  public Mono<PermissionRow> findPermission(Long id) {
    return db.sql("SELECT id, system_id, code, name FROM permission WHERE id = :id")
        .bind("id", id)
        .map(Rows.permissionMapper())
        .one();
  }

  /**
   * 以排他行锁读取权限，串行化同一权限的反向基数写入.
   *
   * @param id 权限编号
   * @return 权限行；不存在时为空
   */
  public Mono<PermissionRow> lockPermission(Long id) {
    return db.sql("SELECT id, system_id, code, name FROM permission WHERE id = :id FOR UPDATE")
        .bind("id", id)
        .map(Rows.permissionMapper())
        .one();
  }

  /**
   * 分页查询系统权限，按编号升序.
   *
   * @param systemId 系统编号
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页权限行
   */
  public Flux<PermissionRow> pagePermissions(Long systemId, int limit, long offset) {
    return db.sql(
            "SELECT id, system_id, code, name FROM permission WHERE system_id = :systemId"
                + " ORDER BY id LIMIT :limit OFFSET :offset")
        .bind("systemId", systemId)
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.permissionMapper())
        .all();
  }

  /**
   * 统计系统权限数量.
   *
   * @param systemId 系统编号
   * @return 权限总数
   */
  public Mono<Long> countPermissions(Long systemId) {
    return db.sql("SELECT COUNT(*) AS total FROM permission WHERE system_id = :systemId")
        .bind("systemId", systemId)
        .map((row, meta) -> Rows.number(row, "total"))
        .one();
  }

  /**
   * 按编号读取角色.
   *
   * @param id 角色编号
   * @return 角色行；不存在时为空
   */
  public Mono<RoleRow> findRole(Long id) {
    return db.sql("SELECT id, name FROM `role` WHERE id = :id")
        .bind("id", id)
        .map(Rows.roleMapper())
        .one();
  }

  /**
   * 以排他行锁读取角色，串行化同一角色的并发授权写入.
   *
   * @param id 角色编号
   * @return 角色行；不存在时为空
   */
  public Mono<RoleRow> lockRole(Long id) {
    return db.sql("SELECT id, name FROM `role` WHERE id = :id FOR UPDATE")
        .bind("id", id)
        .map(Rows.roleMapper())
        .one();
  }

  /**
   * 分页查询部门角色，按编号升序.
   *
   * @param departmentId 部门编号
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页角色行
   */
  public Flux<RoleRow> pageRoles(Long departmentId, int limit, long offset) {
    return db.sql(
            "SELECT r.id, r.name FROM department_role dr"
                + " JOIN `role` r ON r.id = dr.role_id"
                + " WHERE dr.department_id = :departmentId"
                + " ORDER BY r.id LIMIT :limit OFFSET :offset")
        .bind("departmentId", departmentId)
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.roleMapper())
        .all();
  }

  /**
   * 统计部门角色数量.
   *
   * @param departmentId 部门编号
   * @return 角色总数
   */
  public Mono<Long> countRoles(Long departmentId) {
    return db.sql(
            "SELECT COUNT(*) AS total FROM department_role WHERE department_id = :departmentId")
        .bind("departmentId", departmentId)
        .map((row, meta) -> Rows.number(row, "total"))
        .one();
  }

  /**
   * 判断角色名称是否已存在.
   *
   * @param name 角色名称
   * @return 已存在时为 true
   */
  public Mono<Boolean> roleNameExists(String name) {
    return db.sql("SELECT COUNT(*) AS total FROM `role` WHERE name = :name")
        .bind("name", name)
        .map((row, meta) -> Rows.number(row, "total"))
        .one()
        .map(total -> total > 0);
  }

  /**
   * 判断角色是否属于指定部门可分配集合.
   *
   * @param departmentId 部门编号
   * @param roleId 角色编号
   * @return 部门可分配该角色时为 true
   */
  public Mono<Boolean> roleAssignableToDepartment(Long departmentId, Long roleId) {
    return db.sql(
            "SELECT COUNT(*) AS total FROM department_role"
                + " WHERE department_id = :departmentId AND role_id = :roleId")
        .bind("departmentId", departmentId)
        .bind("roleId", roleId)
        .map((row, meta) -> Rows.number(row, "total"))
        .one()
        .map(total -> total > 0);
  }

  /**
   * 创建角色并返回生成的编号.
   *
   * @param departmentId 部门编号
   * @param name 角色名称
   * @return 新角色编号
   */
  public Mono<Long> createRole(Long departmentId, String name) {
    return db.sql("INSERT INTO `role`(name) VALUES (:name)")
        .bind("name", name)
        .then()
        .then(lastInsertId())
        .flatMap(
            id ->
                db.sql(
                        "INSERT INTO department_role(department_id, role_id)"
                            + " VALUES (:departmentId, :roleId)")
                    .bind("departmentId", departmentId)
                    .bind("roleId", id)
                    .then()
                    .thenReturn(id));
  }

  /**
   * 读取当前连接的上一次自增主键.
   *
   * @return 自增主键
   */
  private Mono<Long> lastInsertId() {
    return db.sql("SELECT LAST_INSERT_ID() AS id")
        .map((row, meta) -> Rows.lastInsertId(row))
        .one();
  }

  /**
   * 修改角色名称.
   *
   * @param id 角色编号
   * @param name 新名称
   * @return 更新完成信号
   */
  public Mono<Void> renameRole(Long id, String name) {
    return db.sql("UPDATE `role` SET name = :name WHERE id = :id")
        .bind("name", name)
        .bind("id", id)
        .then();
  }

  /**
   * 删除角色.
   *
   * @param id 角色编号
   * @return 删除完成信号
   */
  public Mono<Void> deleteRole(Long id) {
    return db.sql("DELETE FROM `role` WHERE id = :id").bind("id", id).then();
  }

  /**
   * 查询高级角色直接继承的基础角色.
   *
   * @param roleId 高级角色编号
   * @return 基础角色行
   */
  public Flux<RoleRow> inheritedRoles(Long roleId) {
    return db.sql(
            "SELECT r.id, r.name FROM role_inheritance ri"
                + " JOIN `role` r ON r.id = ri.junior_role_id"
                + " WHERE ri.senior_role_id = :roleId ORDER BY r.id")
        .bind("roleId", roleId)
        .map(Rows.roleMapper())
        .all();
  }

  /**
   * 写入高级角色到基础角色的直接继承关联.
   *
   * @param seniorId 高级角色编号
   * @param juniorId 基础角色编号
   * @return 写入完成信号
   */
  public Mono<Void> inheritRole(Long seniorId, Long juniorId) {
    return db.sql(
            "INSERT INTO role_inheritance(senior_role_id, junior_role_id)"
                + " VALUES (:seniorId, :juniorId)")
        .bind("seniorId", seniorId)
        .bind("juniorId", juniorId)
        .then();
  }

  /**
   * 删除一条直接继承关联.
   *
   * @param seniorId 高级角色编号
   * @param juniorId 基础角色编号
   * @return 删除完成信号
   */
  public Mono<Void> removeInheritance(Long seniorId, Long juniorId) {
    return db.sql(
            "DELETE FROM role_inheritance"
                + " WHERE senior_role_id = :seniorId AND junior_role_id = :juniorId")
        .bind("seniorId", seniorId)
        .bind("juniorId", juniorId)
        .then();
  }

  /**
   * 查询用户直接持有的角色关系及签名.
   *
   * @param userId 用户编号
   * @return 用户角色关系行
   */
  public Flux<UserRoleRow> userRoleRows(Long userId) {
    return db.sql(
            "SELECT user_id, role_id, hmac FROM user_role WHERE user_id = :userId ORDER BY role_id")
        .bind("userId", userId)
        .map(Rows.userRoleMapper())
        .all();
  }

  /**
   * 查询用户直接持有的角色及关系签名.
   *
   * @param userId 用户编号
   * @return 用户角色联表行
   */
  public Flux<UserRoleLinkRow> userRoleLinks(Long userId) {
    return db.sql(
            "SELECT ur.role_id AS role_id, ur.hmac AS hmac, r.name AS role_name"
                + " FROM user_role ur JOIN `role` r ON r.id = ur.role_id"
                + " WHERE ur.user_id = :userId ORDER BY r.id")
        .bind("userId", userId)
        .map(Rows.userRoleLinkMapper())
        .all();
  }

  /**
   * 读取拥有该角色的用户编号.
   *
   * @param roleId 角色编号
   * @return 用户编号集合
   */
  public Flux<Long> usersOfRole(Long roleId) {
    return db.sql("SELECT user_id FROM user_role WHERE role_id = :roleId ORDER BY user_id")
        .bind("roleId", roleId)
        .map((row, meta) -> Rows.number(row, "user_id"))
        .all();
  }

  /**
   * 读取直接持有该权限的角色编号.
   *
   * @param permissionId 权限编号
   * @return 角色编号集合
   */
  public Flux<Long> rolesOfPermission(Long permissionId) {
    return db.sql(
            "SELECT role_id FROM role_permission WHERE permission_id = :permissionId"
                + " ORDER BY role_id")
        .bind("permissionId", permissionId)
        .map((row, meta) -> Rows.number(row, "role_id"))
        .all();
  }

  /**
   * 批量读取权限所属系统.
   *
   * @param permissionIds 权限编号集合
   * @return 权限编号到系统编号的映射
   */
  public Mono<Map<Long, Long>> permissionSystems(Collection<Long> permissionIds) {
    if (permissionIds.isEmpty()) {
      return Mono.just(Map.of());
    }
    StringBuilder sql = new StringBuilder("SELECT id, system_id FROM permission WHERE id IN (");
    Map<String, Long> bindings = new LinkedHashMap<>();
    int index = 0;
    for (Long id : permissionIds) {
      if (index > 0) {
        sql.append(", ");
      }
      String name = "id" + index;
      sql.append(':').append(name);
      bindings.put(name, id);
      index++;
    }
    sql.append(')');
    var spec = db.sql(sql.toString());
    for (Map.Entry<String, Long> binding : bindings.entrySet()) {
      spec = spec.bind(binding.getKey(), binding.getValue());
    }
    return spec.map(
            (row, meta) -> Map.entry(Rows.number(row, "id"), Rows.number(row, "system_id")))
        .all()
        .collectMap(Map.Entry::getKey, Map.Entry::getValue);
  }

  /**
   * 查询角色直接权限及签名.
   *
   * @param roleId 角色编号
   * @return 角色权限联表行
   */
  public Flux<RolePermissionLinkRow> rolePermissionLinks(Long roleId) {
    return db.sql(
            "SELECT rp.permission_id AS permission_id, rp.hmac AS hmac,"
                + " p.system_id AS system_id, p.code AS code, p.name AS name"
                + " FROM role_permission rp JOIN permission p ON p.id = rp.permission_id"
                + " WHERE rp.role_id = :roleId ORDER BY p.id")
        .bind("roleId", roleId)
        .map(Rows.rolePermissionLinkMapper())
        .all();
  }

  /**
   * 查询角色直接权限关系行.
   *
   * @param roleId 角色编号
   * @return 角色权限关系行
   */
  public Flux<RolePermissionRow> rolePermissionRows(Long roleId) {
    return db.sql(
            "SELECT role_id, permission_id, hmac FROM role_permission"
                + " WHERE role_id = :roleId ORDER BY permission_id")
        .bind("roleId", roleId)
        .map(Rows.rolePermissionMapper())
        .all();
  }

  /**
   * 保存用户角色关联及签名.
   *
   * @param userId 用户编号
   * @param roleId 角色编号
   * @param hmac 关系签名
   * @return 写入完成信号
   */
  public Mono<Void> insertUserRole(Long userId, Long roleId, String hmac) {
    return db.sql("INSERT INTO user_role(user_id, role_id, hmac) VALUES (:userId, :roleId, :hmac)")
        .bind("userId", userId)
        .bind("roleId", roleId)
        .bind("hmac", hmac)
        .then();
  }

  /**
   * 删除用户角色关联.
   *
   * @param userId 用户编号
   * @param roleId 角色编号
   * @return 删除完成信号
   */
  public Mono<Void> deleteUserRole(Long userId, Long roleId) {
    return db.sql("DELETE FROM user_role WHERE user_id = :userId AND role_id = :roleId")
        .bind("userId", userId)
        .bind("roleId", roleId)
        .then();
  }

  /**
   * 保存角色权限关联及签名.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @param hmac 关系签名
   * @return 写入完成信号
   */
  public Mono<Void> insertRolePermission(Long roleId, Long permissionId, String hmac) {
    return db.sql(
            "INSERT INTO role_permission(role_id, permission_id, hmac)"
                + " VALUES (:roleId, :permissionId, :hmac)")
        .bind("roleId", roleId)
        .bind("permissionId", permissionId)
        .bind("hmac", hmac)
        .then();
  }

  /**
   * 删除角色权限关联.
   *
   * @param roleId 角色编号
   * @param permissionId 权限编号
   * @return 删除完成信号
   */
  public Mono<Void> deleteRolePermission(Long roleId, Long permissionId) {
    return db.sql(
            "DELETE FROM role_permission WHERE role_id = :roleId AND permission_id = :permissionId")
        .bind("roleId", roleId)
        .bind("permissionId", permissionId)
        .then();
  }

  /**
   * 用递归 CTE 查询用户在指定系统内的有效权限行，供逐行验签.
   *
   * @param userId 用户编号
   * @param systemKey 系统标识
   * @return 有效权限行
   */
  public Flux<EffectivePermissionRow> permissionsForUser(Long userId, String systemKey) {
    return db.sql(
            RECURSIVE_FROM_USER
                + """
                SELECT DISTINCT rp.role_id AS role_id, rp.permission_id AS permission_id,
                       rp.hmac AS hmac, p.code AS code
                FROM reachable reach
                JOIN role_permission rp ON rp.role_id = reach.role_id
                JOIN permission p ON p.id = rp.permission_id
                JOIN business_system s ON s.id = p.system_id
                WHERE s.system_key = :systemKey
                ORDER BY code
                """)
        .bind("userId", userId)
        .bind("systemKey", systemKey)
        .map(Rows.effectivePermissionMapper())
        .all();
  }

  /**
   * 用递归 CTE 查询用户可达角色，按编号升序.
   *
   * @param userId 用户编号
   * @return 可达角色行
   */
  public Flux<RoleRow> rolesForUser(Long userId) {
    return db.sql(
            RECURSIVE_FROM_USER
                + """
                SELECT r.id AS id, r.name AS name
                FROM reachable reach JOIN `role` r ON r.id = reach.role_id
                ORDER BY r.id
                """)
        .bind("userId", userId)
        .map(Rows.roleMapper())
        .all();
  }

  /**
   * 查询角色及全部可达基础角色的权限并集，供逐行验签.
   *
   * @param roleId 角色编号
   * @return 权限并集行
   */
  public Flux<EffectiveRolePermissionRow> effectiveRolePermissions(Long roleId) {
    return db.sql(
            RECURSIVE_FROM_ROOT
                + """
                SELECT DISTINCT rp.role_id AS role_id, rp.permission_id AS permission_id,
                       rp.hmac AS hmac, p.system_id AS system_id, p.code AS code, p.name AS name
                FROM reachable reach
                JOIN role_permission rp ON rp.role_id = reach.role_id
                JOIN permission p ON p.id = rp.permission_id
                ORDER BY rp.permission_id
                """)
        .bind("root", roleId)
        .map(Rows.effectiveRolePermissionMapper())
        .all();
  }

  /**
   * 计算从单个角色出发可达的角色编号集合，用于检测继承环.
   *
   * @param root 起始角色编号
   * @return 可达角色编号
   */
  public Flux<Long> reachableRoleIds(Long root) {
    return db.sql(RECURSIVE_FROM_ROOT + "SELECT role_id FROM reachable")
        .bind("root", root)
        .map((row, meta) -> Rows.number(row, "role_id"))
        .all();
  }
}
