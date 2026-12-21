package cn.edu.xmu.rbac.constraint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.shared.ContractFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

abstract class ConstraintContract extends ContractFixture {
  private static final String CONSTRAINTS = "/api/constraints";

  private String body(
      String key,
      String name,
      String type,
      String relation,
      String scope,
      Long scopeRef,
      String parameters,
      Boolean enabled) {
    return "{\"key\":\""
        + key
        + "\",\"name\":\""
        + name
        + "\",\"type\":\""
        + type
        + "\",\"relationType\":\""
        + relation
        + "\",\"scopeType\":\""
        + scope
        + "\","
        + (scopeRef == null ? "" : "\"scopeRef\":" + scopeRef + ",")
        + "\"parameters\":"
        + parameters
        + (enabled == null ? "" : ",\"enabled\":" + enabled)
        + "}";
  }

  private JsonNode create(
      String key,
      String type,
      String relation,
      String scope,
      Long scopeRef,
      String parameters,
      Boolean enabled) {
    return create(key, type, relation, scope, scopeRef, parameters, enabled, 201);
  }

  private JsonNode create(
      String key,
      String type,
      String relation,
      String scope,
      Long scopeRef,
      String parameters,
      Boolean enabled,
      int expected) {
    return expect(
        expected,
        "POST",
        CONSTRAINTS,
        body(key, key, type, relation, scope, scopeRef, parameters, enabled),
        token);
  }

  private long constraintId(String key) {
    return entities
        .createQuery(
            "select c.id from RbacConstraintEntity c where c.constraintKey = :key", Long.class)
        .setParameter("key", key)
        .getSingleResult();
  }

  private void delete(String key) {
    expect(204, "DELETE", CONSTRAINTS + "/" + constraintId(key), null, token);
  }

  private long createUser(String username) {
    insert(
        "insert into app_user(username, name, phone, department_id) "
            + "select '"
            + username
            + "', '约束用户', '13900000000', id from department where name = '教学部';");
    backfill.run();
    return userId(username);
  }

