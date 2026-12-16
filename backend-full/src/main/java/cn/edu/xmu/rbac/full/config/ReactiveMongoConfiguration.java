package cn.edu.xmu.rbac.full.config;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditDocument;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditIndexInitializer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.domain.Sort.Direction;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.index.Index;

/** 审计集合索引的响应式启动初始化. */
@Configuration
public class ReactiveMongoConfiguration {
  /**
   * 创建等待索引就绪的启动组件，重复创建索引保持幂等.
   *
   * @param mongo 响应式 MongoDB 模板
   * @return 索引初始化组件
   */
  @Bean
  ReactiveAuditIndexInitializer reactiveAuditIndexInitializer(ReactiveMongoTemplate mongo) {
    return new ReactiveAuditIndexInitializer(
        mongo,
        new Index()
            .on("scopeDepartmentId", Direction.ASC)
            .on("occurredAt", Direction.DESC)
            .named("dept_time"),
        new Index()
            .on("eventType", Direction.ASC)
            .on("outcome", Direction.ASC)
            .on("occurredAt", Direction.DESC)
            .named("type_outcome_time"),
        new Index()
            .on("actorId", Direction.ASC)
            .on("occurredAt", Direction.DESC)
            .named("actor_time"),
        new Index().on("occurredAt", Direction.DESC).on("_id", Direction.ASC).named("time_id"));
  }
}
