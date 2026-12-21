"""第三轮功能、约束、加密、审计、缓存、满血模型与四模型比较内容。"""

from round3_trace import trace_table

FOUR_MODELS = [
    ('结构化设计', '以事务脚本编排权限检查、约束校验、存储和审计', 'service.structured：StructuredUserService、StructuredRoleService', '是，BACKEND_STRATEGY=structured'),
    ('领域驱动设计', '以聚合和领域方法表达不变量，应用服务编排用例', 'service.ddd：User、Role、DddUserService、DddRoleService', '是，BACKEND_STRATEGY=ddd'),
    ('满血模型设计', '以 WebFlux + R2DBC + 响应式 Redis/Mongo 接入共享规则，函数式路由组织 HTTP 端点', 'backend-full：AuthRoutes、AuthHandler、ReactiveAuthService、Reactive*Repository', '是，rbac_v33_full 的 full 服务'),
    ('函数式设计', '以纯函数、不可变数据、显式结果和副作用边界组织规则，不做 I/O', 'rbac-core：ConstraintRegistry、AesGcmCipher、HmacSigner、RelationConstraint', '否，作为内核和设计视角'),
]

MODEL_COMPARE = [
    ('主要组织单位', '用例方法、事务脚本', '聚合、实体、值对象、应用服务', 'Handler、R2DBC 仓储、响应式缓存与审计', '纯函数、不可变记录、组合子'),
    ('不变量位置', 'Service 中显式检查并调用共享策略', '聚合方法内调用共享策略', '共用 rbac-core 约束策略，响应式服务编排', '约束求值函数 RelationSnapshot × ProposedChange → Optional<Violation>'),
    ('状态与事务', '角色集合由用例读取，@Transactional 包住脚本', '聚合判定变更，应用服务事务写入关系', '不可变 Mono/Flux，TransactionalOperator', '无共享可变状态，事务在外层边界'),
    ('依赖方向', 'Service → Store 端口', 'Domain ← Application → Port', 'Handler → Reactive Port → R2DBC', '内核不依赖框架'),
    ('扩展新约束', '新增策略 Bean，Service 不改', '新增策略 Bean，聚合不改', '共用策略 Bean，Handler 不改', '新增纯函数并组合'),
    ('审计失败处理', '事务内同步写 Mongo，失败 503 回滚', '同左，由应用服务统一处理', '响应式事务内插入，失败返回 503', '纯函数只表示结果，失败语义在外层'),
    ('缓存失效', '提交前探活、afterCommit 递增版本', '同左', '响应式版本键与 ReactiveCacheInvalidator', '版本计算是纯函数，Redis 操作在边界'),
    ('授予用户角色', 'UserController.assign → StructuredUserService.assign → Rbac2Policy.checkUserRole → JpaManagementStore', 'UserController.assign → DddUserService.assign → User.assign → Rbac2Policy.checkUserRole → JpaManagementStore', 'ManagementHandler.assignUserRole → ReactiveUserService.assign → ReactiveConstraintPolicy.checkUserRole → AuthorizationR2dbcRepository', 'ConstraintRegistry.require → CardinalityConstraint.check 等规则；从关系快照和拟议变更得出校验结果'),
    ('测试证据', 'Structured*ContractTest、ConstraintContract', 'Ddd*ContractTest、领域对象测试', 'FullContractTest、FullBlockHoundIntegration', 'ConstraintEngineTest、CryptoPrimitivesTest'),
    ('适用场景', '规则简单、交付优先、MVC 运维成熟', '规则复杂、生命周期和状态迁移明显', '高并发读、长连接、响应式链路', '规则密集、需要高可测性和可组合性'),
    ('维护成本', '规则增长时，事务脚本需要保持步骤清晰', '需要维护聚合与存储数据之间的映射', '需要同时维护 MVC 与响应式调用链的契约', '事务、HTTP 和持久化由调用者负责'),
]

TEACHER_SOURCE = 'https://gitee.com/mingqcn/course-project-mgt/blob/64ef8e8176729e7110f42c532095c1172f90e4ff'
RBAC_SOURCE = 'https://github.com/Bensonbenyi/RBAC/blob/main'
CORE_JAVA = 'rbac-core/src/main/java/cn/edu/xmu/rbac'
MVC_JAVA = 'backend/src/main/java/cn/edu/xmu/rbac'


def source(path, label):
    return f'{RBAC_SOURCE}/{path}[{label}]'


def design_analysis(fig, table, heading):
    s = f'''{heading} FullPower 与课程示例的职责分配

课程示例的 FullPower 单体在 `service.fullpower` 内划分 `application` 和 `domain`。`FullPowerCourseService` 开启事务，`CourseCatalogService` 装载领域对象，`Course.review` 检查状态、应用审核决定并经领域仓储端口保存。基础设施负责 Spring Data JPA 适配。课程仓库另有按聚合拆分微服务的版本线。图中的左列以该仓库 `64ef8e8` 的单体代码和包图为准。
{TEACHER_SOURCE}/docs/design/package-diagram-fullpower-current-code.svg[课程示例包图] 和 {TEACHER_SOURCE}/docs/fullpower-microservices-design.md[微服务拆分设计]。

权限平台将响应式入口放在独立的 `backend-full`。`ReactiveUserService.assign` 管理事务、读取授权集合并执行写入，约束交给 `rbac-core` 的关系规则。它和 MVC 接口使用同一套 MySQL 结构、规则和 HTTP 契约。这样可以独立部署高频鉴权路径，新增约束也只需维护一份规则。课程示例把有明确生命周期的课程状态及保存职责放入对象，沿 `Course.review` 更容易追到规则和状态变化。权限平台的 `User.assign` 只在 MVC 的 DDD 实现中负责领域决策。响应式实现目前由服务承担关系写入，尚未达到课程示例的领域对象职责分配。

'''
    s += fig('round3-fullpower-comparison', '课程示例与权限平台 FullPower 职责对照')
    s += f'\n{heading} 七大设计原则\n'
    s += table(['原则', '代码位置', '设计理由与验证'], [
        ('单一职责', source(f'{MVC_JAVA}/infrastructure/audit/AuditSanitizer.java', 'AuditSanitizer'),
         '集中管理审计字段白名单和脱敏规则。Controller、业务用例和 Mongo 仓储各自保留接口、用例与持久化职责。'),
        ('开闭原则', source(f'{CORE_JAVA}/core/constraint/ConstraintRegistry.java', 'ConstraintRegistry'),
         '新增约束实现和参数解析 Bean 即可注册。LIST_LIMIT 的两种集成测试保留原用例代码并验证新增规则。'),
        ('里氏替换原则', source(f'{CORE_JAVA}/service/port/UserUseCase.java', 'UserUseCase'),
         '结构化与 DDD 实现接受同一输入，保持状态码、部门范围和关系落库行为。共用 ManagementContract 验证替换后的行为。'),
        ('接口隔离原则', source(f'{CORE_JAVA}/service/port/RoleUseCase.java', 'RoleUseCase') + ' 与 ' + source(f'{CORE_JAVA}/service/port/UserUseCase.java', 'UserUseCase'),
         '角色管理入口依赖角色端口，用户管理入口依赖用户端口。查询用户与角色维护可以沿各自接口阅读。'),
        ('依赖倒置原则', source(f'{CORE_JAVA}/service/port/EffectiveAccessStore.java', 'EffectiveAccessStore'),
         '鉴权用例依赖共享端口，由 JPA 和缓存适配器提供数据。缓存键、具体仓储和连接设置留在基础设施层。'),
        ('迪米特法则', source(f'{MVC_JAVA}/service/ddd/domain/User.java', 'User.assign'),
         '聚合只使用传入的角色、可分配标记、已授角色集合和策略端口。应用服务先加载数据，聚合无需遍历仓储或数据库实体。'),
        ('合成复用原则', source(f'{MVC_JAVA}/infrastructure/cache/CachedEffectiveAccessStore.java', 'CachedEffectiveAccessStore'),
         '缓存适配器组合底层访问实现。缓存未命中或不可用时委托底层访问，授权查询仍沿同一个端口返回。'),
    ], '2,3,7')
    return s


