package cn.edu.xmu.rbac.full.service;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterException;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.UnknownConstraintTypeException;
import cn.edu.xmu.rbac.full.audit.ReactiveAuditRecorder;
import cn.edu.xmu.rbac.full.persistence.ConstraintR2dbcRepository;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Service;
import org.springframework.transaction.reactive.TransactionalOperator;
import reactor.core.publisher.Mono;

/** RBAC2 约束定义的响应式查询与维护服务. */
@Service
public class ReactiveConstraintManagementService {
  private static final String PERMISSION = "constraint.manage";
  private static final String KEY_CONSTRAINT = "uk_rbac_constraint_key";
  private static final Set<String> RELATIONS = Set.of("USER_ROLE", "ROLE_PERMISSION");
  private static final Set<String> SCOPES = Set.of("GLOBAL", "DEPARTMENT", "SYSTEM");

  private final ConstraintR2dbcRepository repository;
  private final ReactiveAccessPolicy access;
  private final ConstraintRegistry constraints;
  private final ConstraintParameterRegistry parameters;
  private final ReactiveAuditRecorder audit;
  private final TransactionalOperator transactions;

  /**
   * 注入约束仓储、权限检查、两个注册表、审计和事务组件.
   *
   * @param repository 约束定义仓储
   * @param access 权限检查组件
   * @param constraints 约束求值策略注册表
   * @param parameters 参数解析器注册表
   * @param audit 审计记录器
   * @param transactions 响应式事务操作器
   */
  public ReactiveConstraintManagementService(
      ConstraintR2dbcRepository repository,
      ReactiveAccessPolicy access,
      ConstraintRegistry constraints,
      ConstraintParameterRegistry parameters,
      ReactiveAuditRecorder audit,
      TransactionalOperator transactions) {
    this.repository = repository;
    this.access = access;
    this.constraints = constraints;
    this.parameters = parameters;
    this.audit = audit;
    this.transactions = transactions;
  }

  /**
   * 分页查询约束定义.
   *
   * @param actor 当前身份
   * @param relationType 关系类型过滤；空白表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 约束分页
   */
  public Mono<Data.Page<Data.Constraint>> list(
      Data.Identity actor, String relationType, Boolean enabled, int page, int size) {
    String relation = relationType == null || relationType.isBlank() ? null : relationType;
    return access
        .require(actor, PERMISSION)
        .then(
            Mono.zip(
                repository.page(relation, enabled, size, (long) page * size).collectList(),
                repository.count(relation, enabled),
                (items, total) -> new Data.Page<>(items, page, size, total)));
  }

  /**
   * 读取单条约束定义.
   *
   * @param actor 当前身份
   * @param id 约束编号
   * @return 约束定义
   */
  public Mono<Data.Constraint> get(Data.Identity actor, Long id) {
    return access
        .require(actor, PERMISSION)
        .then(repository.findById(id).switchIfEmpty(Mono.error(BusinessException.missing())));
  }

  /**
   * 校验参数并创建约束定义，成功审计与写入同一事务.
   *
   * @param actor 当前身份
   * @param command 约束数据
   * @return 已保存的约束
   */
  public Mono<Data.Constraint> create(Data.Identity actor, Data.Constraint command) {
    return access
        .require(actor, PERMISSION)
        .then(repository.keyExists(command.key()))
        .flatMap(
            exists -> {
              if (exists) {
                return Mono.error(
                    new BusinessException(409, "CONSTRAINT_KEY_EXISTS", "约束标识已存在"));
              }
              return Mono.defer(
                  () -> {
                    Map<String, Object> parsed =
                        validate(
                            command.type(),
                            command.relationType(),
                            command.scopeType(),
                            command.scopeRef(),
                            command.parameters(),
                            command.key(),
                            command.name(),
                            null,
                            command.enabled());
                    Data.Constraint pending =
                        new Data.Constraint(
                            null,
                            command.key(),
                            command.name(),
                            command.type(),
                            command.relationType(),
                            command.scopeType(),
                            command.scopeRef(),
                            parsed,
                            command.enabled(),
                            command.description());
                    return transactions
                        .transactional(
                            repository
                                .create(pending)
                                .flatMap(id -> repository.findById(id))
                                .switchIfEmpty(Mono.error(BusinessException.missing()))
                                .flatMap(
                                    created ->
                                        record(
                                                actor,
                                                AuditEventTypes.CONSTRAINT_CREATED,
                                                "createConstraint",
                                                null,
                                                created)
                                            .thenReturn(created)))
                        .onErrorMap(this::mapCreateError);
                  });
            });
  }

