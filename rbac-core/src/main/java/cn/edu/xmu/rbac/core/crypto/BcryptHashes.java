package cn.edu.xmu.rbac.core.crypto;

import java.util.regex.Pattern;

/** 只识别 BCrypt 2a/2b/2y 前缀、合法 cost 和标准 60 字符格式. */
public final class BcryptHashes {
  private static final Pattern HASH =
      Pattern.compile("^\\$2[aby]\\$(0[4-9]|[12]\\d|3[01])\\$[./A-Za-z0-9]{53}$");

  /** 隐藏工具类构造入口. */
  private BcryptHashes() {}

  /**
   * 判断哈希能否安全交给 Spring BCrypt 校验.
   *
   * @param hash 数据库中的哈希
   * @return 前缀、cost 和长度都合法时为 true
   */
  public static boolean isSupported(String hash) {
    return hash != null && HASH.matcher(hash).matches();
  }
}