def detail_round3(fig, table):
    s = '''==== RBAC2 约束管理

用例 CONSTRAINT-001 维护约束定义：管理员分页查看基数、互斥、共现约束，按类型切换表单字段，保存后刷新列表；可以启停或删除。约束类型、关系类型和作用域创建后固定，编辑只允许名称、参数、启用状态和说明。删除确认提示“已有授权不会回滚，但后续写入不再检查该约束”。

'''
    s += table(['编号', '方法与路径', '操作许可', '说明'], [
        ('CON-01', 'GET /api/constraints', 'constraint.manage', '按 relationType、enabled 过滤并从第 0 页分页。'),
        ('CON-02', 'GET /api/constraints/{id}', 'constraint.manage', '返回约束定义与规范化参数。'),
        ('CON-03', 'POST /api/constraints', 'constraint.manage', '校验类型、关系、作用域和参数；标识重复返回 409。'),
        ('CON-04', 'PATCH /api/constraints/{id}', 'constraint.manage', '仅修改名称、参数、启用状态和说明；参数错误返回 400 INVALID_CONSTRAINT_PARAMETERS。'),
        ('CON-05', 'DELETE /api/constraints/{id}', 'constraint.manage', '删除后该约束不再参与后续写入求值。'),
    ], '1,4,3,5')
    s += fig('round3-constraint-class', 'RBAC2 约束类图')
    s += fig('round3-constraint-activity', '约束求值活动图')
    s += '''==== 约束拒绝的授权变更

用例 GRANT-003 在用户角色和角色权限写入时求值已启用约束。结构化服务在事务内取得关系快照后调用 Rbac2Policy；DDD 服务在聚合校验后调用同一策略；满血服务在 TransactionalOperator 事务内调用同一策略。违规返回 409，响应含 message、constraintKey、constraintType 和 details，事务回滚且不写审计成功事件。

参数校验在创建或修改约束时进行：基数 max 为 0 至 1000000 的整数；互斥 memberIds 至少两个且不重复；共现 ifMemberId 必须在 requireMemberIds 之外，依赖成员不重复。前端只做必填、数字范围和成员不重复提示，最终以服务端 400 为准。

'''
    s += table(['约束类型', '适用关系', '参数', '语义与判定'], [
        ('CARDINALITY 基数', 'USER_ROLE、ROLE_PERMISSION', 'measure、max', 'measure 为 ROLES_PER_USER、USERS_PER_ROLE、PERMISSIONS_PER_ROLE、ROLES_PER_PERMISSION；max 取 0 至 1000000；变更后一侧数量大于 max 时拒绝。'),
        ('MUTUAL_EXCLUSION 互斥', 'USER_ROLE、ROLE_PERMISSION', 'memberIds', '同一集合内列出的成员不能同时存在；成员至少两个且不重复，已在集合中的成员重复加入不重复计数。'),
        ('COEXISTENCE 共现', 'USER_ROLE、ROLE_PERMISSION', 'ifMemberId、requireMemberIds', '加入主体时依赖成员必须同时存在；移除依赖成员而主体仍存在时拒绝；先移除主体再移除依赖允许。'),
    ], '2,3,3,7')
    s += table(['作用域', '适用关系', '匹配规则'], [
        ('GLOBAL', 'USER_ROLE、ROLE_PERMISSION', '始终参与求值，统计全量关系成员。'),
        ('DEPARTMENT', 'USER_ROLE、ROLE_PERMISSION', '按主体用户所属部门或操作者部门与 scopeRef 匹配；角色经 department_role 限定到部门可分配集合。'),
        ('SYSTEM', 'ROLE_PERMISSION', '按目标权限所属系统与 scopeRef 匹配，计数按该系统过滤。'),
    ], '3,3,6')
    s += '''开闭扩展步骤：实现 RelationConstraint 和 ConstraintParameterParser 各一个 Bean，在约束定义中提交新类型；DefaultRbac2Policy、结构化服务、DDD 服务与满血服务不修改。OcpConstraintTest 以 LIST_LIMIT 类型验证创建、授权成功及超限 409。约束写入前在事务内锁定用户、角色或权限行并读取启用定义；并发变更由行锁串行化，违规升级失败返回 409 CONSTRAINT_VIOLATED 并携带 constraintKey、constraintType、details。

==== 修改密码与数据保护格式

用例 AUTH-005 调用 PUT /auth/password，输入 currentPassword 和 newPassword。当前密码校验失败返回 401；新密码按 UTF-8 字节长度校验为 8 至 72，且不能等于当前密码；成功后写入 BCrypt 哈希并撤销该账号其他设备的会话，返回 204。个人资料页提交时禁用按钮，成功提示“密码已修改，其他设备的会话已退出”。

'''
    s += table(['保护对象', '算法与存储格式', '密钥与边界', '校验与失败语义'], [
        ('用户密码', 'BCrypt，$2a/$2b/$2y 前缀，cost 默认 10；password_hash 保存 60 字符哈希，启动回填以手机号生成初始密码', '密钥不参与哈希；仓库不保存明文密码', '登录与改密使用 BCryptPasswordEncoder.matches；非法哈希或不匹配统一 401'),
        ('姓名、电话', 'AES-256-GCM，存储为 v1: + Base64(12 字节随机 IV ‖ 密文 ‖ 128 位认证标签)', 'APP_AES_KEY 32 字节，从环境变量或 Docker Secret 读取', '篡改、错误密钥或畸形密文抛 DATA_INTEGRITY_VIOLATION，接口返回 500'),
        ('用户资料', 'HMAC-SHA256，覆盖 id、username、解密后的 name、phone、departmentId、passwordHash，输出 64 位小写十六进制', 'APP_HMAC_KEY 至少 32 字节', '读取时重算并常量时间比较；改字段、换部门或删除 user_hmac 返回 500'),
        ('用户角色关系', 'HMAC-SHA256，覆盖 userId、roleId', '同上', '加载关系及有效权限计算前验签，替换 role_id 返回 500'),
        ('角色权限关系', 'HMAC-SHA256，覆盖 roleId、permissionId', '同上', '加载角色权限及有效权限计算前验签，替换 permission_id 返回 500'),
    ], '2,4,3,4')
    s += fig('round3-crypto-flow', '加密、哈希与签名数据流')
    s += '''==== 审计查询与导出

用例 AUDIT-001 允许按权限范围查询审计日志：audit.view.all 可查看全部事件，audit.view 仅查看操作者所属部门事件，系统级和无法归属事件只对全量权限可见。筛选条件包括时间范围、事件类型、结果、操作者、目标类型和目标编号；分页从第 0 页开始且 size 最大 100。用例 AUDIT-002 复用同一筛选导出 UTF-8 CSV 附件，最多一万行，包含时间、事件、结果、操作者、部门和目标等字段，不导出变更前后字段。

'''
    s += table(['编号', '方法与路径', '操作许可', '说明'], [
        ('AUD-01', 'GET /api/audit-logs', 'audit.view.all 或 audit.view', '按筛选条件倒序分页查询 MongoDB audit_log。'),
        ('AUD-02', 'GET /api/audit-logs/export', 'audit.view.all 或 audit.view', '导出 CSV 附件，格式只支持 csv。'),
    ], '1,4,3,5')
    s += table(['审计文档字段', '内容'], [
        ('eventType / outcome', '事件类型与 SUCCESS、DENY、ERROR 结果；覆盖登录、退出、改密、管理变更、约束拒绝、鉴权拒绝、完整性失败'),
        ('actor / departmentId / targetSystem', '操作者编号、账号、所属部门与目标系统标识'),
        ('targetType / targetId / action', '对象类型、对象主键与用例动作'),
        ('reason / requestId / durationMillis', '错误或拒绝原因码、请求关联编号与耗时'),
        ('changes / scope', '白名单字段的变更前后值（不记录密码、手机号明文、令牌）与事件范围'),
    ], '3,7')
    s += '''审计写入由 MongoAuditRecorder 在 MySQL 业务事务内同步执行；插入失败抛出 AuditUnavailableException 并映射为 503 SERVICE_UNAVAILABLE，业务事务回滚，登录不签发令牌。查询通过 audit.view（本部门）或 audit.view.all（全部）过滤，系统级事件仅全量权限可见；导出最多一万行 CSV。满血模型使用 ReactiveAuditRecorder 与 ReactiveMongoTemplate，故障语义一致。

'''
    s += fig('round3-audit-sequence', 'MongoDB 审计写入时序')
    s += table(['对象', '格式与行为'], [
        ('Redis Spring Cache 键', 'rbac:cache:v1:{perm|roles}:{uv}:{cv}:{suffix}；perm 的 suffix 为 userId:systemKey，roles 的 suffix 为 userId'),
        ('版本键', '用户维度 uv 与目录维度 cv；写事务提交前执行 Redis PING 探活，失败返回 503 并回滚；afterCommit 递增版本键，旧缓存键因版本不匹配不再命中并由 TTL 回收'),
        ('TTL 与降级', '缓存值默认 TTL 60 秒；版本键无 TTL；读失败打开 CacheGuard 熔断并回源 MySQL，结果不缓存错误；失效递增失败重试三次后熔断，恢复后补递增'),
        ('指标', 'rbac.cache.permissions.hit、miss、load、error 与 rbac.cache.load.duration，用于命中率、回源次数和 P95 统计'),
    ], '3,7')
    s += '''==== 授权读缓存与版本失效

鉴权读路径先读取 Redis 中的目录版本键 uv（用户维度）和 cv（角色维度），再读取对应版本的缓存键；未命中时单飞回源 MySQL 并写入默认 TTL 60 秒的缓存。写事务提交前执行 Redis PING 探活，失败返回 503 并回滚；提交后通过 afterCommit 递增版本键，旧缓存键不再命中并由 TTL 回收。Redis 读故障时熔断并回源 MySQL；失效递增失败时打开熔断，本实例回源已提交 MySQL 数据，恢复后递增版本键。

'''
    s += fig('round3-cache-sequence', 'Redis 授权缓存与失效时序')
    s += '''==== 满血模型与响应式 API

满血模型 backend-full 使用 Spring WebFlux、R2DBC、响应式 Redis 和响应式 Mongo，以 RouterFunction 与 Handler 组织 HTTP 端点。登录、/auth/me、权限检查、API 权限检查、管理写操作、约束管理和审计查询均在响应式链路完成。它与 MVC 两套实现共用 MySQL 表、约束定义、密钥、Mongo 审计集合和 Redis 版本键，不执行 Flyway 迁移，启动时校验表和列存在。Nginx 将 /full-api/ 去前缀转发到 full 服务。

'''
    s += table(['能力', '响应式实现位置', '说明'], [
        ('HTTP 端点', 'AuthRoutes、ManagementRoutes、MethodNotAllowedRoutes', 'RouterFunction 与 Handler 组织登录、/auth/me、权限检查、改密、管理、约束与审计端点'),
        ('R2DBC 仓储', 'UserR2dbcRepository、AuthorizationR2dbcRepository、ConstraintR2dbcRepository、SessionR2dbcRepository、AuditReactiveRepository', '使用 DatabaseClient/TransactionalOperator 访问同一 MySQL；不执行 Flyway 迁移'),
        ('缓存与审计', 'ReactiveAuthzCache、ReactiveCacheInvalidator、ReactiveAuditRecorder', '复用相同 Redis 版本键与 MongoDB audit_log 集合；启动由 SchemaValidator 校验 V10–V13 关键表和列'),
        ('非阻塞与部署', 'FullBlockHoundIntegration、/full-api/ 路由', 'BlockHound 验证事件循环无应用阻塞；Nginx 去除 /full-api/ 前缀转发 full:8080，服务故障不影响默认 MVC /auth 链路'),
    ], '3,4,5')
    s += fig('round3-reactive-login', '满血模型响应式登录时序')
    s += '''==== 四模型定义与调用链

对照用例为 `POST /api/users/{id}/roles`。结构化服务持有变更前的角色集合，检查策略后写入关联。DDD 应用服务从用户资料构建领域对象，`User.assign` 校验可分配性和约束，角色关联由应用服务持久化。两条 MVC 路径由应用服务的 `@Transactional` 管理事务。满血路径通过 `TransactionalOperator` 管理响应式事务，`ReactiveUserService.assign` 读取关系集合、调用策略并写入关联。函数式内核以关系快照和拟议变更为输入，返回 `Optional<Violation>`，事务与写入由调用者负责。

'''
    s += table(['模型', '本轮定义', '代码位置', '是否可部署'], FOUR_MODELS, '2,4,4,3')
    s += table(['维度', '结构化', 'DDD', '满血模型', '函数式'], MODEL_COMPARE, '2,3,3,3,3')
    return s + design_analysis(fig, table, '====')


