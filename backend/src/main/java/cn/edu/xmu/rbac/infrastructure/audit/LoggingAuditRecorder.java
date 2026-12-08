package cn.edu.xmu.rbac.infrastructure.audit;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/** 审计阶段的临时实现：结构化写入技术日志，不记录敏感值. */
@Component
public class LoggingAuditRecorder implements AuditRecorder {
  private static final Logger log = LoggerFactory.getLogger(LoggingAuditRecorder.class);

  /**
   * 写入事件类型、结果、目标主键和原因码.
   *
   * @param event 只含主键、类型和结果的审计事件
   */
  @Override
  public void record(AuditEvent event) {
    log.info(
        "audit event={} outcome={} targetType={} targetId={} actorId={} system={} reason={}",
        event.eventType(),
        event.outcome(),
        event.targetType(),
        event.targetId(),
        event.actorId(),
        event.targetSystem(),
        event.reasonCode());
  }
}
