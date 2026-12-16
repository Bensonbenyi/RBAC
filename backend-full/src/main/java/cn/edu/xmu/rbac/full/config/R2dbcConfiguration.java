package cn.edu.xmu.rbac.full.config;

import io.r2dbc.spi.ConnectionFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.r2dbc.core.DatabaseClient;
import org.springframework.transaction.ReactiveTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.reactive.TransactionalOperator;

/** R2DBC 客户端与事务配置，写事务使用 READ COMMITTED. */
@Configuration
public class R2dbcConfiguration {
  /**
   * 创建响应式数据库客户端.
   *
   * @param connectionFactory R2DBC 连接工厂
   * @return DatabaseClient 实例
   */
  @Bean
  DatabaseClient databaseClient(ConnectionFactory connectionFactory) {
    return DatabaseClient.create(connectionFactory);
  }

  /**
   * 创建 READ COMMITTED 事务操作器，保证提交后版本递增对应已提交数据.
   *
   * @param transactionManager 响应式事务管理器
   * @return 事务操作器
   */
  @Bean
  TransactionalOperator transactionalOperator(ReactiveTransactionManager transactionManager) {
    DefaultTransactionDefinition definition = new DefaultTransactionDefinition();
    definition.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    return TransactionalOperator.create(transactionManager, definition);
  }
}
