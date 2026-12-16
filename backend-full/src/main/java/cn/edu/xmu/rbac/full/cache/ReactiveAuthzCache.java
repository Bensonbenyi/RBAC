package cn.edu.xmu.rbac.full.cache;

import cn.edu.xmu.rbac.full.persistence.AuthorizationR2dbcRepository;
import cn.edu.xmu.rbac.full.persistence.ReactiveDataGuard;
import cn.edu.xmu.rbac.full.persistence.Rows.RoleRow;
import cn.edu.xmu.rbac.service.port.Data;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** 与 MVC 共用键布局的响应式授权缓存，读失败回源 R2DBC，写失败只记警告. */
@Component
public class ReactiveAuthzCache {
  private static final Logger log = LoggerFactory.getLogger(ReactiveAuthzCache.class);
  private static final String PREFIX = "rbac:cache:v1:";
  private static final TypeReference<List<String>> STRING_LIST = new TypeReference<>() {};

  private final AuthorizationR2dbcRepository repository;
  private final ReactiveDataGuard guard;
  private final ReactiveStringRedisTemplate redis;
  private final ReactiveCacheGuard circuit;
  private final ReactiveAuthzCacheProperties properties;
  private final JsonMapper json = JsonMapper.builder().build();

  /**
   * 注入数据库查询、验签、Redis 和熔断状态.
   *
   * @param repository 授权关系 R2DBC 仓储
   * @param guard 验签与解密组件
   * @param redis 响应式 Redis 字符串模板
   * @param circuit 读路径熔断状态
   * @param properties 缓存参数
   */
  public ReactiveAuthzCache(
      AuthorizationR2dbcRepository repository,
      ReactiveDataGuard guard,
      ReactiveStringRedisTemplate redis,
      ReactiveCacheGuard circuit,
      ReactiveAuthzCacheProperties properties) {
    this.repository = repository;
    this.guard = guard;
    this.redis = redis;
    this.circuit = circuit;
    this.properties = properties;
  }

  /**
   * 读取用户在目标系统内的有效权限码，优先命中版本化缓存.
   *
   * @param userId 用户编号
   * @param systemKey 系统标识
   * @return 已验签的权限码列表
   */
  public Mono<List<String>> permissionsForUser(Long userId, String systemKey) {
    return cached(
        "perm:" + userId + ":" + systemKey,
        userId,
        () -> loadPermissions(userId, systemKey));
  }

  /**
   * 读取用户可达角色名称，与权限共用同一组版本号.
   *
   * @param userId 用户编号
   * @return 角色名称列表
   */
  public Mono<List<String>> rolesForUser(Long userId) {
    return cached("roles:" + userId, userId, () -> loadRoles(userId));
  }

  /**
   * 查询角色及全部可达基础角色的权限并集，低频管理读取不进入缓存.
   *
   * @param roleId 角色编号
   * @return 去重并验签后的权限列表
   */
  public Mono<List<Data.Permission>> effectiveRolePermissions(Long roleId) {
    return repository
        .effectiveRolePermissions(roleId)
        .concatMap(
            row ->
                guard
                    .verifyRolePermission(row.roleId(), row.permissionId(), row.hmac())
                    .thenReturn(row))
        .collectList()
        .map(
            rows -> {
              Map<Long, Data.Permission> unique = new LinkedHashMap<>();
              for (var row : rows) {
                unique.putIfAbsent(
                    row.permissionId(),
                    new Data.Permission(
                        row.permissionId(), row.systemId(), row.code(), row.name()));
              }
              return new ArrayList<>(unique.values());
            });
  }

  /**
   * 计算从单个角色出发可达的角色编号集合，用于继承防环检查.
   *
   * @param root 起始角色编号
   * @return 可达角色编号
   */
  public Flux<Long> reachableRoleIds(Long root) {
    return repository.reachableRoleIds(root);
  }

  /**
   * 通用缓存读取：先读版本号再读值；缺失时回源并通过写失败忽略的方式缓存.
   *
   * @param suffix 缓存名与键后缀，不含版本号
   * @param userId 用户编号
   * @param loader 回源数据库的函数
   * @return 权限码或角色名列表
   */
  private Mono<List<String>> cached(
      String suffix, Long userId, Supplier<Mono<List<String>>> loader) {
    return Mono.defer(
        () -> {
          if (circuit.bypassing()) {
            return loader.get();
          }
          return readVersions(userId)
              .onErrorResume(this::redisFailure)
              .flatMap(
                  versions -> {
                    String key =
                        PREFIX
                            + suffix.split(":", 2)[0]
                            + ":"
                            + versions[0]
                            + ":"
                            + versions[1]
                            + ":"
                            + suffix.substring(suffix.indexOf(':') + 1);
                    return redis
                        .opsForValue()
                        .get(key)
                        .map(this::parseList)
                        .onErrorResume(this::redisFailure)
                        .switchIfEmpty(
                            Mono.defer(
                                () ->
                                    loader
                                        .get()
                                        .flatMap(
                                            value ->
                                                putCache(key, value).thenReturn(value))));
                  })
              .onErrorResume(RedisReadFallback.class, error -> loader.get());
        });
  }

