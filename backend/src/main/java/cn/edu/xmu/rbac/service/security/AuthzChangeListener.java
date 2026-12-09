package cn.edu.xmu.rbac.service.security;

import cn.edu.xmu.rbac.service.port.AuthzChangedEvent;
import cn.edu.xmu.rbac.service.port.AuthzInvalidator;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/** DDD 应用服务发布的授权变化事件统一在提交后递增版本. */
@Component
public class AuthzChangeListener {
  private final AuthzInvalidator invalidator;

  /**
   * 注入与结构化策略共用的版本失效组件.
   *
   * @param invalidator 版本递增与熔断控制
   */
  public AuthzChangeListener(AuthzInvalidator invalidator) {
    this.invalidator = invalidator;
  }

  /**
   * 在发布事件的写事务提交后递增用户版本或目录版本.
   *
   * @param event 用户级或目录级授权变化
   */
  @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
  public void changed(AuthzChangedEvent event) {
    if (event.userId() == null) {
      invalidator.applyCatalog();
    } else {
      invalidator.applyUser(event.userId());
    }
  }
}
