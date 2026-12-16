package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.full.persistence.Rows.DirectoryUserRow;
import cn.edu.xmu.rbac.full.persistence.Rows.UserRow;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;

/** 用户账号的 R2DBC 查询；姓名和电话保持密文，由上层验签后解密. */
@Repository
public class UserR2dbcRepository {
  private static final String COLUMNS =
      "id, username, name, phone, password_hash, user_hmac, department_id";

  private final DatabaseClient db;

  /**
   * 注入响应式数据库客户端.
   *
   * @param db R2DBC 查询入口
   */
  public UserR2dbcRepository(DatabaseClient db) {
    this.db = db;
  }

  /**
   * 按编号读取用户.
   *
   * @param id 用户编号
   * @return 用户行；不存在时为空
   */
  public Mono<UserRow> findById(Long id) {
    return db.sql("SELECT " + COLUMNS + " FROM app_user WHERE id = :id")
        .bind("id", id)
        .map(Rows.userMapper())
        .one();
  }

  /**
   * 按登录账号读取用户.
   *
   * @param username 唯一登录账号
   * @return 用户行；不存在时为空
   */
  public Mono<UserRow> findByUsername(String username) {
    return db.sql("SELECT " + COLUMNS + " FROM app_user WHERE username = :username")
        .bind("username", username)
        .map(Rows.userMapper())
        .one();
  }

  /**
   * 以排他行锁读取用户，把同一用户的并发关系写入串行化.
   *
   * @param id 用户编号
   * @return 用户行；不存在时为空
   */
  public Mono<UserRow> lockById(Long id) {
    return db.sql("SELECT " + COLUMNS + " FROM app_user WHERE id = :id FOR UPDATE")
        .bind("id", id)
        .map(Rows.userMapper())
        .one();
  }

  /**
   * 分页读取指定部门用户，按编号升序.
   *
   * @param departmentId 所属部门编号
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页用户行
   */
  public Flux<UserRow> pageByDepartment(Long departmentId, int limit, long offset) {
    return db.sql(
            "SELECT "
                + COLUMNS
                + " FROM app_user WHERE department_id = :departmentId"
                + " ORDER BY id LIMIT :limit OFFSET :offset")
        .bind("departmentId", departmentId)
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.userMapper())
        .all();
  }

  /**
   * 统计部门用户数量.
   *
   * @param departmentId 所属部门编号
   * @return 用户数量
   */
  public Mono<Long> countByDepartment(Long departmentId) {
    return db.sql("SELECT COUNT(*) AS total FROM app_user WHERE department_id = :departmentId")
        .bind("departmentId", departmentId)
        .map((row, meta) -> Rows.number(row, "total"))
        .one();
  }

  /**
   * 更新密码哈希和重算后的用户签名.
   *
   * @param id 用户编号
   * @param passwordHash 新的 BCrypt 哈希
   * @param userHmac 新的用户签名
   * @return 更新完成信号
   */
  public Mono<Void> updatePassword(Long id, String passwordHash, String userHmac) {
    return db.sql(
            "UPDATE app_user SET password_hash = :passwordHash, user_hmac = :userHmac WHERE id = :id")
        .bind("passwordHash", passwordHash)
        .bind("userHmac", userHmac)
        .bind("id", id)
        .then();
  }

  /**
   * 按账号关键词分页查询部门成员身份，姓名保持密文.
   *
   * @param departmentId 所属部门编号
   * @param keyword 账号关键词，空串匹配全部
   * @param limit 每页记录数
   * @param offset 跳过的记录数
   * @return 当前页身份行
   */
  public Flux<DirectoryUserRow> directoryUsers(
      Long departmentId, String keyword, int limit, long offset) {
    return db.sql(
            "SELECT u.id, u.username, u.name, u.phone, u.password_hash, u.user_hmac,"
                + " u.department_id, d.name AS department_name"
                + " FROM app_user u JOIN department d ON d.id = u.department_id"
                + " WHERE u.department_id = :departmentId"
                + " AND LOCATE(:keyword, u.username) > 0"
                + " ORDER BY u.id LIMIT :limit OFFSET :offset")
        .bind("departmentId", departmentId)
        .bind("keyword", keyword)
        .bind("limit", limit)
        .bind("offset", offset)
        .map(Rows.directoryUserMapper())
        .all();
  }

  /**
   * 统计部门成员身份数量.
   *
   * @param departmentId 所属部门编号
   * @param keyword 账号关键词，空串匹配全部
   * @return 用户数量
   */
  public Mono<Long> countDirectoryUsers(Long departmentId, String keyword) {
    return db.sql(
            "SELECT COUNT(*) AS total FROM app_user"
                + " WHERE department_id = :departmentId AND LOCATE(:keyword, username) > 0")
        .bind("departmentId", departmentId)
        .bind("keyword", keyword)
        .map((row, meta) -> Rows.number(row, "total"))
        .one();
  }
}
