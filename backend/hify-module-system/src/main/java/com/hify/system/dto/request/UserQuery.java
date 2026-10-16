package com.hify.system.dto.request;

import lombok.Data;

/**
 * 用户分页查询入参。
 *
 * <p>由 controller 以 query 参数绑定（GET /api/v1/system/users?page&pageSize&keyword&role）。</p>
 */
@Data
public class UserQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，上限 100 由分页插件 maxLimit 兜底） */
    private Integer pageSize = 20;

    /** 关键字（模糊匹配用户名 / 显示名） */
    private String keyword;

    /** 角色过滤：ADMIN / MEMBER / VIEWER */
    private String role;
}
