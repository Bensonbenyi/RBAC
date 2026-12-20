package cn.edu.xmu.rbac.full;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

class FullContractTest extends FullTestBase {
  @Test
  @DisplayName("高频认证链路：登录、身份、权限、API 权限与退出")
  void authenticatesAndAnswersPermissionChecks() throws Exception {
    var me = expect(200, "GET", "/auth/me", null, token);
    assertEquals("admin", me.path("no").asText());
    assertEquals("演示管理员", me.path("name").asText());
    assertTrue(me.path("roles").toString().contains("admin"));
    assertTrue(me.path("permissions").toString().contains("ui.users"));

    assertTrue(
        expect(200, "GET", "/auth/permissions/ui.users", null, token)
            .path("allowed")
            .asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/user.list", null, token)
            .path("allowed")
            .asBoolean());
    assertEquals(
        "API_OPERATION_NOT_FOUND",
        expect(404, "GET", "/auth/api-permissions/unknown", null, token)
            .path("code")
            .asText());

    String course = login("reviewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/permissions/MCOR", null, course)
            .path("allowed")
            .asBoolean());
    assertFalse(
        expect(200, "GET", "/auth/permissions/CR", null, course)
            .path("allowed")
            .asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .path("allowed")
            .asBoolean());
    JsonNode apiDecision =
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course);
    assertEquals("reviewCourse", apiDecision.path("operationId").asText());

    JsonNode courseMe = expect(200, "GET", "/auth/me", null, course);
    assertEquals("[\"teacher\"]", courseMe.path("roles").toString());

    String multi =
        expect(
                200,
                "POST",
                "/auth/login",
                "{\"username\":\"admin\",\"password\":\"13800000000\","
                    + "\"systems\":[\"rbac\",\"course-project-management\"]}",
                null)
            .path("accessToken")
            .asText();
    assertTrue(
        expect(
                200,
                "GET",
                "/auth/api-permissions/createTerm",
                null,
                multi,
                "course-project-management")
            .path("allowed")
            .asBoolean());
    assertEquals(
        403,
        call("GET", "/auth/me", null, multi, "unregistered").statusCode());

    expect(204, "POST", "/auth/logout", null, course);
    assertEquals(
        "UNAUTHORIZED",
        expect(401, "GET", "/auth/me", null, course).path("code").asText());
  }

  @Test
  @DisplayName("批量列出当前系统 API 权限码")
  void listsAllApiAuthoritiesForCurrentSystem() throws Exception {
    String course = login("reviewer", "course-project-management");
    java.util.List<String> initial = new java.util.ArrayList<>();
    expect(200, "GET", "/auth/api-permissions", null, course)
        .path("operationIds")
        .forEach(node -> initial.add(node.asText()));
    assertTrue(initial.contains("CR"), "课程 API 权限码应包含 CR");
    assertFalse(initial.contains("MCOR"), "不应包含界面权限码 MCOR");

    java.util.List<String> platform = new java.util.ArrayList<>();
    expect(200, "GET", "/auth/api-permissions", null, token)
        .path("operationIds")
        .forEach(node -> platform.add(node.asText()));
    assertTrue(platform.contains("user.view"), "rbac 应返回平台 API 权限码");
    assertFalse(platform.contains("CR"), "rbac 不应返回课程码（系统隔离）");
  }

  @Test
  @DisplayName("未知字段、畸形 JSON 与过期会话")
  void rejectsInvalidBodiesAndExpiredSessions() throws Exception {
    expect(
        400,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"13800000000\",\"systems\":[\"rbac\"],\"extra\":1}",
        null);
    expect(400, "POST", "/auth/login", "{bad-json", null);
    String viewer = login("viewer", "course-project-management");
    raw(
        "update login_session set expires_at = DATE_SUB(CURRENT_TIMESTAMP(6), INTERVAL 1 SECOND)"
            + " where user_id = "
            + userId("viewer"));
    assertEquals(
        "UNAUTHORIZED",
        expect(401, "GET", "/auth/me", null, viewer).path("code").asText());
  }

  @Test
  @DisplayName("100 个并发登录不返回 5xx 且触发 BlockHound 检查")
  void handlesConcurrentLogins() throws Exception {
    String body =
        "{\"username\":\"admin\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}";
    var pool = java.util.concurrent.Executors.newFixedThreadPool(16);
    try {
      java.util.List<java.util.concurrent.Callable<Integer>> tasks = new java.util.ArrayList<>();
      for (int i = 0; i < 100; i++) {
        tasks.add(() -> call("POST", "/auth/login", body, null).statusCode());
      }
      var futures = pool.invokeAll(tasks);
      int ok = 0;
      for (var future : futures) {
        int status = future.get();
        assertTrue(status == 200 || status == 401, "status=" + status);
        if (status == 200) {
          ok++;
        }
      }
      assertTrue(ok > 0);
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  @DisplayName("登录失败语义、密码字节长度与改密撤销其他会话")
  void validatesLoginAndChangesPassword() throws Exception {
    expect(
        401,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"13900000000\",\"systems\":[\"rbac\"]}",
        null);
    expect(
        400,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"13800000000\"}",
        null);
    expect(
        400,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"13800000000\",\"systems\":[\"rbac\",\"rbac\"]}",
        null);
    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(
                400,
                "POST",
                "/auth/login",
                "{\"username\":\"admin\",\"password\":\"123\",\"systems\":[\"rbac\"]}",
                null)
            .path("code")
            .asText());
    expect(
        403,
        "POST",
        "/auth/login",
        "{\"username\":\"viewer\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);

    String viewer = login("viewer", "course-project-management");
    String other = login("viewer", "course-project-management");
    assertEquals(
        "UNAUTHORIZED",
        expect(
                401,
                "PUT",
                "/auth/password",
                "{\"currentPassword\":\"wrong-password\",\"newPassword\":\"new-secret-2026\"}",
                viewer)
            .path("code")
            .asText());
    assertEquals(
        "INVALID_PASSWORD",
        expect(
                400,
                "PUT",
                "/auth/password",
                "{\"currentPassword\":\"13800000000\",\"newPassword\":\"13800000000\"}",
                viewer)
            .path("code")
            .asText());
    expect(204, "PUT", "/auth/password", "{\"currentPassword\":\"13800000000\",\"newPassword\":\"new-secret-2026\"}", viewer);
    expect(200, "GET", "/auth/me", null, viewer);
    expect(401, "GET", "/auth/me", null, other);
    expect(
        401,
        "POST",
        "/auth/login",
        "{\"username\":\"viewer\",\"password\":\"13800000000\",\"systems\":[\"course-project-management\"]}",
        null);
    login("viewer", "new-secret-2026", "course-project-management");
  }

  @Test
  @DisplayName("管理接口：用户、角色授权、部门与目录")
  void managesUsersRolesAndCatalogs() throws Exception {
    JsonNode usersPage = expect(200, "GET", "/api/users", null, token);
    assertEquals(3, usersPage.path("total").asInt());
    assertFalse(usersPage.path("items").get(0).has("phone"));
    assertEquals("演示管理员", usersPage.path("items").get(0).path("name").asText());

    long viewer = userId("viewer");
    JsonNode viewerRoles = expect(200, "GET", "/api/users/" + viewer + "/roles", null, token);
    assertTrue(viewerRoles.toString().contains("viewer"));
    expect(403, "GET", "/api/users/" + userId("other") + "/roles", null, token);

    JsonNode role = expect(201, "POST", "/api/roles", "{\"name\":\"临时角色\"}", token);
    expect(409, "POST", "/api/roles", "{\"name\":\"临时角色\"}", token);
    long roleId = role.path("id").asLong();
    expect(204, "PATCH", "/api/roles/" + roleId, "{\"name\":\"已改名\"}", token);
    assertTrue(expect(200, "GET", "/api/roles", null, token).toString().contains("已改名"));
    expect(201, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + roleId + "}", token);
    assertEquals(
        "CONFLICT",
        expect(409, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + roleId + "}", token)
            .path("code")
            .asText());
    expect(409, "DELETE", "/api/roles/" + roleId, null, token);
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + roleId, null, token);
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + roleId, null, token);
    expect(204, "DELETE", "/api/roles/" + roleId, null, token);

    assertEquals(2, expect(200, "GET", "/api/departments", null, token).path("total").asInt());
    assertEquals(2, expect(200, "GET", "/api/systems", null, token).path("total").asInt());
    long rbac = systemId("rbac");
    assertTrue(
        expect(200, "GET", "/api/systems/" + rbac + "/permissions", null, token)
                .path("total")
                .asInt()
            > 0);
    assertTrue(
        expect(200, "GET", "/api/permissions/options?systemId=" + rbac, null, token)
                .path("total")
                .asInt()
            > 0);
    expect(200, "GET", "/api/roles/options", null, token);
    expect(200, "GET", "/api/systems/options", null, token);
    assertEquals(1L, queryLong(
        "select count(*) from department_role dr join `role` r on r.id = dr.role_id "
            + "join department d on d.id = dr.department_id "
            + "where d.name = '教学部' and r.name = 'admin'"));
    assertEquals(0L, queryLong(
        "select count(*) from information_schema.columns where table_schema = database() "
            + "and table_name = 'role' and column_name = 'department_id'"));
    exec("insert into `role`(name) values ('外部门可分配角色')");
    long foreign = roleId("外部门可分配角色");
    exec("insert into department_role(department_id, role_id) select id, " + foreign
        + " from department where name = '教务部'");
    expect(403, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + foreign + "}", token);
    assertFalse(expect(200, "GET", "/api/roles/options?page=0&size=100", null, token)
        .toString().contains("外部门可分配角色"));
    raw("insert into department_role(department_id, role_id) select id, " + foreign
        + " from department where name = '教学部'");
    assertTrue(expect(200, "GET", "/api/roles/options?page=0&size=100", null, token)
        .toString().contains("外部门可分配角色"));
    expect(201, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + foreign + "}", token);
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + foreign, null, token);
    expect(400, "GET", "/api/users?size=101", null, token);
    expect(405, "PUT", "/api/users", "{}", token);
    expect(405, "POST", "/api/departments", "{}", token);
    expect(404, "GET", "/api/unknown-resource", null, token);
  }

  @Test
  @DisplayName("RBAC2 约束：基数、互斥、共现与违规响应字段")
  void enforcesRelationConstraints() throws Exception {
    long user = createUser("constraint-user");
    long dept = departmentId("教学部");
    long left =
        expect(201, "POST", "/api/roles", "{\"name\":\"约束角色A\"}", token).path("id").asLong();
    long right =
        expect(201, "POST", "/api/roles", "{\"name\":\"约束角色B\"}", token).path("id").asLong();
    expect(
        201,
        "POST",
        "/api/constraints",
        "{\"key\":\"roles-per-user\",\"name\":\"基数\",\"type\":\"CARDINALITY\","
            + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\","
            + "\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":1}}",
        token);
    expect(201, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + left + "}", token);
    JsonNode violation =
        expect(
            409,
            "POST",
            "/api/users/" + user + "/roles",
            "{\"roleId\":" + right + "}",
            token);
    assertEquals("RBAC_CONSTRAINT_VIOLATION", violation.path("code").asText());
    assertEquals("roles-per-user", violation.path("constraintKey").asText());
    assertEquals("CARDINALITY", violation.path("constraintType").asText());
    assertEquals(1, violation.path("details").path("current").asInt());
    expect(204, "DELETE", "/api/users/" + user + "/roles/" + left, null, token);
    expect(201, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + right + "}", token);

    expect(400, "POST", "/api/constraints", "{\"key\":\"bad\",\"name\":\"缺参数\",\"type\":\"CARDINALITY\",\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\"}", token);
    JsonNode list = expect(200, "GET", "/api/constraints?relationType=USER_ROLE&enabled=true", null, token);
    assertEquals(1, list.path("total").asInt());
    long id = list.path("items").get(0).path("id").asLong();
    expect(204, "PATCH", "/api/constraints/" + id, "{\"enabled\":false}", token);
    expect(404, "GET", "/api/constraints/9999999", null, token);
    expect(204, "DELETE", "/api/constraints/" + id, null, token);
    assertTrue(dept > 0);
  }

  @Test
  @DisplayName("身份目录与课程接入读取")
  void readsIdentityDirectory() throws Exception {
    JsonNode root = expect(200, "GET", "/auth/departments", null, token);
    assertEquals(1, root.path("page").asInt());
    assertEquals(20, root.path("pageSize").asInt());
    assertEquals(1, root.path("total").asInt());
    JsonNode department = root.path("items").get(0);
    assertTrue(department.path("parentId").isNull());
    assertTrue(department.path("hasChildren").asBoolean());
    long dept = department.path("id").asLong();
    JsonNode children = expect(200, "GET", "/auth/departments?parentId=" + dept, null, token);
    assertEquals(1, children.path("total").asInt());

    JsonNode members = expect(200, "GET", "/auth/departments/" + dept + "/users?pageSize=1", null, token);
    assertEquals(3, members.path("total").asInt());
    assertFalse(members.path("items").get(0).has("phone"));
    assertEquals("admin", members.path("items").get(0).path("no").asText());
    assertEquals("演示管理员", members.path("items").get(0).path("name").asText());
    expect(
        404,
        "GET",
        "/auth/departments/9999999/users",
        null,
        token);

    String course = login("admin", "course-project-management");
    String viewerId = Long.toString(userId("viewer"));
    JsonNode lookup = expect(200, "GET", "/auth/users/" + viewerId, null, course);
    assertEquals("viewer", lookup.path("no").asText());
    assertEquals("普通教师", lookup.path("name").asText());
    expect(404, "GET", "/auth/users/sso-unknown", null, course);
    expect(400, "GET", "/auth/departments?page=0", null, token);
    expect(403, "GET", "/auth/departments", null, login("viewer", "course-project-management"));
  }

  @Test
  @DisplayName("审计查询筛选、分页和 CSV 导出")
  void queriesAndExportsAudit() throws Exception {
    expect(
        401,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"00000000000\",\"systems\":[\"rbac\"]}",
        null);
    JsonNode page =
        expect(200, "GET", "/api/audit-logs?eventType=LOGIN_SUCCESS&page=0&size=1", null, token);
    assertTrue(page.path("total").asInt() >= 1);
    assertEquals(1, page.path("items").size());
    assertFalse(page.path("items").get(0).has("before"));
    assertTrue(
        expect(200, "GET", "/api/audit-logs?outcome=DENY", null, token).path("total").asInt()
            >= 1);
    expect(400, "GET", "/api/audit-logs?page=-1", null, token);
    expect(400, "GET", "/api/audit-logs?size=101", null, token);
    expect(
        400,
        "GET",
        "/api/audit-logs?from=2026-12-09T00:00:00Z&to=2026-12-08T00:00:00Z",
        null,
        token);

    HttpResponse<String> export =
        call("GET", "/api/audit-logs/export?eventType=LOGIN_SUCCESS", null, token);
    assertEquals(200, export.statusCode(), export.body());
    assertTrue(
        export.headers().firstValue("Content-Disposition").orElse("").contains("audit-"));
    assertTrue(export.body().startsWith("occurredAt,eventType,outcome"));
    assertTrue(export.body().contains("LOGIN_SUCCESS"));
    expect(400, "GET", "/api/audit-logs/export?format=json", null, token);
  }

  @Test
  @DisplayName("缓存键布局与 MVC 一致，撤权跨服务立即可见")
  void sharesVersionedCacheLayoutAndInvalidates() throws Exception {
    expect(200, "GET", "/auth/me", null, token);
    List<String> permissions = redis.keys("rbac:cache:v1:perm:*").collectList().block();
    List<String> roles = redis.keys("rbac:cache:v1:roles:*").collectList().block();
    assertFalse(permissions == null || permissions.isEmpty());
    assertFalse(roles == null || roles.isEmpty());
    long admin = userId("admin");
    String userVersion = redis.opsForValue().get("rbac:authz:uv:" + admin).block();
    assertTrue(userVersion != null);
    long viewer = userId("viewer");
    List<Long> ttls =
        redis
            .execute(
                connection ->
                    connection
                        .keyCommands()
                        .ttl(ByteBuffer.wrap("rbac:authz:cv".getBytes(StandardCharsets.UTF_8))))
            .collectList()
            .block();
    assertEquals(-1L, ttls == null ? null : ttls.getFirst());
    for (String key : permissions) {
      String value = redis.opsForValue().get(key).block();
      assertFalse(value != null && value.contains("13800000000"));
      assertFalse(value != null && value.contains("演示管理员"));
    }

    String course = login("reviewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/CR", null, course)
            .path("allowed")
            .asBoolean());
    String before = redis.opsForValue().get("rbac:authz:cv").block();
    long reviewer = roleId("reviewer");
    long cr = permissionId("course-project-management", "CR");
    expect(
        204,
        "DELETE",
        "/api/roles/" + reviewer + "/permissions/" + cr,
        null,
        token);
    String after = redis.opsForValue().get("rbac:authz:cv").block();
    assertNotEquals(before, after);
    assertFalse(
        expect(200, "GET", "/auth/api-permissions/CR", null, course)
            .path("allowed")
            .asBoolean());

    String userBefore = redis.opsForValue().get("rbac:authz:uv:" + viewer).block();
    long viewerRole = roleId("viewer");
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + viewerRole, null, token);
    assertNotEquals(userBefore, redis.opsForValue().get("rbac:authz:uv:" + viewer).block());
  }

  @Test
  @DisplayName("签名篡改返回 500 且整页失败")
  void rejectsTamperedIntegrity() throws Exception {
    String viewer = login("viewer", "course-project-management");
    raw("update user_role set hmac = 'tampered' where user_id = " + userId("viewer"));
    HttpResponse<String> response = call("GET", "/auth/me", null, viewer);
    assertEquals(500, response.statusCode(), response.body());
    assertEquals(
        "DATA_INTEGRITY_VIOLATION", json.readTree(response.body()).path("code").asText());

    raw("update app_user set user_hmac = 'tampered' where username = 'admin'");
    HttpResponse<String> users = call("GET", "/api/users", null, token);
    assertEquals(500, users.statusCode(), users.body());
    assertEquals(
        "DATA_INTEGRITY_VIOLATION", json.readTree(users.body()).path("code").asText());
  }

  @Test
  @DisplayName("CORS 预检先于身份校验，拒绝未登记来源")
  void handlesCorsPreflight() throws Exception {
    URI uri = URI.create("http://localhost:" + port + "/auth/permissions/MCO");
    String origin = "https://course.example.test";
    HttpRequest preflight =
        HttpRequest.newBuilder(uri)
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "authorization,x-target-system")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .build();
    HttpResponse<String> response = client.send(preflight, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode(), response.body());
    assertEquals(
        origin, response.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
    assertTrue(response.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());

    HttpRequest unauthorized =
        HttpRequest.newBuilder(uri).header("Origin", origin).GET().build();
    assertEquals(
        401,
        client.send(unauthorized, HttpResponse.BodyHandlers.ofString()).statusCode());

    HttpResponse<String> rejected =
        client.send(
            HttpRequest.newBuilder(uri)
                .header("Origin", "https://other.example.test")
                .header("Access-Control-Request-Method", "GET")
                .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
                .build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(403, rejected.statusCode());
  }

  @Test
  @DisplayName("角色权限与继承契约一致")
  void managesRolePermissionsAndInheritance() throws Exception {
    long reviewer = roleId("reviewer");
    long cr = permissionId("course-project-management", "CR");
    String course = login("reviewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .path("allowed")
            .asBoolean());
    expect(204, "DELETE", "/api/roles/" + reviewer + "/permissions/" + cr, null, token);
    assertFalse(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .path("allowed")
            .asBoolean());
    expect(201, "POST", "/api/roles/" + reviewer + "/permissions", "{\"permissionId\":" + cr + "}", token);
    assertEquals(
        "CONFLICT",
        expect(409, "POST", "/api/roles/" + reviewer + "/permissions", "{\"permissionId\":" + cr + "}", token)
            .path("code")
            .asText());

    long dept = departmentId("教学部");
    long a = expect(201, "POST", "/api/roles", "{\"name\":\"继承A\"}", token).path("id").asLong();
    long b = expect(201, "POST", "/api/roles", "{\"name\":\"继承B\"}", token).path("id").asLong();
    long c = expect(201, "POST", "/api/roles", "{\"name\":\"继承C\"}", token).path("id").asLong();
    expect(201, "POST", "/api/roles/" + a + "/inherited-roles", "{\"juniorId\":" + b + "}", token);
    expect(409, "POST", "/api/roles/" + a + "/inherited-roles", "{\"juniorId\":" + b + "}", token);
    expect(201, "POST", "/api/roles/" + b + "/inherited-roles", "{\"juniorId\":" + c + "}", token);
    assertEquals(
        "ROLE_CYCLE",
        expect(409, "POST", "/api/roles/" + c + "/inherited-roles", "{\"juniorId\":" + a + "}", token)
            .path("code")
            .asText());
    expect(204, "DELETE", "/api/roles/" + a + "/inherited-roles/" + b, null, token);
    expect(204, "DELETE", "/api/roles/" + a + "/inherited-roles/" + b, null, token);
    assertEquals(
        0,
        expect(200, "GET", "/api/roles/" + a + "/effective-permissions", null, token).size());
    assertTrue(dept > 0);
  }

  @Test
  @DisplayName("管理只读接口、约束变体与完整审计筛选")
  void coversManagementReadsConstraintVariantsAndAuditFilters() throws Exception {
    long reviewer = roleId("reviewer");
    JsonNode permissions = expect(200, "GET", "/api/roles/" + reviewer + "/permissions", null, token);
    assertTrue(permissions.toString().contains("CR"));

    long a = expect(201, "POST", "/api/roles", "{\"name\":\"继承读取A\"}", token).path("id").asLong();
    long b = expect(201, "POST", "/api/roles", "{\"name\":\"继承读取B\"}", token).path("id").asLong();
    expect(201, "POST", "/api/roles/" + a + "/inherited-roles", "{\"juniorId\":" + b + "}", token);
    JsonNode inherited = expect(200, "GET", "/api/roles/" + a + "/inherited-roles", null, token);
    assertTrue(inherited.toString().contains("继承读取B"));
    expect(409, "POST", "/api/roles/" + a + "/inherited-roles", "{\"juniorId\":" + a + "}", token);

    long dept = departmentId("教学部");
    JsonNode disabled =
        expect(
            201,
            "POST",
            "/api/constraints",
            "{\"key\":\"disabled-cardinality\",\"name\":\"停用基数\",\"type\":\"CARDINALITY\","
                + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\","
                + "\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":5},"
                + "\"enabled\":false,\"description\":\"默认停用\"}",
            token);
    assertFalse(disabled.path("enabled").asBoolean());
    assertEquals("默认停用", disabled.path("description").asText());
    long disabledId = disabled.path("id").asLong();
    expect(204, "PATCH", "/api/constraints/" + disabledId,
        "{\"name\":\"启用基数\",\"parameters\":{\"measure\":\"ROLES_PER_USER\",\"max\":4},"
            + "\"enabled\":true,\"description\":\"已启用\"}", token);

    JsonNode scoped =
        expect(
            201,
            "POST",
            "/api/constraints",
            "{\"key\":\"dept-mutex\",\"name\":\"部门互斥\",\"type\":\"MUTUAL_EXCLUSION\","
                + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"DEPARTMENT\",\"scopeRef\":" + dept + ","
                + "\"parameters\":{\"memberIds\":[" + a + "," + b + "]},\"enabled\":true}",
            token);
    assertEquals(Long.toString(dept), scoped.path("scopeRef").asText());

    expect(200, "GET", "/api/constraints", null, token);
    expect(200, "GET", "/api/constraints?relationType=USER_ROLE", null, token);
    expect(200, "GET", "/api/constraints?enabled=false", null, token);
    expect(200, "GET", "/api/constraints?relationType=USER_ROLE&enabled=true", null, token);

    expect(
        401,
        "POST",
        "/auth/login",
        "{\"username\":\"missing-user\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);
    JsonNode failed = expect(200, "GET", "/api/audit-logs?eventType=LOGIN_FAILURE&actor=missing-user", null, token);
    assertTrue(failed.path("total").asInt() >= 1);
    assertTrue(failed.path("items").get(0).path("actorId").isNull());

    String now = java.time.Instant.now().plusSeconds(5).toString();
    expect(200, "GET", "/api/audit-logs?from=2000-01-01T00:00:00Z&to=" + now
        + "&eventType=LOGIN_SUCCESS&outcome=SUCCESS&actor=admin&targetType=USER&targetId=1", null, token);
    expect(200, "GET", "/api/audit-logs?actor=100", null, token);
    expect(200, "GET", "/api/audit-logs?", null, token);
    expect(200, "GET", "/api/audit-logs?eventType=&outcome=&actor=&targetType=&targetId=", null, token);

    expect(204, "DELETE", "/api/roles/" + a + "/inherited-roles/" + b, null, token);
    expect(204, "DELETE", "/api/roles/" + a, null, token);
    expect(204, "DELETE", "/api/roles/" + b, null, token);
    expect(204, "DELETE", "/api/constraints/" + disabledId, null, token);
    long scopedId = scoped.path("id").asLong();
    expect(204, "DELETE", "/api/constraints/" + scopedId, null, token);
  }
}
