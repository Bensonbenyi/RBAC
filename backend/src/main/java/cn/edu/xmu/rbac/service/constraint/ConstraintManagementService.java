package cn.edu.xmu.rbac.service.constraint;

import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterException;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterRegistry;
import cn.edu.xmu.rbac.core.constraint.ConstraintRegistry;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.UnknownConstraintTypeException;
import cn.edu.xmu.rbac.service.port.AuditEvent;
import cn.edu.xmu.rbac.service.port.AuditEventTypes;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.BusinessException;
import cn.edu.xmu.rbac.service.port.ConstraintStore;
import cn.edu.xmu.rbac.service.port.ConstraintUseCase;
import cn.edu.xmu.rbac.service.port.Data;
import cn.edu.xmu.rbac.service.security.AccessPolicy;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** 约束定义的查询与维护服务，类型相关逻辑全部委托注册表. */
@Service
@Transactional
public class ConstraintManagementService implements ConstraintUseCase {
  private static final String PERMISSION = "constraint.manage";
  private static final String KEY_CONSTRAINT = "uk_rbac_constraint_key";
  private static final Set<String> RELATIONS = Set.of("USER_ROLE", "ROLE_PERMISSION");
  private static final Set<String> SCOPES = Set.of("GLOBAL", "DEPARTMENT", "SYSTEM");

  private final ConstraintStore store;
  private final AccessPolicy access;
  private final ConstraintRegistry constraints;
  private final ConstraintParameterRegistry parameters;
  private final AuditRecorder audit;

  /**
   * 注入约束存储、权限检查和两个注册表.
   *
   * @param store 约束定义持久化端口
   * @param access 检查目标许可和部门归属的组件
   * @param constraints 约束求值策略注册表
   * @param parameters 参数解析器注册表
   * @param audit 审计事件写入端口
   */
  public ConstraintManagementService(
      ConstraintStore store,
      AccessPolicy access,
      ConstraintRegistry constraints,
      ConstraintParameterRegistry parameters,
      AuditRecorder audit) {
    this.store = store;
    this.access = access;
    this.constraints = constraints;
    this.parameters = parameters;
    this.audit = audit;
  }

  /**
   * 分页查询约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param relationType 关系类型过滤；空白表示不过滤
   * @param enabled 启用状态过滤；null 表示不过滤
   * @param page 从 0 开始的页号
   * @param size 每页记录数
   * @return 包含当前页记录及总数的分页结果
   */
  @Override
  public Data.Page<Data.Constraint> list(
      Data.Identity actor, String relationType, Boolean enabled, int page, int size) {
    access.require(actor, PERMISSION);
    String relation = relationType == null || relationType.isBlank() ? null : relationType;
    return store.constraints(relation, enabled, page, size);
  }

  /**
   * 读取单条约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   * @return 目标约束的数据
   */
  @Override
  public Data.Constraint get(Data.Identity actor, Long id) {
    access.require(actor, PERMISSION);
    return store.constraint(id);
  }

  /**
   * 创建约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param command 包含完整新值的约束数据
   * @return 已保存的约束数据
   */
  @Override
  public Data.Constraint create(Data.Identity actor, Data.Constraint command) {
    access.require(actor, PERMISSION);
    if (store.constraintKeyExists(command.key())) {
      throw new BusinessException(409, "CONSTRAINT_KEY_EXISTS", "约束标识已存在");
    }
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
    try {
      Data.Constraint created =
          store.createConstraint(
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
                  command.description()));
      record(actor, AuditEventTypes.CONSTRAINT_CREATED, "createConstraint", null, created);
      return created;
    } catch (DataIntegrityViolationException e) {
      String message = e.getMostSpecificCause().getMessage();
      if (message != null && message.contains(KEY_CONSTRAINT)) {
        throw new BusinessException(409, "CONSTRAINT_KEY_EXISTS", "约束标识已存在");
      }
      throw e;
    }
  }

  /**
   * 修改名称、参数、启用状态或说明，类型和作用域保持不变.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   * @param command 可替换字段
   */
  @Override
  public void update(Data.Identity actor, Long id, Data.ConstraintPatch command) {
    access.require(actor, PERMISSION);
    Data.Constraint current = store.constraint(id);
    String name = command.name() != null ? command.name() : current.name();
    Map<String, Object> raw =
        command.parameters() != null ? command.parameters() : current.parameters();
    boolean enabled = command.enabled() != null ? command.enabled() : current.enabled();
    String description =
        command.description() != null ? command.description() : current.description();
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
    store.updateConstraint(updated);
    record(actor, AuditEventTypes.CONSTRAINT_UPDATED, "updateConstraint", current, updated);
  }

  /**
   * 删除约束定义.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param id 约束编号
   */
  @Override
  public void delete(Data.Identity actor, Long id) {
    access.require(actor, PERMISSION);
    Data.Constraint current = store.constraint(id);
    store.deleteConstraint(id);
    record(actor, AuditEventTypes.CONSTRAINT_DELETED, "deleteConstraint", current, null);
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
   * 写入约束定义变更的审计.
   *
   * @param actor 当前已认证账号及其系统、部门和会话
   * @param eventType 事件类型
   * @param action 用例动作
   * @param before 变更前定义；新建时为 null
   * @param after 变更后定义；删除时为 null
   */
  private void record(
      Data.Identity actor,
      String eventType,
      String action,
      Data.Constraint before,
      Data.Constraint after) {
    Data.Constraint target = after == null ? before : after;
    audit.record(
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
