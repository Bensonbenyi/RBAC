package cn.edu.xmu.rbac.core.constraint;

import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 约束参数解析器注册表，按类型查找. */
public final class ConstraintParameterRegistry {
  private final Map<String, ConstraintParameterParser> parsers;

  /**
   * 收集全部解析器；同一类型只能注册一次.
   *
   * @param implementations 容器中的全部参数解析器
   */
  public ConstraintParameterRegistry(List<ConstraintParameterParser> implementations) {
    parsers =
        implementations.stream()
            .collect(
                Collectors.toUnmodifiableMap(ConstraintParameterParser::type, Function.identity()));
  }

  /**
   * 按类型取出解析器.
   *
   * @param type 约束类型
   * @return 对应类型的参数解析器
   * @throws UnknownConstraintTypeException 类型没有注册解析器
   */
  public ConstraintParameterParser require(String type) {
    ConstraintParameterParser parser = parsers.get(type);
    if (parser == null) {
      throw new UnknownConstraintTypeException(type);
    }
    return parser;
  }
}
