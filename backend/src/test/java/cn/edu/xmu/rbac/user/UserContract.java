package cn.edu.xmu.rbac.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.DepartmentRoleEntity;
import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/** 用户角色分配与部门访问范围的 HTTP 契约. */
abstract class UserContract extends ContractFixture {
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
}
