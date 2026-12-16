-- 4.0.0 回填验证：执行后六项计数均应为 0。
SELECT COUNT(*) AS missing_password_hash FROM app_user WHERE password_hash IS NULL;
SELECT COUNT(*) AS plaintext_profile FROM app_user WHERE name NOT LIKE 'v1:%' OR phone NOT LIKE 'v1:%';
SELECT COUNT(*) AS missing_user_hmac FROM app_user WHERE user_hmac IS NULL;
SELECT COUNT(*) AS missing_user_role_hmac FROM user_role WHERE hmac IS NULL;
SELECT COUNT(*) AS missing_role_permission_hmac FROM role_permission WHERE hmac IS NULL;

-- 约束行按应用层规则核对类型、作用域与参数结构；
-- MySQL 的 JSON 列已由 CHECK 保证合法 JSON，这里继续检查业务含义。
SELECT COUNT(*) AS invalid_constraint_rows
FROM rbac_constraint
WHERE constraint_type NOT IN ('CARDINALITY', 'MUTUAL_EXCLUSION', 'COEXISTENCE')
   OR relation_type NOT IN ('USER_ROLE', 'ROLE_PERMISSION')
   OR scope_type NOT IN ('GLOBAL', 'DEPARTMENT', 'SYSTEM')
   OR (scope_type = 'GLOBAL' AND scope_ref IS NOT NULL)
   OR (scope_type <> 'GLOBAL' AND (scope_ref IS NULL OR scope_ref <= 0))
   OR (scope_type = 'SYSTEM' AND relation_type <> 'ROLE_PERMISSION')
   OR (constraint_type = 'CARDINALITY' AND NOT (
        JSON_CONTAINS_PATH(parameters, 'all', '$.measure', '$.max')
        AND JSON_TYPE(JSON_EXTRACT(parameters, '$.measure')) = 'STRING'
        AND JSON_UNQUOTE(JSON_EXTRACT(parameters, '$.measure')) IN
            ('ROLES_PER_USER', 'USERS_PER_ROLE', 'PERMISSIONS_PER_ROLE', 'ROLES_PER_PERMISSION')
        AND (
            (relation_type = 'USER_ROLE' AND JSON_UNQUOTE(JSON_EXTRACT(parameters, '$.measure')) IN
                ('ROLES_PER_USER', 'USERS_PER_ROLE'))
            OR (relation_type = 'ROLE_PERMISSION' AND JSON_UNQUOTE(JSON_EXTRACT(parameters, '$.measure')) IN
                ('PERMISSIONS_PER_ROLE', 'ROLES_PER_PERMISSION'))
        )
        AND JSON_TYPE(JSON_EXTRACT(parameters, '$.max')) IN ('INTEGER', 'UNSIGNED INTEGER')
        AND JSON_EXTRACT(parameters, '$.max') BETWEEN 0 AND 1000000))
   OR (constraint_type = 'MUTUAL_EXCLUSION' AND NOT (
        JSON_CONTAINS_PATH(parameters, 'one', '$.memberIds')
        AND JSON_TYPE(JSON_EXTRACT(parameters, '$.memberIds')) = 'ARRAY'
        AND JSON_LENGTH(parameters, '$.memberIds') >= 2))
   OR (constraint_type = 'COEXISTENCE' AND NOT (
        JSON_CONTAINS_PATH(parameters, 'all', '$.ifMemberId', '$.requireMemberIds')
        AND JSON_TYPE(JSON_EXTRACT(parameters, '$.ifMemberId')) IN ('INTEGER', 'UNSIGNED INTEGER')
        AND JSON_EXTRACT(parameters, '$.ifMemberId') > 0
        AND JSON_TYPE(JSON_EXTRACT(parameters, '$.requireMemberIds')) = 'ARRAY'
        AND JSON_LENGTH(parameters, '$.requireMemberIds') >= 1));
