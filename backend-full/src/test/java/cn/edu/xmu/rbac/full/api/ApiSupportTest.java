package cn.edu.xmu.rbac.full.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.full.api.auth.AuthHandler;
import cn.edu.xmu.rbac.full.api.error.ReactiveApiErrors;
import cn.edu.xmu.rbac.full.api.management.ManagementHandler;
import cn.edu.xmu.rbac.full.api.support.RequestSupport;
import cn.edu.xmu.rbac.full.security.ReactiveBearerFilter;
import cn.edu.xmu.rbac.full.service.ReactiveAuditService;
import cn.edu.xmu.rbac.full.service.ReactiveAuthService;
import cn.edu.xmu.rbac.full.service.ReactiveCatalogService;
import cn.edu.xmu.rbac.full.service.ReactiveConstraintManagementService;
import cn.edu.xmu.rbac.full.service.ReactiveIdentityDirectoryService;
import cn.edu.xmu.rbac.full.service.ReactiveRoleService;
import cn.edu.xmu.rbac.full.service.ReactiveUserService;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import io.r2dbc.spi.R2dbcException;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.lang.reflect.Field;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.springframework.core.codec.DecodingException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.validation.BindException;
import org.springframework.web.reactive.function.server.ServerRequest;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;
import reactor.test.StepVerifier;
import tools.jackson.databind.json.JsonMapper;

class ApiSupportTest {
  private final Validator validator = mock(Validator.class);
  private final RequestSupport support = new RequestSupport(validator);
  private final Data.Identity actor = new Data.Identity(1L, 2L, "rbac", "session");

  private ServerRequest request(String path) {
    ServerRequest request = mock(ServerRequest.class);
    when(request.path()).thenReturn(path);
    return request;
  }

  @Test
  void requestSupportReadsIdentityAndBuildsErrors() {
    MockServerWebExchange exchange =
        MockServerWebExchange.from(MockServerHttpRequest.get("/api/test"));
    exchange.getAttributes().put(ReactiveBearerFilter.IDENTITY_ATTR, actor);
    ServerRequest withIdentity = mock(ServerRequest.class);
    when(withIdentity.exchange()).thenReturn(exchange);
    assertSame(actor, support.identity(withIdentity));

    ServerRequest empty = mock(ServerRequest.class);
    when(empty.exchange()).thenReturn(MockServerWebExchange.from(MockServerHttpRequest.get("/")));
    BusinessException unauthorized = assertThrows(BusinessException.class, () -> support.identity(empty));
    assertEquals(401, unauthorized.status());

    assertEquals("BAD_REQUEST", support.invalid(request("/auth/login")).code());
    assertEquals("INVALID_ARGUMENT", support.invalid(request("/api/users")).code());
    assertEquals("custom", support.invalid(request("/auth/login"), "custom").getMessage());
    assertEquals("INVALID_ARGUMENT", support.invalid(request("/api/users"), "custom").code());
  }

