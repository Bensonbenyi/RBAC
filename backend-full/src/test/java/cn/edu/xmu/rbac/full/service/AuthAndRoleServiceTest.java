package cn.edu.xmu.rbac.full.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.cache.ReactiveCacheInvalidator;
import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.PermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RolePermissionLinkRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRow;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class AuthAndRoleServiceTest {
  private final Data.Identity actor = new Data.Identity(1L, 2L, "rbac", "session");
  private final UserRow userRow = new UserRow(1L, "admin", "n", "p", "$2a$10$" + "a".repeat(53), "hmac", 2L);
  private final Data.User user = new Data.User(1L, "admin", "演示管理员", "13800000000", 2L);

  private final cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository sessions =
      mock(cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository.class);

  private ReactiveAuthService authService(
      UserR2dbcRepository users,
      ReactiveAuthzCache cache,
      ReactiveDataGuard guard,
      ReactiveAuditRecorder audit,
      PasswordEncoder passwords) {
    var transactions = mock(TransactionalOperator.class);
    when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
    var encoder = mock(JwtEncoder.class);
    when(sessions.revoke(anyString())).thenReturn(Mono.empty());
    when(sessions.revokeAllForUser(anyLong(), anyString())).thenReturn(Mono.empty());
    when(sessions.save(anyString(), anyLong(), anyLong())).thenReturn(Mono.empty());
    return new ReactiveAuthService(users, sessions,
        cache, guard, audit, transactions, passwords, encoder, Duration.ofMinutes(30), "rbac");
  }

  @Test
  void authServiceCoversLoginFailureBranches() {
    var users = mock(UserR2dbcRepository.class);
    var cache = mock(ReactiveAuthzCache.class);
    var guard = mock(ReactiveDataGuard.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var passwords = mock(PasswordEncoder.class);
    var service = authService(users, cache, guard, audit, passwords);
    when(audit.record(any())).thenReturn(Mono.empty());
    when(users.findByUsername("missing")).thenReturn(Mono.empty());
    StepVerifier.create(service.login("missing", "13800000000", List.of("rbac")))
        .expectErrorSatisfies(error -> {
          assertEquals(401, ((BusinessException) error).status());
          assertEquals("UNAUTHORIZED", ((BusinessException) error).code());
        })
        .verify();
    ArgumentCaptor<AuditEvent> failed = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit).record(failed.capture());
    assertEquals(AuditEventTypes.LOGIN_FAILURE, failed.getValue().eventType());
    assertEquals("INVALID_CREDENTIALS", failed.getValue().reasonCode());

    when(users.findByUsername("bad-hash")).thenReturn(Mono.just(userRow));
    when(guard.verifyCredential(userRow)).thenReturn(Mono.just(new Data.Credential(user, "not-bcrypt")));
    StepVerifier.create(service.login("bad-hash", "13800000000", List.of("rbac")))
        .expectError(BusinessException.class)
        .verify();
    ArgumentCaptor<AuditEvent> failedWithUser = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit, org.mockito.Mockito.times(2)).record(failedWithUser.capture());
    assertEquals(2L, failedWithUser.getValue().actorDepartmentId());
  }

  @Test
  void authServiceCoversPasswordChangeBranchesAndApiOptions() {
    var users = mock(UserR2dbcRepository.class);
    var cache = mock(ReactiveAuthzCache.class);
    var guard = mock(ReactiveDataGuard.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var passwords = mock(PasswordEncoder.class);
    var service = authService(users, cache, guard, audit, passwords);
    when(users.lockById(1L)).thenReturn(Mono.just(userRow));
    when(guard.verifyCredential(userRow)).thenReturn(Mono.just(new Data.Credential(user, userRow.passwordHash())));
    when(audit.record(any())).thenReturn(Mono.empty());
    when(passwords.matches(anyString(), anyString())).thenReturn(false);

    StepVerifier.create(service.changePassword(actor, null, "new-password"))
        .expectError(BusinessException.class)
        .verify();
    StepVerifier.create(service.changePassword(actor, "wrong-password", "new-password"))
        .expectError(BusinessException.class)
        .verify();
    when(guard.verifyCredential(userRow)).thenReturn(Mono.just(new Data.Credential(user, "bad-hash")));
    StepVerifier.create(service.changePassword(actor, "13800000000", "new-password"))
        .expectError(BusinessException.class)
        .verify();

    when(guard.verifyCredential(userRow)).thenReturn(Mono.just(new Data.Credential(user, userRow.passwordHash())));
    when(passwords.matches("13800000000", userRow.passwordHash())).thenReturn(true);
    StepVerifier.create(service.changePassword(actor, "13800000000", "short"))
        .expectErrorSatisfies(error -> assertEquals("INVALID_PASSWORD_LENGTH", ((BusinessException) error).code()))
        .verify();
    StepVerifier.create(service.changePassword(actor, "13800000000", "13800000000"))
        .expectErrorSatisfies(error -> assertEquals("INVALID_PASSWORD", ((BusinessException) error).code()))
        .verify();

    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("role.manage")));
    StepVerifier.create(service.apiAllowed(actor, "system.options")).expectNext(true).verifyComplete();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("permission.manage")));
    StepVerifier.create(service.apiAllowed(actor, "system.options")).expectNext(true).verifyComplete();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of()));
    StepVerifier.create(service.apiAllowed(actor, "system.options")).expectNext(false).verifyComplete();
    StepVerifier.create(service.apiAllowed(actor, "unknown")).expectError(BusinessException.class).verify();
    StepVerifier.create(service.logout(actor)).verifyComplete();
  }

  private ReactiveRoleService roleService(
      AuthorizationR2dbcRepository authorization,
      UserR2dbcRepository users,
      ReactiveAuthzCache cache,
      ReactiveAccessPolicy access,
      ReactiveConstraintPolicy constraints,
      ReactiveDataGuard guard,
      ReactiveAuditRecorder audit,
      ReactiveCacheInvalidator invalidator) {
    var transactions = mock(TransactionalOperator.class);
    when(transactions.transactional(any(Mono.class))).thenAnswer(invocation -> invocation.getArgument(0));
    when(transactions.transactional(any(reactor.core.publisher.Flux.class))).thenAnswer(invocation -> invocation.getArgument(0));
    return new ReactiveRoleService(
        authorization, users, cache, access, constraints, guard, audit, invalidator, transactions);
  }

  @Test
  void roleServiceCoversPermissionsInheritedAndSelfInheritance() {
    var authorization = mock(AuthorizationR2dbcRepository.class);
    var users = mock(UserR2dbcRepository.class);
    var cache = mock(ReactiveAuthzCache.class);
    var access = mock(ReactiveAccessPolicy.class);
    var constraints = mock(ReactiveConstraintPolicy.class);
    var guard = mock(ReactiveDataGuard.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var invalidator = mock(ReactiveCacheInvalidator.class);
    var service = roleService(authorization, users, cache, access, constraints, guard, audit, invalidator);
    when(access.require(any(), anyString())).thenReturn(Mono.empty());
    when(access.requireRoleAssignable(any(), any(), anyBoolean())).thenReturn(Mono.empty());
    when(authorization.roleAssignableToDepartment(2L, 10L)).thenReturn(Mono.just(true));
    when(authorization.findRole(10L)).thenReturn(Mono.just(new RoleRow(10L, "r")));
    when(authorization.rolePermissionLinks(10L))
        .thenReturn(Flux.just(new RolePermissionLinkRow(3L, "h", 9L, "CR", "审核")));
    when(guard.verifyRolePermission(10L, 3L, "h")).thenReturn(Mono.empty());
    StepVerifier.create(service.permissions(actor, 10L))
        .expectNext(List.of(new Data.Permission(3L, 9L, "CR", "审核")))
        .verifyComplete();
    when(authorization.inheritedRoles(10L)).thenReturn(Flux.just(new RoleRow(11L, "base")));
    StepVerifier.create(service.inheritedRoles(actor, 10L))
        .expectNext(List.of(new Data.Role(11L, "base")))
        .verifyComplete();

    when(invalidator.requireWritable()).thenReturn(Mono.empty());
    when(authorization.lockRole(10L)).thenReturn(Mono.just(new RoleRow(10L, "r")));
    when(authorization.lockRole(11L)).thenReturn(Mono.empty());
    when(cache.reachableRoleIds(10L)).thenReturn(Flux.just(10L));
    when(cache.reachableRoleIds(11L)).thenReturn(Flux.empty());
    StepVerifier.create(service.inherit(actor, 10L, 10L))
        .expectErrorSatisfies(error -> assertEquals("ROLE_CYCLE", ((BusinessException) error).code()))
        .verify();
    when(authorization.findRole(11L)).thenReturn(Mono.empty());
    StepVerifier.create(service.inherit(actor, 10L, 11L)).expectError(BusinessException.class).verify();
  }

  @Test
  void roleServiceAuditsConstraintViolationOnGrant() {
    var authorization = mock(AuthorizationR2dbcRepository.class);
    var users = mock(UserR2dbcRepository.class);
    var cache = mock(ReactiveAuthzCache.class);
    var access = mock(ReactiveAccessPolicy.class);
    var constraints = mock(ReactiveConstraintPolicy.class);
    var guard = mock(ReactiveDataGuard.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var invalidator = mock(ReactiveCacheInvalidator.class);
    var service = roleService(authorization, users, cache, access, constraints, guard, audit, invalidator);
    when(access.require(any(), anyString())).thenReturn(Mono.empty());
    when(access.requireRoleAssignable(any(), any(), anyBoolean())).thenReturn(Mono.empty());
    when(authorization.roleAssignableToDepartment(2L, 10L)).thenReturn(Mono.just(true));
    when(invalidator.requireWritable()).thenReturn(Mono.empty());
    when(invalidator.bumpCatalog()).thenReturn(Mono.empty());
    when(authorization.lockRole(10L)).thenReturn(Mono.just(new RoleRow(10L, "r")));
    when(authorization.lockPermission(3L)).thenReturn(Mono.just(new PermissionRow(3L, 9L, "CR", "审核")));
    when(authorization.rolePermissionRows(10L)).thenReturn(Flux.empty());
    var violation = new RbacConstraintViolationException("key", "MUTUAL_EXCLUSION", "violated", Map.of());
    when(constraints.checkRolePermission(any(), any(), any(), any(), any()))
        .thenReturn(Mono.error(violation));
    when(guard.signRolePermission(10L, 3L)).thenReturn("sig");
    when(authorization.insertRolePermission(10L, 3L, "sig")).thenReturn(Mono.empty());
    when(authorization.deleteRolePermission(10L, 3L)).thenReturn(Mono.empty());
    when(users.findById(1L)).thenReturn(Mono.just(userRow));
    when(guard.verifyUser(userRow)).thenReturn(Mono.just(user));
    when(audit.record(any())).thenReturn(Mono.empty());
    StepVerifier.create(service.grant(actor, 10L, 3L))
        .expectErrorMatches(error -> error == violation)
        .verify();
    ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit).record(event.capture());
    assertEquals(AuditEventTypes.DENY, event.getValue().outcome());
    assertEquals("key", event.getValue().reasonCode());
    assertEquals(AuditEventTypes.ROLE_PERMISSION_GRANTED, event.getValue().eventType());
  }

  @Test
  void roleServiceSuccessGrantAndRevokeAuditBranches() {
    var authorization = mock(AuthorizationR2dbcRepository.class);
    var users = mock(UserR2dbcRepository.class);
    var cache = mock(ReactiveAuthzCache.class);
    var access = mock(ReactiveAccessPolicy.class);
    var constraints = mock(ReactiveConstraintPolicy.class);
    var guard = mock(ReactiveDataGuard.class);
    var audit = mock(ReactiveAuditRecorder.class);
    var invalidator = mock(ReactiveCacheInvalidator.class);
    var service = roleService(authorization, users, cache, access, constraints, guard, audit, invalidator);
    when(access.require(any(), anyString())).thenReturn(Mono.empty());
    when(access.requireRoleAssignable(any(), any(), anyBoolean())).thenReturn(Mono.empty());
    when(authorization.roleAssignableToDepartment(2L, 10L)).thenReturn(Mono.just(true));
    when(invalidator.requireWritable()).thenReturn(Mono.empty());
    when(invalidator.bumpCatalog()).thenReturn(Mono.empty());
    when(authorization.lockRole(10L)).thenReturn(Mono.just(new RoleRow(10L, "r")));
    when(authorization.lockPermission(3L)).thenReturn(Mono.just(new PermissionRow(3L, 9L, "CR", "审核")));
    when(authorization.rolePermissionRows(10L)).thenReturn(Flux.empty());
    when(constraints.checkRolePermission(any(), any(), any(), any(), any())).thenReturn(Mono.empty());
    when(authorization.insertRolePermission(anyLong(), anyLong(), anyString())).thenReturn(Mono.empty());
    when(authorization.deleteRolePermission(anyLong(), anyLong())).thenReturn(Mono.empty());
    when(guard.signRolePermission(10L, 3L)).thenReturn("sig");
    when(users.findById(1L)).thenReturn(Mono.just(userRow));
    when(guard.verifyUser(userRow)).thenReturn(Mono.just(user));
    when(audit.record(any())).thenReturn(Mono.empty());
    StepVerifier.create(service.grant(actor, 10L, 3L)).verifyComplete();
    StepVerifier.create(service.revoke(actor, 10L, 3L)).verifyComplete();
    ArgumentCaptor<AuditEvent> events = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit, org.mockito.Mockito.times(2)).record(events.capture());
    assertEquals(AuditEventTypes.ROLE_PERMISSION_GRANTED, events.getAllValues().get(0).eventType());
    assertEquals(null, events.getAllValues().get(0).reasonCode());
    assertEquals(AuditEventTypes.ROLE_PERMISSION_REVOKED, events.getAllValues().get(1).eventType());
  }
}
