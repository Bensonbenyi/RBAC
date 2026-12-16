package cn.edu.xmu.rbac.full.api.error;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import io.r2dbc.spi.R2dbcException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webflux.error.ErrorWebExceptionHandler;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.core.codec.DecodingException;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.server.ServerWebExchange;
import org.springframework.web.server.ServerWebInputException;
import reactor.core.publisher.Mono;
import tools.jackson.databind.json.JsonMapper;

/** 统一映射 WebFlux 层异常及公开错误响应，字段与 MVC ApiErrors 一致. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ReactiveApiErrors implements ErrorWebExceptionHandler {
  private static final Logger log = LoggerFactory.getLogger(ReactiveApiErrors.class);
  private final JsonMapper json = JsonMapper.builder().build();

  /**
   * 处理请求链中抛出的异常并写入 JSON 响应.
   *
   * @param exchange 当前交换
   * @param ex 原始异常
   * @return 响应写入完成信号
   */
  @Override
  public Mono<Void> handle(ServerWebExchange exchange, Throwable ex) {
    if (exchange.getResponse().isCommitted()) {
      return Mono.error(ex);
    }
    String path = exchange.getRequest().getPath().pathWithinApplication().value();
    Mapped mapped = map(ex, path);
    if (mapped.status() == 500) {
      log.error("满血模型未处理的请求异常", ex);
    }
    byte[] bytes;
    try {
      bytes = json.writeValueAsString(mapped.body()).getBytes(StandardCharsets.UTF_8);
    } catch (RuntimeException e) {
      log.error("错误响应序列化失败", e);
      return Mono.error(ex);
    }
    var response = exchange.getResponse();
    response.setStatusCode(HttpStatus.valueOf(mapped.status()));
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    return response.writeWith(Mono.just(response.bufferFactory().wrap(bytes)));
  }

  /**
   * 将异常转换为状态码和响应体.
   *
   * @param ex 原始异常
   * @param path 请求路径
   * @return 映射结果
   */
  private Mapped map(Throwable ex, String path) {
    if (ex instanceof RbacConstraintViolationException violation) {
      Map<String, Object> body = new LinkedHashMap<>();
      body.put("code", violation.code());
      body.put("message", violation.getMessage());
      body.put("constraintKey", violation.constraintKey());
      body.put("constraintType", violation.constraintType());
      body.put("details", violation.details());
      return new Mapped(violation.status(), body);
    }
    if (ex instanceof BusinessException business) {
      return error(business.status(), business.code(), business.getMessage());
    }
    if (ex instanceof DataIntegrityException || DataIntegrityException.isPresent(ex)) {
      return error(500, "DATA_INTEGRITY_VIOLATION", "数据完整性校验失败");
    }
    if (integrityViolation(ex)) {
      return error(409, "CONFLICT", "存在关联或重复数据");
    }
    if (ex instanceof DataAccessException || ex instanceof R2dbcException) {
      if (path.startsWith("/auth/")) {
        return error(503, "IDENTITY_SERVICE_UNAVAILABLE", "统一身份认证暂时不可用");
      }
      return error(503, "SERVICE_UNAVAILABLE", "数据服务暂不可用");
    }
    if (inputError(ex)) {
      String code = path.startsWith("/auth/") ? "BAD_REQUEST" : "INVALID_ARGUMENT";
      return error(400, code, "参数格式或字段不符合要求");
    }
    if (ex instanceof ResponseStatusException status) {
      int value = status.getStatusCode().value();
      String code =
          value == 404 ? "NOT_FOUND" : value == 405 ? "METHOD_NOT_ALLOWED" : "INVALID_ARGUMENT";
      return error(value, code, "请求路径、方法或必要参数不符合接口定义");
    }
    return error(500, "INTERNAL_ERROR", "服务处理失败");
  }

  /**
   * 构造 code/message 错误体.
   *
   * @param status HTTP 状态码
   * @param code 业务错误码
   * @param message 错误说明
   * @return 映射结果
   */
  private static Mapped error(int status, String code, String message) {
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("code", code);
    body.put("message", message);
    return new Mapped(status, body);
  }

  /**
   * 判断异常链是否包含数据库完整性冲突.
   *
   * @param error 原始异常
   * @return 唯一键、主键或外键冲突时为 true
   */
  private static boolean integrityViolation(Throwable error) {
    Throwable current = error;
    for (int depth = 0; current != null && depth < 16; depth++) {
      if (current instanceof DataIntegrityViolationException) {
        return true;
      }
      if (current instanceof R2dbcException r2dbc
          && r2dbc.getSqlState() != null
          && r2dbc.getSqlState().startsWith("23")) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  /**
   * 判断是否为请求输入或解码错误.
   *
   * @param error 原始异常
   * @return 输入错误时为 true
   */
  private static boolean inputError(Throwable error) {
    Throwable current = error;
    for (int depth = 0; current != null && depth < 16; depth++) {
      if (current instanceof ServerWebInputException
          || current instanceof DecodingException
          || current instanceof jakarta.validation.ConstraintViolationException
          || current instanceof org.springframework.validation.BindException) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  /**
   * 映射结果.
   *
   * @param status HTTP 状态码
   * @param body 响应体
   */
  private record Mapped(int status, Map<String, Object> body) {}
}
