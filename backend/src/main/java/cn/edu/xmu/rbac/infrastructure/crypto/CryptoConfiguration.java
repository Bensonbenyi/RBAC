package cn.edu.xmu.rbac.infrastructure.crypto;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.CryptoKeyLoader;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 从外部密钥位置装配 AES、HMAC 和 BCrypt 组件. */
@Configuration
public class CryptoConfiguration {
  /**
   * 建立 256 位 AES-GCM 编码器.
   *
   * @param location 密钥位置，来自环境变量或 Secret
   * @return AES-GCM 编码器
   */
  @Bean
  AesGcmCipher aesGcmCipher(@Value("${app.crypto.aes-key}") String location) {
    return new AesGcmCipher(CryptoKeyLoader.loadAes(location));
  }

  /**
   * 建立 HMAC-SHA256 签名器.
   *
   * @param location 密钥位置，来自环境变量或 Secret
   * @return HMAC 签名器
   */
  @Bean
  HmacSigner hmacSigner(@Value("${app.crypto.hmac-key}") String location) {
    return new HmacSigner(CryptoKeyLoader.loadHmac(location));
  }

  /**
   * 建立密码哈希编码器，强度可配置.
   *
   * @param strength BCrypt 强度
   * @return 密码编码器
   */
  @Bean
  PasswordEncoder passwordEncoder(@Value("${app.security.bcrypt-strength:10}") int strength) {
    return new BCryptPasswordEncoder(strength);
  }
}