  private int assignStatus(long user, long role) {
    try {
      return call("POST", "/api/users/" + user + "/roles", "{\"roleId\":" + role + "}", token)
          .statusCode();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private JsonNode assign(long user, long role) {
    return expect(409, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + role + "}", token);
  }

  private void assigned(long user, long role) {
    expect(201, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + role + "}", token);
  }

  private void revoked(long user, long role) {
    expect(204, "DELETE", "/api/users/" + user + "/roles/" + role, null, token);
  }

  private int deleteStatus(long user, long role) {
    try {
      return call("DELETE", "/api/users/" + user + "/roles/" + role, null, token).statusCode();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private List<Integer> racePair(Callable<Integer> first, Callable<Integer> second)
      throws Exception {
    var pool = Executors.newFixedThreadPool(2);
    var start = new CountDownLatch(1);
    List<Callable<Integer>> tasks =
        List.of(
            () -> {
              start.await();
              return first.call();
            },
            () -> {
              start.await();
              return second.call();
            });
    try {
      var futures = tasks.stream().map(pool::submit).toList();
      start.countDown();
      List<Integer> statuses = new ArrayList<>();
      for (var future : futures) {
        statuses.add(future.get());
      }
      return statuses;
    } finally {
      pool.shutdownNow();
    }
  }

  private List<Integer> raceDelete(long user, long left, long right) throws Exception {
    return racePair(() -> deleteStatus(user, left), () -> deleteStatus(user, right));
  }

  private List<Integer> race(long user, long left, long right) throws Exception {
    return racePair(() -> assignStatus(user, left), () -> assignStatus(user, right));
  }

  private List<Integer> raceAssign(long leftUser, long rightUser, long role) throws Exception {
    return racePair(() -> assignStatus(leftUser, role), () -> assignStatus(rightUser, role));
  }

  private int grantCallStatus(long role, long permission) {
    try {
      return call(
              "POST",
              "/api/roles/" + role + "/permissions",
              "{\"permissionId\":" + permission + "}",
              token)
          .statusCode();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private List<Integer> raceGrant(long leftRole, long rightRole, long permission) throws Exception {
    return racePair(
        () -> grantCallStatus(leftRole, permission), () -> grantCallStatus(rightRole, permission));
  }

  private int revokePermissionStatus(long role, long permission) {
    try {
      return call("DELETE", "/api/roles/" + role + "/permissions/" + permission, null, token)
          .statusCode();
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private List<Integer> raceRevokePermission(long role, long left, long right) throws Exception {
    return racePair(
        () -> revokePermissionStatus(role, left), () -> revokePermissionStatus(role, right));
  }

  @Test
  @DisplayName(
      "BB-CON-01-01 BB-CON-01-02 BB-CON-01-03 BB-CON-02-01 BB-CON-02-02 "
          + "BB-CON-03-01 BB-CON-04-01 BB-CON-04-02 BB-CON-05-01 BB-CON-05-02")
  void managesConstraintsAndFiltersLists() {
    assertEquals(0, expect(200, "GET", CONSTRAINTS, null, token).get("total").asInt());
    var created =
        create(
            "cardinality-one",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            null);
    final long id = created.get("id").asLong();
    assertTrue(created.get("enabled").asBoolean());
    assertEquals("cardinality-one", created.get("key").asText());
    assertEquals("ROLES_PER_USER", created.get("parameters").get("measure").asText());
    assertEquals(1, created.get("parameters").get("max").asInt());
    assertTrue(created.get("scopeRef").isNull());

    var duplicate =
        create(
            "cardinality-one",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":2}",
            true,
            409);
    assertEquals("CONSTRAINT_KEY_EXISTS", duplicate.get("code").asText());

    assertEquals(
        "cardinality-one",
        expect(200, "GET", CONSTRAINTS + "/" + id, null, token).get("key").asText());
    assertEquals(
        1,
        expect(200, "GET", CONSTRAINTS + "?relationType=USER_ROLE", null, token)
            .get("total")
            .asInt());
    assertEquals(
        1, expect(200, "GET", CONSTRAINTS + "?relationType=", null, token).get("total").asInt());
    assertEquals(
        1, expect(200, "GET", CONSTRAINTS + "?enabled=true", null, token).get("total").asInt());
    assertEquals(
        1,
        expect(200, "GET", CONSTRAINTS + "?relationType=USER_ROLE&enabled=true", null, token)
            .get("total")
            .asInt());
    assertEquals(
        0,
        expect(200, "GET", CONSTRAINTS + "?relationType=ROLE_PERMISSION", null, token)
            .get("total")
            .asInt());

    expect(
        204,
        "PATCH",
        CONSTRAINTS + "/" + id,
        "{\"name\":\"改名约束\",\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":3},"
            + "\"enabled\":false,\"description\":\"说明\"}",
        token);
    var updated = expect(200, "GET", CONSTRAINTS + "/" + id, null, token);
    assertEquals("改名约束", updated.get("name").asText());
    assertEquals(3, updated.get("parameters").get("max").asInt());
    assertEquals(false, updated.get("enabled").asBoolean());
    assertEquals("说明", updated.get("description").asText());

    expect(204, "PATCH", CONSTRAINTS + "/" + id, "{}", token);
    expect(204, "PATCH", CONSTRAINTS + "/" + id, "{\"enabled\":true}", token);
    var enabled = expect(200, "GET", CONSTRAINTS + "/" + id, null, token);
    assertTrue(enabled.get("enabled").asBoolean());
    assertEquals(3, enabled.get("parameters").get("max").asInt());

    var scoped =
        create(
            "department-mutex",
            "MUTUAL_EXCLUSION",
            "USER_ROLE",
            "DEPARTMENT",
            departmentId("教学部"),
            "{\"memberIds\":[" + roleId("admin") + "," + roleId("reviewer") + "]}",
            true);
    assertEquals("DEPARTMENT", scoped.get("scopeType").asText());
    assertEquals(String.valueOf(departmentId("教学部")), scoped.get("scopeRef").asText());
    delete("department-mutex");

    expect(404, "GET", CONSTRAINTS + "/9999999", null, token);
    expect(404, "PATCH", CONSTRAINTS + "/9999999", "{\"enabled\":true}", token);
    expect(404, "DELETE", CONSTRAINTS + "/9999999", null, token);
    expect(400, "GET", CONSTRAINTS + "?size=101", null, token);

    String viewer = login("viewer", "course-project-management");
    expect(403, "GET", CONSTRAINTS, null, viewer);
    expect(
        403,
        "POST",
        CONSTRAINTS,
        body(
            "forbidden",
            "forbidden",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true),
        viewer);

    delete("cardinality-one");
    expect(404, "GET", CONSTRAINTS + "/" + id, null, token);
    expect(404, "DELETE", CONSTRAINTS + "/" + id, null, token);
  }

  @Test
  @DisplayName("BB-CON-03-03")
  void rejectsInvalidConstraintDefinitions() {
    assertCode(
        "UNKNOWN_CONSTRAINT_TYPE",
        create("unknown-type", "NOT_REGISTERED", "USER_ROLE", "GLOBAL", null, "{}", true, 400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "bad-relation",
            "CARDINALITY",
            "OTHER",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "bad-scope",
            "CARDINALITY",
            "USER_ROLE",
            "OTHER",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "global-ref",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            1L,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "department-ref",
            "CARDINALITY",
            "USER_ROLE",
            "DEPARTMENT",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "zero-scope-ref",
            "CARDINALITY",
            "USER_ROLE",
            "DEPARTMENT",
            0L,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "negative-scope-ref",
            "CARDINALITY",
            "USER_ROLE",
            "DEPARTMENT",
            -1L,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "system-user-role",
            "CARDINALITY",
            "USER_ROLE",
            "SYSTEM",
            1L,
            "{\"measure\":\"USERS_PER_ROLE\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "measure-relation",
            "CARDINALITY",
            "ROLE_PERMISSION",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "bad-measure",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"UNKNOWN\",\"max\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "negative-max",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":-1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "large-max",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":1000001}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "text-max",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"measure\":\"ROLES_PER_USER\",\"max\":\"1\"}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "one-member",
            "MUTUAL_EXCLUSION",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"memberIds\":[1]}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "duplicate-member",
            "MUTUAL_EXCLUSION",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"memberIds\":[1,1]}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "not-array",
            "MUTUAL_EXCLUSION",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"memberIds\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "missing-dependency",
            "COEXISTENCE",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"ifMemberId\":1}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "self-dependency",
            "COEXISTENCE",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"ifMemberId\":1,\"requireMemberIds\":[1]}",
            true,
            400));
    assertCode(
        "INVALID_CONSTRAINT_PARAMETERS",
        create(
            "empty-dependency",
            "COEXISTENCE",
            "USER_ROLE",
            "GLOBAL",
            null,
            "{\"ifMemberId\":1,\"requireMemberIds\":[]}",
            true,
            400));

    expect(
        400,
        "POST",
        CONSTRAINTS,
        "{\"key\":\"missing-parameters\",\"name\":\"缺参数\",\"type\":\"CARDINALITY\","
            + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\"}",
        token);
    expect(
        400,
        "POST",
        CONSTRAINTS,
        "{\"key\":\""
            + "超".repeat(65)
            + "\",\"name\":\"超长\",\"type\":\"CARDINALITY\",\"relationType\":\"USER_ROLE\","
            + "\"scopeType\":\"GLOBAL\",\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":1}}",
        token);

    create(
        "patch-target",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
        true);
    expect(
        400,
        "PATCH",
        CONSTRAINTS + "/" + constraintId("patch-target"),
        "{\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":-2}}",
        token);
    expect(
        400,
        "PATCH",
        CONSTRAINTS + "/" + constraintId("patch-target"),
        "{\"name\":\"   \"}",
        token);
    delete("patch-target");
  }

  @Test
  @DisplayName("BB-GRANT-003-01 BB-GRANT-003-02 BB-GRANT-003-04")
  void enforcesUserRoleCardinalityMutexAndCoexistence() {
    long user = createUser("constraint-user");
    long left = store.createRole(store.user(user).departmentId(), "约束角色A").id();
    long right = store.createRole(store.user(user).departmentId(), "约束角色B").id();

    create(
        "roles-per-user",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
        true);
    assigned(user, left);
    var cardinality = assign(user, right);
    assertViolation(cardinality, "roles-per-user", "CARDINALITY");
    assertEquals(1, cardinality.get("details").get("current").asInt());
    revoked(user, left);
    assigned(user, right);
    revoked(user, right);
    delete("roles-per-user");

    create(
        "role-mutex",
        "MUTUAL_EXCLUSION",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"memberIds\":[" + left + "," + right + "]}",
        true);
    assigned(user, right);
    var mutex = assign(user, left);
    assertViolation(mutex, "role-mutex", "MUTUAL_EXCLUSION");
    assertEquals(right, mutex.get("details").get("existing").asLong());
    assertEquals(left, mutex.get("details").get("proposed").asLong());
    revoked(user, right);
    assigned(user, left);
    revoked(user, left);
    delete("role-mutex");

    create(
        "role-coexistence",
        "COEXISTENCE",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"ifMemberId\":" + left + ",\"requireMemberIds\":[" + right + "]}",
        true);
    var coexistence = assign(user, left);
    assertViolation(coexistence, "role-coexistence", "COEXISTENCE");
    assertEquals(List.of(right), ids(coexistence.get("details").get("missing")));
    assigned(user, right);
    assigned(user, left);
    assertViolation(
        expect(409, "DELETE", "/api/users/" + user + "/roles/" + right, null, token),
        "role-coexistence",
        "COEXISTENCE");
    revoked(user, left);
    revoked(user, right);
    delete("role-coexistence");

    create(
        "disabled-mutex",
        "MUTUAL_EXCLUSION",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"memberIds\":[" + left + "," + right + "]}",
        false);
    assigned(user, left);
    assigned(user, right);
    revoked(user, left);
    revoked(user, right);
    delete("disabled-mutex");

    long otherDepartment = store.userByUsername("other").departmentId();
    create(
        "other-department",
        "CARDINALITY",
        "USER_ROLE",
        "DEPARTMENT",
        otherDepartment,
        "{\"measure\":\"ROLES_PER_USER\",\"max\":0}",
        true);
    assigned(user, left);
    revoked(user, left);
    delete("other-department");
    create(
        "same-department",
        "CARDINALITY",
        "USER_ROLE",
        "DEPARTMENT",
        store.user(user).departmentId(),
        "{\"measure\":\"ROLES_PER_USER\",\"max\":0}",
        true);
    assertViolation(assign(user, left), "same-department", "CARDINALITY");
    delete("same-department");

    long second = createUser("constraint-user-2");
    long shared = store.createRole(store.user(user).departmentId(), "共享角色").id();
    create(
        "users-per-role",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"USERS_PER_ROLE\",\"max\":1}",
        true);
    assigned(user, shared);
    assertViolation(assign(second, shared), "users-per-role", "CARDINALITY");
    revoked(user, shared);
    assigned(second, shared);
    revoked(second, shared);
    delete("users-per-role");

    long overUser = createUser("constraint-over-limit");
    long overLeft = store.createRole(store.user(overUser).departmentId(), "超限角色A").id();
    long overRight = store.createRole(store.user(overUser).departmentId(), "超限角色B").id();
    assigned(overUser, overLeft);
    assigned(overUser, overRight);
    create(
        "over-limit-remove",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_USER\",\"max\":0}",
        true);
    revoked(overUser, overLeft);
    revoked(overUser, overRight);
    revoked(overUser, overLeft);
    delete("over-limit-remove");
  }

  @Test
  @DisplayName("BB-ROLE-08-02 BB-GRANT-003-03")
  void enforcesRolePermissionConstraintsAndSystemScope() {
    long role = store.createRole(store.user(userId("admin")).departmentId(), "权限约束角色").id();
    final long other = store.createRole(store.user(userId("admin")).departmentId(), "权限约束角色二").id();
    long cv = permissionId("course-project-management", "CV");
    final long cr = permissionId("course-project-management", "CR");
    final long ce = permissionId("course-project-management", "CE");
    long rbacView = permissionId("rbac", "user.view");

    create(
        "system-cardinality",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "SYSTEM",
        systemId("course-project-management"),
        "{\"measure\":\"PERMISSIONS_PER_ROLE\",\"max\":0}",
        true);
    assertViolation(grantStatus(role, cv), "system-cardinality", "CARDINALITY");
    grant(201, role, rbacView);
    expect(204, "DELETE", "/api/roles/" + role + "/permissions/" + rbacView, null, token);
    delete("system-cardinality");

    create(
        "permissions-per-role",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"measure\":\"PERMISSIONS_PER_ROLE\",\"max\":1}",
        true);
    grant(201, role, cv);
    assertViolation(grantStatus(role, cr), "permissions-per-role", "CARDINALITY");
    expect(204, "DELETE", "/api/roles/" + role + "/permissions/" + cv, null, token);
    grant(201, role, cr);
    delete("permissions-per-role");

    create(
        "roles-per-permission",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_PERMISSION\",\"max\":2}",
        true);
    grant(201, other, ce);
    assertViolation(grantStatus(role, ce), "roles-per-permission", "CARDINALITY");
    expect(204, "DELETE", "/api/roles/" + other + "/permissions/" + ce, null, token);
    delete("roles-per-permission");

    create(
        "permission-mutex",
        "MUTUAL_EXCLUSION",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"memberIds\":[" + cv + "," + cr + "]}",
        true);
    grant(201, other, cv);
    assertViolation(grantStatus(other, cr), "permission-mutex", "MUTUAL_EXCLUSION");
    expect(204, "DELETE", "/api/roles/" + other + "/permissions/" + cv, null, token);
    grant(201, other, cr);
    delete("permission-mutex");

    create(
        "permission-coexistence",
        "COEXISTENCE",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"ifMemberId\":" + cr + ",\"requireMemberIds\":[" + cv + "]}",
        true);
    expect(204, "DELETE", "/api/roles/" + other + "/permissions/" + cr, null, token);
    assertViolation(grantStatus(other, cr), "permission-coexistence", "COEXISTENCE");
    grant(201, other, cv);
    grant(201, other, cr);
    assertViolation(
        expect(409, "DELETE", "/api/roles/" + other + "/permissions/" + cv, null, token),
        "permission-coexistence",
        "COEXISTENCE");
    expect(204, "DELETE", "/api/roles/" + other + "/permissions/" + cr, null, token);
    expect(204, "DELETE", "/api/roles/" + other + "/permissions/" + cv, null, token);
    delete("permission-coexistence");

    long scoped = store.createRole(store.user(userId("admin")).departmentId(), "作用域角色").id();
    create(
        "permission-department-scope",
        "MUTUAL_EXCLUSION",
        "ROLE_PERMISSION",
        "DEPARTMENT",
        store.userByUsername("other").departmentId(),
        "{\"memberIds\":[" + cv + "," + cr + "]}",
        true);
    grant(201, scoped, cv);
    grant(201, scoped, cr);
    delete("permission-department-scope");

    long deptRole = store.createRole(store.user(userId("admin")).departmentId(), "反向部门角色").id();
    create(
        "reverse-department-scope",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "DEPARTMENT",
        store.userByUsername("other").departmentId(),
        "{\"measure\":\"ROLES_PER_PERMISSION\",\"max\":0}",
        true);
    grant(201, deptRole, ce);
    delete("reverse-department-scope");

    long systemRole = store.createRole(store.user(userId("admin")).departmentId(), "反向系统角色").id();
    create(
        "reverse-system-scope",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "SYSTEM",
        systemId("course-project-management"),
        "{\"measure\":\"ROLES_PER_PERMISSION\",\"max\":1}",
        true);
    assertViolation(grantStatus(systemRole, ce), "reverse-system-scope", "CARDINALITY");
    grant(201, systemRole, rbacView);
    expect(204, "DELETE", "/api/roles/" + systemRole + "/permissions/" + rbacView, null, token);
    delete("reverse-system-scope");

    long overRole = store.createRole(store.user(userId("admin")).departmentId(), "超限权限角色").id();
    grant(201, overRole, cv);
    grant(201, overRole, cr);
    create(
        "over-limit-permission-remove",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"measure\":\"PERMISSIONS_PER_ROLE\",\"max\":0}",
        true);
    expect(204, "DELETE", "/api/roles/" + overRole + "/permissions/" + cv, null, token);
    expect(204, "DELETE", "/api/roles/" + overRole + "/permissions/" + cr, null, token);
    delete("over-limit-permission-remove");
  }

  @Test
  void concurrentChangesRespectMutexAndCardinality() throws Exception {
    long user = createUser("constraint-race");
    long left = store.createRole(store.user(user).departmentId(), "并发角色A").id();
    long right = store.createRole(store.user(user).departmentId(), "并发角色B").id();
    create(
        "race-mutex",
        "MUTUAL_EXCLUSION",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"memberIds\":[" + left + "," + right + "]}",
        true);
    var mutex = race(user, left, right);
    assertEquals(List.of(201, 409), mutex.stream().sorted().toList());
    assertEquals(
        1L,
        entities
            .createQuery(
                "select count(r) from UserRoleEntity r where r.id.userId = :user", Long.class)
            .setParameter("user", user)
            .getSingleResult()
            .longValue());
    delete("race-mutex");

    long second = createUser("constraint-race-2");
    long third = store.createRole(store.user(user).departmentId(), "并发角色C").id();
    long fourth = store.createRole(store.user(user).departmentId(), "并发角色D").id();
    create(
        "race-cardinality",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_USER\",\"max\":1}",
        true);
    var cardinality = race(second, third, fourth);
    assertEquals(List.of(201, 409), cardinality.stream().sorted().toList());
    assertEquals(
        1L,
        entities
            .createQuery(
                "select count(r) from UserRoleEntity r where r.id.userId = :user", Long.class)
            .setParameter("user", second)
            .getSingleResult()
            .longValue());
  }

  @Test
  void concurrentReverseCardinalityIsSerialized() throws Exception {
    long leftUser = createUser("constraint-reverse-a");
    long rightUser = createUser("constraint-reverse-b");
    long shared = store.createRole(store.user(leftUser).departmentId(), "反向共享角色").id();
    create(
        "race-users-per-role",
        "CARDINALITY",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"measure\":\"USERS_PER_ROLE\",\"max\":1}",
        true);
    var users = raceAssign(leftUser, rightUser, shared);
    assertEquals(List.of(201, 409), users.stream().sorted().toList());
    assertEquals(
        1L,
        entities
            .createQuery(
                "select count(r) from UserRoleEntity r where r.id.roleId = :role", Long.class)
            .setParameter("role", shared)
            .getSingleResult()
            .longValue());
    delete("race-users-per-role");

    long leftRole = store.createRole(store.user(leftUser).departmentId(), "反向角色A").id();
    long rightRole = store.createRole(store.user(leftUser).departmentId(), "反向角色B").id();
    long ce = permissionId("course-project-management", "CE");
    create(
        "race-roles-per-permission",
        "CARDINALITY",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"measure\":\"ROLES_PER_PERMISSION\",\"max\":2}",
        true);
    var roles = raceGrant(leftRole, rightRole, ce);
    assertEquals(List.of(201, 409), roles.stream().sorted().toList());
    delete("race-roles-per-permission");
  }

  @Test
  void concurrentRemovalKeepsCoexistenceDependency() throws Exception {
    long user = createUser("constraint-race-coexistence");
    long subject = store.createRole(store.user(user).departmentId(), "共现主体").id();
    long dependency = store.createRole(store.user(user).departmentId(), "共现依赖").id();
    create(
        "race-coexistence",
        "COEXISTENCE",
        "USER_ROLE",
        "GLOBAL",
        null,
        "{\"ifMemberId\":" + subject + ",\"requireMemberIds\":[" + dependency + "]}",
        true);
    assigned(user, dependency);
    assigned(user, subject);
    var statuses = raceDelete(user, subject, dependency);
    assertTrue(statuses.stream().allMatch(status -> status == 204 || status == 409));
    assertTrue(statuses.contains(204));
    long subjectRows =
        entities
            .createQuery(
                "select count(r) from UserRoleEntity r where r.id.userId = :user "
                    + "and r.id.roleId = :role",
                Long.class)
            .setParameter("user", user)
            .setParameter("role", subject)
            .getSingleResult();
    long dependencyRows =
        entities
            .createQuery(
                "select count(r) from UserRoleEntity r where r.id.userId = :user "
                    + "and r.id.roleId = :role",
                Long.class)
            .setParameter("user", user)
            .setParameter("role", dependency)
            .getSingleResult();
    assertTrue(subjectRows == 0L || dependencyRows == 1L);
  }

  @Test
  void concurrentRolePermissionChangesRespectMutexAndCoexistence() throws Exception {
    long department = store.user(userId("admin")).departmentId();
    long role = store.createRole(department, "并发权限约束角色").id();
    long cv = permissionId("course-project-management", "CV");
    long cr = permissionId("course-project-management", "CR");

    create(
        "race-permission-mutex",
        "MUTUAL_EXCLUSION",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"memberIds\":[" + cv + "," + cr + "]}",
        true);
    var mutex = racePair(() -> grantCallStatus(role, cv), () -> grantCallStatus(role, cr));
    assertEquals(List.of(201, 409), mutex.stream().sorted().toList());
    long granted =
        entities
            .createQuery(
                "select count(r) from RolePermissionEntity r where r.id.roleId = :role", Long.class)
            .setParameter("role", role)
            .getSingleResult();
    assertEquals(1L, granted);
    delete("race-permission-mutex");

    long peer = store.createRole(department, "并发权限约束角色二").id();
    create(
        "race-permission-coexistence",
        "COEXISTENCE",
        "ROLE_PERMISSION",
        "GLOBAL",
        null,
        "{\"ifMemberId\":" + cr + ",\"requireMemberIds\":[" + cv + "]}",
        true);
    grant(201, peer, cv);
    grant(201, peer, cr);
    var removals = raceRevokePermission(peer, cv, cr);
    assertTrue(removals.stream().allMatch(status -> status == 204 || status == 409));
    assertTrue(removals.contains(204));
    long cvRows =
        entities
            .createQuery(
                "select count(r) from RolePermissionEntity r where r.id.roleId = :role "
                    + "and r.id.permissionId = :permission",
                Long.class)
            .setParameter("role", peer)
            .setParameter("permission", cv)
            .getSingleResult();
    long crRows =
        entities
            .createQuery(
                "select count(r) from RolePermissionEntity r where r.id.roleId = :role "
                    + "and r.id.permissionId = :permission",
                Long.class)
            .setParameter("role", peer)
            .setParameter("permission", cr)
            .getSingleResult();
    assertTrue(crRows == 0L || cvRows == 1L, "不能出现主体仍在而依赖已移除的状态");
    if (cvRows == 1L) {
      revokePermissionStatus(peer, cv);
    }
    if (crRows == 1L) {
      revokePermissionStatus(peer, cr);
    }
    delete("race-permission-coexistence");
  }

  private JsonNode grantStatus(long role, long permission) {
    try {
      var response =
          call(
              "POST",
              "/api/roles/" + role + "/permissions",
              "{\"permissionId\":" + permission + "}",
              token);
      assertEquals(409, response.statusCode(), response.body());
      return json.readTree(response.body());
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  private static List<Long> ids(JsonNode node) {
    List<Long> result = new ArrayList<>();
    node.forEach(value -> result.add(value.asLong()));
    return result;
  }

  private static void assertCode(String code, JsonNode response) {
    assertEquals(code, response.get("code").asText());
  }

  private static void assertViolation(JsonNode response, String key, String type) {
    assertEquals("RBAC_CONSTRAINT_VIOLATION", response.get("code").asText());
    assertEquals(key, response.get("constraintKey").asText());
    assertEquals(type, response.get("constraintType").asText());
    assertTrue(response.get("message").asText().startsWith("违反约束："));
  }
}
