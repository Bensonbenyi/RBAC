package cn.edu.xmu.rbac.service.auth;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import org.junit.jupiter.api.Test;

/** 验证 API 全局权限码筛选：剔除界面权限码、去重并升序. */
class OperationPermissionsTest {
  @Test
  void filtersUiCodesAndSortsForCourse() {
    List<String> api =
        OperationPermissions.apiCodes(
            "course-project-management", List.of("MCOR", "CR", "TC", "MCO"));
    assertEquals(List.of("CR", "TC"), api);
  }

  @Test
  void filtersPlatformUiCodesForRbac() {
    List<String> api =
        OperationPermissions.apiCodes(
            "rbac", List.of("ui.users", "ui.roles", "user.view", "role.manage"));
    assertEquals(List.of("role.manage", "user.view"), api);
  }

  @Test
  void deduplicatesAndKeepsNonUiCodes() {
    assertEquals(
        List.of("CR", "TC"),
        OperationPermissions.apiCodes("course-project-management", List.of("CR", "CR", "TC")));
  }

  @Test
  void returnsEmptyForEmptyPermissions() {
    assertEquals(List.of(), OperationPermissions.apiCodes("rbac", List.of()));
  }
}
