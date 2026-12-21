package cn.edu.xmu.rbac.infrastructure.crypto;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserCryptoEntity;
import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;

@SpringBootTest(
    useMainMethod = SpringBootTest.UseMainMethod.ALWAYS,
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
class CryptoBackfillTest extends ContractFixture {
  @Test
  @DisplayName("启动回填加密演示用户且重复执行不重新加密")
  void backfillsDemoUsersAndIsIdempotent() {
    UserCryptoEntity before = rawUsers.findByUsername("admin").orElseThrow();
    assertTrue(cipher.isEncrypted(before.getName()));
    assertTrue(cipher.isEncrypted(before.getPhone()));
    assertTrue(before.getPasswordHash().startsWith("$2"));
    assertNotEquals("13800000000", before.getPasswordHash());
    assertEquals(64, before.getUserHmac().length());
    String name = before.getName();
    String phone = before.getPhone();

    backfill.run();

    String hash = before.getPasswordHash();
    UserCryptoEntity after = rawUsers.findByUsername("admin").orElseThrow();
    assertEquals(name, after.getName());
    assertEquals(phone, after.getPhone());
    assertEquals(hash, after.getPasswordHash());
    assertEquals("演示管理员", cipher.decrypt(name));
    assertEquals("13800000000", cipher.decrypt(phone));
    assertEquals(
        signer.signUser(
            after.getId(),
            after.getUsername(),
            "演示管理员",
            "13800000000",
            after.getDepartmentId(),
            after.getPasswordHash()),
        after.getUserHmac());
  }

  @Test
  @DisplayName("回填新插入的明文用户和空密码哈希")
  void backfillsNewlyInsertedRowsWithBlankHash() {
    raw(
        """
        insert into app_user(username, name, phone, department_id, password_hash)
        select 'late', '迟到用户', '13900000000', department_id, ''
        from app_user where username = 'admin';
        """);

    backfill.run();

    UserCryptoEntity late = rawUsers.findByUsername("late").orElseThrow();
    assertTrue(cipher.isEncrypted(late.getName()));
    assertTrue(cipher.isEncrypted(late.getPhone()));
    assertTrue(late.getPasswordHash().startsWith("$2"));
    assertEquals(64, late.getUserHmac().length());
    assertEquals("迟到用户", store.userByUsername("late").name());
    assertEquals("13900000000", cipher.decrypt(late.getPhone()));
  }

  @Test
  @DisplayName("超过五百行时按批次继续回填")
  void backfillsMoreThanOneBatch() {
    long department = store.userByUsername("admin").departmentId();
    StringBuilder sql =
        new StringBuilder("insert into app_user(username, name, phone, department_id) values ");
    for (int index = 1; index <= 501; index++) {
      if (index > 1) {
        sql.append(',');
      }
      sql.append("('batch-")
          .append(String.format("%04d", index))
          .append("','批量用户 ")
          .append(index)
          .append("','")
          .append(19900000000L + index)
          .append("',")
          .append(department)
          .append(')');
    }
    raw(sql.toString());

    backfill.run();

    long filled =
        rawUsers.findAll().stream()
            .filter(user -> user.getUsername().startsWith("batch-"))
            .filter(user -> user.getPasswordHash() != null)
            .count();
    assertEquals(501, filled);
  }

  @Test
  @DisplayName("回填只补缺失的关系签名")
  void backfillsOnlyMissingRelationSignatures() {
    long user = userId("admin");
    long role = roleId("admin");
    long blankPermission = permissionId("rbac", "role.manage");
    raw("update user_role set hmac = '' where user_id = " + user + " and role_id = " + role);
    raw(
        "update role_permission set hmac = '' where role_id = "
            + role
            + " and permission_id = "
            + blankPermission);

    backfill.run();

    String userRoleHmac =
        entities
            .createQuery(
                "select link.hmac from UserRoleEntity link "
                    + "where link.id.userId = :user and link.id.roleId = :role",
                String.class)
            .setParameter("user", user)
            .setParameter("role", role)
            .getSingleResult();
    assertEquals(signer.signUserRole(user, role), userRoleHmac);
    String blankHmac =
        entities
            .createQuery(
                "select link.hmac from RolePermissionEntity link "
                    + "where link.id.roleId = :role and link.id.permissionId = :permission",
                String.class)
            .setParameter("role", role)
            .setParameter("permission", blankPermission)
            .getSingleResult();
    assertEquals(signer.signRolePermission(role, blankPermission), blankHmac);
  }

  @Test
  @DisplayName("预计算密文和密码哈希只补签名，不重新加密")
  void backfillsPrecomputedCiphertextWithoutReencrypting() {
    long department = store.userByUsername("admin").departmentId();
    String name = cipher.encrypt("预加密用户");
    String phone = cipher.encrypt("13700000000");
    String hash = "$2a$04$" + "a".repeat(53);
    raw(
        "insert into app_user(username, name, phone, department_id, password_hash) values "
            + "('precomputed', '"
            + name
            + "', '"
            + phone
            + "', "
            + department
            + ", '"
            + hash
            + "')");

    backfill.run();

    UserCryptoEntity user = rawUsers.findByUsername("precomputed").orElseThrow();
    assertEquals(name, user.getName());
    assertEquals(phone, user.getPhone());
    assertEquals(
        signer.signUser(user.getId(), "precomputed", "预加密用户", "13700000000", department, hash),
        user.getUserHmac());
  }

  @Test
  @DisplayName("空白用户签名会被补齐")
  void backfillsBlankUserSignature() {
    raw("update app_user set user_hmac = '' where username = 'admin'");
    backfill.run();
    UserCryptoEntity user = rawUsers.findByUsername("admin").orElseThrow();
    assertEquals(
        signer.signUser(
            user.getId(),
            user.getUsername(),
            cipher.decrypt(user.getName()),
            cipher.decrypt(user.getPhone()),
            user.getDepartmentId(),
            user.getPasswordHash()),
        user.getUserHmac());
  }

  @Test
  @DisplayName("用户签名与重算值不一致时回填失败")
  void tamperedUserSignatureFailsStartup() {
    raw("update app_user set user_hmac = 'deadbeef' where username = 'admin'");
    assertThrows(DataIntegrityException.class, backfill::run);
  }

  @Test
  @DisplayName("关系签名与重算值不一致时回填失败")
  void tamperedRelationSignatureFailsStartup() {
    raw(
        "update user_role set hmac = 'deadbeef' where user_id = "
            + userId("admin")
            + " and role_id = "
            + roleId("admin"));
    assertThrows(DataIntegrityException.class, backfill::run);
  }

  @Test
  @DisplayName("角色权限签名与重算值不一致时回填失败")
  void tamperedRolePermissionSignatureFailsStartup() {
    raw(
        "update role_permission set hmac = 'deadbeef' where role_id = "
            + roleId("admin")
            + " and permission_id = "
            + permissionId("rbac", "role.manage"));
    assertThrows(DataIntegrityException.class, backfill::run);
  }

  @Test
  @DisplayName("密码哈希被改写后用户签名不一致，回填失败")
  void tamperedPasswordHashFailsStartup() {
    raw(
        "update app_user set password_hash = '$2a$10$"
            + "a".repeat(53)
            + "' where username = 'admin'");
    assertThrows(DataIntegrityException.class, backfill::run);
  }

  @Test
  @DisplayName("回填遇到损坏密文时启动失败且不写回")
  void malformedCiphertextFailsAndRollsBack() {
    raw("update app_user set name = 'v1:AAAA' where username = 'admin'");

    assertThrows(DataIntegrityException.class, backfill::run);

    assertEquals("v1:AAAA", rawUsers.findByUsername("admin").orElseThrow().getName());
  }
}
