-- 由部门定义可分配角色：角色成为全局实体，department_role 保存部门可用角色集合。
CREATE TABLE department_role (
    department_id BIGINT NOT NULL COMMENT '部门编号',
    role_id BIGINT NOT NULL COMMENT '可分配角色编号',
    PRIMARY KEY (department_id, role_id),
    KEY idx_department_role_role (role_id),
    CONSTRAINT fk_department_role_department FOREIGN KEY (department_id)
        REFERENCES department (id) ON DELETE RESTRICT ON UPDATE RESTRICT,
    CONSTRAINT fk_department_role_role FOREIGN KEY (role_id)
        REFERENCES `role` (id) ON DELETE CASCADE ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs COMMENT='部门可分配角色';

-- 存量数据迁移：原 role.department_id 转换为部门可分配角色关系。
-- 不合并跨部门同名角色：保留各自 role_id，避免改写 user_role/role_permission 的 HMAC 签名；
-- 新角色的名称唯一性由应用层写入前检查，迁移可在含同名角色的存量库上幂等执行。
INSERT INTO department_role (department_id, role_id)
SELECT department_id, id FROM `role`;

ALTER TABLE `role`
    DROP FOREIGN KEY fk_role_department,
    DROP INDEX uk_role_department_name,
    DROP COLUMN department_id,
    ADD KEY idx_role_name (name);
