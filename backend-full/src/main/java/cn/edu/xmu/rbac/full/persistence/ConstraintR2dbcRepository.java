package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.full.persistence.Rows.ConstraintRow;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** RBAC2 约束定义的 R2DBC 读写. */
@Repository
public class ConstraintR2dbcRepository {
  private static final String COLUMNS =
      "id, constraint_key, name, constraint_type, relation_type, scope_type, scope_ref,"
          + " parameters, enabled, description";
  private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {};

  private final DatabaseClient db;
  private final JsonMapper json = JsonMapper.builder().build();

  /**
   * 注入响应式数据库客户端.
   *
   * @param db R2DBC 查询入口
   */
  public ConstraintR2dbcRepository(DatabaseClient db) {
    this.db = db;
  }

  /**
   * 将行转换为共享约束数据.
   *
   * @param row 约束行
   * @return 约束数据
   */
  private Data.Constraint data(ConstraintRow row) {
    Map<String, Object> parameters;
    try {
      parameters = row.parametersJson() == null ? Map.of() : json.readValue(row.parametersJson(), MAP_TYPE);
    } catch (RuntimeException e) {
      throw new IllegalStateException("约束参数不是合法 JSON", e);
    }
    return new Data.Constraint(
        row.id(),
        row.key(),
        row.name(),
        row.type(),
        row.relationType(),
        row.scopeType(),
        row.scopeRef(),
        parameters,
        row.enabled(),
        row.description());
  }

  /**
   * 分页查询约束定义，按编号升序.
   *
   * @param relationType 关系类型过滤；null 表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页约束
   */
  public Flux<Data.Constraint> page(String relationType, Boolean enabled, int limit, long offset) {
    List<String> conditions = new ArrayList<>();
    if (relationType != null) {
      conditions.add("relation_type = :relationType");
    }
    if (enabled != null) {
      conditions.add("enabled = :enabled");
    }
    String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    String sql = "SELECT " + COLUMNS + " FROM rbac_constraint" + where + " ORDER BY id LIMIT :limit OFFSET :offset";
    var spec = bindFilters(db.sql(sql), relationType, enabled).bind("limit", limit).bind("offset", offset);
    return spec.map(Rows.constraintMapper()).all().map(this::data);
  }

  /**
   * 统计约束定义数量.
   *
   * @param relationType 关系类型过滤；null 表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @return 约束总数
   */
  public Mono<Long> count(String relationType, Boolean enabled) {
    List<String> conditions = new ArrayList<>();
    if (relationType != null) {
      conditions.add("relation_type = :relationType");
    }
    if (enabled != null) {
      conditions.add("enabled = :enabled");
    }
    String where = conditions.isEmpty() ? "" : " WHERE " + String.join(" AND ", conditions);
    return bindFilters(
            db.sql("SELECT COUNT(*) AS total FROM rbac_constraint" + where), relationType, enabled)
        .map((row, meta) -> Rows.number(row, "total"))
        .one();
  }

  /**
   * 绑定可选筛选参数.
   *
   * @param spec 语句规格
   * @param relationType 关系类型过滤
   * @param enabled 启用状态过滤
   * @return 已绑定筛选参数的语句规格
   */
  private static DatabaseClient.GenericExecuteSpec bindFilters(
      DatabaseClient.GenericExecuteSpec spec, String relationType, Boolean enabled) {
    if (relationType != null) {
      spec = spec.bind("relationType", relationType);
    }
    if (enabled != null) {
      spec = spec.bind("enabled", enabled ? 1 : 0);
    }
    return spec;
  }

  /**
   * 按编号读取约束定义.
   *
   * @param id 约束编号
   * @return 约束；不存在时为空
   */
  public Mono<Data.Constraint> findById(Long id) {
    return db.sql("SELECT " + COLUMNS + " FROM rbac_constraint WHERE id = :id")
        .bind("id", id)
        .map(Rows.constraintMapper())
        .one()
        .map(this::data);
  }

