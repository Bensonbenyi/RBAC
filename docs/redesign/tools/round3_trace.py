"""第三轮验收编号到具体断言的映射，用于生成详细设计附录。"""

from pathlib import Path

ROOT = Path(__file__).resolve().parents[3]
REPOSITORY = 'https://github.com/Bensonbenyi/RBAC/blob/main'
MVC = 'backend/src/test/java/cn/edu/xmu/rbac'
FULL = 'backend-full/src/test/java/cn/edu/xmu/rbac/full'
E2E = 'frontend/e2e'

CASES = [
    ('01', '边界', '第 1 个角色达到 max=1，授予成功；读回关联。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('01', '异常', '第 2 个角色超限返回 409，响应中的 current=1。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('01', '并发', '两次并发授予只成功一次，MySQL 仅保留一条关联。', 'constraint.ConstraintContract', 'concurrentChangesRespectMutexAndCardinality'),
    ('02', '正常', '单独分配互斥集合中的一个角色成功。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('02', '异常', '添加互斥的另一个角色返回 409，响应指出已持有与拟授予角色。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('03', '正常', '先授依赖角色再授主体，两个请求成功；依次撤销主体和依赖成功。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('03', '异常', '主体先加入和移除仍被依赖的角色都返回 409，并指出缺失依赖。', 'constraint.ConstraintContract', 'enforcesUserRoleCardinalityMutexAndCoexistence'),
    ('03', '并发', '并发撤销结束后，MySQL 无主体存在而依赖缺失的非法状态。', 'constraint.ConstraintContract', 'concurrentRemovalKeepsCoexistenceDependency'),
    ('04', '边界', '注册 LIST_LIMIT，max=1 时第 1 次成功、第 2 次返回 409。', 'constraint.OcpConstraintTest', 'newConstraintTypeWorksWithoutChangingBusinessServices'),
    ('04', '等价', '同一自定义规则通过满血实现装配，超限拒绝。', 'FullOcpConstraintTest', 'newConstraintTypeWorksWithoutChangingBusinessServices'),
    ('05', '正常', '凭据正确且具备两个目标系统的登录许可，返回包含两个受众的令牌。', 'auth.IdentityContract', 'authenticatesEachRequestedAudienceAndRevokesWholeToken'),
    ('05', '异常', '错误密码返回 401。', 'auth.IdentityContract', 'authenticatesAndRejectsBadCredentials'),
    ('05', '边界', '8/72 字节可改密后登录，7/73 字节返回 400；MySQL 密码哈希长度为 60。', 'auth.IdentityContract', 'enforcesPasswordByteLengthAndStoresBcryptHash'),
    ('05', '异常', '空哈希或不受支持的哈希格式拒绝登录。', 'auth.IdentityContract', 'rejectsMissingOrUnsupportedPasswordHash'),
    ('06', '正常', '预加密姓名与电话完成启动回填，数据库保持原密文。', 'infrastructure.crypto.CryptoBackfillTest', 'backfillsPrecomputedCiphertextWithoutReencrypting'),
    ('06', '异常', '数据库中的损坏密文使读取失败。', 'auth.IdentityContract', 'rejectsMalformedCiphertext'),
    ('07', '异常', '替换用户角色关系签名后拒绝授权读取。', 'auth.IdentityContract', 'rejectsTamperedUserRoleLink'),
    ('07', '异常', '替换角色权限关系签名后拒绝授权读取。', 'auth.IdentityContract', 'rejectsTamperedRolePermissionLink'),
    ('07', '边界', '分页中一个用户签名无效，整页返回完整性错误。', 'auth.IdentityContract', 'rejectsWholeUserPageWhenOneSignatureIsBad'),
    ('08', '部署核对', 'AES、HMAC、JWT 使用已挂载的 Swarm Secret；核对引用名称与权限。', 'deploy/README.md', '创建以下外部 Secret'),
    ('09', '正常', '正确与错误登录记录不同事件；MongoDB 文档排除密码和令牌。', 'audit.AuditContract', 'recordsAuthenticationOutcomesWithoutSecrets'),
    ('09', '边界', 'from=to 时命中这一时间点；size=1 和 size=100 接受，越界页返回空列表。', 'audit.AuditContract', 'filtersAndPagesAuditRecords'),
    ('09', '异常', 'size=0/101、负页号及起始时间晚于结束均返回 400。', 'audit.AuditContract', 'filtersAndPagesAuditRecords'),
    ('10', '异常', '审计不可用时授予角色返回 503，MySQL 用户角色关系保持原状。', 'audit.AuditFaultContractTest', 'auditOutageRollsBackRoleAssignment'),
    ('10', '异常', '审计不可用时登录返回 503，MySQL 不创建会话。', 'audit.AuditFaultContractTest', 'auditOutagePreventsTokenAndSession'),
    ('11', '正常', '读取当前用户后，Redis 存在版本化角色键和权限键。', 'infrastructure.cache.CacheContract', 'cachesPermissionsAndRolesWithTheVersionedKeyLayout'),
    ('11', '边界', '1 秒 TTL 到期后重新加载，版本键保持无过期时间。', 'infrastructure.cache.StructuredCacheTtlContractTest', 'cachedValuesExpireAfterConfiguredTtlAndReloadOnNextRead'),
    ('11', '异常', '撤权后旧令牌读到当前权限，Redis 用户版本递增。', 'infrastructure.cache.CacheContract', 'bumpsUserVersionAndChangesEffectiveUiPermissionAfterRoleRevocation'),
    ('12', '异常', 'Redis 读故障时回源，鉴权返回 MySQL 中的有效许可。', 'infrastructure.cache.CacheFaultContract', 'readFailureFallsBackToTheDatabase'),
    ('12', '异常', '写前探活失败返回 503，MySQL 中待撤销的关联保留。', 'infrastructure.cache.CacheFaultContract', 'probeFailureReturns503AndRollsBackTheRoleRevocation'),
    ('13', '边界', '结构化、DDD 同测 403 拒绝与首次 201 授权，department_role 登记前后可分配范围变化。', 'user.UserContract', 'restrictsAssignableRolesByDepartmentSideMapping'),
    ('13', '迁移', '独立 MySQL 从 Flyway V12 升到 V13，保留已有用户角色和角色权限。', 'infrastructure.persistence.DepartmentRoleMigrationTest', 'migratesExistingRoleDepartmentAssignmentsWithoutChangingGrants'),
    ('14', '正常', '满血查询返回目标系统 API 码列表，排除界面码并检查跨系统隔离。', 'FullContractTest', 'listsAllApiAuthoritiesForCurrentSystem'),
    ('14', '异常', '错误请求体和已过期的会话被 HTTP 层拒绝。', 'FullContractTest', 'rejectsInvalidBodiesAndExpiredSessions'),
    ('15', '架构核对', '扫描源码依赖，MVC 使用 JPA、领域层保持框架独立，满血模块使用 R2DBC。', 'tooling/check-architecture.py', 'nativeQuery = true'),
    ('16', '自动化门槛', 'Maven verify 校验测试与 JaCoCo 行、分支漏测数；三模块结果统一汇总。', 'tooling/test.sh', './mvnw verify'),
    ('17', '正常', '网页切换部门树节点，分配/撤销成员角色、授予/撤销权限，MySQL 逐项验证。', 'department-tree.spec.ts', '部门节点切换'),
    ('17', '正常', '任意名称测试角色获课程 login 后，从课程网页进入我的课程；核对两库身份关联。', 'course-login.spec.ts', '任意名称测试角色'),
    ('17', '异常', '撤回同一测试角色后，课程网页拒绝再次登录；关系表确认已撤权。', 'course-login.spec.ts', '任意名称测试角色'),
    ('17', '边界', '角色名称 1/100 可保存，101 被前端限制。', 'roles.spec.ts', '角色名 1 字符、100 字符可保存'),
    ('17', '异常', '角色名为空触发表单校验，通过 HTTP 提交 101 字符返回 400。', 'roles.spec.ts', '空白角色名被必填校验拦截'),
    ('17', '边界', '分页 0/1000000、大小 1/100 合法；越界和非数字值返回 400。', 'api-boundaries.spec.ts', 'page 与 size 的上下边界'),
    ('18', '文档核对', '以授予用户角色比较四种设计；按七项原则核对对应代码职责。', 'docs/redesign/tools/v4_content.py', '七大设计原则'),
    ('19', '部署核对', '三节点就绪、七服务各一个运行任务；检查两个前端与数据服务。', 'README.md', 'docker node ls'),
    ('20', '契约核对', '以 Controller 的方法与路径校验接口目录，部署后复核 Swagger 和 Apifox。', 'tooling/build-api.py', 'assert actual==expected'),
]


def test_link(unit, evidence):
    if unit.endswith('.spec.ts'):
        path = f'{E2E}/{unit}'
        label = unit
    elif '/' in unit or unit == 'README.md':
        path = unit
        label = Path(unit).name
    else:
        source = FULL if unit.startswith('Full') else MVC
        path = f"{source}/{unit.replace('.', '/')}.java"
        label = unit.rsplit('.', 1)[-1]
        evidence = f'void {evidence}('
    lines = (ROOT / path).read_text().splitlines()
    line = next(index for index, text in enumerate(lines, 1) if evidence in text)
    return f'{REPOSITORY}/{path}#L{line}[{label} 第 {line} 行]'


def trace_table(table):
    """生成逐条场景表，文件与定位片段必须真实存在。"""
    return '\n=== 第三轮验收用例与代码\n\n' + table(
        ['需求编号', '用例类型', '操作、预期与存储断言', '测试代码或核对点'],
        [(f'R3-{number}', kind, expectation, test_link(unit, evidence))
         for number, kind, expectation, unit, evidence in CASES],
        '2,2,6,5',
    )
