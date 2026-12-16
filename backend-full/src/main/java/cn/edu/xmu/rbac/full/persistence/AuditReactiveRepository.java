package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.full.audit.ReactiveAuditDocument;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.data.mongodb.core.ReactiveMongoTemplate;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 用响应式 MongoDB 查询审计集合. */
@Repository
public class AuditReactiveRepository {
  private final ReactiveMongoTemplate mongo;

  /**
   * 注入响应式 MongoDB 操作入口.
   *
   * @param mongo MongoDB 操作入口
   */
  public AuditReactiveRepository(ReactiveMongoTemplate mongo) {
    this.mongo = mongo;
  }

  /**
   * 统计符合条件的审计记录数.
   *
   * @param filter 查询条件
   * @return 记录数
   */
  public Mono<Long> count(Filter filter) {
    return mongo.count(query(filter), ReactiveAuditDocument.class);
  }

  /**
   * 按时间倒序读取一页审计记录.
   *
   * @param filter 查询条件
   * @param skip 跳过的记录数
   * @param limit 最多返回的记录数
   * @return 当前页审计记录
   */
  public Flux<Entry> find(Filter filter, int skip, int limit) {
    Query query =
        query(filter)
            .with(
                Sort.by(Sort.Direction.DESC, "occurredAt").and(Sort.by(Sort.Direction.ASC, "_id")))
            .skip(skip)
            .limit(limit);
    return mongo.find(query, ReactiveAuditDocument.class).map(AuditReactiveRepository::entry);
  }

  /**
   * 组合所有非空查询条件.
   *
   * @param filter 查询条件
   * @return 可直接执行的查询
   */
  private static Query query(Filter filter) {
    List<Criteria> criteria = new ArrayList<>();
    if (filter.from() != null) {
      criteria.add(Criteria.where("occurredAt").gte(filter.from()));
    }
    if (filter.to() != null) {
      criteria.add(Criteria.where("occurredAt").lte(filter.to()));
    }
    if (present(filter.eventType())) {
      criteria.add(Criteria.where("eventType").is(filter.eventType()));
    }
    if (present(filter.outcome())) {
      criteria.add(Criteria.where("outcome").is(filter.outcome()));
    }
    if (present(filter.actor())) {
      criteria.add(actor(filter.actor().trim()));
    }
    if (present(filter.targetType())) {
      criteria.add(Criteria.where("targetType").is(filter.targetType()));
    }
    if (present(filter.targetId())) {
      criteria.add(Criteria.where("targetId").is(filter.targetId()));
    }
    if (filter.scopeDepartmentId() != null) {
      criteria.add(Criteria.where("scopeDepartmentId").is(filter.scopeDepartmentId()));
    }
    if (criteria.isEmpty()) {
      return new Query();
    }
    return new Query(new Criteria().andOperator(criteria));
  }

  /**
   * 操作者既可按登录账号也可按数字编号匹配.
   *
   * @param actor 操作者输入
   * @return 账号或编号任一命中的条件
   */
  private static Criteria actor(String actor) {
    List<Criteria> matches = new ArrayList<>();
    matches.add(Criteria.where("actorUsername").is(actor));
    try {
      matches.add(Criteria.where("actorId").is(Long.parseLong(actor)));
    } catch (NumberFormatException ignored) {
      // 非数字输入只按登录账号匹配。
    }
    return new Criteria().orOperator(matches);
  }

  /**
   * 判断筛选值是否非空白.
   *
   * @param value 筛选值
   * @return 存在且包含非空白字符时为 true
   */
  private static boolean present(String value) {
    return value != null && !value.isBlank();
  }

  /**
   * 审计文档转查询响应.
   *
   * @param document 审计文档
   * @return 查询响应记录
   */
  private static Entry entry(ReactiveAuditDocument document) {
    return new Entry(
        document.id(),
        document.occurredAt(),
        document.eventType(),
        document.outcome(),
        document.actorId(),
        document.actorUsername(),
        document.actorDepartmentId(),
        document.targetSystem(),
        document.action(),
        document.targetType(),
        document.targetId(),
        document.reasonCode(),
        document.requestId(),
        document.traceId(),
        document.clientIp(),
        document.durationMs());
  }
}
