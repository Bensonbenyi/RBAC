-- 权限名称中文化：只更新 display name，不改 code、授权关系和鉴权逻辑。
UPDATE permission p
JOIN business_system s ON s.id = p.system_id
SET p.name = CASE p.code
    WHEN 'login' THEN '登录'
    WHEN 'user.view' THEN '查看用户'
    WHEN 'user.role.assign' THEN '分配用户角色'
    WHEN 'department.manage' THEN '部门管理'
    WHEN 'system.manage' THEN '业务系统管理'
    WHEN 'permission.manage' THEN '权限目录管理'
    WHEN 'role.manage' THEN '角色管理'
    WHEN 'ui.users' THEN '用户菜单'
    WHEN 'ui.user.roles' THEN '配置用户角色'
    WHEN 'ui.roles' THEN '角色菜单'
    WHEN 'ui.role.create' THEN '新建角色'
    WHEN 'ui.role.edit' THEN '重命名角色'
    WHEN 'ui.role.delete' THEN '删除角色'
    WHEN 'ui.role.permissions' THEN '配置角色权限'
    WHEN 'ui.role.inheritance' THEN '配置角色继承'
    WHEN 'ui.departments' THEN '部门菜单'
    WHEN 'ui.systems' THEN '业务系统菜单'
    WHEN 'ui.permissions' THEN '权限目录菜单'
    ELSE p.name
  END
WHERE s.system_key = 'rbac';

UPDATE permission p
JOIN business_system s ON s.id = p.system_id
SET p.name = CASE p.code
    WHEN 'login' THEN '登录'
    WHEN 'TC' THEN '新建学期（接口）'
    WHEN 'TE' THEN '修改学期（接口）'
    WHEN 'TD' THEN '删除学期（接口）'
    WHEN 'CV' THEN '查看课程'
    WHEN 'CR' THEN '审核课程'
    WHEN 'UL' THEN '用户列表'
    WHEN 'TEC' THEN '添加教师（接口）'
    WHEN 'MCO' THEN '课程管理菜单'
    WHEN 'MTR' THEN '学期维护菜单'
    WHEN 'MCOR' THEN '课程审核按钮'
    WHEN 'MTRC' THEN '新建学期按钮'
    WHEN 'MTRE' THEN '修改学期按钮'
    WHEN 'MTRD' THEN '删除学期按钮'
    ELSE p.name
  END
WHERE s.system_key = 'course-project-management';
