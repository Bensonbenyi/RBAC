package cn.edu.xmu.rbac.service.port;

import java.util.Set;

/** 审计事件类型与结果的封闭词表；写入前用于拒绝拼写错误的事件. */
public final class AuditEventTypes {
  public static final String LOGIN_SUCCESS = "LOGIN_SUCCESS";
  public static final String LOGIN_FAILURE = "LOGIN_FAILURE";
  public static final String LOGOUT = "LOGOUT";
  public static final String PASSWORD_CHANGED = "PASSWORD_CHANGED";
  public static final String USER_ROLE_ASSIGNED = "USER_ROLE_ASSIGNED";
  public static final String USER_ROLE_REVOKED = "USER_ROLE_REVOKED";
  public static final String ROLE_PERMISSION_GRANTED = "ROLE_PERMISSION_GRANTED";
  public static final String ROLE_PERMISSION_REVOKED = "ROLE_PERMISSION_REVOKED";
  public static final String ROLE_INHERITANCE_ADDED = "ROLE_INHERITANCE_ADDED";
  public static final String ROLE_INHERITANCE_REMOVED = "ROLE_INHERITANCE_REMOVED";
  public static final String CONSTRAINT_CREATED = "CONSTRAINT_CREATED";
  public static final String CONSTRAINT_UPDATED = "CONSTRAINT_UPDATED";
  public static final String CONSTRAINT_DELETED = "CONSTRAINT_DELETED";
  public static final String AUTHORIZATION_DENIED = "AUTHORIZATION_DENIED";
  public static final String INTEGRITY_VIOLATION = "INTEGRITY_VIOLATION";
  public static final String AUDIT_UNAVAILABLE = "AUDIT_UNAVAILABLE";

  public static final String SUCCESS = "SUCCESS";
  public static final String DENY = "DENY";
  public static final String ERROR = "ERROR";

  /** 允许写入的完整事件类型集合. */
  public static final Set<String> ALL =
      Set.of(
          LOGIN_SUCCESS,
          LOGIN_FAILURE,
          LOGOUT,
          PASSWORD_CHANGED,
          USER_ROLE_ASSIGNED,
          USER_ROLE_REVOKED,
          ROLE_PERMISSION_GRANTED,
          ROLE_PERMISSION_REVOKED,
          ROLE_INHERITANCE_ADDED,
          ROLE_INHERITANCE_REMOVED,
          CONSTRAINT_CREATED,
          CONSTRAINT_UPDATED,
          CONSTRAINT_DELETED,
          AUTHORIZATION_DENIED,
          INTEGRITY_VIOLATION,
          AUDIT_UNAVAILABLE);

  /** 允许写入的三种结果. */
  public static final Set<String> OUTCOMES = Set.of(SUCCESS, DENY, ERROR);

  private AuditEventTypes() {}
}
