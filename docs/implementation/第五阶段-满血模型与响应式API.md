# 第五阶段：满血模型与响应式 API

基线为 v3.10.0。新增独立 Maven 模块 `backend-full`，使用 Spring WebFlux 函数式路由和 Spring Data R2DBC 承载满血模型，同时实现第三轮第 1 至 4 点；高频认证链路和管理接口与 MVC 服务共用 HTTP 契约、MySQL 表结构、JWT/AES/HMAC 密钥、MongoDB 审计集合和 Redis 版本键。

![满血模型请求链路与共享内核](../assets/m5-full-reactive-flow.svg)

## 1. 模块结构与共享内核

根 `pom.xml` 增加 `rbac-core` 和 `backend-full` 两个模块。`rbac-core` 只包含纯 Java 类，没有 Spring、Jakarta Persistence 或 R2DBC 依赖：

| 内容 | 包名 |
| --- | --- |
| `Data`、`BusinessException`、各类端口接口 | `cn.edu.xmu.rbac.service.port` |
| 约束定义、参数解析器、求值器与注册表 | `cn.edu.xmu.rbac.core.constraint`、`cn.edu.xmu.rbac.service.constraint` |
| `AesGcmCipher`、`HmacSigner`、`CryptoKeyLoader`、`BcryptHashes` | `cn.edu.xmu.rbac.core.crypto` |
| `PasswordPolicy`、`OperationPermissions`、`UiPermissions`、`RoleHierarchy` | `cn.edu.xmu.rbac.service.auth`、`cn.edu.xmu.rbac.service.role` |

`backend` 改为依赖 `rbac-core`，原包名和类路径保持不变；`ConstraintConfiguration` 以 Bean 方式注册三种约束实现和参数解析器。`backend-full` 只依赖 `rbac-core`，不依赖 `backend`，避免引入 Servlet 和 JPA。

`tooling/check-architecture.py` 增加规则：`rbac-core` 不出现 `org.springframework`、`jakarta.persistence`、`io.r2dbc` 或 `org.springframework.web`；`backend-full` 不出现 `jakarta.persistence`、`org.springframework.jdbc` 或 `org.springframework.web.servlet`，并声明 WebFlux 与 R2DBC 依赖。

## 2. 响应式认证链路

`AuthRoutes` 用 `RouterFunction` 注册 `POST /auth/login`、`GET /auth/me`、`GET /auth/permissions/{permission}`、`GET /auth/api-permissions/{operationId}`、`POST /auth/logout` 和 `PUT /auth/password`。`AuthHandler` 返回 `Mono<ServerResponse>`；`RequestSupport` 在 `boundedElastic` 上执行 Bean Validation，避免校验消息资源首次加载阻塞事件循环。

`ReactiveBearerFilter` 作为 `WebFilter` 加入 WebFlux 安全链，顺序是：

1. 放行 `/auth/login`、`/actuator/health`（含子路径）和 CORS 预检；`/actuator/metrics` 需要携带有效 Bearer 令牌，不匿名放行。
2. 解析并验签 `Authorization: Bearer`，通过 `ReactiveJwtDecoder` 校验签发方和过期时间。
3. 查询 `login_session`，检查未撤销、未过期且用户编号与 `sub` 一致；撤销和过期由数据库时钟比较，兼容 MVC 写入的会话行。
4. 查询 `app_user`，解密姓名与电话并校验 `user_hmac`；失败返回 500 `DATA_INTEGRITY_VIOLATION`。
5. 解析 `X-Target-System`（缺省取令牌首个 audience），确认在令牌 audience 内且账号拥有 `login` 许可；`/auth/logout` 允许无 `login` 许可。拒绝时写 `AUTHORIZATION_DENIED` 审计并返回 403。
6. 将 `Data.Identity` 写入交换属性 `rbac.full.identity`。

过滤器只处理认证阶段异常，处理器阶段的业务异常交给 `ReactiveApiErrors`，错误码、状态码和约束违规附加字段与 MVC `ApiErrors` 一致。CORS 对 `/auth/**` 允许配置的来源、`GET/POST/PUT/OPTIONS` 和 `Authorization/Content-Type/X-Target-System`，不返回 `Access-Control-Allow-Credentials`。

登录流程在 `boundedElastic` 执行 BCrypt 校验和密码编码；会话写入、成功审计和令牌签发在同一 `TransactionalOperator` 中完成，审计失败会回滚会话且不返回令牌。密码错误、账号不存在、无登录许可分别写入对应 `LOGIN_FAILURE` 审计；审计不可用时返回 503 `AUDIT_UNAVAILABLE`。会话标识在 `boundedElastic` 生成，请求标识使用 `ThreadLocalRandom` 十六进制串，避免事件循环读取系统熵。

## 3. R2DBC 查询与事务

数据访问使用 `DatabaseClient` 封装的五个仓储类：

