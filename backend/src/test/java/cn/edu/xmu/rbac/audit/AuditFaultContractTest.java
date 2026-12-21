package cn.edu.xmu.rbac.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.infrastructure.audit.MongoAuditRecorder;
import cn.edu.xmu.rbac.service.port.AuditRecorder;
import cn.edu.xmu.rbac.service.port.AuditUnavailableException;
import cn.edu.xmu.rbac.shared.ContractFixture;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
@Import(AuditFaultContractTest.FailingAuditConfiguration.class)
class AuditFaultContractTest extends ContractFixture {
  private static volatile boolean failing;

  @Override
  @BeforeEach
  protected void seed() {
    failing = false;
    super.seed();
  }

  @Test
  @DisplayName("审计不可用时角色分配返回 503 且 MySQL 无关联")
  void auditOutageRollsBackRoleAssignment() {
    var role = expect(201, "POST", "/api/roles", "{\"name\":\"审计故障角色\"}", token);
    long roleId = role.get("id").asLong();
    long viewer = userId("viewer");

    failing = true;
    expect(503, "POST", "/api/users/" + viewer + "/roles", "{\"roleId\":" + roleId + "}", token);

    assertEquals(
        0,
        count(
            "select count(*) from user_role where user_id = "
                + viewer
                + " and role_id = "
                + roleId));
  }

  @Test
  @DisplayName("审计不可用时登录返回 503 且不产生新会话")
  void auditOutagePreventsTokenAndSession() {
    long before = count("select count(*) from login_session where user_id = " + userId("admin"));

    failing = true;
    expect(
        503,
        "POST",
        LOGIN,
        "{\"username\":\"admin\",\"password\":\"13800000000\",\"systems\":[\"rbac\"]}",
        null);

    assertEquals(
        before, count("select count(*) from login_session where user_id = " + userId("admin")));
  }

  private long count(String sql) {
    return new JdbcTemplate(dataSource).queryForObject(sql, Long.class);
  }

  @TestConfiguration
  static class FailingAuditConfiguration {
    @Bean
    @Primary
    AuditRecorder failingAuditRecorder(MongoAuditRecorder delegate) {
      return event -> {
        if (failing) {
          throw new AuditUnavailableException();
        }
        delegate.record(event);
      };
    }
  }
}
