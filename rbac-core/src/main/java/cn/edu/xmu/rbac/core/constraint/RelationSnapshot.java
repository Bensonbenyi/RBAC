package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;
import java.util.Set;

/**
 * 求值时可见的关系集合快照.
 *
 * <p>{@code memberIds} 是变更主体当前持有的一方成员：用户当前角色或角色当前权限。{@code counterpartIds}
 * 是变更对象当前持有的另一方成员：目标角色的用户或目标权限的角色。反向基数与系统作用域需要这两侧数据，单侧集合无法表达。
 *
 * @param relationType 关系类型
 * @param memberIds 变更主体一侧的当前成员
 * @param counterpartIds 变更对象一侧的当前成员
 * @param systemIds 权限编号到所属系统的映射；用户角色关系为空
 */
public record RelationSnapshot(
    String relationType,
    Set<Long> memberIds,
    Set<Long> counterpartIds,
    Map<Long, Long> systemIds) {}
