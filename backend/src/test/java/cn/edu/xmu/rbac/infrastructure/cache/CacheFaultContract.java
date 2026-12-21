package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;

import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.Test;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

abstract class CacheFaultContract extends ContractFixture {
  @MockitoBean AuthzVersionStore versions;

  @Test
  void readFailureFallsBackToTheDatabase() {
    doThrow(new IllegalStateException("redis down")).when(versions).read(anyLong());

    var me = expect(200, "GET", IDENTITY_ME, null, token);

    assertTrue(me.get("permissions").size() > 0);
  }

  @Test
  void probeFailureReturns503AndRollsBackTheRoleRevocation() throws Exception {
    long viewer = userId("viewer");
    long teacher = roleId("teacher");
    assertTrue(store.userRoles(viewer).stream().anyMatch(role -> role.id() == teacher));
    doThrow(new IllegalStateException("redis down")).when(versions).ping();

    var response = call("DELETE", "/api/users/" + viewer + "/roles/" + teacher, null, token);

    assertEquals(503, response.statusCode(), response.body());
    assertEquals(
        "CACHE_UNAVAILABLE", json.readTree(response.body()).path("code").asText(), response.body());
    assertTrue(store.userRoles(viewer).stream().anyMatch(role -> role.id() == teacher));
  }
}
