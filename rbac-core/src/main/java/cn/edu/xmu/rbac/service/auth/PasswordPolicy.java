package cn.edu.xmu.rbac.service.auth;

import cn.edu.xmu.rbac.core.crypto.BcryptHashes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import java.nio.charset.StandardCharsets;

/** 密码字节长度和 BCrypt 前缀的共享校验. */
public final class PasswordPolicy {
  /** BCrypt 最短字节数. */
  public static final int MIN_BYTES = 8;

  /** BCrypt 最长字节数，超过会被静默截断. */
  public static final int MAX_BYTES = 72;

  /** 隐藏工具类构造入口. */
  private PasswordPolicy() {}

  /**
   * 要求密码为 UTF-8 编码的 8 至 72 字节.
   *
   * @param password 原始密码
   * @throws BusinessException 长度不在允许范围
   */
  public static void requireValid(String password) {
    int length = password == null ? 0 : password.getBytes(StandardCharsets.UTF_8).length;
    if (length < MIN_BYTES || length > MAX_BYTES) {
      throw new BusinessException(400, "INVALID_PASSWORD_LENGTH", "密码长度必须为 8 至 72 字节");
    }
  }

  /**
   * 只接受 BCrypt 的 2a、2b、2y 前缀和标准 60 字符格式.
   *
   * @param hash 数据库中的哈希
   * @return 可交给 BCrypt 校验时为 true
   */
  public static boolean isSupportedHash(String hash) {
    return BcryptHashes.isSupported(hash);
  }
}
