"""按平台功能编号维护黑盒用例。用例与可执行测试通过 BB 编号关联。"""

from collections import defaultdict
from pathlib import Path
import re

from v33_catalog import OPS

ROOT = Path(__file__).resolve().parents[3]
REPO = 'https://github.com/Bensonbenyi/RBAC/blob/main'
JAVA = 'backend/src/test/java/cn/edu/xmu/rbac'
E2E = 'frontend/e2e'

# 编号、场景类型、输入及可观察结果、执行该断言的测试入口。
# 同一测试方法内可用多次请求覆盖一个功能点的多个等价类。
SCENARIOS = '''
BB-AUTH-01-01|正常|输入有效账号和目标系统，经网页登录后进入个人资料，MySQL 有一条有效会话。|auth
BB-AUTH-01-02|异常|错误密码或不存在账号返回 401，会话表为空。|auth
BB-AUTH-01-03|异常|账号缺少目标系统 login，返回 403，会话表为空。|auth
BB-AUTH-01-04|边界|提交用户名 128 字符与超过 128 字符的请求，分别进入认证与输入拒绝；同组验证密码输入和 systems 列表。|api-boundaries
BB-AUTH-01-05|正常|浏览器去除用户名两端空格后仍能登录。|auth
BB-AUTH-01-06|边界|合法手机号号段 13 与 19 的样例密码均可完成演示登录。|auth
BB-AUTH-01-07|异常|包含引号和 SQL 样式字串的用户名作为普通输入，返回 401 且无会话。|auth
BB-AUTH-01-08|边界|用户名输入框最多接收 64 个字符。|auth
BB-AUTH-01-09|边界|密码框遮蔽显示并限制为 72 字符。|auth
BB-AUTH-01-10|异常|空白用户名触发页面必填校验。|auth
BB-AUTH-02-01|正常|有效令牌读取当前账号和 ui.users 等界面权限。|auth.IdentityContract:authenticatesAndRejectsBadCredentials
BB-AUTH-02-02|异常|缺少令牌返回 401，目标系统超出令牌受众返回 403。|auth.IdentityContract:authenticatesEachRequestedAudienceAndRevokesWholeToken
BB-AUTH-02-03|异常|失效令牌访问受保护页面时清除会话并回到登录页。|auth
BB-AUTH-02-04|异常|未登录直接访问受保护路由回到个人资料入口。|auth
BB-AUTH-02-05|正常|课程目标系统返回 MCO 界面码，不返回平台界面码 ui.users。|account
BB-AUTH-02-06|异常|跨令牌受众访问当前身份返回 403，选择已授权受众成功。|api-boundaries
BB-AUTH-03-01|正常|退出清除浏览器凭据，MySQL 将本会话标记为撤销。|auth
BB-AUTH-03-02|异常|退出后的原令牌及过期会话再次读取身份返回 401。|auth.IdentityContract:logoutAndExpiryInvalidateSession
BB-AUTH-05-01|正常|课程系统查已授界面码 MCOR 返回 true，查 API 码 CR 返回 false。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-AUTH-05-02|异常|合法来源预检后缺少 Bearer 的正式请求返回 401。|auth.IdentityContract:authorizesCourseOriginBeforeBearerAuthentication
BB-AUTH-05-03|异常|只有 ui.users 的账号可进入用户页，其他菜单和分配角色按钮禁用。|auth
BB-AUTH-06-01|正常|查询已登记 reviewCourse 和 CR 获得允许，取消授予后同一令牌返回 false。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-AUTH-06-02|异常|未知 operationId 及将 MCOR 作为 API 码查询返回 404。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-AUTH-06-03|边界|查询已知与未知操作码，前者按许可返回 allowed，后者返回 404。|api-boundaries
BB-AUTH-07-01|正常|具备 TEC 的课程账号按 id 查询到工号与姓名，响应无电话。|auth.IdentityContract:looksUpIdentityUserUnderTeacherCreationPermission
BB-AUTH-07-02|异常|未知统一身份编号返回 404，缺 TEC 返回 403。|auth.IdentityContract:looksUpIdentityUserUnderTeacherCreationPermission
BB-AUTH-08-01|正常|按父节点及关键词查部门，能返回子节点与 hasChildren。|auth.IdentityContract:listsIdentityDepartmentsByLevelAndKeyword
BB-AUTH-08-02|边界|页大小 1 时第 2 页取得第二个子节点，page=0 返回 400。|auth.IdentityContract:listsIdentityDepartmentsByLevelAndKeyword
BB-AUTH-08-03|异常|缺少认证返回 401，缺查询许可返回 403。|auth.IdentityContract:listsIdentityDepartmentsByLevelAndKeyword
BB-AUTH-09-01|正常|查部门直接成员得到工号、姓名和部门，也能按关键词过滤。|auth.IdentityContract:listsOnlyIdentityFieldsForDepartmentUsers
BB-AUTH-09-02|边界|pageSize=1 返回一个成员，pageSize=101 返回 400。|auth.IdentityContract:listsOnlyIdentityFieldsForDepartmentUsers
BB-AUTH-09-03|异常|未知部门返回 404，缺查询许可返回 403。|auth.IdentityContract:listsOnlyIdentityFieldsForDepartmentUsers
BB-AUTH-10-01|正常|改密后新密码可登录，旧密码和原有其他会话失效。|account
BB-AUTH-10-02|异常|错误当前密码被拒，重复使用当前密码被拒。|account
BB-AUTH-10-03|边界|8 和 72 字节允许改密并登录，7 和 73 字节返回 400。|auth.IdentityContract:enforcesPasswordByteLengthAndStoresBcryptHash
BB-AUTH-11-01|正常|批量查询只返回目标系统有效 API 码，课程界面码 MCOR 不进入结果；撤权后 CR 消失。|auth.IdentityContract:listsAllApiAuthoritiesForCurrentSystem
BB-AUTH-11-02|异常|缺少令牌返回 401。|auth.IdentityContract:listsAllApiAuthoritiesForCurrentSystem
BB-USER-01-01|正常|返回本部门 27 名用户，分页显示 20 和 7 条。|users
BB-USER-01-02|异常|无效或撤销的会话查询用户返回 401。|api-boundaries
BB-USER-01-03|边界|page 0/1000000、size 1/100 合法；越界及非数字参数返回 400。|api-boundaries
BB-USER-01-04|异常|无令牌、认证方案错误和畸形令牌查询用户均返回 401。|api-boundaries
BB-USER-06-01|正常|按本部门用户编号读取直接分配角色。|role.RoleContract:listsDirectGrantsSeparatelyFromInheritedPermissions
BB-USER-06-02|异常|跨部门拒绝，返回 403。|user.UserContract:enforcesDirectDepartmentScope
BB-USER-06-03|边界|编号 0 或负数返回 400，未知正整数返回 404。|api-boundaries
BB-USER-07-01|正常|从页面分配本部门可分配角色，MySQL 新增 user_role。|users
BB-USER-07-02|异常|重复分配返回 409，关系表仍只有一条。|users
BB-USER-07-03|异常|角色未在操作者部门登记可分配时返回 403。|user.UserContract:restrictsAssignableRolesByDepartmentSideMapping
BB-USER-07-04|异常|其他部门的角色无法分配给本部门用户。|users
BB-USER-07-05|异常|管理员不能向其他部门用户分配本部门角色。|users
BB-USER-07-06|正常|从部门树选择本部门成员并分配角色，数据库出现该关联。|department-tree
BB-USER-07-07|边界|角色编号为 0 时返回 400。|role.RoleContract:rejectsUnknownResources
BB-USER-08-01|正常|从页面撤销已分配角色，MySQL 删除对应 user_role。|users
BB-USER-08-02|边界|关系已撤销时再次 DELETE，仍返回 204。|user.UserContract:assignsAndRevokesRoleWithConflictAndIdempotence
BB-USER-08-03|异常|撤销时指定未知角色返回 404。|role.RoleContract:rejectsUnknownResources
BB-ROLE-01-01|正常|本部门 33 个角色分 20 和 13 条展示。|roles
BB-ROLE-01-02|异常|账号只有用户分配许可时读角色管理列表返回 403。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-ROLE-01-03|边界|page=0、size=1/100 可读取；负页号、size=0/101 返回 400。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-ROLE-03-01|正常|提交新角色名后页面可查，MySQL 中有新角色。|roles
BB-ROLE-03-02|异常|重名返回 409，角色行数不增加。|roles
BB-ROLE-03-03|边界|名称 1/100 字符可保存，UI 截断超过 100 字符的输入。|roles
BB-ROLE-03-04|边界|空白名称被页面拦截，直调 API 提交 101 字符返回 400。|roles
BB-ROLE-03-05|异常|缺字段、空白名称、未知属性及畸形 JSON 返回 400。|api-boundaries
BB-ROLE-04-01|正常|提交新名称，页面和 MySQL 显示修改后的角色名。|roles
BB-ROLE-04-02|异常|改名目标超出部门范围返回 403，数据库名称保持原值。|roles
BB-ROLE-04-03|边界|新名称 101 字符返回 400。|role.RoleContract:rejectsUnknownResources
BB-ROLE-05-01|正常|删除无关联角色成功，数据库查不到该角色。|roles
BB-ROLE-05-02|异常|删除有关联角色返回 409，角色保留。|roles
BB-ROLE-05-03|边界|删除角色编号为 0 返回 400。|role.RoleContract:rejectsUnknownResources
BB-ROLE-05-04|异常|越出本部门范围的角色无法删除，数据库记录保留。|roles
BB-ROLE-06-01|正常|角色权限接口返回直接授权集合。|role.RoleContract:listsDirectGrantsSeparatelyFromInheritedPermissions
BB-ROLE-06-02|边界|角色编号 0 返回 400。|api-boundaries
BB-ROLE-06-03|异常|读取未知角色的权限返回 404。|role.RoleContract:rejectsUnknownResources
BB-ROLE-07-01|正常|选择权限后授予成功，MySQL 新增 role_permission。|roles
BB-ROLE-07-02|异常|再次授予同一权限返回 409，数据库关系唯一。|roles
BB-ROLE-07-03|边界|授予未知正整数权限编号返回 404。|role.RoleContract:revocationIsVisibleToExistingTokenAndSystemsAreIsolated
BB-ROLE-08-01|正常|撤销权限后，角色权限关联从 MySQL 删除。|roles
BB-ROLE-08-02|异常|移除仍被共现约束依赖的权限返回 409。|constraint.ConstraintContract:enforcesRolePermissionConstraintsAndSystemScope
BB-ROLE-09-01|正常|登记到部门的角色进入候选列表，未登记角色不出现。|user.UserContract:restrictsAssignableRolesByDepartmentSideMapping
BB-ROLE-09-02|边界|page=0、size=1/100 可读取；负页号、size=0/101 返回 400。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-ROLE-09-03|异常|匿名读取角色候选返回 401。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-ROLE-10-01|正常|添加直接继承边后查询基础角色，返回一条直接边。|role.RoleContract:rejectsHierarchyCyclesScopeAndReferences
BB-ROLE-10-02|异常|课程受众令牌无平台角色管理授权，返回 403。|role.RoleContract:rejectsHierarchyCyclesScopeAndReferences
BB-ROLE-11-01|正常|添加继承后高级角色页面出现来自基础角色的有效权限。|roles
BB-ROLE-11-02|异常|自继承及间接环返回 409，数据库不写入非法边。|roles
BB-ROLE-11-03|边界|juniorId 为 0 返回 400，未知正整数返回 404。|role.RoleContract:rejectsHierarchyCyclesScopeAndReferences
BB-ROLE-12-01|正常|解除一条边仍保留其他授权路径，解除最后一条后原令牌遇到 403。|role.RoleContract:inheritsAcrossMultiplePathsAndRevokesForExistingTokens
BB-ROLE-12-02|异常|解除跨部门角色边返回 403。|role.RoleContract:rejectsHierarchyCyclesScopeAndReferences
BB-ROLE-12-03|边界|重复解除同一边返回 204。|roles
BB-ROLE-13-01|正常|多条继承路径返回去重后的 3 项有效权限。|role.RoleContract:inheritsAcrossMultiplePathsAndRevokesForExistingTokens
BB-ROLE-13-02|异常|未知角色返回 404。|role.RoleContract:rejectsUnknownResources
BB-ROLE-13-03|边界|解除继承后，有效权限中不再出现仅通过该继承边得到的权限。|roles
BB-DEPT-01-01|正常|部门树与数据库层级一致，可逐级展开、折叠。|catalog
BB-DEPT-01-02|边界|page=0、size=1/100 可读取；负页号、size=0/101 返回 400，匿名返回 401。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-DEPT-01-03|异常|匿名读取部门目录返回 401。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-DEPT-01-04|异常|只拥有用户菜单权限时，部门目录入口禁用。|auth
BB-SYS-01-01|正常|系统目录显示数据库中登记的业务系统。|catalog
BB-SYS-01-02|边界|page=0、size=1/100 可读取；负页号、size=0/101 返回 400，匿名返回 401。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-SYS-01-03|异常|匿名读取业务系统目录返回 401。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-SYS-05-01|正常|具备角色管理许可的用户能读取授权系统候选。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-SYS-05-02|异常|缺少角色管理和权限目录许可时返回 403。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-SYS-05-03|边界|接受 size=1/100，拒绝 size=0/101。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-PERM-01-01|正常|选中课程系统后显示其 34 项权限。|catalog
BB-PERM-01-02|异常|未知系统编号返回 404。|api-boundaries
BB-PERM-01-03|边界|接受 size=1/100，拒绝 size=0/101。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-PERM-01-04|边界|系统已登记且权限数为 0，页面显示空表体。|catalog
BB-PERM-01-05|正常|按编码折叠权限树的节点时只隐藏子节点。|catalog
BB-PERM-05-01|正常|提供有效 systemId 查询该系统授权权限候选。|auth.IdentityContract:isolatesUiAndApiPermissionsAndSupportsNarrowSelections
BB-PERM-05-02|异常|省略 systemId 返回 400。|api-boundaries
BB-PERM-05-03|边界|接受 size=1/100，拒绝 size=0/101。|catalog.CatalogContract:validatesCatalogPaginationBoundaries
BB-CON-01-01|正常|按关系类型与启用状态筛选，条件匹配和不匹配分别返回 1 与 0 条。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-01-02|边界|size=101 返回 400。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-01-03|异常|无平台约束管理许可的受众请求列表返回 403。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-02-01|正常|按编号读取已保存的约束参数和启用状态。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-02-02|异常|读取未知编号或已删除约束返回 404。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-03-01|正常|合法基数约束创建成功，可读回已规范化参数。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-03-02|异常|重复标识返回 409，页面和数据库保留原有约束。|constraints
BB-CON-03-03|边界|max 为负数或超过 1000000 返回 400。|constraint.ConstraintContract:rejectsInvalidConstraintDefinitions
BB-CON-03-04|边界|在页面提交 max=0 的基数约束，数据库保存该约束。|constraints
BB-CON-04-01|正常|改名、更新参数和启停后 GET 读回修改结果。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-04-02|异常|修改未知约束返回 404。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-04-03|正常|从页面先停用再启用约束，数据库启用列依次为 0 和 1。|constraints
BB-CON-05-01|正常|删除已存在约束，随后查询返回 404。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-05-02|异常|再次删除已删除约束返回 404。|constraint.ConstraintContract:managesConstraintsAndFiltersLists
BB-CON-05-03|正常|页面确认删除后，表格和数据库都查不到约束。|constraints
BB-AUD-01-01|正常|全量审计账号可查各部门，普通审计账号只读本部门。|audit.AuditContract:isolatesDepartmentsUnlessGrantedFullView
BB-AUD-01-02|边界|from=to 时查到该时刻记录；size=1/100 可查，size=0/101 和倒序时间条件返回 400。|audit.AuditContract:filtersAndPagesAuditRecords
BB-AUD-01-03|正常|打开审计页显示最近登录，查询不存在的操作者显示空表提示。|audit
BB-AUD-01-04|异常|有登录权限但缺审计查询权限时返回 403。|audit.AuditContract:isolatesDepartmentsUnlessGrantedFullView
BB-AUD-02-01|正常|按登录事件筛选后下载 CSV，响应含表头与命中记录。|audit.AuditContract:exportsCsvAndEnforcesLimit
BB-AUD-02-02|边界|无结果时只有表头，10000 条可导出；10001 条或格式 json 返回 400。|audit.AuditContract:exportsCsvAndEnforcesLimit
BB-AUD-02-03|异常|无令牌导出 CSV 返回 401。|audit.AuditContract:exportsCsvAndEnforcesLimit
BB-AUD-02-04|正常|调用导出接口返回 text/csv 并包含成功登录记录。|audit
BB-GRANT-003-01|边界|用户第一个角色达到基数上限仍允许，添加第二个角色返回 409。|constraint.ConstraintContract:enforcesUserRoleCardinalityMutexAndCoexistence
BB-GRANT-003-02|异常|分配互斥的第二个用户角色被拒；共现依赖缺失与提前撤销均返回 409。|constraint.ConstraintContract:enforcesUserRoleCardinalityMutexAndCoexistence
BB-GRANT-003-03|异常|角色权限的基数、互斥及共现违规返回 409；满足约束的写入成功。|constraint.ConstraintContract:enforcesRolePermissionConstraintsAndSystemScope
BB-GRANT-003-04|正常|依赖角色先加入，随后分配主体成功。|constraint.ConstraintContract:enforcesUserRoleCardinalityMutexAndCoexistence
BB-GRANT-003-05|边界|max=0 时在页面尝试分配第一个角色，页面显示违规标识且关系表没有新增。|constraints
BB-COURSE-01-01|正常|有效课程令牌查询学期，创建的单日学期出现在返回列表。|course-contract
BB-COURSE-01-02|异常|无令牌查询学期返回 401。|course-contract
BB-COURSE-02-01|边界|起止日期相同的学期创建返回 201，结束日期在开始之前返回 400。|course-contract
BB-COURSE-02-02|异常|无 TC 的课程账号新建返回 403。|course-contract
BB-COURSE-02-03|正常|新建有效学期后返回 ID，学期列表可读回新增记录。|course-contract
BB-COURSE-03-01|正常|修改非当前学期成功，课程库读回新名称。|course-contract
BB-COURSE-03-02|异常|无 TE 返回 403，倒序日期返回 400。|course-contract
BB-COURSE-04-01|正常|有 TD 的账号删除无引用学期，课程库记录消失。|course-contract
BB-COURSE-04-02|异常|无 TD 尝试删除返回 403。|course-contract
BB-COURSE-05-01|边界|按学期用 page=1、pageSize=1 返回一个课程；page=0 或 pageSize=101 返回 400。|course-contract
BB-COURSE-05-02|异常|缺少令牌访问管理课程列表返回 401。|course-contract
BB-COURSE-05-03|正常|按学期筛选返回测试课程编码与列表。|course-contract
BB-COURSE-06-01|正常|已授权账号可读取待审核课程详情和状态 2。|course-contract
BB-COURSE-06-02|异常|未知课程编号返回 404。|course-contract
BB-COURSE-07-01|正常|有 CR 的账号通过审核，页面接口与课程库状态均为 3。|course-contract
BB-COURSE-07-02|异常|无 CR 为 403，非法决定为 400，重复审核已开放课程为 409。|course-contract
BB-COURSE-08-01|正常|教师和学生的 /me 返回对应用户编号、工号或学号及名册身份。|course-contract
BB-COURSE-08-02|异常|无令牌读取 /me 返回 401。|course-contract
BB-COURSE-09-01|正常|任意名称的角色获得课程登录权限后，教师在课程网页登入工作台。|course-login
BB-COURSE-09-02|异常|撤权后课程网页显示未获得登录许可；数据关系已删除。|course-login
BB-COURSE-09-03|异常|教师、学生输到错误名册入口时均返回 404。|course-contract
BB-COURSE-09-04|正常|学生用学号密码从原版课程网页进入我的课程。|course-contract
BB-COURSE-10-01|正常|三条统一身份路由允许已配置来源预检和授权请求；教师建档返回 201，课程库工号与统一身份一致。|course-contract
BB-COURSE-10-02|异常|预检通过后无令牌的实际 GET 返回 401；没有 TEC 时目录及建档拒绝。|course-contract
BB-COURSE-10-03|边界|教师目录按关键词、pageSize=1 返回唯一记录；pageSize=101 或建档职称为空返回 400。|course-contract
BB-COURSE-11-01|正常|教师和学生从各自接口看到同一已绑定课程，可查里程碑，学生可查成绩。|course-contract
BB-COURSE-11-02|异常|未关联课程从列表排除，学生直查其里程碑返回 403。|course-contract
'''.strip()


