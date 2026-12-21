package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = {"app.backend-strategy=structured", "app.cache.authz-ttl=1s"})
class StructuredCacheTtlContractTest extends ContractFixture {
  @Test
  void cachedValuesExpireAfterConfiguredTtlAndReloadOnNextRead() throws Exception {
    expect(200, "GET", IDENTITY_ME, null, token);
    String key = redis.keys("rbac:cache:v1:perm:*").iterator().next();
    assertTrue(redis.hasKey(key));

    Thread.sleep(1_500);

    assertFalse(redis.hasKey(key));
    expect(200, "GET", IDENTITY_ME, null, token);
    assertFalse(redis.keys("rbac:cache:v1:perm:*").isEmpty());
  }
}
