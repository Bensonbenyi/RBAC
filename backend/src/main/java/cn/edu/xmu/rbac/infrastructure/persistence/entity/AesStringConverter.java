package cn.edu.xmu.rbac.infrastructure.persistence.entity;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import jakarta.persistence.AttributeConverter;
import jakarta.persistence.Converter;
import org.springframework.stereotype.Component;

/** 仅用于姓名和电话的 AES-GCM JPA 转换器，由 Spring 注入密钥组件. */
@Converter
@Component
public class AesStringConverter implements AttributeConverter<String, String> {
  private final AesGcmCipher cipher;

  /**
   * 注入 AES-GCM 编解码器.
   *
   * @param cipher AES-GCM 编解码器
   */
  public AesStringConverter(AesGcmCipher cipher) {
    this.cipher = cipher;
  }

  /**
   * 写入数据库前加密.
   *
   * @param attribute 明文属性
   * @return v1: 前缀密文
   */
  @Override
  public String convertToDatabaseColumn(String attribute) {
    return cipher.encrypt(attribute);
  }

  /**
   * 读取实体时解密；历史明文原样返回.
   *
   * @param dbData 数据库存储值
   * @return 明文属性
   */
  @Override
  public String convertToEntityAttribute(String dbData) {
    return cipher.decrypt(dbData);
  }
}
