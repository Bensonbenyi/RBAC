package cn.edu.xmu.rbac.full.audit;

import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Mono;

/** 响应式写入 MongoDB；失败时抛 503，由调用方回滚 R2DBC 事务. */
@Component
public class ReactiveAuditRecorder {
  private static final Logger log = LoggerFactory.getLogger(ReactiveAuditRecorder.class);

  private final ReactiveMongoTemplate mongo;
  private final ReactiveAuditSanitizer sanitizer;

  /**
   * 注入响应式 MongoDB 模板和字段清洗器.
   *
   * @param mongo 响应式 MongoDB 操作入口
   * @param sanitizer 字段白名单与脱敏组件
   */
  public ReactiveAuditRecorder(ReactiveMongoTemplate mongo, ReactiveAuditSanitizer sanitizer) {
    this.mongo = mongo;
    this.sanitizer = sanitizer;
  }

  /**
   * 清洗后插入一条审计文档，返回的 Mono 完成后才表示审计已落库.
   *
   * @param event 审计事件
   * @return 审计写入完成的信号
   */
  public Mono<Void> record(AuditEvent event) {
    return ReactiveAuditRequestContext.current()
        .flatMap(
            request -> {
              ReactiveAuditDocument document;
              try {
                document = sanitizer.document(event, request);
              } catch (BusinessException e) {
                log.error(
                    "AUDIT_WRITE_REJECTED eventType={} requestId={} error={}",
                    event.eventType(),
                    request.requestId(),
                    e.code());
                return Mono.error(e);
              }
              return mongo
                  .insert(document)
                  .doOnError(
                      error ->
                          log.error(
                              "AUDIT_UNAVAILABLE eventType={} requestId={} error={}",
                              event.eventType(),
                              document.requestId(),
                              error.getClass().getName()))
                  .onErrorMap(
                      error -> !(error instanceof BusinessException),
                      error -> new AuditUnavailableException())
                  .then();
            });
  }
}
