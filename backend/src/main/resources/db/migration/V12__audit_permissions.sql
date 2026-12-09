-- 审计查询与导出所需的 API 码和界面菜单；沿用既有授权口径，只授予已有目录管理角色的账号。
INSERT IGNORE INTO permission(system_id, code, name)
SELECT id, 'audit.view', '查看本部门审计日志' FROM business_system WHERE system_key = 'rbac';
INSERT IGNORE INTO permission(system_id, code, name)
SELECT id, 'audit.view.all', '查看全部审计日志' FROM business_system WHERE system_key = 'rbac';
INSERT IGNORE INTO permission(system_id, code, name)
SELECT id, 'ui.audit', '审计菜单' FROM business_system WHERE system_key = 'rbac';

-- 有用户查看权限的角色获得部门范围审计；有系统管理权限的角色跨部门查看。
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, audit_permission.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission audit_permission
  ON audit_permission.system_id = s.id AND audit_permission.code = 'audit.view'
WHERE s.system_key = 'rbac' AND base.code = 'user.view';
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, ui.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission ui ON ui.system_id = s.id AND ui.code = 'ui.audit'
WHERE s.system_key = 'rbac' AND base.code = 'user.view';
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, all_permission.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission all_permission
  ON all_permission.system_id = s.id AND all_permission.code = 'audit.view.all'
WHERE s.system_key = 'rbac' AND base.code = 'system.manage';
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, ui.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission ui ON ui.system_id = s.id AND ui.code = 'ui.audit'
WHERE s.system_key = 'rbac' AND base.code = 'system.manage';
