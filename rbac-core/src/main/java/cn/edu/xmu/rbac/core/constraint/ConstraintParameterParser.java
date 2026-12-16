package cn.edu.xmu.rbac.core.constraint;

import java.util.Map;

/** 一种约束类型的参数解析器. */
public interface ConstraintParameterParser {
  /**
   * 返回该解析器处理的约束类型.
   *
   * @return 约束类型标识
   */
  String type();

  /**
   * 把原始 JSON 对象规范化为类型实现可直接使用的参数.
   *
   * @param raw 请求中提交的原始参数
   * @return 规范化后的参数
   */
  Map<String, Object> parse(Map<String, Object> raw);
}
