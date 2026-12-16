package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;

/**
 * 一条已持久化的约束定义.
 *
 * @param id 约束编号，未持久化时为 null
 * @param key 稳定标识，用于错误和测试定位
 * @param name 展示名称，用于业务错误消息
 * @param type 约束类型，对应 {@link RelationConstraint#type()}
 * @param relationType 关系类型，取 USER_ROLE 或 ROLE_PERMISSION
 * @param scopeType 作用域类型，取 GLOBAL、DEPARTMENT 或 SYSTEM
 * @param scopeRef 部门或系统编号；GLOBAL 为 null
 * @param parameters 已规范化的类型参数
 * @param enabled 是否参与求值
 */
public record ConstraintDefinition(
    Long id,
    String key,
    String name,
    String type,
    String relationType,
    String scopeType,
    Long scopeRef,
    Map<String, Object> parameters,
    boolean enabled) {}
