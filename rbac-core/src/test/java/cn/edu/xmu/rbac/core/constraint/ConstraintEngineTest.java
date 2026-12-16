package cn.edu.xmu.rbac.core.constraint;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cn.edu.xmu.rbac.service.constraint.CardinalityConstraint;
import cn.edu.xmu.rbac.service.constraint.CoexistenceConstraint;
import cn.edu.xmu.rbac.service.constraint.MutualExclusionConstraint;
import cn.edu.xmu.rbac.service.constraint.RbacConstraintViolationException;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ConstraintEngineTest {
  private static ConstraintDefinition definition(
      String type, String relation, String scope, Long scopeRef, Map<String, Object> parameters) {
    return new ConstraintDefinition(
        1L, "engine-key", "测试约束", type, relation, scope, scopeRef, parameters, true);
  }

  private static ConstraintDefinition cardinality(
      String relation, String scope, Long scopeRef, String measure, long max) {
    return definition(
        "CARDINALITY", relation, scope, scopeRef, Map.of("measure", measure, "max", max));
  }

  private static RelationSnapshot snapshot(
      Set<Long> members, Set<Long> counterpart, Map<Long, Long> systems) {
    return new RelationSnapshot("USER_ROLE", members, counterpart, systems);
  }

  @Test
  void parsesAndRejectsCardinalityParameters() {
    var parser = new CardinalityParameterParser();
    assertEquals("CARDINALITY", parser.type());
    assertEquals(
        Map.of("measure", "ROLES_PER_USER", "max", 3L),
        parser.parse(Map.of("measure", "ROLES_PER_USER", "max", 3)));
    assertEquals(
        Map.of("measure", "USERS_PER_ROLE", "max", 0L),
        parser.parse(Map.of("measure", "USERS_PER_ROLE", "max", 0)));
    assertField("parameters", parser, null);
    assertField("measure", parser, Map.of("measure", 1, "max", 1));
    assertField("measure", parser, Map.of("measure", "UNKNOWN", "max", 1));
    assertField("max", parser, Map.of("measure", "ROLES_PER_USER"));
    assertField("max", parser, Map.of("measure", "ROLES_PER_USER", "max", -1));
    assertField("max", parser, Map.of("measure", "ROLES_PER_USER", "max", 1_000_001));
    assertField("max", parser, Map.of("measure", "ROLES_PER_USER", "max", 1.5));
    assertField("max", parser, Map.of("measure", "ROLES_PER_USER", "max", "1"));
  }

  @Test
  void parsesAndRejectsMutualExclusionParameters() {
    var parser = new MutualExclusionParameterParser();
    assertEquals("MUTUAL_EXCLUSION", parser.type());
    assertEquals(
        Map.of("memberIds", List.of(10L, 11L)), parser.parse(Map.of("memberIds", List.of(10, 11))));
    assertField("parameters", parser, null);
    assertField("memberIds", parser, Map.of("memberIds", "x"));
    assertField("memberIds", parser, Map.of("memberIds", List.of(10)));
    assertField("memberIds", parser, Map.of("memberIds", List.of(10, 10)));
    assertField("memberIds", parser, Map.of("memberIds", List.of(10, 0)));
    assertField("memberIds", parser, Map.of("memberIds", List.of(10, 11.5)));
  }

  @Test
  void parsesAndRejectsCoexistenceParameters() {
    var parser = new CoexistenceParameterParser();
    assertEquals("COEXISTENCE", parser.type());
    assertEquals(
        Map.of("ifMemberId", 10L, "requireMemberIds", List.of(11L, 12L)),
        parser.parse(Map.of("ifMemberId", 10, "requireMemberIds", List.of(11, 12))));
    assertField("parameters", parser, null);
    assertField("ifMemberId", parser, Map.of("ifMemberId", 0, "requireMemberIds", List.of(11)));
    assertField(
        "requireMemberIds", parser, Map.of("ifMemberId", 10, "requireMemberIds", List.of()));
    assertField(
        "requireMemberIds", parser, Map.of("ifMemberId", 10, "requireMemberIds", List.of(10)));
    assertField(
        "requireMemberIds", parser, Map.of("ifMemberId", 10, "requireMemberIds", List.of(11, 11)));
  }

  @Test
  void validatesAndCountsEveryCardinalityMeasure() {
    var constraint = new CardinalityConstraint();
    assertEquals("CARDINALITY", constraint.type());
    constraint.validateDefinition(cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 1));
    constraint.validateDefinition(cardinality("USER_ROLE", "GLOBAL", null, "USERS_PER_ROLE", 1));
    constraint.validateDefinition(
        cardinality("ROLE_PERMISSION", "GLOBAL", null, "PERMISSIONS_PER_ROLE", 1));
    constraint.validateDefinition(
        cardinality("ROLE_PERMISSION", "SYSTEM", 2L, "ROLES_PER_PERMISSION", 1));
    assertField(
        "measure",
        def -> constraint.validateDefinition(def),
        cardinality("ROLE_PERMISSION", "GLOBAL", null, "ROLES_PER_USER", 1));
    assertField(
        "measure",
        def -> constraint.validateDefinition(def),
        cardinality("USER_ROLE", "GLOBAL", null, "PERMISSIONS_PER_ROLE", 1));
    assertField(
        "measure",
        def -> constraint.validateDefinition(def),
        definition(
            "CARDINALITY", "USER_ROLE", "GLOBAL", null, Map.of("measure", "OTHER", "max", 1)));
    assertField(
        "scopeType",
        def -> constraint.validateDefinition(def),
        cardinality("USER_ROLE", "SYSTEM", 2L, "USERS_PER_ROLE", 1));

    var empty = new ConstraintContext(7L, null);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 1),
        snapshot(Set.of(), Set.of(), Map.of()),
        add(1L, 10L),
        empty);
    assertViolation(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 1),
        snapshot(Set.of(10L), Set.of(), Map.of()),
        add(1L, 11L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 2),
        snapshot(Set.of(10L), Set.of(), Map.of()),
        add(1L, 11L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 1),
        snapshot(Set.of(10L), Set.of(), Map.of()),
        add(1L, 10L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 0),
        snapshot(Set.of(10L, 11L), Set.of(), Map.of()),
        remove(1L, 10L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 0),
        snapshot(Set.of(10L), Set.of(), Map.of()),
        remove(1L, 99L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 0),
        snapshot(Set.of(10L, 11L), Set.of(), Map.of()),
        add(1L, 10L),
        empty);
    var capped =
        assertViolation(
            constraint,
            cardinality("USER_ROLE", "GLOBAL", null, "ROLES_PER_USER", 0),
            snapshot(Set.of(), Set.of(), Map.of()),
            add(1L, 10L),
            empty);
    assertEquals(1L, ((Map<?, ?>) capped.details()).get("after"));
    var scoped =
        assertViolation(
            constraint,
            cardinality("ROLE_PERMISSION", "SYSTEM", 2L, "PERMISSIONS_PER_ROLE", 1),
            snapshot(Set.of(10L, 11L), Set.of(), Map.of(10L, 2L, 11L, 3L)),
            add(1L, 12L),
            new ConstraintContext(7L, 2L));
    assertEquals(1, ((Map<?, ?>) scoped.details()).get("current"));
    assertViolation(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "USERS_PER_ROLE", 1),
        snapshot(Set.of(), Set.of(1L), Map.of()),
        add(2L, 10L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "USERS_PER_ROLE", 1),
        snapshot(Set.of(), Set.of(2L), Map.of()),
        add(2L, 10L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "USERS_PER_ROLE", 0),
        snapshot(Set.of(), Set.of(2L), Map.of()),
        remove(2L, 10L),
        empty);
    assertEmpty(
        constraint,
        cardinality("USER_ROLE", "GLOBAL", null, "USERS_PER_ROLE", 0),
        snapshot(Set.of(), Set.of(), Map.of()),
        remove(2L, 10L),
        empty);
    assertViolation(
        constraint,
        cardinality("ROLE_PERMISSION", "GLOBAL", null, "ROLES_PER_PERMISSION", 0),
        snapshot(Set.of(), Set.of(1L), Map.of()),
        add(2L, 10L),
        empty);
  }

  @Test
  void rejectsMutexAddsOnlyWhenAnotherListedMemberExists() {
    var constraint = new MutualExclusionConstraint();
    assertEquals("MUTUAL_EXCLUSION", constraint.type());
    constraint.validateDefinition(
        definition("MUTUAL_EXCLUSION", "USER_ROLE", "GLOBAL", null, Map.of()));
    var def =
        definition(
            "MUTUAL_EXCLUSION",
            "USER_ROLE",
            "GLOBAL",
            null,
            Map.of("memberIds", List.of(10L, 11L)));
    var context = new ConstraintContext(7L, null);
    assertEmpty(
        constraint, def, snapshot(Set.of(10L, 11L), Set.of(), Map.of()), remove(1L, 10L), context);
    assertEmpty(
        constraint, def, snapshot(Set.of(10L, 11L), Set.of(), Map.of()), add(1L, 12L), context);
    var violation =
        assertViolation(
            constraint, def, snapshot(Set.of(10L, 11L), Set.of(), Map.of()), add(1L, 10L), context);
    assertEquals(11L, ((Map<?, ?>) violation.details()).get("existing"));
    assertEmpty(constraint, def, snapshot(Set.of(10L), Set.of(), Map.of()), add(1L, 10L), context);
    var scoped =
        definition(
            "MUTUAL_EXCLUSION",
            "ROLE_PERMISSION",
            "SYSTEM",
            2L,
            Map.of("memberIds", List.of(10L, 11L)));
    assertViolation(
        constraint,
        scoped,
        snapshot(Set.of(10L, 11L), Set.of(), Map.of(10L, 3L, 11L, 2L)),
        add(1L, 10L),
        new ConstraintContext(7L, 2L));
    assertEmpty(
        constraint,
        scoped,
        snapshot(Set.of(10L, 11L), Set.of(), Map.of(10L, 3L, 11L, 2L)),
        add(1L, 11L),
        new ConstraintContext(7L, 2L));
  }

  @Test
  void enforcesCoexistenceOnAddAndDependentRemoval() {
    var constraint = new CoexistenceConstraint();
    assertEquals("COEXISTENCE", constraint.type());
    constraint.validateDefinition(definition("COEXISTENCE", "USER_ROLE", "GLOBAL", null, Map.of()));
    var def =
        definition(
            "COEXISTENCE",
            "USER_ROLE",
            "GLOBAL",
            null,
            Map.of("ifMemberId", 10L, "requireMemberIds", List.of(11L, 12L)));
    var context = new ConstraintContext(7L, null);
    assertEmpty(constraint, def, snapshot(Set.of(), Set.of(), Map.of()), add(1L, 9L), context);
    assertEmpty(
        constraint, def, snapshot(Set.of(11L, 12L), Set.of(), Map.of()), add(1L, 10L), context);
    var missing =
        assertViolation(
            constraint, def, snapshot(Set.of(11L), Set.of(), Map.of()), add(1L, 10L), context);
    assertEquals(List.of(12L), ((Map<?, ?>) missing.details()).get("missing"));
    assertEmpty(
        constraint, def, snapshot(Set.of(10L), Set.of(), Map.of()), remove(1L, 10L), context);
    assertEmpty(constraint, def, snapshot(Set.of(), Set.of(), Map.of()), remove(1L, 9L), context);
    assertEmpty(
        constraint, def, snapshot(Set.of(11L), Set.of(), Map.of()), remove(1L, 11L), context);
    assertViolation(
        constraint, def, snapshot(Set.of(10L, 11L), Set.of(), Map.of()), remove(1L, 11L), context);
    var scoped =
        definition(
            "COEXISTENCE",
            "ROLE_PERMISSION",
            "SYSTEM",
            2L,
            Map.of("ifMemberId", 10L, "requireMemberIds", List.of(11L)));
    assertViolation(
        constraint,
        scoped,
        snapshot(Set.of(10L, 11L), Set.of(), Map.of(10L, 2L, 11L, 3L)),
        add(1L, 10L),
        new ConstraintContext(7L, 2L));
  }

  @Test
  void looksUpStrategiesAndParsersByType() {
    var cardinality = new CardinalityConstraint();
    var registry = new ConstraintRegistry(List.of(cardinality));
    assertEquals(cardinality, registry.require("CARDINALITY"));
    var unknown = assertThrows(UnknownConstraintTypeException.class, () -> registry.require("X"));
    assertEquals("X", unknown.type());
    assertEquals("未注册的约束类型：X", unknown.getMessage());

    var parser = new CardinalityParameterParser();
    var parsers = new ConstraintParameterRegistry(List.of(parser));
    assertEquals(parser, parsers.require("CARDINALITY"));
    assertThrows(UnknownConstraintTypeException.class, () -> parsers.require("X"));
  }

  @Test
  void validatesParameterUtilityEdges() {
    assertEquals(Map.of(), ConstraintParameters.requireObject(Map.of()));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.requireObject(null));
    assertEquals("值", ConstraintParameters.text(Map.of("field", "值"), "field"));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.text(Map.of(), "field"));
    assertThrows(
        ConstraintParameterException.class,
        () -> ConstraintParameters.text(Map.of("field", " "), "field"));
    assertEquals(3L, ConstraintParameters.integer(3, "field"));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.integer("3", "field"));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.integer(3.0, "field"));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.integer(3.0f, "field"));
    assertEquals(3L, ConstraintParameters.positiveId(3, "field"));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.positiveId(0, "field"));
    assertEquals(0L, ConstraintParameters.nonNegative(Map.of("f", 0), "f", 5));
    assertThrows(
        ConstraintParameterException.class,
        () -> ConstraintParameters.nonNegative(Map.of("f", -1), "f", 5));
    assertThrows(
        ConstraintParameterException.class,
        () -> ConstraintParameters.nonNegative(Map.of("f", 6), "f", 5));
    assertEquals(List.of(1L, 2L), ConstraintParameters.idList(List.of(1, 2), "f", 2));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.idList("x", "f", 1));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.idList(List.of(), "f", 1));
    assertThrows(
        ConstraintParameterException.class,
        () -> ConstraintParameters.idList(List.of(1, 1), "f", 1));
    assertThrows(
        ConstraintParameterException.class, () -> ConstraintParameters.idList(List.of(0), "f", 1));
  }

  @Test
  void filtersMembersAndBuildsViolation() {
    var scoped = definition("MUTUAL_EXCLUSION", "ROLE_PERMISSION", "SYSTEM", 2L, Map.of());
    var snapshot = snapshot(Set.of(1L, 2L), Set.of(), Map.of(1L, 2L, 2L, 3L));
    assertEquals(Set.of(1L), ConstraintSupport.visibleMembers(scoped, snapshot));
    var global = definition("MUTUAL_EXCLUSION", "USER_ROLE", "GLOBAL", null, Map.of());
    assertEquals(Set.of(1L, 2L), ConstraintSupport.visibleMembers(global, snapshot));
    var violation = ConstraintSupport.violation(global, Map.of("k", "v"));
    assertEquals("测试约束", violation.message().substring(5));
    assertFalse(violation.details().isEmpty());
  }

  private static ConstraintDefinition testDefinition(String scope, Long scopeRef) {
    return definition("RECORDING", "USER_ROLE", scope, scopeRef, Map.of());
  }

  private static ProposedChange add(Long subject, Long member) {
    return new ProposedChange(ChangeKind.ADD, subject, member);
  }

  private static ProposedChange remove(Long subject, Long member) {
    return new ProposedChange(ChangeKind.REMOVE, subject, member);
  }

  private static void assertEmpty(
      RelationConstraint constraint,
      ConstraintDefinition definition,
      RelationSnapshot snapshot,
      ProposedChange change,
      ConstraintContext context) {
    assertTrue(constraint.check(definition, snapshot, change, context).isEmpty());
  }

  private static ConstraintViolation assertViolation(
      RelationConstraint constraint,
      ConstraintDefinition definition,
      RelationSnapshot snapshot,
      ProposedChange change,
      ConstraintContext context) {
    var result = constraint.check(definition, snapshot, change, context);
    assertTrue(result.isPresent());
    return result.orElseThrow();
  }

  private static void assertField(
      String expected, ConstraintParameterParser parser, Map<String, Object> raw) {
    var error = assertThrows(ConstraintParameterException.class, () -> parser.parse(raw));
    assertEquals(expected, error.field());
  }

  private static void assertField(
      String expected,
      java.util.function.Consumer<ConstraintDefinition> action,
      ConstraintDefinition definition) {
    var error = assertThrows(ConstraintParameterException.class, () -> action.accept(definition));
    assertEquals(expected, error.field());
  }
}
