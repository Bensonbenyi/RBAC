package cn.edu.xmu.rbac.service.port;

/** 授权缓存的版本号读写端口；版本递增发生在写事务提交之后. */
public interface AuthzVersionStore {
  /**
   * 读取用户授权版本与目录版本.
   *
   * @param userId 用户的唯一编号
   * @return 当前用户版本与目录版本
   */
  Version read(Long userId);

  /**
   * 递增单个用户的授权版本，使该用户已缓存的权限和角色失效.
   *
   * @param userId 用户的唯一编号
   */
  void bumpUser(Long userId);

  /** 递增全局目录版本，使角色权限、继承、角色名与范围的缓存失效. */
  void bumpCatalog();

  /** 探测 Redis 是否可读写. */
  void ping();

  /**
   * 同一次鉴权使用的两个版本号.
   *
   * @param user 用户授权版本
   * @param catalog 角色目录版本
   */
  record Version(long user, long catalog) {}
}
