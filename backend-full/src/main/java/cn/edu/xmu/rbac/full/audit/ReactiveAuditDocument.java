package cn.edu.xmu.rbac.full.audit;

import java.time.Instant;
import java.util.Map;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.mapping.Document;

/** 满血模型写入的审计文档，字段与 MVC 服务完全一致. */
@Document("audit_log")
public record ReactiveAuditDocument(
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