  /**
   * 判断稳定标识是否已存在.
   *
   * @param key 稳定标识
   * @return 存在时为 true
   */
  public Mono<Boolean> keyExists(String key) {
    return db.sql("SELECT COUNT(*) AS total FROM rbac_constraint WHERE constraint_key = :key")
        .bind("key", key)
        .map((row, meta) -> Rows.number(row, "total") > 0)
        .one();
  }

  /**
   * 保存新建约束定义并返回生成的编号.
   *
   * @param constraint 约束数据
   * @return 新约束编号
   */
  public Mono<Long> create(Data.Constraint constraint) {
    String parameters = json.writeValueAsString(constraint.parameters());
    String sql =
        "INSERT INTO rbac_constraint(constraint_key, name, constraint_type, relation_type,"
            + " scope_type, scope_ref, parameters, enabled, description)"
            + " VALUES (:key, :name, :type, :relationType, :scopeType, :scopeRef,"
            + " CAST(:parameters AS JSON), :enabled, :description)";
    var spec =
        db.sql(sql)
            .bind("key", constraint.key())
            .bind("name", constraint.name())
            .bind("type", constraint.type())
            .bind("relationType", constraint.relationType())
            .bind("scopeType", constraint.scopeType())
            .bind("parameters", parameters)
            .bind("enabled", constraint.enabled() ? 1 : 0);
    if (constraint.description() == null) {
      spec = spec.bindNull("description", String.class);
    } else {
      spec = spec.bind("description", constraint.description());
    }
    if (constraint.scopeRef() == null) {
      spec = spec.bindNull("scopeRef", Long.class);
    } else {
      spec = spec.bind("scopeRef", constraint.scopeRef());
    }
    return spec.then().then(lastInsertId());
  }

  /**
   * 读取当前连接的上一次自增主键.
   *
   * @return 自增主键
   */
  private Mono<Long> lastInsertId() {
    return db.sql("SELECT LAST_INSERT_ID() AS id")
        .map((row, meta) -> Rows.lastInsertId(row))
        .one();
  }

  /**
   * 更新可修改字段.
   *
   * @param constraint 包含编号和完整新值的约束数据
   * @return 更新完成信号
   */
  public Mono<Void> update(Data.Constraint constraint) {
    String parameters = json.writeValueAsString(constraint.parameters());
    var spec =
        db.sql(
                "UPDATE rbac_constraint SET name = :name, parameters = CAST(:parameters AS JSON),"
                    + " enabled = :enabled, description = :description WHERE id = :id")
            .bind("name", constraint.name())
            .bind("parameters", parameters)
            .bind("enabled", constraint.enabled() ? 1 : 0)
            .bind("id", constraint.id());
    if (constraint.description() == null) {
      spec = spec.bindNull("description", String.class);
    } else {
      spec = spec.bind("description", constraint.description());
    }
    return spec.then();
  }

  /**
   * 删除约束定义.
   *
   * @param id 约束编号
   * @return 删除完成信号
   */
  public Mono<Void> delete(Long id) {
    return db.sql("DELETE FROM rbac_constraint WHERE id = :id").bind("id", id).then();
  }

  /**
   * 读取某类关系的全部启用约束，按编号升序.
   *
   * @param relationType 关系类型
   * @return 约束内核定义
   */
  public Flux<ConstraintDefinition> definitions(String relationType) {
    return db.sql(
            "SELECT "
                + COLUMNS
                + " FROM rbac_constraint WHERE relation_type = :relationType"
                + " AND enabled = 1 ORDER BY id")
        .bind("relationType", relationType)
        .map(Rows.constraintMapper())
        .all()
        .map(this::data)
        .map(
            constraint ->
                new ConstraintDefinition(
                    constraint.id(),
                    constraint.key(),
                    constraint.name(),
                    constraint.type(),
                    constraint.relationType(),
                    constraint.scopeType(),
                    constraint.scopeRef(),
                    constraint.parameters(),
                    constraint.enabled()));
  }
}