| 类 | 职责 |
| --- | --- |
| `UserR2dbcRepository` | 用户、凭据、部门用户分页和目录成员查询 |
| `SessionR2dbcRepository` | 会话插入、状态检查、单条撤销和按用户批量撤销 |
| `AuthorizationR2dbcRepository` | 部门、系统、权限、角色、用户角色、角色权限、继承与目录查询 |
| `ConstraintR2dbcRepository` | 约束定义 CRUD 与启用定义读取 |
| `AuditReactiveRepository` | MongoDB 审计分页与计数 |

有效权限和可达角色使用 `WITH RECURSIVE` CTE，一次取回直接角色和继承角色；随后逐行校验 `user_role.hmac` 与 `role_permission.hmac`，任一失败抛出 `DataIntegrityException`。用户角色和角色权限写入时重新计算 HMAC；角色创建使用同一事务连接上的 `LAST_INSERT_ID()` 取回生成主键。

写事务由 `TransactionalOperator.create(transactionManager, READ_COMMITTED)` 包装，事务提交后再递增 Redis 版本；R2DBC URL 设置 `sessionVariables=transaction_isolation='READ-COMMITTED'` 和 `sslMode=DISABLED`。`SchemaValidator` 在 `SmartLifecycle` 启动阶段通过 `information_schema` 验证关键表和列存在，缺失即启动失败；Flyway 仍只由 MVC 服务执行。

角色继承新增边时，事务内先按角色编号升序对两端角色行加排他锁，再执行可达性防环检查并写入继承边，避免并发互加边形成环。

约束求值复用 `rbac-core` 的解析器、求值器和注册表；`ReactiveConstraintPolicy` 读取启用的约束定义以及反向关系事实，在加锁用户/角色/权限行之后按定义编号求值，拒绝时写入 DENY 审计并返回带 `constraintKey`、`constraintType`、`details` 的 409。

## 4. 缓存与审计

`ReactiveAuthzCache` 使用 `ReactiveStringRedisTemplate` 直接读写与 MVC 相同的键布局：

- `rbac:authz:uv:{userId}`、`rbac:authz:cv` 为无 TTL 版本键，缺失时用 `SET NX 0` 初始化后重读。
- `rbac:cache:v1:perm:{uv}:{cv}:{userId}:{systemKey}` 和 `rbac:cache:v1:roles:{uv}:{cv}:{userId}` 为 JSON 字符串数组，TTL 取 `app.cache.authz-ttl`。
- 写操作先通过响应式 PING 探活，失败抛 503 `CACHE_UNAVAILABLE`；角色目录、角色权限、继承变化提交后递增 `cv`，用户角色变化递增 `uv`，递增失败按 50/100/200 毫秒重试并打开实例熔断。递增最终失败时写请求仍返回成功，其他实例继续使用旧版本键，直到 `authz-ttl` 过期。
- 读失败打开熔断并回源 R2DBC；熔断期间读路径直接回源；定时探测成功后递增 `cv` 并关闭熔断；启动时在 `SmartLifecycle` phase 1 递增 `cv`。
- 缓存写入失败只记录 WARN，不影响本次响应。

`ReactiveAuditRecorder` 在请求 Reactor 上下文中读取 `X-Request-Id`、`X-Trace-Id`、`X-Forwarded-For`，经与 MVC 相同的白名单、脱敏和截断规则后写入 `audit_log`。审计写入失败抛 `AuditUnavailableException`，回滚 R2DBC 事务。`ReactiveAuditService` 实现按部门范围过滤、时间边界校验、分页和限额 10,000 行的流式 CSV 导出；导出使用 `DataBuffer` 逐行写出。`ReactiveAuditIndexInitializer` 在启动时和未就绪时每 30 秒重试创建四个复合索引。

## 5. 管理接口

`ManagementHandler` 与 `ManagementRoutes` 覆盖身份目录读取、用户、角色、部门、系统、权限、约束和审计接口，返回字段、分页参数、状态码和 Location 头与 MVC 契约一致：

- 管理分页 `page` 从 0 开始、`size` 1 至 100；身份目录分页 `page` 从 1 开始、`pageSize` 1 至 100。
- 请求体校验与未知字段拒绝使用与 MVC 相同的记录和约束注解；例如多传字段、缺 `systems` 或 JSON 格式错误返回 400。
- 部门范围检查、授权拒绝审计、约束违规响应和完整性失败响应沿用 MVC 规则。
- 已知路径使用错误 HTTP 方法时由兜底路由返回 405 `METHOD_NOT_ALLOWED`；未登记路径保持 404。
- 角色 CRUD、权限授予/撤销、继承增删、用户角色分配/撤销都在响应式事务内完成；`Content-Type: text/csv` 导出以附件名 `audit-YYYYMMDD.csv` 返回。

## 6. 部署与工具

