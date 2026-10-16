package com.hify.system.dto.request;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 编辑用户入参。登录名（username）不可修改，故本入参不含 username；
 * password 留空表示不修改密码。
 */
@Data
public class UserUpdateRequest {

    @NotBlank(message = "显示名不能为空")
    private String nickname;

    @NotNull(message = "角色不能为空")
    @Pattern(regexp = "ADMIN|MEMBER|VIEWER", message = "角色取值非法")
    private String role;

    @Email(message = "邮箱格式不正确")
    private String email;

    /** 是否启用 */
    private Boolean enabled = true;

    /** 新密码（留空则不修改） */
    @Size(min = 6, message = "密码至少 6 位")
    private String password;
}
