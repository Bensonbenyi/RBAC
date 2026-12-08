-- 密码哈希、AES-GCM 密文和 HMAC 签名列；回填由应用启动时执行。
ALTER TABLE app_user
  ADD COLUMN password_hash VARCHAR(60) NULL COMMENT 'BCrypt 哈希，$2a/$2b/$2y 前缀' AFTER phone,
  ADD COLUMN user_hmac VARCHAR(64) NULL COMMENT '用户资料 HMAC-SHA256' AFTER password_hash;

ALTER TABLE user_role
  ADD COLUMN hmac VARCHAR(64) NULL COMMENT '用户角色关系 HMAC' AFTER role_id;

ALTER TABLE role_permission
  ADD COLUMN hmac VARCHAR(64) NULL COMMENT '角色权限关系 HMAC' AFTER permission_id;

ALTER TABLE app_user
  MODIFY COLUMN name VARCHAR(600) NOT NULL COMMENT 'AES-GCM 密文，v1: 前缀；容纳 100 个 4 字节字符',
  MODIFY COLUMN phone VARCHAR(512) NOT NULL COMMENT 'AES-GCM 密文，v1: 前缀';
