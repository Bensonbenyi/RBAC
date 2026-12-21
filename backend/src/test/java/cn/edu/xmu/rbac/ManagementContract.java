package cn.edu.xmu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.DepartmentRoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RoleInheritanceEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

abstract class ManagementContract extends ContractFixture {
  @Test
  void returnsNoEffectivePermissionsForUserWithoutRoles() {
    assertTrue(effectiveAccess.permissionsForUser(userId("other"), "rbac").isEmpty());
  }

  @Test
  void loadsCompositeKeysFromPersistedAuthorizationRows() {
    long user = userId("viewer");
    long role = roleId("viewer");
    long permission = permissionId("rbac", "ui.users");
    long junior = roleId("teacher");
    grant(201, role, permission);
    inherit(201, role, junior);
    assertEquals(
        new UserRoleEntity.Key(user, role),
        entities.find(UserRoleEntity.class, new UserRoleEntity.Key(user, role)).getId());
    assertEquals(
        new RolePermissionEntity.Key(role, permission),
        entities
            .find(RolePermissionEntity.class, new RolePermissionEntity.Key(role, permission))
            .getId());
    assertEquals(
        new RoleInheritanceEntity.Key(role, junior),
        entities
            .find(RoleInheritanceEntity.class, new RoleInheritanceEntity.Key(role, junior))
            .getId());
  }

  @Test
  @DisplayName("BB-USER-06-01 BB-ROLE-06-01")
  void listsDirectGrantsSeparatelyFromInheritedPermissions() {
    long user = userId("viewer");
    long role = roleId("viewer");
    long permission = permissionId("rbac", "ui.users");
    grant(201, role, permission);
    assertTrue(
        expect(200, "GET", "/api/users/" + user + "/roles", null, token)
            .toString()
            .contains("viewer"));
    assertTrue(
        expect(200, "GET", "/api/roles/" + role + "/permissions", null, token)
            .toString()
            .contains("ui.users"));
  }

  @Test
  void preservesHttpRoutingErrors() {
    expect(404, "GET", "/api/unknown-resource", null, token);
    var response = expect(405, "PUT", "/api/users", "{}", token);
    assertEquals("METHOD_NOT_ALLOWED", response.get("code").asText());
  }

  @Test
  void validatesInputAndRemovedEndpoints() {
    expect(405, "POST", "/api/users", "{}", token);
    expect(404, "GET", "/api/users/" + userId("viewer"), null, token);
    expect(404, "PATCH", "/api/users/" + userId("viewer"), "{}", token);
    expect(404, "DELETE", "/api/users/" + userId("viewer"), null, token);
    expect(405, "PATCH", "/auth/me", "{}", token);
    expect(405, "GET", "/api/roles/" + roleId("reviewer"), null, token);
    expect(400, "GET", "/api/users?size=101", null, token);
    expect(400, "GET", "/api/users/-1/roles", null, token);
    expect(
        400,
        "POST",
        "/api/roles/" + roleId("reviewer") + "/permissions",
        "{\"permissionId\":1,\"systemId\":2}",
        token);
  }

  @Test
  @DisplayName("BB-USER-06-02")
  void enforcesDirectDepartmentScope() {
    var list = expect(200, "GET", "/api/users", null, token);
    assertEquals(3, list.get("total").asInt());
    assertFalse(list.path("items").get(0).has("phone"));
    expect(403, "GET", "/api/users/" + userId("other") + "/roles", null, token);
    long otherDept = store.userByUsername("other").departmentId();
    long otherRole = store.createRole(otherDept, "其他部门角色").id();
    expect(
        403,
        "POST",
        "/api/users/" + userId("viewer") + "/roles",
        "{\"roleId\":\"" + otherRole + "\"}",
        token);
  }

  @Test
  @DisplayName("BB-USER-07-03 BB-ROLE-09-01")
  void restrictsAssignableRolesByDepartmentSideMapping() {
    long adminDept = store.userByUsername("admin").departmentId();
    long otherDept = store.userByUsername("other").departmentId();
    var foreign = store.createRole(otherDept, "跨部门共享候选");
    String options = "/api/roles/options?page=0&size=100";
    assertFalse(expect(200, "GET", options, null, token).toString().contains("跨部门共享候选"));
    expect(
        403,
        "POST",
        "/api/users/" + userId("viewer") + "/roles",
        "{\"roleId\":\"" + foreign.id() + "\"}",
        token);
    insert(
        "insert into department_role(department_id, role_id) values ("
            + adminDept
            + ", "
            + foreign.id()
            + ");");
    entities.clear();
    var departmentRoleKey = new DepartmentRoleEntity.Key(adminDept, foreign.id());
    assertEquals(
        departmentRoleKey, entities.find(DepartmentRoleEntity.class, departmentRoleKey).getId());
    assertTrue(expect(200, "GET", options, null, token).toString().contains("跨部门共享候选"));
    expect(
        201,
        "POST",
        "/api/users/" + userId("viewer") + "/roles",
        "{\"roleId\":\"" + foreign.id() + "\"}",
        token);
    assertEquals(
        1L,
        entities
            .createQuery(
                "select count(link) from UserRoleEntity link "
                    + "where link.id.userId = :user and link.id.roleId = :role",
                Long.class)
            .setParameter("user", userId("viewer"))
            .setParameter("role", foreign.id())
            .getSingleResult());
  }