  @Test
  void requestSupportBodiesAndQueries() {
    ServerRequest bodyRequest = request("/auth/login");
    when(bodyRequest.bodyToMono(String.class)).thenReturn(Mono.empty());
    StepVerifier.create(support.body(bodyRequest, String.class))
        .expectErrorSatisfies(error -> assertEquals("BAD_REQUEST", ((BusinessException) error).code()))
        .verify();

    when(bodyRequest.bodyToMono(String.class)).thenReturn(Mono.just("value"));
    when(validator.validate("value")).thenReturn(Set.of());
    StepVerifier.create(support.body(bodyRequest, String.class)).expectNext("value").verifyComplete();

    @SuppressWarnings("unchecked")
    ConstraintViolation<String> violation = mock(ConstraintViolation.class);
    when(validator.validate("value")).thenReturn(Set.of(violation));
    StepVerifier.create(support.body(bodyRequest, String.class)).expectError(BusinessException.class).verify();

    ServerRequest path = request("/api/roles");
    when(path.pathVariable("id")).thenReturn("42");
    assertEquals(42L, support.positiveLongPath(path, "id"));
    when(path.pathVariable("id")).thenReturn("abc");
    assertThrows(BusinessException.class, () -> support.positiveLongPath(path, "id"));
    when(path.pathVariable("id")).thenReturn("0");
    assertThrows(BusinessException.class, () -> support.positiveLongPath(path, "id"));

    when(path.queryParam("page")).thenReturn(Optional.empty());
    assertEquals(0, support.intQuery(path, "page", 0, 0, 10));
    when(path.queryParam("page")).thenReturn(Optional.of(" 5 "));
    assertEquals(5, support.intQuery(path, "page", 0, 0, 10));
    when(path.queryParam("page")).thenReturn(Optional.of("x"));
    assertThrows(BusinessException.class, () -> support.intQuery(path, "page", 0, 0, 10));
    when(path.queryParam("page")).thenReturn(Optional.of("11"));
    assertThrows(BusinessException.class, () -> support.intQuery(path, "page", 0, 0, 10));
    when(path.queryParam("page")).thenReturn(Optional.of("-1"));
    assertThrows(BusinessException.class, () -> support.intQuery(path, "page", 0, 0, 10));

    when(path.queryParam("id")).thenReturn(Optional.empty());
    assertThrows(BusinessException.class, () -> support.requiredPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.of("7"));
    assertEquals(7L, support.requiredPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.of("0"));
    assertThrows(BusinessException.class, () -> support.requiredPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.of("x"));
    assertThrows(BusinessException.class, () -> support.requiredPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.of("9"));
    assertEquals(9L, support.optionalPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.empty());
    assertNull(support.optionalPositiveLongQuery(path, "id"));
    when(path.queryParam("id")).thenReturn(Optional.of("-2"));
    assertThrows(BusinessException.class, () -> support.optionalPositiveLongQuery(path, "id"));

    when(path.queryParam("keyword")).thenReturn(Optional.empty());
    assertEquals("", support.keyword(path));
    when(path.queryParam("keyword")).thenReturn(Optional.of("k".repeat(100)));
    assertEquals(100, support.keyword(path).length());
    when(path.queryParam("keyword")).thenReturn(Optional.of("k".repeat(101)));
    assertThrows(BusinessException.class, () -> support.keyword(path));

    when(path.queryParam("name")).thenReturn(Optional.empty());
    assertNull(support.optionalString(path, "name"));
    when(path.queryParam("name")).thenReturn(Optional.of("v"));
    assertEquals("v", support.optionalString(path, "name"));

    when(path.queryParam("from")).thenReturn(Optional.empty());
    assertNull(support.optionalInstant(path, "from"));
    when(path.queryParam("from")).thenReturn(Optional.of(" "));
    assertNull(support.optionalInstant(path, "from"));
    when(path.queryParam("from")).thenReturn(Optional.of(" 2026-01-01T00:00:00Z "));
    assertEquals(Instant.parse("2026-01-01T00:00:00Z"), support.optionalInstant(path, "from"));
    when(path.queryParam("from")).thenReturn(Optional.of("bad"));
    assertThrows(BusinessException.class, () -> support.optionalInstant(path, "from"));

    when(path.queryParam("enabled")).thenReturn(Optional.empty());
    assertNull(support.optionalBoolean(path, "enabled"));
    when(path.queryParam("enabled")).thenReturn(Optional.of(" true "));
    assertEquals(true, support.optionalBoolean(path, "enabled"));
    when(path.queryParam("enabled")).thenReturn(Optional.of("FALSE"));
    assertEquals(false, support.optionalBoolean(path, "enabled"));
    when(path.queryParam("enabled")).thenReturn(Optional.of("yes"));
    assertThrows(BusinessException.class, () -> support.optionalBoolean(path, "enabled"));
  }

  private String map(Throwable error, String path) {
    var handler = new ReactiveApiErrors();
    MockServerWebExchange exchange = MockServerWebExchange.from(MockServerHttpRequest.post(path));
    handler.handle(exchange, error).block();
    return exchange.getResponse().getStatusCode().value() + " " + exchange.getResponse().getBodyAsString().block();
  }

