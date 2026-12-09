package cn.edu.xmu.rbac.service.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class AuthzRequestCacheTest {
  private final AuthzRequestCache cache = new AuthzRequestCache();

  @Test
  void storesCopiesAndClearsValues() {
    assertNull(cache.get("perm:1:rbac"));
    List<String> value = new ArrayList<>(List.of("a"));
    cache.put("perm:1:rbac", value);
    value.add("b");

    assertEquals(List.of("a"), cache.get("perm:1:rbac"));
    cache.clear();
    assertNull(cache.get("perm:1:rbac"));
  }
}
