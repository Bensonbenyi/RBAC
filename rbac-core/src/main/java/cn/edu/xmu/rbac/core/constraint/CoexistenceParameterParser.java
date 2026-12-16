package cn.edu.xmu.rbac.core.constraint;

import java.util.List;
import java.util.Map;

/** 共现约束的参数解析：主体成员与必须同时存在的依赖成员. */
public final class CoexistenceParameterParser implements ConstraintParameterParser {
  /** 约束类型标识. */
  public static final String TYPE = "COEXISTENCE";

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
   * 校验主体编号与依赖列表.
   *
   * @param raw 请求中提交的原始参数
   * @return 规范化参数
   */
  @Override
  public Map<String, Object> parse(Map<String, Object> raw) {
    Map<String, Object> parameters = ConstraintParameters.requireObject(raw);
    long ifMemberId = ConstraintParameters.positiveId(parameters.get("ifMemberId"), "ifMemberId");
    List<Long> required =
        ConstraintParameters.idList(parameters.get("requireMemberIds"), "requireMemberIds", 1);
    if (required.contains(ifMemberId)) {
      throw new ConstraintParameterException("requireMemberIds", "不能包含 ifMemberId");
    }
    return Map.of("ifMemberId", ifMemberId, "requireMemberIds", required);
  }
}
