package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import cn.edu.xmu.rbac.service.port.CacheUnavailableException;
import cn.edu.xmu.rbac.service.security.AuthzRequestCache;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@ExtendWith(MockitoExtension.class)
class TransactionalAuthzInvalidatorTest {
  @Mock private AuthzVersionStore versions;
  @Mock private CacheGuard guard;
  @Mock private ObjectProvider<AuthzRequestCache> requestCaches;
  @Mock private AuthzRequestCache requestCache;
  private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();

  private TransactionalAuthzInvalidator invalidator() {
    return new TransactionalAuthzInvalidator(versions, guard, requestCaches, metrics);
  }

  @AfterEach
  void cleanup() {
    RequestContextHolder.resetRequestAttributes();
    if (TransactionSynchronizationManager.isSynchronizationActive()) {
      TransactionSynchronizationManager.clearSynchronization();
    }
    Thread.interrupted();
  }

  @Test
  void requireWritablePingsWithoutClosingBreaker() {
    invalidator().requireWritable();

    verify(versions).ping();
    verify(guard, never()).close();
  }

  @Test
  void requireWritableFailsWith503AndOpensBreaker() {
    doAnswer(
            invocation -> {
              throw new IllegalStateException("redis down");
            })
        .when(versions)
        .ping();
    var invalidator = invalidator();

    CacheUnavailableException error =
        assertThrows(CacheUnavailableException.class, invalidator::requireWritable);
    assertEquals(503, error.status());
    assertEquals("CACHE_UNAVAILABLE", error.code());
    verify(guard).open(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void requireWritableKeepsExistingBreakerWindow() {
    when(guard.isOpen()).thenReturn(true);
    doAnswer(
            invocation -> {
              throw new IllegalStateException("redis down");
            })
        .when(versions)
        .ping();

    assertThrows(CacheUnavailableException.class, invalidator()::requireWritable);

    verify(guard, never()).open(org.mockito.ArgumentMatchers.any());
  }

  @Test
  void appliesUserAndCatalogImmediatelyWithoutTransaction() {
    invalidator().afterUserChange(3L);
    invalidator().afterCatalogChange();

    verify(versions).bumpUser(3L);
    verify(versions).bumpCatalog();
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.user").count());
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.catalog").count());
  }

  @Test
  void defersInvalidationUntilAfterCommit() {
    TransactionSynchronizationManager.initSynchronization();
    var invalidator = invalidator();

    invalidator.afterUserChange(3L);
    verifyNoInteractions(versions);

    for (TransactionSynchronization synchronization :
        TransactionSynchronizationManager.getSynchronizations()) {
      synchronization.afterCommit();
    }
    verify(versions).bumpUser(3L);
  }

  @Test
  void retriesThreeTimesThenOpensBreaker() {
    doAnswer(
            invocation -> {
              throw new IllegalStateException("redis down");
            })
        .when(versions)
        .bumpUser(3L);

    invalidator().applyUser(3L);

    verify(versions, org.mockito.Mockito.times(4)).bumpUser(3L);
    verify(guard).open(org.mockito.ArgumentMatchers.any());
    assertEquals(3.0, metrics.counter("rbac.cache.invalidation.retry").count());
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.failed").count());
    assertEquals(0.0, metrics.counter("rbac.cache.invalidation.user").count());
  }

  @Test
  void stopsRetryingWhenInterrupted() {
    doAnswer(
            invocation -> {
              Thread.currentThread().interrupt();
              throw new IllegalStateException("redis down");
            })
        .when(versions)
        .bumpUser(3L);

    invalidator().applyUser(3L);

    verify(versions, org.mockito.Mockito.times(1)).bumpUser(3L);
    verify(guard).open(org.mockito.ArgumentMatchers.any());
    assertEquals(0.0, metrics.counter("rbac.cache.invalidation.retry").count());
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.failed").count());
    assertTrue(Thread.interrupted());
  }

  @Test
  void successfulInvalidationDoesNotCloseBreaker() {
    invalidator().applyUser(3L);
    invalidator().applyCatalog();

    verify(versions).bumpUser(3L);
    verify(versions).bumpCatalog();
    verify(guard, never()).close();
  }

  @Test
  void recoverBumpsCatalogAndClosesBreaker() {
    assertTrue(invalidator().recover());

    verify(versions).bumpCatalog();
    verify(guard).close();
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.catalog").count());
  }

  @Test
  void recoverKeepsBreakerOpenWhenBumpFails() {
    when(guard.isOpen()).thenReturn(true);
    doAnswer(
            invocation -> {
              throw new IllegalStateException("redis down");
            })
        .when(versions)
        .bumpCatalog();

    assertFalse(invalidator().recover());

    verify(versions, org.mockito.Mockito.times(4)).bumpCatalog();
    verify(guard, never()).close();
    verify(guard, never()).open(org.mockito.ArgumentMatchers.any());
    assertEquals(1.0, metrics.counter("rbac.cache.invalidation.failed").count());
    assertEquals(3.0, metrics.counter("rbac.cache.invalidation.retry").count());
  }

  @Test
  void clearsCurrentRequestCacheAfterInvalidation() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
    when(requestCaches.getIfAvailable()).thenReturn(requestCache);

    invalidator().applyUser(3L);

    verify(requestCache).clear();
  }

  @Test
  void ignoresMissingRequestCache() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest()));
    when(requestCaches.getIfAvailable()).thenReturn(null);

    invalidator().applyCatalog();

    verify(versions).bumpCatalog();
    verify(requestCache, never()).clear();
  }
}
