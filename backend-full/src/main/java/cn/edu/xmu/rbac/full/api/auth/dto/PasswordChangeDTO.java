package cn.edu.xmu.rbac.full.api.auth.dto;

import jakarta.validation.constraints.Size;

/**
 * 修改密码请求.
 *
 * @param currentPassword 当前密码
 * @param newPassword 新密码，8 至 72 个 UTF-8 字节
 */
public record PasswordChangeDTO(
    @Size(max = 256) String currentPassword, @Size(max = 256) String newPassword) {}
