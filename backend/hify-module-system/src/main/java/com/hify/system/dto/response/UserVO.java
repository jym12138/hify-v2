package com.hify.system.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * 用户出参（只读展示）。
 */
@Data
public class UserVO {

    private Long id;

    /** 登录名 */
    private String username;

    /** 显示名 */
    private String nickname;

    /** 角色：ADMIN / MEMBER / VIEWER */
    private String role;

    /** 邮箱（选填） */
    private String email;

    /** 是否启用（由 status 映射） */
    private Boolean enabled;

    /** 创建时间 */
    private LocalDateTime createdAt;
}
