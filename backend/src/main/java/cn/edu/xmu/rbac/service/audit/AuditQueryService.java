package cn.edu.xmu.rbac.service.audit;

import cn.edu.xmu.rbac.service.port.AuditLogStore;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import cn.edu.xmu.rbac.service.port.AuditLogStore.Filter;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

/** 审计查询、部门范围收敛与 CSV 导出. */
@Service
public class AuditQueryService {
  /** 单次导出的最大行数. */
  public static final int MAX_EXPORT_ROWS = 10_000;

  private static final String CSV_HEADER =
      "occurredAt,eventType,outcome,actorId,actorUsername,actorDepartmentId,"
          + "targetSystem,action,targetType,targetId,reasonCode,requestId";
  private static final DateTimeFormatter FILE_DATE =
      DateTimeFormatter.ofPattern("yyyyMMdd").withZone(ZoneId.of("Asia/Shanghai"));

  private final AuditLogStore store;
  private final AccessPolicy access;

  /**
   * 注入审计查询端口和授权检查.
   *
   * @param store 审计只读查询端口
   * @param access 检查目标许可的组件
   */
  public AuditQueryService(AuditLogStore store, AccessPolicy access) {
    this.store = store;
    this.access = access;
  }

  /**
   * 导出文件名和 CSV 内容.
   *
   * @param filename 附件文件名
   * @param content CSV 文本
   */
  public record Export(String filename, String content) {}

  /**
   * 按权限和部门范围分页查询审计记录.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param filter 用户输入的筛选条件
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  public Data.Page<Entry> list(Data.Identity actor, Filter filter, int page, int size) {
    requirePage(page, size);
    Optional<Filter> scoped = scoped(actor, filter);
    if (scoped.isEmpty()) {
      return new Data.Page<>(List.of(), page, size, 0);
    }
    Filter resolved = scoped.get();
    try {
      long total = store.count(resolved);
      return new Data.Page<>(store.find(resolved, page * size, size), page, size, total);
    } catch (DataAccessException e) {
      throw new AuditUnavailableException();
    }
  }

  /**
   * 导出当前筛选结果，最多一万行.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param filter 用户输入的筛选条件
   * @return 附件文件名和 CSV 文本
   */
  public Export export(Data.Identity actor, Filter filter) {
    Optional<Filter> scoped = scoped(actor, filter);
    if (scoped.isEmpty()) {
      return new Export(filename(), CSV_HEADER + "\n");
    }
    Filter resolved = scoped.get();
    try {
      long total = store.count(resolved);
      if (total > MAX_EXPORT_ROWS) {
        throw new BusinessException(400, "EXPORT_LIMIT_EXCEEDED", "导出最多一万行，请缩小范围");
      }
      StringBuilder csv = new StringBuilder(CSV_HEADER).append('\n');
      store
          .find(resolved, 0, MAX_EXPORT_ROWS)
          .forEach(entry -> csv.append(row(entry)).append('\n'));
      return new Export(filename(), csv.toString());
    } catch (DataAccessException e) {
      throw new AuditUnavailableException();
    }
  }

  /**
   * 检查查询权限并收窄部门范围.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param filter 用户输入的筛选条件
   * @return 带部门范围的筛选条件；无部门且无全量权限时为空
   */
  private Optional<Filter> scoped(Data.Identity actor, Filter filter) {
    access.requireAny(actor, "audit.view.all", "audit.view");
    boolean all = access.allowed(actor.userId(), "rbac", "audit.view.all");
    if (filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
      throw new BusinessException(400, "INVALID_ARGUMENT", "开始时间不能晚于结束时间");
    }
    if (all) {
      return Optional.of(filter);
    }
    if (actor.departmentId() == null) {
      return Optional.empty();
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
