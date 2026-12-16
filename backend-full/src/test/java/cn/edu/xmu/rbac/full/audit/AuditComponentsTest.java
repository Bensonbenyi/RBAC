package cn.edu.xmu.rbac.full.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import java.net.InetSocketAddress;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.ReactiveIndexOperations;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import reactor.util.context.Context;

class AuditComponentsTest {
  private static AuditEvent event(String type, String outcome) {
    return AuditEvent.builder()
        .event(type, outcome)
        .actor(1L, "admin", 2L)
        .targetSystem("rbac")
        .scope(2L)
        .action("login")
        .target("USER", "1")
        .build();
  }

  @Test
  void requestContextReadsHeadersAndGeneratesMissingIds() {
    var exchange =
        MockServerWebExchange.from(
            MockServerHttpRequest.get("/")
                .header("X-Request-Id", "req-1")
                .header("X-Trace-Id", "trace-1")
                .header("X-Forwarded-For", " 10.0.0.1, 10.0.0.2")
                .remoteAddress(new InetSocketAddress("127.0.0.1", 1234)));
    var info = ReactiveAuditRequestContext.from(exchange);
    assertEquals("req-1", info.requestId());
    assertEquals("trace-1", info.traceId());
    assertEquals("10.0.0.1", info.clientIp());

    var generated =
        ReactiveAuditRequestContext.from(
            MockServerWebExchange.from(MockServerHttpRequest.get("/").remoteAddress(
                new InetSocketAddress("127.0.0.1", 1234))));
    assertNotNull(generated.requestId());
    assertEquals(generated.requestId(), generated.traceId());
    assertEquals("127.0.0.1", generated.clientIp());

    var blank =
        ReactiveAuditRequestContext.from(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/")
                    .header("X-Request-Id", " ")
                    .header("X-Trace-Id", " ")
                    .header("X-Forwarded-For", " ")));
    assertNotNull(blank.requestId());
    assertNull(blank.clientIp());

    var noRemote =
        ReactiveAuditRequestContext.from(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/").remoteAddress(null)));
    assertNull(noRemote.clientIp());
    var unresolved =
        ReactiveAuditRequestContext.from(
            MockServerWebExchange.from(
                MockServerHttpRequest.get("/")
                    .remoteAddress(InetSocketAddress.createUnresolved("host", 80))));
    assertNull(unresolved.clientIp());

    var generatedInfo = ReactiveAuditRequestContext.generated();
    assertNotNull(generatedInfo.requestId());
    assertEquals(generatedInfo.requestId(), generatedInfo.traceId());
    assertNull(generatedInfo.clientIp());

    var info2 = new ReactiveAuditRequestContext.RequestInfo("r", "t", "ip");
    Context context = ReactiveAuditRequestContext.with(Context.empty(), info2);
    StepVerifier.create(ReactiveAuditRequestContext.current().contextWrite(context))
        .expectNext(info2)
        .verifyComplete();
    StepVerifier.create(ReactiveAuditRequestContext.current())
        .expectNextMatches(value -> value.requestId() != null && value.clientIp() == null)
        .verifyComplete();
  }

