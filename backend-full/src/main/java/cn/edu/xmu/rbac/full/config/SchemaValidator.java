package cn.edu.xmu.rbac.full.config;

import java.time.Duration;
import java.util.List;
import org.springframework.context.SmartLifecycle;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Component;

/** 启动时验证共享数据库已由 MVC 服务的 Flyway 完整迁移，缺失即启动失败. */
@Component
public class SchemaValidator implements SmartLifecycle {
  private static final List<String> TABLES =
      List.of(
          "department",
          "app_user",
          "role",
          "department_role",
          "business_system",
          "permission",
          "user_role",
          "role_permission",
          "role_inheritance",
          "login_session",
          "rbac_constraint");
  private static final List<String> COLUMNS =
      List.of(
          "app_user.password_hash",
          "app_user.user_hmac",
          "user_role.hmac",
          "role_permission.hmac",
          "rbac_constraint.constraint_key",
          "rbac_constraint.constraint_type",
          "rbac_constraint.relation_type",
          "rbac_constraint.scope_type",
          "rbac_constraint.scope_ref",
          "rbac_constraint.parameters",
          "rbac_constraint.enabled");

  private final DatabaseClient db;
  private volatile boolean running;

  /**
   * 注入响应式数据库客户端.
   *
   * @param db R2DBC 客户端
   */
  public SchemaValidator(DatabaseClient db) {
    this.db = db;
  }

  /**
   * 校验表与关键列存在，缺失时抛异常阻止启动.
   */
  @Override
  public void start() {
    Long tables =
        db.sql(
                "SELECT COUNT(*) AS total FROM information_schema.tables"
                    + " WHERE table_schema = DATABASE() AND table_name IN"
                    + " ('department','app_user','role','department_role','business_system','permission',"
                    + "'user_role','role_permission','role_inheritance','login_session',"
                    + "'rbac_constraint')")
            .map((row, meta) -> {
              Object value = row.get("total");
              return value instanceof Number number
                  ? number.longValue()
                  : Long.parseLong(String.valueOf(value));
            })
            .one()
            .block(Duration.ofSeconds(10));
    if (tables == null || tables != TABLES.size()) {
      throw new IllegalStateException("SCHEMA_INVALID: 缺少满血模型所需表，请先由 MVC 服务完成迁移");
    }
    Long columns =
        db.sql(
                "SELECT COUNT(*) AS total FROM information_schema.columns"
                    + " WHERE table_schema = DATABASE() AND CONCAT(table_name, '.', column_name) IN"
                    + " ('app_user.password_hash','app_user.user_hmac','user_role.hmac',"
                    + "'role_permission.hmac','rbac_constraint.constraint_key',"
                    + "'rbac_constraint.constraint_type','rbac_constraint.relation_type',"
                    + "'rbac_constraint.scope_type','rbac_constraint.scope_ref',"
                    + "'rbac_constraint.parameters','rbac_constraint.enabled')")
            .map((row, meta) -> {
              Object value = row.get("total");
              return value instanceof Number number
                  ? number.longValue()
                  : Long.parseLong(String.valueOf(value));
            })
            .one()
            .block(Duration.ofSeconds(10));
    if (columns == null || columns != COLUMNS.size()) {
      throw new IllegalStateException("SCHEMA_INVALID: 缺少满血模型所需列，请先由 MVC 服务完成迁移");
    }
    running = true;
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
   * 早于 Web 服务器接受请求之前执行校验.
   *
   * @return 生命周期阶段
   */
  @Override
  public int getPhase() {
    return Integer.MIN_VALUE + 2;
  }
}
