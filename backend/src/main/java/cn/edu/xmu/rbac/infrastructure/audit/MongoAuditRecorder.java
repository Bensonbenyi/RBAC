package cn.edu.xmu.rbac.infrastructure.audit;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.stereotype.Component;

/** 同步写入 MongoDB；插入失败时抛 503，让调用方回滚业务事务. */
@Component
public class MongoAuditRecorder implements AuditRecorder {
  private static final Logger log = LoggerFactory.getLogger(MongoAuditRecorder.class);

  private final MongoTemplate mongo;
  private final AuditSanitizer sanitizer;
  private final AuditRequestContext requestContext;

  /**
   * 注入审计集合、字段清洗器和请求上下文.
   *
   * @param mongo MongoDB 操作入口
   * @param sanitizer 字段白名单与脱敏组件
   * @param requestContext 请求关联标识读取组件
   */
  public MongoAuditRecorder(
      MongoTemplate mongo, AuditSanitizer sanitizer, AuditRequestContext requestContext) {
    this.mongo = mongo;
    this.sanitizer = sanitizer;
    this.requestContext = requestContext;
  }

  /**
   * 清洗后同步插入一条审计文档.
   *
   * @param event 只含主键、类型和结果的审计事件
   * @throws AuditUnavailableException MongoDB 插入失败
   */
  @Override
  public void record(AuditEvent event) {
    AuditRequestContext.RequestInfo request = requestContext.current();
    AuditLogDocument document;
    try {
      document = sanitizer.document(event, request);
    } catch (BusinessException e) {
      log.error(
          "AUDIT_WRITE_REJECTED eventType={} requestId={} error={}",
          event.eventType(),
          request.requestId(),
          e.code());
      throw e;
    }
    try {
      mongo.insert(document);
    } catch (RuntimeException e) {
      log.error(
          "AUDIT_UNAVAILABLE eventType={} requestId={} error={}",
          event.eventType(),
          document.requestId(),
          e.getClass().getName());
      throw new AuditUnavailableException();
    }
  }
}
