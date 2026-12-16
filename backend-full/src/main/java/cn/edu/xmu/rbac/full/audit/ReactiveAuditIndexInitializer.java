package cn.edu.xmu.rbac.full.audit;

import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.index.Index;
import org.springframework.scheduling.annotation.Scheduled;
import reactor.core.publisher.Flux;
import reactor.core.scheduler.Schedulers;
import reactor.core.publisher.Mono;

/** 启动时确保审计复合索引存在，重复创建索引保持幂等. */
public class ReactiveAuditIndexInitializer implements SmartLifecycle {
  private static final Logger log = LoggerFactory.getLogger(ReactiveAuditIndexInitializer.class);

  private final ReactiveMongoTemplate mongo;
  private final List<Index> indexes;
  private final AtomicBoolean ready = new AtomicBoolean();
  private volatile boolean running;

  /**
   * 保存待创建的索引定义.
   *
   * @param mongo 响应式 MongoDB 模板
   * @param indexes 审计复合索引
   */
  public ReactiveAuditIndexInitializer(ReactiveMongoTemplate mongo, Index... indexes) {
    this.mongo = mongo;
    this.indexes = Arrays.asList(indexes);
  }

  /**
   * 在新订阅中创建全部索引；Mongo 暂不可用时记录警告，不阻塞服务启动.
   *
   * @return 初始化完成信号
   */
  public Mono<Void> ensureIndexes() {
    return Flux.fromIterable(indexes)
        .concatMap(index -> mongo.indexOps(ReactiveAuditDocument.class).ensureIndex(index))
        .then()
        .timeout(Duration.ofSeconds(10))
        .doOnSuccess(ignored -> ready.set(true))
        .doOnError(error -> log.warn("AUDIT_INDEX_PENDING error={} message={}", error.getClass().getName(), error.getMessage()))
        .onErrorResume(error -> Mono.empty());
  }

  /** 启动时异步确保索引存在，Mongo 暂不可用不影响服务启动. */
  @Override
  public void start() {
    ensureIndexes().subscribeOn(Schedulers.boundedElastic()).subscribe();
    running = true;
  }

  /** 每 30 秒重试未完成的索引创建，成功后跳过. */
  @Scheduled(fixedDelayString = "${app.audit.index-retry:30s}")
  public void retryWhenPending() {
    if (running && !ready.get()) {
      ensureIndexes().subscribeOn(Schedulers.boundedElastic()).subscribe();
    }
  }

  /** 生命周期停止. */
  @Override
  public void stop() {
    running = false;
  }

  /**
   * 生命周期是否已启动.
   *
   * @return 已启动时为 true
   */
  @Override
  public boolean isRunning() {
    return running;
  }

  /**
   * 晚于 Mongo 连接工厂、早于对外服务启动.
   *
   * @return 生命周期阶段
   */
  @Override
  public int getPhase() {
    return 0;
  }
}
