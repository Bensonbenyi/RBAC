package cn.edu.xmu.rbac.full;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditDocument;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.mysql.MySQLContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
abstract class FullTestBase {
  static final MySQLContainer MYSQL = new MySQLContainer("mysql:8.4").withDatabaseName("rbac_test");
  static final MongoDBContainer MONGO = new MongoDBContainer("mongo:8.0");
  static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:7.4-alpine").withExposedPorts(6379);
  static final Path KEYS;
  static final byte[] AES = new byte[32];
  static final byte[] HMAC = new byte[32];

  static {
    try {
      KEYS = Files.createTempDirectory("rbac-full-test-keys");
      var pair = KeyPairGenerator.getInstance("RSA");
      pair.initialize(2048);
      var key = pair.generateKeyPair();
      writeKey("private.pem", "PRIVATE KEY", key.getPrivate().getEncoded());
      writeKey("public.pem", "PUBLIC KEY", key.getPublic().getEncoded());
      SecureRandom random = new SecureRandom();
      random.nextBytes(AES);
      random.nextBytes(HMAC);
      Files.writeString(KEYS.resolve("aes.key"), Base64.getEncoder().encodeToString(AES) + "\n");
      Files.writeString(KEYS.resolve("hmac.key"), Base64.getEncoder().encodeToString(HMAC) + "\n");
      MYSQL.start();
      MONGO.start();
      REDIS.start();
      Flyway.configure()
          .dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
          .locations("classpath:db/migration")
          .load()
          .migrate();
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
    p.add(
        "spring.r2dbc.url",
        () ->
            "r2dbc:mysql://"
                + MYSQL.getHost()
                + ":"
                + MYSQL.getMappedPort(3306)
                + "/"
                + MYSQL.getDatabaseName()
                + "?serverTimezone=Asia/Shanghai&sslMode=DISABLED"
                + "&sessionVariables=transaction_isolation='READ-COMMITTED'");
    p.add("spring.r2dbc.username", MYSQL::getUsername);
    p.add("spring.r2dbc.password", MYSQL::getPassword);
    p.add("spring.mongodb.uri", () -> MONGO.getConnectionString() + "/rbac_test_audit");
    p.add("spring.data.redis.host", REDIS::getHost);
    p.add("spring.data.redis.port", () -> REDIS.getMappedPort(6379));
    p.add("spring.data.redis.timeout", () -> "5s");
    p.add("app.jwt.private-key", () -> KEYS.resolve("private.pem").toUri().toString());
    p.add("app.jwt.public-key", () -> KEYS.resolve("public.pem").toUri().toString());
    p.add("app.crypto.aes-key", () -> "file:" + KEYS.resolve("aes.key"));
    p.add("app.crypto.hmac-key", () -> "file:" + KEYS.resolve("hmac.key"));
    p.add("app.security.bcrypt-strength", () -> "4");
    p.add("app.cors.allowed-origins", () -> "https://course.example.test");
  }

  @LocalServerPort int port;
  @Autowired ReactiveStringRedisTemplate redis;
  @Autowired ReactiveMongoTemplate mongo;
  final JsonMapper json = JsonMapper.builder().build();
  final HttpClient client = HttpClient.newHttpClient();
  String token;

  @BeforeEach
  void resetState() throws Exception {
    seed();
    redis.execute(connection -> connection.serverCommands().flushDb()).then().block();
    mongo.remove(new Query(), ReactiveAuditDocument.class).block();
    token = login("admin", "13800000000", "rbac");
  }

  void seed() throws Exception {
    try (Connection connection =
        DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())) {
      try (Statement statement = connection.createStatement()) {
        statement.execute("SET FOREIGN_KEY_CHECKS=0");
        for (String table :
            List.of(
                "department",
                "app_user",
                "department_role",
                "role",
                "business_system",
                "permission",
                "user_role",
                "role_permission",
                "role_inheritance",
                "login_session",
                "rbac_constraint")) {
          statement.execute("TRUNCATE TABLE `" + table + "`");
        }
        statement.execute("SET FOREIGN_KEY_CHECKS=1");
      }
      String script = readResource("/demo.sql");
      StringBuilder cleaned = new StringBuilder();
      for (String line : script.split("\n")) {
        if (!line.trim().startsWith("--")) {
          cleaned.append(line).append('\n');
        }
      }
      try (Statement statement = connection.createStatement()) {
        for (String sql : cleaned.toString().split(";")) {
          if (!sql.isBlank()) {
            statement.execute(sql);
          }
        }
      }
      backfill(connection);
    }
  }

  void backfill() throws Exception {
    try (Connection connection =
        DriverManager.getConnection(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())) {
      backfill(connection);
    }
  }

