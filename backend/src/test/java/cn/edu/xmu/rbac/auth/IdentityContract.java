package cn.edu.xmu.rbac.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.shared.ContractFixture;
import java.net.URI;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

abstract class IdentityContract extends ContractFixture {
  @Test
  void mapsMissingIdentityAndInvalidLoginToTheirContractErrors() {
    expect(
        401,
        "POST",
        LOGIN,
        "{\"username\":\"missing\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);
    expect(400, "POST", LOGIN, "{\"username\":\"admin\",\"password\":\"13800000000\"}", null);
    expect(404, "GET", IDENTITY_USERS + "0" + userId("admin"), null, token);
    expect(403, "GET", IDENTITY_USERS + userId("other"), null, token);
    String course = login("admin", "course-project-management");
    expect(403, "GET", "/api/systems/options", null, course);
    assertEquals(
        "API_OPERATION_NOT_FOUND",
        expect(404, "GET", API_PERMISSIONS + "unknown", null, course).path("code").asText());
    assertTrue(
        expect(200, "GET", API_PERMISSIONS + "listTeacherCourses", null, course)
            .path("allowed")
            .asBoolean());
  }

  @Test
  @DisplayName("BB-AUTH-05-02 课程网页跨域预检通过后仍需身份和权限")
  void authorizesCourseOriginBeforeBearerAuthentication() throws Exception {
    var url = URI.create("http://localhost:" + port + "/auth/permissions/MCO");
    String origin = "https://course.example.test";
    var preflight =
        HttpRequest.newBuilder(url)
            .header("Origin", origin)
            .header("Access-Control-Request-Method", "GET")
            .header("Access-Control-Request-Headers", "authorization,x-target-system")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .build();
    var response = client.send(preflight, HttpResponse.BodyHandlers.ofString());
    assertEquals(200, response.statusCode());
    assertEquals(origin, response.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
    assertTrue(response.headers().firstValue("Access-Control-Allow-Credentials").isEmpty());

    var request = HttpRequest.newBuilder(url).header("Origin", origin);
    assertEquals(
        401, client.send(request.build(), HttpResponse.BodyHandlers.ofString()).statusCode());
    String course = login("viewer", "course-project-management");
    var authorized =
        client.send(
            request.header("Authorization", "Bearer " + course).build(),
            HttpResponse.BodyHandlers.ofString());
    assertEquals(200, authorized.statusCode());
    assertEquals(origin, authorized.headers().firstValue("Access-Control-Allow-Origin").orElse(""));
    assertTrue(json.readTree(authorized.body()).path("allowed").asBoolean());

    var rejected =
        HttpRequest.newBuilder(url)
            .header("Origin", "https://other.example.test")
            .header("Access-Control-Request-Method", "GET")
            .method("OPTIONS", HttpRequest.BodyPublishers.noBody())
            .build();
    assertEquals(403, client.send(rejected, HttpResponse.BodyHandlers.ofString()).statusCode());
  }

  @Test
  @DisplayName("BB-AUTH-08-01 BB-AUTH-08-02 BB-AUTH-08-03 REQ-F-01 统一身份按层级和关键词分页查询部门")
  void listsIdentityDepartmentsByLevelAndKeyword() {
    JsonNode root = expect(200, "GET", IDENTITY_DEPARTMENTS, null, token);
    assertEquals(1, root.path("page").asInt());
    assertEquals(20, root.path("pageSize").asInt());
    assertEquals(1, root.path("total").asInt());
    JsonNode department = root.path("items").get(0);
    assertTrue(department.path("id").isIntegralNumber());
    assertTrue(department.path("parentId").isNull());
    assertTrue(department.path("hasChildren").asBoolean());
    assertFalse(department.path("code").asText().isBlank());
    long id = department.path("id").asLong();
    JsonNode children =
        expect(200, "GET", IDENTITY_DEPARTMENTS + "?parentId=" + id + "&keyword=教务", null, token);
    assertEquals(id, children.path("items").get(0).path("parentId").asLong());
    assertFalse(children.path("items").get(0).path("hasChildren").asBoolean());
    insert(
        """
        insert into department(name, parent_id)
        select '教学支持', department_id from app_user where username = 'admin';
        """);
    JsonNode paged =
        expect(
            200,
            "GET",
            IDENTITY_DEPARTMENTS + "?parentId=" + id + "&page=2&pageSize=1",
            null,
            token);
    assertEquals(2, paged.path("total").asInt());
    assertEquals(departmentId("教学支持"), paged.path("items").get(0).path("id").asLong());
    JsonNode byCode =
        expect(
            200,
            "GET",
            IDENTITY_DEPARTMENTS + "?keyword=" + department.path("code").asText(),
            null,
            token);
    assertEquals(id, byCode.path("items").get(0).path("id").asLong());
    expect(400, "GET", IDENTITY_DEPARTMENTS + "?page=0", null, token);
    expect(401, "GET", IDENTITY_DEPARTMENTS, null, null);
    expect(403, "GET", IDENTITY_DEPARTMENTS, null, login("viewer", "course-project-management"));
  }

  @Test
  @DisplayName("BB-AUTH-09-01 BB-AUTH-09-02 BB-AUTH-09-03 REQ-F-01 部门用户分页只返回身份资料")
  void listsOnlyIdentityFieldsForDepartmentUsers() {
    long departmentId = store.userByUsername("admin").departmentId();
    String path = IDENTITY_DEPARTMENTS + "/" + departmentId + "/users";
    JsonNode first = expect(200, "GET", path + "?pageSize=1", null, token);
    assertEquals(3, first.path("total").asInt());
    assertEquals(1, first.path("items").size());
    JsonNode user = first.path("items").get(0);
    assertEquals("admin", user.path("no").asText());
    assertEquals("演示管理员", user.path("name").asText());
    assertEquals(departmentId, user.path("departmentId").asLong());
    assertEquals("教学部", user.path("departmentName").asText());
    assertFalse(user.has("phone"));
    assertFalse(user.has("email"));
    JsonNode filtered = expect(200, "GET", path + "?keyword=view", null, token);
    assertEquals(2, filtered.path("total").asInt());
    assertEquals("reviewer", filtered.path("items").get(0).path("no").asText());
    assertEquals("viewer", filtered.path("items").get(1).path("no").asText());
    assertEquals(
        "IDENTITY_DEPARTMENT_NOT_FOUND",
        expect(404, "GET", IDENTITY_DEPARTMENTS + "/9999999/users", null, token)
            .path("code")
            .asText());
    expect(400, "GET", path + "?pageSize=101", null, token);
    expect(403, "GET", path, null, login("viewer", "course-project-management"));
  }

  @Test
  @DisplayName("BB-AUTH-07-01 BB-AUTH-07-02 REQ-F-01 按统一身份用户标识查询工号姓名")
  void looksUpIdentityUserUnderTeacherCreationPermission() {
    String course = login("admin", "course-project-management");
    String id = Long.toString(userId("viewer"));
    JsonNode user = expect(200, "GET", IDENTITY_USERS + id, null, course);
    assertEquals(id, user.path("userId").asText());
    assertEquals("viewer", user.path("no").asText());
    assertEquals("普通教师", user.path("name").asText());
    assertFalse(user.has("phone"));
    assertEquals(
        "IDENTITY_USER_NOT_FOUND",
        expect(404, "GET", IDENTITY_USERS + "sso-unknown", null, course).path("code").asText());
    expect(403, "GET", IDENTITY_USERS + id, null, login("viewer", "course-project-management"));
  }

  @Test
  @DisplayName("BB-AUTH-02-02 REQ-F-01 登录签发全部目标系统并按目标系统判权")
  void authenticatesEachRequestedAudienceAndRevokesWholeToken() throws Exception {
    String credential =
        expect(
                200,
                "POST",
                LOGIN,
                """
                {"username":"admin","password":"13800000000",
                 "systems":["rbac","course-project-management"]}
                """,
                null)
            .path("accessToken")
            .asText();
    JsonNode claims = json.readTree(Base64.getUrlDecoder().decode(credential.split("\\.")[1]));
    assertEquals("rbac", claims.path("aud").get(0).asText());
    assertEquals("course-project-management", claims.path("aud").get(1).asText());
    JsonNode me = expect(200, "GET", IDENTITY_ME, null, credential);
    assertEquals("admin", me.path("no").asText());
    assertEquals(Long.toString(userId("admin")), me.path("subject").asText());
    assertEquals(
        "API_OPERATION_NOT_FOUND",
        expect(404, "GET", API_PERMISSIONS + "createTerm", null, credential).path("code").asText());
    HttpResponse<String> decision =
        call("GET", API_PERMISSIONS + "createTerm", null, credential, "course-project-management");
    assertEquals(200, decision.statusCode());
    assertEquals("createTerm", json.readTree(decision.body()).path("operationId").asText());
    assertTrue(json.readTree(decision.body()).path("allowed").asBoolean());
    assertEquals(403, call("GET", IDENTITY_ME, null, credential, "unregistered").statusCode());
    expect(204, "POST", "/auth/logout", null, credential);
    assertEquals(
        "UNAUTHORIZED", expect(401, "GET", IDENTITY_ME, null, credential).path("code").asText());
    expect(
        403,
        "POST",
        LOGIN,
        """
        {"username":"viewer","password":"13800000000",
         "systems":["course-project-management","rbac"]}
        """,
        null);
    expect(
        400,
        "POST",
        LOGIN,
        """
        {"username":"admin","password":"13800000000","systems":["rbac","rbac"]}
        """,
        null);
  }

  @Test
  @DisplayName(
      "BB-AUTH-05-01 BB-AUTH-06-01 BB-AUTH-06-02 BB-ROLE-01-02 BB-SYS-05-01 "
          + "BB-SYS-05-02 BB-PERM-05-01")
  void isolatesUiAndApiPermissionsAndSupportsNarrowSelections() {
    var course = login("reviewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/permissions/MCOR", null, course).get("allowed").asBoolean());
    assertFalse(
        expect(200, "GET", "/auth/permissions/CR", null, course).get("allowed").asBoolean());
    assertEquals(
        "API_OPERATION_NOT_FOUND",
        expect(404, "GET", API_PERMISSIONS + "MCOR", null, course).path("code").asText());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .get("allowed")
            .asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/TC", null, course).get("allowed").asBoolean());
    store.revokePermission(roleId("reviewer"), permissionId("course-project-management", "CR"));
    flushCache();
    assertTrue(
        expect(200, "GET", "/auth/permissions/MCOR", null, course).get("allowed").asBoolean());
    assertFalse(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .get("allowed")
            .asBoolean());
    assertFalse(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());
    store.grantPermission(roleId("reviewer"), permissionId("course-project-management", "CR"));
    store.revokePermission(roleId("reviewer"), permissionId("course-project-management", "MCOR"));
    flushCache();
    assertFalse(
        expect(200, "GET", "/auth/permissions/MCOR", null, course).get("allowed").asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/reviewCourse", null, course)
            .get("allowed")
            .asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());
    assertEquals(
        "API_OPERATION_NOT_FOUND",
        expect(404, "GET", API_PERMISSIONS + "UNKNOWN", null, course).path("code").asText());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/user.list", null, token)
            .get("allowed")
            .asBoolean());
    expect(404, "GET", API_PERMISSIONS + "unknown", null, token);
    for (String code : new String[] {"role.manage", "system.manage", "permission.manage"}) {
      store.revokePermission(roleId("admin"), permissionId("rbac", code));
    }
    flushCache();
    expect(200, "GET", "/api/roles/options", null, token);
    expect(403, "GET", "/api/roles", null, token);
    expect(403, "GET", "/api/systems/options", null, token);
    store.grantPermission(roleId("admin"), permissionId("rbac", "role.manage"));
    flushCache();
    expect(200, "GET", "/api/systems/options", null, token);
    long system = systemId("rbac");
    expect(200, "GET", "/api/permissions/options?systemId=" + system, null, token);
    expect(403, "GET", "/api/systems/" + system + "/permissions", null, token);
    expect(400, "GET", "/api/roles/options?size=101", null, token);
  }

