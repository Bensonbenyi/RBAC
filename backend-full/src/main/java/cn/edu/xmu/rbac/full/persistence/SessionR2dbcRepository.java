package cn.edu.xmu.rbac.full.persistence;

import cn.edu.xmu.rbac.full.persistence.Rows.SessionRow;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.stereotype.Repository;
import reactor.core.publisher.Mono;

/** 技术登录会话的 R2DBC 读写；撤销和过期使用数据库时钟比较. */
@Repository
public class SessionR2dbcRepository {
  private final DatabaseClient db;

  /**
   * 注入响应式数据库客户端.
   *
   * @param db R2DBC 查询入口
   */
  public SessionR2dbcRepository(DatabaseClient db) {
    this.db = db;
  }

  /**
   * 保存签发令牌对应的登录会话.
   *
   * @param id 会话标识
   * @param userId 用户编号
   * @param lifetimeSeconds 会话有效秒数
   * @return 写入完成信号
   */
  public Mono<Void> save(String id, Long userId, long lifetimeSeconds) {
    return db.sql(
            "INSERT INTO login_session(id, user_id, expires_at)"
                + " VALUES (:id, :userId, DATE_ADD(CURRENT_TIMESTAMP(6),"
                + " INTERVAL :seconds SECOND))")
        .bind("id", id)
        .bind("userId", userId)
        .bind("seconds", lifetimeSeconds)
        .then();
  }

  /**
   * 按令牌标识查询会话及撤销、过期状态.
   *
   * @param id 会话标识
   * @return 会话状态；不存在时为空
   */
  public Mono<SessionRow> findCheck(String id) {
    return db.sql(
            "SELECT id, user_id, (revoked_at IS NOT NULL) AS revoked,"
                + " (expires_at <= CURRENT_TIMESTAMP(6)) AS expired"
                + " FROM login_session WHERE id = :id")
        .bind("id", id)
        .map(Rows.sessionMapper())
        .one();
  }

  /**
   * 标记会话撤销时间.
   *
   * @param id 会话标识
   * @return 更新完成信号
   */
  public Mono<Void> revoke(String id) {
    return db.sql(
            "UPDATE login_session SET revoked_at = CURRENT_TIMESTAMP(6)"
                + " WHERE id = :id AND revoked_at IS NULL")
        .bind("id", id)
        .then();
  }

  /**
   * 撤销用户除指定会话外的全部未撤销会话.
   *
   * @param userId 用户编号
   * @param exceptId 需要保留的当前会话标识
   * @return 更新完成信号
   */
  public Mono<Void> revokeAllForUser(Long userId, String exceptId) {
    return db.sql(
            "UPDATE login_session SET revoked_at = CURRENT_TIMESTAMP(6)"
                + " WHERE user_id = :userId AND id <> :exceptId AND revoked_at IS NULL")
        .bind("userId", userId)
        .bind("exceptId", exceptId)
        .then();
  }
}
