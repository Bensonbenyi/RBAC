package cn.edu.xmu.rbac.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doCallRealMethod;
import static org.mockito.Mockito.doThrow;

import cn.edu.xmu.rbac.infrastructure.persistence.adapter.JpaEffectiveAccessStore;
import cn.edu.xmu.rbac.infrastructure.persistence.adapter.JpaManagementStore;
import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

abstract class MysqlFaultContract extends ContractFixture {
  @MockitoSpyBean JpaEffectiveAccessStore effectiveDelegate;
  @MockitoSpyBean JpaManagementStore management;

  @Test
  @DisplayName("MySQL 读故障返回 503 且不缓存错误结果，恢复后立即可读")
  void mysqlReadFailureReturns503WithoutCachingFailure() throws Exception {
    flushCache();
    doThrow(new DataAccessResourceFailureException("mysql down"))
        .when(effectiveDelegate)
        .permissionsForUser(anyLong(), anyString());
    var failed = call("GET", IDENTITY_ME, null, token);
    assertEquals(503, failed.statusCode(), failed.body());
    assertEquals(
        "IDENTITY_SERVICE_UNAVAILABLE", json.readTree(failed.body()).path("code").asText());
    assertTrue(redis.keys("rbac:cache:v1:perm:*").isEmpty(), "数据库错误结果不得写入缓存");

    doCallRealMethod().when(effectiveDelegate).permissionsForUser(anyLong(), anyString());
    var recovered = expect(200, "GET", IDENTITY_ME, null, token);
    assertTrue(recovered.path("permissions").size() > 0);
  }

  @Test
  @DisplayName("MySQL 写故障返回 503 且不留下关联与版本递增")
  void mysqlWriteFailureRollsBackRelation() throws Exception {
    long department = departmentId("教学部");
    long viewer = userId("viewer");
    long role = store.createRole(department, "MySQL故障角色").id();
    final String versionBefore = redis.opsForValue().get("rbac:authz:uv:" + viewer);
    doThrow(new DataAccessResourceFailureException("mysql down"))
        .when(management)
        .assignRole(viewer, role);

    var failed =
        call("POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + role + "}", token);
    assertEquals(503, failed.statusCode(), failed.body());
    assertEquals("SERVICE_UNAVAILABLE", json.readTree(failed.body()).path("code").asText());
    assertFalse(store.userRoles(viewer).stream().anyMatch(item -> item.id() == role));
    assertEquals(versionBefore, redis.opsForValue().get("rbac:authz:uv:" + viewer));
    doCallRealMethod().when(management).assignRole(viewer, role);
  }
}
