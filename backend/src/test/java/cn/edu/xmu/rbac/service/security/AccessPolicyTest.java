package cn.edu.xmu.rbac.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class AccessPolicyTest {
  private static final Data.Identity ACTOR = new Data.Identity(1L, 7L, "rbac", "session");

  private final EffectiveAccessStore permissions = mock(EffectiveAccessStore.class);
  private final AuditRecorder audit = mock(AuditRecorder.class);
  private final AccessPolicy access = new AccessPolicy(permissions, audit);

  @Test
  void allowsGrantedPermissionAndSameDepartment() {
    when(permissions.permissionsForUser(1L, "rbac")).thenReturn(List.of("user.view", "audit.view"));

    access.require(ACTOR, "user.view");
    access.requireAny(ACTOR, "audit.view.all", "audit.view");
    access.scope(ACTOR, 7L);
  }

  @Test
  void auditsPermissionDepartmentAndSystemDenials() {
    when(permissions.permissionsForUser(1L, "rbac")).thenReturn(List.of());

    assertEquals(403, status(() -> access.require(ACTOR, "user.view")));
    assertEquals(403, status(() -> access.requireAny(ACTOR, "audit.view.all", "audit.view")));
    assertEquals(403, status(() -> access.scope(ACTOR, 8L)));
    assertEquals(
        403,
        status(
            () ->
                access.require(
                    new Data.Identity(1L, 7L, "course-project-management", "session"),
                    "user.view")));

    ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit, org.mockito.Mockito.times(4)).record(event.capture());
    assertEquals("require", event.getAllValues().get(0).action());
    assertEquals("requireAny", event.getAllValues().get(1).action());
    assertEquals("scope", event.getAllValues().get(2).action());
    assertEquals(7L, event.getAllValues().get(2).scopeDepartmentId());
    assertEquals("require", event.getAllValues().get(3).action());
  }

  private static int status(org.junit.jupiter.api.function.Executable action) {
    return assertThrows(BusinessException.class, action).status();
  }
}
