package cn.edu.xmu.rbac.infrastructure.audit;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;

class MongoAuditRecorderTest {
  private final MongoTemplate mongo = mock(MongoTemplate.class);
  private final AuditRequestContext context = mock(AuditRequestContext.class);
  private final MongoAuditRecorder recorder =
      new MongoAuditRecorder(mongo, new AuditSanitizer(), context);
  private final AuditEvent event =
      AuditEvent.builder()
          .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
          .targetSystem("rbac")
          .build();

  @Test
  void insertsSanitizedDocument() {
    when(context.current()).thenReturn(new AuditRequestContext.RequestInfo("r", "t", "ip"));

    recorder.record(event);

    verify(mongo).insert(any(AuditLogDocument.class));
  }

  @Test
  void reportsUnavailableWhenInsertFails() {
    when(context.current()).thenReturn(new AuditRequestContext.RequestInfo("r", "t", "ip"));
    doThrow(new IllegalStateException("down")).when(mongo).insert(any(AuditLogDocument.class));

    assertThrows(AuditUnavailableException.class, () -> recorder.record(event));
  }

  @Test
  void rejectsUnknownEventsBeforeTouchingMongo() {
    when(context.current()).thenReturn(new AuditRequestContext.RequestInfo("r", "t", "ip"));

    assertThrows(
        BusinessException.class,
        () ->
            recorder.record(
                AuditEvent.builder()
                    .event("UNKNOWN", AuditEventTypes.SUCCESS)
                    .targetSystem("rbac")
                    .build()));
    verifyNoInteractions(mongo);
  }
}
