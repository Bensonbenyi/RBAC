-- 补齐课程系统其余 20 项权限的中文显示名；不新增权限，不改变授权关系。
UPDATE permission p
JOIN business_system s ON s.id = p.system_id
SET p.name = CASE p.code
    WHEN 'TCM' THEN '设置当前学期（接口）'
    WHEN 'CRS' THEN '重置课程状态（接口）'
    WHEN 'CE' THEN '修改课程（接口）'
    WHEN 'CD' THEN '删除课程（接口）'
    WHEN 'CC' THEN '复制课程（接口）'
    WHEN 'CTM' THEN '课程团队管理（接口）'
    WHEN 'TV' THEN '查看教师（接口）'
    WHEN 'TEE' THEN '修改教师（接口）'
    WHEN 'TED' THEN '删除教师（接口）'
    WHEN 'AV' THEN '查看审计日志（接口）'
    WHEN 'MTE' THEN '教师管理菜单'
    WHEN 'MLG' THEN '日志管理菜单'
    WHEN 'MCOE' THEN '修改课程按钮'
    WHEN 'MCOD' THEN '删除课程按钮'
    WHEN 'MCOT' THEN '课程团队管理按钮'
    WHEN 'MTRM' THEN '设置当前学期按钮'
    WHEN 'MTEC' THEN '添加教师按钮'
    WHEN 'MTEE' THEN '修改教师按钮'
    WHEN 'MTED' THEN '删除教师按钮'
    WHEN 'MTEL' THEN '教师列表按钮'
    ELSE p.name
  END
WHERE s.system_key = 'course-project-management'
  AND p.code IN (
    'TCM', 'CRS', 'CE', 'CD', 'CC', 'CTM', 'TV', 'TEE', 'TED', 'AV',
    'MTE', 'MLG', 'MCOE', 'MCOD', 'MCOT', 'MTRM', 'MTEC', 'MTEE', 'MTED', 'MTEL'
  );