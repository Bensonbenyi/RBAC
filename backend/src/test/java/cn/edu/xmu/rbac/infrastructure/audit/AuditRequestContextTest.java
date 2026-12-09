package cn.edu.xmu.rbac.infrastructure.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class AuditRequestContextTest {
  private final AuditRequestContext context = new AuditRequestContext();

  @AfterEach
  void clear() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void usesHeadersWhenPresent() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("X-Request-Id", "request-9");
    request.addHeader("X-Trace-Id", "trace-9");
    request.addHeader("X-Forwarded-For", "203.0.113.7, 10.0.0.1");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

    AuditRequestContext.RequestInfo info = context.current();

    assertEquals("request-9", info.requestId());
    assertEquals("trace-9", info.traceId());
    assertEquals("203.0.113.7", info.clientIp());
  }

  @Test
  void generatesIdentityAndFallsBackToRemoteAddress() {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.addHeader("X-Request-Id", " ");
    request.addHeader("X-Trace-Id", " ");
    request.setRemoteAddr("198.51.100.2");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

    AuditRequestContext.RequestInfo info = context.current();

    assertEquals(36, info.requestId().length());
    assertEquals(info.requestId(), info.traceId());
    assertEquals("198.51.100.2", info.clientIp());

    request.addHeader("X-Forwarded-For", "");
    assertEquals("198.51.100.2", context.current().clientIp());

    MockHttpServletRequest noHeaders = new MockHttpServletRequest();
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(noHeaders));
    AuditRequestContext.RequestInfo generated = context.current();
    assertEquals(generated.requestId(), generated.traceId());
  }

  @Test
  void worksWithoutServletRequestAndWithoutAnyRequest() {
    RequestContextHolder.setRequestAttributes(plainAttributes());

    AuditRequestContext.RequestInfo plain = context.current();

    assertEquals(36, plain.requestId().length());
    assertEquals(plain.requestId(), plain.traceId());
    assertNull(plain.clientIp());

    RequestContextHolder.resetRequestAttributes();
    AuditRequestContext.RequestInfo absent = context.current();
    assertEquals(36, absent.requestId().length());
    assertEquals(absent.requestId(), absent.traceId());
  }

  private static RequestAttributes plainAttributes() {
    return new RequestAttributes() {
      @Override
      public Object getAttribute(String name, int scope) {
        return null;
      }

      @Override
      public void setAttribute(String name, Object value, int scope) {}

      @Override
      public void removeAttribute(String name, int scope) {}

      @Override
      public String[] getAttributeNames(int scope) {
        return new String[0];
      }

      @Override
      public void registerDestructionCallback(String name, Runnable callback, int scope) {}

      @Override
      public Object resolveReference(String key) {
        return null;
      }

      @Override
      public String getSessionId() {
        return null;
      }

      @Override
      public Object getSessionMutex() {
        return null;
      }
    };
  }
}
