package cn.edu.xmu.rbac.infrastructure.audit;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** 从当前 HTTP 请求提取审计关联标识，后台线程使用新生成的请求标识. */
@Component
public class AuditRequestContext {
  /**
   * 请求关联信息.
   *
   * @param requestId 请求标识
   * @param traceId 链路标识
   * @param clientIp 客户端地址
   */
  public record RequestInfo(String requestId, String traceId, String clientIp) {}

  /**
   * 读取当前请求的关联信息；没有请求上下文时生成独立标识.
   *
   * @return 请求关联信息
   */
  public RequestInfo current() {
    var attributes = RequestContextHolder.getRequestAttributes();
    if (!(attributes instanceof ServletRequestAttributes servlet)) {
      String generated = UUID.randomUUID().toString();
      return new RequestInfo(generated, generated, null);
    }
    HttpServletRequest request = servlet.getRequest();
    String requestId = request.getHeader("X-Request-Id");
    if (requestId == null || requestId.isBlank()) {
      requestId = UUID.randomUUID().toString();
    }
    String traceId = request.getHeader("X-Trace-Id");
    if (traceId == null || traceId.isBlank()) {
      traceId = requestId;
    }
    String forwarded = request.getHeader("X-Forwarded-For");
    String clientIp =
        forwarded == null || forwarded.isBlank()
            ? request.getRemoteAddr()
            : forwarded.split(",")[0].trim();
    return new RequestInfo(requestId, traceId, clientIp);
  }
}
