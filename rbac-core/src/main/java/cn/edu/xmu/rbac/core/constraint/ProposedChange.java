package cn.edu.xmu.rbac.core.constraint;

/**
 * 准备写入关系表的一次变更.
 *
 * @param kind 加入或移除
 * @param subjectId 关系主体编号：用户角色关系为用户，角色权限关系为角色
 * @param memberId 关系成员编号：用户角色关系为角色，角色权限关系为权限
 */
public record ProposedChange(ChangeKind kind, Long subjectId, Long memberId) {}
