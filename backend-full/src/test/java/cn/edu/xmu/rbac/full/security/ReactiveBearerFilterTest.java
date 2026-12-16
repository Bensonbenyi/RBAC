package cn.edu.xmu.rbac.full.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.cache.ReactiveAuthzCache;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.SessionRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRow;
import cn.edu.xmu.rbac.full.persistence.SessionR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.UserR2dbcRepository;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.Data;
import io.r2dbc.spi.R2dbcException;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.ReactiveJwtDecoder;
import org.springframework.web.server.WebFilterChain;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;

class ReactiveBearerFilterTest {
  private final ReactiveJwtDecoder decoder = mock(ReactiveJwtDecoder.class);
  private final SessionR2dbcRepository sessions = mock(SessionR2dbcRepository.class);
  private final UserR2dbcRepository users = mock(UserR2dbcRepository.class);
  private final ReactiveDataGuard guard = mock(ReactiveDataGuard.class);
  private final ReactiveAuthzCache cache = mock(ReactiveAuthzCache.class);
  private final ReactiveAuditRecorder audit = mock(ReactiveAuditRecorder.class);
  private final ReactiveBearerFilter filter =
      new ReactiveBearerFilter(decoder, sessions, users, guard, cache, audit);
  private final Jwt jwt = mock(Jwt.class);
  private final UserRow userRow = new UserRow(1L, "admin", "n", "p", "h", "hmac", 2L);
  private final Data.User user = new Data.User(1L, "admin", "演示管理员", "13800000000", 2L);

  @BeforeEach
  void setUp() {
    when(jwt.getAudience()).thenReturn(List.of("rbac"));
    when(jwt.getId()).thenReturn("sid");
    when(jwt.getSubject()).thenReturn("1");
    when(jwt.getExpiresAt()).thenReturn(Instant.now().plusSeconds(120));
  }

  private MockServerWebExchange exchange(
      org.springframework.mock.http.server.reactive.MockServerHttpRequest.BaseBuilder<?> builder) {
    return MockServerWebExchange.from(builder.build());
  }

  private WebFilterChain chain(AtomicBoolean called) {
    return current -> {
      called.set(true);
      return Mono.empty();
    };
  }

  private void stubValidTokenFlow() {
    when(decoder.decode("token")).thenReturn(Mono.just(jwt));
    when(sessions.findCheck("sid")).thenReturn(Mono.just(new SessionRow("sid", 1L, false, false)));
    when(users.findById(1L)).thenReturn(Mono.just(userRow));
    when(guard.verifyUser(userRow)).thenReturn(Mono.just(user));
    when(audit.record(any())).thenReturn(Mono.empty());
  }

  private void assertFailure(MockServerWebExchange exchange, int status, String code) {
    var response = exchange.getResponse();
    assertEquals(status, response.getStatusCode().value());
    assertTrue(response.getBodyAsString().block().contains("\"code\":\"" + code + "\""));
  }