  @Test
  @DisplayName("BB-USER-08-02")
  void assignsAndRevokesRoleWithConflictAndIdempotence() {
    var role = expect(201, "POST", "/api/roles", "{\"name\":\"临时角色\"}", token);
    expect(409, "POST", "/api/roles", "{\"name\":\"临时角色\"}", token);
    String roleId = role.get("id").asText();
    expect(204, "PATCH", "/api/roles/" + roleId, "{\"name\":\"已改名\"}", token);
    assertTrue(expect(200, "GET", "/api/roles", null, token).toString().contains("已改名"));
    String path = "/api/users/" + userId("viewer") + "/roles";
    expect(201, "POST", path, "{\"roleId\":\"" + roleId + "\"}", token);
    assertEquals(
        "CONFLICT",
        expect(409, "POST", path, "{\"roleId\":\"" + roleId + "\"}", token).get("code").asText());
    expect(409, "DELETE", "/api/roles/" + roleId, null, token);
    expect(204, "DELETE", path + "/" + roleId, null, token);
    expect(204, "DELETE", path + "/" + roleId, null, token);
    expect(204, "DELETE", "/api/roles/" + roleId, null, token);
  }

  @Test
  @DisplayName(
      "BB-USER-07-07 BB-USER-08-03 BB-ROLE-04-03 BB-ROLE-05-03 BB-ROLE-06-03 " + "BB-ROLE-13-02")
  void rejectsUnknownResources() {
    expect(404, "GET", "/api/roles/9999999/effective-permissions", null, token);
    expect(404, "GET", "/api/roles/9999999/permissions", null, token);
    String role = "/api/roles/" + roleId("reviewer");
    expect(400, "PATCH", role, "{\"name\":\"" + "x".repeat(101) + "\"}", token);
    expect(400, "DELETE", "/api/roles/0", null, token);
    String userRoles = "/api/users/" + userId("viewer") + "/roles";
    expect(400, "POST", userRoles, "{\"roleId\":0}", token);
    expect(404, "DELETE", userRoles + "/9999999", null, token);
  }

  @Test
  @DisplayName(
      "BB-ROLE-01-03 BB-ROLE-09-02 BB-ROLE-09-03 BB-DEPT-01-02 BB-DEPT-01-03 "
          + "BB-SYS-01-02 BB-SYS-01-03 BB-SYS-05-03 BB-PERM-01-03 BB-PERM-05-03")
  void validatesCatalogPaginationBoundaries() {
    long system = systemId("rbac");
    for (String path :
        List.of(
            "/api/departments?",
            "/api/systems?",
            "/api/roles?",
            "/api/roles/options?",
            "/api/systems/options?",
            "/api/systems/" + system + "/permissions?",
            "/api/permissions/options?systemId=" + system + "&")) {
      var first = expect(200, "GET", path + "page=0&size=1", null, token);
      assertEquals(1, first.path("items").size(), path);
      assertTrue(first.path("total").asInt() >= 1, path);
      expect(200, "GET", path + "page=0&size=100", null, token);
      expect(400, "GET", path + "page=-1", null, token);
      expect(400, "GET", path + "size=0", null, token);
      expect(400, "GET", path + "size=101", null, token);
      expect(401, "GET", path + "size=1", null, null);
    }
  }

  @Test
  void readsCatalogsWithoutWriteEndpoints() {
    expect(405, "POST", "/api/departments", "{}", token);
    expect(200, "GET", "/api/departments", null, token);
    expect(405, "POST", "/api/systems", "{}", token);
    assertEquals(2, expect(200, "GET", "/api/systems", null, token).path("total").asInt());
    var system = expect(200, "GET", "/api/systems", null, token).path("items").get(0);
    String sid = system.path("id").asText();
    String permissions = "/api/systems/" + sid + "/permissions";
    assertTrue(expect(200, "GET", permissions, null, token).path("total").asInt() > 0);
    expect(405, "POST", permissions, "{}", token);
    expect(404, "DELETE", "/api/systems/" + sid, null, token);
    expect(404, "PATCH", "/api/permissions/1", "{}", token);
    expect(404, "DELETE", "/api/permissions/1", null, token);
  }
}
