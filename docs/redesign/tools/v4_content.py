"""第三轮功能、约束、加密、审计、缓存、满血模型与四模型比较内容。"""

FOUR_MODELS = [
    ('结构化设计', '以事务脚本编排权限检查、约束校验、存储和审计', 'service.structured：StructuredUserService、StructuredRoleService', '是，BACKEND_STRATEGY=structured'),
    ('领域驱动设计', '以聚合和领域方法表达不变量，应用服务编排用例', 'service.ddd：User、Role、DddUserService、DddRoleService', '是，BACKEND_STRATEGY=ddd'),
    ('满血模型设计', '用 WebFlux + R2DBC + 响应式 Redis/Mongo 实现全部要求，函数式路由组织 HTTP 端点', 'backend-full：AuthRoutes、AuthHandler、ReactiveAuthService、Reactive*Repository', '是，rbac_v33_full 的 full 服务'),
    ('函数式设计', '以纯函数、不可变数据、显式结果和副作用边界组织规则，不做 I/O', 'rbac-core：ConstraintRegistry、AesGcmCipher、HmacSigner、RelationConstraint', '否，作为内核和设计视角'),
]

MODEL_COMPARE = [
    ('主要组织单位', '用例方法、事务脚本', '聚合、实体、值对象、应用服务', 'Handler、R2DBC 仓储、响应式缓存与审计', '纯函数、不可变记录、组合子'),
    ('不变量位置', 'Service 中显式检查并调用共享策略', '聚合方法内调用共享策略', '共用 rbac-core 约束策略，响应式服务编排', '约束求值函数 RelationSnapshot × ProposedChange → Optional<Violation>'),
    ('状态与事务', '可变记录，@Transactional 包住脚本', '聚合状态迁移，应用服务事务保存', '不可变 Mono/Flux，TransactionalOperator', '无共享可变状态，事务在外层边界'),
    ('依赖方向', 'Service → Store 端口', 'Domain ← Application → Port', 'Handler → Reactive Port → R2DBC', '内核不依赖框架'),
    ('扩展新约束', '新增策略 Bean，Service 不改', '新增策略 Bean，聚合不改', '共用策略 Bean，Handler 不改', '新增纯函数并组合'),
    ('审计失败处理', '事务内同步写 Mongo，失败 503 回滚', '同左，由应用服务统一处理', '响应式事务内插入，失败返回 503', '纯函数只表示结果，失败语义在外层'),
    ('缓存失效', '提交前探活、afterCommit 递增版本', '同左', '响应式版本键与 ReactiveCacheInvalidator', '版本计算是纯函数，Redis 操作在边界'),
    ('真实调用链', 'UserController.assign → StructuredUserService.assign → Rbac2Policy.evaluate → JpaManagementStore → MongoAuditRecorder', 'UserController.assign → DddUserService.assign → User.assign → Rbac2Policy.evaluate → JpaManagementStore', 'AuthRoutes.login → AuthHandler → ReactiveAuthService.login → UserR2dbcRepository / ReactiveAuthzCache / ReactiveAuditRecorder', 'ConstraintRegistry.evaluate → CardinalityConstraint.evaluate；AesGcmCipher.encrypt；HmacSigner.sign'),
    ('测试证据', 'Structured*ContractTest、ConstraintContract', 'Ddd*ContractTest、领域对象测试', 'FullContractTest、FullBlockHoundIntegration', 'ConstraintEngineTest、CryptoPrimitivesTest'),
    ('适用场景', '规则简单、交付优先、MVC 运维成熟', '规则复杂、生命周期和状态迁移明显', '高并发读、长连接、响应式链路', '规则密集、需要高可测性和可组合性'),
    ('不选择理由', '复杂规则会让事务脚本膨胀', '简单 CRUD 增加对象映射成本', '双栈维护和调试成本高于 MVC', '不能独立承载事务、HTTP 和持久化'),
]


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

==== 修改密码

