package com.hify.system.enums;

/**
 * 用户角色（单空间简单角色，不做复杂 RBAC）：管理员 / 成员 / 只读。
 *
 * <p>存库用 {@code name()} 字符串。</p>
 */
public enum UserRoleEnum {
    ADMIN, MEMBER, VIEWER;
}
