package cn.edu.xmu.rbac.service.auth;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.service.port.BusinessException;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {
  private static final String VALID = "$2a$10$" + "a".repeat(53);

  @Test
  void enforcesEightToSeventyTwoUtf8Bytes() {
    assertThrows(BusinessException.class, () -> PasswordPolicy.requireValid(null));
    assertThrows(BusinessException.class, () -> PasswordPolicy.requireValid("1234567"));
    assertThrows(BusinessException.class, () -> PasswordPolicy.requireValid("a".repeat(73)));
    assertThrows(BusinessException.class, () -> PasswordPolicy.requireValid("密".repeat(25)));
    assertDoesNotThrow(() -> PasswordPolicy.requireValid("12345678"));
    assertDoesNotThrow(() -> PasswordPolicy.requireValid("a".repeat(72)));
    assertDoesNotThrow(() -> PasswordPolicy.requireValid("密".repeat(24)));
    BusinessException error =
        assertThrows(BusinessException.class, () -> PasswordPolicy.requireValid("short"));
    assertEquals(400, error.status());
    assertEquals("INVALID_PASSWORD_LENGTH", error.code());
  }

  @Test
  void acceptsOnlyBcrypt2a2b2yHashes() {
    assertTrue(PasswordPolicy.isSupportedHash(VALID));
    assertTrue(PasswordPolicy.isSupportedHash("$2b$12$" + "b".repeat(53)));
    assertTrue(PasswordPolicy.isSupportedHash("$2y$04$" + "c".repeat(53)));
    assertTrue(PasswordPolicy.isSupportedHash("$2a$31$" + "d".repeat(53)));
    assertFalse(PasswordPolicy.isSupportedHash(null));
    assertFalse(PasswordPolicy.isSupportedHash("$2c$10$" + "a".repeat(53)));
    assertFalse(PasswordPolicy.isSupportedHash("$2a$99$" + "a".repeat(53)));
    assertFalse(PasswordPolicy.isSupportedHash("$2a$03$" + "a".repeat(53)));
    assertFalse(PasswordPolicy.isSupportedHash("$2a$10$short"));
  }
}
