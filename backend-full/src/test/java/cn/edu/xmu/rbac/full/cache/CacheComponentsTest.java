package cn.edu.xmu.rbac.full.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.EffectiveRolePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RolePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRoleRow;
import cn.edu.xmu.rbac.full.persistence.Rows.EffectivePermissionRow;
import cn.edu.xmu.rbac.service.port.Data;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Field;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.ReactiveRedisCallback;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.ReactiveValueOperations;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

class CacheComponentsTest {
  private final ReactiveStringRedisTemplate redis = mock(ReactiveStringRedisTemplate.class);
  @SuppressWarnings("unchecked")
  private final ReactiveValueOperations<String, String> values = mock(ReactiveValueOperations.class);

  @BeforeEach
  void setUpRedis() {
    org.mockito.Mockito.lenient().when(redis.opsForValue()).thenReturn(values);
  }

  private static ReactiveRedisCallback<String> callback() {
    return org.mockito.ArgumentMatchers.<ReactiveRedisCallback<String>>any();
  }

  @Test
  void guardTracksOpenWindowAndClosedState() {
    var metrics = new SimpleMeterRegistry();
    var guard =
        new ReactiveCacheGuard(
            new ReactiveAuthzCacheProperties(
                Duration.ofSeconds(60), Duration.ofMillis(20), Duration.ofSeconds(5)),
            metrics);
    assertFalse(guard.bypassing());
    assertFalse(guard.isOpen());
    assertFalse(guard.probeDue());
    assertEquals(0.0, metrics.get("rbac.cache.bypass.active").gauge().value());

    guard.open(new IllegalStateException("first"));
    assertTrue(guard.bypassing());
    assertFalse(guard.probeDue());
    assertTrue(guard.isOpen());
    assertEquals(1.0, metrics.get("rbac.cache.bypass.active").gauge().value());
    guard.open(new IllegalStateException("again"));
    guard.warn(new IllegalStateException("write"));
    guard.close();
    assertFalse(guard.isOpen());
    guard.close();

    var immediate =
        new ReactiveCacheGuard(
            new ReactiveAuthzCacheProperties(
                Duration.ofSeconds(60), Duration.ZERO, Duration.ofSeconds(5)),
            metrics);
    immediate.open(new IllegalStateException("due"));
    assertTrue(immediate.probeDue());
    guard.close();
  }

  @Test
  void invalidatorChecksWritableAndHandlesPingValues() {
    var guard = mock(ReactiveCacheGuard.class);
    var invalidator = new ReactiveCacheInvalidator(redis, guard);
    when(redis.execute(callback())).thenReturn(Flux.just("PONG"));
    StepVerifier.create(invalidator.requireWritable()).verifyComplete();
    StepVerifier.create(invalidator.ping()).verifyComplete();

    when(redis.execute(callback())).thenReturn(Flux.just("pong"));
    StepVerifier.create(invalidator.ping()).verifyComplete();

    when(redis.execute(callback())).thenReturn(Flux.empty());
    StepVerifier.create(invalidator.requireWritable())
        .expectErrorSatisfies(
            error -> assertEquals("CACHE_UNAVAILABLE", ((cn.edu.xmu.rbac.service.port.BusinessException) error).code()))
        .verify();
    verify(guard).isOpen();
    verify(guard).open(any());

    var guardOpen = mock(ReactiveCacheGuard.class);
    when(guardOpen.isOpen()).thenReturn(true);
    var openInvalidator = new ReactiveCacheInvalidator(redis, guardOpen);
    StepVerifier.create(openInvalidator.requireWritable()).expectError().verify();
    verify(guardOpen, times(0)).open(any());
  }