  @Test
  void errorHandlerMapsEveryErrorFamily() {
    assertEquals(
        "409 {\"code\":\"RBAC_CONSTRAINT_VIOLATION\",\"message\":\"m\",\"constraintKey\":\"k\",\"constraintType\":\"T\",\"details\":{}}",
        map(new RbacConstraintViolationException("k", "T", "m", java.util.Map.of()), "/api/roles").replace("\"details\":{ }", "\"details\":{}"));
    assertEquals(
        "400 {\"code\":\"BAD\",\"message\":\"msg\"}",
        map(new BusinessException(400, "BAD", "msg"), "/api/users"));
    assertEquals(
        "500 {\"code\":\"DATA_INTEGRITY_VIOLATION\",\"message\":\"数据完整性校验失败\"}",
        map(new DataIntegrityException("bad"), "/api/users"));
    assertEquals(
        "500 {\"code\":\"DATA_INTEGRITY_VIOLATION\",\"message\":\"数据完整性校验失败\"}",
        map(new RuntimeException(new DataIntegrityException("bad")), "/api/users"));
    assertEquals(
        "409 {\"code\":\"CONFLICT\",\"message\":\"存在关联或重复数据\"}",
        map(new DataIntegrityViolationException("dup"), "/api/users"));
    R2dbcException constraint = mock(R2dbcException.class);
    when(constraint.getSqlState()).thenReturn("23000");
    assertEquals(
        "409 {\"code\":\"CONFLICT\",\"message\":\"存在关联或重复数据\"}",
        map(constraint, "/api/users"));
    R2dbcException otherSql = mock(R2dbcException.class);
    when(otherSql.getSqlState()).thenReturn("42000");
    assertEquals(
        "503 {\"code\":\"IDENTITY_SERVICE_UNAVAILABLE\",\"message\":\"统一身份认证暂时不可用\"}",
        map(otherSql, "/auth/me"));
    R2dbcException nullSql = mock(R2dbcException.class);
    when(nullSql.getSqlState()).thenReturn(null);
    assertEquals(
        "503 {\"code\":\"SERVICE_UNAVAILABLE\",\"message\":\"数据服务暂不可用\"}",
        map(nullSql, "/api/users"));
    assertEquals(
        "503 {\"code\":\"SERVICE_UNAVAILABLE\",\"message\":\"数据服务暂不可用\"}",
        map(new DataAccessResourceFailureException("down"), "/api/users"));
    assertEquals(
        "400 {\"code\":\"BAD_REQUEST\",\"message\":\"参数格式或字段不符合要求\"}",
        map(new ServerWebInputException("bad"), "/auth/login"));
    assertEquals(
        "400 {\"code\":\"INVALID_ARGUMENT\",\"message\":\"参数格式或字段不符合要求\"}",
        map(new DecodingException("bad"), "/api/users"));
    assertEquals(
        "400 {\"code\":\"BAD_REQUEST\",\"message\":\"参数格式或字段不符合要求\"}",
        map(new jakarta.validation.ConstraintViolationException(Set.of()), "/auth/me"));
    assertEquals(
        "400 {\"code\":\"INVALID_ARGUMENT\",\"message\":\"参数格式或字段不符合要求\"}",
        map(new RuntimeException(new BindException(new Object(), "target")), "/api/users"));
    assertEquals(
        "404 {\"code\":\"NOT_FOUND\",\"message\":\"请求路径、方法或必要参数不符合接口定义\"}",
        map(new ResponseStatusException(HttpStatus.NOT_FOUND), "/api/none"));
    assertEquals(
        "405 {\"code\":\"METHOD_NOT_ALLOWED\",\"message\":\"请求路径、方法或必要参数不符合接口定义\"}",
        map(new ResponseStatusException(HttpStatus.METHOD_NOT_ALLOWED), "/api/users"));
    assertEquals(
        "400 {\"code\":\"INVALID_ARGUMENT\",\"message\":\"请求路径、方法或必要参数不符合接口定义\"}",
        map(new ResponseStatusException(HttpStatus.BAD_REQUEST), "/api/users"));
    assertEquals(
        "500 {\"code\":\"INTERNAL_ERROR\",\"message\":\"服务处理失败\"}",
        map(new IllegalStateException("unknown"), "/api/users"));
    Throwable longChain = new IllegalArgumentException("leaf");
    for (int i = 0; i < 20; i++) {
      longChain = new RuntimeException(longChain);
    }
    assertEquals(
        "500 {\"code\":\"INTERNAL_ERROR\",\"message\":\"服务处理失败\"}",
        map(longChain, "/api/users"));
  }

