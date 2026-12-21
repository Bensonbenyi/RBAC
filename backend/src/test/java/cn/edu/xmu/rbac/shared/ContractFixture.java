package cn.edu.xmu.rbac.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.infrastructure.audit.AuditLogDocument;
import cn.edu.xmu.rbac.infrastructure.crypto.CryptoBackfill;
import cn.edu.xmu.rbac.infrastructure.persistence.adapter.JpaEffectiveAccessStore;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserCryptoJpaRepository;
import cn.edu.xmu.rbac.service.port.EffectiveAccessStore;
import cn.edu.xmu.rbac.service.port.ManagementStore;
import cn.edu.xmu.rbac.service.port.UserUseCase;
import io.micrometer.core.instrument.MeterRegistry;
import jakarta.persistence.EntityManager;
import jakarta.persistence.PersistenceContext;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.util.Base64;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.ClassPathResource;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** 为各功能契约准备 HTTP 服务、数据库和授权测试数据. */
public abstract class ContractFixture {
  protected static final String LOGIN = "/auth/login";
  protected static final String IDENTITY_ME = "/auth/me";
  protected static final String IDENTITY_DEPARTMENTS = "/auth/departments";
  protected static final String IDENTITY_USERS = "/auth/users/";
  protected static final String API_PERMISSIONS = "/auth/api-permissions/";

  protected static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:8.4").withDatabaseName("rbac_test");
  protected static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");
  protected static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
  protected static final Path KEYS;

  static {
    try {
      KEYS = Files.createTempDirectory("rbac-test-keys");
      var pair = KeyPairGenerator.getInstance("RSA");
      pair.initialize(2048);
      var key = pair.generateKeyPair();
      writeKey("private.pem", "PRIVATE KEY", key.getPrivate().getEncoded());
      writeKey("public.pem", "PUBLIC KEY", key.getPublic().getEncoded());
      SecureRandom random = new SecureRandom();
      byte[] aes = new byte[32];
      byte[] hmac = new byte[32];
      random.nextBytes(aes);
      random.nextBytes(hmac);
      Files.writeString(KEYS.resolve("aes.key"), Base64.getEncoder().encodeToString(aes) + "\n");
      Files.writeString(KEYS.resolve("hmac.key"), Base64.getEncoder().encodeToString(hmac) + "\n");
      MYSQL.start();
      MONGO.start();
      REDIS.start();
    } catch (Exception e) {
      throw new ExceptionInInitializerError(e);
    }
  }

  static void writeKey(String name, String type, byte[] bytes) throws Exception {
    Files.writeString(
        KEYS.resolve(name),
        "-----BEGIN "
            + type
            + "-----\n"
            + Base64.getMimeEncoder(64, new byte[] {10}).encodeToString(bytes)
            + "\n-----END "
            + type
            + "-----\n");
  }

  @DynamicPropertySource
  static void configuration(DynamicPropertyRegistry p) {
    p.add("spring.datasource.url", MYSQL::getJdbcUrl);
    p.add("spring.datasource.username", MYSQL::getUsername);
    p.add("spring.datasource.password", MYSQL::getPassword);
    p.add("spring.mongodb.uri", () -> MONGO.getConnectionString() + "/rbac_test_audit");
    p.add("spring.data.redis.host", REDIS::getHost);
    p.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    p.add("app.jwt.private-key", () -> KEYS.resolve("private.pem").toUri().toString());
    p.add("app.jwt.public-key", () -> KEYS.resolve("public.pem").toUri().toString());
    p.add("app.crypto.aes-key", () -> "file:" + KEYS.resolve("aes.key"));
    p.add("app.crypto.hmac-key", () -> "file:" + KEYS.resolve("hmac.key"));
    p.add("app.security.bcrypt-strength", () -> "4");
    p.add("app.cors.allowed-origins", () -> "https://course.example.test");
  }

  @LocalServerPort protected int port;
  @PersistenceContext protected EntityManager entities;
  @Autowired protected PlatformTransactionManager transactions;
  @Autowired protected DataSource dataSource;
  @Autowired protected MongoTemplate mongo;
  @Autowired protected StringRedisTemplate redis;
  @Autowired protected ManagementStore store;
  @Autowired protected UserUseCase users;
  @Autowired protected EffectiveAccessStore effectiveAccess;
  @Autowired protected JpaEffectiveAccessStore rawEffectiveAccess;
  @Autowired protected MeterRegistry meterRegistry;
  @Autowired protected CryptoBackfill backfill;
  @Autowired protected UserCryptoJpaRepository rawUsers;
  @Autowired protected AesGcmCipher cipher;
  @Autowired protected HmacSigner signer;
  protected final JsonMapper json = JsonMapper.builder().build();
  protected final HttpClient client = HttpClient.newHttpClient();
  protected String token;