  /**
   * 将唯一键冲突转换为约束标识已存在.
   *
   * @param error 原始异常
   * @return 映射后的异常
   */
  private Throwable mapCreateError(Throwable error) {
    if (error instanceof BusinessException) {
      return error;
    }
    Throwable current = error;
    for (int depth = 0; current != null && depth < 16; depth++) {
      String message = current.getMessage();
      if (message != null && message.contains(KEY_CONSTRAINT)) {
        return new BusinessException(409, "CONSTRAINT_KEY_EXISTS", "约束标识已存在");
      }
      current = current.getCause();
    }
    return error;
  }

  /**
   * 修改名称、参数、启用状态或说明，写入与审计同一事务.
   *
   * @param actor 当前身份
   * @param id 约束编号
   * @param command 可替换字段
   * @return 完成信号
   */
  public Mono<Void> update(Data.Identity actor, Long id, Data.ConstraintPatch command) {
    return access
        .require(actor, PERMISSION)
        .then(repository.findById(id).switchIfEmpty(Mono.error(BusinessException.missing())))
        .flatMap(
            current ->
                Mono.defer(
                    () -> {
                      String name = command.name() != null ? command.name() : current.name();
                      Map<String, Object> raw =
                          command.parameters() != null
                              ? command.parameters()
                              : current.parameters();
                      boolean enabled =
                          command.enabled() != null ? command.enabled() : current.enabled();
                      String description =
                          command.description() != null
                              ? command.description()
                              : current.description();
                      Map<String, Object> parsed =
                          validate(
                              current.type(),
                              current.relationType(),
                              current.scopeType(),
                              current.scopeRef(),
                              raw,
                              current.key(),
                              name,
                              id,
                              enabled);
                      Data.Constraint updated =
                          new Data.Constraint(
                              id,
                              current.key(),
                              name,
                              current.type(),
                              current.relationType(),
                              current.scopeType(),
                              current.scopeRef(),
                              parsed,
                              enabled,
                              description);
                      return transactions.transactional(
                          repository
                              .update(updated)
                              .then(
                                  record(
                                      actor,
                                      AuditEventTypes.CONSTRAINT_UPDATED,
                                      "updateConstraint",
                                      current,
                                      updated)));
                    }));
  }

  /**
   * 删除约束定义并写入审计.
   *
   * @param actor 当前身份
   * @param id 约束编号
   * @return 完成信号
   */
  public Mono<Void> delete(Data.Identity actor, Long id) {
    return access
        .require(actor, PERMISSION)
        .then(repository.findById(id).switchIfEmpty(Mono.error(BusinessException.missing())))
        .flatMap(
            current ->
                transactions.transactional(
                    repository
                        .delete(id)
                        .then(
                            record(
                                actor,
                                AuditEventTypes.CONSTRAINT_DELETED,
                                "deleteConstraint",
                                current,
                                null))));
  }

