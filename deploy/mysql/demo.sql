-- 在 Flyway 建表完成后，手动导入空的课程演示库。
START TRANSACTION;

INSERT INTO department(name, parent_id) VALUES ('教学部', NULL);
SET @dept = LAST_INSERT_ID();
INSERT INTO department(name, parent_id) VALUES ('教务部', @dept);
SET @other_dept = LAST_INSERT_ID();

SET @phone = COALESCE(@demo_phone, '13800000000');
INSERT INTO app_user(username, name, phone, department_id) VALUES
    ('admin', '演示管理员', @phone, @dept),
    ('reviewer', '审核教师', @phone, @dept),
    ('viewer', '普通教师', @phone, @dept),
    ('other', '其他部门用户', @phone, @other_dept);
INSERT INTO `role`(name) VALUES
    ('admin'), ('reviewer'), ('viewer'), ('teacher');
INSERT INTO department_role(department_id, role_id)
SELECT @dept, r.id FROM `role` r WHERE r.name IN ('admin', 'reviewer', 'viewer', 'teacher');
INSERT INTO user_role(user_id, role_id)
SELECT u.id, r.id
FROM app_user u JOIN `role` r
WHERE u.department_id = @dept
  AND (r.name = u.username OR (r.name = 'teacher' AND u.username IN ('reviewer', 'viewer')));

INSERT INTO business_system(system_key, name) VALUES ('rbac', '统一权限管理后台');
SET @system = LAST_INSERT_ID();
INSERT INTO permission(system_id, code, name) VALUES
    (@system, 'login', '登录'),
    (@system, 'user.view', '查看用户'),
    (@system, 'user.role.assign', '分配用户角色'),
    (@system, 'department.manage', '部门管理'),
    (@system, 'system.manage', '业务系统管理'),
    (@system, 'permission.manage', '权限目录管理'),
    (@system, 'role.manage', '角色管理'),
    (@system, 'constraint.manage', '约束管理'),
    (@system, 'ui.users', '用户菜单'),
    (@system, 'ui.user.roles', '配置用户角色'),
    (@system, 'ui.roles', '角色菜单'),
    (@system, 'ui.role.create', '新建角色'),
    (@system, 'ui.role.edit', '重命名角色'),
    (@system, 'ui.role.delete', '删除角色'),
    (@system, 'ui.role.permissions', '配置角色权限'),
    (@system, 'ui.role.inheritance', '配置角色继承'),
    (@system, 'ui.departments', '部门菜单'),
    (@system, 'ui.systems', '业务系统菜单'),
    (@system, 'ui.permissions', '权限目录菜单'),
    (@system, 'ui.constraints', '约束菜单'),
    (@system, 'audit.view', '查看本部门审计日志'),
    (@system, 'audit.view.all', '查看全部审计日志'),
    (@system, 'ui.audit', '审计菜单');
INSERT INTO role_permission(role_id, permission_id)
SELECT r.id, p.id FROM `role` r CROSS JOIN permission p
WHERE r.name = 'admin' AND EXISTS (SELECT 1 FROM department_role dr WHERE dr.department_id = @dept AND dr.role_id = r.id) AND p.system_id = @system;

INSERT INTO business_system(system_key, name) VALUES ('course-project-management', '课程管理系统');
SET @system = LAST_INSERT_ID();
INSERT INTO permission(system_id, code, name) VALUES
    (@system, 'login', '登录'),
    (@system, 'TC', '新建学期（接口）'),
    (@system, 'TE', '修改学期（接口）'),
    (@system, 'TD', '删除学期（接口）'),
    (@system, 'TCM', '设置当前学期（接口）'),
    (@system, 'CV', '查看课程'),
    (@system, 'CR', '审核课程'),
    (@system, 'CRS', '重置课程状态（接口）'),
    (@system, 'CE', '修改课程（接口）'),
    (@system, 'CD', '删除课程（接口）'),
    (@system, 'CC', '复制课程（接口）'),
    (@system, 'CTM', '课程团队管理（接口）'),
    (@system, 'TV', '查看教师（接口）'),
    (@system, 'TEC', '添加教师（接口）'),
    (@system, 'TEE', '修改教师（接口）'),
    (@system, 'TED', '删除教师（接口）'),
    (@system, 'AV', '查看审计日志（接口）'),
    (@system, 'UL', '用户列表（接口）'),
    (@system, 'MCO', '课程管理菜单'),
    (@system, 'MTR', '学期维护菜单'),
    (@system, 'MTE', '教师管理菜单'),
    (@system, 'MLG', '日志管理菜单'),
    (@system, 'MCOR', '课程审核按钮'),
    (@system, 'MCOE', '修改课程按钮'),
    (@system, 'MCOD', '删除课程按钮'),
    (@system, 'MCOT', '课程团队管理按钮'),
    (@system, 'MTRC', '新建学期按钮'),
    (@system, 'MTRE', '修改学期按钮'),
    (@system, 'MTRD', '删除学期按钮'),
    (@system, 'MTRM', '设置当前学期按钮'),
    (@system, 'MTEC', '添加教师按钮'),
    (@system, 'MTEE', '修改教师按钮'),
    (@system, 'MTED', '删除教师按钮'),
    (@system, 'MTEL', '教师列表按钮');
INSERT INTO role_permission(role_id, permission_id)
SELECT r.id, p.id FROM `role` r CROSS JOIN permission p
WHERE EXISTS (SELECT 1 FROM department_role dr WHERE dr.department_id = @dept AND dr.role_id = r.id) AND p.system_id = @system AND (
    r.name = 'admin'
    OR (r.name = 'reviewer' AND p.code IN (
        'login', 'TC', 'TE', 'TD', 'CV', 'CR', 'UL',
        'MCO', 'MTR', 'MCOR', 'MTRC', 'MTRE', 'MTRD'
    ))
    OR (r.name = 'viewer' AND p.code IN ('login', 'CV', 'MCO'))
    OR (r.name = 'teacher' AND p.code IN ('login', 'CV'))
);

COMMIT;
