package cn.edu.xmu.rbac.infrastructure.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class AuditSanitizerTest {
  private final AuditSanitizer sanitizer = new AuditSanitizer();
  private final AuditRequestContext.RequestInfo request =
      new AuditRequestContext.RequestInfo("request-1", "trace-1", "10.0.0.1");

  @Test
  void keepsOnlyWhitelistedFieldsAndMasksSensitiveValues() {
    Map<String, Object> before = new LinkedHashMap<>();
    before.put("roleIds", List.of(1L, 2L));
    before.put("roleName", "13800000000");
    before.put("phone", "13800000000");
    before.put("scopeRef", null);
    before.put("parameters", Map.of("measure", "ROLES_PER_USER", "memberIds", List.of(3L), 1, "x"));
    before.put("max", 10);
    Map<String, Object> after = new LinkedHashMap<>();
    after.put("permissionCode", "eyJhbGciOiJSUzI1NiJ9.payload.signature");
    after.put("scopeRef", "eyJshort");
    after.put("enabled", true);
    after.put("roleName", null);
    after.put("scopeType", "GLOBAL");
    after.put("extra", "dropped");
    AuditEvent event =
        AuditEvent.builder()
            .event(AuditEventTypes.USER_ROLE_ASSIGNED, AuditEventTypes.SUCCESS)
            .actor(7L, "u".repeat(200), 9L)
            .targetSystem("rbac")
            .scope(9L)
            .action("a".repeat(300))
            .target("USER_ROLE", "t".repeat(1200))
            .changes(before, after)
            .reason("r".repeat(200))
            .duration(12L)
            .build();

    AuditLogDocument document = sanitizer.document(event, request);

    assertEquals(List.of(1L, 2L), document.before().get("roleIds"));
    assertEquals("138****0000", document.before().get("roleName"));
    assertFalse(document.before().containsKey("phone"));
    assertTrue(document.before().containsKey("scopeRef"));
    assertNull(document.before().get("scopeRef"));
    assertEquals(
        Map.of("measure", "ROLES_PER_USER", "memberIds", List.of(3L)),
        document.before().get("parameters"));
    assertEquals(10, document.before().get("max"));
    assertEquals("[REDACTED]", document.after().get("permissionCode"));
    assertEquals(true, document.after().get("enabled"));
    assertNull(document.after().get("roleName"));
    assertEquals("GLOBAL", document.after().get("scopeType"));
    assertEquals("eyJshort", document.after().get("scopeRef"));
    assertFalse(document.after().containsKey("extra"));
    assertEquals(128, document.actorUsername().length());
    assertEquals(200, document.action().length());
    assertEquals(1000, document.targetId().length());
    assertEquals(100, document.reasonCode().length());
    assertEquals("request-1", document.requestId());
    assertEquals("trace-1", document.traceId());
    assertEquals("10.0.0.1", document.clientIp());
    assertEquals(12L, document.durationMs());
    assertEquals(9L, document.scopeDepartmentId());
  }

  @Test
  void masksTopLevelPhonesAndTokens() {
    AuditLogDocument document =
        sanitizer.document(
            AuditEvent.builder()
                .event(AuditEventTypes.LOGIN_FAILURE, AuditEventTypes.DENY)
                .actor(1L, "+86 138-0000-0000", 2L)
                .targetSystem("eyJhbGciOiJSUzI1NiJ9.payload.signature")
                .target("SESSION", "13800000000")
                .reason("13800000000")
                .build(),
            request);

    assertEquals("+86138****0000", document.actorUsername());
    assertEquals("[REDACTED]", document.targetSystem());
    assertEquals("138****0000", document.targetId());
    assertEquals("138****0000", document.reasonCode());
  }

  @Test
  void acceptsEventsWithoutChangesAndRejectsUnknownVocabulary() {
    AuditLogDocument document =
        sanitizer.document(
            AuditEvent.builder()
                .event(AuditEventTypes.LOGOUT, AuditEventTypes.SUCCESS)
                .targetSystem("rbac")
                .build(),
            request);
    assertNull(document.before());
    assertNull(document.after());
    assertNull(document.reasonCode());
    assertEquals(500L, rejected("UNKNOWN", AuditEventTypes.SUCCESS));
    assertEquals(500L, rejected(AuditEventTypes.LOGOUT, "UNKNOWN"));
    assertEquals(500L, rejected(AuditEventTypes.LOGOUT, null));
    assertEquals(500L, rejected(null, null));
  }

  @Test
  void convertsNonPrimitiveValuesWithWhitelistedKeys() {
    AuditLogDocument document =
        sanitizer.document(
            AuditEvent.builder()
                .event(AuditEventTypes.CONSTRAINT_CREATED, AuditEventTypes.SUCCESS)
                .changes(Map.of("enabled", new CustomValue()), null)
                .build(),
            request);
    assertEquals("custom", document.before().get("enabled"));
  }

  private long rejected(String type, String outcome) {
    BusinessException error =
        assertThrows(
            BusinessException.class,
            () -> sanitizer.document(AuditEvent.builder().event(type, outcome).build(), request));
    assertEquals("AUDIT_WRITE_REJECTED", error.code());
    return error.status();
  }

  private static final class CustomValue {
    @Override
    public String toString() {
      return "custom";
    }
  }
}
