package cn.edu.xmu.rbac.infrastructure.persistence.adapter;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserEntity;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import org.junit.jupiter.api.Test;

class DataIntegrityGuardTest {
  private final HmacSigner signer = new HmacSigner(new byte[32]);

  @Test
  void auditFailureDoesNotMaskIntegrityFailure() {
    AuditRecorder audit = mock(AuditRecorder.class);
    doThrow(new IllegalStateException("audit offline")).when(audit).record(any(AuditEvent.class));
    UserEntity user = mock(UserEntity.class);
    when(user.getId()).thenReturn(1L);
    when(user.hmacMatches(signer)).thenReturn(false);

    DataIntegrityGuard guard = new DataIntegrityGuard(signer, audit);

    assertThrows(DataIntegrityException.class, () -> guard.verifyUser(user));
    verify(audit).record(any(AuditEvent.class));
  }

  @Test
  void validSignatureIsReturnedWithoutAudit() {
    AuditRecorder audit = mock(AuditRecorder.class);
    UserEntity user = mock(UserEntity.class);
    when(user.hmacMatches(signer)).thenReturn(true);

    new DataIntegrityGuard(signer, audit).verifyUser(user);

    verifyNoInteractions(audit);
  }
}