  @Test
  @DisplayName("BB-AUTH-11-01 BB-AUTH-11-02 REQ-F-02 批量列出当前系统 API 权限码并随撤权即时变化")
  void listsAllApiAuthoritiesForCurrentSystem() {
    String course = login("reviewer", "course-project-management");
    List<String> initial = new ArrayList<>();
    expect(200, "GET", "/auth/api-permissions", null, course)
        .path("operationIds")
        .forEach(node -> initial.add(node.asText()));
    assertTrue(initial.contains("CR"), "课程 API 权限码应包含 CR");
    assertTrue(initial.contains("TC"), "课程 API 权限码应包含 TC");
    assertFalse(initial.contains("MCOR"), "不应包含界面权限码 MCOR");

    store.revokePermission(roleId("reviewer"), permissionId("course-project-management", "CR"));
    flushCache();
    List<String> revoked = new ArrayList<>();
    expect(200, "GET", "/auth/api-permissions", null, course)
        .path("operationIds")
        .forEach(node -> revoked.add(node.asText()));
    assertFalse(revoked.contains("CR"), "撤权后不应再包含 CR");
    assertTrue(revoked.contains("TC"), "未涉及的其他 API 权限码应保留");

    List<String> platform = new ArrayList<>();
    expect(200, "GET", "/auth/api-permissions", null, token)
        .path("operationIds")
        .forEach(node -> platform.add(node.asText()));
    assertTrue(platform.contains("user.view"), "rbac 应返回平台 API 权限码");
    assertFalse(platform.contains("CR"), "rbac 不应返回课程码（系统隔离）");

    expect(401, "GET", "/auth/api-permissions", null, null);
  }

