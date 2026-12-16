package cn.edu.xmu.rbac.full.audit;

import java.util.concurrent.ThreadLocalRandom;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;
import reactor.util.context.Context;

/** 从 WebFlux 交换或 Reactor 上下文读取审计请求关联信息. */
public final class ReactiveAuditRequestContext {
  /** Reactor 上下文中保存请求关联信息的键. */
  public static final String CONTEXT_KEY = "rbac.full.audit.request";

  /**
   * 请求关联信息.
   *
   * @param requestId 请求标识
   * @param traceId 链路标识
   * @param clientIp 客户端地址
   */
  public record RequestInfo(String requestId, String traceId, String clientIp) {}

  private ReactiveAuditRequestContext() {}

  /**
   * 从当前 HTTP 交换提取请求头中的关联标识和客户端地址.
   *
   * @param exchange 当前 WebFlux 交换
   * @return 请求关联信息
   */
  public static RequestInfo from(ServerWebExchange exchange) {
    var request = exchange.getRequest();
    String requestId = request.getHeaders().getFirst("X-Request-Id");
    if (requestId == null || requestId.isBlank()) {
      requestId = newId();
    }
    String traceId = request.getHeaders().getFirst("X-Trace-Id");
    if (traceId == null || traceId.isBlank()) {
      traceId = requestId;
    }
    String forwarded = request.getHeaders().getFirst("X-Forwarded-For");
    String clientIp;
    if (forwarded == null || forwarded.isBlank()) {
      var remote = request.getRemoteAddress();
      clientIp =
          remote == null || remote.getAddress() == null
              ? null
              : remote.getAddress().getHostAddress();
    } else {
      clientIp = forwarded.split(",")[0].trim();
    }
    return new RequestInfo(requestId, traceId, clientIp);
  }

  /**
   * 生成不绑定 HTTP 请求的关联信息，用于后台线程或测试.
   *
   * @return 新的请求关联信息
   */
  public static RequestInfo generated() {
    String id = newId();
    return new RequestInfo(id, id, null);
  }

  /**
   * 生成不触发系统熵阻塞的请求标识.
   *
   * @return 32 位十六进制请求标识
   */
  private static String newId() {
    ThreadLocalRandom random = ThreadLocalRandom.current();
    return Long.toHexString(random.nextLong()) + Long.toHexString(random.nextLong());
  }

  /**
   * 把请求关联信息写入 Reactor 上下文.
   *
   * @param context 当前上下文
   * @param info 请求关联信息
   * @return 更新后的上下文
   */
  public static Context with(Context context, RequestInfo info) {
    return context.put(CONTEXT_KEY, info);
  }

  /**
   * 读取当前订阅上下文中的关联信息，缺失时生成新标识.
   *
   * @return 请求关联信息
   */
  public static Mono<RequestInfo> current() {
    return Mono.deferContextual(
        context ->
            Mono.just(
                context.hasKey(CONTEXT_KEY)
                    ? context.<RequestInfo>get(CONTEXT_KEY)
                    : generated()));
  }
}