  void backfill(Connection connection) throws Exception {
    AesGcmCipher cipher = new AesGcmCipher(AES);
    HmacSigner signer = new HmacSigner(HMAC);
    BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);
    List<Object[]> users = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows =
            statement.executeQuery(
                "SELECT id, username, name, phone, department_id, password_hash FROM app_user")) {
      while (rows.next()) {
        users.add(
            new Object[] {
              rows.getLong("id"),
              rows.getLong("department_id"),
              rows.getString("username"),
              cipher.decrypt(rows.getString("name")),
              cipher.decrypt(rows.getString("phone")),
              rows.getString("password_hash")
            });
      }
    }
    try (PreparedStatement update =
        connection.prepareStatement(
            "UPDATE app_user SET name=?, phone=?, password_hash=?, user_hmac=? WHERE id=?")) {
      for (Object[] user : users) {
        long id = (Long) user[0];
        long dept = (Long) user[1];
        String username = (String) user[2];
        String name = (String) user[3];
        String phone = (String) user[4];
        String hash = (String) user[5];
        if (hash == null || hash.isBlank()) {
          hash = encoder.encode(phone);
        }
        update.setString(1, cipher.encrypt(name));
        update.setString(2, cipher.encrypt(phone));
        update.setString(3, hash);
        update.setString(4, signer.signUser(id, username, name, phone, dept, hash));
        update.setLong(5, id);
        update.addBatch();
      }
      update.executeBatch();
    }
    List<Long[]> userRoles = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery("SELECT user_id, role_id FROM user_role")) {
      while (rows.next()) {
        userRoles.add(new Long[] {rows.getLong(1), rows.getLong(2)});
      }
    }
    try (PreparedStatement update =
        connection.prepareStatement("UPDATE user_role SET hmac=? WHERE user_id=? AND role_id=?")) {
      for (Long[] row : userRoles) {
        update.setString(1, signer.signUserRole(row[0], row[1]));
        update.setLong(2, row[0]);
        update.setLong(3, row[1]);
        update.addBatch();
      }
      update.executeBatch();
    }
    List<Long[]> grants = new ArrayList<>();
    try (Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery("SELECT role_id, permission_id FROM role_permission")) {
      while (rows.next()) {
        grants.add(new Long[] {rows.getLong(1), rows.getLong(2)});
      }
    }
    try (PreparedStatement update =
        connection.prepareStatement(
            "UPDATE role_permission SET hmac=? WHERE role_id=? AND permission_id=?")) {
      for (Long[] row : grants) {
        update.setString(1, signer.signRolePermission(row[0], row[1]));
        update.setLong(2, row[0]);
        update.setLong(3, row[1]);
        update.addBatch();
      }
      update.executeBatch();
    }
  }

  long scalarSql(String sql) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery(sql)) {
      rows.next();
      return rows.getLong(1);
    }
  }

  static String readResource(String path) throws Exception {
    try (InputStream input = FullTestBase.class.getResourceAsStream(path)) {
      if (input == null) {
        throw new IllegalStateException("资源不存在 " + path);
      }
      return new String(input.readAllBytes(), StandardCharsets.UTF_8);
    }
  }

  HttpResponse<String> call(String method, String path, String body, String credential)
      throws Exception {
    return call(method, path, body, credential, null);
  }

  HttpResponse<String> call(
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

  JsonNode expect(int status, String method, String path, String body, String credential) {
    return expect(status, method, path, body, credential, null);
  }

  JsonNode expect(
      int status, String method, String path, String body, String credential, String target) {
    try {
      var response = call(method, path, body, credential, target);
      assertEquals(status, response.statusCode(), response.body());
      return response.body().isBlank() ? json.nullNode() : json.readTree(response.body());
    } catch (Exception e) {
      throw new RuntimeException(e);
    }
  }

  String login(String username, String system) {
    return login(username, "13800000000", system);
  }

  String login(String username, String password, String system) {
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

  long queryLong(String sql) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Statement statement = connection.createStatement();
        ResultSet rows = statement.executeQuery(sql)) {
      rows.next();
      return rows.getLong(1);
    }
  }

  void exec(String sql) throws Exception {
    try (Connection connection =
            DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Statement statement = connection.createStatement()) {
      statement.execute(sql);
    }
  }

  void raw(String sql) throws Exception {
    exec(sql);
    flushCache();
  }

  void flushCache() {
    redis.execute(connection -> connection.serverCommands().flushDb()).then().block();
  }

  long userId(String username) throws Exception {
    return queryLong("select id from app_user where username = '" + username + "'");
  }

  long roleId(String name) throws Exception {
    return queryLong("select id from `role` where name = '" + name + "'");
  }

  long systemId(String key) throws Exception {
    return queryLong("select id from business_system where system_key = '" + key + "'");
  }

  long permissionId(String system, String code) throws Exception {
    return queryLong(
        "select p.id from permission p join business_system s on s.id = p.system_id"
            + " where s.system_key = '"
            + system
            + "' and p.code = '"
            + code
            + "'");
  }

  long departmentId(String name) throws Exception {
    return queryLong("select id from department where name = '" + name + "'");
  }

  long createUser(String username) throws Exception {
    exec(
        "insert into app_user(username, name, phone, department_id)"
            + " select '"
            + username
            + "', '约束用户', '13900000000', id from department where name = '教学部'");
    backfill();
    return userId(username);
  }
}
