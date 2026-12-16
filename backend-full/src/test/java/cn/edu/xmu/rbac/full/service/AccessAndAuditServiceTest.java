package cn.edu.xmu.rbac.full.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.AuditReactiveRepository;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class AccessAndAuditServiceTest {
  private final Data.Identity rbacActor = new Data.Identity(1L, 2L, "rbac", "session");
  private final Data.Identity courseActor = new Data.Identity(1L, 2L, "course-project-management", "session");

  @Test
  void accessPolicyRequiresPermissionsAndDepartmentScope() {
    var cache = mock(ReactiveAuthzCache.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var access = new ReactiveAccessPolicy(cache, audit);
    when(audit.record(any())).thenReturn(Mono.empty());

    StepVerifier.create(access.require(courseActor, "role.manage")).expectError(BusinessException.class).verify();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("role.manage")));
    StepVerifier.create(access.require(rbacActor, "role.manage")).verifyComplete();
    StepVerifier.create(access.require(rbacActor, "user.view")).expectError(BusinessException.class).verify();

    StepVerifier.create(access.requireAny(courseActor, "a", "b")).expectError(BusinessException.class).verify();
    StepVerifier.create(access.requireAny(rbacActor, "user.view", "role.manage")).verifyComplete();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of()));
    StepVerifier.create(access.requireAny(rbacActor, "a", "b")).expectError(BusinessException.class).verify();
    StepVerifier.create(access.allowed(1L, "rbac", "a")).expectNext(false).verifyComplete();

    StepVerifier.create(access.scope(rbacActor, 2L)).verifyComplete();
    StepVerifier.create(access.scope(rbacActor, 3L)).expectError(BusinessException.class).verify();
    var noDept = new Data.Identity(1L, null, "rbac", "session");
    StepVerifier.create(access.scope(noDept, 2L)).expectError(BusinessException.class).verify();
  }

  @Test
  void auditServiceValidatesPagesAndScopesQueries() {
    var repository = mock(AuditReactiveRepository.class);
    var access = mock(ReactiveAccessPolicy.class);
    var service = new ReactiveAuditService(repository, access);
    Filter filter = new Filter(null, null, null, null, null, null, null, null);
    assertThrows(BusinessException.class, () -> service.list(rbacActor, filter, -1, 10));
    assertThrows(BusinessException.class, () -> service.list(rbacActor, filter, 0, 0));
    assertThrows(BusinessException.class, () -> service.list(rbacActor, filter, 0, 101));

    org.mockito.Mockito.doReturn(Mono.empty()).when(access).requireAny(any(), any(String.class), any(String.class));
    when(access.allowed(1L, "rbac", "audit.view.all")).thenReturn(Mono.just(true));
    when(repository.count(any())).thenReturn(Mono.just(1L));
    Entry entry = entry();
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.just(entry));
    StepVerifier.create(service.list(rbacActor, filter, 0, 20))
        .expectNextMatches(page -> page.total() == 1 && page.items().size() == 1)
        .verifyComplete();

    when(access.allowed(1L, "rbac", "audit.view.all")).thenReturn(Mono.just(false));
    when(repository.count(any())).thenReturn(Mono.just(0L));
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.empty());
    StepVerifier.create(service.list(rbacActor, filter, 0, 20)).expectNextCount(1).verifyComplete();
    ArgumentCaptor<Filter> scoped = ArgumentCaptor.forClass(Filter.class);
    verify(repository, org.mockito.Mockito.atLeastOnce()).count(scoped.capture());
    assertEquals(2L, scoped.getValue().scopeDepartmentId());

    var noDept = new Data.Identity(1L, null, "rbac", "session");
    when(repository.count(any())).thenReturn(Mono.just(99L));
    StepVerifier.create(service.list(noDept, filter, 0, 20))
        .expectNextMatches(page -> page.total() == 0 && page.items().isEmpty())
        .verifyComplete();

    Filter inverted = new Filter(Instant.parse("2026-02-01T00:00:00Z"), Instant.parse("2026-01-01T00:00:00Z"),
        null, null, null, null, null, null);
    StepVerifier.create(service.list(rbacActor, inverted, 0, 20))
        .expectErrorSatisfies(error -> assertEquals("INVALID_ARGUMENT", ((BusinessException) error).code()))
        .verify();

    when(repository.count(any())).thenReturn(Mono.just(0L));
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.empty());
    Filter fromOnly = new Filter(Instant.parse("2026-01-01T00:00:00Z"), null, null, null, null, null, null, null);
    StepVerifier.create(service.list(rbacActor, fromOnly, 0, 20)).expectNextCount(1).verifyComplete();
    Filter toOnly = new Filter(null, Instant.parse("2026-01-01T00:00:00Z"), null, null, null, null, null, null);
    StepVerifier.create(service.list(rbacActor, toOnly, 0, 20)).expectNextCount(1).verifyComplete();

    when(repository.count(any())).thenReturn(Mono.error(new BusinessException(400, "BAD", "bad")));
    StepVerifier.create(service.list(rbacActor, filter, 0, 20))
        .expectErrorSatisfies(error -> assertEquals("BAD", ((BusinessException) error).code()))
        .verify();
    when(repository.count(any())).thenReturn(Mono.just(1L));
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.error(new BusinessException(400, "FIND", "bad")));
    StepVerifier.create(service.list(rbacActor, filter, 0, 20))
        .expectErrorSatisfies(error -> assertEquals("FIND", ((BusinessException) error).code()))
        .verify();
    when(repository.count(any())).thenReturn(Mono.error(new IllegalStateException("down")));
    StepVerifier.create(service.list(rbacActor, filter, 0, 20))
        .expectError(AuditUnavailableException.class)
        .verify();
    when(repository.count(any())).thenReturn(Mono.just(1L));
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.error(new IllegalStateException("down")));
    StepVerifier.create(service.list(rbacActor, filter, 0, 20))
        .expectError(AuditUnavailableException.class)
        .verify();
  }

  @Test
  void auditServiceExportsCsvWithEscapingAndLimits() {
    var repository = mock(AuditReactiveRepository.class);
    var access = mock(ReactiveAccessPolicy.class);
    var service = new ReactiveAuditService(repository, access);
    Filter filter = new Filter(null, null, null, null, null, null, null, null);
    org.mockito.Mockito.doReturn(Mono.empty()).when(access).requireAny(any(), any(String.class), any(String.class));
    var noDept = new Data.Identity(1L, null, "rbac", "session");
    when(access.allowed(1L, "rbac", "audit.view.all")).thenReturn(Mono.just(false));
    StepVerifier.create(service.export(noDept, filter))
        .expectNextMatches(export -> export.filename().startsWith("audit-")
            && export.filename().endsWith(".csv")
            && export.lines().collectList().block().equals(List.of(
                "occurredAt,eventType,outcome,actorId,actorUsername,actorDepartmentId,targetSystem,action,targetType,targetId,reasonCode,requestId\n")))
        .verifyComplete();

    when(access.allowed(1L, "rbac", "audit.view.all")).thenReturn(Mono.just(true));
    when(repository.count(any())).thenReturn(Mono.just(10001L));
    StepVerifier.create(service.export(rbacActor, filter))
        .expectErrorSatisfies(error -> assertEquals("EXPORT_LIMIT_EXCEEDED", ((BusinessException) error).code()))
        .verify();

    when(repository.count(any())).thenReturn(Mono.just(2L));
    Entry normal = entry();
    Entry nulls = new Entry(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null);
    Entry formula = new Entry("id", Instant.EPOCH, "TYPE", "SUCCESS", 5L, "=SUM(A1)", 6L, "rbac", "a\"b", "USER", "@x", "+1", "-2", "trace", "ip", 10L);
    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.just(normal, nulls, formula));
    StepVerifier.create(service.export(rbacActor, filter))
        .expectNextMatches(export -> {
          List<String> lines = export.lines().collectList().block();
          assertEquals(4, lines.size());
          assertTrue(lines.get(0).startsWith("occurredAt,eventType"));
          assertTrue(lines.get(1).contains("\"2026-01-01T00:00:00Z\""));
          assertTrue(lines.get(2).startsWith("\"\",\"\",\"\""));
          assertTrue(lines.get(3).contains("\"'=SUM(A1)\""));
          assertTrue(lines.get(3).contains("\"a\"\"b\""));
          assertTrue(lines.get(3).contains("\"'@x\""));
          assertTrue(lines.get(3).contains("\"'+1\""));
          assertTrue(lines.get(3).contains("\"'-2\""));
          return true;
        })
        .verifyComplete();

    when(repository.find(any(), anyInt(), anyInt())).thenReturn(Flux.error(new IllegalStateException("down")));
    var failingExport = service.export(rbacActor, filter).block();
    StepVerifier.create(failingExport.lines())
        .expectNextMatches(line -> line.startsWith("occurredAt"))
        .expectError(AuditUnavailableException.class)
        .verify();
  }

  private static Entry entry() {
    return new Entry("id1", Instant.parse("2026-01-01T00:00:00Z"), "LOGIN_SUCCESS", "SUCCESS", 1L,
        "admin", 2L, "rbac", "login", "USER", "1", null, "req", "trace", "ip", 3L);
  }
}
