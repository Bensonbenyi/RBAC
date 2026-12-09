package cn.edu.xmu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Set;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.context.request.RequestContextHolder;

abstract class CacheContract extends ContractFixture {
  @BeforeEach
  void detachTestThreadFromRequestScope() {
    // 单元测试可能留下线程绑定的请求属性，这里确保测试线程直接访问 Redis。
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void cachesPermissionsAndRolesWithTheVersionedKeyLayout() {
    expect(200, "GET", IDENTITY_ME, null, token);

    Set<String> permissions = redis.keys("rbac:cache:v1:perm:*");
    Set<String> roles = redis.keys("rbac:cache:v1:roles:*");
    assertFalse(permissions.isEmpty());
    assertFalse(roles.isEmpty());
    assertTrue(
        permissions.stream()
            .anyMatch(
                key -> key.matches("rbac:cache:v1:perm:\\d+:\\d+:" + userId("admin") + ":rbac")));
    assertTrue(
        roles.stream()
            .anyMatch(key -> key.matches("rbac:cache:v1:roles:\\d+:\\d+:" + userId("admin"))));
    assertEquals(-1L, redis.getExpire("rbac:authz:cv"));
    assertEquals(-1L, redis.getExpire("rbac:authz:uv:" + userId("admin")));
    assertSensitiveValuesAbsent(permissions);
    assertSensitiveValuesAbsent(roles);
  }

  @Test
  void appliesConfiguredTtlOnlyToCachedValues() {
    expect(200, "GET", IDENTITY_ME, null, token);
    String key = redis.keys("rbac:cache:v1:perm:*").iterator().next();

    Long ttl = redis.getExpire(key, TimeUnit.SECONDS);
    assertTrue(ttl != null && ttl > 0 && ttl <= 60, "TTL=" + ttl);
  }

  @Test
  void cachesEmptyPermissionListsAndInvalidatesCatalogAfterRolePermissionChange() {
    long other = userId("other");
    assertTrue(effectiveAccess.permissionsForUser(other, "rbac").isEmpty());
    Set<String> cachedKeys = redis.keys("rbac:cache:v1:perm:*");
    assertTrue(
        cachedKeys.stream().anyMatch(key -> key.endsWith(":" + other + ":rbac")),
        "other=" + other + " keys=" + cachedKeys);

    String course = login("reviewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());
    long reviewer = roleId("reviewer");
    long cr = permissionId("course-project-management", "CR");
    String catalogBefore = redis.opsForValue().get("rbac:authz:cv");

    expect(204, "DELETE", "/api/roles/" + reviewer + "/permissions/" + cr, null, token);
    assertNotEquals(catalogBefore, redis.opsForValue().get("rbac:authz:cv"));
    assertFalse(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());

    expect(
        201,
        "POST",
        "/api/roles/" + reviewer + "/permissions",
        "{\"permissionId\":" + cr + "}",
        token);
    assertTrue(
        expect(200, "GET", "/auth/api-permissions/CR", null, course).get("allowed").asBoolean());
  }

  @Test
  void bumpsUserVersionAndChangesEffectiveUiPermissionAfterRoleRevocation() {
    String course = login("viewer", "course-project-management");
    assertTrue(
        expect(200, "GET", "/auth/permissions/MCO", null, course).get("allowed").asBoolean());

    long viewer = userId("viewer");
    String before = redis.opsForValue().get("rbac:authz:uv:" + viewer);
    long viewerRole = roleId("viewer");
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + viewerRole, null, token);

    assertNotEquals(before, redis.opsForValue().get("rbac:authz:uv:" + viewer));
    assertFalse(
        expect(200, "GET", "/auth/permissions/MCO", null, course).get("allowed").asBoolean());
  }

  private void assertSensitiveValuesAbsent(Set<String> keys) {
    for (String key : keys) {
      String raw = redis.opsForValue().get(key);
      assertNotNull(raw, key);
      assertFalse(raw.contains("13800000000"), key + " contains phone");
      assertFalse(raw.contains("演示管理员"), key + " contains name");
      assertFalse(raw.contains("Bearer"), key + " contains token");
    }
  }
}
