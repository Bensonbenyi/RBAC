package cn.edu.xmu.rbac.service.port;

import java.time.Instant;
import java.util.Map;

/**
 * 一条审计事件的业务字段；请求标识、客户端地址和耗时由共享记录器补充.
 *
 * @param occurredAt 事件发生时间
 * @param eventType 事件类型
 * @param outcome 结果 SUCCESS、DENY 或 ERROR
 * @param actorId 操作者编号
 * @param actorUsername 操作者登录账号
 * @param actorDepartmentId 操作者所属部门编号
 * @param targetSystem 目标系统
 * @param scopeDepartmentId 事件所属部门；系统级事件为 null
 * @param action 用例或 HTTP 动作
 * @param targetType 目标类型
 * @param targetId 目标主键
 * @param before 变更前白名单字段
 * @param after 变更后白名单字段
 * @param reasonCode 失败原因码
 * @param durationMs 操作耗时，毫秒
 */
public record AuditEvent(
    Instant occurredAt,
    String eventType,
    String outcome,
    Long actorId,
    String actorUsername,
    Long actorDepartmentId,
    String targetSystem,
    Long scopeDepartmentId,
    String action,
    String targetType,
    String targetId,
    Map<String, Object> before,
    Map<String, Object> after,
    String reasonCode,
    Long durationMs) {

  /**
   * 创建事件构造器，发生时间在构造时确定.
   *
   * @return 可链式设置字段的构造器
   */
  public static Builder builder() {
    return new Builder();
  }

  /** 审计事件的可选字段构造器. */
  public static final class Builder {
    private String eventType;
    private String outcome;
    private Long actorId;
    private String actorUsername;
    private Long actorDepartmentId;
    private String targetSystem;
    private Long scopeDepartmentId;
    private String action;
    private String targetType;
    private String targetId;
    private Map<String, Object> before;
    private Map<String, Object> after;
    private String reasonCode;
    private Long durationMs;

    private Builder() {}

    /**
     * 设置事件类型与结果.
     *
     * @param type 事件类型
     * @param result 结果 SUCCESS、DENY 或 ERROR
     * @return 当前构造器
     */
    public Builder event(String type, String result) {
      this.eventType = type;
      this.outcome = result;
      return this;
    }

    /**
     * 设置操作者身份.
     *
     * @param id 操作者编号
     * @param username 操作者登录账号
     * @param departmentId 操作者所属部门编号
     * @return 当前构造器
     */
    public Builder actor(Long id, String username, Long departmentId) {
      this.actorId = id;
      this.actorUsername = username;
      this.actorDepartmentId = departmentId;
      return this;
    }

    /**
     * 设置目标系统.
     *
     * @param system 目标系统标识
     * @return 当前构造器
     */
    public Builder targetSystem(String system) {
      this.targetSystem = system;
      return this;
    }

    /**
     * 设置事件所属部门.
     *
     * @param departmentId 部门编号；系统级事件为 null
     * @return 当前构造器
     */
    public Builder scope(Long departmentId) {
      this.scopeDepartmentId = departmentId;
      return this;
    }

    /**
     * 设置用例或 HTTP 动作.
     *
     * @param name 动作名称
     * @return 当前构造器
     */
    public Builder action(String name) {
      this.action = name;
      return this;
    }

    /**
     * 设置目标类型与主键.
     *
     * @param type 目标类型
     * @param id 目标主键
     * @return 当前构造器
     */
    public Builder target(String type, String id) {
      this.targetType = type;
      this.targetId = id;
      return this;
    }

    /**
     * 设置变更前后字段.
     *
     * @param previous 变更前白名单字段
     * @param current 变更后白名单字段
     * @return 当前构造器
     */
    public Builder changes(Map<String, Object> previous, Map<String, Object> current) {
      this.before = previous;
      this.after = current;
      return this;
    }

    /**
     * 设置失败原因码.
     *
     * @param code 原因码
     * @return 当前构造器
     */
    public Builder reason(String code) {
      this.reasonCode = code;
      return this;
    }

    /**
     * 设置操作耗时.
     *
     * @param millis 毫秒数
     * @return 当前构造器
     */
    public Builder duration(long millis) {
      this.durationMs = millis;
      return this;
    }

    /**
     * 生成不可变事件，发生时间取当前时刻.
     *
     * @return 审计事件
     */
    public AuditEvent build() {
      return new AuditEvent(
          Instant.now(),
          eventType,
          outcome,
          actorId,
          actorUsername,
          actorDepartmentId,
          targetSystem,
          scopeDepartmentId,
          action,
          targetType,
          targetId,
          before,
          after,
          reasonCode,
          durationMs);
    }
  }
}