def outline_architecture(fig, table):
    s = fig('round3-architecture', 'OV-ARCH-02 第三轮三模块架构')
    s += '==== 第三轮架构决策\n\n'
    s += table(['决策', '内容', '需求依据', '质量目标'], [
        ('AD-08', 'RBAC2 约束集中于 rbac-core，策略 Bean 注册可扩展', 'REQ-F-08；REQ-N-10', '开闭原则、规则一致性'),
        ('AD-09', 'BCrypt 密码、AES-GCM 姓名电话、HMAC 签名，密钥走 Secret', 'REQ-F-09；REQ-N-01', '机密性、完整性、密钥边界'),
        ('AD-10', 'MongoDB 同步审计与 MySQL 事务同成败', 'REQ-N-06', '审计一致性、故障拒绝'),
        ('AD-11', 'Redis 版本化授权缓存与提交后递增', 'REQ-N-07', '撤权 3 秒生效、故障回源'),
        ('AD-12', 'WebFlux + R2DBC 满血模型独立服务共用契约与表', 'REQ-N-08', '高频响应式 API、契约一致'),
    ], '1,4,3,3')
    return s


def outline_scenarios(table):
    s = '''==== S5 安全 U-S2 直接改库篡改

攻击者或误操作直接修改数据库中的用户资料、角色关系或签名列。平台读取时校验 AES-GCM 认证标签与 HMAC-SHA256 签名，校验失败返回 500 DATA_INTEGRITY_VIOLATION，不返回篡改后的数据或签发令牌。对应 REQ-N-01、REQ-F-09。

'''
    s += table(['ATAM 要素', '内容'], [
        ('刺激源', '直接修改数据库的越权者或误操作'),
        ('刺激', '修改用户姓名、用户角色或角色权限字段或签名'),
        ('环境', '正常运行，应用从 Secret 读取当前密钥'),
        ('制品', 'AesStringConverter、DataIntegrityGuard、HmacSigner'),
        ('响应', '重新计算签名或解密失败，拒绝返回数据'),
        ('响应度量', '篡改检测响应为 500 DATA_INTEGRITY_VIOLATION；越权数据返回数为 0'),
    ], '2,7')
    s += '''==== S6 性能 U-P2 缓存命中与满血高频鉴权

持续鉴权请求在 Redis 命中时直接使用版本化有效权限缓存，未命中时回源 MySQL；满血模型事件循环处理高频登录和鉴权。对应 REQ-N-02、REQ-N-07、REQ-N-08。

'''
    s += table(['ATAM 要素', '内容'], [
        ('刺激源', '负载发生器'),
        ('刺激', '高频权限检查、/auth/me 与用户角色查询'),
        ('环境', '与部署说明相同的资源限制，预置合成账号与授权'),
        ('制品', 'Redis 版本缓存、MySQL 关联查询、WebFlux 事件循环'),
        ('响应', '命中返回缓存；未命中单飞回源并写缓存'),
        ('响应度量', '记录命中率、回源次数、吞吐与 P95；错误率 0，撤权 3 秒内生效'),
    ], '2,7')
    s += '''==== S7 可用性 U-A2 Mongo / Redis 故障

Mongo 不可用时管理写返回 503 并回滚，登录返回 503 不签发令牌；Redis 读故障时熔断回源 MySQL，写前探活失败返回 503 并回滚；失效递增失败时熔断并在恢复后递增版本。对应 REQ-N-06、REQ-N-07、REQ-N-03。

'''
    s += table(['ATAM 要素', '内容'], [
        ('刺激源', '运维停止依赖服务或注入故障'),
        ('刺激', 'Mongo、Redis 停止或版本递增失败'),
        ('环境', '正常运行中的 Swarm 服务'),
        ('制品', 'MongoAuditRecorder、CacheGuard、TransactionalAuthzInvalidator'),
        ('响应', '按故障语义拒绝写事务或回源 MySQL，恢复后重新校验'),
        ('响应度量', 'Mongo 写失败 503 且 MySQL 无变化；Redis 读回源结果正确；不出现旧允许'),
    ], '2,7')
    s += '''==== S8 可修改性 U-M2 新增约束类型

开发者新增一个约束类型实现 Bean 并注册定义。Rbac2Policy、结构化服务、DDD 服务和满血服务不修改；测试配置注册自定义类型后，创建并触发违规写入返回 409。对应 REQ-F-08、REQ-N-04。

'''
    s += table(['ATAM 要素', '内容'], [
        ('刺激源', '开发者'),
        ('刺激', '新增自定义 RelationConstraint 实现与参数解析器'),
        ('环境', '编译与契约测试环境'),
        ('制品', 'ConstraintRegistry、Rbac2Policy、业务服务'),
        ('响应', '注册表按类型调用新实现，既有服务无需改动'),
        ('响应度量', 'Rbac2Policy 与业务服务修改数为 0；OcpConstraintTest 通过'),
    ], '2,7')
    return s


def outline_models(fig, table):
    s = fig('round3-constraint-class', 'OV-CLASS-03 RBAC2 约束类图')
    s += fig('round3-constraint-activity', 'OV-ACT-03 约束求值活动图')
    s += fig('round3-crypto-flow', 'OV-DATA-04 加密、哈希与签名数据流')
    s += fig('round3-audit-sequence', 'OV-SEQ-01 MongoDB 审计写入时序')
    s += fig('round3-cache-sequence', 'OV-SEQ-02 Redis 授权缓存与失效时序')
    s += fig('round3-reactive-login', 'OV-SEQ-03 满血模型响应式登录时序')
    s += '=== 四模型比较\n\n' + table(['模型', '本轮定义', '代码位置', '是否可部署'], FOUR_MODELS, '2,4,4,3')
    s += table(['维度', '结构化', 'DDD', '满血模型', '函数式'], MODEL_COMPARE, '2,3,3,3,3')
    return s + design_analysis(fig, table, '===')


def deployment_round3(table):
    return table(['服务', '节点', '内存上限', '卷', '说明'], [
        ('db', 'db 节点', '512M', 'mysql_data', 'MySQL 8.4，Flyway 迁移'),
        ('mongo', 'db 节点', '384M', 'mongo_data', 'MongoDB 8.0，审计集合'),
        ('redis', 'manager', '128M', '无', 'Redis 7.4，授权读缓存'),
        ('rbac', 'manager', '768M', 'rbac_logs', 'MVC structured / ddd'),
        ('full', 'manager', '512M', 'rbac_logs', 'WebFlux + R2DBC 满血模型'),
        ('course', 'manager', '512M', '无', '课程系统后端'),
        ('web', 'manager', '64M', '无', 'Nginx 与两个前端'),
    ], '2,3,2,3,5')


def interfaces_round3(table):
    return table(['接口编号', '路由范围', '核心输入 / 输出', '需求'], [
        ('API-CON', '/api/constraints 及 /{id}', '类型、关系、作用域、参数 / 约束定义分页与详情', 'REQ-F-08'),
        ('API-AUD', '/api/audit-logs 与 /export', '时间、事件、结果、操作者、目标筛选 / 审计分页与 CSV', 'REQ-N-06'),
        ('API-PWD', 'PUT /auth/password', '当前密码与新密码 / 204 或 400/401/503', 'REQ-F-09'),
    ], '2,5,4,2')


