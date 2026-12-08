-- RBAC2 关系约束定义；只建表并登记管理权限，不插入任何约束定义。
-- 约束定义由管理接口或 deploy/mysql/round3-demo.sql 按需写入。
CREATE TABLE rbac_constraint (
  id BIGINT NOT NULL AUTO_INCREMENT,
  constraint_key VARCHAR(64) NOT NULL COMMENT '稳定标识，用于错误与测试定位',
  name VARCHAR(100) NOT NULL,
  constraint_type VARCHAR(32) NOT NULL COMMENT 'CARDINALITY/MUTUAL_EXCLUSION/COEXISTENCE',
  relation_type VARCHAR(32) NOT NULL COMMENT 'USER_ROLE/ROLE_PERMISSION',
  scope_type VARCHAR(32) NOT NULL COMMENT 'GLOBAL/DEPARTMENT/SYSTEM',
  scope_ref BIGINT NULL COMMENT '部门或系统编号；GLOBAL 为 NULL',
  parameters JSON NOT NULL,
  enabled BOOLEAN NOT NULL DEFAULT TRUE,
  description VARCHAR(255) NULL,
  created_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6),
  updated_at TIMESTAMP(6) NOT NULL DEFAULT CURRENT_TIMESTAMP(6)
      ON UPDATE CURRENT_TIMESTAMP(6),
  PRIMARY KEY (id),
  UNIQUE KEY uk_rbac_constraint_key (constraint_key),
  KEY idx_rbac_constraint_lookup (relation_type, enabled, scope_type, scope_ref),
  CONSTRAINT ck_rbac_constraint_parameters CHECK (JSON_VALID(parameters))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs
  COMMENT='RBAC2 关系约束';

-- 约束页所需的操作权限与界面权限；沿用 V2 的授权口径，只授予已有对应管理权限的角色。
INSERT IGNORE INTO permission(system_id, code, name)
SELECT id, 'constraint.manage', '约束管理' FROM business_system WHERE system_key = 'rbac';
INSERT IGNORE INTO permission(system_id, code, name)
SELECT id, 'ui.constraints', '约束菜单' FROM business_system WHERE system_key = 'rbac';
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, manage.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission manage ON manage.system_id = s.id AND manage.code = 'constraint.manage'
WHERE s.system_key = 'rbac' AND base.code = 'role.manage';
INSERT IGNORE INTO role_permission(role_id, permission_id)
SELECT rp.role_id, ui.id
FROM role_permission rp
JOIN permission base ON base.id = rp.permission_id
JOIN business_system s ON s.id = base.system_id
JOIN permission ui ON ui.system_id = s.id AND ui.code = 'ui.constraints'
WHERE s.system_key = 'rbac' AND base.code = 'role.manage';
