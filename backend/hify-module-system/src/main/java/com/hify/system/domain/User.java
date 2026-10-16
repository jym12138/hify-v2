package com.hify.system.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 用户实体（表 sys_user）。
 *
 * <p>角色/状态存枚举 name() 字符串（见 code-organization §1.3 enums）；密码为 BCrypt 哈希。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_user")
public class User extends BaseEntity {

    /** 登录名（唯一） */
    private String username;

    /** 密码（BCrypt 哈希） */
    private String password;

    /** 显示名（姓名 / 昵称） */
    private String nickname;

    /** 角色（存枚举 name）：ADMIN / MEMBER / VIEWER */
    private String role;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;

    /** 邮箱（选填） */
    private String email;
}