  @Test
  void errorHandlerSkipsCommittedResponsesAndSerializationFailures() throws Exception {
    var handler = new ReactiveApiErrors();
    var exchange = mock(org.springframework.web.server.ServerWebExchange.class);
    var response = mock(org.springframework.http.server.reactive.ServerHttpResponse.class);
    when(exchange.getResponse()).thenReturn(response);
    when(response.isCommitted()).thenReturn(true);
    Throwable error = new IllegalStateException("boom");
    StepVerifier.create(handler.handle(exchange, error)).expectErrorMatches(e -> e == error).verify();

    JsonMapper failing = mock(JsonMapper.class);
    when(failing.writeValueAsString(any())).thenThrow(new IllegalStateException("serialize"));
    Field field = ReactiveApiErrors.class.getDeclaredField("json");
    field.setAccessible(true);
    field.set(handler, failing);
    MockServerWebExchange exchange2 =
        MockServerWebExchange.from(MockServerHttpRequest.get("/api/test"));
    StepVerifier.create(handler.handle(exchange2, new BusinessException(400, "BAD", "msg")))
        .expectErrorMatches(e -> e instanceof BusinessException)
        .verify();
  }

  @Test
  void authHandlerRejectsBlankRouteParameters() {
    var auth = mock(ReactiveAuthService.class);
    var mockedSupport = mock(RequestSupport.class);
    var handler = new AuthHandler(auth, mockedSupport);
    ServerRequest request = mock(ServerRequest.class);
    when(mockedSupport.identity(request)).thenReturn(actor);
    when(mockedSupport.invalid(request)).thenReturn(new BusinessException(400, "BAD_REQUEST", "bad"));
    when(request.pathVariable("permission")).thenReturn(null);
    StepVerifier.create(handler.uiPermission(request)).expectError(BusinessException.class).verify();
    when(request.pathVariable("permission")).thenReturn(" ");
    StepVerifier.create(handler.uiPermission(request)).expectError(BusinessException.class).verify();

    when(request.pathVariable("operationId")).thenReturn(null);
    StepVerifier.create(handler.apiPermission(request)).expectError(BusinessException.class).verify();
    when(request.pathVariable("operationId")).thenReturn(" ");
    StepVerifier.create(handler.apiPermission(request)).expectError(BusinessException.class).verify();
    when(request.pathVariable("operationId")).thenReturn("x".repeat(129));
    StepVerifier.create(handler.apiPermission(request)).expectError(BusinessException.class).verify();
  }

  @Test
  void managementHandlerRejectsBlankIdentityUserId() {
    var directory = mock(ReactiveIdentityDirectoryService.class);
    var mockedSupport = mock(RequestSupport.class);
    var handler =
        new ManagementHandler(
            directory,
            mock(ReactiveUserService.class),
            mock(ReactiveRoleService.class),
            mock(ReactiveCatalogService.class),
            mock(ReactiveConstraintManagementService.class),
            mock(ReactiveAuditService.class),
            mockedSupport);
    ServerRequest request = request("/auth/users/");
    when(mockedSupport.identity(request)).thenReturn(actor);
    when(mockedSupport.invalid(request)).thenReturn(new BusinessException(400, "BAD_REQUEST", "bad"));
    when(request.pathVariable("userId")).thenReturn(null);
    StepVerifier.create(handler.identityUser(request)).expectError(BusinessException.class).verify();
    when(request.pathVariable("userId")).thenReturn(" ");
    StepVerifier.create(handler.identityUser(request)).expectError(BusinessException.class).verify();
  }
}