  @Test
  void sanitizerValidatesVocabularyAndSanitizesFields() {
    var sanitizer = new ReactiveAuditSanitizer();
    var request = new ReactiveAuditRequestContext.RequestInfo("req", "trace", "1.2.3.4");
    for (String[] invalid :
        new String[][] {
          {null, "SUCCESS"},
          {AuditEventTypes.LOGIN_SUCCESS, null},
          {"UNKNOWN", "SUCCESS"},
          {AuditEventTypes.LOGIN_SUCCESS, "UNKNOWN"}
        }) {
      BusinessException error =
          assertThrows(
              BusinessException.class,
              () -> sanitizer.document(event(invalid[0], invalid[1]), request));
      assertEquals("AUDIT_WRITE_REJECTED", error.code());
    }

    Map<Object, Object> nested = new LinkedHashMap<>();
    nested.put("roleId", 5L);
    nested.put(7, "dropped");
    nested.put("memberIds", Arrays.asList("13800000000", null, 1, true));
    nested.put("scopeRef", "138-0000-0000");
    nested.put("ifMemberId", "eyJhbGciOiJIUzI1NiJ9.long-token-value");
    nested.put("constraintName", "x".repeat(1500));
    nested.put("roleName", new Object() {
      @Override
      public String toString() {
        return "custom";
      }
    });
    nested.put("permissionCode", null);
    Map<String, Object> before = new LinkedHashMap<>();
    before.put("roleId", 5L);
    before.put("unknown", "drop");
    before.put("parameters", nested);
    AuditEvent full =
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
            .actor(1L, "13800000000", 2L)
            .targetSystem("eyJhbGciOiJIUzI1NiJ9.target-system-value")
            .scope(2L)
            .action("a".repeat(300))
            .target("USER", "1".repeat(1200))
            .reason("R".repeat(150))
            .changes(before, null)
            .duration(5L)
            .build();
    ReactiveAuditDocument document = sanitizer.document(full, request);
    assertEquals("138****0000", document.actorUsername());
    assertEquals("[REDACTED]", document.targetSystem());
    assertEquals(200, document.action().length());
    assertEquals(1000, document.targetId().length());
    assertEquals(100, document.reasonCode().length());
    @SuppressWarnings("unchecked")
    Map<String, Object> sanitized = (Map<String, Object>) document.before().get("parameters");
    assertEquals(5L, sanitized.get("roleId"));
    assertFalse(sanitized.containsKey("7"));
    assertEquals("138****0000", ((List<?>) sanitized.get("memberIds")).get(0));
    assertNull(((List<?>) sanitized.get("memberIds")).get(1));
    assertEquals("138****0000", sanitized.get("scopeRef"));
    assertEquals("[REDACTED]", sanitized.get("ifMemberId"));
    assertEquals(1000, ((String) sanitized.get("constraintName")).length());
    assertEquals("custom", sanitized.get("roleName"));
    assertNull(sanitized.get("permissionCode"));
    assertFalse(document.before().containsKey("unknown"));
    assertNull(document.after());
    assertEquals("req", document.requestId());
    assertEquals("trace", document.traceId());
    assertEquals("1.2.3.4", document.clientIp());
    assertEquals(128, sanitizer.document(
            AuditEvent.builder()
                .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
                .actor(1L, "u".repeat(300), 2L)
                .build(),
            new ReactiveAuditRequestContext.RequestInfo("r".repeat(300), "t".repeat(300), "c".repeat(300)))
        .actorUsername().length());
    assertEquals(128, sanitizer.document(event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS), new ReactiveAuditRequestContext.RequestInfo("r".repeat(300), "t".repeat(300), "c".repeat(300))).requestId().length());
    assertNull(sanitizer.document(event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS),
        new ReactiveAuditRequestContext.RequestInfo("r", "t", null)).clientIp());
    assertEquals("+8613800000000".length() - 11 + 11, "+86 13800000000".replaceAll("[\\s-]", "").length());
    assertEquals("+86138****0000", sanitizer.document(
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
            .actor(1L, "+86 13800000000", 2L)
            .build(),
        request).actorUsername());
    assertEquals("plain", sanitizer.document(
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
            .actor(1L, "plain", 2L)
            .build(),
        request).actorUsername());
    assertEquals("eyJshort", sanitizer.document(
        AuditEvent.builder()
            .event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS)
            .actor(1L, "eyJshort", 2L)
            .build(),
        request).actorUsername());
  }

  @Test
  void recorderWritesDocumentAndMapsFailures() {
    var mongo = mock(ReactiveMongoTemplate.class);
    var sanitizer = new ReactiveAuditSanitizer();
    var recorder = new ReactiveAuditRecorder(mongo, sanitizer);
    var auditEvent = event(AuditEventTypes.LOGIN_SUCCESS, AuditEventTypes.SUCCESS);
    when(mongo.insert(any(ReactiveAuditDocument.class))).thenReturn(Mono.just(new ReactiveAuditDocument(null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null, null)));
    StepVerifier.create(recorder.record(auditEvent)).verifyComplete();

    when(mongo.insert(any(ReactiveAuditDocument.class))).thenReturn(Mono.error(new IllegalStateException("down")));
    StepVerifier.create(recorder.record(auditEvent)).expectError(AuditUnavailableException.class).verify();

    var business = new BusinessException(500, "AUDIT_WRITE_REJECTED", "bad");
    when(mongo.insert(any(ReactiveAuditDocument.class))).thenReturn(Mono.error(business));
    StepVerifier.create(recorder.record(auditEvent)).expectErrorMatches(error -> error == business).verify();

    var rejectingSanitizer = mock(ReactiveAuditSanitizer.class);
    when(rejectingSanitizer.document(any(), any())).thenThrow(new BusinessException(500, "AUDIT_WRITE_REJECTED", "bad"));
    var rejecting = new ReactiveAuditRecorder(mongo, rejectingSanitizer);
    StepVerifier.create(rejecting.record(auditEvent))
        .expectErrorSatisfies(error -> assertEquals("AUDIT_WRITE_REJECTED", ((BusinessException) error).code()))
        .verify();
  }

  @Test
  void indexInitializerEnsuresIndexesAndRetriesWhenPending() {
    var mongo = mock(ReactiveMongoTemplate.class);
    ReactiveIndexOperations ops = mock(ReactiveIndexOperations.class);
    when(mongo.indexOps(ReactiveAuditDocument.class)).thenReturn(ops);
    when(ops.ensureIndex(any(Index.class))).thenReturn(Mono.just("idx"));
    var initializer = new ReactiveAuditIndexInitializer(mongo, new Index().on("occurredAt", org.springframework.data.domain.Sort.Direction.DESC));
    StepVerifier.create(initializer.ensureIndexes()).verifyComplete();
    assertEquals(0, initializer.getPhase());
    assertFalse(initializer.isRunning());
    initializer.start();
    assertTrue(initializer.isRunning());
    initializer.retryWhenPending();
    initializer.stop();
    assertFalse(initializer.isRunning());
    initializer.retryWhenPending();

    when(ops.ensureIndex(any(Index.class))).thenReturn(Mono.error(new IllegalStateException("pending")));
    StepVerifier.create(initializer.ensureIndexes()).verifyComplete();

    when(ops.ensureIndex(any(Index.class))).thenReturn(Mono.error(new IllegalStateException("pending")));
    var pending = new ReactiveAuditIndexInitializer(mongo, new Index().on("occurredAt", org.springframework.data.domain.Sort.Direction.DESC));
    pending.start();
    pending.retryWhenPending();
    verify(ops, timeout(2000).atLeastOnce()).ensureIndex(any(Index.class));
    pending.stop();
  }
}
