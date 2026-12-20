-- E2E 专用数据。依赖 demo.sql 建立的 @dept、@other_dept、权限目录和角色授权。
-- 每个测试开始前由 e2e/support/db.ts 与 demo.sql 一起重新导入。

-- 部门树：根部门、二级部门、三级部门和无子节点的根部门。
INSERT INTO department(name, parent_id) VALUES ('直属部', NULL);
SET @academic = (SELECT id FROM department WHERE name = '教务部');
INSERT INTO department(name, parent_id) VALUES ('实训中心', @academic);
SET @training = LAST_INSERT_ID();
INSERT INTO department(name, parent_id) VALUES ('机房', @training);

-- 登录手机号上下边界、只有部分界面权限的账号，以及分页用批量账号。
INSERT INTO app_user(username, name, phone, department_id) VALUES
    ('boundary-min', '最小号段', '13000000000', @dept),
    ('boundary-max', '最大号段', '19999999999', @dept),
    ('limited', '受限用户', '13800000000', @dept);

INSERT INTO `role`(name) VALUES
    ('最小号段'),
    ('最大号段'),
    ('受限角色'),
    ('继承上级'),
    ('继承基础'),
    ('外部门角色');

INSERT INTO department_role(department_id, role_id)
SELECT @dept, r.id FROM `role` r
WHERE r.name IN ('最小号段', '最大号段', '受限角色', '继承上级', '继承基础');
INSERT INTO department_role(department_id, role_id)
SELECT @other_dept, r.id FROM `role` r WHERE r.name = '外部门角色';

INSERT INTO user_role(user_id, role_id)
SELECT u.id, r.id
FROM app_user u
JOIN `role` r
WHERE (u.username = 'boundary-min' AND r.name = '最小号段')
   OR (u.username = 'boundary-max' AND r.name = '最大号段')
   OR (u.username = 'limited' AND r.name = '受限角色')
   OR (u.username = 'other' AND r.name = '外部门角色');

INSERT INTO role_permission(role_id, permission_id)
SELECT r.id, p.id
FROM `role` r
JOIN permission p ON p.code IN ('login', 'user.view', 'ui.users')
JOIN business_system s ON s.id = p.system_id AND s.system_key = 'rbac'
WHERE (r.name = '最小号段' AND p.code = 'login')
   OR (r.name = '最大号段' AND p.code = 'login')
   OR (r.name = '受限角色' AND p.code IN ('login', 'user.view', 'ui.users'))
   OR (r.name = '继承基础' AND p.code = 'user.view');

-- 21 个批量用户：本部门共 27 人，第一页 20 人、第二页 7 人。
INSERT INTO app_user(username, name, phone, department_id)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 21)
SELECT CONCAT('bulk-user-', LPAD(n, 2, '0')),
       CONCAT('批量用户', LPAD(n, 2, '0')),
       '13800000000',
       @dept
FROM seq;

-- 24 个批量角色：本部门共 33 个角色，第一页 20 个、第二页 13 个。
INSERT INTO `role`(name)
WITH RECURSIVE seq(n) AS (SELECT 1 UNION ALL SELECT n + 1 FROM seq WHERE n < 24)
SELECT CONCAT('批量角色', LPAD(n, 2, '0'))
FROM seq;
INSERT INTO department_role(department_id, role_id)
SELECT @dept, r.id FROM `role` r WHERE r.name LIKE '批量角色%';

-- 没有权限的空业务系统，用于权限目录的空列表边界。
INSERT INTO business_system(system_key, name) VALUES ('empty-system', '空目录系统');
