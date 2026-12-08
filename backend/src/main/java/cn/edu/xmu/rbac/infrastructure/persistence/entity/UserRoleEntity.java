package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import jakarta.persistence.Embeddable;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.Table;
import org.springframework.data.domain.Persistable;

/** 用户角色的持久化映射. */
@Entity
@Table(name = "user_role")
public class UserRoleEntity implements Persistable<UserRoleEntity.Key> {
  /**
   * 对应关联表的组合主键.
   *
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   */
  @Embeddable
  public record Key(Long userId, Long roleId) {}

  @EmbeddedId Key id;

  String hmac;

  /** 供 Hibernate 加载持久化实体. */
  protected UserRoleEntity() {}

  /**
   * 构造待插入的用户角色记录.
   *
   * @param userId 用户的唯一编号
   * @param roleId 角色的唯一编号
   * @param hmac 关系签名
   */
  public UserRoleEntity(Long userId, Long roleId, String hmac) {
    id = new Key(userId, roleId);
    this.hmac = hmac;
  }

  /**
   * 读取关系签名.
   *
   * @return 64 位小写十六进制签名
   */
  public String getHmac() {
    return hmac;
  }

  /**
   * 比较数据库签名与重算值.
   *
   * @param signer HMAC 签名器
   * @return 签名一致时为 true
   */
  public boolean hmacMatches(HmacSigner signer) {
    return signer.matches(signer.signUserRole(id.userId(), id.roleId()), hmac);
  }

  /**
   * 读取关联实体的复合主键.
   *
   * @return 关联记录的复合主键
   */
  @Override
  public Key getId() {
    return id;
  }

  /**
   * 告知 Spring Data JPA 此关联需要执行插入.
   *
   * @return 始终为 true，使新增关联执行数据库插入
   */
  @Override
  public boolean isNew() {
    return true;
  }
}
