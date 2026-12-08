package cn.edu.xmu.rbac.core.crypto;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** 对“版本 + 领域 + 带字节长度的字段”做 HMAC-SHA256，输出 64 位小写十六进制. */
public final class HmacSigner {
  /** HMAC 密钥最少字节数. */
  public static final int MIN_KEY_BYTES = 32;

  private static final String ALGORITHM = "HmacSHA256";
  private final SecretKeySpec key;
  private final String algorithm;

  /**
   * 校验密钥长度并建立 HMAC 密钥.
   *
   * @param key 至少 32 字节的 HMAC 密钥
   */
  public HmacSigner(byte[] key) {
    this(key, ALGORITHM);
  }

  /**
   * 供单元测试替换算法名以覆盖签名失败路径.
   *
   * @param key 至少 32 字节的 HMAC 密钥
   * @param algorithm JCE 算法名
   */
  HmacSigner(byte[] key, String algorithm) {
    if (key == null || key.length < MIN_KEY_BYTES) {
      throw new IllegalArgumentException("HMAC 密钥至少需要 256 位");
    }
    this.key = new SecretKeySpec(key, ALGORITHM);
    this.algorithm = algorithm;
  }

  /**
   * 用户签名覆盖编号、账号、解密后的姓名、解密后的电话、部门和密码哈希.
   *
   * @param id 用户编号
   * @param username 唯一登录账号
   * @param name 解密后的姓名
   * @param phone 解密后的手机号
   * @param departmentId 所属部门编号
   * @param passwordHash BCrypt 哈希；空密码时为 null
   * @return 64 位小写十六进制签名
   */
  public String signUser(
      Long id, String username, String name, String phone, Long departmentId, String passwordHash) {
    return sign(
        "user",
        "id",
        id,
        "username",
        username,
        "name",
        name,
        "phone",
        phone,
        "departmentId",
        departmentId,
        "passwordHash",
        passwordHash);
  }

  /**
   * 用户角色关系签名覆盖用户编号和角色编号.
   *
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   * @return 64 位小写十六进制签名
   */
  public String signUserRole(Long userId, Long roleId) {
    return sign("user-role", "userId", userId, "roleId", roleId);
  }

  /**
   * 角色权限关系签名覆盖角色编号和权限编号.
   *
   * @param roleId 角色的唯一编号
   * @param permissionId 权限的唯一编号
   * @return 64 位小写十六进制签名
   */
  public String signRolePermission(Long roleId, Long permissionId) {
    return sign("role-permission", "roleId", roleId, "permissionId", permissionId);
  }

  /**
   * 以常量时间比较签名；任一值为空视为不匹配.
   *
   * @param expected 重新计算的签名
   * @param actual 数据库中的签名
   * @return 签名一致时为 true
   */
  public boolean matches(String expected, String actual) {
    return expected != null
        && actual != null
        && MessageDigest.isEqual(
            expected.getBytes(StandardCharsets.US_ASCII),
            actual.getBytes(StandardCharsets.US_ASCII));
  }

  /**
   * 编码版本、领域和字段；值前写 UTF-8 字节长度，避免拼接歧义.
   *
   * @param domain 签名领域
   * @param pairs 字段名和字段值交替出现
   * @return 64 位小写十六进制签名
   */
  private String sign(String domain, Object... pairs) {
    StringBuilder canonical = new StringBuilder("v1|").append(domain);
    for (int index = 0; index < pairs.length; index += 2) {
      String name = (String) pairs[index];
      String value = String.valueOf(pairs[index + 1]);
      int length = value.getBytes(StandardCharsets.UTF_8).length;
      canonical.append('|').append(name).append('=').append(length).append(':').append(value);
    }
    try {
      Mac mac = Mac.getInstance(algorithm);
      mac.init(key);
      return HexFormat.of()
          .formatHex(mac.doFinal(canonical.toString().getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException e) {
      throw new IllegalStateException("HMAC-SHA256 签名失败", e);
    }
  }
}
