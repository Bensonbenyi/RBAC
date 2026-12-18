package cn.edu.xmu.rbac.service.auth;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** 将两个接入系统的 operationId 或 API 权限码解析为后端权限；未知操作拒绝. */
public final class OperationPermissions {
  /** 隐藏工具类构造入口. */
  private OperationPermissions() {}

  // 老师 AuthorityCodes.ALL_PERMISSIONS 中的课程 API 权限码，可直接作为参数查询。
  private static final Set<String> COURSE_AUTHORITIES =
      Set.of(
          "TC", "TE", "TD", "TCM", "CV", "CR", "CRS", "CE", "CD", "CC", "CTM", "TV", "TEC", "TEE",
          "TED", "AV", "UL");

  // 来自课程 OpenAPI 990cea2 + 24a4d7d 的全局操作许可。对象级规则由课程服务判断。
  private static final Map<String, String> COURSE =
      Map.ofEntries(
          Map.entry("clearCurrentTerm", "TCM"),
          Map.entry("copyCourse", "CC"),
          Map.entry("createTeacher", "TEC"),
          Map.entry("createTerm", "TC"),
          Map.entry("deleteCourse", "CD"),
          Map.entry("deleteTeacher", "TED"),
          Map.entry("deleteTerm", "TD"),
          Map.entry("getCourse", "CV"),
          Map.entry("listAdminCourses", "CV"),
          Map.entry("listAuditLogs", "AV"),
          Map.entry("listIdentityDepartmentUsers", "TEC"),
          Map.entry("listIdentityDepartments", "TEC"),
          Map.entry("listTeachers", "TV"),
          Map.entry("lookupIdentityUser", "TEC"),
          Map.entry("replaceCurrentTerm", "TCM"),
          Map.entry("resetCourseToApplication", "CRS"),
          Map.entry("reviewCourse", "CR"),
          Map.entry("setClassTeachers", "CTM"),
          Map.entry("setCourseLeaders", "CTM"),
          Map.entry("updateCourse", "CE"),
          Map.entry("updateTeacher", "TEE"),
          Map.entry("updateTerm", "TE"));

  private static final Set<String> COURSE_AUTHENTICATED =
      Set.of(
          "addStudent",
          "bookOralSlot",
          "cancelBooking",
          "cancelGroupJoinRequest",
          "checkIdentityPermission",
          "createClasses",
          "createCourse",
          "createGroupAsStudent",
          "createGroupAsTeacher",
          "createGroupJoinRequest",
          "createGroupOralRecord",
          "createMilestone",
          "createOralSlot",
          "createStudentOralRecord",
          "decideGroupJoinRequest",
          "deleteClass",
          "deleteClassGroupRule",
          "deleteMilestone",
          "deleteOralSlot",
          "dissolveGroup",
          "downloadFile",
          "exportClassGrades",
          "getApiAuthority",
          "getClassGrades",
          "getClassGroupRule",
          "getCourseGroupRule",
          "getCurrentUser",
          "getGroup",
          "getGroupSubmission",
          "getIdentityCurrentUser",
          "getMyGrades",
          "getMyMilestoneSubmission",
          "getSubmissionById",
          "importRoster",
          "leaveGroup",
          "listClassGroups",
          "listClassStudents",
          "listClasses",
          "listCourseGroups",
          "listGroupJoinRequests",
          "listMilestones",
          "listOralSlots",
          "listOralStatus",
          "listStudentCourses",
          "listSubmissions",
          "listTeacherCourses",
          "listTerms",
          "login",
          "logout",
          "removeGroupMemberAsLeader",
          "removeStudent",
          "reviewSubmission",
          "searchStudentCandidates",
          "setClassGroupRule",
          "submitCourseReview",
          "submitMaterials",
          "submitMyMaterials",
          "summarizeOralMemo",
          "transferGroupLeader",
          "updateClass",
          "updateCourseDescription",
          "updateCourseGroupRule",
          "updateGroup",
          "updateMilestone",
          "updateOralRecord");

  private static final Map<String, String> PLATFORM =
      Map.ofEntries(
          Map.entry("getIdentityCurrentUser", "login"),
          Map.entry("logout", "login"),
          Map.entry("checkIdentityPermission", "login"),
          Map.entry("getApiAuthority", "login"),
          Map.entry("lookupIdentityUser", "user.view"),
          Map.entry("listIdentityDepartments", "department.manage"),
          Map.entry("listIdentityDepartmentUsers", "user.view"),
          Map.entry("role.options", "user.role.assign"),
          Map.entry("permission.options", "role.manage"),
          Map.entry("user.list", "user.view"),
          Map.entry("user.roles", "user.role.assign"),
          Map.entry("user.assign", "user.role.assign"),
          Map.entry("user.revoke", "user.role.assign"),
          Map.entry("role.list", "role.manage"),
          Map.entry("role.create", "role.manage"),
          Map.entry("role.update", "role.manage"),
          Map.entry("role.delete", "role.manage"),
          Map.entry("role.permissions", "role.manage"),
          Map.entry("role.grant", "role.manage"),
          Map.entry("role.revoke", "role.manage"),
          Map.entry("role.inheritedRoles", "role.manage"),
          Map.entry("role.effectivePermissions", "role.manage"),
          Map.entry("role.inherit", "role.manage"),
          Map.entry("role.uninherit", "role.manage"),
          Map.entry("department.list", "department.manage"),
          Map.entry("system.list", "system.manage"),
          Map.entry("permission.list", "permission.manage"));

  /**
   * 按目标系统把 API 操作或权限码解析为授权码.
   *
   * @param system 目标系统的唯一标识
   * @param operation 调用方登记的 API 操作标识或课程 AuthorityCodes 权限码
   * @return 已登记的权限码，未知操作返回 null
   */
  public static String code(String system, String operation) {
    return switch (system) {
      case "course-project-management" ->
          COURSE_AUTHORITIES.contains(operation)
              ? operation
              : "login".equals(operation) || COURSE_AUTHENTICATED.contains(operation)
                  ? "login"
                  : COURSE.get(operation);
      case "rbac" -> PLATFORM.get(operation);
      default -> null;
    };
  }

  /**
   * 从用户在目标系统的有效权限码中筛出 API 全局权限码，剔除界面权限码后升序返回.
   *
   * @param system 目标系统的唯一标识
   * @param permissions 用户在目标系统的全部有效权限码
   * @return 去重升序的 API 全局权限码列表
   */
  public static List<String> apiCodes(String system, Collection<String> permissions) {
    return permissions.stream()
        .filter(code -> !UiPermissions.contains(system, code))
        .distinct()
        .sorted()
        .toList();
  }
}