def detail_requirements_appendix(table):
    s = '''== 附录 A 需求规格补充与历史需求迁移

本附录把原 docs/统一权限管理系统需求规格说明书.md（原版本 2.1，已归档）中仍有约束力的目标、数据流、性能、运行、故障、安全、审计与验收内容迁入本说明书，并按 v4.0.0 当前实现口径修订。原稿中与精简基线不一致的组织维护、员工维护、跨部门调动、全局角色模板和外部目录上报条目，在原功能需求迁移对照中逐项说明处置结果，不再作为现行需求。

=== 目标与当前落点
'''
    s += table(['原需求目标', '当前 v4.0.0 落点'], [
        ('集中维护组织和员工身份，管理员按管理范围维护数据', '部门、账号和权限目录通过 SQL 与 Flyway 迁移维护；平台仅提供只读目录查询；管理范围限定为操作者所属部门（BR-02、BR-03、BR-10）。'),
        ('为多个独立系统提供统一登录，同一浏览器访问多系统免重复输入身份', '接入平台自身与课程管理系统；平台采用用户名加密码（演示初始密码为手机号）、MySQL 会话与 RS256 JWT；课程前端与后端按统一身份接口接入。'),
        ('接收各系统不同的权限目录，按部门维护角色与员工授权', '权限目录由迁移 SQL 登记为只读，角色由部门经 department_role 登记为可分配并配置跨系统权限；界面码与 API 码独立授予（BR-13）。'),
        ('业务系统执行受控操作前取得统一鉴权结论，权限变更最多 3 秒影响后续请求', 'AUTH-05/AUTH-06 实时检查界面与 API 权限；Redis 版本化缓存及提交后版本递增使撤权、授权 3 秒内可见（REQ-N-07）。'),
        ('支持早高峰登录与持续鉴权，并给出可复现的性能测试条件', '保留 ACC-P-001 至 ACC-P-005 验收口径，提供 benchmark.py 与结构化、DDD、满血模型三策略压测及缓存指标。'),
        ('通过业务系统展示登录、授权、拒绝、撤权及故障处理', '通过权限后台和老师原版课程系统演示；页面含用户、角色、约束、审计、改密与课程师生工作台。'),
        ('保留关键事件审计，以需求、DFD、模块和测试对应关系支持课程验收', '登录、退出、改密、管理变更、约束拒绝、鉴权拒绝、完整性失败写入 MongoDB audit_log；需求追溯矩阵见概要设计附录，测试设计见附录 B。'),
    ], '4,7')

    s += '''=== 运行环境、资料来源与条件限制

管理后台与课程系统通过桌面版 Chrome、Edge 访问，不要求移动端适配。平台管理员身份由角色权限表达，不自动产生业务系统操作权限。本地和 Swarm 运行所需的 Java 21、Spring Boot 4.1.2、MySQL 8.4、MongoDB 8.0、Redis 7.4 及构建入口见第 8 章与部署说明。

原始初始化资料与当前演示口径如下。来源表格保存在 docs/ 目录，当前导入脚本按相同结构生成合成账号，不复制真实个人信息。

'''
    s += table(['来源', '原始口径', '当前处理'], [
        ('员工表', '10,000 人，用户名和手机号唯一且非空；总公司 190 人、9 个分公司各 1,090 人', 'build-demo-directory.py 生成 10,000 个合成账号，初始密码为各自合成手机号，经 BCrypt、AES-GCM、HMAC 回填或预计算写入。'),
        ('部门表', '111 个组织节点，含 10 个公司和 101 个末级部门', '演示数据保留 111 个来源节点并挂到独立根部门；页面按 parentId 展示树，部门资料由 SQL 维护。'),
        ('员工组织归属', '54 名公司直属员工部门待确认，其余 9,946 人归属末级部门', '合成数据按演示脚本确定归属并绑定角色；不额外创建部门管理员或管理员身份。'),
        ('权限表', '18 个系统名称、359 条功能点记录；平台自身取 21 条，外部系统 338 条', '当前只登记统一权限管理后台与课程管理系统两个接入系统；其余系统目录保留为原始资料，不作为当前运行数据。'),
        ('五类岗位列', '系统管理员、公司领导、部门经理、项目经理、普通员工', '岗位名称不自动产生平台管理员身份或业务授权；角色由部门管理员配置。'),
    ], '2,4,5')

    s += '''登录、撤权与外部系统责任沿用以下约束：登录同时校验用户名和密码（课程端提交工号或学号与密码，后端以目标系统调用平台登录）；登录成功只证明身份有效，业务操作仍需按当前 RBAC 关系鉴权；退出撤销当前会话，原令牌后续请求返回 401；撤权、授权与角色变更在 3 秒内影响后续请求；平台不保存外部系统业务数据，外部系统负责本地业务记录和“本人”等业务数据范围校验。第三轮增加密码、AES-GCM、HMAC-SHA256、MongoDB 审计与 Redis 缓存要求，课程演示仍以正确性、安全边界和可复现证据为重点。

=== 数据描述、数据流与业务流程

概念领域模型、数据字典和 ER 图见第 3 章。原需求规格的上下文、一级与二级数据流按当前模块修订如下，顶层与第一层分析图见 AN-DFD-00、AN-DFD-01。

'''
    s += table(['数据流', '内容'], [
        ('F1／F2', '用户提交登录、改密、权限查询与退出请求，取得身份、权限结论或退出结果。'),
        ('F3／F4', '管理员提交用户角色、角色权限、继承、约束、审计查询与导出请求，取得分页结果或错误码。'),
        ('F5／F6', '课程系统提交登录、统一身份与 API 权限查询，取得身份资料或 allowed 结论；课程业务数据保存在课程库。'),
    ], '2,7')
    s += table(['加工', '当前责任', '信息集合与存储'], [
        ('P1 身份认证与会话', 'AuthService、ReactiveAuthService、BearerFilter、SessionStore', 'D1 用户与部门、D2 角色与权限、D3 登录会话。'),
        ('P2 目录查询', 'DepartmentService、SystemService、PermissionService、IdentityDirectoryService', 'D1、D2 的只读目录；系统与权限由 SQL 维护。'),
        ('P3 角色授权', 'StructuredRoleService、DddRoleService、ReactiveRoleService、ConstraintManagementService', 'D2 角色、权限、继承与 rbac_constraint 约束定义。'),
        ('P4 授权与鉴权', 'StructuredUserService、DddUserService、AccessPolicy、EffectiveAccessStore、Rbac2Policy、缓存装饰器', 'D4 用户角色、角色权限、角色继承；读取 Redis 版本化缓存。'),
        ('P5 审计查询与统计', 'MongoAuditRecorder、AuditQueryService、ReactiveAuditService、ReactiveAuditRecorder', 'D5 MongoDB rbac_audit.audit_log。'),
    ], '3,5,5')
    s += '''P4 的二级分解为：P4.1 校验约束并写入或撤销授权关系；P4.2 校验令牌、会话、目标系统与操作许可；P4.3 读取版本化有效权限或回源 MySQL 求并集；P4.4 输出允许、拒绝或错误结论，并将拒绝与异常写入审计。业务主流程包括统一登录与跨系统访问、角色配置与授权撤销、运行时鉴权与统一退出、数据库迁移与目录登记、依赖故障降级；原稿中的权限目录上报与员工跨部门调动属于已归档范围。

=== 原功能需求迁移对照

下表把原稿的 UPMS-REQ 用例编号对应到当前功能设计或处置结果。旧稿中的固定最高管理员、部门管理员、全局角色模板、组织与员工维护界面不再单独实现，当前以角色权限、SQL 数据维护和本说明书功能用例为准。

'''
    s += table(['原用例编号', '原用例名称', '当前对应与处置'], [
        ('AUTH-001', '管理员登录', '当前 AUTH-001 登录；管理员身份由角色权限决定，不再区分固定管理员表。'),
        ('AUTH-002', '员工经业务系统统一登录', '当前 AUTH-001、AUTH-005 改密与 COURSE-09 课程登录；课程后端按目标系统调用平台。'),
        ('AUTH-003', '复用统一会话进入其他系统', '平台以 JWT audience 与 X-Target-System 支持切换令牌内目标系统；浏览器跳转兑换登录结果的旧流程已由统一身份接口替代。'),
        ('AUTH-004', '结束当前统一会话', '当前 AUTH-003 退出，更新 revoked_at，原令牌返回 401。'),
        ('ORG-001', '维护公司和部门', '改为只读部门目录 DEPT-01；部门资料由 SQL 维护，不提供后台组织维护。'),
        ('EMP-001', '维护员工资料与状态', '改为 SQL 维护账号；当前提供 USER-01 查询、AUTH-005 改密与 CryptoBackfill 回填，不提供员工停用界面。'),
        ('EMP-002', '手工撤权后调动员工', '未纳入当前精简基线，归档为历史需求。'),
        ('ADM-001', '任命、取消管理员', '不设固定管理身份；以角色和权限码授权，相关规则由 RBAC1、RBAC2 约束和审计覆盖。'),
        ('SYS-001', '维护系统接入与部门可用系统', '改为只读业务系统目录 SYS-01；系统作用域约束支持按系统隔离计数。'),
        ('PERM-001', '接收、更新及停用目录权限', '改为只读权限目录 PERM-01；目录由 Flyway V1–V9 与 SQL 维护，不提供外部系统上报接口。'),
        ('ROLE-001', '维护全局模板', '未纳入当前基线；当前由部门登记可分配角色并维护跨系统权限，归档为历史需求。'),
        ('ROLE-002', '新建、修改、停用部门角色', '对应 ROLE-01、ROLE-03 至 ROLE-08、ROLE-10 至 ROLE-13，并受 RBAC2 约束保护。'),
        ('GRANT-001', '单个或批量分配、替换角色', '当前为 USER-07 分配用户角色；采用多对多关系，未实现按系统单角色替换与批量界面。'),
        ('GRANT-002', '单个、批量或全部系统撤权', '当前为 USER-08 撤销用户角色，幂等返回 204；不结束登录会话。'),
        ('AUTHZ-001', '判断业务操作权限', '当前 AUTH-05 界面权限、AUTH-06 API 权限；课程端按 operationId 调用；权限变更实时或缓存失效后生效。'),
        ('QUERY-001', '查询员工各系统角色和有效权限', '当前 /auth/me 返回角色与界面权限，ROLE-13 返回角色有效权限去重并集。'),
        ('AUDIT-001', '查询、查看和导出审计记录', '当前 AUD-01、AUD-02；MongoDB audit_log，部门或全量范围，CSV 最多一万行。'),
    ], '2,4,5')

    s += '''=== 性能需求与验收口径

原需求规定以下工作负载与指标，作为可复现的性能目标保留。当前仓库按第 7 章记录历史基线，并在部署后由 tooling/benchmark.py 对 structured、ddd、full 三种策略归档结果；缓存命中率、回源次数、P95 与故障演练结果分别写入 docs/implementation/。

'''
    s += table(['编号', '工作负载与时长', '指标与边界'], [
        ('ACC-P-001', '10,000 个不同有效账号在 60 秒内均匀发起首次完整登录，之后等待全部请求结束', '完整登录 P95 ≤ 3 秒，技术失败率 ≤ 1%；统计成功、失败、超时、最大耗时及实际发起速率。'),
        ('ACC-P-002', '10,000 个已登录账号轮转产生 1,000 次/秒鉴权，持续 5 分钟，共 300,000 次', '平台鉴权 P95 ≤ 300 毫秒，技术失败率 ≤ 1%；报告实际发送量和完成量。'),
        ('ACC-P-003', '100 名管理员并发执行常用查询与单项操作，持续 5 分钟', '查询、详情与单项管理操作 P95 ≤ 3 秒；无唯一性、单角色与隔离错误。'),
        ('ACC-P-004', 'ACC-P-002 持续鉴权期间同时施加 ACC-P-003 管理员负载', '两类请求分别统计并各自满足指标；登录峰值可单独测试。'),
        ('ACC-P-005', '持续鉴权下执行授权、换角、撤权、角色变更、退出及目录变更', '从提交成功起最迟 3 秒后的每次新请求反映新状态；旧允许结果不能续期。'),
    ], '2,4,5')
    s += '''性能测量需记录硬件、操作系统、运行时、数据库与缓存配置、数据准备、网络条件、预热与并发；延迟报告 P50、P95、最大值，单列失败、超时与未完成请求。第三轮缓存指标包括 rbac.cache.permissions.hit、miss、load、error 与加载耗时，验收要求撤权 3 秒内拒绝、授权后立即可见、Redis 读写与失效故障符合第 5 章语义。

=== 运行需求与故障处理

'''
    s += table(['方向', '交换目的', '责任与结果'], [
        ('浏览器到平台', '登录、改密、退出与统一身份查询', '平台校验凭据和会话，返回限定目标系统的 JWT；课程系统按目标系统调用。'),
        ('课程后端到平台', '验证登录结果、查询统一身份与 API 权限', '平台返回身份与 allowed；课程后端按本地名册与课程归属执行业务。'),
        ('业务系统后端到平台', '请求界面或 API 操作许可', 'AUTH-05/AUTH-06 按当前角色权限返回 allowed；未知 operationId 返回 404；超时或不可用返回 503。'),
        ('用户到平台', '退出或改密', '撤销当前或其他会话；原令牌后续请求 401。'),
        ('管理后台到平台', '用户、角色、继承、约束、审计管理与导出', '校验 JWT、当前系统 login、操作许可与部门范围；返回逐项结果、分页或错误码。'),
        ('外部系统到平台', '权限目录与业务数据', '目录由迁移与 SQL 维护；平台不保存业务数据，不参与业务事务回滚。'),
    ], '3,4,5')
    s += table(['故障情况', '当前处理语义'], [
        ('登录凭据错误或账号不存在', '统一返回 401，不泄露账号是否存在；不签发令牌。'),
        ('JWT 非法、会话撤销或过期', '401 UNAUTHORIZED；原令牌不能继续访问。'),
        ('目标系统未授权或跨部门', '403 FORBIDDEN；数据库关系不变。'),
        ('约束违规', '409 CONSTRAINT_VIOLATED，携带 constraintKey、constraintType、details；事务回滚。'),
        ('直接改库篡改', 'AES-GCM 解密或 HMAC 校验失败返回 500 DATA_INTEGRITY_VIOLATION，不返回篡改数据。'),
        ('MySQL 读写故障', '返回 503；写事务回滚，故障解除后可读；不缓存错误结果。'),
        ('Mongo 审计不可用', '管理写与登录返回 503 并回滚，登录不签发令牌；退出已结束会话不恢复；匹配 AuditUnavailableException。'),
        ('Redis 读故障或失效递增失败', '读故障熔断并回源 MySQL；写前探活失败返回 503 并回滚；失效递增失败重试三次后熔断，恢复后补递增，不长期保留旧允许。'),
        ('满血模型服务故障', '独立服务不可用不影响默认 MVC /auth 链路；/full-api/ 请求返回服务不可用。'),
        ('CSV 导出或外部依赖失败', '返回错误，不改变原日志或授权数据；可重试。'),
    ], '3,7')

    s += '''=== 其他需求

可用性：统一登录页与后台显示明确的失败和下一步提示；分页有界；批量或删除前说明影响；权限拒绝和约束错误显示原因码与约束 key，不显示密码、令牌或堆栈。

权限隔离与安全：列表、详情、变更、导出均校验操作者与目标对象部门；界面码与 API 码分别判断，前端隐藏不能替代后端鉴权；未知、缺失或停用权限默认拒绝；密码只存 BCrypt 哈希，姓名电话只存 AES-GCM 密文，用户和两类关系均带 HMAC 签名；密钥只从环境变量或 Docker Secret 读取，不进入仓库、镜像、日志或审计文档。

审计与一致性：登录成功与失败、退出、改密、管理变更、约束拒绝、鉴权拒绝和完整性失败同步写入 MongoDB；普通权限只读本部门，audit.view.all 可读全部；CSV 最多一万行且不导出变更前后字段；正常服务期间关键事件同步留痕，故障期间按运行需求与故障处理一节拒绝写事务并明确缺口，不做可靠暂存与补录。

=== 第三轮验收需求（R3-01 至 R3-20）

本表按当前实现与证据状态修订原需求规格第 8 章。附录 B 按编号列出可定位到代码的用例。运行、部署与发布记录见 docs/implementation/。

'''
    s += table(['编号', '要求', '通过条件与检查', '证据与当前状态'], [
        ('R3-01', 'RBAC2 基数约束', '用户角色、角色权限各有基数用例；max-1、max、max+1 边界正确；并发不超限', 'ConstraintEngineTest、ConstraintContract；已实现并本地验证'),
        ('R3-02', 'RBAC2 互斥约束', '同类成员不能共存；作用域隔离；并发添加只成功一个', 'ConstraintEngineTest、ConstraintContract；已实现并本地验证'),
        ('R3-03', 'RBAC2 共现约束', '主体加入要求依赖已在；移除依赖被拒；先移主体再移依赖成功', 'ConstraintEngineTest、ConstraintContract；已实现并本地验证'),
        ('R3-04', '约束开闭原则', '新增类型只加一个 RelationConstraint Bean 与参数解析器，不改 Rbac2Policy 与两套 Service', 'OcpConstraintTest（LIST_LIMIT）；已实现并本地验证'),
        ('R3-05', 'BCrypt 密码', 'password_hash 以 $2 开头；正确密码登录、错误密码 401；7/8/72/73 字节边界正确', 'PasswordPolicyTest、IdentityContract、CryptoBackfillTest；已实现并本地验证'),
        ('R3-06', 'AES 姓名电话', 'name、phone 以 v1: 开头且不等于明文；接口返回明文；篡改密文失败', 'CryptoPrimitivesTest、IdentityContract、FullContractTest；已实现并本地验证'),
        ('R3-07', 'HMAC 用户与关系', '用户、用户角色、角色权限均有签名；改字段、换关系或删签名返回 500 DATA_INTEGRITY_VIOLATION', 'CryptoPrimitivesTest、IdentityContract、FullContractTest；已实现并本地验证'),
        ('R3-08', '密钥管理', '本地、测试、Swarm 从环境或 Secret 读取；仓库、镜像、日志无密钥', 'deploy/README.md、generate-keys.sh 和 Swarm Secret 引用'),
        ('R3-09', 'MongoDB 审计', '登录、退出、管理变更、约束拒绝、鉴权拒绝、完整性失败可查询；部门隔离；CSV 导出', 'AuditContract、AuditQueryServiceTest；线上审计数据见部署证据'),
        ('R3-10', '审计失败语义', 'Mongo 停机时管理写 503 且回滚；登录 503 无令牌；恢复后正常', 'AuditFaultContractTest 验证故障及事务回滚'),
        ('R3-11', 'Redis 读缓存', '角色和权限读缓存带 TTL；撤权 3 秒内拒绝；授权后立即可见', 'CacheContract、StructuredCacheTtlContractTest 与线上 Redis 复核'),
        ('R3-12', '缓存失败语义', 'Redis 读故障熔断回源；写前探活失败 503 并回滚；失效失败熔断并在恢复后递增', 'CacheFaultContract、TransactionalAuthzInvalidatorTest；本地故障注入'),
        ('R3-13', '结构化与 DDD 同步', '同一请求在两种策略下状态码、字段、错误码相同', 'Structured*ContractTest、Ddd*ContractTest 运行同一套契约'),
        ('R3-14', '满血模型高频 API', '登录、/auth/me、权限检查、API 权限由 WebFlux + R2DBC 提供；BlockHound 无告警；契约一致', 'FullContractTest、FullBlockHoundIntegration、blockhound.txt；线上健康入口见部署证据'),
        ('R3-15', '技术栈限定', '依赖仅含 Spring MVC、WebFlux、JPA、MongoDB、R2DBC、Spring Cache 与 Spring Security；无 MyBatis/JDBC 业务访问', 'check-architecture.py、各模块 pom.xml；架构检查通过'),
        ('R3-16', '后端测试', '现有与新增套件全部通过；三模块覆盖率门槛通过', 'test-summary-4.0.1.json：273+31+60 项，行/分支遗漏 0；已通过'),
        ('R3-17', '前端与联调', '登录改密、约束页、审计页、部门授权树可用；真实课程网页任意测试角色登录、菜单权限、撤权生效', 'frontend Vitest 8 项通过；Playwright 52 项通过（含 department-tree 与 course-login 真实课程网页回归）；数据库断言通过'),
        ('R3-18', '四模型文档', '结构化、DDD、满血、函数式有定义、代码位置、对照表、调用链、图；PDF 重建', '四模型比较、FullPower 与课程示例对照、七大设计原则'),
        ('R3-19', 'Swarm 部署', '七服务 Running；权限后台、课程系统、API 文档、满血入口可访问', 'deploy/stack.yaml、第三轮验收索引与部署证据'),
        ('R3-20', '发布同步', 'Swagger、OpenAPI、Apifox 的版本、方法和路径一致', 'docs/api/openapi.json 38 项；公开页核对结果见部署证据'),
    ], '1,3,5,5')

    s += '''=== 历史文档归档说明

原 docs/统一权限管理系统需求规格说明书.md、docs/统一权限管理系统分析与设计指南.md、M1/M2 模块设计说明、PRD 草案与会议摘要已在本版标记为归档，仅保留历史记录。本文第 1 至 8 章、附录 A、附录 B，以及《概要设计说明书》第 1 至 9 章及其方法指南附录共同构成当前有效文档集。

'''
    return s


