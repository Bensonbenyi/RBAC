package cn.edu.xmu.rbac.api.audit.vo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import cn.edu.xmu.rbac.service.port.AuditLogStore.Entry;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AuditVOsTest {
  @Test
  void convertsNullableIdsWithoutLosingText() {
    AuditVOs.AuditLogVO empty =
        AuditVOs.audit(
            new Entry(
                "id",
                Instant.parse("2026-12-08T00:00:00Z"),
                "LOGIN_FAILURE",
                "DENY",
                null,
                null,
                null,
                null,
                "login",
                "USER",
                "missing",
                "INVALID_CREDENTIALS",
                "request",
                null,
                null,
                null));
    assertNull(empty.actorId());
    assertNull(empty.actorDepartmentId());

    AuditVOs.AuditLogVO numeric =
        AuditVOs.audit(
            new Entry(
                "id",
                Instant.parse("2026-12-08T00:00:00Z"),
                "LOGIN_SUCCESS",
                "SUCCESS",
                1L,
                "admin",
                2L,
                "rbac",
                "login",
                "USER",
                "1",
                null,
                "request",
                "trace",
                "127.0.0.1",
                5L));
    assertEquals("1", numeric.actorId());
    assertEquals("2", numeric.actorDepartmentId());
  }
}
