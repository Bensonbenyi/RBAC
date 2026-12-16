package cn.edu.xmu.rbac.core.crypto;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;

/** 从 file: 或 classpath: 位置读取 Base64 密钥，并在启动阶段校验长度. */
public final class CryptoKeyLoader {
  private static final String FILE_PREFIX = "file:";
  private static final String CLASSPATH_PREFIX = "classpath:";

  /** 隐藏工具类构造入口. */
  private CryptoKeyLoader() {}

  /**
   * 读取并校验 256 位 AES 密钥.
   *
   * @param location 密钥位置，支持 file: 和 classpath: 前缀
   * @return 32 字节密钥
   */
  public static byte[] loadAes(String location) {
    byte[] key = read(location, "APP_AES_KEY");
    if (key.length != AesGcmCipher.KEY_BYTES) {
      throw invalid("APP_AES_KEY", null);
    }
    return key;
  }

  /**
   * 读取并校验至少 256 位的 HMAC 密钥.
   *
   * @param location 密钥位置，支持 file: 和 classpath: 前缀
   * @return 至少 32 字节的密钥
   */
  public static byte[] loadHmac(String location) {
    byte[] key = read(location, "APP_HMAC_KEY");
    if (key.length < HmacSigner.MIN_KEY_BYTES) {
      throw invalid("APP_HMAC_KEY", null);
    }
    return key;
  }

  /**
   * 读取文本并做严格 Base64 解码.
   *
   * @param location 密钥位置
   * @param label 仅用于错误日志的配置名
   * @return Base64 解码后的密钥字节
   */
  private static byte[] read(String location, String label) {
    try {
      if (location == null || location.isBlank()) {
        throw new IOException("密钥位置为空");
      }
      byte[] raw;
      if (location.startsWith(CLASSPATH_PREFIX)) {
        String resource = location.substring(CLASSPATH_PREFIX.length());
        try (InputStream input =
            CryptoKeyLoader.class.getClassLoader().getResourceAsStream(resource)) {
          if (input == null) {
            throw new IOException("类路径密钥不存在");
          }
          raw = input.readAllBytes();
        }
      } else {
        String path =
            location.startsWith(FILE_PREFIX) ? location.substring(FILE_PREFIX.length()) : location;
        raw = Files.readAllBytes(Path.of(path));
      }
      return Base64.getDecoder().decode(new String(raw, StandardCharsets.US_ASCII).trim());
    } catch (IOException | IllegalArgumentException e) {
      throw invalid(label, e);
    }
  }

  /**
   * 创建不包含密钥内容的配置错误.
   *
   * @param label 配置名
   * @param cause 读取或解码失败原因
   * @return 启动阶段使用的非法状态
   */
  private static IllegalStateException invalid(String label, Throwable cause) {
    return new IllegalStateException("CRYPTO_KEY_INVALID: " + label + " 缺失、格式错误或长度不足", cause);
  }
}
