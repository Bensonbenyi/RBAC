package cn.edu.xmu.rbac.constraint;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.core.constraint.ChangeKind;
import cn.edu.xmu.rbac.core.constraint.ConstraintContext;
import cn.edu.xmu.rbac.core.constraint.ConstraintDefinition;
import cn.edu.xmu.rbac.core.constraint.ConstraintParameterParser;
import cn.edu.xmu.rbac.core.constraint.ConstraintSupport;
import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import cn.edu.xmu.rbac.core.constraint.ProposedChange;
import cn.edu.xmu.rbac.core.constraint.RelationConstraint;
import cn.edu.xmu.rbac.core.constraint.RelationSnapshot;
import cn.edu.xmu.rbac.shared.ContractFixture;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "app.backend-strategy=structured")
class OcpConstraintTest extends ContractFixture {
  @TestConfiguration
  static class ExtraConstraintConfiguration {
    @Bean
    RelationConstraint listLimitConstraint() {
      return new RelationConstraint() {
        @Override
        public String type() {
          return "LIST_LIMIT";
        }

        @Override
        public void validateDefinition(ConstraintDefinition definition) {
          if (((Number) definition.parameters().get("max")).longValue() < 0) {
            throw new IllegalArgumentException("max");
          }
        }

        @Override
        public Optional<ConstraintViolation> check(
            ConstraintDefinition definition,
            RelationSnapshot snapshot,
            ProposedChange change,
            ConstraintContext context) {
          if (change.kind() == ChangeKind.REMOVE
              || snapshot.memberIds().contains(change.memberId())) {
            return Optional.empty();
          }
          long max = ((Number) definition.parameters().get("max")).longValue();
          if (snapshot.memberIds().size() + 1 <= max) {
            return Optional.empty();
          }
          return Optional.of(ConstraintSupport.violation(definition, Map.of("max", max)));
        }
      };
    }

    @Bean
    ConstraintParameterParser listLimitParser() {
      return new ConstraintParameterParser() {
        @Override
        public String type() {
          return "LIST_LIMIT";
        }

        @Override
        public Map<String, Object> parse(Map<String, Object> raw) {
          return Map.of("max", ((Number) raw.get("max")).longValue());
        }
      };
    }
  }

  @Test
  void newConstraintTypeWorksWithoutChangingBusinessServices() {
    long user = userId("viewer");
    long department = store.user(user).departmentId();
    long left = store.createRole(department, "扩展角色A").id();
    long right = store.createRole(department, "扩展角色B").id();
    expect(
        201,
        "POST",
        "/api/constraints",
        "{\"key\":\"list-limit\",\"name\":\"列表上限\",\"type\":\"LIST_LIMIT\","
            + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\",\"parameters\":{\"max\":3}}",
        token);
    expect(201, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + left + "}", token);
    var violation =
        expect(409, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + right + "}", token);
    assertEquals("LIST_LIMIT", violation.get("constraintType").asText());
    assertEquals("list-limit", violation.get("constraintKey").asText());
    assertEquals(3, violation.get("details").get("max").asInt());
  }
}
