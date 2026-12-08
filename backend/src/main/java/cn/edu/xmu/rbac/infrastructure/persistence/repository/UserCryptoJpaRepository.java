package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserCryptoEntity;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

/** 启动回填使用的原始用户列仓储，不经过 AES 转换器. */
public interface UserCryptoJpaRepository extends JpaRepository<UserCryptoEntity, Long> {
  /**
   * 按账号读取原始用户列.
   *
   * @param username 唯一登录账号
   * @return 存在时包含原始用户列的可选值
   */
  Optional<UserCryptoEntity> findByUsername(String username);
}
