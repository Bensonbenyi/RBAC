package cn.edu.xmu.rbac.service.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.SessionStore;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;

class AuthServiceTest {
  private static final String HASH = "$2a$10$" + "a".repeat(53);

  private final ManagementStore store = mock(ManagementStore.class);
  private final EffectiveAccessStore effectiveAccess = mock(EffectiveAccessStore.class);
  private final SessionStore sessions = mock(SessionStore.class);
  private final PasswordEncoder passwords = mock(PasswordEncoder.class);
  private final AuditRecorder audit = mock(AuditRecorder.class);
  private final AuthService service =
      new AuthService(
          store,
          effectiveAccess,
          sessions,
          new AccessPolicy(effectiveAccess, audit),
          mock(JwtEncoder.class),
          Duration.ofMinutes(30),
          "rbac",
          passwords,
          audit);
  private final Data.Identity actor = new Data.Identity(1L, 2L, "rbac", "session");

  @Test
  void rejectsNullCurrentPasswordBeforeHashing() {
    when(store.credential(1L))
        .thenReturn(
            new Data.Credential(new Data.User(1L, "admin", "管理员", "13800000000", 2L), HASH));
    BusinessException error =
        assertThrows(
            BusinessException.class, () -> service.changePassword(actor, null, "new-password"));
    assertEquals(401, error.status());
    assertDenied();
  }

  @Test
  void rejectsUnsupportedStoredHash() {
    when(store.credential(1L))
        .thenReturn(
            new Data.Credential(new Data.User(1L, "admin", "管理员", "13800000000", 2L), null));
    BusinessException error =
        assertThrows(
            BusinessException.class,
            () -> service.changePassword(actor, "old-password", "new-password"));
    assertEquals(401, error.status());
    assertDenied();
  }

  @Test
  void rejectsWrongCurrentPassword() {
    when(store.credential(1L))
        .thenReturn(
            new Data.Credential(new Data.User(1L, "admin", "管理员", "13800000000", 2L), HASH));
    BusinessException error =
        assertThrows(
            BusinessException.class,
            () -> service.changePassword(actor, "wrong-password", "new-password"));
    assertEquals(401, error.status());
    assertDenied();
  }

  @Test
  void changesPasswordRevokesOtherSessionsAndAudits() {
    when(store.credential(1L))
        .thenReturn(
            new Data.Credential(new Data.User(1L, "admin", "管理员", "13800000000", 2L), HASH));
    when(passwords.matches("old-password", HASH)).thenReturn(true);
    when(passwords.encode("new-password")).thenReturn("encoded-hash");

    service.changePassword(actor, "old-password", "new-password");

    verify(store).lockUser(1L);
    verify(store).updatePassword(1L, "encoded-hash");
    verify(sessions).revokeAllForUser(eq(1L), eq("session"), any(Instant.class));
    ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit).record(event.capture());
    assertEquals("PASSWORD_CHANGED", event.getValue().eventType());
    assertEquals("SUCCESS", event.getValue().outcome());
    assertEquals(1L, event.getValue().actorId());
  }

  private void assertDenied() {
    ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit).record(event.capture());
    assertEquals("PASSWORD_CHANGED", event.getValue().eventType());
    assertEquals("DENY", event.getValue().outcome());
    assertEquals("INVALID_CREDENTIALS", event.getValue().reasonCode());
  }
}
