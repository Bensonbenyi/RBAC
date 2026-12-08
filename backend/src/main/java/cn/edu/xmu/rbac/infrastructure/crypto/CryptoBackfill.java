package cn.edu.xmu.rbac.infrastructure.crypto;

import cn.edu.xmu.rbac.core.crypto.AesGcmCipher;
import cn.edu.xmu.rbac.core.crypto.DataIntegrityException;
import cn.edu.xmu.rbac.core.crypto.HmacSigner;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.RolePermissionEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserCryptoEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.entity.UserRoleEntity;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.RolePermissionJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserCryptoJpaRepository;
import cn.edu.xmu.rbac.infrastructure.persistence.repository.UserRoleJpaRepository;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.data.domain.Sort;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** 在 Web 服务器接受请求前分批加密历史数据并补齐签名. */
@Component
public class CryptoBackfill implements SmartLifecycle {
  static final int BATCH_SIZE = 500;

  private static final Logger log = LoggerFactory.getLogger(CryptoBackfill.class);
  private final UserCryptoJpaRepository users;
  private final UserRoleJpaRepository userRoles;
  private final RolePermissionJpaRepository rolePermissions;
  private final AesGcmCipher cipher;
  private final HmacSigner signer;
  private final PasswordEncoder passwords;
  private final TransactionTemplate transactions;
  private volatile boolean running;

  /**
   * 注入原始列仓储、加密原语和独立事务模板.
   *
   * @param users 原始用户列仓储
   * @param userRoles 用户角色关联仓储
   * @param rolePermissions 角色权限关联仓储
   * @param cipher AES-GCM 编解码器
   * @param signer HMAC 签名器
   * @param passwords 密码编码器
   * @param transactionManager 事务管理器
   */
  public CryptoBackfill(
      UserCryptoJpaRepository users,
      UserRoleJpaRepository userRoles,
      RolePermissionJpaRepository rolePermissions,
      AesGcmCipher cipher,
      HmacSigner signer,
      PasswordEncoder passwords,
      PlatformTransactionManager transactionManager) {
    this.users = users;
    this.userRoles = userRoles;
    this.rolePermissions = rolePermissions;
    this.cipher = cipher;
    this.signer = signer;
    this.passwords = passwords;
    this.transactions = new TransactionTemplate(transactionManager);
  }

  /** 按用户、用户角色、角色权限顺序执行幂等回填. */
  public void run() {
    int usersChanged = backfillUsers();
    int rolesChanged = backfillUserRoles();
    int permissionsChanged = backfillRolePermissions();
    log.info(
        "crypto backfill users={} user_roles={} role_permissions={}",
        usersChanged,
        rolesChanged,
        permissionsChanged);
  }

  /**
   * 明文姓名和电话加密，空密码哈希按当时手机号生成，缺失签名补齐，已有签名不一致则失败.
   *
   * @return 实际更新的用户行数
   */
  private int backfillUsers() {
    List<UserCryptoEntity> rows = users.findAll(Sort.by("id"));
    int[] changedRows = {0};
    batches(
        rows,
        batch ->
            transactions.executeWithoutResult(
                status -> {
                  List<UserCryptoEntity> dirty = new ArrayList<>();
                  for (UserCryptoEntity row : batch) {
                    if (backfillUser(row)) {
                      dirty.add(row);
                    }
                  }
                  if (!dirty.isEmpty()) {
                    users.saveAll(dirty);
                    changedRows[0] += dirty.size();
                  }
                }));
    return changedRows[0];
  }

  /**
   * 幂等处理单个用户：同一批使用解密后的手机号生成密码哈希，再写密文和签名.
   *
   * @param row 原始用户列
   * @return 有任何字段变化时为 true
   */
  private boolean backfillUser(UserCryptoEntity row) {
    String name = cipher.decrypt(row.getName());
    String phone = cipher.decrypt(row.getPhone());
    boolean changed = false;
    if (!cipher.isEncrypted(row.getName())) {
      row.setName(cipher.encrypt(name));
      changed = true;
    }
    if (!cipher.isEncrypted(row.getPhone())) {
      row.setPhone(cipher.encrypt(phone));
      changed = true;
    }
    if (row.getPasswordHash() == null || row.getPasswordHash().isBlank()) {
      row.setPasswordHash(passwords.encode(phone));
      changed = true;
    }
    String expected =
        signer.signUser(
            row.getId(),
            row.getUsername(),
            name,
            phone,
            row.getDepartmentId(),
            row.getPasswordHash());
    if (row.getUserHmac() == null || row.getUserHmac().isBlank()) {
      row.setUserHmac(expected);
      changed = true;
    } else if (!signer.matches(expected, row.getUserHmac())) {
      throw new DataIntegrityException("用户签名不一致");
    }
    return changed;
  }

  /**
   * 只为缺失的关系签名补签；已有签名不一致时终止启动，保留篡改证据.
   *
   * @return 实际更新的用户角色行数
   */
  private int backfillUserRoles() {
    List<UserRoleEntity> rows = userRoles.findAll(Sort.by("id.userId", "id.roleId"));
    int[] changedRows = {0};
    batches(
        rows,
        batch ->
            transactions.executeWithoutResult(
                status -> {
                  for (UserRoleEntity row : batch) {
                    String expected =
                        signer.signUserRole(row.getId().userId(), row.getId().roleId());
                    if (row.getHmac() == null || row.getHmac().isBlank()) {
                      userRoles.updateHmac(row.getId(), expected);
                      changedRows[0]++;
                    } else if (!signer.matches(expected, row.getHmac())) {
                      throw new DataIntegrityException("用户角色签名不一致");
                    }
                  }
                }));
    return changedRows[0];
  }

  /**
   * 只为缺失的角色权限签名补签；已有签名不一致时终止启动，保留篡改证据.
   *
   * @return 实际更新的角色权限行数
   */
  private int backfillRolePermissions() {
    List<RolePermissionEntity> rows =
        rolePermissions.findAll(Sort.by("id.roleId", "id.permissionId"));
    int[] changedRows = {0};
    batches(
        rows,
        batch ->
            transactions.executeWithoutResult(
                status -> {
                  for (RolePermissionEntity row : batch) {
                    String expected =
                        signer.signRolePermission(row.getId().roleId(), row.getId().permissionId());
                    if (row.getHmac() == null || row.getHmac().isBlank()) {
                      rolePermissions.updateHmac(row.getId(), expected);
                      changedRows[0]++;
                    } else if (!signer.matches(expected, row.getHmac())) {
                      throw new DataIntegrityException("角色权限签名不一致");
                    }
                  }
                }));
    return changedRows[0];
  }

  /**
   * 按固定大小切分，保持每批一个独立事务.
   *
   * @param <T> 行类型
   * @param rows 待处理行
   * @param consumer 每批的处理函数
   */
  private static <T> void batches(List<T> rows, Consumer<List<T>> consumer) {
    for (int start = 0; start < rows.size(); start += BATCH_SIZE) {
      consumer.accept(rows.subList(start, Math.min(start + BATCH_SIZE, rows.size())));
    }
  }

  /** 在应用启动阶段执行回填. */
  @Override
  public void start() {
    run();
    running = true;
  }

  /** 标记生命周期已停止. */
  @Override
  public void stop() {
    running = false;
  }

  /**
   * 读取生命周期状态.
   *
   * @return 已启动时为 true
   */
  @Override
  public boolean isRunning() {
    return running;
  }

  /**
   * 早于 Web 服务器启动，确保请求到达前完成回填.
   *
   * @return 最低生命周期阶段
   */
  @Override
  public int getPhase() {
    return Integer.MIN_VALUE;
  }
}
