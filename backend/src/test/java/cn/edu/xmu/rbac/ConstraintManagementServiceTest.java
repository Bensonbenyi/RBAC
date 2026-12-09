package cn.edu.xmu.rbac;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.constraint.CardinalityParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.service.constraint.CardinalityConstraint;
import cn.edu.xmu.rbac.service.constraint.ConstraintManagementService;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.ConstraintStore;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

class ConstraintManagementServiceTest {
  private static final Data.Identity ACTOR = new Data.Identity(1L, 7L, "rbac", "session");

  private final ConstraintStore store = mock(ConstraintStore.class);
  private final AccessPolicy access = mock(AccessPolicy.class);
  private final AuditRecorder audit = mock(AuditRecorder.class);
  private final ConstraintRegistry constraints =
      new ConstraintRegistry(List.of(new CardinalityConstraint()));
  private final ConstraintParameterRegistry parameters =
      new ConstraintParameterRegistry(List.of(new CardinalityParameterParser()));

  private ConstraintManagementService service() {
    return new ConstraintManagementService(store, access, constraints, parameters, audit);
  }

  private static Data.Constraint command(
      String key, String relation, String scope, Long scopeRef, Map<String, Object> values) {
    return new Data.Constraint(
        null, key, "名称", "CARDINALITY", relation, scope, scopeRef, values, true, "说明");
  }

  @Test
  void rejectsNonPositiveScopeRef() {
    var error =
        assertThrows(
            BusinessException.class,
            () ->
                service()
                    .create(
                        ACTOR,
                        command(
                            "bad",
                            "USER_ROLE",
                            "DEPARTMENT",
                            0L,
                            Map.of("measure", "ROLES_PER_USER", "max", 1))));
    assertEquals(400, error.status());
    assertEquals("INVALID_CONSTRAINT_PARAMETERS", error.code());
  }

  @Test
  void reportsUnknownTypeWhenParserIsMissing() {
    var onlyConstraint =
        new ConstraintManagementService(
            store, access, constraints, new ConstraintParameterRegistry(List.of()), audit);
    when(store.constraintKeyExists("k")).thenReturn(false);
    var error =
        assertThrows(
            BusinessException.class,
            () ->
                onlyConstraint.create(
                    ACTOR,
                    command(
                        "k",
                        "USER_ROLE",
                        "GLOBAL",
                        null,
                        Map.of("measure", "ROLES_PER_USER", "max", 1))));
    assertEquals("UNKNOWN_CONSTRAINT_TYPE", error.code());

    var onlyParser =
        new ConstraintManagementService(
            store, access, new ConstraintRegistry(List.of()), parameters, audit);
    var second =
        assertThrows(
            BusinessException.class,
            () ->
                onlyParser.create(
                    ACTOR,
                    command(
                        "k2",
                        "USER_ROLE",
                        "GLOBAL",
                        null,
                        Map.of("measure", "ROLES_PER_USER", "max", 1))));
    assertEquals("UNKNOWN_CONSTRAINT_TYPE", second.code());
  }

  @Test
  void rejectsDuplicateKeyBeforeWriting() {
    when(store.constraintKeyExists("dup")).thenReturn(true);
    var error =
        assertThrows(
            BusinessException.class,
            () ->
                service()
                    .create(
                        ACTOR,
                        command(
                            "dup",
                            "USER_ROLE",
                            "GLOBAL",
                            null,
                            Map.of("measure", "ROLES_PER_USER", "max", 1))));
    assertEquals(409, error.status());
    assertEquals("CONSTRAINT_KEY_EXISTS", error.code());
    verify(access).require(ACTOR, "constraint.manage");
  }

