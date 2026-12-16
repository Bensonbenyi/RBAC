package cn.edu.xmu.rbac.full.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditDocument;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditSanitizer;
import cn.edu.xmu.rbac.full.persistence.Rows.ConstraintRow;
import cn.edu.xmu.rbac.full.persistence.Rows.EffectiveRolePermissionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.RolePermissionLinkRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRow;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.Data;
import io.r2dbc.spi.Row;
import io.r2dbc.spi.RowMetadata;
import java.lang.reflect.Method;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.r2dbc.core.DatabaseClient.GenericExecuteSpec;
import org.springframework.r2dbc.core.RowsFetchSpec;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class PersistenceComponentsTest {
  @Test
  void rowsHelpersHandleAllColumnTypesAndMappers() {
    Row row = mock(Row.class);
    when(row.get("nullCol")).thenReturn(null);
    when(row.get("numberCol")).thenReturn(5);
    when(row.get("stringCol")).thenReturn("7");
    assertNull(Rows.number(row, "nullCol"));
    assertEquals(5L, Rows.number(row, "numberCol"));
    assertEquals(7L, Rows.number(row, "stringCol"));
    when(row.get("bool")).thenReturn(Boolean.TRUE);
    when(row.get("num")).thenReturn(0);
    when(row.get("numTrue")).thenReturn(2);
    when(row.get("strZero")).thenReturn("0");
    when(row.get("strFalse")).thenReturn("false");
    when(row.get("strTrue")).thenReturn("true");
    when(row.get("nullFlag")).thenReturn(null);
    assertTrue(Rows.flag(row, "bool"));
    assertFalse(Rows.flag(row, "num"));
    assertTrue(Rows.flag(row, "numTrue"));
    assertFalse(Rows.flag(row, "strZero"));
    assertFalse(Rows.flag(row, "strFalse"));
    assertTrue(Rows.flag(row, "strTrue"));
    assertFalse(Rows.flag(row, "nullFlag"));
    when(row.get(0)).thenReturn(9);
    assertEquals(9L, Rows.lastInsertId(row));
    when(row.get(0)).thenReturn("10");
    assertEquals(10L, Rows.lastInsertId(row));

    when(row.get(eq("permission_id"), eq(Long.class))).thenReturn(null);
    when(row.get(eq("system_id"), eq(Long.class))).thenReturn(2L);
    when(row.get(eq("code"), eq(String.class))).thenReturn("CR");
    when(row.get(eq("name"), eq(String.class))).thenReturn("审核");
    when(row.get(eq("hmac"), eq(String.class))).thenReturn("h");
    when(row.get(eq("permission_id"))).thenReturn(3);
    when(row.get(eq("system_id"))).thenReturn(2);
    when(row.get(eq("role_id"))).thenReturn(1);
    when(row.get("permission_id", Long.class)).thenReturn(3L);
    when(row.get("system_id", Long.class)).thenReturn(2L);
    RowMetadata meta = mock(RowMetadata.class);
    RolePermissionLinkRow link = Rows.rolePermissionLinkMapper().apply(row, meta);
    assertEquals(3L, link.permissionId());
    EffectiveRolePermissionRow effective = Rows.effectiveRolePermissionMapper().apply(row, meta);
    assertEquals(1L, effective.roleId());
    assertEquals(3L, effective.permissionId());
    RolePermissionLinkRow link2 = new RolePermissionLinkRow(3L, "h", 2L, "CR", "审核");
    assertEquals(link2, link);
    assertEquals(effective, Rows.effectiveRolePermissionMapper().apply(row, meta));
  }

  @Test
  void dataGuardVerifiesAndReportsIntegrityFailures() {
    byte[] aes = new byte[32];
    byte[] hmac = new byte[32];
    for (int i = 0; i < 32; i++) {
      aes[i] = (byte) i;
      hmac[i] = (byte) (i + 1);
    }
    var cipher = new AesGcmCipher(aes);
    var signer = new HmacSigner(hmac);
    var audit = mock(ReactiveAuditRecorder.class);
    when(audit.record(any())).thenReturn(Mono.empty());
    var guard = new ReactiveDataGuard(cipher, signer, audit);
    String hash = "$2a$10$" + "a".repeat(53);
    String name = cipher.encrypt("张老师");
    String phone = cipher.encrypt("13800000000");
    String userHmac = signer.signUser(1L, "u", "张老师", "13800000000", 2L, hash);
    UserRow valid = new UserRow(1L, "u", name, phone, hash, userHmac, 2L);
    StepVerifier.create(guard.verifyUser(valid))
        .expectNextMatches(user -> user.name().equals("张老师"))
        .verifyComplete();
    StepVerifier.create(guard.verifyCredential(valid))
        .expectNextMatches(cred -> cred.passwordHash().equals(hash))
        .verifyComplete();

    UserRow badCipher = new UserRow(1L, "u", "v1:bad", phone, hash, userHmac, 2L);
    StepVerifier.create(guard.verifyUser(badCipher)).expectError(DataIntegrityException.class).verify();
    StepVerifier.create(guard.verifyCredential(badCipher)).expectError(DataIntegrityException.class).verify();
    UserRow badHmac = new UserRow(1L, "u", name, phone, hash, "bad", 2L);
    StepVerifier.create(guard.verifyUser(badHmac)).expectError(DataIntegrityException.class).verify();
    StepVerifier.create(guard.verifyCredential(badHmac)).expectError(DataIntegrityException.class).verify();
    UserRow unsupportedHash = new UserRow(1L, "u", name, phone, "not-bcrypt", "bad", 2L);
    StepVerifier.create(guard.verifyCredential(unsupportedHash)).expectNextCount(1).verifyComplete();

    StepVerifier.create(guard.verifyUserRole(1L, 2L, signer.signUserRole(1L, 2L))).verifyComplete();
    StepVerifier.create(guard.verifyUserRole(1L, 2L, "bad")).expectError(DataIntegrityException.class).verify();
    StepVerifier.create(guard.verifyUserRoleLink(1L, new Rows.UserRoleLinkRow(2L, signer.signUserRole(1L, 2L), "r", 2L)))
        .verifyComplete();
    StepVerifier.create(guard.verifyRolePermission(1L, 2L, signer.signRolePermission(1L, 2L))).verifyComplete();
    StepVerifier.create(guard.verifyRolePermission(1L, 2L, "bad")).expectError(DataIntegrityException.class).verify();
    assertEquals(signer.signUser(1L, "u", "张老师", "13800000000", 2L, hash),
        guard.signUser(new Data.User(1L, "u", "张老师", "13800000000", 2L), hash));
    assertEquals(signer.signUserRole(1L, 2L), guard.signUserRole(1L, 2L));
    assertEquals(signer.signRolePermission(1L, 2L), guard.signRolePermission(1L, 2L));

    when(audit.record(any())).thenReturn(Mono.error(new IllegalStateException("audit down")));
    StepVerifier.create(guard.verifyUser(badHmac)).expectError(DataIntegrityException.class).verify();
  }

  @Test
  void auditRepositoryBuildsAllQueryBranches() {
    ReactiveMongoTemplate mongo = mock(ReactiveMongoTemplate.class);
    var repository = new AuditReactiveRepository(mongo);
    when(mongo.count(any(Query.class), eq(ReactiveAuditDocument.class))).thenReturn(Mono.just(1L));
    ReactiveAuditDocument doc = new ReactiveAuditDocument("id", Instant.EPOCH, "LOGIN_SUCCESS", "SUCCESS",
        1L, "admin", 2L, "rbac", 2L, "login", "USER", "1", null, null, null, "req", "trace", "ip", 1L);
    when(mongo.find(any(Query.class), eq(ReactiveAuditDocument.class))).thenReturn(Flux.just(doc));
    Filter full = new Filter(Instant.EPOCH, Instant.now(), "LOGIN_SUCCESS", "SUCCESS", "admin", "USER", "1", 2L);
    assertEquals(1L, repository.count(full).block());
    List<Entry> entries = repository.find(full, 0, 10).collectList().block();
    assertEquals(1, entries.size());
    assertEquals("id", entries.get(0).id());
    Filter numericActor = new Filter(null, null, " ", null, "123", null, null, null);
    repository.count(numericActor).block();
    Filter empty = new Filter(null, null, null, null, null, null, null, null);
    repository.count(empty).block();
    repository.find(empty, 0, 10).collectList().block();
  }

  @Test
  void constraintRepositoryParsesParametersAndHandlesBadJson() throws Exception {
    DatabaseClient db = mock(DatabaseClient.class);
    var repository = new ConstraintR2dbcRepository(db);
    Method data = ConstraintR2dbcRepository.class.getDeclaredMethod("data", ConstraintRow.class);
    data.setAccessible(true);
    ConstraintRow nullParams = new ConstraintRow(1L, "k", "n", "CARDINALITY", "USER_ROLE", "GLOBAL", null, null, true, null);
    Data.Constraint constraint = (Data.Constraint) data.invoke(repository, nullParams);
    assertEquals(Map.of(), constraint.parameters());
    ConstraintRow validParams = new ConstraintRow(1L, "k", "n", "CARDINALITY", "USER_ROLE", "GLOBAL", null,
        "{\"max\":1}", true, null);
    Data.Constraint parsed = (Data.Constraint) data.invoke(repository, validParams);
    assertEquals(1, ((Number) parsed.parameters().get("max")).intValue());
    ConstraintRow badParams = new ConstraintRow(1L, "k", "n", "CARDINALITY", "USER_ROLE", "GLOBAL", null,
        "not-json", true, null);
    Exception error = assertThrows(Exception.class, () -> data.invoke(repository, badParams));
    assertTrue(error.getCause() instanceof IllegalStateException);
  }

  @Test
  void constraintRepositoryKeyExistsMapsCount() {
    DatabaseClient db = mock(DatabaseClient.class);
    GenericExecuteSpec spec = mock(GenericExecuteSpec.class);
    when(db.sql(anyString())).thenReturn(spec);
    when(spec.bind(anyString(), any())).thenReturn(spec);
    Row row = mock(Row.class);
    when(row.get("total")).thenReturn(1L);
    RowMetadata meta = mock(RowMetadata.class);
    @SuppressWarnings("unchecked")
    RowsFetchSpec<Object> fetch = mock(RowsFetchSpec.class);
    java.util.concurrent.atomic.AtomicReference<java.util.function.BiFunction<Row, RowMetadata, ?>> mapperRef =
        new java.util.concurrent.atomic.AtomicReference<>();
    when(spec.map(any(java.util.function.BiFunction.class))).thenAnswer(invocation -> {
      mapperRef.set(invocation.getArgument(0));
      return fetch;
    });
    when(fetch.one()).thenAnswer(invocation -> Mono.just(mapperRef.get().apply(row, meta)));
    var repository = new ConstraintR2dbcRepository(db);
    assertEquals(true, repository.keyExists("k").block());
  }

  @Test
  void authorizationRepositoryCoversUnusedQueriesAndEmptySystemList() {
    DatabaseClient db = mock(DatabaseClient.class);
    @SuppressWarnings("unchecked")
    GenericExecuteSpec spec = mock(GenericExecuteSpec.class);
    @SuppressWarnings("unchecked")
    RowsFetchSpec<Object> fetch = mock(RowsFetchSpec.class);
    when(db.sql(anyString())).thenReturn(spec);
    when(spec.bind(anyString(), any())).thenReturn(spec);
    when(spec.map(any(java.util.function.BiFunction.class))).thenReturn(fetch);
    when(fetch.one()).thenReturn(Mono.empty());
    var repository = new AuthorizationR2dbcRepository(db);
    StepVerifier.create(repository.findPermission(1L)).verifyComplete();
    assertEquals(Map.of(), repository.permissionSystems(List.of()).block());
  }

  @Test
  void schemaValidatorChecksTablesColumnsAndStops() {
    schemaCount(10L, "11", true);
    schemaCount("10", "11", true);
    schemaCount(10L, "11", false);
    assertThrows(IllegalStateException.class, () -> schemaCount(9L, "11", true));
    assertThrows(IllegalStateException.class, () -> schemaCount(null, "11", true));
    assertThrows(IllegalStateException.class, () -> schemaCount(10L, 10L, true));
    assertThrows(IllegalStateException.class, () -> schemaCount(10L, null, true));
  }

  @SuppressWarnings({"unchecked", "rawtypes"})
  private int schemaCount(Object tables, Object columns, boolean schedule) {
    DatabaseClient db = mock(DatabaseClient.class);
    GenericExecuteSpec spec = mock(GenericExecuteSpec.class);
    Object[] values = {tables, columns};
    int[] index = {0};
    when(db.sql(anyString())).thenReturn(spec);
    when(spec.map(any(java.util.function.BiFunction.class)))
        .thenAnswer(invocation -> {
          var mapper = (java.util.function.BiFunction) invocation.getArgument(0);
          Object value = values[index[0]++];
          RowsFetchSpec<Object> fetch = mock(RowsFetchSpec.class);
          if (value == null) {
            when(fetch.one()).thenReturn(Mono.empty());
          } else {
            Row row = mock(Row.class);
            when(row.get("total")).thenReturn(value);
            Object mapped = mapper.apply(row, mock(RowMetadata.class));
            when(fetch.one()).thenReturn(Mono.just(mapped));
          }
          return fetch;
        });
    var validator = new cn.edu.xmu.rbac.full.config.SchemaValidator(db);
    if (schedule) {
      validator.start();
      assertTrue(validator.isRunning());
      assertEquals(Integer.MIN_VALUE + 2, validator.getPhase());
    }
    validator.stop();
    assertFalse(validator.isRunning());
    return 0;
  }
}
