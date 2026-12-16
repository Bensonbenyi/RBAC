package cn.edu.xmu.rbac.core.constraint;

import java.util.HashSet;
import java.util.List;
import java.util.Map;

/** 参数解析器共享的字段读取和类型校验. */
public final class ConstraintParameters {
  /** 隐藏工具类构造入口. */
  private ConstraintParameters() {}

  /**
   * 要求参数对象存在.
   *
   * @param raw 请求中提交的原始参数
   * @return 同一个参数对象
   */
  public static Map<String, Object> requireObject(Map<String, Object> raw) {
    if (raw == null) {
      throw new ConstraintParameterException("parameters", "不能为空");
    }
    return raw;
  }

  /**
   * 读取必填非空字符串.
   *
   * @param raw 请求中提交的原始参数
   * @param field 字段名
   * @return 字符串值
   */
  public static String text(Map<String, Object> raw, String field) {
    Object value = raw.get(field);
    if (!(value instanceof String text) || text.isBlank()) {
      throw new ConstraintParameterException(field, "必须是非空字符串");
    }
    return text;
  }

  /**
   * 读取有符号整数.
   *
   * @param value 原始字段值
   * @param field 字段名
   * @return 整数值
   */
  public static long integer(Object value, String field) {
    if (!(value instanceof Number number) || value instanceof Double || value instanceof Float) {
      throw new ConstraintParameterException(field, "必须是整数");
    }
    return number.longValue();
  }

  /**
   * 读取正整数.
   *
   * @param value 原始字段值
   * @param field 字段名
   * @return 正整数值
   */
  public static long positiveId(Object value, String field) {
    long id = integer(value, field);
    if (id <= 0) {
      throw new ConstraintParameterException(field, "必须是正整数");
    }
    return id;
  }

  /**
   * 读取带上下界的非负整数.
   *
   * @param raw 请求中提交的原始参数
   * @param field 字段名
   * @param maximum 允许的最大值
   * @return 非负整数值
   */
  public static long nonNegative(Map<String, Object> raw, String field, long maximum) {
    long value = integer(raw.get(field), field);
    if (value < 0 || value > maximum) {
      throw new ConstraintParameterException(field, "必须在 0 到 " + maximum + " 之间");
    }
    return value;
  }

  /**
   * 读取不重复的正整数列表.
   *
   * @param value 原始字段值
   * @param field 字段名
   * @param minimum 元素个数下限
   * @return 不可变编号列表
   */
  public static List<Long> idList(Object value, String field, int minimum) {
    if (!(value instanceof List<?> items)) {
      throw new ConstraintParameterException(field, "必须是数组");
    }
    List<Long> ids = items.stream().map(item -> positiveId(item, field)).toList();
    if (ids.size() < minimum) {
      throw new ConstraintParameterException(field, "至少需要 " + minimum + " 个编号");
    }
    if (new HashSet<>(ids).size() != ids.size()) {
      throw new ConstraintParameterException(field, "编号不能重复");
    }
    return List.copyOf(ids);
  }
}
