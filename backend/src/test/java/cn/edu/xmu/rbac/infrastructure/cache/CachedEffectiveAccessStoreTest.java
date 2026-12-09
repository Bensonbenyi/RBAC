package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.infrastructure.persistence.adapter.JpaEffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore.Version;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.security.AuthzRequestCache;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.support.SimpleValueWrapper;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@ExtendWith(MockitoExtension.class)
class CachedEffectiveAccessStoreTest {
  @Mock private JpaEffectiveAccessStore delegate;
  @Mock private AuthzVersionStore versions;
  @Mock private CacheManager caches;
  @Mock private Cache cache;
  @Mock private CacheGuard guard;
  @Mock private ObjectProvider<AuthzRequestCache> requestCaches;
  @Mock private AuthzRequestCache requestCache;
  private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
  private CachedEffectiveAccessStore store;

  @BeforeEach
  void setUp() {
    InFlightLoads flights =
        new InFlightLoads(
            new AuthzCacheProperties(
                Duration.ofSeconds(60),
                Duration.ofSeconds(30),
                Duration.ofSeconds(5),
                Duration.ofMillis(100)),
            metrics);
    store =
        new CachedEffectiveAccessStore(
            delegate, versions, caches, guard, flights, requestCaches, metrics);
  }

  @AfterEach
  void cleanup() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void delegatesLowFrequencyQueries() {
    when(delegate.reachableRoles(List.of(1L))).thenReturn(Set.of(1L));
    when(delegate.effectiveRolePermissions(1L))
        .thenReturn(List.of(new Data.Permission(1L, 2L, "code", "name")));

    assertEquals(Set.of(1L), store.reachableRoles(List.of(1L)));
    assertEquals(1, store.effectiveRolePermissions(1L).size());
  }

  @Test
  void returnsRequestScopedValueBeforeRedis() {
    inRequest();
    when(requestCaches.getIfAvailable()).thenReturn(requestCache);
    when(requestCache.get("perm:1:rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verifyNoInteractions(versions);
    verify(delegate, never()).permissionsForUser(1L, "rbac");
  }

  @Test
  void bypassesRedisWhenBreakerIsOpen() {
    when(guard.bypassing()).thenReturn(true);
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    assertEquals(1.0, metrics.get("rbac.cache.bypass.count").counter().count());
    verifyNoInteractions(versions);
  }

  @Test
  void returnsCachedValue() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(cache);
    when(cache.get("2:3:1:rbac")).thenReturn(new SimpleValueWrapper(List.of("a")));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    assertEquals(1.0, metrics.get("rbac.cache.permissions.hit").counter().count());
  }

  @Test
  void loadsThroughSingleFlightOnMissAndFillsRequestCache() {
    inRequest();
    when(requestCaches.getIfAvailable()).thenReturn(requestCache);
    when(requestCache.get("perm:1:rbac")).thenReturn(null);
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(cache);
    when(cache.get("2:3:1:rbac")).thenReturn(null);
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a", "b"));

    assertEquals(List.of("a", "b"), store.permissionsForUser(1L, "rbac"));
    verify(cache).put("2:3:1:rbac", List.of("a", "b"));
    verify(requestCache).put("perm:1:rbac", List.of("a", "b"));
    assertEquals(1.0, metrics.get("rbac.cache.permissions.miss").counter().count());
    assertEquals(1.0, metrics.get("rbac.cache.permissions.load").counter().count());
    assertEquals(1L, metrics.get("rbac.cache.load.duration").timer().count());
  }

  @Test
  void rolesUseTheirOwnCacheAndMetrics() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("roles")).thenReturn(cache);
    when(cache.get("2:3:1")).thenReturn(new SimpleValueWrapper(List.of("admin")));

    assertEquals(List.of("admin"), store.rolesForUser(1L));
    assertEquals(1.0, metrics.get("rbac.cache.roles.hit").counter().count());
  }

  @Test
  void rolesRequestCacheHitSkipsRedis() {
    inRequest();
    when(requestCaches.getIfAvailable()).thenReturn(requestCache);
    when(requestCache.get("roles:1")).thenReturn(List.of("admin"));

    assertEquals(List.of("admin"), store.rolesForUser(1L));
    verifyNoInteractions(versions);
  }

  @Test
  void fallsBackWhenVersionReadFails() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenThrow(new IllegalStateException("redis down"));
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(guard).open(any());
    assertEquals(1.0, metrics.get("rbac.cache.permissions.error").counter().count());
    assertEquals(1.0, metrics.get("rbac.cache.permissions.load").counter().count());
  }

  @Test
  void fallsBackWhenVersionIsNull() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(null);
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(guard).open(any());
  }

  @Test
  void fallsBackWhenCacheBeanIsMissing() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(null);
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(guard).open(any());
  }

  @Test
  void fallsBackWhenCacheReadFails() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(cache);
    when(cache.get("2:3:1:rbac")).thenThrow(new IllegalStateException("redis read down"));
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(guard).open(any());
    assertEquals(1.0, metrics.get("rbac.cache.permissions.error").counter().count());
  }

  @Test
  void treatsNullCachedValueAsMiss() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(cache);
    when(cache.get("2:3:1:rbac")).thenReturn(new SimpleValueWrapper(null));
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(cache).put("2:3:1:rbac", List.of("a"));
  }

  @Test
  void cacheWriteFailureDoesNotOpenBreaker() {
    when(guard.bypassing()).thenReturn(false);
    when(versions.read(1L)).thenReturn(new Version(2, 3));
    when(caches.getCache("perm")).thenReturn(cache);
    when(cache.get("2:3:1:rbac")).thenReturn(null);
    when(delegate.permissionsForUser(1L, "rbac")).thenReturn(List.of("a"));
    doThrow(new IllegalStateException("redis write down")).when(cache).put(anyString(), any());

    assertEquals(List.of("a"), store.permissionsForUser(1L, "rbac"));
    verify(guard).warn(any());
    assertEquals(1.0, metrics.get("rbac.cache.permissions.error").counter().count());
  }

  private void inRequest() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
  }
}