  /**
   * 读取用户版本和目录版本，缺失时用 SETNX 初始化后重读.
   *
   * @param userId 用户编号
   * @return 长度为 2 的版本数组，依次为用户版本与目录版本
   */
  private Mono<long[]> readVersions(Long userId) {
    String userKey = ReactiveCacheInvalidator.USER_VERSION_PREFIX + userId;
    List<String> keys = List.of(userKey, ReactiveCacheInvalidator.CATALOG_VERSION_KEY);
    return redis
        .opsForValue()
        .multiGet(keys)
        .flatMap(
            values -> {
              String user = values != null && !values.isEmpty() ? values.get(0) : null;
              String catalog = values != null && values.size() > 1 ? values.get(1) : null;
              if (user != null && catalog != null) {
                return Mono.just(parseVersions(user, catalog));
              }
              Mono<Void> init = Mono.empty();
              if (user == null) {
                init = init.then(redis.opsForValue().setIfAbsent(userKey, "0").then());
              }
              if (catalog == null) {
                init =
                    init.then(
                        redis
                            .opsForValue()
                            .setIfAbsent(ReactiveCacheInvalidator.CATALOG_VERSION_KEY, "0")
                            .then());
              }
              return init.then(redis.opsForValue().multiGet(keys))
                  .flatMap(
                      again -> {
                        String currentUser =
                            again != null && !again.isEmpty() ? again.get(0) : null;
                        String currentCatalog =
                            again != null && again.size() > 1 ? again.get(1) : null;
                        if (currentUser == null || currentCatalog == null) {
                          return Mono.error(new IllegalStateException("Redis 授权版本键初始化失败"));
                        }
                        return Mono.just(parseVersions(currentUser, currentCatalog));
                      });
            });
  }

  /**
   * 把版本字符串解析为数字.
   *
   * @param user 用户版本字符串
   * @param catalog 目录版本字符串
   * @return 版本数组
   */
  private static long[] parseVersions(String user, String catalog) {
    return new long[] {Long.parseLong(user), Long.parseLong(catalog)};
  }

  /**
   * 把缓存 JSON 解析为字符串列表.
   *
   * @param value 缓存值
   * @return 字符串列表
   */
  private List<String> parseList(String value) {
    List<String> parsed = json.readValue(value, STRING_LIST);
    return parsed == null ? List.of() : List.copyOf(parsed);
  }

  /**
   * 写入缓存；失败只记警告，不影响本次结果.
   *
   * @param key 已包含版本号的 Redis 键
   * @param value 权限码或角色名列表
   * @return 写入完成信号（失败被吞掉）
   */
  private Mono<Void> putCache(String key, List<String> value) {
    String serialized;
    try {
      serialized = json.writeValueAsString(value);
    } catch (RuntimeException e) {
      circuit.warn(e);
      return Mono.empty();
    }
    return redis
        .opsForValue()
        .set(key, serialized, properties.authzTtl())
        .then()
        .onErrorResume(
            error -> {
              circuit.warn(error);
              return Mono.empty();
            });
  }

  /**
   * 打开熔断并返回内部回源标记，由外层转换为数据库读取.
   *
   * @param error Redis 读取或解析异常
   * @param <T> 任意返回类型
   * @return 发出回源标记的错误信号
   */
  private <T> Mono<T> redisFailure(Throwable error) {
    log.warn("RBAC 授权缓存读取失败，本次请求回源数据库", error);
    circuit.open(error);
    return Mono.error(new RedisReadFallback(error));
  }

  /**
   * 回源读取用户有效权限：先校验直接用户角色关系签名，再校验每条角色权限关系签名.
   *
   * @param userId 用户编号
   * @param systemKey 系统标识
   * @return 权限码列表
   */
  private Mono<List<String>> loadPermissions(Long userId, String systemKey) {
    return verifyUserRoleRows(userId)
        .thenMany(repository.permissionsForUser(userId, systemKey))
        .concatMap(
            row ->
                guard
                    .verifyRolePermission(row.roleId(), row.permissionId(), row.hmac())
                    .thenReturn(row.code()))
        .distinct()
        .collectList();
  }

  /**
   * 回源读取用户可达角色名称，先校验直接用户角色关系签名.
   *
   * @param userId 用户编号
   * @return 角色名称列表
   */
  private Mono<List<String>> loadRoles(Long userId) {
    return verifyUserRoleRows(userId)
        .thenMany(repository.rolesForUser(userId))
        .map(RoleRow::name)
        .collectList();
  }

  /**
   * 逐条校验用户直接角色关系签名.
   *
   * @param userId 用户编号
   * @return 验签完成信号
   */
  private Mono<Void> verifyUserRoleRows(Long userId) {
    return repository
        .userRoleRows(userId)
        .concatMap(row -> guard.verifyUserRole(row.userId(), row.roleId(), row.hmac()))
        .then();
  }

  /** 内部回源标记，避免把回源数据库的异常误判成 Redis 故障. */
  private static final class RedisReadFallback extends RuntimeException {
    /**
     * 包装原始 Redis 异常.
     *
     * @param cause 原始异常
     */
    private RedisReadFallback(Throwable cause) {
      super(cause);
    }
  }
}