  @Test
  void openPathsAndPreflightSkipAuthentication() {
    for (String path : List.of("/auth/login", "/actuator/health", "/actuator/health/liveness")) {
      AtomicBoolean called = new AtomicBoolean();
      var exchange = exchange(MockServerHttpRequest.get(path));
      filter.filter(exchange, chain(called)).block();
      assertTrue(called.get(), path);
    }
    var preflight = exchange(MockServerHttpRequest.options("/auth/me")
        .header(HttpHeaders.ORIGIN, "https://course.example.test")
        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"));
    AtomicBoolean preflightCalled = new AtomicBoolean();
    filter.filter(preflight, chain(preflightCalled)).block();
    assertTrue(preflightCalled.get());
  }

  @Test
  void rejectsMalformedPreflightAndHeadersAndInvalidClaims() {
    var optionsNoOrigin = exchange(MockServerHttpRequest.options("/auth/me")
        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"));
    filter.filter(optionsNoOrigin, chain(new AtomicBoolean())).block();
    assertFailure(optionsNoOrigin, 401, "UNAUTHORIZED");

    var optionsNoMethod = exchange(MockServerHttpRequest.options("/auth/me")
        .header(HttpHeaders.ORIGIN, "https://course.example.test"));
    filter.filter(optionsNoMethod, chain(new AtomicBoolean())).block();
    assertFailure(optionsNoMethod, 401, "UNAUTHORIZED");

    var getWithOrigin = exchange(MockServerHttpRequest.get("/auth/me")
        .header(HttpHeaders.ORIGIN, "https://course.example.test")
        .header(HttpHeaders.ACCESS_CONTROL_REQUEST_METHOD, "GET"));
    filter.filter(getWithOrigin, chain(new AtomicBoolean())).block();
    assertFailure(getWithOrigin, 401, "UNAUTHORIZED");

    var noHeader = exchange(MockServerHttpRequest.get("/auth/me"));
    filter.filter(noHeader, chain(new AtomicBoolean())).block();
    assertFailure(noHeader, 401, "UNAUTHORIZED");

    var badScheme = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Basic x"));
    filter.filter(badScheme, chain(new AtomicBoolean())).block();
    assertFailure(badScheme, 401, "UNAUTHORIZED");

    when(decoder.decode("token")).thenReturn(Mono.error(new JwtException("bad")));
    var badToken = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(badToken, chain(new AtomicBoolean())).block();
    assertFailure(badToken, 401, "UNAUTHORIZED");

    when(decoder.decode("token")).thenReturn(Mono.just(jwt));
    when(jwt.getAudience()).thenReturn(List.of());
    var emptyAudience = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(emptyAudience, chain(new AtomicBoolean())).block();
    assertFailure(emptyAudience, 401, "UNAUTHORIZED");

    when(jwt.getAudience()).thenReturn(List.of("rbac"));
    when(jwt.getId()).thenReturn(null);
    var nullId = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(nullId, chain(new AtomicBoolean())).block();
    assertFailure(nullId, 401, "UNAUTHORIZED");

    when(jwt.getId()).thenReturn("sid");
    when(jwt.getExpiresAt()).thenReturn(null);
    var nullExpiry = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(nullExpiry, chain(new AtomicBoolean())).block();
    assertFailure(nullExpiry, 401, "UNAUTHORIZED");
  }

  @Test
  void rejectsMissingOrInvalidSessionAndUser() {
    when(decoder.decode("token")).thenReturn(Mono.just(jwt));
    when(sessions.findCheck("sid")).thenReturn(Mono.empty());
    var missingSession = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(missingSession, chain(new AtomicBoolean())).block();
    assertFailure(missingSession, 401, "UNAUTHORIZED");

    for (SessionRow row : List.of(
        new SessionRow("sid", 1L, true, false),
        new SessionRow("sid", 1L, false, true),
        new SessionRow("sid", 2L, false, false))) {
      when(sessions.findCheck("sid")).thenReturn(Mono.just(row));
      var exchange = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
      filter.filter(exchange, chain(new AtomicBoolean())).block();
      assertFailure(exchange, 401, "UNAUTHORIZED");
    }

    when(sessions.findCheck("sid")).thenReturn(Mono.just(new SessionRow("sid", 1L, false, false)));
    when(users.findById(1L)).thenReturn(Mono.empty());
    var missingUser = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(missingUser, chain(new AtomicBoolean())).block();
    assertFailure(missingUser, 401, "UNAUTHORIZED");
  }

  @Test
  void authorizesTargetSystemLoginAndLogout() {
    stubValidTokenFlow();
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("login")));
    AtomicBoolean called = new AtomicBoolean();
    AtomicReference<Data.Identity> identity = new AtomicReference<>();
    var exchange = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(exchange, current -> {
      called.set(true);
      identity.set(current.getAttribute(ReactiveBearerFilter.IDENTITY_ATTR));
      return Mono.empty();
    }).block();
    assertTrue(called.get());
    assertNotNull(identity.get());
    assertEquals("rbac", identity.get().systemKey());

    when(jwt.getAudience()).thenReturn(List.of("rbac", "course"));
    when(cache.permissionsForUser(1L, "course")).thenReturn(Mono.just(List.of()));
    AtomicBoolean deniedCalled = new AtomicBoolean();
    var denied = exchange(MockServerHttpRequest.get("/auth/me")
        .header("Authorization", "Bearer token").header("X-Target-System", "course"));
    filter.filter(denied, chain(deniedCalled)).block();
    assertTrue(!deniedCalled.get());
    assertFailure(denied, 403, "FORBIDDEN");
    ArgumentCaptor<AuditEvent> event = ArgumentCaptor.forClass(AuditEvent.class);
    verify(audit).record(event.capture());
    assertEquals("LOGIN_NOT_ALLOWED", event.getValue().reasonCode());

    var targetNotAllowed = exchange(MockServerHttpRequest.get("/auth/me")
        .header("Authorization", "Bearer token").header("X-Target-System", "other"));
    filter.filter(targetNotAllowed, chain(new AtomicBoolean())).block();
    assertFailure(targetNotAllowed, 403, "FORBIDDEN");

    AtomicBoolean logoutCalled = new AtomicBoolean();
    var logout = exchange(MockServerHttpRequest.post("/auth/logout").header("Authorization", "Bearer token"));
    filter.filter(logout, chain(logoutCalled)).block();
    assertTrue(logoutCalled.get());

    var getLogout = exchange(MockServerHttpRequest.get("/auth/logout").header("Authorization", "Bearer token"));
    when(cache.permissionsForUser(1L, "rbac")).thenReturn(Mono.just(List.of("login")));
    filter.filter(getLogout, chain(new AtomicBoolean())).block();
    assertEquals(200, getLogout.getResponse().getStatusCode() == null ? 200
        : getLogout.getResponse().getStatusCode().value());
  }

