package cn.edu.xmu.rbac.api.shared.dto;

import cn.edu.xmu.clonefactory.CopyTo;
import cn.edu.xmu.rbac.service.port.Data;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import java.util.Map;

/** 输入字段白名单和 Controller 参数约束. */
public final class ManagementDTOs {
  /** 隐藏工具类构造入口. */
  private ManagementDTOs() {}

  /**
   * 新建或改名时提交的角色名称.
   *
   * @param name 角色名称
   */
  @CopyTo({Data.Name.class})
  public record NameDTO(@NotBlank @Size(max = 100) String name) {}

  /**
   * 为用户分配角色的请求.
   *
   * @param roleId 角色的唯一编号
   */
  public record AssignRoleDTO(@NotNull @Positive Long roleId) {}

  /**
   * 新建角色与权限的直接关联.
   *
   * @param permissionId 权限的唯一编号
   */
  public record GrantPermissionDTO(@NotNull @Positive Long permissionId) {}

  /**
   * 指定要继承的基础角色.
   *
   * @param juniorId 基础角色的唯一编号
   */
  public record InheritRoleDTO(@NotNull @Positive Long juniorId) {}

  /**
   * 新建约束定义的请求.
   *
   * @param key 稳定标识
   * @param name 展示名称
   * @param type 约束类型
   * @param relationType 关系类型
   * @param scopeType 作用域类型
   * @param scopeRef 部门或系统编号；GLOBAL 为 null
   * @param parameters 类型参数
   * @param enabled 是否参与求值；null 视为启用
   * @param description 说明
   */
  public record ConstraintDTO(
      @NotBlank @Size(max = 64) String key,
      @NotBlank @Size(max = 100) String name,
      @NotBlank @Size(max = 32) String type,
      @NotBlank @Size(max = 32) String relationType,
      @NotBlank @Size(max = 32) String scopeType,
      Long scopeRef,
      @NotNull Map<String, Object> parameters,
      Boolean enabled,
      @Size(max = 255) String description) {}

  /**
   * 修改约束定义的请求；null 字段保持原值.
   *
   * @param name 展示名称
   * @param parameters 类型参数
   * @param enabled 是否参与求值
   * @param description 说明
   */
  public record ConstraintPatchDTO(
      @Pattern(regexp = "(?s).*\\S.*") @Size(max = 100) String name,
      Map<String, Object> parameters,
      Boolean enabled,
      @Size(max = 255) String description) {}
}