def detail_test_design(table):
    s = '''== 附录 B 测试设计与用例矩阵

本附录补全第三轮及既有能力的测试设计，把原记录于 docs/implementation/第六阶段-测试与用例矩阵.md 与 frontend/e2e/README.md 的等价类、边界值、并发、故障注入和三策略一致性内容纳入正式说明书。测试代码位于 backend/src/test、backend-full/src/test、rbac-core/src/test、frontend/src 与 frontend/e2e。

=== 测试分层与执行结果

'''
    s += table(['层级', '范围与工具', '当前结果'], [
        ('单元与组件', '约束求值、密码策略、AES、HMAC、缓存键与分解器、响应式组件、持久化行映射；JUnit 5、AssertJ、Mockito、StepVerifier', 'rbac-core 31 项、backend 125 项、backend-full 46 项，全部通过'),
        ('契约与集成', 'HTTP 契约、MySQL、MongoDB、Redis、structured/ddd/full 三策略；Spring Boot Test、Testcontainers、WebTestClient', 'backend 148 项、backend-full 14 项，全部通过；backend 合计 273 项、backend-full 合计 60 项；含 V13 迁移一致性测试'),
        ('前端单元', '权限目录、约束错误格式、改密校验与审计 503 状态；Vitest', '8 项通过（permissions.test.ts 5 项、stage7.test.ts 3 项）'),
        ('端到端', '登录、用户、角色、目录、约束、审计、接口边界、部门授权树、真实课程网页登录；Playwright 驱动真实前端、课程前端、后端与 MySQL', 'e2e 目录 10 个文件共 52 项，包含两套真实前端和数据库断言'),
    ], '2,5,5')
    s += '''覆盖率门槛由三个模块的 pom.xml 配置：backend 行 2257/2257、分支 480/480；rbac-core 行 469/469、分支 157/157；backend-full 行 3172/3172、分支 592/592；未覆盖行与分支均为 0。排除项为 CloneFactory 生成工具类、rbac-core 端口接口和 FullApplication 入口类。结果记录在 docs/implementation/test-summary-4.0.1.json，BlockHound 告警 0 记录在 blockhound.txt。

'''
    s += trace_table(table)
    s += '''
=== 等价类与边界值

'''
    s += table(['主题', '测试位置', '覆盖的正常、异常等价类与边界值'], [
        ('登录与密码', 'PasswordPolicyTest、IdentityContract、FullContractTest、AuthAndRoleServiceTest', '7/8/72/73 字节、24/25 个汉字（72/75 字节）、空密码、错误密码统一 401、BCrypt 2a/2b/2y 与非法前缀、100 个并发登录；用户名 0/64/65 字符、密码 256/257 字符'),
        ('AES', 'CryptoPrimitivesTest、IdentityContract、FullContractTest', '空值、1/100/200 字节、随机 IV、篡改一位、错误密钥、畸形密文、v1: 前后缀、SQL 篡改密文返回 500'),
        ('HMAC', 'CryptoPrimitivesTest、IdentityContract、FullContractTest', '姓名/电话/部门/密码哈希篡改、用户角色关系替换、角色权限关系替换、签名删除、分页任一条失败整页 500'),
        ('基数约束', 'ConstraintEngineTest、ConstraintContract、FullContractTest', 'max-1 允许、max 允许、max+1 拒绝；ROLES_PER_USER、USERS_PER_ROLE、PERMISSIONS_PER_ROLE、ROLES_PER_PERMISSION 四类度量；GLOBAL/DEPARTMENT/SYSTEM 作用域隔离'),
        ('互斥约束', 'ConstraintEngineTest、ConstraintContract、FullContractTest', '成员 0/1/2/3 个、重复与非法编号、两类关系、并发添加仅一个 201'),
        ('共现约束', 'ConstraintEngineTest、ConstraintContract、FullContractTest', '依赖 0/1/2 个、主体先加被拒、移除被依赖成员被拒、先移主体后移依赖成功、并发移除不产生悬空主体'),
        ('审计查询', 'AuditContract、FullContractTest、AuditQueryServiceTest、AccessAndAuditServiceTest', 'from=to、from 前后 1 秒、from>to、page 0/最后一页/越界、size 1/100/101、size 0、导出 0/1/10000/10001 行、部门隔离与 audit.view.all'),
        ('缓存', 'CacheContract、StructuredCacheTtlContractTest、CacheFaultContract、FullContractTest', '默认 TTL 60 秒（55 至 60 秒窗口）、配置 1 秒过期回源、空权限缓存、版本键无 TTL、撤权与授权即时可见、撤权耗时小于 3 秒'),
        ('约束管理参数', 'ConstraintContract、FullContractTest、MoreServiceTest', '未知类型、缺失/非法参数、作用域编号组合、key 重复、启停与描述更新、唯一键冲突映射'),
        ('前端界面与接口边界', 'frontend/e2e/auth、users、roles、catalog、constraints、api-boundaries.spec.ts', '手机号 11 位合法与 10/12 位非法、用户名 64/65 字符、角色名 1/100/101 字符、分页 page=-1/1000000/1000001、size=0/1/100/101、畸形令牌、未知路径与错误方法、重复分配 409'),
    ], '2,4,5')

    s += '''=== 后端与前端测试代码入口

'''
    s += table(['测试组', '文件或目录', '说明'], [
        ('RBAC2 与内核', 'rbac-core/src/test/java/cn/edu/xmu/rbac/core/constraint/ConstraintEngineTest.java、backend/src/test/java/cn/edu/xmu/rbac/ConstraintEngineTest.java、OcpConstraintTest.java、ConstraintManagementServiceTest.java', '策略求值、参数边界、开闭扩展与约束管理'),
        ('结构化契约', 'backend/src/test/java/cn/edu/xmu/rbac/Structured*ContractTest.java、StructuredMysqlFaultTest.java、StructuredCache*.java', '继承契约基类，验证结构化实现与数据库、缓存和故障行为'),
        ('DDD 契约', 'backend/src/test/java/cn/edu/xmu/rbac/Ddd*ContractTest.java、DddMysqlFaultTest.java、DddCache*.java、DomainTest.java', '同一组契约在 DDD 聚合实现上执行'),
        ('满血模型', 'backend-full/src/test/java/cn/edu/xmu/rbac/full/FullContractTest.java、FullBlockHoundIntegration.java、service 与 cache 测试', 'WebFlux + R2DBC 契约、并发登录、缓存失效、完整性篡改与 BlockHound'),
        ('前端单元', 'frontend/src/permissions.test.ts、frontend/src/stage7.test.ts', '界面权限与第三轮约束错误、改密、审计失败提示'),
        ('前端端到端', 'frontend/e2e/*.spec.ts、frontend/e2e/README.md', '真实浏览器、真实后端和 MySQL，按正常/异常/边界等价类组织；覆盖矩阵见 README 第 52 至 131 行'),
        ('测试工具', 'tooling/test.sh、test-full.sh、e2e.sh、write-test-summary.py、acceptance.py、benchmark.py', '运行契约、覆盖率、BlockHound、前端单测、浏览器 E2E、三策略验收与压测'),
    ], '2,5,5')

    s += '''=== 并发与竞态

'''
    s += table(['场景', '测试用例', '断言'], [
        ('互斥角色并发分配', 'ConstraintContract.concurrentChangesRespectMutexAndCardinality', '两个线程结果恰为 201 与 409，数据库只有 1 条关系'),
        ('基数上限并发', 'ConstraintContract.concurrentChangesRespectMutexAndCardinality、concurrentReverseCardinalityIsSerialized', 'ROLES_PER_USER、USERS_PER_ROLE、ROLES_PER_PERMISSION 并发均只有 1 个成功'),
        ('共现依赖并发撤销', 'ConstraintContract.concurrentRemovalKeepsCoexistenceDependency', '不出现主体仍存在而依赖已删除'),
        ('角色权限并发授予', 'ConstraintContract.concurrentRolePermissionChangesRespectMutexAndCoexistence', '互斥权限只有一个 201；共现权限并发撤销不产生非法最终状态'),
        ('登录并发', 'IdentityContract.concurrentLoginsCreateSessionsWithoutFailures、FullContractTest.handlesConcurrentLogins', '100 个并发登录无 5xx，会话数准确增加 100'),
        ('缓存回源并发', 'CacheContract.concurrentCacheMissesLoadDatabaseOnceAndAgree、InFlightLoadsTest', '10 个线程读同一未命中键，结果一致且 rbac.cache.permissions.load 只增加 1'),
        ('提交后递增竞态', 'CacheContract.incrementsVersionAfterCommitWhileConcurrentReadSeesCommittedData、TransactionalAuthzInvalidatorTest', '提交前版本不变、并发读只看到旧结果、提交后版本递增且新键写入提交后的数据'),
        ('读快照隔离', 'CacheContract.earlierTransactionSeesCommittedAuthorizationUnderReadCommitted', '更早开启的事务在另一线程提交后再次鉴权读到 READ COMMITTED 新数据'),
        ('改密与会话并发', 'IdentityContract.concurrentPasswordChangeAndOldTokenRequests', '旧令牌最终 401，同并发请求只有 200/401，无半更新，新密码可登录'),
    ], '2,4,4')

    s += '''=== 故障注入与一致性边界

'''
    s += table(['故障或场景', '测试', '预期与限制'], [
        ('MongoDB 不可用', 'AuditFaultContractTest', '角色分配返回 503 且 MySQL 无关联；登录返回 503 且不产生会话'),
        ('Redis 读失败', 'CacheFaultContract.readFailureFallsBackToTheDatabase、CachedEffectiveAccessStoreTest', '鉴权回源 MySQL；版本或缓存读取失败打开熔断'),
        ('Redis 写前探活失败', 'CacheFaultContract.probeFailureReturns503AndRollsBackTheRoleRevocation', '写接口返回 503 且数据库关联保持不变'),
        ('Redis 失效递增失败', 'TransactionalAuthzInvalidatorTest', '重试三次后打开熔断；恢复递增失败不关闭熔断'),
        ('启动崩溃窗口', 'AuthzCacheLifecycleTest.discardsEverythingBeforeServingTraffic、ReactiveAuthzLifecycle 单元项', '启动时递增目录版本，旧键不再命中'),
        ('MySQL 读/写故障', 'StructuredMysqlFaultTest、DddMysqlFaultTest', '读返回 503 且不缓存错误；写返回 503，关系未写入且版本未递增'),
        ('HMAC/AES 篡改', 'IdentityContract 篡改用例、CryptoPrimitivesTest、FullContractTest.rejectsTamperedIntegrity', '统一返回 500 DATA_INTEGRITY_VIOLATION，不泄露字段值'),
        ('满血模型阻塞检测', 'FullBlockHoundIntegration', '无应用阻塞告警；放行范围仅 Mongo 驱动内部会话锁、连接池释放和 Lettuce 共享连接内部写锁'),
        ('未自动化项', 'R2DBC 慢查询、客户端取消、容器停止级故障', '当前由方法级故障注入覆盖；容器级演练与响应式专项补测需在发布阶段补录'),
    ], '2,4,5')

    s += '''=== 三策略一致性、测试数据与隔离

'''
    s += table(['实现', '契约套件', '一致性说明'], [
        ('结构化', 'Structured*ContractTest、StructuredMysqlFaultTest、StructuredCache*Test', '与 DDD 继承同一抽象契约类，逐项断言状态码、字段、错误码与数据库结果'),
        ('DDD', 'Ddd*ContractTest、DddMysqlFaultTest、DddCache*Test', '同一契约在领域聚合实现上执行'),
        ('满血模型', 'FullContractTest、FullBlockHoundIntegration', '在 WebFlux + R2DBC 上复刻同一组认证、管理、约束、审计、缓存契约；未共享 Java 基类'),
    ], '2,5,5')
    s += table(['类别', '文件', '用途与隔离方式'], [
        ('基础数据', 'deploy/mysql/demo.sql', '四个演示用户、两个系统、角色与权限；契约测试每例前后清空业务表、重新导入并运行 CryptoBackfill，清空 Redis 与 Mongo'),
        ('约束数据', 'deploy/mysql/round3-demo.sql', '三条可删除的演示约束；E2E 重建数据库时导入，契约测试在用例内自行创建'),
        ('E2E 数据', 'frontend/e2e/support/fixtures.sql', '手机号边界账号、批量用户与角色、三层部门树、空权限系统'),
        ('满血数据', 'FullTestBase.resetState', '每例 TRUNCATE、导入 demo.sql、回填、FLUSHDB 与清理审计集合'),
        ('证据状态', 'docs/implementation/test-summary-4.0.1.json、blockhound.txt', '本地集成、端到端、BlockHound 及 Swarm 记录按执行环境归档'),
    ], '2,3,5')
    return s


