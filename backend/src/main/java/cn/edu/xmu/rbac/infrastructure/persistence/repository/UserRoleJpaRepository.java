package cn.edu.xmu.rbac.infrastructure.persistence.repository;

import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/** Spring Data JPA 的用户角色仓储. */
public interface UserRoleJpaRepository extends JpaRepository<UserRoleEntity, UserRoleEntity.Key> {

  /**
   * 读取用户直接持有的角色关联，包含待校验的签名.
   *
   * @param userId 用户的唯一编号
   * @return 满足范围条件的用户角色关联
   */
  List<UserRoleEntity> findByIdUserId(Long userId);

  /**
   * 读取拥有该角色的用户编号.
   *
   * @param roleId 角色的唯一编号
   * @return 用户编号列表
   */
  @Query("select r.id.userId from UserRoleEntity r where r.id.roleId = :roleId")
  List<Long> userIds(Long roleId);

  /**
   * 按复合主键删除授权关联.
   *
   * @param key 标识关联记录的复合主键
   */
  @Modifying
  @Query("delete from UserRoleEntity link where link.id = :key")
  void remove(UserRoleEntity.Key key);

  /**
   * 回填时只更新关系签名，避免 Persistable 的恒新增语义触发重复插入.
   *
   * @param key 标识关联记录的复合主键
   * @param hmac 重新计算的关系签名
   */
  @Modifying
  @Query("update UserRoleEntity link set link.hmac = :hmac where link.id = :key")
  void updateHmac(@Param("key") UserRoleEntity.Key key, @Param("hmac") String hmac);
}
