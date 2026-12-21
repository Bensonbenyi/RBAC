"""第三轮新增设计图：约束、加密、审计、缓存、满血模型与部署。"""
import draw_spec as u

D = u.D


def box(d, x, y, w, h, title, body=()):
    d.rect(x, y, w, h)
    d.text(x + w / 2, y + 30, title, 21, True, True)
    for i, line in enumerate(body):
        d.text(x + w / 2, y + 58 + 24 * i, line, 17, True)


def figures():
    d = D('round3-architecture', '权限管理系统总体架构', 1260, 850, 'UMLComponentDiagram')
    for label, y, height in [('前端', 68, 108), ('HTTP 入口', 202, 108),
                             ('应用与用例契约', 336, 300), ('基础设施', 662, 160)]:
        d.rect(22, y, 1216, height, dash=True)
        d.text(36, y + 30, label, 19, bold=True)
    nodes = {}
    for key, label, x, y, width, height in [
        ('web', '权限后台 Vue', 210, 104, 320, 49),
        ('course', '课程前端与课程后端', 685, 104, 352, 49),
        ('mvc', 'Spring MVC  Controller / DTO / VO', 184, 239, 570, 50),
        ('reactive', 'Spring WebFlux  Router / Handler', 825, 239, 364, 50),
        ('port', 'rbac-core：用例端口、Data 与约束内核', 210, 384, 555, 57),
        ('structured', '结构化 structured', 63, 486, 267, 57),
        ('ddd', '领域驱动 ddd', 375, 486, 267, 57),
        ('full', '响应式满血 full', 825, 486, 364, 57),
        ('jpa', 'JPA Adapter / Repository', 184, 575, 420, 43),
        ('r2dbc', 'R2DBC Repository', 825, 575, 364, 43),
        ('db', 'MySQL 8.4', 72, 747, 249, 50),
        ('redis', 'Redis 7.4', 359, 747, 249, 50),
        ('mongo', 'MongoDB 8.0', 646, 747, 249, 50),
        ('secret', 'Docker Secret', 933, 747, 249, 50),
    ]:
        nodes[key] = d.node(label, x, y, width, height, 'UMLComponent')
    for source, target, points, label, x, y in [
        ('web', 'mvc', [(370, 157), (370, 234)], '平台 API', 426, 193),
        ('course', 'mvc', [(862, 157), (862, 189), (670, 189), (670, 234)], '统一身份 API', 765, 198),
        ('mvc', 'port', [(469, 294), (469, 379)], '调用用例', 522, 351),
        ('reactive', 'full', [(1007, 294), (1007, 481)], '/full-api', 1055, 365),
        ('structured', 'port', [(196, 481), (196, 458), (310, 458), (310, 446)], '实现', 239, 451),
        ('ddd', 'port', [(508, 481), (508, 446)], '实现', 539, 469),
        ('full', 'port', [(820, 509), (798, 509), (798, 415), (770, 415)], '复用约束', 854, 413),
        ('structured', 'jpa', [(196, 547), (196, 570)], '存储端口', 248, 562),
        ('ddd', 'jpa', [(508, 547), (508, 570)], '存储端口', 561, 562),
        ('full', 'r2dbc', [(1007, 547), (1007, 570)], '响应式访问', 1070, 562),
        ('jpa', 'db', [(246, 623), (246, 685), (196, 685), (196, 742)], '读写表', 232, 710),
        ('r2dbc', 'db', [(910, 623), (910, 647), (137, 647), (137, 742)], '共用表结构', 710, 675),
    ]:
        d.edge(nodes[source], nodes[target], points, name=label)
        d.text(x, y, label, 15, True, native=False)
    d.text(483, 727, '两套应用共用授权缓存', 15, True)
    d.text(770, 727, '两套应用共用审计集合', 15, True)
    d.text(1057, 727, '挂载密钥及数据库凭据', 15, True)
    d.text(598, 91, 'Nginx 转发 HTTP', 15, True)

    # 2. 约束类图
    d = D('round3-constraint-class', 'RBAC2 约束类图', 900, 650)
    box(d, 30, 80, 250, 120, 'ConstraintDefinition', ['key / name / type', 'relationType / scope', 'parameters / enabled'])
    box(d, 325, 80, 250, 120, 'ConstraintRegistry', ['register(type, Bean)', 'evaluate(context)', '返回 Optional<Violation>'])
    box(d, 620, 80, 250, 120, 'Rbac2Policy', ['evaluate(change)', '读取启用约束', '锁定快照后求值'])
    d.line([(285, 140), (319, 140)], 'dep')
    d.line([(580, 140), (614, 140)], 'dep')
    box(d, 30, 260, 200, 100, 'RelationConstraint', ['«interface»', 'evaluate(snapshot, change)'])
    box(d, 255, 260, 200, 100, 'CardinalityConstraint', ['measure / max', '计数与上限比较'])
    box(d, 480, 260, 200, 100, 'MutualExclusion', ['memberIds', '同类成员互斥'])
    box(d, 705, 260, 165, 100, 'Coexistence', ['if / require', '依赖共存'])
    for a, b in [(235, 250), (460, 475), (685, 700)]:
        d.line([(a, 310), (b, 310)], 'dep')
    box(d, 150, 430, 290, 100, 'ConstraintManagementService', ['创建、修改、启停、删除', '权限 constraint.manage'])
    box(d, 500, 430, 290, 100, 'Structured / Ddd / Reactive', ['写事务前调用 Rbac2Policy', '违规 409 + constraintKey'])
    d.line([(445, 480), (494, 480)], 'dep')
    d.line([(645, 425), (645, 370), (430, 370), (430, 365)], 'dep')
    d.note(40, 560, 820, ['规则求值为纯函数：RelationSnapshot × ProposedChange', '→ Optional<Violation>，不访问数据库。'])

    # 3. 约束求值活动图
    d = D('round3-constraint-activity', '约束求值活动：写入前锁定快照并求值', 900, 790)
    box(d, 270, 80, 360, 60, '用户角色 / 角色权限写请求')
    d.line([(450, 145), (450, 170)], 'dep')
    box(d, 250, 176, 400, 60, '校验操作权限与部门范围')
    d.line([(450, 241), (450, 266)], 'dep')
    box(d, 230, 272, 440, 60, '事务内锁定关系行并读取启用约束快照')
    d.line([(450, 337), (450, 362)], 'dep')
    d.svg.append('<polygon points="450,368 560,418 450,468 340,418" fill="white" stroke="black" stroke-width="1.4"/>')
    d.text(450, 424, '全部约束通过？', 19, True, True)
    d.line([(450, 473), (450, 512)], 'dep')
    d.text(466, 500, '是', 17)
    box(d, 240, 518, 420, 62, '保存关系与 HMAC，同步写 Mongo 审计')
    d.line([(450, 585), (450, 620)], 'dep')
    box(d, 240, 626, 420, 62, '提交事务并递增授权缓存版本')
    box(d, 640, 368, 230, 80, '409 约束违规', ['回滚事务，返回 constraintKey'])
    d.line([(565, 418), (634, 408)], 'dep')
    d.text(590, 394, '否', 17)
    d.note(40, 700, 820, ['并发写入通过事务行锁串行化；约束定义变更只影响后续写入。'])

    # 4. 加密数据流
    d = D('round3-crypto-flow', '加密、哈希与签名数据流', 900, 650)
    box(d, 30, 84, 210, 96, '明文资料', ['name / phone', 'password（仅登录）'])
    box(d, 320, 84, 230, 96, 'AES-GCM / BCrypt', ['AES-GCM：v1: 前缀密文', 'BCrypt：带盐哈希'])
    box(d, 630, 84, 240, 96, 'MySQL 存储列', ['name、phone：v1: 密文', 'password_hash：$2 前缀'])
    d.line([(245, 132), (314, 132)], 'dep')
    d.line([(555, 132), (624, 132)], 'dep')
    box(d, 30, 240, 210, 100, '用户 / 用户角色 /', ['角色权限记录', '规范字段与关系键'])
    box(d, 320, 240, 230, 100, 'HMAC-SHA256', ['密钥来自 Secret', '按字段与关系键签名'])
    box(d, 630, 240, 240, 100, '数据库 HMAC 列', ['user_hmac / hmac', '读取即重新验签'])
    d.line([(245, 290), (314, 290)], 'dep')
    d.line([(555, 290), (624, 290)], 'dep')
    box(d, 230, 420, 440, 100, '读取与完整性失败语义', ['AES-GCM 认证标签或 HMAC 比对失败', '返回 500 DATA_INTEGRITY_VIOLATION'])
    d.line([(450, 345), (450, 414)], 'dep')
    d.note(40, 570, 820, ['明文只在内存和响应中出现；仓库、镜像、日志和响应不包含密钥与密码哈希。'])

    # 5. 审计时序
    d = D('round3-audit-sequence', 'MongoDB 审计写入时序', 900, 680)
    cols = [(110, '业务用例'), (330, '管理/认证服务'), (560, 'MongoAuditRecorder'), (770, 'Mongo / MySQL')]
    for x, name in cols:
        box(d, x - 85, 76, 170, 56, name)
        d.line([(x, 137), (x, 580)], 'dep')
    d.text(180, 190, '1: login / assign / constraint 变更', 17, True)
    d.line([(115, 206), (245, 206)], 'dep')
    d.text(405, 250, '2: record(event)', 17, True)
    d.line([(335, 266), (475, 266)], 'dep')
    d.text(625, 320, '3: insert audit_log', 17, True)
    d.line([(565, 336), (685, 336)], 'dep')
    d.text(668, 392, '4: 成功 / 超时异常', 17, True)
    d.line([(770, 408), (565, 408)], 'dep')
    box(d, 210, 444, 480, 84, '失败：503 AUDIT_UNAVAILABLE 与回滚', ['MySQL 事务回滚；登录不返回令牌', '管理写不落库；恢复后重新校验'])
    d.note(40, 590, 820, ['AuditSanitizer 白名单脱敏；查询按 audit.view.all 或 audit.view 做部门隔离。'])

    # 6. 缓存时序
    d = D('round3-cache-sequence', 'Redis 授权缓存与提交后失效时序', 900, 680)
    cols = [(100, '鉴权读请求'), (330, 'Redis'), (560, 'MySQL'), (790, '写事务')]
    for x, name in cols:
        box(d, x - 80, 76, 160, 56, name)
        d.line([(x, 137), (x, 570)], 'dep')
    messages = [
        (196, 100, 330, 'MGET 版本键 uv / cv'),
        (246, 330, 100, '读取版本键；未命中单飞回源'),
        (296, 100, 560, '未命中读取有效权限'),
        (346, 560, 100, '写缓存 TTL 60s，版本随键名'),
        (416, 790, 330, '写前 PING 探活；失败 503 回滚'),
        (466, 790, 560, '提交事务'),
        (516, 790, 330, 'afterCommit INCR uv / cv'),
    ]
    for y, x1, x2, label in messages:
        d.line([(x1, y), (x2, y)], 'dep')
        d.text((x1 + x2) / 2, y - 10, label, 16, True)
    d.note(40, 590, 820, ['新读请求携带新版本号，旧缓存键不再命中；读故障熔断回源 MySQL。'])

    # 7. 响应式登录
    d = D('round3-reactive-login', '满血模型响应式登录时序', 900, 680)
    cols = [(90, '客户端'), (270, 'WebFilter'), (450, 'AuthHandler'), (630, 'ReactiveAuthService'), (830, '响应式存储层')]
    for x, name in cols:
        w = 168 if x == 830 else 150
        box(d, x - w / 2, 76, w, 56, name)
        d.line([(x, 137), (x, 570)], 'dep')
    steps = [
        (196, 90, 450, 'POST /full-api/auth/login（去前缀）'),
        (246, 270, 450, '放行登录链路（免 Bearer 校验）'),
        (296, 450, 630, 'login(...) 返回 Mono'),
        (346, 630, 830, 'Flux 查询用户、授权与会话（R2DBC）'),
        (396, 630, 830, '读取 Redis 版本缓存；Mongo 写入审计'),
        (446, 830, 630, 'Mono 合并结果 / 约束与审计失败信号'),
        (496, 630, 450, 'JWT accessToken / 统一错误映射'),
        (546, 450, 90, '200 LoginResult 或 401/403/409/503'),
    ]
    for y, x1, x2, label in steps:
        d.line([(x1, y), (x2, y)], 'dep')
        d.text((x1 + x2) / 2, y - 10, label.replace('React? ', 'Filter '), 16, True)
    d.note(40, 590, 820, ['全程 Mono / Flux 组合，不阻塞事件循环；事务由 TransactionalOperator 管理。'])

    # 8. 部署
    d = D('round3-deployment', 'Swarm 三节点与七服务部署', 900, 720)
    for x, title, sub in [(30, 'Manager · course-manager', 'node.role == manager'),
                          (325, 'Worker 1 · course-node1', 'rbac.db == true'),
                          (620, 'Worker 2 / 现有负载', '本轮不新增 JVM')]:
        d.rect(x, 78, 250, 560, dash=True)
        d.text(x + 12, 102, title, 18, False, True)
        d.text(x + 12, 124, sub, 15, False, True)
    services = [
        (140, 'web · Nginx', '/platform /course /api-docs /full-api'),
        (230, 'rbac · Spring MVC', 'structured / ddd · 768M'),
        (320, 'full · WebFlux + R2DBC', '满血高频 API · 512M'),
        (410, 'course · 课程后端', 'rbac-integration · 512M'),
        (500, 'redis · 7.4-alpine', '版本化缓存 · 128M'),
    ]
    for y, name, desc in services:
        box(d, 46, y, 218, 72, name, [desc])
    box(d, 341, 140, 218, 96, 'db · MySQL 8.4', ['rbac / course_project', '512M · mysql_data'])
    box(d, 341, 276, 218, 96, 'mongo · MongoDB 8.0', ['rbac_audit / audit_log', '384M · mongo_data'])
    box(d, 341, 412, 218, 110, 'Docker Secret', ['mysql / rbac / course 密码', 'private / public key', 'aes / hmac / mongo / redis'])
    d.note(720, 190, 150, ['第三节点保留已有', '负载，不新增', 'JVM 与数据卷。'])
    d.note(620, 330, 250, ['入口发布 80：', '/platform /course', '/api-docs /full-api', '七服务均配置健康检查与', 'restart_policy；更新策略', 'stop-first，失败自动回滚。'])

    fullpower_comparison()


