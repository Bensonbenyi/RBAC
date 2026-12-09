package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import cn.edu.xmu.rbac.service.port.AuthzVersionStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class AuthzCacheLifecycleTest {
  @Mock private AuthzInvalidator invalidator;
  @Mock private AuthzVersionStore versions;
  @Mock private CacheGuard guard;
  private AuthzCacheLifecycle lifecycle;

  @BeforeEach
  void setUp() {
    lifecycle = new AuthzCacheLifecycle(invalidator, versions, guard);
  }

  @Test
  void discardsEverythingBeforeServingTraffic() {
    assertFalse(lifecycle.isRunning());
    assertEquals(1, lifecycle.getPhase());

    lifecycle.start();

    verify(invalidator).applyCatalog();
    assertTrue(lifecycle.isRunning());
  }

  @Test
  void stopsLifecycleState() {
    lifecycle.start();
    lifecycle.stop();

    assertFalse(lifecycle.isRunning());
  }

  @Test
  void skipsProbeUntilBypassWindowExpires() {
    when(guard.probeDue()).thenReturn(false);

    lifecycle.probeWhenOpen();

    verifyNoInteractions(versions);
    verify(invalidator, never()).recover();
  }

  @Test
  void probesAndRecoversWhenDue() {
    when(guard.probeDue()).thenReturn(true);

    lifecycle.probeWhenOpen();

    verify(versions).ping();
    verify(invalidator).recover();
  }

  @Test
  void keepsBreakerOpenWhenProbeFails() {
    when(guard.probeDue()).thenReturn(true);
    doThrow(new IllegalStateException("still down")).when(versions).ping();

    lifecycle.probeWhenOpen();

    verify(invalidator, never()).recover();
  }
}
