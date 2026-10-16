package com.hify.system.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 新增用户入参。
 */
@Data
public class UserCreateRequest {

    @NotBlank(message = "登录名不能为空")
    @Size(min = 3, max = 32, message = "登录名长度 3~32 位")
    private String username;

    @NotBlank(message = "显示名不能为空")
    private String nickname;

    @NotNull(message = "角色不能为空")
    @Pattern(regexp = "ADMIN|MEMBER|VIEWER", message = "角色取值非法")
    private String role;

    @Email(message = "邮箱格式不正确")
    private String email;

    @NotBlank(message = "密码不能为空")
    @Size(min = 6, message = "密码至少 6 位")
    private String password;

    /** 是否启用（默认启用） */
    private Boolean enabled = true;
}