  @Test
  void invalidatorRetriesAndReportsFailure() {
    var guard = mock(ReactiveCacheGuard.class);
    var invalidator = new ReactiveCacheInvalidator(redis, guard);
    when(values.increment(anyString())).thenReturn(Mono.just(1L));
    StepVerifier.create(invalidator.bumpUser(7L)).verifyComplete();
    StepVerifier.create(invalidator.bumpCatalog()).verifyComplete();
    verify(values).increment("rbac:authz:uv:7");
    verify(values).increment("rbac:authz:cv");

    var recoveryGuard = mock(ReactiveCacheGuard.class);
    var recovering = new ReactiveCacheInvalidator(redis, recoveryGuard);
    StepVerifier.create(recovering.recover()).expectNext(true).verifyComplete();
    verify(recoveryGuard).close();

    when(values.increment(anyString())).thenReturn(Mono.error(new IllegalStateException("down")));
    when(guard.isOpen()).thenReturn(false);
    StepVerifier.create(invalidator.bumpUser(8L)).verifyComplete();
    verify(guard).open(any());
    assertFalse(StepVerifier.create(invalidator.recover()).expectNext(false).verifyComplete().toString().isEmpty());

    var alreadyOpen = mock(ReactiveCacheGuard.class);
    when(alreadyOpen.isOpen()).thenReturn(true);
    var failing = new ReactiveCacheInvalidator(redis, alreadyOpen);
    StepVerifier.create(failing.bumpCatalog()).verifyComplete();
    verify(alreadyOpen, times(0)).open(any());
  }

  @Test
  void lifecycleStartsStopsAndProbes() {
    var invalidator = mock(ReactiveCacheInvalidator.class);
    var guard = mock(ReactiveCacheGuard.class);
    var lifecycle = new ReactiveAuthzLifecycle(invalidator, guard);
    when(invalidator.bumpCatalog()).thenReturn(Mono.empty());
    lifecycle.start();
    assertTrue(lifecycle.isRunning());
    assertEquals(1, lifecycle.getPhase());
    assertTrue(lifecycle.isRunning());
    lifecycle.stop();
    assertFalse(lifecycle.isRunning());

    var broken = mock(ReactiveCacheInvalidator.class);
    when(broken.bumpCatalog()).thenThrow(new IllegalStateException("boom"));
    var failed = new ReactiveAuthzLifecycle(broken, guard);
    when(guard.isOpen()).thenReturn(false);
    failed.start();
    verify(guard).open(any());

    var openGuard = mock(ReactiveCacheGuard.class);
    when(openGuard.isOpen()).thenReturn(true);
    new ReactiveAuthzLifecycle(broken, openGuard).start();
    verify(openGuard, times(0)).open(any());

    when(guard.probeDue()).thenReturn(false);
    lifecycle.probeWhenOpen();
    when(guard.probeDue()).thenReturn(true);
    when(invalidator.ping()).thenReturn(Mono.empty());
    when(invalidator.recover()).thenReturn(Mono.just(true));
    lifecycle.probeWhenOpen();
    verify(invalidator).recover();
    when(invalidator.ping()).thenReturn(Mono.error(new IllegalStateException("still down")));
    lifecycle.probeWhenOpen();
  }

