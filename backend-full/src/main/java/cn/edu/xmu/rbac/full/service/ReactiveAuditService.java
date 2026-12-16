package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.full.persistence.AuditReactiveRepository;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 审计查询、部门范围收敛与流式 CSV 导出. */
@Service
public class ReactiveAuditService {
  /** 单次导出的最大行数. */
  public static final int MAX_EXPORT_ROWS = 10_000;

  private static final String CSV_HEADER =
      "occurredAt,eventType,outcome,actorId,actorUsername,actorDepartmentId,"
          + "targetSystem,action,targetType,targetId,reasonCode,requestId";
  private static final DateTimeFormatter FILE_DATE =
      DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneId.of("Asia/Shanghai"));

  private final AuditReactiveRepository repository;
  private final ReactiveAccessPolicy access;

  /**
   * 注入审计查询仓储和权限检查.
   *
   * @param repository 响应式审计查询仓储
   * @param access 授权检查组件
   */
  public ReactiveAuditService(AuditReactiveRepository repository, ReactiveAccessPolicy access) {
    this.repository = repository;
    this.access = access;
  }

  /**
   * 流式导出结果，行文本逐行产生.
   *
   * @param filename 附件文件名
   * @param lines 表头与数据行组成的文本流
   */
  public record Export(String filename, Flux<String> lines) {}

  /**
   * 按权限和部门范围分页查询审计记录.
   *
   * @param actor 当前已认证身份
   * @param filter 用户筛选条件
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 分页结果
   */
  public Mono<Data.Page<Entry>> list(Data.Identity actor, Filter filter, int page, int size) {
    requirePage(page, size);
    return scoped(actor, filter)
        .flatMap(
            scoped -> {
              if (scoped.isEmpty()) {
                return Mono.just(new Data.Page<>(List.of(), page, size, 0));
              }
              Filter resolved = scoped.get();
              return repository
                  .count(resolved)
                  .onErrorMap(this::auditError)
                  .flatMap(
                      total ->
                          repository
                              .find(resolved, page * size, size)
                              .collectList()
                              .onErrorMap(this::auditError)
                              .map(items -> new Data.Page<>(items, page, size, total)));
            });
  }

  /**
   * 导出当前筛选结果，最多一万行，行内容惰性产生.
   *
   * @param actor 当前已认证身份
   * @param filter 用户筛选条件
   * @return 文件名和行文本流
   */
  public Mono<Export> export(Data.Identity actor, Filter filter) {
    return scoped(actor, filter)
        .flatMap(
            scoped -> {
              if (scoped.isEmpty()) {
                return Mono.just(new Export(filename(), Flux.just(CSV_HEADER + "\n")));
              }
              Filter resolved = scoped.get();
              return repository
                  .count(resolved)
                  .onErrorMap(this::auditError)
                  .flatMap(
                      total -> {
                        if (total > MAX_EXPORT_ROWS) {
                          return Mono.error(
                              new BusinessException(
                                  400, "EXPORT_LIMIT_EXCEEDED", "导出最多一万行，请缩小范围"));
                        }
                        Flux<String> lines =
                            Flux.concat(
                                Flux.just(CSV_HEADER + "\n"),
                                repository
                                    .find(resolved, 0, MAX_EXPORT_ROWS)
                                    .onErrorMap(this::auditError)
                                    .map(entry -> row(entry) + "\n"));
                        return Mono.just(new Export(filename(), lines));
                      });
            });
  }

  /**
   * 将数据库/驱动异常映射为审计不可用，保留业务异常.
   *
   * @param error 原始异常
   * @return 映射后的异常
   */
  private Throwable auditError(Throwable error) {
    if (error instanceof BusinessException) {
      return error;
    }
    return new AuditUnavailableException();
  }

  /**
   * 检查查询权限并收窄部门范围.
   *
   * @param actor 当前已认证身份
   * @param filter 用户筛选条件
   * @return 带部门范围的筛选条件；无部门且无全量权限时为空
   */
  private Mono<Optional<Filter>> scoped(Data.Identity actor, Filter filter) {
    return access
        .requireAny(actor, "audit.view.all", "audit.view")
        .then(
            Mono.defer(
                () -> {
                  if (filter.from() != null
                      && filter.to() != null
                      && filter.from().isAfter(filter.to())) {
                    return Mono.error(
                        new BusinessException(400, "INVALID_ARGUMENT", "开始时间不能晚于结束时间"));
                  }
                  return access
                      .allowed(actor.userId(), "rbac", "audit.view.all")
                      .map(
                          all -> {
                            if (all) {
                              return Optional.of(filter);
                            }
                            if (actor.departmentId() == null) {
                              return Optional.<Filter>empty();
                            }
                            return Optional.of(
                                new Filter(
                                    filter.from(),
                                    filter.to(),
                                    filter.eventType(),
                                    filter.outcome(),
                                    filter.actor(),
                                    filter.targetType(),
                                    filter.targetId(),
                                    actor.departmentId()));
                          });
                }));
  }

  /**
   * 校验分页边界.
   *
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   */
  private static void requirePage(int page, int size) {
    if (page < 0 || size < 1 || size > 100) {
      throw new BusinessException(400, "INVALID_ARGUMENT", "分页参数超出范围");
    }
  }

  /**
   * 生成导出文件名.
   *
   * @return audit-YYYYMMDD.csv
   */
  private static String filename() {
    return "audit-" + FILE_DATE.format(Instant.now()) + ".csv";
  }

  /**
   * 一行 CSV，所有值为空的字段保留空列.
   *
   * @param entry 审计记录
   * @return 不含换行的 CSV 行
   */
  private static String row(Entry entry) {
    return String.join(
        ",",
        quote(entry.occurredAt() == null ? null : entry.occurredAt().toString()),
        quote(entry.eventType()),
        quote(entry.outcome()),
        quote(number(entry.actorId())),
        quote(entry.actorUsername()),
        quote(number(entry.actorDepartmentId())),
        quote(entry.targetSystem()),
        quote(entry.action()),
        quote(entry.targetType()),
        quote(entry.targetId()),
        quote(entry.reasonCode()),
        quote(entry.requestId()));
  }

  /**
   * 编号转字符串.
   *
   * @param value 编号
   * @return 编号文本；null 返回 null
   */
  private static String number(Long value) {
    return value == null ? null : value.toString();
  }

  /**
   * 用双引号包裹并转义内部引号，避免逗号和换行破坏列.
   *
   * @param value 原始值
   * @return CSV 字段
   */
  private static String quote(String value) {
    String text = value == null ? "" : value.replace("\"", "\"\"");
    if (!text.isEmpty() && "=+-@\t\r".indexOf(text.charAt(0)) >= 0) {
      text = "'" + text;
    }
    return "\"" + text + "\"";
  }
}
