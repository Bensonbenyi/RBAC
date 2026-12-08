package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

/** 启动回填读取的原始用户列；不经过 AES 转换器，因此能看到 v1: 前缀. */
@Entity
@Table(name = "app_user")
public class UserCryptoEntity {
  @Id Long id;

  String username;
  String name;
  String phone;
  String passwordHash;
  String userHmac;
  Long departmentId;

  /** 供 Hibernate 加载持久化实体. */
  protected UserCryptoEntity() {}

  /**
   * 读取用户编号.
   *
   * @return 用户编号
   */
  public Long getId() {
    return id;
  }

  /**
   * 读取登录账号.
   *
   * @return 唯一登录账号
   */
  public String getUsername() {
    return username;
  }

  /**
   * 读取原始姓名列.
   *
   * @return 历史明文或 v1: 密文
   */
  public String getName() {
    return name;
  }

  /**
   * 更新姓名列.
   *
   * @param name v1: 密文
   */
  public void setName(String name) {
    this.name = name;
  }

  /**
   * 读取原始电话列.
   *
   * @return 历史明文或 v1: 密文
   */
  public String getPhone() {
    return phone;
  }

  /**
   * 更新电话列.
   *
   * @param phone v1: 密文
   */
  public void setPhone(String phone) {
    this.phone = phone;
  }

  /**
   * 读取密码哈希.
   *
   * @return BCrypt 哈希，回填前为 null
   */
  public String getPasswordHash() {
    return passwordHash;
  }

  /**
   * 更新密码哈希.
   *
   * @param passwordHash BCrypt 哈希
   */
  public void setPasswordHash(String passwordHash) {
    this.passwordHash = passwordHash;
  }

  /**
   * 读取用户签名.
   *
   * @return 64 位小写十六进制签名
   */
  public String getUserHmac() {
    return userHmac;
  }

  /**
   * 更新用户签名.
   *
   * @param userHmac 重新计算的用户签名
   */
  public void setUserHmac(String userHmac) {
    this.userHmac = userHmac;
  }

  /**
   * 读取所属部门编号.
   *
   * @return 所属部门编号
   */
  public Long getDepartmentId() {
    return departmentId;
  }
}