  @BeforeEach
  protected void seed() {
    reset();
    token = login("admin", "rbac");
  }

  @AfterEach
  void cleanup() {
    reset();
  }

  private void reset() {
    new TransactionTemplate(transactions)
        .executeWithoutResult(
            status -> {
              entities
                  .createQuery("update DepartmentEntity d set d.parentId = null")
                  .executeUpdate();
              for (String entity :
                  new String[] {
                    "RbacConstraintEntity",
                    "LoginSessionEntity",
                    "RoleInheritanceEntity",
                    "DepartmentRoleEntity",
                    "UserRoleEntity",
                    "RolePermissionEntity",
                    "PermissionEntity",
                    "SystemEntity",
                    "UserEntity",
                    "RoleEntity",
                    "DepartmentEntity"
                  }) {
                entities.createQuery("delete from " + entity).executeUpdate();
              }
            });
    new ResourceDatabasePopulator(new ClassPathResource("demo.sql")).execute(dataSource);
    backfill.run();
    mongo.remove(new Query(), AuditLogDocument.class);
    flushCache();
  }

  /** 清除 Redis 中的授权缓存与版本键；直接改库的测试必须调用. */
  protected void flushCache() {
    redis.execute(
        (RedisCallback<Void>)
            connection -> {
              connection.serverCommands().flushDb();
              return null;
            });
  }

  protected HttpResponse<String> call(String method, String path, String body, String credential)
      throws Exception {
    return call(method, path, body, credential, null);
  }

  protected HttpResponse<String> call(
      String method, String path, String body, String credential, String targetSystem)
      throws Exception {
    HttpRequest.Builder builder =
        HttpRequest.newBuilder(URI.create("http://localhost:" + port + path));
    if (targetSystem != null) {
      builder.header("X-Target-System", targetSystem);
    }
    if (credential != null) {
      builder.header("Authorization", "Bearer " + credential);
    }
    builder.header("Content-Type", "application/json");
    builder.method(
        method,
        body == null
            ? HttpRequest.BodyPublishers.noBody()
            : HttpRequest.BodyPublishers.ofString(body));
    return client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
  }

  protected JsonNode expect(
      int status, String method, String path, String body, String credential) {
    try {
      var response = call(method, path, body, credential);
      assertEquals(status, response.statusCode(), response.body());
      return response.body().isBlank() ? json.nullNode() : json.readTree(response.body());
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  protected String login(String username, String system) {
    return login(username, "13800000000", system);
  }

  protected String login(String username, String password, String system) {
    return expect(
            200,
            "POST",
            "/auth/login",
            "{\"username\":\""
                + username
                + "\",\"password\":\""
                + password
                + "\",\"systems\":[\""
                + system
                + "\"]}",
            null)
        .get("accessToken")
        .asText();
  }

  protected long userId(String username) {
    return store.userByUsername(username).id();
  }

  protected long roleId(String name) {
    return entities
        .createQuery("select r.id from RoleEntity r where r.name = :name", Long.class)
        .setParameter("name", name)
        .getSingleResult();
  }

  protected long systemId(String key) {
    return entities
        .createQuery("select s.id from SystemEntity s where s.systemKey = :key", Long.class)
        .setParameter("key", key)
        .getSingleResult();
  }

  protected long permissionId(String system, String code) {
    return entities
        .createQuery(
            "select p.id from PermissionEntity p where p.systemId = :system and p.code = :code",
            Long.class)
        .setParameter("system", systemId(system))
        .setParameter("code", code)
        .getSingleResult();
  }

  protected void insert(String sql) {
    raw(sql);
  }

  protected void raw(String sql) {
    var resource = new ByteArrayResource(sql.getBytes(StandardCharsets.UTF_8));
    var populator = new ResourceDatabasePopulator(resource);
    populator.setSqlScriptEncoding("UTF-8");
    populator.execute(dataSource);
    flushCache();
  }

  protected long departmentId(String name) {
    return entities
        .createQuery("select d.id from DepartmentEntity d where d.name = :name", Long.class)
        .setParameter("name", name)
        .getSingleResult();
  }

  protected void grant(int status, long role, long permission) {
    expect(
        status,
        "POST",
        "/api/roles/" + role + "/permissions",
        "{\"permissionId\":" + permission + "}",
        token);
  }

  protected void inherit(int status, long senior, long junior) {
    expect(
        status,
        "POST",
        "/api/roles/" + senior + "/inherited-roles",
        "{\"juniorId\":" + junior + "}",
        token);
  }
}
