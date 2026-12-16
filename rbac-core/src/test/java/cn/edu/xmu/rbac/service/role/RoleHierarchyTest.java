package cn.edu.xmu.rbac.service.role;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import cn.edu.xmu.rbac.service.port.BusinessException;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RoleHierarchyTest {
  @Test
  void rejectsCyclesAndAcceptsIndependentRoles() {
    assertDoesNotThrow(() -> RoleHierarchy.requireAcyclic(Set.of(1L, 2L), 3L));
    BusinessException error =
        assertThrows(
            BusinessException.class, () -> RoleHierarchy.requireAcyclic(Set.of(1L, 2L), 2L));
    assertEquals(409, error.status());
    assertEquals("ROLE_CYCLE", error.code());
  }
}
