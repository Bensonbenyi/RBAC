package cn.edu.xmu.rbac.core.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** AES-256-GCM 字符串加密，存储格式为 v1: + Base64(IV ‖ 密文 ‖ Tag). */
public final class AesGcmCipher {
  /** 256 位密钥字节数. */
  public static final int KEY_BYTES = 32;

  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final String PREFIX = "v1:";
  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private final SecretKeySpec key;
  private final String transformation;
  private final SecureRandom random = new SecureRandom();

  /**
   * 校验密钥长度并建立 AES 密钥.
   *
   * @param key 32 字节 AES 密钥
   */
  public AesGcmCipher(byte[] key) {
    this(key, TRANSFORMATION);
  }

  /**
   * 供单元测试替换算法名以覆盖加密失败路径.
   *
   * @param key 32 字节 AES 密钥
   * @param transformation JCE 算法名
   */
  AesGcmCipher(byte[] key, String transformation) {
    if (key == null || key.length != KEY_BYTES) {
      throw new IllegalArgumentException("AES 密钥必须为 256 位");
    }
    this.key = new SecretKeySpec(key, "AES");
    this.transformation = transformation;
  }

  /**
   * 使用随机 IV 加密明文.
   *
   * @param plaintext 待加密明文；null 原样返回
   * @return 带 v1: 前缀的 Base64 密文
   */
  public String encrypt(String plaintext) {
    if (plaintext == null) {
      return null;
    }
    byte[] iv = new byte[IV_BYTES];
    random.nextBytes(iv);
    try {
      Cipher cipher = Cipher.getInstance(transformation);
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      byte[] sealed = cipher.doFinal(plaintext.getBytes(StandardCharsets.UTF_8));
      byte[] payload = new byte[iv.length + sealed.length];
      System.arraycopy(iv, 0, payload, 0, iv.length);
      System.arraycopy(sealed, 0, payload, iv.length, sealed.length);
      return PREFIX + Base64.getEncoder().encodeToString(payload);
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("AES-GCM 加密失败", e);
    }
  }

  /**
   * 解密 v1: 密文；无前缀的历史明文原样返回.
   *
   * @param stored 数据库中的密文或历史明文
   * @return 解密后的明文
   * @throws DataIntegrityException 密文被篡改、密钥错误或格式非法
   */
  public String decrypt(String stored) {
    if (stored == null) {
      return null;
    }
    if (!isEncrypted(stored)) {
      return stored;
    }
    try {
      byte[] payload = Base64.getDecoder().decode(stored.substring(PREFIX.length()));
      if (payload.length <= IV_BYTES) {
        throw new IllegalArgumentException("密文长度不足");
      }
      Cipher cipher = Cipher.getInstance(transformation);
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, payload, 0, IV_BYTES));
      byte[] plaintext = cipher.doFinal(payload, IV_BYTES, payload.length - IV_BYTES);
      return new String(plaintext, StandardCharsets.UTF_8);
    } catch (GeneralSecurityException | IllegalArgumentException e) {
      throw new DataIntegrityException("AES-GCM 数据完整性校验失败", e);
    }
  }

  /**
   * 判断存储值是否带当前版本前缀.
   *
   * @param value 数据库中的存储值
   * @return 带 v1: 前缀时为 true
   */
  public boolean isEncrypted(String value) {
    return value != null && value.startsWith(PREFIX);
  }
}
