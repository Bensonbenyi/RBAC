package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class InFlightLoadsTest {
  private final SimpleMeterRegistry metrics = new SimpleMeterRegistry();
  private final InFlightLoads flights =
      new InFlightLoads(
          new AuthzCacheProperties(
              Duration.ofSeconds(60),
              Duration.ofSeconds(30),
              Duration.ofSeconds(5),
              Duration.ofMillis(400)),
          metrics);

  @Test
  void leaderResultIsSharedWithWaiter() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    AtomicInteger loads = new AtomicInteger();
    Thread leader =
        new Thread(
            () ->
                flights.load(
                    "k",
                    () -> {
                      loads.incrementAndGet();
                      entered.countDown();
                      await(release);
                      return List.of("a");
                    }));
    leader.start();
    assertTrue(entered.await(1, TimeUnit.SECONDS));
    Thread waiter =
        new Thread(() -> assertEquals(List.of("a"), flights.load("k", () -> List.of("b"))));
    waiter.start();
    Thread.sleep(50);
    release.countDown();
    leader.join(2_000);
    waiter.join(2_000);
    assertEquals(1, loads.get());
    assertEquals(1.0, metrics.counter("rbac.cache.singleflight.wait").count());
  }

  @Test
  void waiterFallsBackAfterTimeout() throws Exception {
    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread leader =
        new Thread(
            () ->
                flights.load(
                    "slow",
                    () -> {
                      entered.countDown();
                      await(release);
                      return List.of("a");
                    }));
    leader.start();
    assertTrue(entered.await(1, TimeUnit.SECONDS));
    assertEquals(List.of("b"), flights.load("slow", () -> List.of("b")));
    assertEquals(1.0, metrics.counter("rbac.cache.singleflight.timeout").count());
    release.countDown();
    leader.join(2_000);
  }

  @Test
  void propagatesLeaderFailuresAndInterrupts() throws Exception {
    assertThrows(
        IllegalStateException.class,
        () ->
            flights.load(
                "bad",
                () -> {
                  throw new IllegalStateException("db down");
                }));

    CountDownLatch entered = new CountDownLatch(1);
    CountDownLatch release = new CountDownLatch(1);
    Thread leader =
        new Thread(
            () ->
                flights.load(
                    "runtime",
                    () -> {
                      entered.countDown();
                      await(release);
                      throw new IllegalStateException("db down");
                    }));
    leader.start();
    assertTrue(entered.await(1, TimeUnit.SECONDS));
    java.util.concurrent.atomic.AtomicReference<Throwable> runtimeFailure =
        new java.util.concurrent.atomic.AtomicReference<>();
    Thread runtimeWaiter =
        new Thread(
            () -> {
              try {
                flights.load("runtime", List::of);
              } catch (Throwable failure) {
                runtimeFailure.set(failure);
              }
            });
    runtimeWaiter.start();
    Thread.sleep(50);
    release.countDown();
    runtimeWaiter.join(2_000);
    leader.join(2_000);
    assertTrue(runtimeFailure.get() instanceof IllegalStateException);
    assertEquals("db down", runtimeFailure.get().getMessage());

    CountDownLatch errorEntered = new CountDownLatch(1);
    CountDownLatch errorRelease = new CountDownLatch(1);
    Thread errorLeader =
        new Thread(
            () ->
                flights.load(
                    "error",
                    () -> {
                      errorEntered.countDown();
                      await(errorRelease);
                      throw new AssertionError("fatal");
                    }));
    errorLeader.start();
    assertTrue(errorEntered.await(1, TimeUnit.SECONDS));
    java.util.concurrent.atomic.AtomicReference<Throwable> errorFailure =
        new java.util.concurrent.atomic.AtomicReference<>();
    Thread errorWaiter =
        new Thread(
            () -> {
              try {
                flights.load("error", List::of);
              } catch (Throwable failure) {
                errorFailure.set(failure);
              }
            });
    errorWaiter.start();
    Thread.sleep(50);
    errorRelease.countDown();
    errorWaiter.join(2_000);
    errorLeader.join(2_000);
    assertTrue(errorFailure.get() instanceof IllegalStateException);
    assertEquals("授权缓存加载失败", errorFailure.get().getMessage());

    CountDownLatch interruptEntered = new CountDownLatch(1);
    CountDownLatch interruptRelease = new CountDownLatch(1);
    Thread interruptLeader =
        new Thread(
            () ->
                flights.load(
                    "interrupt",
                    () -> {
                      interruptEntered.countDown();
                      await(interruptRelease);
                      return List.of("a");
                    }));
    interruptLeader.start();
    assertTrue(interruptEntered.await(1, TimeUnit.SECONDS));
    Thread waiter =
        new Thread(
            () -> {
              Thread.currentThread().interrupt();
              assertThrows(IllegalStateException.class, () -> flights.load("interrupt", List::of));
            });
    waiter.start();
    waiter.join(2_000);
    interruptRelease.countDown();
    interruptLeader.join(2_000);
  }

  @Test
  void successfulLoadWithoutContentionDoesNotCountAsWait() {
    assertEquals(List.of("a"), flights.load("solo", () -> List.of("a")));
    assertNull(metrics.find("rbac.cache.singleflight.wait").counter());
  }

  private static void await(CountDownLatch latch) {
    try {
      latch.await(5, TimeUnit.SECONDS);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }
}