def cases():
    """按功能内的用例顺序编号。"""
    for row in SCENARIOS.splitlines():
        case_id, category, assertion, reference = row.split('|')
        number = case_id.removeprefix('BB-').rsplit('-', 1)[0]
        yield case_id, number, category, assertion, reference


def test_url(case_id, reference):
    """校验编号出现在可执行测试的显示名中，链接至测试方法或标题。"""
    code = re.compile(rf'(?<![\w-]){case_id}(?![\w-])')
    unit, _, method = reference.partition(':')
    if method:
        group, _, label = unit.rpartition('.')
        path = f"{JAVA}/{group.replace('.', '/')}/{label}.java"
        lines = (ROOT / path).read_text().splitlines()
        index = next(i for i, line in enumerate(lines) if f'void {method}(' in line)
        assert code.search(' '.join(lines[index - 4:index])), (case_id, reference)
    else:
        label = f'{unit}.spec.ts'
        path = f'{E2E}/{label}'
        lines = (ROOT / path).read_text().splitlines()
        index, = (
            i for i, line in enumerate(lines)
            if re.match(r"\s*(?:(?:fixtureTest|test)\()?['`]", line) and code.search(line)
        )
    return f'{REPO}/{path}#L{index + 1}[{label} 第 {index + 1} 行]'


