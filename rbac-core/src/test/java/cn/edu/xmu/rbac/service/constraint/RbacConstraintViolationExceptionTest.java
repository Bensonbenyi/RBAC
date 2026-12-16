package cn.edu.xmu.rbac.service.constraint;

import static org.junit.jupiter.api.Assertions.assertEquals;

import cn.edu.xmu.rbac.core.constraint.ConstraintViolation;
import java.util.Map;
import org.junit.jupiter.api.Test;

class RbacConstraintViolationExceptionTest {
  @Test
  void copiesViolationFieldsAndUsesConflictStatus() {
    var violation =
        new ConstraintViolation(7L, "key", "CARDINALITY", "违反约束：测试", Map.of("max", 1L));
    var error = RbacConstraintViolationException.from(violation);
    assertEquals(409, error.status());
    assertEquals("RBAC_CONSTRAINT_VIOLATION", error.code());
    assertEquals("key", error.constraintKey());
    assertEquals("CARDINALITY", error.constraintType());
    assertEquals("违反约束：测试", error.getMessage());
    assertEquals(Map.of("max", 1L), error.details());
  }
}
