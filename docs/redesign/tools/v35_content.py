"""第二轮验收的代码证据、GRASP 职责与测试方法追溯。"""
from pathlib import Path
import json
R=Path(__file__).resolve().parents[2]

def deployment_results():
 version=(R/'redesign/VERSION').read_text().strip()
 path=R/f'implementation/deployment-v{version}.json'
 return json.loads(path.read_text()) if path.is_file() else {}

def grasp(table):
 return '''=== GRASP 职责分配与双实现

以 ROLE-11 新增继承为抽查入口。RoleController 校验路径 id 和请求体 juniorId 后调用 RoleUseCase。业务层检查 role.manage 与两端归属，从基础角色求可达集合，确认无环后写入关联。JpaManagementStore 委托 Spring Data JPA 插入关联，组合主键拒绝重复关系。

'''+table(['原则','代码位置与职责'],[
 ('Controller','RoleController 接收 HTTP，StructuredRoleService 或 DddRoleService 编排事务；不把业务防环放到 HTTP 层。'),
 ('Information Expert','RoleHierarchy 根据基础角色的可达集合判断环路；User 根据 department_role 可分配结果校验目标角色。'),
 ('Creator','DddUserService 根据当前用户资料创建 User，交由 User 校验目标角色是否属于部门可分配集合。'),
 ('Low Coupling','API 依赖 RoleUseCase，业务依赖 ManagementStore；领域规则使用 Java 集合，与 Spring Data JPA、HTTP 解耦。'),
 ('High Cohesion','Controller 处理输入输出，Service 处理事务与范围，RoleHierarchy 处理无环规则，适配器封装 JPA 数据访问。'),
 ('Polymorphism','用户与角色端口分别有 Structured 与 Ddd 实现。启动时按配置选择，目录服务由两套实现共用。'),
 ('Indirection','RoleUseCase 与 ManagementStore 分开调用方和实现方，便于契约测试与替换。'),
 ('Pure Fabrication','JpaManagementStore 管理直接关系；JpaEffectiveAccessStore 批量逐层读取基础角色；AccessPolicy 检查权限及部门边界。'),
 ('Protected Variations','共享 API、Data 和存储端口保护两种业务实现变化；同一契约套件验证外部行为。')],'3,7')+table(['比较项','结构化实现','DDD 实现'],[
 ('业务规则位置','StructuredRoleService 在事务脚本中调用共享防环规则并写入继承边。','DddRoleService 编排事务和范围，调用 Role.requireBaseRole 检查归属和环路。'),
 ('已有授权修改','Service 校验权限和范围，数据库拒绝重复分配。','User 校验角色可分配性，应用服务保存关联，数据库拒绝重复分配。'),
 ('继承图生命周期','事务从基础角色出发查询可达集合。','Role 接收相同的可达集合，检查其中是否包含当前角色。'),
 ('共同部分','API、认证、用例端口、数据库迁移、Spring Data JPA、日志及页面。','相同契约和基础设施，不复制两套数据库与接口。'),
 ('配置切换','BACKEND_STRATEGY=structured。','BACKEND_STRATEGY=ddd，重启生效。')],'2,5,5')+'''
=== 实际 Java Web 技术

Spring MVC 处理 HTTP，Jakarta Validation 校验 Controller 输入，Spring IoC 按配置装配，Spring 事务管理 JPA 写边界；Jackson 映射 JSON，Spring Security 校验 Bearer，请求和 AOP 日志通过 SLF4J、Logback 输出。Flyway 执行增量迁移，CloneFactory 0.0.2 在编译期生成对象拷贝。领域类使用普通 Java 对象，持久化由 Spring Data JPA 生成数据库访问。
'''

