package cn.edu.xmu.rbac.service.port;

/** 写请求无法确认 Redis 可用时快速失败，事务随之回滚. */
public class CacheUnavailableException extends BusinessException {
  /** 创建缓存探活失败对应的 503 业务异常. */
  public CacheUnavailableException() {
    super(503, "CACHE_UNAVAILABLE", "缓存服务暂不可用");
  }
}
