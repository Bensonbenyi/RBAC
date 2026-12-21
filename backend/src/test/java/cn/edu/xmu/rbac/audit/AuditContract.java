package cn.edu.xmu.rbac.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.infrastructure.audit.AuditLogDocument;
import cn.edu.xmu.rbac.shared.ContractFixture;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import tools.jackson.databind.JsonNode;

abstract class AuditContract extends ContractFixture {
  private static final String AUDIT = "/api/audit-logs";

  @Test
  @DisplayName("登录失败、登录成功和退出各写一条审计")
  void recordsAuthenticationOutcomesWithoutSecrets() {
    expect(
        401,
        "POST",
        LOGIN,
        "{\"username\":\"admin\",\"password\":\"00000000000\",\"systems\":[\"rbac\"]}",
        null);
    expect(
        401,
        "POST",
        LOGIN,
        "{\"username\":\"missing\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);
    expect(
        403,
        "POST",
        LOGIN,
        "{\"username\":\"admin\",\"password\":\"13800000000\",\"systems\":[\"unknown\"]}",
        null);

    List<AuditLogDocument> failures = documents("LOGIN_FAILURE");
    assertEquals(3, failures.size());
    AuditLogDocument wrongPassword =
        failures.stream()
            .filter(
                document ->
                    "INVALID_CREDENTIALS".equals(document.reasonCode())
                        && document.actorId() != null)
            .findFirst()
            .orElseThrow();
    assertEquals("admin", wrongPassword.actorUsername());
    assertFalse(wrongPassword.before() != null);
    assertFalse(wrongPassword.after() != null);
    assertFalse(wrongPassword.toString().contains("00000000000"));
    assertTrue(
        failures.stream()
            .anyMatch(
                document ->
                    "INVALID_CREDENTIALS".equals(document.reasonCode())
                        && document.actorId() == null));
    assertTrue(
        failures.stream().anyMatch(document -> "LOGIN_NOT_ALLOWED".equals(document.reasonCode())));

    assertEquals(1, documents("LOGIN_SUCCESS").size());
    expect(204, "POST", "/auth/logout", null, token);
    assertEquals(1, documents("LOGOUT").size());
  }

  @Test
  @DisplayName("改密写审计并撤销其他会话")
  void recordsPasswordChange() {
    store.grantPermission(roleId("reviewer"), permissionId("rbac", "login"));
    String reviewer = login("reviewer", "rbac");
    expect(
        204,
        "PUT",
        "/auth/password",
        "{\"currentPassword\":\"13800000000\",\"newPassword\":\"new-password-1\"}",
        reviewer);
    List<AuditLogDocument> changes = documents("PASSWORD_CHANGED");
    assertEquals(1, changes.size());
    assertEquals(userId("reviewer"), changes.get(0).actorId());
    assertEquals("reviewer", changes.get(0).actorUsername());
    assertEquals(null, changes.get(0).reasonCode());
  }

  @Test
  @DisplayName("用户角色、角色权限和继承变更写前后集合")
  void recordsManagementChanges() {
    long viewer = userId("viewer");
    JsonNode roleA = expect(201, "POST", "/api/roles", "{\"name\":\"审计角色A\"}", token);
    long a = roleA.get("id").asLong();

    expect(201, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + a + "}", token);
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + a, null, token);
    expect(
        201,
        "POST",
        "/api/roles/" + a + "/permissions",
        "{\"permissionId\":" + permissionId("rbac", "ui.users") + "}",
        token);
    expect(
        204,
        "DELETE",
        "/api/roles/" + a + "/permissions/" + permissionId("rbac", "ui.users"),
        null,
        token);
    JsonNode roleB = expect(201, "POST", "/api/roles", "{\"name\":\"审计角色B\"}", token);
    long b = roleB.get("id").asLong();
    expect(201, "POST", "/api/roles/" + a + "/inherited-roles", "{\"juniorId\":" + b + "}", token);
    expect(204, "DELETE", "/api/roles/" + a + "/inherited-roles/" + b, null, token);

    List<AuditLogDocument> assigned = documents("USER_ROLE_ASSIGNED");
    assertEquals(1, assigned.size());
    assertFalse(((List<?>) assigned.get(0).before().get("roleIds")).contains(a));
    assertTrue(((List<?>) assigned.get(0).after().get("roleIds")).contains(a));
    assertEquals("assignRole", assigned.get(0).action());
    assertEquals(1, documents("USER_ROLE_REVOKED").size());
    assertFalse(
        ((List<?>) documents("USER_ROLE_REVOKED").get(0).after().get("roleIds")).contains(a));
    assertEquals(1, documents("ROLE_PERMISSION_GRANTED").size());
    assertEquals(1, documents("ROLE_PERMISSION_REVOKED").size());
    assertEquals(1, documents("ROLE_INHERITANCE_ADDED").size());
    assertEquals(1, documents("ROLE_INHERITANCE_REMOVED").size());
  }

