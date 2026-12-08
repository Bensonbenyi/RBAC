package cn.edu.xmu.rbac.service.port;

/** 审计事件写入端口；MongoDB 实现将在审计阶段替换当前实现. */
public interface AuditRecorder {
  /**
   * 记录一条审计事件.
   *
   * @param event 只含主键、类型和结果的审计事件
   */
  void record(AuditEvent event);
}