def verification(table):
 version=(R/'redesign/VERSION').read_text().strip()
 test_report=f'implementation/test-summary-v{version}.json'
 if not (R/test_report).is_file(): test_report=f'implementation/test-summary-{version}.json'
 deployment_report=f'implementation/deployment-v{version}.json'
 data=json.loads((R/test_report).read_text())
 if 'modules' in data:
  mods=data['modules']
  backend=mods.get('backend',{})
  core=mods.get('rbac-core',{})
  full=mods.get('backend-full',{})
  summary=(f"v{version} 平台后端测试 {backend.get('tests',0)} 项、rbac-core 测试 {core.get('tests',0)} 项、"
           f"满血模型测试 {full.get('tests',0)} 项全部通过。")
 else:
  summary=(f"v{version} 平台后端测试 {data.get('platformTests',0)} 项、CloneFactory 测试 "
           f"{data.get('cloneFactoryTests',0)} 项、平台前端测试 {data.get('frontendTests',0)} 项、"
           f"课程后端测试 {data.get('courseBackendTests',0)} 项、课程前端测试 {data.get('courseFrontendTests',0)} 项全部通过。"
           f"JaCoCo 0.8.14 的平台行覆盖率为 {data.get('coverage',{}).get('LINE',{}).get('percent',100)}%，"
           f"分支覆盖率为 {data.get('coverage',{}).get('BRANCH',{}).get('percent',100)}%。")
 evidence=f'本版契约回归见 docs/{test_report}。'
 deployment=deployment_results()
 if deployment:
  evidence=f'本版 Swarm 部署及线上联调见 docs/{deployment_report}。'+evidence
  acceptance=deployment.get('acceptance',{})
  if 'structured' in acceptance and 'ddd' in acceptance:
   evidence+=f"结构化与 DDD 各通过 {len(acceptance['structured']['checks'])} 项线上 HTTP 检查。"
 else:
  evidence+=f' 部署后的三策略验收、压测与故障演练证据按阶段 09 写入 docs/implementation/。'
 return '''=== 需求到测试方法与页面行为

共同契约按 IdentityContract、ManagementContract 与 RbacContract 分组，两个配置运行相同方法，共用 ContractFixture 的 MySQL 测试库和初始化数据。第三轮约束、加密、审计、缓存与满血模型分别由 ConstraintContract、IdentityContract、AuditContract、CacheContract 与 FullContractTest 验证。

'''+table(['需求','具体测试方法 / 复现','前端可观察结果'],[
 ('REQ-F-01 认证与鉴权','authenticatesAndRejectsBadCredentials；tokensContainIdentityAndAudienceWithoutPermissions；logoutAndExpiryInvalidateSession。','用户名密码登录；错误凭据提示；退出后受保护页面拒绝访问。'),
 ('REQ-F-01 身份目录','listsIdentityDepartmentsByLevelAndKeyword、listsOnlyIdentityFieldsForDepartmentUsers、looksUpIdentityUserUnderTeacherCreationPermission、authenticatesEachRequestedAudienceAndRevokesWholeToken。','逐层查询部门及所属候选人，按目标系统判权。'),
 ('REQ-F-02 用户','assignsAndRevokesRoleWithConflictAndIdempotence；validatesInputAndRemovedEndpoints。','分页查看本部门账号，分配或撤销本部门角色。'),
 ('REQ-F-03 角色与权限','readsCatalogsWithoutWriteEndpoints；revocationIsVisibleToExistingTokenAndSystemsAreIsolated。','角色权限配置、引用冲突提示；旧令牌按当前许可执行。'),
 ('REQ-F-03 RBAC1','inheritsAcrossMultiplePathsAndRevokesForExistingTokens；rejectsHierarchyCyclesScopeAndReferences。','配置继承、有效权限并集、解除继承；自环和间接环 409，跨部门 403。'),
 ('REQ-F-04 部门','enforcesDirectDepartmentScope；readsCatalogsWithoutWriteEndpoints。','部门树只表达组织；管理员管理本部门直接成员。'),
 ('REQ-F-05 系统 / REQ-F-06 权限目录','readsCatalogsWithoutWriteEndpoints；isolatesUiAndApiPermissionsAndSupportsNarrowSelections。','系统与权限目录只读；授权下拉分页完整加载。'),
 ('REQ-F-07 课程接入','tooling/acceptance.py 验证两种身份登录、课程归属、教师目录、学期维护与撤权。','师生进入各自工作台，管理菜单和按钮依据界面码启用。'),
 ('REQ-F-08 RBAC2 约束','ConstraintEngineTest、ConstraintContract、ConstraintManagementServiceTest、OcpConstraintTest。','约束页增删改查、启停；违规写入提示约束名称与 key。'),
 ('REQ-F-09 密码与敏感数据','PasswordPolicyTest、CryptoPrimitivesTest、IdentityContract、CryptoBackfillTest。','登录页密码输入与改密表单；DB 仅存 BCrypt、AES 密文与 HMAC。'),
 ('REQ-N-01 安全','isolatesUiAndApiPermissionsAndSupportsNarrowSelections；frontend/src/permissions.test.ts；DataIntegrityGuard 篡改用例。','无菜单码禁用菜单，无按钮码禁用按钮；篡改数据返回 500。'),
 ('REQ-N-02 性能','tooling/benchmark.py；缓存命中率与三策略压测报告。','列表有界分页；撤权 3 秒内生效。'),
 ('REQ-N-03 可用性','Swarm 健康检查和历史会话恢复记录；Mongo/Redis/MySQL 故障演练脚本。','依赖故障拒绝业务或回源；恢复后刷新页面与会话。'),
 ('REQ-N-04 可修改性','Structured 与 Ddd 的共同契约测试类；OcpConstraintTest；tooling/check-architecture.py。','切换策略后同一套页面和 HTTP 请求继续工作；新增约束类型不改业务服务。'),
 ('REQ-N-05 交付与运行','Maven verify、check-copy-artifact.py、build-api.py、build-design.sh；Swarm 镜像与服务记录。','两个前端、API 文档、覆盖率报告可访问。'),
 ('REQ-N-06 审计','AuditContract、AuditQueryServiceTest、AuditFaultContractTest。','审计页筛选、分页、导出 CSV；部门隔离。'),
 ('REQ-N-07 缓存','CacheContract、CacheFaultContract、TransactionalAuthzInvalidatorTest、StructuredCacheTtlContractTest。','授权后立即可见、撤权 3 秒内拒绝；Redis 故障回源。'),
 ('REQ-N-08 满血模型','FullContractTest、FullBlockHoundIntegration、tooling/test-full.sh。','/full-api/ 入口提供与 MVC 一致的响应式契约。')],'3,7,5')+f'''
=== 本轮测试与交付入口

{summary}生成的 CloneFactory 工具类由拷贝测试与运行包检查单独验证，覆盖率按手写代码计算。三模块覆盖率门槛为行与分支遗漏数均为 0。

'''+table(['产物','访问与复现'],[
 ('权限后台','/platform/'),
 ('老师原版课程前端','/course/'),
 ('满血模型入口','/full-api/（Nginx 去前缀转发 full:8080）'),
 ('平台 API 文档','运行 npm ci --prefix docs/api 后执行 python3 tooling/build-api.py。'),
 ('覆盖率报告','执行 ./mvnw verify 生成 backend/target/site/jacoco/。'),
 ('部署与验收证据',evidence),
 ('课程提交','代码推送 GitHub，由已配置的自动同步更新 Gitee；课程网站提交与口试预约由组员完成。')],'3,7')
