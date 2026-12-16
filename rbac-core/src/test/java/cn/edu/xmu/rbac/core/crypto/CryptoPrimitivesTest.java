package cn.edu.xmu.rbac.core.crypto;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class CryptoPrimitivesTest {
  @TempDir Path temp;

  private static byte[] key(int length) {
    byte[] value = new byte[length];
    new SecureRandom().nextBytes(value);
    return value;
  }

  @Test
  void aesRoundTripsAndUsesRandomIv() {
    AesGcmCipher cipher = new AesGcmCipher(key(32));
    for (int size : new int[] {1, 100, 200}) {
      String plaintext = "a".repeat(size);
      String encrypted = cipher.encrypt(plaintext);
      assertEquals(plaintext, cipher.decrypt(encrypted));
      assertTrue(cipher.isEncrypted(encrypted));
    }
    String first = cipher.encrypt("same");
    String second = cipher.encrypt("same");
    assertNotEquals(first, second);
    assertFalse(cipher.isEncrypted("plain"));
    assertFalse(cipher.isEncrypted(null));
  }

  @Test
  void aesHandlesLegacyPlaintextAndEmptyValues() {
    AesGcmCipher cipher = new AesGcmCipher(key(32));
    assertNull(cipher.encrypt(null));
    assertNull(cipher.decrypt(null));
    assertEquals("", cipher.decrypt(""));
    assertEquals("legacy", cipher.decrypt("legacy"));
    String empty = cipher.encrypt("");
    assertEquals("", cipher.decrypt(empty));
  }

  @Test
  void aesRejectsTamperingWrongKeyAndMalformedValues() {
    AesGcmCipher cipher = new AesGcmCipher(key(32));
    String encrypted = cipher.encrypt("secret");
    int index = 8;
    char replacement = encrypted.charAt(index) == 'A' ? 'B' : 'A';
    String tampered = encrypted.substring(0, index) + replacement + encrypted.substring(index + 1);
    assertThrows(DataIntegrityException.class, () -> cipher.decrypt(tampered));
    AesGcmCipher other = new AesGcmCipher(key(32));
    assertThrows(DataIntegrityException.class, () -> other.decrypt(encrypted));
    assertThrows(DataIntegrityException.class, () -> cipher.decrypt("v1:AAAA"));
    assertThrows(DataIntegrityException.class, () -> cipher.decrypt("v1:%%%"));
  }

  @Test
  void aesRejectsInvalidKeysAndReportsEncryptionFailure() {
    assertThrows(IllegalArgumentException.class, () -> new AesGcmCipher(null));
    assertThrows(IllegalArgumentException.class, () -> new AesGcmCipher(key(31)));
    AesGcmCipher broken = new AesGcmCipher(key(32), "not-a-cipher");
    assertThrows(IllegalStateException.class, () -> broken.encrypt("value"));
  }

  @Test
  void hmacIsDeterministicAndSeparatesFields() {
    byte[] secret = key(32);
    HmacSigner signer = new HmacSigner(secret);
    String first = signer.signUser(1L, "user", "姓名", "13800000000", 2L, "hash");
    assertEquals(first, signer.signUser(1L, "user", "姓名", "13800000000", 2L, "hash"));
    assertNotEquals(first, signer.signUser(1L, "user", "别名", "13800000000", 2L, "hash"));
    assertNotEquals(signer.signUserRole(1L, 2L), signer.signRolePermission(1L, 2L));
    assertTrue(signer.matches(first, signer.signUser(1L, "user", "姓名", "13800000000", 2L, "hash")));
    assertFalse(signer.matches(first, null));
    assertFalse(signer.matches(null, first));
    assertFalse(
        signer.matches(
            first, new HmacSigner(key(32)).signUser(1L, "user", "姓名", "13800000000", 2L, "hash")));
  }

  @Test
  void hmacLengthPrefixPreventsFieldInjection() {
    HmacSigner signer = new HmacSigner(key(32));
    assertNotEquals(
        signer.signUser(1L, "a|name=1:b", "n", "p", 2L, "h"),
        signer.signUser(1L, "a", "n|b", "p", 2L, "h"));
    assertNotEquals(
        signer.signUser(1L, "a", "n", "p", 2L, "h"), signer.signUser(1L, "a", "n", "p", 2L, "h2"));
  }

  @Test
  void aesCiphertextFitsNameColumnForFourByteCharacters() {
    AesGcmCipher cipher = new AesGcmCipher(key(32));
    String name = "😀".repeat(100);
    String encrypted = cipher.encrypt(name);
    assertTrue(encrypted.length() > 512);
    assertTrue(encrypted.length() < 600);
    assertEquals(name, cipher.decrypt(encrypted));
  }

  @Test
  void hmacRejectsShortKeysAndReportsSigningFailure() {
    assertThrows(IllegalArgumentException.class, () -> new HmacSigner(null));
    assertThrows(IllegalArgumentException.class, () -> new HmacSigner(key(31)));
    HmacSigner broken = new HmacSigner(key(32), "not-a-mac");
    assertThrows(IllegalStateException.class, () -> broken.signUserRole(1L, 2L));
  }

  @Test
  void keyLoaderReadsFileAndClasspathAndRejectsInvalidValues() throws Exception {
    byte[] aes = key(32);
    Path aesFile = temp.resolve("aes.key");
    Files.writeString(aesFile, Base64.getEncoder().encodeToString(aes) + "\n");
    assertArrayEquals(aes, CryptoKeyLoader.loadAes("file:" + aesFile));
    assertArrayEquals(aes, CryptoKeyLoader.loadAes(aesFile.toString()));

    byte[] hmac = key(48);
    Path hmacFile = temp.resolve("hmac.key");
    Files.writeString(hmacFile, Base64.getEncoder().encodeToString(hmac));
    assertArrayEquals(hmac, CryptoKeyLoader.loadHmac("file:" + hmacFile));

    Path shortKey = temp.resolve("short.key");
    Files.writeString(
        shortKey, Base64.getEncoder().encodeToString(key(16)), StandardCharsets.US_ASCII);
    assertThrows(IllegalStateException.class, () -> CryptoKeyLoader.loadAes(shortKey.toString()));
    assertThrows(IllegalStateException.class, () -> CryptoKeyLoader.loadHmac(shortKey.toString()));

    Path invalid = temp.resolve("invalid.key");
    Files.writeString(invalid, "not base64!");
    assertThrows(IllegalStateException.class, () -> CryptoKeyLoader.loadAes(invalid.toString()));
    assertThrows(
        IllegalStateException.class,
        () -> CryptoKeyLoader.loadAes(temp.resolve("missing").toString()));
    assertThrows(IllegalStateException.class, () -> CryptoKeyLoader.loadAes(null));
    assertThrows(IllegalStateException.class, () -> CryptoKeyLoader.loadAes("  "));
    assertThrows(
        IllegalStateException.class, () -> CryptoKeyLoader.loadAes("classpath:missing.key"));
    assertEquals(
        new String(java.util.Base64.getDecoder().decode("AAECAwQFBgcICQoLDA0ODxAREhMUFRYXGBkaGxwdHh8="),
            StandardCharsets.US_ASCII),
        new String(CryptoKeyLoader.loadAes("classpath:keys/aes.key"), StandardCharsets.US_ASCII));
  }

  @Test
  void integrityExceptionIsDetectedInCauseChain() {
    DataIntegrityException direct = new DataIntegrityException("bad");
    assertTrue(DataIntegrityException.isPresent(direct));
    assertTrue(
        DataIntegrityException.isPresent(new RuntimeException(new IllegalStateException(direct))));
    assertFalse(DataIntegrityException.isPresent(new IllegalStateException("other")));
    assertFalse(DataIntegrityException.isPresent(null));
    Throwable deep = new RuntimeException("leaf");
    for (int index = 0; index < 20; index++) {
      deep = new RuntimeException(deep);
    }
    assertFalse(DataIntegrityException.isPresent(deep));
  }

  @Test
  void matchesOnlySupportedBcryptPrefixesAndCosts() {
    assertTrue(BcryptHashes.isSupported("$2a$04$" + "a".repeat(53)));
    assertTrue(BcryptHashes.isSupported("$2b$10$" + "b".repeat(53)));
    assertTrue(BcryptHashes.isSupported("$2y$31$" + "c".repeat(53)));
    assertFalse(BcryptHashes.isSupported(null));
    assertFalse(BcryptHashes.isSupported("$2c$10$" + "a".repeat(53)));
    assertFalse(BcryptHashes.isSupported("$2a$03$" + "a".repeat(53)));
    assertFalse(BcryptHashes.isSupported("$2a$32$" + "a".repeat(53)));
    assertFalse(BcryptHashes.isSupported("$2a$10$short"));
  }
}