def deployment_details(table):
    s = '''=== 密钥、迁移与回滚

'''
    s += table(['Secret', '内容', '消费者'], [
        ('rbac_v33_mysql_root_password、rbac_v33_rbac_db_password、rbac_v33_course_db_password', 'MySQL root、平台库与课程库账号密码', 'db、rbac、course'),
        ('rbac_v33_private_key、rbac_v33_public_key', '同一组 RSA PEM 签名密钥', 'rbac、full、course'),
        ('rbac_v33_aes_key、rbac_v33_hmac_key', 'Base64 编码的 32 字节 AES 与至少 32 字节 HMAC 密钥', 'rbac、full'),
        ('rbac_v33_mongo_root_password、rbac_v33_mongo_rbac_password', 'MongoDB root 与 rbac_audit 应用账号密码，仅十六进制随机值', 'mongo、rbac、full'),
        ('rbac_v33_redis_password', 'Redis 密码，仅十六进制随机值', 'redis、rbac、full'),
    ], '4,5,3')
    s += '''迁移顺序：先执行 deploy/backup.sh 备份两个 MySQL 库；部署 mongo、redis 并等待健康；部署 rbac 执行 Flyway V10–V13 与启动回填 CryptoBackfill（首次发布可暂不启动 full）；在数据库节点执行 verify-backfill-v4.sql，确认密码哈希、AES 密文、用户签名、两类关系签名与约束参数六项计数均为 0；按需导入 round3-demo.sql；启动 full 并检查 /full-api/actuator/health；部署 web 并检查 /platform/、/course/、/api-docs/、/full-api/ 与 /coverage/；最后执行 smoke、三策略 acceptance、压测与故障演练。

回滚前必须恢复备份再切回 3.10.0 镜像，旧代码无法读取 v1: 密文；仅回退镜像会导致登录失败。删除或停用 full、mongo、redis 服务前确认默认 /auth 链路不依赖它们。部署验收证据见 docs/implementation/。

'''
    return s


