# 第四阶段：Redis 读缓存

基线为 v3.10.0。高频鉴权读取增加版本化 Redis 缓存；结构化与 DDD 两种策略共用同一装饰器，版本递增发生在写事务提交之后。

![授权读缓存与提交后失效](../assets/m4-redis-cache-flow.svg)

## 1. 缓存对象与键

`CachedEffectiveAccessStore` 实现 `EffectiveAccessStore`，标记 `@Primary`，委托 `JpaEffectiveAccessStore`。`permissionsForUser` 和 `rolesForUser` 进入缓存；`reachableRoles`、`effectiveRolePermissions` 直接查库。

| 键 | 内容 | TTL |
| --- | --- | --- |
| `rbac:authz:uv:{userId}` | 用户授权版本 | 无 |
| `rbac:authz:cv` | 目录版本 | 无 |
| `rbac:cache:v1:perm:{uv}:{cv}:{userId}:{systemKey}` | 权限码列表 | 60 秒 |
| `rbac:cache:v1:roles:{uv}:{cv}:{userId}` | 角色名列表 | 60 秒 |

版本键缺失时用 `SET NX 0` 初始化后重读，不用无条件 `SET 0`。空权限列表缓存为 `[]`，不缓存 `null`。缓存值用 Jackson JSON 序列化，只含权限码和角色名，不含姓名、电话或令牌。

## 2. 读路径

1. 请求作用域的 `AuthzRequestCache` 先查 `(userId, systemKey)`；同一请求内的 `BearerFilter`、`AccessPolicy`、`AuthService.me` 复用第一次结果。
2. 熔断打开时，读路径一直回源 MySQL；跳过窗口到期后由定时探测尝试恢复，不会让大量请求同时探测 Redis。
3. `MGET` 读用户版本和目录版本，拼出带版本的键后 `GET` 缓存。
4. 命中直接返回；未命中交给 `InFlightLoads`，同一键只有一个线程回源，查库、验签后写缓存。
5. 缓存写失败返回已查到的值并记 WARN，不打开熔断；版本键或缓存读失败会记 WARN、递增 `error` 指标并打开熔断，随后回源。

`RedisCacheConfiguration` 用 `entryTtl` 把缓存值设为 60 秒，用 `computePrefixWith` 生成 `rbac:cache:v1:{name}:` 前缀，键和值分别用字符串与 JSON 序列化，并关闭空值缓存。

## 3. 失效

结构化实现先在写方法里调用 `requireWritable()`，写库后调用 `AuthzInvalidator.afterUserChange` 或 `afterCatalogChange`，通过 `TransactionSynchronization.afterCommit` 递增版本。DDD 实现发布 `AuthzChangedEvent`，`AuthzChangeListener` 用 `@TransactionalEventListener(AFTER_COMMIT)` 调用同一个 `AuthzInvalidator`。

| 写操作 | 递增 |
| --- | --- |
| 分配或撤销用户角色 | `rbac:authz:uv:{userId}` |
| 授予或撤销角色权限 | `rbac:authz:cv` |
| 添加或解除角色继承 | `rbac:authz:cv` |
| 新建、改名或删除角色 | `rbac:authz:cv` |
| 约束定义变化 | 不失效 |

版本递增失败会重试 3 次，间隔 50、100、200 毫秒；仍失败则打开本实例熔断。已提交的业务写不回滚。每次失效结束后清空当前请求的 `AuthzRequestCache`，避免同一请求读到写前结果。

## 4. 降级与熔断

- 写前 PING 失败：抛 `CacheUnavailableException`，`ApiErrors` 返回 503 `CACHE_UNAVAILABLE`，事务回滚。
- 读失败：打开本实例熔断，读路径一直回源 MySQL；跳过窗口到期后由定时探测尝试恢复。
- 恢复探测：每 5 秒检查 `probeDue`；PING 成功后调用 `recover()` 执行 `INCR cv`，递增成功才关闭熔断。读成功、写前 PING 成功、普通失效成功都不会直接关闭熔断，避免一次无关的成功掩盖此前失败的用户级失效。
- 启动：`AuthzCacheLifecycle` 以 `SmartLifecycle` phase 1 在 Redis 连接工厂启动后、Web 服务器开始服务前执行一次 `INCR cv`，覆盖“提交后、递增前崩溃”的窗口。
- 缓存写入使用 `immediateWrites()`。Spring Data Redis 4.1 默认异步写缓存，异步失败无法被调用方捕获，也会吞掉连接错误。

## 5. 指标

Micrometer 指标暴露在 `/actuator/metrics`，需要携带具备目标系统登录许可的 Bearer 令牌访问，匿名请求返回 401：

- `rbac.cache.permissions.hit`、`miss`、`load`、`error`
- `rbac.cache.roles.hit`、`miss`、`load`、`error`
- `rbac.cache.singleflight.wait`、`timeout`
- `rbac.cache.invalidation.user`、`catalog`、`retry`、`failed`
- `rbac.cache.bypass.count`、`rbac.cache.bypass.active`
- `rbac.cache.load.duration`
- `rbac.cache.write.error`

