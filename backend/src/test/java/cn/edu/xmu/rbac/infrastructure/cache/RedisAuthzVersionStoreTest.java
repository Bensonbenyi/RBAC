package cn.edu.xmu.rbac.infrastructure.cache;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuthzVersionStore.Version;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

@ExtendWith(MockitoExtension.class)
class RedisAuthzVersionStoreTest {
  @Mock private StringRedisTemplate redis;
  @Mock private ValueOperations<String, String> values;
  private RedisAuthzVersionStore store;

  @BeforeEach
  void setUp() {
    org.mockito.Mockito.lenient().when(redis.opsForValue()).thenReturn(values);
    store = new RedisAuthzVersionStore(redis);
  }

  @Test
  void readsBothVersionsWithoutInitializingPresentKeys() {
    when(values.multiGet(anyList())).thenReturn(List.of("7", "11"));

    assertEquals(new Version(7, 11), store.read(3L));
    verify(values, never()).setIfAbsent(any(), any());
  }

  @Test
  void initializesMissingUserVersionWithSetNxAndRereads() {
    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList(null, "11"))
        .thenReturn(List.of("0", "11"));

    assertEquals(new Version(0, 11), store.read(3L));
    verify(values).setIfAbsent(RedisAuthzVersionStore.USER_VERSION_PREFIX + "3", "0");
    verify(values, never()).setIfAbsent(RedisAuthzVersionStore.CATALOG_VERSION_KEY, "0");
  }

  @Test
  void initializesMissingCatalogVersionWithSetNxAndRereads() {
    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList("7", null))
        .thenReturn(List.of("7", "0"));

    assertEquals(new Version(7, 0), store.read(3L));
    verify(values).setIfAbsent(RedisAuthzVersionStore.CATALOG_VERSION_KEY, "0");
  }

  @Test
  void initializesBothMissingVersions() {
    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList(null, null))
        .thenReturn(List.of("0", "0"));

    assertEquals(new Version(0, 0), store.read(3L));
    verify(values).setIfAbsent(RedisAuthzVersionStore.USER_VERSION_PREFIX + "3", "0");
    verify(values).setIfAbsent(RedisAuthzVersionStore.CATALOG_VERSION_KEY, "0");
  }

  @Test
  void rejectsNullAndStillMissingReads() {
    when(values.multiGet(anyList())).thenReturn(null);
    assertThrows(IllegalStateException.class, () -> store.read(3L));

    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList(null, null))
        .thenReturn(null);
    assertThrows(IllegalStateException.class, () -> store.read(4L));

    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList(null, null))
        .thenReturn(java.util.Arrays.asList(null, null));
    assertThrows(IllegalStateException.class, () -> store.read(5L));

    when(values.multiGet(anyList()))
        .thenReturn(java.util.Arrays.asList("7", null))
        .thenReturn(java.util.Arrays.asList("7", null));
    assertThrows(IllegalStateException.class, () -> store.read(6L));
  }

  @Test
  void rejectsNonNumericVersion() {
    when(values.multiGet(anyList())).thenReturn(List.of("x", "1"));
    assertThrows(NumberFormatException.class, () -> store.read(3L));
  }

  @Test
  void incrementsUserAndCatalogKeys() {
    store.bumpUser(9L);
    store.bumpCatalog();

    verify(values).increment(RedisAuthzVersionStore.USER_VERSION_PREFIX + "9");
    verify(values).increment(RedisAuthzVersionStore.CATALOG_VERSION_KEY);
  }

  @Test
  void pingAcceptsPongAndRejectsAnythingElse() {
    when(redis.execute(org.mockito.ArgumentMatchers.<RedisCallback<String>>any()))
        .thenReturn("PONG");
    store.ping();

    when(redis.execute(org.mockito.ArgumentMatchers.<RedisCallback<String>>any()))
        .thenReturn("pong");
    store.ping();

    when(redis.execute(org.mockito.ArgumentMatchers.<RedisCallback<String>>any())).thenReturn("NO");
    assertThrows(IllegalStateException.class, store::ping);

    when(redis.execute(org.mockito.ArgumentMatchers.<RedisCallback<String>>any())).thenReturn(null);
    assertThrows(IllegalStateException.class, store::ping);
  }
}
