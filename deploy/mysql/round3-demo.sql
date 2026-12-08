-- 第三轮 RBAC2 演示约束：空库导入 demo.sql 后执行，重复执行保持幂等。
-- 这些定义只用于演示与端到端测试，正式验收可直接删除。
SET @admin_role = (
    SELECT r.id FROM `role` r JOIN department d ON d.id = r.department_id
    WHERE r.name = 'admin' ORDER BY r.id LIMIT 1);
SET @reviewer_role = (
    SELECT r.id FROM `role` r JOIN department d ON d.id = r.department_id
    WHERE r.name = 'reviewer' ORDER BY r.id LIMIT 1);
SET @cr_permission = (
    SELECT p.id FROM permission p JOIN business_system s ON s.id = p.system_id
    WHERE s.system_key = 'course-project-management' AND p.code = 'CR' LIMIT 1);
SET @cv_permission = (
    SELECT p.id FROM permission p JOIN business_system s ON s.id = p.system_id
    WHERE s.system_key = 'course-project-management' AND p.code = 'CV' LIMIT 1);

INSERT IGNORE INTO rbac_constraint(
    constraint_key, name, constraint_type, relation_type, scope_type, scope_ref,
    parameters, enabled, description)
SELECT 'demo-user-role-cardinality', '演示：每用户最多 3 个角色', 'CARDINALITY',
       'USER_ROLE', 'GLOBAL', NULL,
       JSON_OBJECT('measure', 'ROLES_PER_USER', 'max', 3), TRUE,
       '演示数据，可删除';

INSERT IGNORE INTO rbac_constraint(
    constraint_key, name, constraint_type, relation_type, scope_type, scope_ref,
    parameters, enabled, description)
SELECT 'demo-role-mutex', '演示：管理员与审核角色互斥', 'MUTUAL_EXCLUSION',
       'USER_ROLE', 'GLOBAL', NULL,
       JSON_OBJECT('memberIds', JSON_ARRAY(@admin_role, @reviewer_role)), TRUE,
       '演示数据，可删除'
WHERE @admin_role IS NOT NULL AND @reviewer_role IS NOT NULL;

INSERT IGNORE INTO rbac_constraint(
    constraint_key, name, constraint_type, relation_type, scope_type, scope_ref,
    parameters, enabled, description)
SELECT 'demo-permission-coexistence', '演示：审核课程必须同时可查看课程', 'COEXISTENCE',
       'ROLE_PERMISSION', 'GLOBAL', NULL,
       JSON_OBJECT('ifMemberId', @cr_permission, 'requireMemberIds', JSON_ARRAY(@cv_permission)),
       TRUE, '演示数据，可删除'
WHERE @cr_permission IS NOT NULL AND @cv_permission IS NOT NULL;
