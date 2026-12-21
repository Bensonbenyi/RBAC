"""当前后端的手工排版。SVG 预览与 StarUML 使用同一组节点和连线。"""
import draw_spec as uml
from draw_complete import Sequence
from draw_detail_v331 import cls
from v34_sequences import service_sequence
from v35_diagrams import hierarchy_sequence


def package_diagram():
    d = uml.D('backend-packages', 'MVC 后端包图', 1730, 790, 'UMLPackageDiagram')
    columns = [
        ('API 输入', 25), ('Service Port', 425), ('Service 实现', 825), ('Infrastructure', 1275),
    ]
    for title, x in columns:
        d.text(x + 175, 98, title, 23, True, True)
    nodes = {}
    for key, title, x, y, h, body in [
        ('api', 'api', 25, 166, 350, ['auth / identity / audit', 'user / role / constraint',
            'department / system / permission', 'shared：DTO、VO、异常映射']),
        ('port', 'service.port', 425, 166, 280, ['UserUseCase / RoleUseCase',
            'DepartmentUseCase', 'SystemUseCase / PermissionUseCase', 'Data / 权限与审计端口']),
        ('store', 'service.port 存储端口', 425, 555, 130, ['ManagementStore / SessionStore',
            'EffectiveAccessStore']),
        ('structured', 'service.structured', 825, 166, 123, ['StructuredUserService', 'StructuredRoleService']),
        ('ddd', 'service.ddd', 825, 330, 123, ['DddUserService / DddRoleService', 'domain：User / Role']),
        ('common', 'service 共享子包', 825, 495, 203, ['auth / catalog / security',
            'constraint / audit', '依赖 rbac-core 关系约束内核']),
        ('infra', 'infrastructure', 1275, 166, 458, ['persistence.adapter：端口实现',
            'persistence.repository：Spring Data JPA', 'persistence.entity：MySQL 映射',
            'security / crypto / logging', 'cache：Redis；audit：MongoDB']),
    ]:
        width = 315 if x < 1275 else 420
        nodes[key] = d.node(title, x, y, width, h, 'UMLPackage', body=body)
    for start, end, points, label, x, y in [
        ('api', 'port', [(345, 231), (420, 231)], '调用', 384, 218),
        ('structured', 'port', [(820, 211), (745, 211)], '实现', 783, 197),
        ('ddd', 'port', [(820, 378), (745, 378)], '实现', 783, 365),
        ('common', 'store', [(820, 576), (745, 576)], '调用', 783, 562),
        ('infra', 'port', [(1270, 235), (1210, 235), (1210, 124), (598, 124), (598, 142)],
         '实现审计等端口', 1105, 115),
        ('infra', 'store', [(1485, 629), (1485, 738), (580, 738), (580, 690)],
         '实现存储端口', 1040, 724),
    ]:
        d.edge(nodes[start], nodes[end], points, name=label)
        d.text(x, y, label, 16, True, native=False)


def reactive_package_diagram():
    d = uml.D('backend-full-packages', '响应式后端包图', 1420, 590, 'UMLPackageDiagram')
    for title, x in [('输入', 162), ('响应式业务', 508), ('基础设施', 860), ('共享模块', 1220)]:
        d.text(x, 82, title, 22, True, True)
    nodes = {}
    for key, name, x, y, width, height, lines in [
        ('api', 'full.api', 24, 134, 275, 155, ['AuthRoutes / AuthHandler',
             'ManagementRoutes', 'auth.dto / auth.vo / error']),
        ('security', 'full.security', 24, 366, 275, 111, ['ReactiveBearerFilter']),
        ('service', 'full.service', 365, 134, 287, 200, ['ReactiveAuthService',
             'ReactiveUserService', 'ReactiveRoleService', 'ReactiveConstraintPolicy']),
        ('store', 'full.persistence', 720, 134, 285, 155, ['AuthorizationR2dbcRepository',
             'SessionR2dbcRepository', 'ReactiveDataGuard']),
        ('cache', 'full.cache', 720, 350, 285, 112, ['ReactiveAuthzCache', 'ReactiveCacheInvalidator']),
        ('audit', 'full.audit', 1080, 350, 285, 112, ['ReactiveAuditRecorder', 'ReactiveAuditDocument']),
        ('core', 'rbac-core', 1080, 134, 285, 155, ['service.port / Data',
             'core.constraint', 'core.crypto']),
    ]:
        nodes[key] = d.node(name, x, y, width, height, 'UMLPackage', body=lines)
    for a, b, points, label, x, y in [
        ('api', 'service', [(304, 193), (360, 193)], '调用', 332, 180),
        ('security', 'cache', [(304, 448), (715, 448)], '读取当前许可', 505, 434),
        ('service', 'store', [(657, 215), (715, 215)], 'R2DBC', 685, 201),
        ('service', 'cache', [(652, 304), (685, 304), (685, 400), (715, 400)], 'Redis', 686, 430),
        ('service', 'audit', [(507, 339), (507, 510), (1220, 510), (1220, 468)],
         'MongoDB', 946, 496),
        ('service', 'core', [(507, 110), (507, 98), (1220, 98), (1220, 110)],
         '复用 Data 和约束', 899, 87),
    ]:
        d.edge(nodes[a], nodes[b], points, name=label)
        d.text(x, y, label, 15, True, native=False)