  @Test
  @DisplayName("约束拒绝写 DENY 事件并保留约束标识")
  void recordsConstraintDenialWithKey() {
    JsonNode roleA = expect(201, "POST", "/api/roles", "{\"name\":\"互斥角色A\"}", token);
    JsonNode roleB = expect(201, "POST", "/api/roles", "{\"name\":\"互斥角色B\"}", token);
    long a = roleA.get("id").asLong();
    long b = roleB.get("id").asLong();
    long viewer = userId("viewer");
    expect(201, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + a + "}", token);
    expect(
        201,
        "POST",
        "/api/constraints",
        "{\"key\":\"audit-mutex\",\"name\":\"审计互斥\",\"type\":\"MUTUAL_EXCLUSION\","
            + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\","
            + "\"parameters\":{\"memberIds\":["
            + a
            + ","
            + b
            + "]},\"enabled\":true}",
        token);

    expect(409, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + b + "}", token);

    List<AuditLogDocument> denied = documents("USER_ROLE_ASSIGNED");
    assertEquals(2, denied.size());
    AuditLogDocument rejection =
        denied.stream()
            .filter(document -> "DENY".equals(document.outcome()))
            .findFirst()
            .orElseThrow();
    assertEquals("audit-mutex", rejection.reasonCode());
    assertEquals(1, documents("CONSTRAINT_CREATED").size());
  }

  @Test
  @DisplayName("BB-AUD-01-02 查询按时间、类型、操作者和目标筛选并分页")
  void filtersAndPagesAuditRecords() {
    Instant boundary = Instant.parse("2026-12-08T10:00:00Z");
    insertDocument(boundary, "boundary", 99L, 1L);
    for (int i = 0; i < 2; i++) {
      insertDocument(boundary.plusSeconds(i + 1), "page-user", 100L, 1L);
    }

    JsonNode all = expect(200, "GET", AUDIT + "?page=0&size=1", null, token);
    assertTrue(all.get("total").asLong() >= 4);
    assertEquals(1, all.get("items").size());
    assertFalse(all.get("items").get(0).has("before"));

    assertEquals(
        1,
        expect(
                200,
                "GET",
                AUDIT + "?from=" + boundary + "&to=" + boundary + "&targetType=USER",
                null,
                token)
            .get("total")
            .asInt());
    assertEquals(
        2, expect(200, "GET", AUDIT + "?actor=page-user", null, token).get("total").asInt());
    assertEquals(2, expect(200, "GET", AUDIT + "?actor=100", null, token).get("total").asInt());
    assertTrue(expect(200, "GET", AUDIT + "?targetId=1", null, token).get("total").asInt() >= 1);
    expect(200, "GET", AUDIT + "?eventType=&outcome=&actor=&targetType=&targetId=", null, token);
    JsonNode page = expect(200, "GET", AUDIT + "?actor=page-user&page=1&size=1", null, token);
    assertEquals(2, page.get("total").asInt());
    assertEquals(1, page.get("items").size());

    Instant sameTime = boundary.plusSeconds(120);
    for (int i = 0; i < 3; i++) {
      insertDocument(sameTime, "tie", null, 1L);
    }
    JsonNode firstPage = expect(200, "GET", AUDIT + "?actor=tie&page=0&size=2", null, token);
    JsonNode secondPage = expect(200, "GET", AUDIT + "?actor=tie&page=1&size=2", null, token);
    Set<String> ids = new HashSet<>();
    firstPage.get("items").forEach(item -> ids.add(item.get("id").asText()));
    secondPage.get("items").forEach(item -> ids.add(item.get("id").asText()));
    assertEquals(3, ids.size());
    assertEquals(
        "LOGIN_SUCCESS",
        expect(200, "GET", AUDIT + "?eventType=LOGIN_SUCCESS&outcome=SUCCESS", null, token)
            .get("items")
            .get(0)
            .get("eventType")
            .asText());
    expect(200, "GET", AUDIT + "?page=0&size=100", null, token);
    JsonNode outOfRange = expect(200, "GET", AUDIT + "?page=999&size=100", null, token);
    assertEquals(0, outOfRange.get("items").size());
    expect(400, "GET", AUDIT + "?size=0", null, token);
    expect(400, "GET", AUDIT + "?page=-1", null, token);
    expect(400, "GET", AUDIT + "?size=101", null, token);
    expect(400, "GET", AUDIT + "?from=2026-12-09T00:00:00Z&to=2026-12-08T00:00:00Z", null, token);
  }