  @Test
  void upgradesExistingGrantsOnceAndKeepsUiRevocationIndependent() throws Exception {
    // 模拟旧版本目录：保留 API 授权，移除新界面码后运行升级脚本。
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              String ui =
                  "p.code like 'ui.%' or p.code in ('MCO','MTR','MCOR','MTRC','MTRE','MTRD')";
              entities
                  .createQuery(
                      "delete from RolePermissionEntity link where link.id.permissionId in "
                          + "(select p.id from PermissionEntity p where "
                          + ui
                          + ")")
                  .executeUpdate();
              entities.createQuery("delete from PermissionEntity p where " + ui).executeUpdate();
            });
    // 执行真实 Flyway 迁移资源，验证已有数据库升级。
    new ResourceDatabasePopulator(new ClassPathResource("db/migration/V2__ui_permissions.sql"))
        .execute(dataSource);
    backfill.run();
    flushCache();
    assertTrue(
        expect(200, "GET", "/auth/permissions/ui.users", null, token).get("allowed").asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/user.list", null, token)
            .get("allowed")
            .asBoolean());
    store.revokePermission(roleId("admin"), permissionId("rbac", "ui.users"));
    flushCache();
    assertFalse(
        expect(200, "GET", "/auth/permissions/ui.users", null, token).get("allowed").asBoolean());
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/user.list", null, token)
            .get("allowed")
            .asBoolean());
  }

  @Test
  @DisplayName("BB-AUTH-02-01")
  void authenticatesAndRejectsBadCredentials() {
    expect(401, "GET", "/auth/me", null, null);
    expect(
        401,
        "POST",
        "/auth/login",
        "{\"username\":\"admin\",\"password\":\"13900000000\",\"systems\":[\"rbac\"]}",
        null);
    var me = expect(200, "GET", "/auth/me", null, token);
    assertEquals("admin", me.get("no").asText());
    assertTrue(me.get("permissions").toString().contains("ui.users"));
    expect(
        403,
        "POST",
        "/auth/login",
        "{\"username\":\"viewer\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);
  }

  @Test
  void tokensContainIdentityAndAudienceWithoutPermissions() {
    var claims = json.readTree(Base64.getUrlDecoder().decode(token.split("\\.")[1]));
    assertEquals(
        "rbac",
        (claims.get("aud").isArray() ? claims.get("aud").get(0) : claims.get("aud")).asText());
    assertFalse(claims.has("permissions"));
    assertFalse(claims.has("roles"));
    assertTrue(claims.has("jti"));
    expect(401, "GET", "/auth/me", null, token.substring(0, token.length() - 5) + "xxxxx");
  }

  @Test
  @DisplayName("BB-AUTH-10-03 密码按 UTF-8 字节长度校验且只保存 BCrypt 哈希")
  void enforcesPasswordByteLengthAndStoresBcryptHash() {
    String hash =
        entities
            .createQuery(
                "select u.passwordHash from UserEntity u where u.username = :username",
                String.class)
            .setParameter("username", "admin")
            .getSingleResult();
    assertTrue(hash.startsWith("$2"));
    assertEquals(60, hash.length());
    assertFalse(hash.contains("13800000000"));

    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(400, "POST", LOGIN, loginBody("admin", "", "rbac"), null).path("code").asText());
    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(400, "POST", LOGIN, loginBody("admin", "1234567", "rbac"), null)
            .path("code")
            .asText());
    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(400, "POST", LOGIN, loginBody("admin", "密".repeat(25), "rbac"), null)
            .path("code")
            .asText());
    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(400, "POST", LOGIN, loginBody("admin", "a".repeat(73), "rbac"), null)
            .path("code")
            .asText());

    expect(204, "PUT", "/auth/password", passwordChange("13800000000", "12345678"), token);
    String eight = login("admin", "12345678", "rbac");
    String cjk24 = "密".repeat(24);
    expect(204, "PUT", "/auth/password", passwordChange("12345678", cjk24), eight);
    String cjk = login("admin", cjk24, "rbac");
    String ascii72 = "b".repeat(72);
    expect(204, "PUT", "/auth/password", passwordChange(cjk24, ascii72), cjk);
    String longToken = login("admin", ascii72, "rbac");

    expect(400, "PUT", "/auth/password", passwordChange(ascii72, "1234567"), longToken);
    expect(400, "PUT", "/auth/password", passwordChange(ascii72, "a".repeat(73)), longToken);
    expect(400, "PUT", "/auth/password", passwordChange(ascii72, "密".repeat(25)), longToken);
    assertEquals(
        "INVALID_PASSWORD_LENGTH",
        expect(400, "PUT", "/auth/password", passwordChange(ascii72, ""), longToken)
            .path("code")
            .asText());
  }

  @Test
  @DisplayName("改密撤销其他会话但保留当前会话")
  void changePasswordRevokesOtherSessionsButKeepsCurrent() {
    String current = login("viewer", "course-project-management");

    assertEquals(
        "UNAUTHORIZED",
        expect(
                401,
                "PUT",
                "/auth/password",
                passwordChange("wrong-password", "new-secret-2026"),
                current)
            .path("code")
            .asText());
    expect(400, "PUT", "/auth/password", passwordChange("13800000000", "1234567"), current);
    assertEquals(
        "INVALID_PASSWORD",
        expect(400, "PUT", "/auth/password", passwordChange("13800000000", "13800000000"), current)
            .path("code")
            .asText());

    String other = login("viewer", "course-project-management");
    expect(204, "PUT", "/auth/password", passwordChange("13800000000", "new-secret-2026"), current);
    expect(200, "GET", IDENTITY_ME, null, current);
    expect(401, "GET", IDENTITY_ME, null, other);
    expect(
        401, "POST", LOGIN, loginBody("viewer", "13800000000", "course-project-management"), null);
    login("viewer", "new-secret-2026", "course-project-management");
  }

  @Test
  @DisplayName("缺失或不支持的密码哈希统一返回 401")
  void rejectsMissingOrUnsupportedPasswordHash() {
    raw("update app_user set password_hash = null where username = 'viewer'");
    expect(
        401, "POST", LOGIN, loginBody("viewer", "13800000000", "course-project-management"), null);
    raw("update app_user set password_hash = 'not-a-bcrypt-hash' where username = 'viewer'");
    expect(
        401, "POST", LOGIN, loginBody("viewer", "13800000000", "course-project-management"), null);
    raw(
        "update app_user set password_hash = '$2a$99$"
            + "a".repeat(53)
            + "' where username = 'viewer'");
    expect(
        401, "POST", LOGIN, loginBody("viewer", "13800000000", "course-project-management"), null);
  }

  @Test
  @DisplayName("改写为合法格式的密码哈希被发现并拒绝")
  void rejectsTamperedPasswordHash() throws Exception {
    raw(
        "update app_user set password_hash = '$2a$10$"
            + "a".repeat(53)
            + "' where username = 'admin'");
    assertIntegrity(call("POST", LOGIN, loginBody("admin", "attacker-password", "rbac"), null));
  }

  @Test
  @DisplayName("直接篡改姓名触发完整性失败")
  void rejectsTamperedUserName() throws Exception {
    raw("update app_user set name = '篡改姓名' where username = 'admin'");
    assertIntegrity(call("GET", IDENTITY_ME, null, token));
  }

  @Test
  @DisplayName("直接篡改电话触发完整性失败")
  void rejectsTamperedUserPhone() throws Exception {
    raw("update app_user set phone = '13999999999' where username = 'admin'");
    assertIntegrity(call("GET", IDENTITY_ME, null, token));
  }

  @Test
  @DisplayName("直接篡改部门触发完整性失败")
  void rejectsTamperedUserDepartment() throws Exception {
    long otherDepartment = store.userByUsername("other").departmentId();
    raw("update app_user set department_id = " + otherDepartment + " where username = 'admin'");
    assertIntegrity(call("GET", IDENTITY_ME, null, token));
  }

  @Test
  @DisplayName("替换用户角色关接触发鉴权完整性失败")
  void rejectsTamperedUserRoleLink() throws Exception {
    String viewer = login("viewer", "course-project-management");
    raw(
        "update user_role set role_id = "
            + roleId("admin")
            + " where user_id = "
            + userId("viewer")
            + " and role_id = "
            + roleId("viewer"));
    assertIntegrity(call("GET", IDENTITY_ME, null, viewer));
  }

  @Test
  @DisplayName("替换角色权限关接触发鉴权完整性失败")
  void rejectsTamperedRolePermissionLink() throws Exception {
    String viewer = login("viewer", "course-project-management");
    raw(
        "update role_permission set permission_id = "
            + permissionId("course-project-management", "CR")
            + " where role_id = "
            + roleId("viewer")
            + " and permission_id = "
            + permissionId("course-project-management", "MCO"));
    assertIntegrity(call("GET", IDENTITY_ME, null, viewer));
  }

  @Test
  @DisplayName("删除用户签名触发完整性失败")
  void rejectsMissingUserSignature() throws Exception {
    raw("update app_user set user_hmac = null where username = 'admin'");
    assertIntegrity(call("GET", IDENTITY_ME, null, token));
  }

  @Test
  @DisplayName("身份目录用户读取也校验签名")
  void rejectsTamperedDirectoryUser() throws Exception {
    long department = store.userByUsername("admin").departmentId();
    raw("update app_user set user_hmac = null where username = 'viewer'");
    assertIntegrity(call("GET", IDENTITY_DEPARTMENTS + "/" + department + "/users", null, token));
  }

  @Test
  @DisplayName("损坏的 AES 密文触发完整性失败")
  void rejectsMalformedCiphertext() throws Exception {
    raw("update app_user set name = 'v1:AAAA' where username = 'admin'");
    assertIntegrity(call("GET", IDENTITY_ME, null, token));
  }

  @Test
  @DisplayName("用户列表任一条签名错误时整页失败")
  void rejectsWholeUserPageWhenOneSignatureIsBad() throws Exception {
    raw("update app_user set user_hmac = null where username = 'viewer'");
    HttpResponse<String> response = call("GET", "/api/users", null, token);
    assertEquals(500, response.statusCode());
    JsonNode body = json.readTree(response.body());
    assertEquals("DATA_INTEGRITY_VIOLATION", body.path("code").asText());
    assertFalse(body.has("items"));
  }

  private static String loginBody(String username, String password, String system) {
    return "{\"username\":\""
        + username
        + "\",\"password\":\""
        + password
        + "\",\"systems\":[\""
        + system
        + "\"]}";
  }

  private static String passwordChange(String current, String next) {
    return "{\"currentPassword\":\"" + current + "\",\"newPassword\":\"" + next + "\"}";
  }

  private void assertIntegrity(HttpResponse<String> response) throws Exception {
    assertEquals(500, response.statusCode(), response.body());
    assertEquals("DATA_INTEGRITY_VIOLATION", json.readTree(response.body()).path("code").asText());
  }

  @Test
  @DisplayName("BB-AUTH-03-02")
  void logoutAndExpiryInvalidateSession() {
    String course = login("viewer", "course-project-management");
    expect(204, "POST", "/auth/logout", null, course);
    expect(401, "GET", "/auth/me", null, course);
    course = login("viewer", "course-project-management");
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status ->
                entities
                    .createQuery(
                        "update LoginSessionEntity s set expiresAt=:past where userId=:user")
                    .setParameter("past", Instant.now().minusSeconds(60))
                    .setParameter("user", userId("viewer"))
                    .executeUpdate());
    expect(401, "GET", "/auth/me", null, course);
  }

  @Test
  @DisplayName("100 个并发登录均成功并准确创建会话")
  void concurrentLoginsCreateSessionsWithoutFailures() throws Exception {
    long before =
        new JdbcTemplate(dataSource)
            .queryForObject(
                "select count(*) from login_session where user_id = " + userId("admin"),
                Long.class);
    ExecutorService pool = Executors.newFixedThreadPool(16);
    List<Callable<Integer>> tasks = new ArrayList<>();
    for (int i = 0; i < 100; i++) {
      tasks.add(
          () -> call("POST", LOGIN, loginBody("admin", "13800000000", "rbac"), null).statusCode());
    }
    try {
      for (Future<Integer> future : pool.invokeAll(tasks)) {
        assertEquals(200, future.get());
      }
    } finally {
      pool.shutdownNow();
    }
    long after =
        new JdbcTemplate(dataSource)
            .queryForObject(
                "select count(*) from login_session where user_id = " + userId("admin"),
                Long.class);
    assertEquals(before + 100, after);
  }

  @Test
  @DisplayName("改密与旧令牌并发请求不出现半更新，旧令牌最终 401")
  void concurrentPasswordChangeAndOldTokenRequests() throws Exception {
    String current = login("viewer", "course-project-management");
    String other = login("viewer", "course-project-management");
    ExecutorService pool = Executors.newFixedThreadPool(2);
    CountDownLatch start = new CountDownLatch(1);
    List<Integer> observed = new ArrayList<>();
    try {
      Future<Integer> change =
          pool.submit(
              () -> {
                start.await();
                return call(
                        "PUT",
                        "/auth/password",
                        passwordChange("13800000000", "concurrent-secret-2026"),
                        current)
                    .statusCode();
              });
      Future<?> reader =
          pool.submit(
              () -> {
                start.await();
                for (int i = 0; i < 30; i++) {
                  int status = call("GET", IDENTITY_ME, null, other).statusCode();
                  synchronized (observed) {
                    observed.add(status);
                  }
                }
                return null;
              });
      start.countDown();
      assertEquals(204, change.get());
      reader.get();
    } finally {
      pool.shutdownNow();
    }
    assertTrue(
        observed.stream().allMatch(status -> status == 200 || status == 401),
        "并发旧令牌请求只能成功或 401，实际 " + observed);
    expect(401, "GET", IDENTITY_ME, null, other);
    expect(200, "GET", IDENTITY_ME, null, current);
    expect(
        401, "POST", LOGIN, loginBody("viewer", "13800000000", "course-project-management"), null);
    login("viewer", "concurrent-secret-2026", "course-project-management");
  }
}
