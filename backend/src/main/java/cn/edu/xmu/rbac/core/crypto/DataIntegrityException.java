package cn.edu.xmu.rbac.core.crypto;

/** 密文、签名或密钥版本校验失败；调用方不得降级为跳过校验. */
public class DataIntegrityException extends RuntimeException {
  private static final int MAX_CAUSE_DEPTH = 16;

  /**
   * 创建完整性异常.
   *
   * @param message 面向调用方的完整性说明
   */
  public DataIntegrityException(String message) {
    super(message);
  }

  /**
   * 创建带原始异常的完整性异常.
   *
   * @param message 面向调用方的完整性说明
   * @param cause 触发完整性失败的原始异常
   */
  public DataIntegrityException(String message, Throwable cause) {
    super(message, cause);
  }

  /**
   * 判断异常链中是否包含完整性异常，持久化层可能包装转换器异常.
   *
   * @param error 待检查的异常
   * @return 异常链中出现完整性异常时为 true
   */
  public static boolean isPresent(Throwable error) {
    Throwable current = error;
    for (int depth = 0; current != null && depth < MAX_CAUSE_DEPTH; depth++) {
      if (current instanceof DataIntegrityException) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }
}
