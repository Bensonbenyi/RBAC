package cn.edu.xmu.rbac.full.config;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.full.security.ReactiveBearerFilter;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import java.io.InputStream;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.Resource;
import org.springframework.security.config.annotation.web.reactive.EnableWebFluxSecurity;
import org.springframework.security.config.web.server.SecurityWebFiltersOrder;
import org.springframework.security.config.web.server.ServerHttpSecurity;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusReactiveJwtDecoder;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.security.web.server.SecurityWebFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/** 响应式安全配置：CORS 预检先于 Bearer 校验，身份由自定义过滤器建立. */
@Configuration
@EnableWebFluxSecurity
public class ReactiveSecurityConfiguration {
  /**
   * 载入 RSA 公钥.
   *
   * @param resource PEM 密钥资源
   * @return RSA 公钥
   * @throws Exception 密钥读取失败
   */
  @Bean
  RSAPublicKey publicKey(@Value("${app.jwt.public-key}") Resource resource) throws Exception {
    try (InputStream input = resource.getInputStream()) {
      return RsaKeyConverters.x509().convert(input);
    }
  }

  /**
   * 创建响应式 JWT 解码器.
   *
   * @param key RSA 公钥
   * @param issuer 受信任签发方
   * @return 响应式解码器
   */
  @Bean
  ReactiveJwtDecoder reactiveJwtDecoder(
      RSAPublicKey key, @Value("${app.jwt.issuer}") String issuer) {
    NimbusReactiveJwtDecoder decoder = new NimbusReactiveJwtDecoder(key);
    decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(issuer));
    return decoder;
  }

  /**
   * 创建 JWT 签发器.
   *
   * @param key RSA 公钥
   * @param resource 私钥 PEM 资源
   * @return JWT 签发器
   * @throws Exception 密钥读取失败
   */
  @Bean
  JwtEncoder jwtEncoder(RSAPublicKey key, @Value("${app.jwt.private-key}") Resource resource)
      throws Exception {
    RSAPrivateKey privateKey;
    try (InputStream input = resource.getInputStream()) {
      privateKey = RsaKeyConverters.pkcs8().convert(input);
    }
    com.nimbusds.jose.jwk.RSAKey rsa =
        new com.nimbusds.jose.jwk.RSAKey.Builder(key)
            .privateKey(privateKey)
            .keyID("rbac-v3")
            .build();
    return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsa)));
  }

  /**
   * 配置 CORS 预检和响应式 Bearer 过滤器.
   *
   * @param http Spring Security 响应式配置
   * @param decoder JWT 解码器
   * @param sessions 会话仓储
   * @param users 用户仓储
   * @param guard 解密与验签组件
   * @param cache 授权缓存
   * @param audit 审计记录器
   * @param allowedOrigins 允许跨域访问身份接口的网页来源
   * @return 安全过滤链
   */
  @Bean
  SecurityWebFilterChain securityWebFilterChain(
      ServerHttpSecurity http,
      ReactiveJwtDecoder decoder,
      SessionR2dbcRepository sessions,
      UserR2dbcRepository users,
      ReactiveDataGuard guard,
      ReactiveAuthzCache cache,
      ReactiveAuditRecorder audit,
      @Value("${app.cors.allowed-origins:}") List<String> allowedOrigins) {
    CorsConfiguration identityCors = new CorsConfiguration();
    identityCors.setAllowedOrigins(allowedOrigins);
    identityCors.setAllowedMethods(List.of("GET", "POST", "PUT", "OPTIONS"));
    identityCors.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Target-System"));
    UrlBasedCorsConfigurationSource cors = new UrlBasedCorsConfigurationSource();
    cors.registerCorsConfiguration("/auth/**", identityCors);
    ReactiveBearerFilter bearer =
        new ReactiveBearerFilter(decoder, sessions, users, guard, cache, audit);
    return http.csrf(csrf -> csrf.disable())
        .httpBasic(basic -> basic.disable())
        .formLogin(form -> form.disable())
        .logout(logout -> logout.disable())
        .cors(corsSpec -> corsSpec.configurationSource(cors))
        .authorizeExchange(exchange -> exchange.anyExchange().permitAll())
        .addFilterBefore(bearer, SecurityWebFiltersOrder.AUTHENTICATION)
        .build();
  }
}
