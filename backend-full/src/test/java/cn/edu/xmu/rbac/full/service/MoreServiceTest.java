package cn.edu.xmu.rbac.full.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.constraint.CardinalityParameterParser;
import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ConstraintR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.DepartmentRow;
import cn.edu.xmu.rbac.full.persistence.Rows.PermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.full.persistence.Rows.SystemRow;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.service.constraint.CardinalityConstraint;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.AuditLogStore;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class MoreServiceTest {
  private final Data.Identity rbacActor = new Data.Identity(1L, 2L, "rbac", "session");
  private final Data.Identity courseActor = new Data.Identity(1L, 2L, "course-project-management", "session");

  @Test
  void catalogSystemOptionsEnforcesTargetSystemAndPermission() {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var access = mock(ReactiveAccessPolicy.class);
    var cache = mock(ReactiveAuthzCache.class);
    var catalog = new ReactiveCatalogService(repository, access, cache);
    StepVerifier.create(catalog.systemOptions(courseActor, 0, 20))
        .expectError(BusinessException.class)
        .verify();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of()));
    StepVerifier.create(catalog.systemOptions(rbacActor, 0, 20))
        .expectError(BusinessException.class)
        .verify();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("role.manage")));
    when(repository.pageSystems(20, 0)).thenReturn(Flux.just(new SystemRow(1L, "rbac", "RBAC")));
    when(repository.countSystems()).thenReturn(Mono.just(1L));
    StepVerifier.create(catalog.systemOptions(rbacActor, 0, 20))
        .expectNextMatches(page -> page.total() == 1 && page.items().size() == 1)
        .verifyComplete();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("permission.manage")));
    StepVerifier.create(catalog.systemOptions(rbacActor, 0, 20)).expectNextCount(1).verifyComplete();
  }

  @Test
  void identityDirectoryLookupRejectsNonCanonicalIdsAndMissingUsers() {
    var users = mock(UserR2dbcRepository.class);
    var repository = mock(AuthorizationR2dbcRepository.class);
    var access = mock(ReactiveAccessPolicy.class);
    var guard = mock(ReactiveDataGuard.class);
    var directory = new ReactiveIdentityDirectoryService(users, repository, access, guard);
    when(access.allowed(1L, "rbac", "user.view")).thenReturn(Mono.just(true));
    StepVerifier.create(directory.lookup(rbacActor, "01")).expectError(BusinessException.class).verify();
    StepVerifier.create(directory.lookup(rbacActor, "abc")).expectError(BusinessException.class).verify();
    when(users.findById(5L)).thenReturn(Mono.empty());
    StepVerifier.create(directory.lookup(rbacActor, "5")).expectError(BusinessException.class).verify();
    when(users.findById(5L)).thenReturn(Mono.just(userRow()));
    when(guard.verifyUser(userRow())).thenReturn(Mono.just(new Data.User(5L, "u", "n", "p", 2L)));
    when(access.scope(rbacActor, 2L)).thenReturn(Mono.empty());
    StepVerifier.create(directory.lookup(rbacActor, "5"))
        .expectNextMatches(user -> user.id() == 5L)
        .verifyComplete();
    when(access.allowed(1L, "course-project-management", "TEC")).thenReturn(Mono.just(true));
    StepVerifier.create(directory.lookup(courseActor, "5")).expectNextCount(1).verifyComplete();
    when(access.allowed(1L, "course-project-management", "TEC")).thenReturn(Mono.just(false));
    StepVerifier.create(directory.lookup(courseActor, "5")).expectError(BusinessException.class).verify();
  }

  private static cn.edu.xmu.rbac.full.persistence.Rows.UserRow userRow() {
    return new cn.edu.xmu.rbac.full.persistence.Rows.UserRow(5L, "u", "n", "p", "h", "hmac", 2L);
  }

  private static ConstraintDefinition card(
      String relation, String scope, Long scopeRef, long max) {
    return new ConstraintDefinition(
        1L, "k", "n", "CARDINALITY", relation, scope, scopeRef,
        Map.of("measure", relation.equals("USER_ROLE") ? "ROLES_PER_USER" : "PERMISSIONS_PER_ROLE", "max", max),
        true);
  }

  @Test
  void constraintPolicyFiltersDefinitionsByScope() {
    var registry =
        new ConstraintRegistry(List.of(new CardinalityConstraint()));
    var definitions = mock(ConstraintR2dbcRepository.class);
    var authorization = mock(AuthorizationR2dbcRepository.class);
    var policy = new ReactiveConstraintPolicy(registry, definitions, authorization);
    when(definitions.definitions("USER_ROLE"))
        .thenReturn(Flux.just(
            card("USER_ROLE", "GLOBAL", null, 5),
            card("USER_ROLE", "DEPARTMENT", 7L, 5),
            card("USER_ROLE", "DEPARTMENT", 8L, 5),
            card("USER_ROLE", "SYSTEM", 9L, 5),
            card("USER_ROLE", "OTHER", null, 5)));
    when(authorization.usersOfRole(3L)).thenReturn(Flux.just(1L));
    var user = new Data.User(1L, "u", "n", "p", 7L);
    StepVerifier.create(policy.checkUserRole(
            rbacActor, user, Set.of(), new ProposedChange(ChangeKind.ADD, 1L, 3L)))
        .verifyComplete();

    when(definitions.definitions("ROLE_PERMISSION"))
        .thenReturn(Flux.just(
            card("ROLE_PERMISSION", "GLOBAL", null, 5),
            card("ROLE_PERMISSION", "DEPARTMENT", 7L, 5),
            card("ROLE_PERMISSION", "DEPARTMENT", 8L, 5),
            card("ROLE_PERMISSION", "SYSTEM", 9L, 5),
            card("ROLE_PERMISSION", "SYSTEM", 3L, 5),
            card("ROLE_PERMISSION", "OTHER", null, 5)));
    when(authorization.rolesOfPermission(4L)).thenReturn(Flux.just(1L));
    when(authorization.permissionSystems(Set.of())).thenReturn(Mono.just(Map.of()));
    var role = new Data.Role(1L, "r", 7L);
    StepVerifier.create(policy.checkRolePermission(
            rbacActor, role, 9L, Set.of(), new ProposedChange(ChangeKind.ADD, 1L, 4L)))
        .verifyComplete();

    when(definitions.definitions("USER_ROLE"))
        .thenReturn(Flux.just(card("USER_ROLE", "GLOBAL", null, 0)));
    StepVerifier.create(policy.checkUserRole(
            rbacActor, user, Set.of(), new ProposedChange(ChangeKind.ADD, 1L, 3L)))
        .expectError(RbacConstraintViolationException.class)
        .verify();
  }

  @Test
  void constraintManagementCoversValidationAndErrorMapping() {
    var repository = mock(ConstraintR2dbcRepository.class);
    var access = mock(ReactiveAccessPolicy.class);
    var registry = new ConstraintRegistry(List.of(new CardinalityConstraint()));
    var parameters = new ConstraintParameterRegistry(List.of(new CardinalityParameterParser()));
    var audit = mock(ReactiveAuditRecorder.class);
    var transactions = mock(TransactionalOperator.class);
    when(access.require(any(), anyString())).thenReturn(Mono.empty());
    when(audit.record(any())).thenReturn(Mono.empty());
    when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
    var service =
        new ReactiveConstraintManagementService(
            repository, access, registry, parameters, audit, transactions);

    when(repository.page(null, null, 20, 0)).thenReturn(Flux.empty());
    when(repository.count(null, null)).thenReturn(Mono.just(0L));
    StepVerifier.create(service.list(rbacActor, " ", null, 0, 20)).expectNextCount(1).verifyComplete();
    StepVerifier.create(service.list(rbacActor, null, null, 0, 20)).expectNextCount(1).verifyComplete();
    when(repository.findById(99L)).thenReturn(Mono.empty());
    StepVerifier.create(service.get(rbacActor, 99L)).expectError(BusinessException.class).verify();

    when(repository.keyExists("k")).thenReturn(Mono.just(true));
    StepVerifier.create(service.create(rbacActor, command("k", "CARDINALITY", "USER_ROLE", "GLOBAL", null, null, true, null)))
        .expectErrorSatisfies(error -> assertEquals("CONSTRAINT_KEY_EXISTS", ((BusinessException) error).code()))
        .verify();

    when(repository.keyExists("new")).thenReturn(Mono.just(false));
    Data.Constraint created = command("new", "CARDINALITY", "USER_ROLE", "DEPARTMENT", 2L,
        Map.of("measure", "ROLES_PER_USER", "max", 1), false, "desc");
    when(repository.keyExists("new")).thenReturn(Mono.just(false));
    when(repository.create(any())).thenReturn(Mono.just(99L));
    when(repository.findById(99L)).thenReturn(Mono.just(new Data.Constraint(99L, created.key(), created.name(),
        created.type(), created.relationType(), created.scopeType(), created.scopeRef(),
        created.parameters(), created.enabled(), created.description())));
    StepVerifier.create(service.create(rbacActor, created))
        .expectNextMatches(c -> c.id() == 99L)
        .verifyComplete();

    when(repository.keyExists("bad")).thenReturn(Mono.just(false));
    for (Data.Constraint invalid : List.of(
        command("bad", "UNKNOWN", "USER_ROLE", "GLOBAL", null, null, true, null),
        command("bad", "CARDINALITY", "BAD", "GLOBAL", null, null, true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "BAD", null, Map.of("measure", "ROLES_PER_USER", "max", 1), true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "GLOBAL", 5L, Map.of("measure", "ROLES_PER_USER", "max", 1), true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "DEPARTMENT", null, Map.of("measure", "ROLES_PER_USER", "max", 1), true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "DEPARTMENT", 0L, Map.of("measure", "ROLES_PER_USER", "max", 1), true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "SYSTEM", 2L, Map.of("measure", "ROLES_PER_USER", "max", 1), true, null),
        command("bad", "CARDINALITY", "USER_ROLE", "GLOBAL", null, Map.of("measure", "ROLES_PER_USER", "max", -1), true, null))) {
      BusinessException expected = new BusinessException(400, "X", "x");
      StepVerifier.create(service.create(rbacActor, invalid))
          .expectErrorSatisfies(error -> {
            BusinessException business = (BusinessException) error;
            assertEquals(400, business.status());
          })
          .verify();
      assertEquals(400, expected.status());
    }

    when(repository.create(any())).thenReturn(Mono.error(new RuntimeException("dup uk_rbac_constraint_key")));
    StepVerifier.create(service.create(rbacActor, created))
        .expectErrorSatisfies(error -> assertEquals("CONSTRAINT_KEY_EXISTS", ((BusinessException) error).code()))
        .verify();
    when(repository.create(any())).thenReturn(Mono.error(new RuntimeException(null, new RuntimeException("uk_rbac_constraint_key"))));
    StepVerifier.create(service.create(rbacActor, created))
        .expectErrorSatisfies(error -> assertEquals("CONSTRAINT_KEY_EXISTS", ((BusinessException) error).code()))
        .verify();
    when(repository.create(any())).thenReturn(Mono.error(new IllegalStateException("other")));
    StepVerifier.create(service.create(rbacActor, created)).expectError(IllegalStateException.class).verify();
    var longChain = new IllegalStateException("x");
    for (int i = 0; i < 20; i++) {
      longChain = new IllegalStateException("x", longChain);
    }
    when(repository.create(any())).thenReturn(Mono.error(longChain));
    StepVerifier.create(service.create(rbacActor, created)).expectError(IllegalStateException.class).verify();
    Data.Constraint systemConstraint = command("sys", "CARDINALITY", "ROLE_PERMISSION", "SYSTEM", 2L,
        Map.of("measure", "PERMISSIONS_PER_ROLE", "max", 1), true, null);
    when(repository.keyExists("sys")).thenReturn(Mono.just(false));
    when(repository.create(any())).thenReturn(Mono.just(77L));
    when(repository.findById(77L)).thenReturn(Mono.just(new Data.Constraint(77L, "sys", "name", "CARDINALITY",
        "ROLE_PERMISSION", "SYSTEM", 2L, Map.of("measure", "PERMISSIONS_PER_ROLE", "max", 1L), true, null)));
    StepVerifier.create(service.create(rbacActor, systemConstraint)).expectNextCount(1).verifyComplete();
    var business = new BusinessException(400, "KEEP", "keep");
    when(repository.create(any())).thenReturn(Mono.error(business));
    StepVerifier.create(service.create(rbacActor, created)).expectErrorMatches(error -> error == business).verify();

    Data.Constraint current = new Data.Constraint(5L, "cur", "current", "CARDINALITY", "USER_ROLE",
        "DEPARTMENT", 2L, Map.of("measure", "ROLES_PER_USER", "max", 2), true, "old");
    when(repository.findById(5L)).thenReturn(Mono.just(current));
    when(repository.update(any())).thenReturn(Mono.empty());
    StepVerifier.create(service.update(rbacActor, 5L, new Data.ConstraintPatch(null, null, null, null)))
        .verifyComplete();
    StepVerifier.create(service.update(rbacActor, 5L, new Data.ConstraintPatch("new name",
        Map.of("measure", "ROLES_PER_USER", "max", 3), false, "new desc")))
        .verifyComplete();
    when(repository.delete(5L)).thenReturn(Mono.empty());
    StepVerifier.create(service.delete(rbacActor, 5L)).verifyComplete();
    when(repository.findById(5L)).thenReturn(Mono.empty());
    StepVerifier.create(service.delete(rbacActor, 5L)).expectError(BusinessException.class).verify();
  }

  private static Data.Constraint command(
      String key,
      String type,
      String relation,
      String scope,
      Long scopeRef,
      Map<String, Object> params,
      boolean enabled,
      String description) {
    return new Data.Constraint(null, key, "name", type, relation, scope, scopeRef, params, enabled, description);
  }
}
