package cn.edu.xmu.rbac.api.support;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import cn.edu.xmu.rbac.infrastructure.crypto.CryptoBackfill;
import org.junit.jupiter.api.Test;

class TestSupportControllerTest {
  private final CryptoBackfill backfill = mock(CryptoBackfill.class);

  @Test
  void runsIdempotentBackfill() {
    new TestSupportController(backfill).backfill();

    verify(backfill).run();
  }
}
