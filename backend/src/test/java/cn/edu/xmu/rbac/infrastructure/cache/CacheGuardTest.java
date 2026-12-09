package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class CacheGuardTest {
  private final AuthzCacheProperties properties =
      new AuthzCacheProperties(
          Duration.ofSeconds(60),
          Duration.ofSeconds(1),
          Duration.ofSeconds(5),
          Duration.ofSeconds(1));
  private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
  private final AtomicLong clock = new AtomicLong();
  private final CacheGuard guard = new CacheGuard(properties, metrics, clock::get);

  @Test
  void opensForBypassWindowAndReopensOnRepeatedFailure() {
    assertFalse(guard.isOpen());
    assertFalse(guard.bypassing());
    assertFalse(guard.probeDue());
    assertEquals(0.0, metrics.get("rbac.cache.bypass.active").gauge().value());

    guard.open(new IllegalStateException("down"));
    assertTrue(guard.isOpen());
    assertTrue(guard.bypassing());
    assertFalse(guard.probeDue());
    assertEquals(1.0, metrics.get("rbac.cache.bypass.active").gauge().value());

    clock.addAndGet(Duration.ofSeconds(2).toNanos());
    assertTrue(guard.isOpen());
    assertTrue(guard.bypassing());
    assertTrue(guard.probeDue());

    guard.open(new IllegalStateException("still down"));
    assertTrue(guard.bypassing());
    assertFalse(guard.probeDue());
  }

  @Test
  void closesOnlyAfterRecoveryAndLogsWriteFailures() {
    guard.close();
    guard.open(new IllegalStateException("down"));
    guard.close();
    assertFalse(guard.isOpen());
    assertFalse(guard.bypassing());
    assertFalse(guard.probeDue());
    guard.close();

    guard.warn(new IllegalStateException("write failed"));
    assertEquals(1.0, metrics.get("rbac.cache.write.error").counter().count());
  }
}
