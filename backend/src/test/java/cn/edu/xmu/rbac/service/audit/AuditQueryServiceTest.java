package cn.edu.xmu.rbac.service.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditLogStore;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class AuditQueryServiceTest {
  private static final Data.Identity ACTOR = new Data.Identity(1L, 7L, "rbac", "session");

  private final AuditLogStore store = mock(AuditLogStore.class);
  private final EffectiveAccessStore permissions = mock(EffectiveAccessStore.class);
  private final AuditRecorder audit = mock(AuditRecorder.class);
  private final AccessPolicy access = new AccessPolicy(permissions, audit);
  private final AuditQueryService service = new AuditQueryService(store, access);
  private final Filter filter =
      new Filter(null, null, "LOGIN_SUCCESS", "SUCCESS", "admin", "USER", "1", null);

  @Test
  void rejectsNonPlatformTokensEvenWithMatchingPermissionCodes() {
    Data.Identity course = new Data.Identity(1L, 7L, "course-project-management", "session");
    assertEquals(403, bad(() -> service.list(course, filter, 0, 20)));
    verify(audit).record(any(AuditEvent.class));
    verifyNoInteractions(store);
  }

  @Test
  void requiresOneOfTheAuditPermissions() {
    BusinessException error =
        assertThrows(BusinessException.class, () -> service.list(ACTOR, filter, 0, 20));

    assertEquals(403, error.status());
    verify(audit).record(any(AuditEvent.class));
    verifyNoInteractions(store);
  }

  @Test
  void fullViewerQueriesTheSubmittedFilter() {
    can("audit.view.all");
    Entry entry = entry();
    when(store.count(filter)).thenReturn(1L);
    when(store.find(filter, 0, 20)).thenReturn(List.of(entry));

    Data.Page<Entry> page = service.list(ACTOR, filter, 0, 20);

    assertEquals(1, page.total());
    assertEquals(List.of(entry), page.items());
  }

  @Test
  void departmentViewerIsNarrowedToOwnDepartmentAndEmptyWithoutOne() {
    can("audit.view");
    Filter scoped = new Filter(null, null, null, null, null, null, null, 7L);
    when(store.count(scoped)).thenReturn(0L);
    when(store.find(scoped, 0, 20)).thenReturn(List.of());

    assertEquals(
        0,
        service
            .list(ACTOR, new Filter(null, null, null, null, null, null, null, null), 0, 20)
            .total());

    Data.Identity noDepartment = new Data.Identity(1L, null, "rbac", "session");
    Data.Page<Entry> empty = service.list(noDepartment, filter, 0, 20);
    assertEquals(0, empty.total());
    assertTrue(empty.items().isEmpty());
  }

  @Test
  void rejectsInvalidPagingAndTimeRange() {
    can("audit.view.all");
    assertEquals(400, bad(() -> service.list(ACTOR, filter, -1, 20)));
    assertEquals(400, bad(() -> service.list(ACTOR, filter, 0, 0)));
    assertEquals(400, bad(() -> service.list(ACTOR, filter, 0, 101)));
    Filter backwards =
        new Filter(
            Instant.parse("2026-12-08T10:00:00Z"),
            Instant.parse("2026-12-08T09:00:00Z"),
            null,
            null,
            null,
            null,
            null,
            null);
    assertEquals(400, bad(() -> service.list(ACTOR, backwards, 0, 20)));
    assertEquals(400, bad(() -> service.export(ACTOR, backwards)));
  }

  @Test
  void exportsCsvWithHeaderAndEmptyResult() {
    can("audit.view.all");
    when(store.count(filter)).thenReturn(1L);
    when(store.find(filter, 0, AuditQueryService.MAX_EXPORT_ROWS)).thenReturn(List.of(entry()));

    AuditQueryService.Export export = service.export(ACTOR, filter);

    assertTrue(export.filename().startsWith("audit-"));
    assertTrue(export.filename().endsWith(".csv"));
    assertTrue(export.content().startsWith("occurredAt,eventType"));
    assertTrue(export.content().contains("\"LOGIN_SUCCESS\""));
    assertTrue(export.content().contains("\"a,b\""));
    assertTrue(export.content().contains("\"\""));

    can("audit.view");
    Data.Identity noDepartment = new Data.Identity(1L, null, "rbac", "session");
    assertEquals(
        "occurredAt,eventType,outcome,actorId,actorUsername,actorDepartmentId,"
            + "targetSystem,action,targetType,targetId,reasonCode,requestId\n",
        service.export(noDepartment, filter).content());
  }

  @Test
  void acceptsOneSidedTimeRanges() {
    can("audit.view.all");
    when(store.count(any(Filter.class))).thenReturn(0L);
    when(store.find(any(Filter.class), anyInt(), anyInt())).thenReturn(List.of());

    Filter fromOnly =
        new Filter(Instant.parse("2026-12-08T00:00:00Z"), null, null, null, null, null, null, null);
    Filter toOnly =
        new Filter(null, Instant.parse("2026-12-08T00:00:00Z"), null, null, null, null, null, null);
    assertEquals(0, service.list(ACTOR, fromOnly, 0, 20).total());
    assertEquals(0, service.list(ACTOR, toOnly, 0, 20).total());
  }

  @Test
  void exportsRowsWithoutOccurredAtAndNeutralizesFormulas() {
    can("audit.view.all");
    when(store.count(filter)).thenReturn(2L);
    Entry missingTime =
        new Entry(
            "id", null, "LOGOUT", "SUCCESS", 1L, "admin", 2L, "rbac", "logout", "SESSION", "s",
            null, "request", null, null, null);
    Entry formula =
        new Entry(
            "id2",
            Instant.parse("2026-12-08T10:00:00Z"),
            "LOGIN_FAILURE",
            "DENY",
            null,
            "=HYPERLINK(\"http://attacker/\")",
            null,
            "rbac",
            "login",
            "USER",
            "x",
            null,
            "request",
            null,
            null,
            null);
    when(store.find(filter, 0, AuditQueryService.MAX_EXPORT_ROWS))
        .thenReturn(List.of(missingTime, formula));

    String csv = service.export(ACTOR, filter).content();

    assertTrue(csv.startsWith("occurredAt,eventType,outcome"));
    assertTrue(csv.contains("\"\",\"LOGOUT\""));
    assertTrue(csv.contains("\"'=HYPERLINK(\"\"http://attacker/\"\")\""));
  }

  @Test
  void refusesExportAboveLimitAndForbiddenExport() {
    can("audit.view.all");
    when(store.count(filter)).thenReturn(10_001L);
    assertEquals(400, bad(() -> service.export(ACTOR, filter)));

    can();
    assertEquals(403, bad(() -> service.export(ACTOR, filter)));
  }

  @Test
  void mapsReadFailuresToAuditUnavailable() {
    can("audit.view.all");
    when(store.count(filter)).thenThrow(new DataAccessResourceFailureException("offline"));

    AuditUnavailableException failure =
        assertThrows(AuditUnavailableException.class, () -> service.list(ACTOR, filter, 0, 20));
    assertEquals(503, failure.status());
    assertEquals("AUDIT_UNAVAILABLE", failure.code());
    assertThrows(AuditUnavailableException.class, () -> service.export(ACTOR, filter));
  }

  private void can(String... codes) {
    when(permissions.permissionsForUser(1L, "rbac")).thenReturn(List.of(codes));
  }

  private static long bad(org.junit.jupiter.api.function.Executable action) {
    return assertThrows(BusinessException.class, action).status();
  }

  private static Entry entry() {
    return new Entry(
        "id",
        Instant.parse("2026-12-08T10:00:00Z"),
        "LOGIN_SUCCESS",
        "SUCCESS",
        null,
        "a,b",
        null,
        "rbac",
        "log\"in",
        "USER",
        "1",
        null,
        "request",
        null,
        null,
        null);
  }
}
