package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.service.port.Data;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 用户账号的持久化映射. */
@Entity
@Table(name = "app_user")
public class UserEntity {
  @Id
  @GeneratedValue(strategy = GenerationType.IDENTITY)
  Long id;

  String username;

  @Convert(converter = AesStringConverter.class)
  String name;

  @Convert(converter = AesStringConverter.class)
  String phone;

  String passwordHash;
  String userHmac;
  Long departmentId;

  /** 供 Hibernate 加载持久化实体. */
  protected UserEntity() {}

  /**
   * 读取用户编号.
   *
   * @return 用户编号
   */
  public Long getId() {
    return id;
  }

  /**
   * 读取密码哈希.
   *
   * @return BCrypt 哈希，迁移回填前可能为 null
   */
  public String getPasswordHash() {
    return passwordHash;
  }

  /**
   * 更新密码哈希.
   *
   * @param passwordHash 新的 BCrypt 哈希
   */
  public void setPasswordHash(String passwordHash) {
    this.passwordHash = passwordHash;
  }

  /**
   * 按解密后的资料和密码哈希重算并比较用户签名.
   *
   * @param signer HMAC 签名器
   * @return 签名一致时为 true
   */
  public boolean hmacMatches(HmacSigner signer) {
    return signer.matches(
        signer.signUser(id, username, name, phone, departmentId, passwordHash), userHmac);
  }

  /**
   * 使用当前字段重算用户签名，供改密等写路径调用.
   *
   * @param signer HMAC 签名器
   */
  public void sign(HmacSigner signer) {
    userHmac = signer.signUser(id, username, name, phone, departmentId, passwordHash);
  }

  /**
   * 将实体转换为业务层使用的数据快照.
   *
   * @return 目标用户的数据
   */
  public Data.User toData() {
    return new Data.User(id, username, name, phone, departmentId);
  }
}
