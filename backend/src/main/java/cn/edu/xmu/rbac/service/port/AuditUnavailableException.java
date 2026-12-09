package cn.edu.xmu.rbac.service.port;

/** 审计存储不可用时抛出，调用方必须放弃当前业务写入. */
public class AuditUnavailableException extends BusinessException {
  /** 创建固定的 503 审计不可用异常. */
  public AuditUnavailableException() {
    super(503, "AUDIT_UNAVAILABLE", "审计服务暂不可用");
  }
}
