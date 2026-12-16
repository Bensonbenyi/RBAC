package cn.edu.xmu.rbac.service.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class AccessCatalogTest {
  @Test
  void resolvesCourseAuthoritiesOperationsAndUnknownSystems() {
    assertEquals("TC", OperationPermissions.code("course-project-management", "TC"));
    assertEquals("login", OperationPermissions.code("course-project-management", "login"));
    assertEquals("login", OperationPermissions.code("course-project-management", "listTerms"));
    assertEquals("CC", OperationPermissions.code("course-project-management", "copyCourse"));
    assertNull(OperationPermissions.code("course-project-management", "unknown"));
    assertNull(OperationPermissions.code("other", "login"));
  }

  @Test
  void resolvesPlatformOperationCodes() {
    assertEquals("login", OperationPermissions.code("rbac", "logout"));
    assertEquals("user.view", OperationPermissions.code("rbac", "user.list"));
    assertEquals("role.manage", OperationPermissions.code("rbac", "role.create"));
    assertEquals("department.manage", OperationPermissions.code("rbac", "department.list"));
    assertEquals("permission.manage", OperationPermissions.code("rbac", "permission.list"));
    assertNull(OperationPermissions.code("rbac", "unknown"));
  }

  @Test
  void checksUiPermissionCatalogPerSystem() {
    assertTrue(UiPermissions.contains("rbac", "ui.users"));
    assertTrue(UiPermissions.contains("rbac", "ui.constraints"));
    assertTrue(UiPermissions.contains("rbac", "ui.audit"));
    assertFalse(UiPermissions.contains("rbac", "unknown"));
    assertTrue(UiPermissions.contains("course-project-management", "MCO"));
    assertFalse(UiPermissions.contains("course-project-management", "ui.users"));
    assertFalse(UiPermissions.contains("other", "ui.users"));
  }
}
