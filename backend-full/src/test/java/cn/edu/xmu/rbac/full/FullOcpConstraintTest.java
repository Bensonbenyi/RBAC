package cn.edu.xmu.rbac.full;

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
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import tools.jackson.databind.JsonNode;

/** 验证响应式后端按开闭原则扩展新约束类型时无需改动业务服务. */
class FullOcpConstraintTest extends FullTestBase {
  @TestConfiguration
  static class ExtraConstraintConfiguration {
    /**
     * 注册一个全新的 LIST_LIMIT 约束求值器.
     *
     * @return 列表上限约束实现
     */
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

    /**
     * 注册 LIST_LIMIT 约束的参数解析器，仅作为 Bean 提供.
     *
     * @return 列表上限参数解析器
     */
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
  @DisplayName("响应式后端新增约束类型无需改动业务服务")
  void newConstraintTypeWorksWithoutChangingBusinessServices() throws Exception {
    long user = createUser("full-ocp-user");
    long left =
        expect(201, "POST", "/api/roles", "{\"name\":\"扩展角色A\"}", token).path("id").asLong();
    long right =
        expect(201, "POST", "/api/roles", "{\"name\":\"扩展角色B\"}", token).path("id").asLong();
    expect(
        201,
        "POST",
        "/api/constraints",
        "{\"key\":\"list-limit\",\"name\":\"列表上限\",\"type\":\"LIST_LIMIT\","
            + "\"relationType\":\"USER_ROLE\",\"scopeType\":\"GLOBAL\",\"parameters\":{\"max\":1}}",
        token);
    expect(201, "POST", "/api/users/" + user + "/roles", "{\"roleId\":" + left + "}", token);
    JsonNode violation =
        expect(
            409,
            "POST",
            "/api/users/" + user + "/roles",
            "{\"roleId\":" + right + "}",
            token);
    assertEquals("LIST_LIMIT", violation.path("constraintType").asText());
    assertEquals("list-limit", violation.path("constraintKey").asText());
    assertEquals(1, violation.path("details").path("max").asInt());
  }
}
