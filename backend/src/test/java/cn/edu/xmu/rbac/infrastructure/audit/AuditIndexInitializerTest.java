package cn.edu.xmu.rbac.infrastructure.audit;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.index.IndexDefinition;
import org.springframework.data.mongodb.core.index.IndexOperations;

class AuditIndexInitializerTest {
  private final MongoTemplate mongo = mock(MongoTemplate.class);
  private final IndexOperations indexes = mock(IndexOperations.class);
  private final ScheduledExecutorService retries = mock(ScheduledExecutorService.class);
  private final AuditIndexInitializer initializer = new AuditIndexInitializer(mongo, retries);

  @Test
  void createsThreeIndexesOnlyOnce() {
    when(mongo.indexOps(AuditLogDocument.class)).thenReturn(indexes);

    initializer.attempt();
    initializer.attempt();

    verify(indexes, times(4)).ensureIndex(any(IndexDefinition.class));
    verify(retries, times(0)).schedule(any(Runnable.class), anyLong(), any(TimeUnit.class));
  }

  @Test
  void schedulesRetryWhenMongoIsUnavailableAndShutsDown() {
    when(mongo.indexOps(AuditLogDocument.class)).thenReturn(indexes);
    doThrow(new IllegalStateException("down"))
        .when(indexes)
        .ensureIndex(any(IndexDefinition.class));

    initializer.attempt();

    verify(indexes).ensureIndex(any(IndexDefinition.class));
    verify(retries).schedule(any(Runnable.class), anyLong(), any(TimeUnit.class));

    initializer.shutdown();
    verify(retries).shutdownNow();
  }
}