  /**
   * 校验结构、解析参数并交给类型实现检查兼容性.
   *
   * @param type 约束类型
   * @param relationType 关系类型
   * @param scopeType 作用域类型
   * @param scopeRef 作用域编号
   * @param raw 原始参数
   * @param key 稳定标识
   * @param name 展示名称
   * @param id 约束编号，新建时为 null
   * @param enabled 是否参与求值
   * @return 规范化参数
   */
  private Map<String, Object> validate(
      String type,
      String relationType,
      String scopeType,
      Long scopeRef,
      Map<String, Object> raw,
      String key,
      String name,
      Long id,
      boolean enabled) {
    RelationConstraint implementation;
    ConstraintParameterParser parser;
    try {
      implementation = constraints.require(type);
      parser = parameters.require(type);
    } catch (UnknownConstraintTypeException e) {
      throw new BusinessException(400, "UNKNOWN_CONSTRAINT_TYPE", "未注册的约束类型：" + type);
    }
    requireStructure(relationType, scopeType, scopeRef);
    try {
      Map<String, Object> parsed = parser.parse(raw);
      implementation.validateDefinition(
          new ConstraintDefinition(
              id, key, name, type, relationType, scopeType, scopeRef, parsed, enabled));
      return parsed;
    } catch (ConstraintParameterException e) {
      throw new BusinessException(
          400, "INVALID_CONSTRAINT_PARAMETERS", "参数 " + e.field() + "：" + e.getMessage());
    }
  }

  /**
   * 校验关系、作用域及编号组合.
   *
   * @param relationType 关系类型
   * @param scopeType 作用域类型
   * @param scopeRef 作用域编号
   */
  private static void requireStructure(String relationType, String scopeType, Long scopeRef) {
    if (!RELATIONS.contains(relationType)) {
      throw invalid("relationType", "必须是 USER_ROLE 或 ROLE_PERMISSION");
    }
    if (!SCOPES.contains(scopeType)) {
      throw invalid("scopeType", "必须是 GLOBAL、DEPARTMENT 或 SYSTEM");
    }
    if ("GLOBAL".equals(scopeType)) {
      if (scopeRef != null) {
        throw invalid("scopeRef", "GLOBAL 作用域不能指定编号");
      }
    } else if (scopeRef == null || scopeRef <= 0) {
      throw invalid("scopeRef", "非全局作用域必须指定正整数编号");
    }
    if ("SYSTEM".equals(scopeType) && !"ROLE_PERMISSION".equals(relationType)) {
      throw invalid("scopeType", "系统作用域只适用于角色权限关系");
    }
  }

  /**
   * 写入约束定义变更审计.
   *
   * @param actor 当前身份
   * @param eventType 事件类型
   * @param action 用例动作
   * @param before 变更前定义
   * @param after 变更后定义
   * @return 审计写入完成信号
   */
  private Mono<Void> record(
      Data.Identity actor,
      String eventType,
      String action,
      Data.Constraint before,
      Data.Constraint after) {
    Data.Constraint target = after == null ? before : after;
    return audit.record(
        AuditEvent.builder()
            .event(eventType, AuditEventTypes.SUCCESS)
            .actor(actor.userId(), null, actor.departmentId())
            .targetSystem(actor.systemKey())
            .scope(scopeOf(target))
            .action(action)
            .target("CONSTRAINT", String.valueOf(target.id()))
            .changes(fields(before), fields(after))
            .build());
  }

  /**
   * 部门作用域的约束归入部门事件，其余为系统级.
   *
   * @param constraint 约束定义
   * @return 部门编号或 null
   */
  private static Long scopeOf(Data.Constraint constraint) {
    return "DEPARTMENT".equals(constraint.scopeType()) ? constraint.scopeRef() : null;
  }

  /**
   * 约束定义的白名单字段.
   *
   * @param constraint 约束定义
   * @return 字段映射；输入为 null 时返回 null
   */
  private static Map<String, Object> fields(Data.Constraint constraint) {
    if (constraint == null) {
      return null;
    }
    Map<String, Object> fields = new LinkedHashMap<>();
    fields.put("constraintKey", constraint.key());
    fields.put("constraintName", constraint.name());
    fields.put("constraintType", constraint.type());
    fields.put("relationType", constraint.relationType());
    fields.put("scopeType", constraint.scopeType());
    fields.put("scopeRef", constraint.scopeRef());
    fields.put("enabled", constraint.enabled());
    fields.put("parameters", constraint.parameters());
    return fields;
  }

  /**
   * 构造参数错误.
   *
   * @param field 出错字段
   * @param message 说明
   * @return 400 业务异常
   */
  private static BusinessException invalid(String field, String message) {
    return new BusinessException(
        400, "INVALID_CONSTRAINT_PARAMETERS", "参数 " + field + "：" + message);
  }
}