def fullpower_comparison():
    """绘制两个项目的依赖方向和规则归属，节点与连线均保留为 StarUML 元素。"""
    d = D('round3-fullpower-comparison', 'FullPower 的领域职责与依赖方向', 940, 528,
          kind='UMLPackageDiagram')
    d.text(239, 77, '课程项目管理系统', 21, True, True)
    d.text(701, 77, '统一权限管理系统', 21, True, True)
    teacher_app = d.node('application.course', 27, 111, 424, 94, 'UMLPackage',
                         body=['FullPowerCourseService 管理事务并转发用例'])
    teacher_domain = d.node('domain.model', 27, 267, 424, 94, 'UMLPackage',
                            body=['Course.review 改变审核状态并保存'])
    teacher_port = d.node('domain.repository', 27, 423, 424, 82, 'UMLPackage',
                          body=['CourseRepository 由 JPA 适配器实现'])
    rbac_api = d.node('api.management', 489, 111, 424, 94, 'UMLPackage',
                       body=['ManagementHandler 接收授予角色请求'])
    rbac_service = d.node('full.service', 489, 267, 424, 94, 'UMLPackage',
                           body=['ReactiveUserService 管理事务与关系写入'])
    rbac_core = d.node('core.constraint', 489, 423, 424, 82, 'UMLPackage',
                        body=['RelationConstraint 对关系快照求值'])
    for x, source, target, top, label in [
        (239, teacher_app, teacher_domain, 205, '交给课程领域对象'),
        (239, teacher_domain, teacher_port, 361, '通过仓储端口保存'),
        (701, rbac_api, rbac_service, 205, '调用响应式用例'),
        (701, rbac_service, rbac_core, 361, '通过策略调用共享规则'),
    ]:
        d.edge(source, target, [(x, top + 5), (x, top + 43)], name=label)
        d.text(x + 17, top + 29, label, 17)
