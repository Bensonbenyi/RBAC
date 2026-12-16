package cn.edu.xmu.rbac.service.port;

import java.time.Instant;
import java.util.List;

/** 审计日志的只读查询端口. */
public interface AuditLogStore {
  /**
   * 查询条件；编号为空表示不过滤，scopeDepartmentId 为 null 表示不限部门.
   *
   * @param from 起始时间，包含
   * @param to 结束时间，包含
   * @param eventType 事件类型
   * @param outcome 结果
   * @param actor 操作者编号或登录账号
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param scopeDepartmentId 限定部门
   */
  record Filter(
      Instant from,
      Instant to,
      String eventType,
      String outcome,
      String actor,
      String targetType,
      String targetId,
      Long scopeDepartmentId) {}

  /**
   * 返回给查询接口的审计记录.
   *
   * @param id 文档编号
   * @param occurredAt 事件发生时间
   * @param eventType 事件类型
   * @param outcome 结果
   * @param actorId 操作者编号
   * @param actorUsername 操作者登录账号
   * @param actorDepartmentId 操作者所属部门编号
   * @param targetSystem 目标系统
   * @param action 用例或 HTTP 动作
   * @param targetType 目标类型
   * @param targetId 目标主键
   * @param reasonCode 失败原因码
   * @param requestId 请求标识
   * @param traceId 链路标识
   * @param clientIp 客户端地址
   * @param durationMs 操作耗时，毫秒
   */
  record Entry(
      String id,
      Instant occurredAt,
      String eventType,
      String outcome,
      Long actorId,
      String actorUsername,
      Long actorDepartmentId,
      String targetSystem,
      String action,
      String targetType,
      String targetId,
      String reasonCode,
      String requestId,
      String traceId,
      String clientIp,
      Long durationMs) {}

  /**
   * 统计符合条件的记录数.
   *
   * @param filter 查询条件
   * @return 记录数
   */
  long count(Filter filter);

  /**
   * 按时间倒序读取一页记录.
   *
   * @param filter 查询条件
   * @param skip 跳过的记录数
   * @param limit 最多返回的记录数
   * @return 当前页记录
   */
  List<Entry> find(Filter filter, int skip, int limit);
}
