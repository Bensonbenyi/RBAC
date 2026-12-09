package cn.edu.xmu.rbac.api.support;

import cn.edu.xmu.rbac.infrastructure.crypto.CryptoBackfill;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** 仅在端到端测试启用，用于每次重建演示库后重新加密并补齐签名. */
@RestController
@RequestMapping("/test-support")
@ConditionalOnProperty(name = "app.test-support", havingValue = "true")
public class TestSupportController {
  private final CryptoBackfill backfill;

  /**
   * 注入幂等回填组件.
   *
   * @param backfill 加密、密码哈希和签名回填
   */
  public TestSupportController(CryptoBackfill backfill) {
    this.backfill = backfill;
  }

  /** 对当前数据库执行一次幂等回填. */
  @PostMapping("/backfill")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void backfill() {
    backfill.run();
  }
}