  @Test
  void mapsConcurrentKeyCollisionToConstraintKeyExists() {
    when(store.createConstraint(any()))
        .thenThrow(new DataIntegrityViolationException("Duplicate uk_rbac_constraint_key"));
    var error =
        assertThrows(
            BusinessException.class,
            () ->
                service()
                    .create(
                        ACTOR,
                        command(
                            "race",
                            "USER_ROLE",
                            "GLOBAL",
                            null,
                            Map.of("measure", "ROLES_PER_USER", "max", 1))));
    assertEquals(409, error.status());
    assertEquals("CONSTRAINT_KEY_EXISTS", error.code());
  }

  @Test
  void rethrowsUnrelatedOrUnlabelledIntegrityViolation() {
    var unrelated = new DataIntegrityViolationException("other constraint");
    doThrow(unrelated).when(store).createConstraint(any());
    assertSame(
        unrelated,
        assertThrows(
            DataIntegrityViolationException.class,
            () ->
                service()
                    .create(
                        ACTOR,
                        command(
                            "other",
                            "USER_ROLE",
                            "GLOBAL",
                            null,
                            Map.of("measure", "ROLES_PER_USER", "max", 1)))));
    var unlabelled = new DataIntegrityViolationException((String) null);
    doThrow(unlabelled).when(store).createConstraint(any());
    assertSame(
        unlabelled,
        assertThrows(
            DataIntegrityViolationException.class,
            () ->
                service()
                    .create(
                        ACTOR,
                        command(
                            "empty",
                            "USER_ROLE",
                            "GLOBAL",
                            null,
                            Map.of("measure", "ROLES_PER_USER", "max", 1)))));
  }

  @Test
  void mergesEveryPatchField() {
    var current =
        new Data.Constraint(
            5L,
            "existing",
            "旧名称",
            "CARDINALITY",
            "USER_ROLE",
            "GLOBAL",
            null,
            Map.of("measure", "ROLES_PER_USER", "max", 1),
            true,
            "旧说明");
    when(store.constraint(5L)).thenReturn(current);
    service().update(ACTOR, 5L, new Data.ConstraintPatch(null, null, null, null));
    var captor = ArgumentCaptor.forClass(Data.Constraint.class);
    verify(store).updateConstraint(captor.capture());
    var unchanged = captor.getValue();
    assertEquals("旧名称", unchanged.name());
    assertEquals(1L, ((Number) unchanged.parameters().get("max")).longValue());
    assertEquals(true, unchanged.enabled());
    assertEquals("旧说明", unchanged.description());

    service()
        .update(
            ACTOR,
            5L,
            new Data.ConstraintPatch(
                "新名称", Map.of("measure", "ROLES_PER_USER", "max", 4), false, "新说明"));
    verify(store, org.mockito.Mockito.times(2)).updateConstraint(captor.capture());
    var changed = captor.getValue();
    assertEquals("新名称", changed.name());
    assertEquals(4L, ((Number) changed.parameters().get("max")).longValue());
    assertEquals(false, changed.enabled());
    assertEquals("新说明", changed.description());
  }

  @Test
  void listsBlankAndFilteredDefinitions() {
    var page = new Data.Page<Data.Constraint>(List.of(), 0, 20, 0);
    when(store.constraints(null, null, 0, 20)).thenReturn(page);
    assertEquals(page, service().list(ACTOR, null, null, 0, 20));
    assertEquals(page, service().list(ACTOR, "  ", null, 0, 20));
    when(store.constraints("USER_ROLE", true, 0, 20)).thenReturn(page);
    assertEquals(page, service().list(ACTOR, "USER_ROLE", true, 0, 20));
    verify(access, org.mockito.Mockito.times(3)).require(ACTOR, "constraint.manage");
  }

  @Test
  void readsAndDeletesExistingDefinition() {
    var current =
        new Data.Constraint(
            9L, "one", "名称", "CARDINALITY", "USER_ROLE", "GLOBAL", null, Map.of(), true, null);
    when(store.constraint(9L)).thenReturn(current);
    assertEquals(current, service().get(ACTOR, 9L));
    service().delete(ACTOR, 9L);
    verify(store).deleteConstraint(9L);
  }
}