  @Test
  void mapsIntegrityAndStorageAndUnknownFailures() {
    stubValidTokenFlow();
    when(guard.verifyUser(userRow)).thenReturn(Mono.error(new DataIntegrityException("bad")));
    var integrity = exchange(MockServerHttpRequest.get("/api/users").header("Authorization", "Bearer token"));
    filter.filter(integrity, chain(new AtomicBoolean())).block();
    assertFailure(integrity, 500, "DATA_INTEGRITY_VIOLATION");

    when(guard.verifyUser(userRow)).thenReturn(Mono.error(new RuntimeException(new DataIntegrityException("bad"))));
    var wrapped = exchange(MockServerHttpRequest.get("/api/users").header("Authorization", "Bearer token"));
    filter.filter(wrapped, chain(new AtomicBoolean())).block();
    assertFailure(wrapped, 500, "DATA_INTEGRITY_VIOLATION");

    when(sessions.findCheck("sid")).thenReturn(Mono.error(new DataAccessResourceFailureException("down")));
    var storageAuth = exchange(MockServerHttpRequest.get("/auth/me").header("Authorization", "Bearer token"));
    filter.filter(storageAuth, chain(new AtomicBoolean())).block();
    assertFailure(storageAuth, 503, "IDENTITY_SERVICE_UNAVAILABLE");
    var storageApi = exchange(MockServerHttpRequest.get("/api/users").header("Authorization", "Bearer token"));
    filter.filter(storageApi, chain(new AtomicBoolean())).block();
    assertFailure(storageApi, 503, "SERVICE_UNAVAILABLE");

    R2dbcException r2dbc = mock(R2dbcException.class);
    when(sessions.findCheck("sid")).thenReturn(Mono.error(r2dbc));
    var r2dbcApi = exchange(MockServerHttpRequest.get("/api/users").header("Authorization", "Bearer token"));
    filter.filter(r2dbcApi, chain(new AtomicBoolean())).block();
    assertFailure(r2dbcApi, 503, "SERVICE_UNAVAILABLE");

    when(sessions.findCheck("sid")).thenReturn(Mono.just(new SessionRow("sid", 1L, false, false)));
    when(guard.verifyUser(userRow)).thenReturn(Mono.error(new IllegalStateException("unknown")));
    var unknown = exchange(MockServerHttpRequest.get("/api/users").header("Authorization", "Bearer token"));
    filter.filter(unknown, chain(new AtomicBoolean())).block();
    assertFailure(unknown, 500, "INTERNAL_ERROR");
  }

  @Test
  void returnsErrorWhenResponseAlreadyCommitted() {
    var exchange = exchange(MockServerHttpRequest.get("/auth/me"));
    exchange.getResponse().setComplete().block();
    StepVerifier.create(filter.filter(exchange, chain(new AtomicBoolean())))
        .expectError()
        .verify();
  }
}