## 6. 部署

`deploy/stack.yaml` 增加 `redis` 服务、`rbac_v33_redis_password` Secret 和 `rbac` 服务的 Redis 环境变量。Redis 使用 `redis:7.4-alpine`，`maxmemory 96mb`、`volatile-lru`，不开启 RDB/AOF。`deploy/java-entrypoint.sh` 从 `/run/secrets/redis_password` 导出 `SPRING_DATA_REDIS_PASSWORD`；`deploy/README.md` 的 Secret 创建循环已加入 `redis_password`。

本地端到端测试由 `tooling/e2e.sh` 启动无密码 Redis 容器，端口默认 `13308`，测试结束随 MySQL、Mongo 一起清理。

## 7. 验证

- `./mvnw -pl backend verify`：252 个测试通过，JaCoCo 行覆盖与分支覆盖遗漏数均为 0，Checkstyle 与 Spotless 通过。
- 结构化与 DDD 各有缓存契约测试，覆盖版本化键格式、`uv`/`cv` 无 TTL、空权限列表、缓存值不含手机号/姓名/令牌；撤销和授予角色权限后立即用原令牌鉴权，断言拒绝与允许；撤销用户角色后立即断言界面权限变化。
- 独立 TTL 契约测试把 `authz-ttl` 设为 1 秒，等待 1.5 秒后断言键消失、下一次读取重新回源。
- 结构化与 DDD 各有故障契约测试：版本读取失败时 `/auth/me` 回源数据库并返回 200；PING 失败时撤销用户角色返回 503 `CACHE_UNAVAILABLE`，数据库关联保持不变。
- 单元测试覆盖单飞等待与超时、缓存写失败不打开熔断、失效重试、恢复递增、熔断期间不提前关闭、启动递增、`SET NX` 初始化。
- `python3 tooling/check-architecture.py`、`python3 tooling/check-copy-artifact.py` 通过。
- `RBAC_VERSION=test docker compose -f deploy/stack.yaml config -q` 通过。

## 8. 审查修正

外部审查提出 12 项，逐项处理如下。

| # | 发现 | 修正 |
| --- | --- | --- |
| 1 | 读成功、写前 PING 或普通失效成功会提前关闭熔断，恢复递增可能不执行 | 只有 `recover()` 成功递增 `cv` 才关闭熔断；读、PING、普通失效不再关闭；`probeDue` 控制首次探测 |
| 2 | 跳过窗口到期后所有并发请求同时探测 Redis | 熔断期间读路径一直回源，只有定时探测访问 Redis |
| 3 | 缓存契约只验证版本号变化，不验证鉴权结果 | 增加撤销/授予后的 HTTP 鉴权断言，以及用户角色撤销后的界面权限断言 |
| 4 | 故障与顺序用例缺少集成覆盖 | 增加读失败回源、写前探活 503 回滚、TTL 过期重载；单飞、提交顺序、多实例仍为单元测试或未覆盖 |
| 5 | 版本键读取失败没有 `error` 指标，重复失败没有 WARN | 增加 WARN 与对应 `error` 指标 |
| 6 | `bypass.active` 反映熔断打开而非实际绕过 | gauge 改用 `bypassing()` |
| 7 | 未命中时请求作用域缓存重复写入 | 单飞回源不再写请求缓存，统一在返回前写一次 |
| 8 | TTL 与键格式测试过弱 | 用正则断言版本段，断言 `uv`/`cv` 无 TTL，增加 1 秒 TTL 过期测试 |
| 9 | 启动递增晚于 Web 服务器 | 改为 `SmartLifecycle` phase 1；修复 phase 过早时 Lettuce 尚未启动、启动即熔断的问题 |
| 10 | README 说 Redis 与数据库同节点，Stack 放在 Manager | README 改为与 `rbac` 应用同节点 |
| 11 | `/actuator/` 整个前缀跳过令牌 | 只放行 `/actuator/health`（含子路径）；`/actuator/metrics` 需要 Bearer 认证 |
| 12 | e2e 继承外部 Redis 环境变量 | 显式清空 `SPRING_DATA_REDIS_PASSWORD`，固定 TTL/熔断/探测变量 |

## 9. 已知限制

- 某个副本失效失败、其他副本 Redis 仍正常时，其他副本在恢复递增前可能读到旧值；课程部署为单副本，该窗口不存在。
- 绕过应用直接改库不会递增版本，旧值最多存活一个 TTL；直接改库的测试在改动后清空缓存。
- 单飞并发、提交前后读、`SET NX` 竞争和多实例共享 Redis 仍以单元测试或设计推理覆盖，没有对应的多实例集成环境。
- 计划 §7 的三种负载命中率、回源次数与 P95 需要部署后测量，本轮未附测量数据。
