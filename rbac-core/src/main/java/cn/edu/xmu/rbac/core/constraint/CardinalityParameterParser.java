package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;
import java.util.Set;

/** 基数约束的参数解析：度量与上限. */
public final class CardinalityParameterParser implements ConstraintParameterParser {
  /** 约束类型标识. */
  public static final String TYPE = "CARDINALITY";

  /** 允许的基数度量. */
  public static final Set<String> MEASURES =
      Set.of("ROLES_PER_USER", "USERS_PER_ROLE", "PERMISSIONS_PER_ROLE", "ROLES_PER_PERMISSION");

  /** 上限字段允许的最大值. */
  public static final long MAX_LIMIT = 1_000_000L;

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
   * 校验度量名称与上限范围.
   *
   * @param raw 请求中提交的原始参数
   * @return 规范化参数
   */
  @Override
  public Map<String, Object> parse(Map<String, Object> raw) {
    Map<String, Object> parameters = ConstraintParameters.requireObject(raw);
    Object measure = parameters.get("measure");
    if (!(measure instanceof String name) || !MEASURES.contains(name)) {
      throw new ConstraintParameterException("measure", "不是受支持的基数度量");
    }
    long max = ConstraintParameters.nonNegative(parameters, "max", MAX_LIMIT);
    return Map.of("measure", name, "max", max);
  }
}
