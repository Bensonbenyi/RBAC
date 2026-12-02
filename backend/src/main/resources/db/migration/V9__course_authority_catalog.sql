-- 补齐课程系统 34 项权限目录：18 个 API 码（含 login）与 16 个 UI 码。
-- 只补目录，不授予任何角色；已存在的权限码保持原记录和授权不变。
INSERT IGNORE INTO permission(system_id, code, name)
SELECT s.id, c.code, c.name
FROM business_system s
CROSS JOIN (
    SELECT 'login' AS code, '登录' AS name
    UNION ALL SELECT 'TC', '新建学期（接口）'
    UNION ALL SELECT 'TE', '修改学期（接口）'
    UNION ALL SELECT 'TD', '删除学期（接口）'
    UNION ALL SELECT 'TCM', '设置当前学期（接口）'
    UNION ALL SELECT 'CV', '查看课程'
    UNION ALL SELECT 'CR', '审核课程'
    UNION ALL SELECT 'CRS', '重置课程状态（接口）'
    UNION ALL SELECT 'CE', '修改课程（接口）'
    UNION ALL SELECT 'CD', '删除课程（接口）'
    UNION ALL SELECT 'CC', '复制课程（接口）'
    UNION ALL SELECT 'CTM', '课程团队管理（接口）'
    UNION ALL SELECT 'TV', '查看教师（接口）'
    UNION ALL SELECT 'TEC', '添加教师（接口）'
    UNION ALL SELECT 'TEE', '修改教师（接口）'
    UNION ALL SELECT 'TED', '删除教师（接口）'
    UNION ALL SELECT 'AV', '查看审计日志（接口）'
    UNION ALL SELECT 'UL', '用户列表（接口）'
    UNION ALL SELECT 'MCO', '课程管理菜单'
    UNION ALL SELECT 'MTR', '学期维护菜单'
    UNION ALL SELECT 'MTE', '教师管理菜单'
    UNION ALL SELECT 'MLG', '日志管理菜单'
    UNION ALL SELECT 'MCOR', '课程审核按钮'
    UNION ALL SELECT 'MCOE', '修改课程按钮'
    UNION ALL SELECT 'MCOD', '删除课程按钮'
    UNION ALL SELECT 'MCOT', '课程团队管理按钮'
    UNION ALL SELECT 'MTRC', '新建学期按钮'
    UNION ALL SELECT 'MTRE', '修改学期按钮'
    UNION ALL SELECT 'MTRD', '删除学期按钮'
    UNION ALL SELECT 'MTRM', '设置当前学期按钮'
    UNION ALL SELECT 'MTEC', '添加教师按钮'
    UNION ALL SELECT 'MTEE', '修改教师按钮'
    UNION ALL SELECT 'MTED', '删除教师按钮'
    UNION ALL SELECT 'MTEL', '教师列表按钮'
) c
WHERE s.system_key = 'course-project-management';
