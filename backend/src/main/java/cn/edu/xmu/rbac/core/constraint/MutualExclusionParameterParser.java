package cn.edu.xmu.rbac.core.constraint;

import java.util.List;
import java.util.Map;

/** 互斥约束的参数解析：至少两个互斥成员. */
public final class MutualExclusionParameterParser implements ConstraintParameterParser {
  /** 约束类型标识. */
  public static final String TYPE = "MUTUAL_EXCLUSION";

  /** 互斥成员数量下限. */
  private static final int MINIMUM_MEMBERS = 2;

  /**
   * 返回约束类型.
   *
   * @return 约束类型标识
   */
  @Override
  public String type() {
    return TYPE;
  }

  /**
   * 校验互斥成员列表.
   *
   * @param raw 请求中提交的原始参数
   * @return 规范化参数
   */
  @Override
  public Map<String, Object> parse(Map<String, Object> raw) {
    Map<String, Object> parameters = ConstraintParameters.requireObject(raw);
    List<Long> memberIds =
        ConstraintParameters.idList(parameters.get("memberIds"), "memberIds", MINIMUM_MEMBERS);
    return Map.of("memberIds", memberIds);
  }
}