  @Test
  @DisplayName("BB-AUD-02-01 BB-AUD-02-02 BB-AUD-02-03 CSV 导出包含表头、空结果和超限拒绝")
  void exportsCsvAndEnforcesLimit() throws Exception {
    expect(401, "GET", AUDIT + "/export", null, null);
    var response = call("GET", AUDIT + "/export?eventType=LOGIN_SUCCESS", null, token);
    assertEquals(200, response.statusCode());
    assertTrue(response.headers().firstValue("Content-Disposition").orElse("").contains("audit-"));
    assertTrue(response.body().startsWith("occurredAt,eventType,outcome"));
    assertTrue(response.body().contains("LOGIN_SUCCESS"));

    var empty = call("GET", AUDIT + "/export?eventType=NO_SUCH_EVENT", null, token);
    assertEquals(200, empty.statusCode());
    assertEquals(1, empty.body().lines().count());

    for (int i = 0; i < 10_000; i++) {
      insertDocument(Instant.parse("2026-12-07T00:00:00Z").plusSeconds(i), "bulk", null, 1L);
    }
    var limit = call("GET", AUDIT + "/export?actor=bulk", null, token);
    assertEquals(200, limit.statusCode());
    assertEquals(10_001, limit.body().lines().count());
    insertDocument(Instant.parse("2026-12-07T00:00:00Z").plusSeconds(10_000), "bulk", null, 1L);
    expect(400, "GET", AUDIT + "/export?actor=bulk", null, token);
    expect(400, "GET", AUDIT + "/export?format=json", null, token);
  }

  @Test
  @DisplayName("BB-AUD-01-01 BB-AUD-01-04 普通部门管理员只看本部门；全量权限看全部")
  void isolatesDepartmentsUnlessGrantedFullView() {
    long other = userId("other");
    long otherDepartment = store.user(other).departmentId();
    var auditorRole = store.createRole(otherDepartment, "审计员");
    store.assignRole(other, auditorRole.id());
    store.grantPermission(auditorRole.id(), permissionId("rbac", "login"));
    store.grantPermission(auditorRole.id(), permissionId("rbac", "audit.view"));
    store.grantPermission(auditorRole.id(), permissionId("rbac", "ui.audit"));

    String otherToken = login("other", "rbac");
    JsonNode scoped = expect(200, "GET", AUDIT + "?size=100", null, otherToken);
    assertEquals(1, scoped.get("total").asInt());
    assertEquals(other, scoped.get("items").get(0).get("actorId").asLong());
    assertTrue(expect(200, "GET", AUDIT, null, token).get("total").asLong() > 1);
    store.grantPermission(roleId("viewer"), permissionId("rbac", "login"));
    long viewer = userId("viewer");
    expect(403, "GET", AUDIT, null, login("viewer", "rbac"));
    AuditLogDocument denied =
        documents("AUTHORIZATION_DENIED").stream()
            .filter(document -> Long.valueOf(viewer).equals(document.actorId()))
            .findFirst()
            .orElseThrow();
    assertEquals("requireAny", denied.action());
    assertEquals(store.user(viewer).departmentId(), denied.scopeDepartmentId());
    expect(403, "GET", AUDIT, null, login("admin", "course-project-management"));
  }

  @Test
  @DisplayName("完整性失败写审计且不泄露字段值")
  void recordsIntegrityViolations() {
    raw("update app_user set user_hmac = 'tampered' where username = 'admin'");
    expect(500, "GET", "/api/users", null, token);

    List<AuditLogDocument> violations = documents("INTEGRITY_VIOLATION");
    assertEquals(1, violations.size());
    assertEquals("DATA_INTEGRITY_VIOLATION", violations.get(0).reasonCode());
    assertEquals(null, violations.get(0).actorId());
    assertFalse(violations.get(0).toString().contains("13800000000"));
  }

  private List<AuditLogDocument> documents(String eventType) {
    return mongo.find(new Query(Criteria.where("eventType").is(eventType)), AuditLogDocument.class);
  }

  private void insertDocument(Instant at, String actor, Long actorId, Long scope) {
    mongo.insert(
        new AuditLogDocument(
            null,
            at,
            "LOGIN_SUCCESS",
            "SUCCESS",
            actorId,
            actor,
            scope,
            "rbac",
            scope,
            "test",
            "USER",
            "1",
            null,
            null,
            null,
            "request",
            "trace",
            "127.0.0.1",
            1L));
  }
}