用例 AUTH-005 调用 PUT /auth/password，输入 currentPassword 和 newPassword。当前密码校验失败返回 401；新密码按 UTF-8 字节长度校验为 8 至 72，且不能等于当前密码；成功后写入 BCrypt 哈希并撤销该账号其他设备的会话，返回 204。个人资料页提交时禁用按钮，成功提示“密码已修改，其他设备的会话已退出”。

'''
    s += fig('round3-crypto-flow', '加密、哈希与签名数据流')
    s += '''==== 审计查询与导出

用例 AUDIT-001 允许按权限范围查询审计日志：audit.view.all 可查看全部事件，audit.view 仅查看操作者所属部门事件，系统级和无法归属事件只对全量权限可见。筛选条件包括时间范围、事件类型、结果、操作者、目标类型和目标编号；分页从第 0 页开始且 size 最大 100。用例 AUDIT-002 复用同一筛选导出 UTF-8 CSV 附件，最多一万行，包含时间、事件、结果、操作者、部门和目标等字段，不导出变更前后字段。

'''
    s += table(['编号', '方法与路径', '操作许可', '说明'], [
        ('AUD-01', 'GET /api/audit-logs', 'audit.view.all 或 audit.view', '按筛选条件倒序分页查询 MongoDB audit_log。'),
        ('AUD-02', 'GET /api/audit-logs/export', 'audit.view.all 或 audit.view', '导出 CSV 附件，格式只支持 csv。'),
    ], '1,4,3,5')
    s += fig('round3-audit-sequence', 'MongoDB 审计写入时序')
    s += '''==== 授权读缓存与版本失效

鉴权读路径先读取 Redis 中的目录版本键 uv（用户维度）和 cv（角色维度），再读取对应版本的缓存键；未命中时单飞回源 MySQL 并写入默认 TTL 60 秒的缓存。写事务提交前执行 Redis PING 探活，失败返回 503 并回滚；提交后通过 afterCommit 递增版本键，旧缓存键不再命中并由 TTL 回收。Redis 读故障时熔断并回源 MySQL；失效递增失败时打开熔断，本实例回源已提交 MySQL 数据，恢复后递增版本键。

'''
    s += fig('round3-cache-sequence', 'Redis 授权缓存与失效时序')
    s += '''==== 满血模型与响应式 API

满血模型 backend-full 使用 Spring WebFlux、R2DBC、响应式 Redis 和响应式 Mongo，以 RouterFunction 与 Handler 组织 HTTP 端点。登录、/auth/me、权限检查、API 权限检查、管理写操作、约束管理和审计查询均在响应式链路完成。它与 MVC 两套实现共用 MySQL 表、约束定义、密钥、Mongo 审计集合和 Redis 版本键，不执行 Flyway 迁移，启动时校验表和列存在。Nginx 将 /full-api/ 去前缀转发到 full 服务。

'''
    s += fig('round3-reactive-login', '满血模型响应式登录时序')
    s += '''==== 四模型定义与调用链

以下四模型定义以当前代码为准。结构化实现把约束检查放在 StructuredUserService.assign 脚本中；DDD 实现把同一检查放在 User.assign 聚合方法；两者调用同一个 Rbac2Policy，因此规则只有一份，差异在规则由谁触发、状态由谁维护。满血模型在 AuthHandler 的响应式链路中调用同一策略，事务由 TransactionalOperator 管理，审计写入使用 ReactiveMongoTemplate。函数式设计把约束求值写成 RelationSnapshot × ProposedChange → Optional<Violation> 的纯函数，由注册表组合，不执行 I/O。

'''
    s += table(['模型', '本轮定义', '代码位置', '是否可部署'], FOUR_MODELS, '2,4,4,3')
    s += table(['维度', '结构化', 'DDD', '满血模型', '函数式'], MODEL_COMPARE, '2,3,3,3,3')
    return s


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
        ('响应度量', 'Rbac2Policy 与业务服务修改数为 0；CustomConstraintTest 通过'),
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
    return s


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
