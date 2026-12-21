package cn.edu.xmu.rbac.infrastructure.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.mysql.MySQLContainer;

/** 验证 V13 将 role.department_id 迁移为 department_role，且既有授权关系不变。 */
class DepartmentRoleMigrationTest {
  private static final MySQLContainer MYSQL =
      new MySQLContainer("mysql:8.4").withDatabaseName("rbac_migration_test");

  static {
    MYSQL.start();
  }

  @Test
  void migratesExistingRoleDepartmentAssignmentsWithoutChangingGrants() throws Exception {
    Flyway.configure()
        .dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
        .locations("classpath:db/migration")
        .target("12")
        .load()
        .migrate();
    try (Connection connection =
            DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Statement sql = connection.createStatement()) {
      sql.execute("insert into department(name) values ('root'), ('child')");
      sql.execute(
          "insert into app_user(username, name, phone, department_id) "
              + "select 'u1', '用户', '13800000000', id from department where name='root'");
      sql.execute(
          "insert into `role`(name, department_id) "
              + "select 'shared', id from department where name='root'");
      sql.execute(
          "insert into `role`(name, department_id) "
              + "select 'shared', id from department where name='child'");
      sql.execute("insert into business_system(system_key, name) values ('sys', '系统')");
      sql.execute(
          "insert into permission(system_id, code, name) "
              + "select id, 'login', '登录' from business_system where system_key='sys'");
      sql.execute(
          "insert into user_role(user_id, role_id) "
              + "select u.id, r.id from app_user u join `role` r on r.name='shared' "
              + "where u.username='u1' order by r.id limit 1");
      sql.execute(
          "insert into role_permission(role_id, permission_id) "
              + "select r.id, p.id from `role` r join permission p on p.code='login' "
              + "where r.name='shared' order by r.id limit 1");
    }
    Flyway.configure()
        .dataSource(MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword())
        .locations("classpath:db/migration")
        .load()
        .migrate();
    try (Connection connection =
            DriverManager.getConnection(
                MYSQL.getJdbcUrl(), MYSQL.getUsername(), MYSQL.getPassword());
        Statement sql = connection.createStatement()) {
      try (ResultSet rows =
          sql.executeQuery(
              "select d.name, r.name from department_role dr "
                  + "join department d on d.id = dr.department_id "
                  + "join `role` r on r.id = dr.role_id order by d.name, r.name")) {
        rows.next();
        assertEquals("child", rows.getString(1));
        assertEquals("shared", rows.getString(2));
        rows.next();
        assertEquals("root", rows.getString(1));
        assertEquals("shared", rows.getString(2));
        assertFalse(rows.next());
      }
      try (ResultSet rows =
          sql.executeQuery(
              "select (select count(*) from `role`),"
                  + " (select count(distinct role_id) from department_role)")) {
        rows.next();
        assertEquals(2L, rows.getLong(1));
        assertEquals(2L, rows.getLong(2));
      }
      try (ResultSet rows =
          sql.executeQuery(
              "select (select count(*) from user_role),"
                  + " (select count(*) from role_permission),"
                  + " (select count(*) from information_schema.columns"
                  + " where table_schema = database() and table_name='role'"
                  + " and column_name='department_id')")) {
        rows.next();
        assertEquals(1L, rows.getLong(1));
        assertEquals(1L, rows.getLong(2));
        assertEquals(0L, rows.getLong(3));
      }
    }
  }
}
