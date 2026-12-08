package cn.edu.xmu.rbac.service.port;

/**
 * 审计事件的共享最小字段；只允许主键、类型和结果，不携带敏感值.
 *
 * @param eventType 事件类型
 * @param outcome 结果 SUCCESS、DENY 或 ERROR
 * @param targetType 目标类型
 * @param targetId 目标主键
 * @param actorId 操作者编号
 * @param targetSystem 目标系统
 * @param reasonCode 失败原因码
 */
public record AuditEvent(
    String eventType,
    String outcome,
    String targetType,
    String targetId,
    Long actorId,
    String targetSystem,
    String reasonCode) {}