def design_classes():
    for stem, title, controller, use_case, method, domain, behavior, dependency in [
        ('user-role-classes', 'USER-07 分配用户角色类图', 'UserController', 'UserUseCase',
         'assign', 'User', 'assign', 'Rbac2Policy'),
        ('role-inheritance-classes', 'ROLE-11 添加角色继承类图', 'RoleController', 'RoleUseCase',
         'inherit', 'Role', 'requireBaseRole', 'RoleHierarchy'),
    ]:
        d = uml.D(stem, title, 1220, 675)
        persistence_method = 'assignRole' if domain == 'User' else 'inheritRole'
        rule_method = 'checkUserRole' if domain == 'User' else 'requireAcyclic'
        model = {
            'controller': cls(d, controller, 22, 106, 320, [method]),
            'port': cls(d, use_case, 450, 106, 320, [method], interface=True),
            'structured': cls(d, 'Structured' + domain + 'Service', 22, 290, 320, [method]),
            'ddd': cls(d, 'Ddd' + domain + 'Service', 450, 290, 320, [method]),
            'store': cls(d, 'ManagementStore', 878, 290, 320, [persistence_method], interface=True),
            'rule': cls(d, dependency, 22, 523, 320, [rule_method], interface=domain == 'User',
                        static_methods=(rule_method,) if domain == 'Role' else ()),
            'domain': cls(d, domain, 450, 523, 320, [behavior]),
        }
        for source, target, points, name, x, y, real in [
            ('controller', 'port', [(347, 157), (445, 157)], '调用用例', 394, 145, False),
            ('structured', 'port', [(182, 285), (182, 244), (540, 244), (540, 218)],
             '实现契约', 342, 232, True),
            ('ddd', 'port', [(610, 285), (610, 218)], '实现契约', 664, 252, True),
            ('structured', 'store', [(347, 370), (400, 370), (400, 422), (1038, 422), (1038, 408)],
             '写入关系', 817, 410, False),
            ('ddd', 'store', [(775, 333), (873, 333)], '写入关系', 826, 317, False),
            ('structured', 'rule', [(182, 391), (182, 518)], '调用规则', 235, 478, False),
            ('ddd', 'domain', [(610, 391), (610, 518)], '委派规则', 663, 478, False),
            ('domain', 'rule', [(445, 573), (347, 573)], '复用规则', 395, 559, False),
        ]:
            d.edge(model[source], model[target], points, real=real, name=name)
            d.text(x, y, name, 16, True, native=False)


def grant_sequence(mode):
    ddd = mode == 'ddd'
    seq = Sequence(
        'user-07-' + mode, 'USER-07 分配用户角色  ' + ('DDD' if ddd else '结构化'),
        [('api', 'UserController'), ('useCase', 'DddUserService' if ddd else 'StructuredUserService'),
         ('access', 'AccessPolicy'), ('store', 'ManagementStore'),
         ('rule', 'User' if ddd else 'Rbac2Policy'), ('audit', 'AuditRecorder')],
        height=1000,
    )
    seq.msg(0, 1, 183, 'assign(actor, userId, roleId)', end=887)
    seq.msg(1, 2, 243, 'require(user.role.assign)', end=260)
    seq.msg(1, 3, 307, '锁定用户与角色，读取目标对象', end=340)
    seq.msg(1, 2, 385, 'scope(actor, user.departmentId)', end=409)
    seq.msg(1, 3, 460, '读取部门可分配关系与当前角色', end=488)
    if not ddd:
        seq.msg(1, 2, 526, 'requireRoleAssignable(...)', end=549)
    seq.msg(1, 4, 608, 'assign(role, assignable, current, policy, actor)' if ddd
            else 'checkUserRole(actor, user, current, ADD)', end=640)
    seq.frame(653, 90, 'break', '违反 RBAC2 关系约束')
    seq.msg(1, 5, 704, 'record(DENY)', end=725)
    seq.msg(1, 0, 734, '409 + constraintKey', reply=True)
    seq.msg(1, 3, 790, 'assignRole(userId, roleId)', end=816)
    seq.msg(1, 5, 850, 'record(SUCCESS)', end=874)
    seq.msg(1, 0, 901, '事务提交，201 Created', reply=True)
    seq.note(933, '写前执行缓存探活，提交后递增授权版本。两种实现共用存储、约束策略和审计。')


def current_sequences(operations):
    for operation in operations:
        if operation.key == 'USER-07':
            for mode in ('structured', 'ddd'):
                grant_sequence(mode)
        elif operation.key in {'ROLE-10', 'ROLE-11', 'ROLE-12', 'ROLE-13'}:
            modes = ('structured', 'ddd') if operation.key == 'ROLE-11' else ('shared',)
            for mode in modes:
                hierarchy_sequence(operation, mode)
        elif operation.module in {'User', 'Role'} and operation.function != 'options':
            service_sequence(operation, 'shared')
