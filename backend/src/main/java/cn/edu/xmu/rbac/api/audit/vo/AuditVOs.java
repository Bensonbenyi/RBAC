package cn.edu.xmu.rbac.api.audit.vo;

import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import java.time.Instant;

/** 审计查询响应，编号用字符串传输以保留精度. */
public final class AuditVOs {
  private AuditVOs() {}

  /**
   * 单条审计记录.
   *
   * @param id 文档编号
   * @param occurredAt 事件发生时间
   * @param eventType 事件类型
   * @param outcome 结果
   * @param actorId 操作者编号
   * @param actorUsername 操作者登录账号
   * @param actorDepartmentId 操作者所属部门编号
   * @param targetSystem 目标系统
   * @param action 用例或 HTTP 动作
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param reasonCode 失败原因码
   * @param requestId 请求标识
   * @param traceId 链路标识
   * @param clientIp 客户端地址
   * @param durationMs 操作耗时，毫秒
   */
  public record AuditLogVO(
      String id,
      Instant occurredAt,
      String eventType,
      String outcome,
      String actorId,
      String actorUsername,
      String actorDepartmentId,
      String targetSystem,
      String action,
      String targetType,
      String targetId,
      String reasonCode,
      String requestId,
      String traceId,
      String clientIp,
      Long durationMs) {}

  /**
   * 转换审计记录及可空编号.
   *
   * @param entry 查询结果
   * @return 接口响应
   */
  public static AuditLogVO audit(Entry entry) {
    return new AuditLogVO(
        entry.id(),
        entry.occurredAt(),
        entry.eventType(),
        entry.outcome(),
        text(entry.actorId()),
        entry.actorUsername(),
        text(entry.actorDepartmentId()),
        entry.targetSystem(),
        entry.action(),
        entry.targetType(),
        entry.targetId(),
        entry.reasonCode(),
        entry.requestId(),
        entry.traceId(),
        entry.clientIp(),
        entry.durationMs());
  }

  /**
   * 编号转字符串.
   *
   * @param value 编号
   * @return 编号文本；null 返回 null
   */
  private static String text(Long value) {
    return value == null ? null : value.toString();
  }
}
