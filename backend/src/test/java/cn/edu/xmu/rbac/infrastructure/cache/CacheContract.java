package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.shared.ContractFixture;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.TransactionTemplate;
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
    assertTrue(ttl != null && ttl >= 55 && ttl <= 60, "default TTL should be 60s, TTL=" + ttl);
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
    final String before = redis.opsForValue().get("rbac:authz:uv:" + viewer);
    long viewerRole = roleId("viewer");
    long start = System.nanoTime();
    expect(204, "DELETE", "/api/users/" + viewer + "/roles/" + viewerRole, null, token);
    boolean denied =
        !expect(200, "GET", "/auth/permissions/MCO", null, course).get("allowed").asBoolean();
    long elapsedMillis = (System.nanoTime() - start) / 1_000_000;

    assertTrue(denied, "撤权后第一次鉴权即应拒绝");
    assertTrue(elapsedMillis < 3_000, "撤权应在 3 秒内生效，实际 " + elapsedMillis + "ms");
    assertNotEquals(before, redis.opsForValue().get("rbac:authz:uv:" + viewer));
  }

  @Test
  void incrementsVersionAfterCommitWhileConcurrentReadSeesCommittedData() throws Exception {
    long department = departmentId("教学部");
    insert(
        "insert into app_user(username, name, phone, department_id) values "
            + "('cache-race-user', '竞态用户', '13900000000', "
            + department
            + ");");
    backfill.run();
    long target = userId("cache-race-user");
    Data.Role role = store.createRole(department, "竞态角色");
    store.grantPermission(role.id(), permissionId("rbac", "login"));
    flushCache();
    Data.Identity actor =
        new Data.Identity(userId("admin"), department, "rbac", "cache-race-session");
    String versionKey = "rbac:authz:uv:" + target;

    assertTrue(effectiveAccess.permissionsForUser(target, "rbac").isEmpty());
    String before = redis.opsForValue().get(versionKey);
    java.util.concurrent.atomic.AtomicBoolean oldVisible =
        new java.util.concurrent.atomic.AtomicBoolean(true);
    java.util.concurrent.atomic.AtomicBoolean versionChangedEarly =
        new java.util.concurrent.atomic.AtomicBoolean(false);

    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              users.assign(actor, target, role.id());
              versionChangedEarly.set(
                  !java.util.Objects.equals(before, redis.opsForValue().get(versionKey)));
              var reader =
                  new Thread(
                      () ->
                          oldVisible.set(
                              effectiveAccess.permissionsForUser(target, "rbac").isEmpty()));
              reader.start();
              try {
                reader.join(5_000);
              } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException(e);
              }
            });
    assertTrue(oldVisible.get(), "并发读应只看到未提交的旧数据");
    assertFalse(versionChangedEarly.get(), "提交前不得递增版本号");
    assertNotEquals(before, redis.opsForValue().get(versionKey));
    assertTrue(
        effectiveAccess.permissionsForUser(target, "rbac").contains("login"), "提交后新版本键应读到已提交数据");
    String newKeyPrefix = redis.opsForValue().get(versionKey);
    Set<String> keys = redis.keys("rbac:cache:v1:perm:*");
    assertTrue(
        keys.stream()
            .anyMatch(
                key ->
                    key.startsWith("rbac:cache:v1:perm:")
                        && key.split(":")[4].equals(newKeyPrefix)
                        && key.endsWith(":" + target + ":rbac")),
        "新权限应写入提交后的版本键: " + keys);
  }

  @Test
  void concurrentCacheMissesLoadDatabaseOnceAndAgree() throws Exception {
    long department = departmentId("教学部");
    insert(
        "insert into app_user(username, name, phone, department_id) values "
            + "('cache-flight-user', '单飞用户', '13900000001', "
            + department
            + ");");
    backfill.run();
    long target = userId("cache-flight-user");
    Data.Role role = store.createRole(department, "单飞角色");
    store.grantPermission(role.id(), permissionId("rbac", "login"));
    flushCache();
    expect(201, "POST", "/api/users/" + target + "/roles", "{\"roleId\":" + role.id() + "}", token);
    flushCache();
    double loadsBefore =
        meterRegistry.find("rbac.cache.permissions.load").counter() == null
            ? 0
            : meterRegistry.find("rbac.cache.permissions.load").counter().count();

    int threads = 10;
    ExecutorService pool = Executors.newFixedThreadPool(threads);
    CountDownLatch start = new CountDownLatch(1);
    List<Future<List<String>>> futures = new ArrayList<>();
    try {
      for (int i = 0; i < threads; i++) {
        futures.add(
            pool.submit(
                () -> {
                  start.await();
                  return effectiveAccess.permissionsForUser(target, "rbac");
                }));
      }
      start.countDown();
      for (Future<List<String>> future : futures) {
        assertTrue(future.get().contains("login"), "每个并发读都应得到一致结果");
      }
    } finally {
      pool.shutdownNow();
    }
    double loadsAfter =
        meterRegistry.find("rbac.cache.permissions.load").counter() == null
            ? 0
            : meterRegistry.find("rbac.cache.permissions.load").counter().count();
    assertEquals(1.0, loadsAfter - loadsBefore, 0.001, "同一键并发未命中只应回源一次");
  }

  @Test
  void earlierTransactionSeesCommittedAuthorizationUnderReadCommitted() throws Exception {
    long department = departmentId("教学部");
    insert(
        "insert into app_user(username, name, phone, department_id) values "
            + "('cache-snapshot-user', '快照用户', '13900000002', "
            + department
            + ");");
    backfill.run();
    final long target = userId("cache-snapshot-user");
    Data.Role role = store.createRole(department, "快照角色");
    store.grantPermission(role.id(), permissionId("rbac", "login"));
    flushCache();
    final Data.Identity actor =
        new Data.Identity(userId("admin"), department, "rbac", "cache-snapshot-session");
    TransactionTemplate transaction = new TransactionTemplate(transactions);
    transaction.setIsolationLevel(
        org.springframework.transaction.TransactionDefinition.ISOLATION_READ_COMMITTED);
    CountDownLatch reading = new CountDownLatch(1);
    CountDownLatch committed = new CountDownLatch(1);
    AtomicReference<List<String>> inside = new AtomicReference<>();
    AtomicReference<Throwable> failure = new AtomicReference<>();
    Thread reader =
        new Thread(
            () -> {
              try {
                transaction.executeWithoutResult(
                    status -> {
                      assertTrue(rawEffectiveAccess.permissionsForUser(target, "rbac").isEmpty());
                      reading.countDown();
                      await(committed);
                      inside.set(rawEffectiveAccess.permissionsForUser(target, "rbac"));
                    });
              } catch (Throwable error) {
                failure.set(error);
              }
            });
    reader.start();
    assertTrue(reading.await(10, TimeUnit.SECONDS));
    users.assign(actor, target, role.id());
    committed.countDown();
    reader.join(10_000);
    if (failure.get() != null) {
      throw new AssertionError("快照事务失败", failure.get());
    }
    assertTrue(
        inside.get() != null && inside.get().contains("login"),
        "提交后，更早开启的 READ COMMITTED 事务内再次鉴权应读到新数据：" + inside.get());
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(10, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException(e);
    }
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