- 新增 `deploy/Dockerfile.full`，使用与 `backend` 相同的 JRE 基础镜像和入口脚本。
- `deploy/stack.yaml` 新增 `full` 服务，镜像 `rbac/backend-full:${RBAC_VERSION}`，R2DBC 连接 `db:3306/rbac`，挂载与 `rbac` 相同的数据库、JWT、AES/HMAC、Mongo 和 Redis Secret，资源上限 512 MiB，放在 Manager 节点。
- `deploy/nginx.conf` 新增 `upstream rbac_full` 和 `location /full-api/`，去前缀转发到 `full:8080`；`/full-api/auth/login` 对应满血服务 `/auth/login`。
- `tooling/build-images.sh` 将 `full` 纳入镜像构建，输出 `rbac/backend-full:${VERSION}`。
- `tooling/benchmark.py` 的 `--strategy` 增加 `full`，可按计划命令对 `/full-api` 施加相同负载。
- `deploy/README.md` 补充满血镜像、服务和路由说明；没有新增外部 Secret。

## 7. 测试与验证

`backend-full/src/test` 使用与 MVC 相同的 Testcontainers MySQL 8.4、MongoDB 8.0、Redis 7.4 和 Flyway V1 至 V12 迁移，按 `demo.sql` 重建演示数据，并在测试中完成密码、AES 与 HMAC 回填。`FullContractTest` 共 12 个用例，覆盖：

- 登录、当前身份、角色投影、界面/API 权限、多 audience 与退出；
- 登录失败语义、密码 UTF-8 字节长度、改密撤销其他会话；
- 用户角色分配/撤销与冲突、角色 CRUD、部门/系统/权限目录；
- RBAC2 基数约束、违规响应字段和约束 CRUD；
- 身份目录部门树、成员搜索、用户查找和 403/404/400 错误；
- 审计查询筛选、分页、时间边界和 CSV 导出；
- 缓存键布局、版本键无 TTL、撤权后版本递增和界面/API 判定同步；
- 签名篡改返回 500 且整页失败；
- CORS 预检先于认证并拒绝未登记来源；
- 角色权限授予/撤销/冲突、角色继承路径与防环；
- 未知 JSON 字段、畸形 JSON 与过期会话；
- 100 个并发登录无 5xx。

测试 JVM 启用 `blockhound-junit-platform` 并传入 `-XX:+AllowRedefinitionToAddDeleteMethods`；`FullBlockHoundIntegration` 只放行 MongoDB 驱动内部生成会话标识和连接池内部锁，应用自身路由、缓存、R2DBC、BCrypt、AES/HMAC 与审计链路上的阻塞调用仍会让测试失败。测试运行期间日志中没有 `BlockingOperationError` 告警。

已执行的命令：

- `./mvnw -pl backend-full test`：12 个测试通过。
- `./mvnw -pl backend -Dtest=ConstraintEngineTest,OcpConstraintTest test`：11 个测试通过，确认 `rbac-core` 抽取未破坏原实现。
- `./mvnw -pl backend spotless:check`、`./mvnw -pl backend checkstyle:check`：通过。
- `python3 tooling/check-architecture.py`：通过。
- `RBAC_VERSION=test docker compose -f deploy/stack.yaml config -q`：通过。

## 8. 已知限制

- 本机未执行 Swarm 部署与 `benchmark.py --strategy full` 压测，性能对比数据和空闲/峰值资源占用需在集群部署后补充到 `docs/implementation`。
- 测试数据重建使用测试专用 JDBC 脚手架执行 Flyway 与演示 SQL，生产运行期 `backend-full` 仍只使用 R2DBC 连接池。
- 满血服务不执行数据库迁移；首次同时启动 MVC 与满血服务时，满血服务可能因表结构尚未创建而退出，由 Stack 的失败重启策略等待 MVC 完成迁移后恢复。
- 只读管理接口和审计查询尚未增加与 MVC 同名的 Micrometer 命中/回源指标，当前仅保留熔断状态与缓存写失败日志，性能观察应结合压测期间的应用日志与容器指标。
- 多实例部署下，写事务提交后版本递增经 50/100/200 毫秒重试仍失败时，只打开本实例读熔断并记录错误，写请求仍返回成功；其他实例继续命中旧缓存，直到 `app.cache.authz-ttl`（默认 60 秒）过期，撤权或授权变化最多滞后 60 秒。
- 写操作依赖 Redis 探活：Redis 不可用时即使 MySQL 可用，写接口仍返回 503 `CACHE_UNAVAILABLE`。这是为保证版本失效强一致而接受的可用性取舍。
- 登录流程在 R2DBC 事务内先写会话再写审计；审计失败会回滚会话，但若审计已写入而 R2DBC 提交随后失败，会出现“审计记为成功、会话未落库”的反向偏差。
- 版本递增重试不是幂等操作；命令已执行但响应超时时重试会多递增一次版本号，只造成额外的缓存失效，不影响鉴权正确性。
- `role_inheritance` 没有 HMAC 列（V3 迁移），直接改库篡改继承边不会被验签发现；该缺口与 MVC 实现一致。
