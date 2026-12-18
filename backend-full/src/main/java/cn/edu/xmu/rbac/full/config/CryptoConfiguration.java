package cn.edu.xmu.rbac.full.config;

import cn.edu.xmu.rbac.core.constraint.CardinalityParameterParser;
import cn.edu.xmu.rbac.core.constraint.CoexistenceParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.MutualExclusionParameterParser;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.CryptoKeyLoader;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.service.constraint.CardinalityConstraint;
import cn.edu.xmu.rbac.service.constraint.CoexistenceConstraint;
import cn.edu.xmu.rbac.service.constraint.MutualExclusionConstraint;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/** 外部密钥装配 AES、HMAC、BCrypt 和共享约束注册表. */
@Configuration
public class CryptoConfiguration {
  /**
   * 建立 256 位 AES-GCM 编解码器.
   *
   * @param location 密钥位置
   * @return AES-GCM 编解码器
   */
  @Bean
  AesGcmCipher aesGcmCipher(@Value("${app.crypto.aes-key}") String location) {
    return new AesGcmCipher(CryptoKeyLoader.loadAes(location));
  }

  /**
   * 建立 HMAC-SHA256 签名器.
   *
   * @param location 密钥位置
   * @return HMAC 签名器
   */
  @Bean
  HmacSigner hmacSigner(@Value("${app.crypto.hmac-key}") String location) {
    return new HmacSigner(CryptoKeyLoader.loadHmac(location));
  }

  /**
   * 建立密码哈希编码器.
   *
   * @param strength BCrypt 强度
   * @return 密码编码器
   */
  @Bean
  PasswordEncoder passwordEncoder(@Value("${app.security.bcrypt-strength:10}") int strength) {
    return new BCryptPasswordEncoder(strength);
  }

  /**
   * 建立约束求值策略注册表.
   *
   * @param implementations 容器中的全部约束策略
   * @return 约束求值策略注册表
   */
  @Bean
  ConstraintRegistry constraintRegistry(List<RelationConstraint> implementations) {
    return new ConstraintRegistry(implementations);
  }

  /**
   * 建立约束参数解析器注册表.
   *
   * @param implementations 容器中的全部参数解析器
   * @return 参数解析器注册表
   */
  @Bean
  ConstraintParameterRegistry constraintParameterRegistry(
      List<ConstraintParameterParser> implementations) {
    return new ConstraintParameterRegistry(implementations);
  }

  /**
   * 注册基数约束求值器.
   *
   * @return 基数约束实现
   */
  @Bean
  RelationConstraint cardinalityConstraint() {
    return new CardinalityConstraint();
  }

  /**
   * 注册互斥约束求值器.
   *
   * @return 互斥约束实现
   */
  @Bean
  RelationConstraint mutualExclusionConstraint() {
    return new MutualExclusionConstraint();
  }

  /**
   * 注册共现约束求值器.
   *
   * @return 共现约束实现
   */
  @Bean
  RelationConstraint coexistenceConstraint() {
    return new CoexistenceConstraint();
  }

  /**
   * 注册基数约束参数解析器.
   *
   * @return 基数约束参数解析器
   */
  @Bean
  ConstraintParameterParser cardinalityParameterParser() {
    return new CardinalityParameterParser();
  }

  /**
   * 注册互斥约束参数解析器.
   *
   * @return 互斥约束参数解析器
   */
  @Bean
  ConstraintParameterParser mutualExclusionParameterParser() {
    return new MutualExclusionParameterParser();
  }

  /**
   * 注册共现约束参数解析器.
   *
   * @return 共现约束参数解析器
   */
  @Bean
  ConstraintParameterParser coexistenceParameterParser() {
    return new CoexistenceParameterParser();
  }
}
