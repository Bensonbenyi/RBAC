package cn.edu.xmu.rbac.full.api.support;

import cn.edu.xmu.rbac.full.security.ReactiveBearerFilter;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;
import org.springframework.web.reactive.function.server.ServerRequest;
import reactor.core.publisher.Mono;
import reactor.core.scheduler.Schedulers;

/** 函数式路由的请求体校验、查询参数解析和当前身份读取. */
@Component
public class RequestSupport {
  private final Validator validator;

  /**
   * 注入 Jakarta Bean Validation 校验器.
   *
   * @param validator 校验器
   */
  public RequestSupport(Validator validator) {
    this.validator = validator;
  }

  /**
   * 读取过滤器写入交换属性的可信身份.
   *
   * @param request 当前请求
   * @return 当前身份
   */
  public Data.Identity identity(ServerRequest request) {
    Object value = request.exchange().getAttribute(ReactiveBearerFilter.IDENTITY_ATTR);
    if (value instanceof Data.Identity identity) {
      return identity;
    }
    throw new BusinessException(401, "UNAUTHORIZED", "请先登录");
  }

  /**
   * 按路径选择 400 业务错误码.
   *
   * @param request 当前请求
   * @return 400 业务异常
   */
  public BusinessException invalid(ServerRequest request) {
    String code = request.path().startsWith("/auth/") ? "BAD_REQUEST" : "INVALID_ARGUMENT";
    return new BusinessException(400, code, "参数格式或字段不符合要求");
  }

  /**
   * 按路径选择 400 业务错误码并携带说明.
   *
   * @param request 当前请求
   * @param message 错误说明
   * @return 400 业务异常
   */
  public BusinessException invalid(ServerRequest request, String message) {
    String code = request.path().startsWith("/auth/") ? "BAD_REQUEST" : "INVALID_ARGUMENT";
    return new BusinessException(400, code, message);
  }

  /**
   * 读取请求体并执行业务校验.
   *
   * @param request 当前请求
   * @param type 请求体类型
   * @param <T> 请求体类型
   * @return 校验通过的请求体
   */
  public <T> Mono<T> body(ServerRequest request, Class<T> type) {
    return request
        .bodyToMono(type)
        .switchIfEmpty(Mono.error(invalid(request)))
        .flatMap(
            value ->
                Mono.fromCallable(() -> validator.validate(value))
                    .subscribeOn(Schedulers.boundedElastic())
                    .flatMap(
                        violations -> {
                          if (!violations.isEmpty()) {
                            return Mono.error(invalid(request));
                          }
                          return Mono.just(value);
                        }));
  }

  /**
   * 解析必填正整数路径变量.
   *
   * @param request 当前请求
   * @param name 变量名
   * @return 正整数
   */
  public long positiveLongPath(ServerRequest request, String name) {
    String raw = request.pathVariable(name);
    try {
      long value = Long.parseLong(raw);
      if (value <= 0) {
        throw invalid(request);
      }
      return value;
    } catch (NumberFormatException e) {
      throw invalid(request);
    }
  }

  /**
   * 解析带默认值的有界整数查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @param defaultValue 缺省值
   * @param min 最小值
   * @param max 最大值
   * @return 解析后的整数
   */
  public int intQuery(
      ServerRequest request, String name, int defaultValue, int min, int max) {
    Optional<String> raw = request.queryParam(name);
    if (raw.isEmpty()) {
      return defaultValue;
    }
    int value;
    try {
      value = Integer.parseInt(raw.get().trim());
    } catch (NumberFormatException e) {
      throw invalid(request);
    }
    if (value < min || value > max) {
      throw invalid(request);
    }
    return value;
  }

  /**
   * 解析必填正整数查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @return 正整数
   */
  public Long requiredPositiveLongQuery(ServerRequest request, String name) {
    String raw = request.queryParam(name).orElse(null);
    if (raw == null) {
      throw invalid(request);
    }
    return parsePositive(raw, request);
  }

  /**
   * 解析可选正整数查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @return 正整数；未提供时为 null
   */
  public Long optionalPositiveLongQuery(ServerRequest request, String name) {
    Optional<String> raw = request.queryParam(name);
    if (raw.isEmpty()) {
      return null;
    }
    return parsePositive(raw.get(), request);
  }

  /**
   * 解析正整数文本.
   *
   * @param raw 原始文本
   * @param request 当前请求
   * @return 正整数
   */
  private long parsePositive(String raw, ServerRequest request) {
    try {
      long value = Long.parseLong(raw.trim());
      if (value <= 0) {
        throw invalid(request);
      }
      return value;
    } catch (NumberFormatException e) {
      throw invalid(request);
    }
  }

  /**
   * 解析默认空串且最长 100 字符的关键词.
   *
   * @param request 当前请求
   * @return 关键词
   */
  public String keyword(ServerRequest request) {
    String value = request.queryParam("keyword").orElse("");
    if (value.length() > 100) {
      throw invalid(request);
    }
    return value;
  }

  /**
   * 解析可空字符串查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @return 原始字符串或 null
   */
  public String optionalString(ServerRequest request, String name) {
    return request.queryParam(name).orElse(null);
  }

  /**
   * 解析可空 Instant 查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @return Instant 或 null
   */
  public Instant optionalInstant(ServerRequest request, String name) {
    String value = request.queryParam(name).orElse(null);
    if (value == null || value.isBlank()) {
      return null;
    }
    try {
      return Instant.parse(value.trim());
    } catch (RuntimeException e) {
      throw invalid(request);
    }
  }

  /**
   * 解析可空布尔查询参数.
   *
   * @param request 当前请求
   * @param name 参数名
   * @return 布尔值或 null
   */
  public Boolean optionalBoolean(ServerRequest request, String name) {
    String value = request.queryParam(name).orElse(null);
    if (value == null) {
      return null;
    }
    String trimmed = value.trim();
    if ("true".equalsIgnoreCase(trimmed)) {
      return true;
    }
    if ("false".equalsIgnoreCase(trimmed)) {
      return false;
    }
    throw invalid(request);
  }
}
