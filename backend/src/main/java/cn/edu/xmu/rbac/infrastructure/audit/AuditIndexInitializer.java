package cn.edu.xmu.rbac.infrastructure.audit;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.data.mongodb.core.index.IndexOperations;
import org.springframework.stereotype.Component;

/** 启动时确保审计复合索引存在；Mongo 暂不可用时记录待建并定时重试. */
@Component
public class AuditIndexInitializer {
  private static final Logger log = LoggerFactory.getLogger(AuditIndexInitializer.class);
  private static final long RETRY_SECONDS = 30;

  private final MongoTemplate mongo;
  private final ScheduledExecutorService retries;
  private volatile boolean ready;

  /**
   * 使用独立的守护线程重试索引创建.
   *
   * @param mongo MongoDB 操作入口
   */
  @Autowired
  public AuditIndexInitializer(MongoTemplate mongo) {
    this(mongo, Executors.newSingleThreadScheduledExecutor());
  }

  /**
   * 测试与自定义调度使用.
   *
   * @param mongo MongoDB 操作入口
   * @param retries 重试调度器
   */
  AuditIndexInitializer(MongoTemplate mongo, ScheduledExecutorService retries) {
    this.mongo = mongo;
    this.retries = retries;
  }

  /** 应用就绪后尝试创建三个复合索引. */
  @EventListener(ApplicationReadyEvent.class)
  public void ensureIndexes() {
    attempt();
  }

  /** 创建成功前每次重试都重新执行三条索引语句. */
  void attempt() {
    if (ready) {
      return;
    }
    try {
      IndexOperations indexes = mongo.indexOps(AuditLogDocument.class);
      indexes.ensureIndex(
          new Index()
              .on("scopeDepartmentId", Direction.ASC)
              .on("occurredAt", Direction.DESC)
              .named("dept_time"));
      indexes.ensureIndex(
          new Index()
              .on("eventType", Direction.ASC)
              .on("outcome", Direction.ASC)
              .on("occurredAt", Direction.DESC)
              .named("type_outcome_time"));
      indexes.ensureIndex(
          new Index()
              .on("actorId", Direction.ASC)
              .on("occurredAt", Direction.DESC)
              .named("actor_time"));
      indexes.ensureIndex(
          new Index().on("occurredAt", Direction.DESC).on("_id", Direction.ASC).named("time_id"));
      ready = true;
    } catch (RuntimeException e) {
      log.warn("AUDIT_INDEX_PENDING error={}", e.getClass().getName());
      retries.schedule(this::attempt, RETRY_SECONDS, TimeUnit.SECONDS);
    }
  }

  /** 关闭重试线程. */
  @PreDestroy
  public void shutdown() {
    retries.shutdownNow();
  }
}