def outline_design_guide(table):
    s = '''== 附录 分析与设计方法指南

本附录迁移原 docs/统一权限管理系统分析与设计指南.md 的十章方法内容，并按 v4.0.0 当前实现更新示例、模块和证据。原稿使用身份、组织、接入、目录、授权、审计六模块作为分析示例；当前实现把同一职责思路落到 rbac-core 共享内核、backend 的 structured/ddd 两套业务实现与 backend-full 响应式实现。

=== 从三个场景开始

'''
    s += table(['场景', '业务事实与预期', '暴露的设计问题'], [
        ('S1 跨系统登录', '教师或学生从课程系统使用工号/学号登录，平台签发目标系统 JWT；随后以同一身份访问权限后台或课程接口时按各自权限判断', '身份、会话、JWT audience、目标系统 login 与操作权限如何分离；课程与平台各自校验哪些事实'),
        ('S2 换角、约束与撤权', '管理员分配、撤销用户角色或授予角色权限；违反基数、互斥、共现约束返回 409；撤权后 3 秒内生效', '关系约束放在哪一层；事务如何锁定；审计与 MySQL 是否同成败；Redis 缓存如何版本化失效'),
        ('S3 依赖故障与数据完整性', 'Mongo 或 Redis 不可用、数据库字段被直接篡改时系统拒绝写事务、回源 MySQL 或拒绝返回篡改数据', '故障语义和可用性边界；脱敏、验签和错误码如何在读路径统一；不能把旧允许状态长期保留'),
    ], '2,4,5')
    s += table(['需求约束', '对设计的直接影响', '观察证据'], [
        ('部门管理员不能跨部门管理', '服务端列表、详情、写入和导出均检查操作者部门', '跨部门 403；越范围查询无数据'),
        ('RBAC2 约束与开闭原则', '约束定义持久化，策略通过 RelationConstraint 与注册表扩展', 'ConstraintContract；OcpConstraintTest 注册 LIST_LIMIT 不改业务服务'),
        ('登录成功不代表获权', 'JWT 只保存身份与会话，权限每次从当前关系或版本化缓存得到', '同一用户在不同系统 allowed 不同；撤回权限后旧令牌被拒'),
        ('退出、撤权与角色变更 3 秒内生效', 'MySQL 事务提交后递增 Redis 版本键，缓存键包含版本', 'CacheContract 计时测试与版本递增测试'),
        ('密码与敏感数据保护', 'BCrypt 哈希、AES-GCM 密文、HMAC 签名、密钥通过 Secret 注入', 'DataIntegrityGuard、CryptoBackfillTest 与篡改用例'),
        ('本机课程开发与部署约束', '模块化单体加独立 full 服务，资源限制、持久会话和健康检查', 'check-architecture.py、Swarm Stack 与契约测试'),
    ], '3,5,5')
    s += '''复杂度控制遵循“必要能力、测量后优化、后续扩展”分级：本期保留服务端范围隔离、实时有效权限、会话撤销、RBAC2 约束原子性、审计一致性和边界测试；缓存与单飞加载在测量命中率和回源收益后保留；多节点扩展、可靠审计补录队列和跨服务分布式事务不提前建设。方法论上，用例与验收回答业务结果，概念模型回答对象关系，DFD 回答数据处理与信息集合，对象职责回答不变量归属，模块依赖回答变化传播，协作与状态图回答调用顺序。

=== 从需求和数据流分解问题

'''
    s += table(['表达方式', '回答的问题', '本项目的例子'], [
        ('用例与验收', '谁在什么条件下需要什么结果', 'GRANT-003 约束违规返回 409 与 constraintKey'),
        ('概念领域模型', '业务上存在哪些对象及关系', '用户、角色、权限、业务系统、部门、约束与会话'),
        ('DFD', '输入被怎样处理，读写哪些业务信息', 'P4 综合会话、角色、目录、约束与缓存求有效权限'),
        ('对象职责模型', '哪个对象维护哪个不变量', 'User、Role 聚合校验部门与继承规则；Constraint 实现校验关系数量与共现'),
        ('模块与依赖视图', '规则归谁，变化经哪些边界传播', 'rbac-core 内核、backend 结构化/DDD 服务、full 响应式服务'),
        ('协作与状态图', '一次场景如何调用，状态如何变化', '登录会话状态、授权写入活动、缓存失效时序'),
    ], '3,4,5')
    s += '''鉴权数据流从可信令牌与会话得到上下文，按操作许可读取当前或缓存中的有效权限，输出 allowed 或拒绝结论，并把拒绝和异常交给审计。变换分析适合把输入校验、核心规则和输出记录分离；事务分析适合把角色授权、撤销、约束检查与审计作为一次业务事务处理。结构化设计中的“事务”指请求处理类型，数据库事务保证一组保存共同提交或回滚，两者不能混用。不变量应集中在领域对象或共享策略：登录会话维护有效期与撤销，User 与 Role 维护部门归属和关系约束，Rbac2Policy 只根据关系快照、拟变更和约束定义给出判定，不自行执行 I/O。

=== 比较拆分与架构方案

'''
    s += table(['原分析模块', '当前实现落点', '职责与变化原因'], [
        ('M1 身份认证与会话', 'AuthService、IdentityDirectoryService、BearerFilter、SessionStore（full 为 ReactiveAuthService）', '登录、退出、统一身份目录、令牌与会话生命周期'),
        ('M2 组织与管理范围', 'DepartmentService、AccessPolicy、JpaManagementStore', '只读部门目录、本部门范围校验、SQL 维护账号与部门'),
        ('M3 系统接入', 'SystemService、课程适配模块、CORS 与 Nginx 路由', '两个接入系统登记、目标系统 audience、课程统一身份接入'),
        ('M4 权限目录与角色', 'RoleService、PermissionService、ConstraintManagementService、RoleHierarchy', '角色维护、继承防环、权限目录查询、RBAC2 约束定义管理'),
        ('M5 授权与鉴权', 'UserService、EffectiveAccessStore、Rbac2Policy、缓存装饰器、Reactive*Service', '用户角色分配、有效权限计算、约束求值与版本化缓存'),
        ('M6 审计与统计', 'MongoAuditRecorder、AuditQueryService、ReactiveAuditRecorder', '事件同步写入、范围查询、CSV 导出与故障拒绝'),
    ], '3,5,5')
    s += '''架构选择会保留代价与重新评估条件：模块化单体共享进程资源，降低部署复杂度，但要求包边界检查；业务规则放 rbac-core 与领域对象，可脱离 Spring 测试；持久化统一使用 Spring Data JPA 与 MySQL，避免同时维护 ORM 与手写 SQL；授权读取采用 Redis 版本化缓存，以提交后版本递增保证撤权及时性，代价是写前探活和降级逻辑复杂；审计同步写 MongoDB，以事务同成败换取一致性，代价是依赖可用性；满血模型以 WebFlux + R2DBC + 响应式 Redis/Mongo 支持高频响应式链路，代价是双栈维护与调试成本。变化检验：新增约束类型只增加策略与解析器 Bean；换缓存实现主要影响缓存装饰器；数据库故障、Mongo 故障与 Redis 故障分别由各自端口决定拒绝或回源，不泄漏到调用方。

=== 模块职责与边界

'''
    s += table(['模块', '拥有与不变量', '公开能力', '依赖与隐藏'], [
        ('认证与会话', '会话、JWT、登录许可；有效会话与撤销状态一致', '登录、当前身份、退出、权限检查、统一身份查询', '隐藏会话存储与令牌校验，不读取外部业务数据'),
        ('用户与角色', '用户角色关系、角色与权限关系、角色继承；关系签名验证', '分配与撤销角色、授权与撤销权限、继承与有效权限查询', '依赖共享存储端口与 Rbac2Policy，不直接调用控制器或缓存'),
        ('约束内核', '约束定义、参数规范化、关系快照与违规判定；规则无副作用', '按类型注册参数解析器与求值策略、校验定义、返回违规详情', '不依赖 Spring/Web/持久化，持久化与事务由适配器负责'),
        ('目录与接入', '部门树、业务系统、权限目录只读视图；目录数据通过 SQL 迁移', '分页目录查询、身份部门目录、候选列表', '不提供写接口，不反向调用授权写路径'),
        ('审计', '事件文档、筛选与导出范围；部门隔离', '同步写入、分页筛选、CSV 导出', '只接收事件与范围值，不调用业务模块；故障时抛出不可用异常'),
        ('缓存与数据保护', '版本键、缓存键、AES/HMAC/BCrypt 原语与密钥加载；密钥不在日志', '缓存读取与失效、加密解密、签名与验签、回填', '通过端口注入到业务服务，隐藏 Redis、Mongo 与 Secret 读取细节'),
    ], '2,4,4,4')

    s += '''=== 沿请求追踪对象协作

S1 登录：课程页面提交工号/学号与密码，课程后端调用平台 /auth/login；AuthService 校验账号、BCrypt 密码与目标系统 login，保存会话并签发 JWT；后续课程请求携带 Bearer，课程后端按 operationId 查询 /auth/api-permissions，平台读取有效权限并返回 allowed。S2 授权写入：控制器校验输入，服务在事务内锁定用户或角色与权限行，Rbac2Policy 读取启用约束并求值；通过后写入带 HMAC 的关系，同步写 MongoDB 审计，提交前 Redis 探活并在 afterCommit 递增版本键；违规则抛出约束异常、回滚并记录拒绝审计。S3 故障与完整性：Mongo 异常使写事务回滚并返回 503；Redis 读失败打开熔断回源 MySQL，失效递增失败打开熔断并在恢复后补递增；AES 解密失败或 HMAC 不匹配由 DataIntegrityGuard 抛出 500 DATA_INTEGRITY_VIOLATION，不返回篡改字段。结构化在 Service 脚本中组织顺序，DDD 由 User/Role 聚合方法维护不变量，满血模型用 Mono/Flux 与 TransactionalOperator 串起同一策略。

=== 把设计落实到代码组织

结构化实现位于 backend/service/structured，DDD 实现位于 backend/service/ddd 及 domain，共享端口在 rbac-core/service/port，纯规则与加密原语在 rbac-core/core，满血模型在 backend-full 的 api、service、persistence、cache、audit。简单 CRUD 与只读目录直接使用共享服务或仓储；复杂规则如约束求值、角色继承防环、有效权限合并拆到策略、领域对象和独立端口。采用的主要模式包括策略与注册表（RelationConstraint/ConstraintRegistry）、端口与适配器（ManagementStore/JpaManagementStore）、聚合（User、Role）、装饰器（CachedEffectiveAccessStore、ReactiveAuthzCache 的版本键与熔断）、模板方法式事务编排（JPA 事务与 Reactive TransactionalOperator）；不引入微服务、消息中间件或分布式事务。代码检查覆盖分层依赖、无 MyBatis/JDBC 业务访问、rbac-core 不依赖框架、copy 产物和构建产物。

=== 并发、缓存与性能证据

撤权期限通过“MySQL 提交后递增版本键 + TTL 60 秒”实现：缓存键包含用户版本与目录版本，旧键因版本不匹配不再命中。并发目标由测试验证：互斥与基数并发仅一个成功，共现并发移除不产生悬空主体，缓存同键未命中单飞只回源一次，提交与并发读的竞态遵循 READ COMMITTED。故障语义边界：Mongo 写失败回滚并 503；Redis 读失败回源、写前探活失败回滚、失效递增失败熔断恢复后补递增；不允许用缓存延长旧允许结果。性能证据包括第 7 章历史基线、第三轮三策略压测脚本、缓存命中/回源指标与 BlockHound 零阻塞报告；所有结果在部署后按版本归档。

=== 开发与设计的对应检查

'''
    s += table(['需求或规则', '模块与代码位置', '验证场景'], [
        ('REQ-F-01 登录、退出与权限检查', 'AuthController/AuthHandler、AuthService/ReactiveAuthService、BearerFilter', 'IdentityContract、FullContractTest、登录并发与退出测试'),
        ('REQ-F-02 用户角色', 'UserController、StructuredUserService、DddUserService、User', 'ManagementContract、ConstraintContract、RbacContract'),
        ('REQ-F-03 角色权限与继承', 'RoleController、StructuredRoleService、DddRoleService、Role、RoleHierarchy', 'RbacContract、ConstraintContract、DomainTest'),
        ('REQ-F-04 至 F-06 目录', 'Department/System/PermissionController 与 Service、JPA Repository', 'ManagementContract、E2E catalog.spec.ts'),
        ('REQ-F-08 RBAC2 约束', 'rbac-core/core/constraint、DefaultRbac2Policy、ConstraintManagementService', 'ConstraintEngineTest、ConstraintContract、OcpConstraintTest'),
        ('REQ-F-09 密码与数据保护', 'AuthService、CryptoBackfill、AesStringConverter、HmacSigner、DataIntegrityGuard', 'PasswordPolicyTest、CryptoPrimitivesTest、IdentityContract、CryptoBackfillTest'),
        ('REQ-N-06 MongoDB 审计', 'MongoAuditRecorder、AuditQueryService、ReactiveAuditRecorder', 'AuditContract、AuditFaultContractTest、AuditQueryServiceTest'),
        ('REQ-N-07 Redis 缓存', 'AuthzCacheConfiguration、CachedEffectiveAccessStore、TransactionalAuthzInvalidator、ReactiveAuthzCache', 'CacheContract、CacheFaultContract、TransactionalAuthzInvalidatorTest'),
        ('REQ-N-08 满血模型', 'backend-full RouterFunction、Handler、R2DBC 仓储与响应式缓存/审计', 'FullContractTest、FullBlockHoundIntegration'),
    ], '3,5,5')
    s += '''开发与设计对应检查按三步执行：先由需求编号定位模块与类，再由类定位契约测试与页面行为，最后由测试失败回溯到职责或实现。向组员讲解时按“需求约束—模块归属—关键类与端口—调用链—测试证据”顺序展示，避免只展示界面或只罗列类名。

=== 学习任务与参考依据

建议的六个短任务：其一，沿 GRANT-003 从 Controller 追到 Rbac2Policy 与 JpaManagementStore，标出锁、约束求值和审计位置；其二，阅读 ConstraintContract 并发用例并说明行锁如何阻止突破上限；其三，比较 StructuredUserService 与 DddUserService 的职责差异，指出共享策略落在哪里；其四，沿 CacheContract 说明版本键如何使撤权在 3 秒内生效；其五，沿 AuditContract 验证 Mongo 故障时的事务回滚与 503；其六，在 FullContractTest 中找出响应式链路与 MVC 契约一致性的对应测试。参考依据包括 GB/T 8567—2006、OMG UML 2.5.1、StarUML 文档、Chen ER 建模论文、课程课件、Spring Boot/Spring Data/Spring Security 官方文档及本项目 v4.0.0 说明书与实施记录。

=== 第三轮扩展方法总结

约束引擎遵循开闭原则：ConstraintDefinition 保存类型、关系、作用域与参数，ConstraintParameterParser 规范化输入，RelationConstraint 实现判定，ConstraintRegistry 只按类型查找；新增类型不修改 DefaultRbac2Policy 和两套业务服务。数据保护遵循密钥边界：BCrypt 哈希、AES-GCM 认证加密、HMAC-SHA256 签名与启动回填共同覆盖用户资料和两类关系，密钥只从环境变量或 Secret 读取。审计遵循同步失败语义：MySQL 业务事务与 MongoDB 写入同成败，故障时拒绝并记录缺口。缓存遵循版本化失效：写前探活、提交后递增版本、读失败熔断回源，保证错误允许不被缓存。满血模型以 WebFlux + R2DBC 和响应式 Redis/Mongo 实现高频 API，通过共用表、密钥与 HTTP 契约避免另建数据；结构化、DDD、满血与函数式四种设计结构的对照见本说明书第 4 章与详细设计说明书四模型章节。

'''
    return s
