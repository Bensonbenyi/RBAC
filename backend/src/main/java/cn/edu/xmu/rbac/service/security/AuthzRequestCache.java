package cn.edu.xmu.rbac.service.security;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;
import org.springframework.web.context.annotation.RequestScope;

/** 同一 HTTP 请求内复用的授权查询结果，请求结束自动销毁. */
@RequestScope
@Component
public class AuthzRequestCache {
  private final Map<String, List<String>> values = new HashMap<>();

  /**
   * 读取当前请求已查询的结果.
   *
   * @param key 缓存名与用户、系统组成的键
   * @return 已缓存的结果；未查询时为 null
   */
  public List<String> get(String key) {
    return values.get(key);
  }

  /**
   * 保存当前请求的查询结果.
   *
   * @param key 缓存名与用户、系统组成的键
   * @param value 权限码或角色名列表
   */
  public void put(String key, List<String> value) {
    values.put(key, List.copyOf(value));
  }

  /** 清空当前请求的查询结果，用于写事务提交后的版本递增. */
  public void clear() {
    values.clear();
  }
}
