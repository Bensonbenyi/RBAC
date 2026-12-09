package cn.edu.xmu.rbac.infrastructure.audit;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * 审计集合文档；只保存白名单字段和脱敏后的值.
 *
 * @param id 文档编号
 * @param occurredAt 事件发生时间
 * @param eventType 事件类型
 * @param outcome 结果 SUCCESS、DENY 或 ERROR
 * @param actorId 操作者编号
 * @param actorUsername 操作者登录账号
 * @param actorDepartmentId 操作者所属部门编号
 * @param targetSystem 目标系统
 * @param scopeDepartmentId 事件所属部门；系统级事件为 null
 * @param action 用例或 HTTP 动作
 * @param targetType 目标类型
 * @param targetId 目标主键
 * @param before 变更前白名单字段
 * @param after 变更后白名单字段
 * @param reasonCode 失败原因码
 * @param requestId 请求标识
 * @param traceId 链路标识
 * @param clientIp 客户端地址
 * @param durationMs 操作耗时，毫秒
 */
@Document("audit_log")
@CompoundIndex(name = "dept_time", def = "{'scopeDepartmentId': 1, 'occurredAt': -1}")
@CompoundIndex(name = "type_outcome_time", def = "{'eventType': 1, 'outcome': 1, 'occurredAt': -1}")
@CompoundIndex(name = "actor_time", def = "{'actorId': 1, 'occurredAt': -1}")
@CompoundIndex(name = "time_id", def = "{'occurredAt': -1, '_id': 1}")
public record AuditLogDocument(
    @Id String id,
    Instant occurredAt,
    String eventType,
    String outcome,
    Long actorId,
    String actorUsername,
    Long actorDepartmentId,
    String targetSystem,
    Long scopeDepartmentId,
    String action,
    String targetType,
    String targetId,
    Map<String, Object> before,
    Map<String, Object> after,
    String reasonCode,
    String requestId,
    String traceId,
    String clientIp,
    Long durationMs) {}
