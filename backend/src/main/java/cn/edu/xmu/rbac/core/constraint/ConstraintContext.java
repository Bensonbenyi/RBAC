package cn.edu.xmu.rbac.core.constraint;

/**
 * 求值时已知的范围上下文.
 *
 * @param departmentId 变更主体所属部门
 * @param systemId 变更涉及的权限所属系统；用户角色关系为 null
 */
public record ConstraintContext(Long departmentId, Long systemId) {}