def trace_table(table):
    """生成按功能验收的黑盒追溯表，并在生成时校验编号和代码锚点。"""
    coverage = defaultdict(set)
    rows = defaultdict(list)
    seen = set()
    groups_by_use_case = (
        ('UPMS-AUTH-001', ('AUTH-01',)),
        ('UPMS-AUTH-002', ('AUTH-02', 'AUTH-03')),
        ('UPMS-USER-001', ('USER-01',)),
        ('UPMS-DEPT-001', ('DEPT-01',)),
        ('UPMS-SYS-001', ('SYS-01',)),
        ('UPMS-PERM-001', ('PERM-01',)),
        ('UPMS-ROLE-001', ('ROLE-01', 'ROLE-03', 'ROLE-04', 'ROLE-05', 'ROLE-06', 'ROLE-07', 'ROLE-08', 'SYS-05', 'PERM-05')),
        ('UPMS-GRANT-001', ('USER-06', 'USER-07', 'ROLE-09')),
        ('UPMS-GRANT-002', ('USER-08',)),
        ('UPMS-AUTHZ-001', ('AUTH-05', 'AUTH-06', 'AUTH-07', 'AUTH-08', 'AUTH-09')),
        ('UPMS-HIERARCHY-001', ('ROLE-10', 'ROLE-11', 'ROLE-12', 'ROLE-13')),
    )
    operation_cases = {op: use_case for use_case, keys in groups_by_use_case for op in keys}
    operation_cases.update({'AUTH-10': 'AUTH-005', 'AUTH-11': 'UPMS-AUTHZ-001'})
    operation_cases.update({f'CON-{n:02}': 'CONSTRAINT-001' for n in range(1, 6)})
    operation_cases.update({'AUD-01': 'AUDIT-001', 'AUD-02': 'AUDIT-002'})
    operation_cases.update({f'COURSE-{n:02}': 'UPMS-COURSE-001' for n in range(1, 12)})
    operation_cases['GRANT-003'] = 'GRANT-003'

    expected = {op.key for op in OPS} | {f'COURSE-{n:02}' for n in range(1, 12)} | {'GRANT-003'}
    for case_id, number, category, assertion, reference in cases():
        coverage[number].add(category)
        assert case_id not in seen and re.fullmatch(r'BB-[A-Z]+-\d{2,3}-\d{2}', case_id), case_id
        seen.add(case_id)
        rows[number.split('-')[0]].append(
            (case_id, operation_cases[number], category, assertion, test_url(case_id, reference))
        )

    assert coverage.keys() == expected, expected.symmetric_difference(coverage.keys())
    assert all({"正常", "异常"} <= categories for categories in coverage.values()), coverage
    groups = [
        ('身份、鉴权与个人资料', {'AUTH'}),
        ('用户与部门', {'USER', 'DEPT'}),
        ('角色、权限与业务系统', {'ROLE', 'PERM', 'SYS'}),
        ('约束与审计', {'CON', 'GRANT', 'AUD'}),
        ('课程系统接入', {'COURSE'}),
    ]
    result = '''[[blackbox-tests]]
=== 功能黑盒测试

用例编号在现有功能编号前加 `BB-`，末尾两位是该功能下的场景序号。例如 `BB-USER-07-01` 对应 `USER-07` 分配用户角色。每项功能都有正常与异常用例，存在长度、分页、编号或时间边界时列出相应测试。HTTP 契约调用真实后端，Playwright 用例覆盖网页或实际课程 HTTP 接口。数据库断言核对写入结果。JUnit 显示名和 Playwright 报告使用相同编号。

'''
    for title, prefixes in groups:
        result += f'==== {title}\n'
        result += table(
            ['黑盒用例编号', '功能用例', '类型', '输入与预期结果', '测试代码'],
            [row for prefix, entries in rows.items() if prefix in prefixes for row in entries],
            '22,20,8,33,17',
            '.blackbox-cases',
        )
    return result
