package cn.edu.xmu.rbac.full.audit;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Component;

/** 审计字段白名单、脱敏和长度限制，规则与 MVC 服务保持逐字段一致. */
@Component
public class ReactiveAuditSanitizer {
  private static final int MAX_VALUE_LENGTH = 1000;
  private static final int MAX_ACTION_LENGTH = 200;
  private static final int MAX_CODE_LENGTH = 100;
  private static final int MAX_IDENTITY_LENGTH = 128;
  private static final Set<String> FIELDS =
      Set.of(
          "userId",
          "roleId",
          "roleIds",
          "roleName",
          "juniorRoleId",
          "seniorRoleId",
          "permissionId",
          "permissionIds",
          "permissionCode",
          "constraintKey",
          "constraintName",
          "constraintType",
          "relationType",
          "scopeType",
          "scopeRef",
          "enabled",
          "measure",
          "max",
          "parameters",
          "memberIds",
          "ifMemberId",
          "requireMemberIds");

  /**
   * 校验事件词表并把业务字段转成可写入的文档.
   *
   * @param event 审计事件
   * @param request 请求关联信息
   * @return 已脱敏的文档
   * @throws BusinessException 事件类型或结果不在封闭词表内
   */
  public ReactiveAuditDocument document(
      AuditEvent event, ReactiveAuditRequestContext.RequestInfo request) {
    if (event.eventType() == null
        || event.outcome() == null
        || !AuditEventTypes.ALL.contains(event.eventType())
        || !AuditEventTypes.OUTCOMES.contains(event.outcome())) {
      throw new BusinessException(500, "AUDIT_WRITE_REJECTED", "审计事件字段不符合要求");
    }
    return new ReactiveAuditDocument(
        null,
        event.occurredAt(),
        event.eventType(),
        event.outcome(),
        event.actorId(),
        limit(mask(event.actorUsername()), MAX_IDENTITY_LENGTH),
        event.actorDepartmentId(),
        limit(mask(event.targetSystem()), MAX_IDENTITY_LENGTH),
        event.scopeDepartmentId(),
        limit(event.action(), MAX_ACTION_LENGTH),
        limit(event.targetType(), MAX_IDENTITY_LENGTH),
        limit(mask(event.targetId()), MAX_VALUE_LENGTH),
        fields(event.before()),
        fields(event.after()),
        limit(mask(event.reasonCode()), MAX_CODE_LENGTH),
        limit(request.requestId(), MAX_IDENTITY_LENGTH),
        limit(request.traceId(), MAX_IDENTITY_LENGTH),
        limit(request.clientIp(), MAX_IDENTITY_LENGTH),
        event.durationMs());
  }

  /**
   * 只保留白名单字段并脱敏各值.
   *
   * @param source 原始变更字段
   * @return 可写入的白名单字段；输入为 null 时返回 null
   */
  private Map<String, Object> fields(Map<String, Object> source) {
    if (source == null) {
      return null;
    }
    Map<String, Object> fields = new LinkedHashMap<>();
    source.forEach(
        (key, value) -> {
          if (FIELDS.contains(key)) {
            fields.put(key, value(value));
          }
        });
    return fields;
  }

  /**
   * 递归处理数字、布尔、字符串、集合和映射.
   *
   * @param value 原始值
   * @return 脱敏后的值
   */
  private Object value(Object value) {
    if (value == null) {
      return null;
    }
    if (value instanceof String text) {
      return limit(mask(text), MAX_VALUE_LENGTH);
    }
    if (value instanceof Number || value instanceof Boolean) {
      return value;
    }
    if (value instanceof Collection<?> items) {
      return items.stream().map(this::value).toList();
    }
    if (value instanceof Map<?, ?> map) {
      return fields(nested(map));
    }
    return limit(mask(value.toString()), MAX_VALUE_LENGTH);
  }

  /**
   * 把任意键类型的映射转成字符串键；非字符串键被丢弃.
   *
   * @param map 原始映射
   * @return 字符串键映射
   */
  private static Map<String, Object> nested(Map<?, ?> map) {
    Map<String, Object> result = new LinkedHashMap<>();
    map.forEach(
        (key, value) -> {
          if (key instanceof String name) {
            result.put(name, value);
          }
        });
    return result;
  }

  /**
   * 手机号只保留前三后四位，令牌整值替换.
   *
   * @param text 原始字符串
   * @return 脱敏后的字符串
   */
  private static String mask(String text) {
    if (text == null) {
      return null;
    }
    String digits = text.replaceAll("[\\s-]", "");
    if (digits.matches("(\\+?86)?1[3-9][0-9]{9}")) {
      int start = digits.length() - 11;
      return digits.substring(0, start)
          + digits.substring(start, start + 3)
          + "****"
          + digits.substring(start + 7);
    }
    if (text.startsWith("eyJ") && text.length() > 20) {
      return "[REDACTED]";
    }
    return text;
  }

  /**
   * 截断超过上限的字符串.
   *
   * @param text 原始字符串
   * @param max 最大长度
   * @return 原始或截断后的字符串；输入为 null 时返回 null
   */
  private static String limit(String text, int max) {
    if (text == null || text.length() <= max) {
      return text;
    }
    return text.substring(0, max);
  }
}