  @Test
  void cacheReadsEffectivePermissionsAndLoadsThroughRedis() {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var guard = mock(ReactiveDataGuard.class);
    var circuit = mock(ReactiveCacheGuard.class);
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    var cache = new ReactiveAuthzCache(repository, guard, redis, circuit, properties);

    when(repository.effectiveRolePermissions(3L))
        .thenReturn(
            Flux.just(
                new EffectiveRolePermissionRow(3L, 1L, "h", 2L, "CR", "审核"),
                new EffectiveRolePermissionRow(3L, 1L, "h2", 2L, "CR", "审核")));
    when(guard.verifyRolePermission(3L, 1L, "h")).thenReturn(Mono.empty());
    when(guard.verifyRolePermission(3L, 1L, "h2")).thenReturn(Mono.empty());
    StepVerifier.create(cache.effectiveRolePermissions(3L))
        .expectNext(List.of(new Data.Permission(1L, 2L, "CR", "审核")))
        .verifyComplete();

    when(repository.userRoleRows(5L))
        .thenReturn(Flux.just(new UserRoleRow(5L, 1L, "ur")));
    when(guard.verifyUserRole(5L, 1L, "ur")).thenReturn(Mono.empty());
    when(circuit.bypassing()).thenReturn(true);
    when(repository.permissionsForUser(5L, "rbac"))
        .thenReturn(Flux.just(new EffectivePermissionRow(1L, 9L, "rp", "CR")));
    when(guard.verifyRolePermission(1L, 9L, "rp")).thenReturn(Mono.empty());
    StepVerifier.create(cache.permissionsForUser(5L, "rbac"))
        .expectNext(List.of("CR"))
        .verifyComplete();
    when(repository.rolesForUser(5L)).thenReturn(Flux.just(new RoleRow(1L, "admin", 1L)));
    StepVerifier.create(cache.rolesForUser(5L)).expectNext(List.of("admin")).verifyComplete();

    when(circuit.bypassing()).thenReturn(false);
    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("2", "3")));
    when(values.get("rbac:cache:v1:perm:2:3:5:rbac")).thenReturn(Mono.just("[\"CR\"]"));
    StepVerifier.create(cache.permissionsForUser(5L, "rbac"))
        .expectNext(List.of("CR"))
        .verifyComplete();

    when(repository.permissionsForUser(6L, "rbac")).thenReturn(Flux.empty());
    when(repository.userRoleRows(6L)).thenReturn(Flux.empty());
    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("0", "0")));
    when(values.get(anyString())).thenReturn(Mono.empty());
    when(values.set(anyString(), anyString(), eq(Duration.ofSeconds(60))))
        .thenReturn(Mono.just(true));
    StepVerifier.create(cache.permissionsForUser(6L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();
    verify(values).set("rbac:cache:v1:perm:0:0:6:rbac", "[]", Duration.ofSeconds(60));

    when(values.set(anyString(), anyString(), eq(Duration.ofSeconds(60))))
        .thenReturn(Mono.error(new IllegalStateException("write failed")));
    when(repository.permissionsForUser(6L, "rbac")).thenReturn(Flux.empty());
    StepVerifier.create(cache.permissionsForUser(6L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();
  }

  @Test
  void cacheInitializesMissingVersionsAndHandlesVersionErrors() {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var guard = mock(ReactiveDataGuard.class);
    var circuit = mock(ReactiveCacheGuard.class);
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    var cache = new ReactiveAuthzCache(repository, guard, redis, circuit, properties);
    when(circuit.bypassing()).thenReturn(false);
    when(repository.userRoleRows(8L)).thenReturn(Flux.empty());
    when(repository.permissionsForUser(8L, "rbac")).thenReturn(Flux.empty());
    when(values.setIfAbsent(anyString(), anyString())).thenReturn(Mono.just(true));
    when(values.set(anyString(), anyString(), any(Duration.class))).thenReturn(Mono.just(true));

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(Arrays.asList(null, null)))
        .thenReturn(Mono.just(List.of("0", "0")));
    when(values.get(anyString())).thenReturn(Mono.empty());
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of()).verifyComplete();
    verify(values).setIfAbsent("rbac:authz:uv:8", "0");
    verify(values).setIfAbsent("rbac:authz:cv", "0");

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(List.of("1")))
        .thenReturn(Mono.just(List.of("1", "2")))
        .thenReturn(Mono.just(Arrays.asList("1", "2")));
    when(values.get(anyString())).thenReturn(Mono.just("[\"x\"]"));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of("x")).verifyComplete();

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(Arrays.asList(null, "2")))
        .thenReturn(Mono.just(Arrays.asList("1", "2")));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of("x")).verifyComplete();

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(Arrays.asList("1", null)))
        .thenReturn(Mono.just(List.of("1", "2")));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of("x")).verifyComplete();

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(Arrays.asList(null, null)))
        .thenReturn(Mono.just(Arrays.asList(null, null)));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();
    org.mockito.Mockito.atLeastOnce();

    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("null", "1")));
    when(values.get(anyString())).thenReturn(Mono.just("null"));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of()).verifyComplete();

    when(values.multiGet(anyList())).thenReturn(Mono.error(new IllegalStateException("redis down")));
    when(repository.permissionsForUser(8L, "rbac")).thenReturn(Flux.empty());
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of()).verifyComplete();
    org.mockito.Mockito.atLeastOnce();

    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("1", "2")));
    when(values.get(anyString())).thenReturn(Mono.error(new IllegalStateException("get down")));
    StepVerifier.create(cache.permissionsForUser(8L, "rbac")).expectNext(List.of()).verifyComplete();
    org.mockito.Mockito.atLeastOnce();
  }

  @Test
  void cacheWarnsOnSerializationFailure() throws Exception {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var guard = mock(ReactiveDataGuard.class);
    var circuit = mock(ReactiveCacheGuard.class);
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    var cache = new ReactiveAuthzCache(repository, guard, redis, circuit, properties);
    JsonMapper failing = mock(JsonMapper.class);
    when(failing.writeValueAsString(any())).thenThrow(new IllegalStateException("write failed"));
    Field field = ReactiveAuthzCache.class.getDeclaredField("json");
    field.setAccessible(true);
    field.set(cache, failing);
    when(circuit.bypassing()).thenReturn(false);
    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("1", "2")));
    when(values.get(anyString())).thenReturn(Mono.empty());
    when(repository.userRoleRows(9L)).thenReturn(Flux.empty());
    when(repository.permissionsForUser(9L, "rbac")).thenReturn(Flux.empty());
    StepVerifier.create(cache.permissionsForUser(9L, "rbac")).expectNext(List.of()).verifyComplete();
    verify(circuit).warn(any());
  }

  @Test
  void cacheHandlesPartialReReadAfterInitializationAndDelegatesReachableRoles() {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var guard = mock(ReactiveDataGuard.class);
    var circuit = mock(ReactiveCacheGuard.class);
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    var cache = new ReactiveAuthzCache(repository, guard, redis, circuit, properties);
    when(circuit.bypassing()).thenReturn(false);
    when(repository.userRoleRows(12L)).thenReturn(Flux.empty());
    when(repository.permissionsForUser(12L, "rbac")).thenReturn(Flux.empty());
    when(values.setIfAbsent(anyString(), anyString())).thenReturn(Mono.just(true));
    when(values.set(anyString(), anyString(), any(Duration.class))).thenReturn(Mono.just(true));
    when(values.get(anyString())).thenReturn(Mono.empty());
    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(Arrays.asList("1", null)))
        .thenReturn(Mono.just(List.of("1")));
    StepVerifier.create(cache.permissionsForUser(12L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();
    when(repository.reachableRoleIds(4L)).thenReturn(Flux.just(4L, 5L));
    StepVerifier.create(cache.reachableRoleIds(4L)).expectNext(4L, 5L).verifyComplete();
  }

  @Test
  void propertiesRecordExposesDefaults() {
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    assertEquals(Duration.ofSeconds(60), properties.authzTtl());
    assertEquals(Duration.ofSeconds(30), properties.bypassDuration());
    assertEquals(Duration.ofSeconds(5), properties.probeInterval());
  }

  @Test
  void cacheHandlesEmptyAndShortVersionLists() {
    var repository = mock(AuthorizationR2dbcRepository.class);
    var guard = mock(ReactiveDataGuard.class);
    var circuit = mock(ReactiveCacheGuard.class);
    var properties =
        new ReactiveAuthzCacheProperties(
            Duration.ofSeconds(60), Duration.ofSeconds(30), Duration.ofSeconds(5));
    var cache = new ReactiveAuthzCache(repository, guard, redis, circuit, properties);
    when(circuit.bypassing()).thenReturn(false);
    when(repository.userRoleRows(11L)).thenReturn(Flux.empty());
    when(repository.permissionsForUser(11L, "rbac")).thenReturn(Flux.empty());
    when(values.setIfAbsent(anyString(), anyString())).thenReturn(Mono.just(true));
    when(values.set(anyString(), anyString(), any(Duration.class))).thenReturn(Mono.just(true));
    when(values.get(anyString())).thenReturn(Mono.empty());

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(List.of()))
        .thenReturn(Mono.just(List.of()));
    StepVerifier.create(cache.permissionsForUser(11L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(List.of("1", "2")))
        .thenReturn(Mono.just(List.of("1")));
    StepVerifier.create(cache.permissionsForUser(11L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();

    when(values.multiGet(anyList())).thenReturn(Mono.just(List.of("1", "2")));
    when(values.get(anyString())).thenReturn(Mono.just("null"));
    StepVerifier.create(cache.permissionsForUser(11L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();

    when(values.multiGet(anyList()))
        .thenReturn(Mono.just(List.of()))
        .thenReturn(Mono.just(List.of("1", "2")));
    StepVerifier.create(cache.permissionsForUser(11L, "rbac"))
        .expectNext(List.of())
        .verifyComplete();
  }
}
