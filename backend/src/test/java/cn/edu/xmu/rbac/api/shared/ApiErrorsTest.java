package cn.edu.xmu.rbac.api.shared;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.bind.MissingServletRequestParameterException;

class ApiErrorsTest {
  private final ApiErrors errors = new ApiErrors();

  @Test
  void mapsStorageOutagesToSystemSpecificErrors() {
    var identity =
        errors.unavailable(
            new MockHttpServletRequest("GET", "/auth/me"),
            new DataAccessResourceFailureException("offline"));
    assertEquals(503, identity.getStatusCode().value());
    assertEquals("IDENTITY_SERVICE_UNAVAILABLE", ((Map<?, ?>) identity.getBody()).get("code"));
    var roles =
        errors.unavailable(
            new MockHttpServletRequest("GET", "/api/roles"),
            new DataAccessResourceFailureException("offline"));
    assertEquals(503, roles.getStatusCode().value());
    assertEquals("SERVICE_UNAVAILABLE", ((Map<?, ?>) roles.getBody()).get("code"));
  }

  @Test
  void keepsIntegrityFailuresAtFiveHundredEvenWhenWrappedByTheOrm() {
    var direct = errors.integrity(new DataIntegrityException("bad"));
    assertEquals(500, direct.getStatusCode().value());
    assertEquals("DATA_INTEGRITY_VIOLATION", ((Map<?, ?>) direct.getBody()).get("code"));
    var wrapped =
        errors.unavailable(
            new MockHttpServletRequest("GET", "/api/users"),
            new DataAccessResourceFailureException("db", new DataIntegrityException("bad")));
    assertEquals(500, wrapped.getStatusCode().value());
    assertEquals("DATA_INTEGRITY_VIOLATION", ((Map<?, ?>) wrapped.getBody()).get("code"));
  }

  @Test
  void mapsConstraintViolationsWithKeyTypeAndDetails() {
    var response =
        errors.constraint(
            new RbacConstraintViolationException(
                "finance-mutex", "MUTUAL_EXCLUSION", "违反约束：财务互斥", Map.of("existing", 1L)));
    assertEquals(409, response.getStatusCode().value());
    var body = (Map<?, ?>) response.getBody();
    assertEquals("RBAC_CONSTRAINT_VIOLATION", body.get("code"));
    assertEquals("finance-mutex", body.get("constraintKey"));
    assertEquals("MUTUAL_EXCLUSION", body.get("constraintType"));
    assertEquals(Map.of("existing", 1L), body.get("details"));
  }

  @Test
  void reportsMissingParametersAndSuppressesInternalExceptionDetails() {
    var missing = errors.http(new MissingServletRequestParameterException("name", "String"));
    assertEquals(400, missing.getStatusCode().value());
    assertEquals("INVALID_ARGUMENT", ((Map<?, ?>) missing.getBody()).get("code"));
    var failure = errors.unexpected(new IllegalStateException("internal details"));
    assertEquals(500, failure.getStatusCode().value());
    assertEquals(Map.of("code", "INTERNAL_ERROR", "message", "服务处理失败"), failure.getBody());
  }
}
