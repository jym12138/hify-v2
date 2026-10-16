package com.hify.system.dto.request;

import lombok.Data;

/**
 * API Key 分页查询入参。
 *
 * <p>由 controller 以 query 参数绑定（GET /api/v1/system/api-keys?page&pageSize&keyword&status）。</p>
 */
@Data
public class ApiKeyQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，上限 100 由分页插件 maxLimit 兜底） */
    private Integer pageSize = 20;

    /** 关键字（模糊匹配备注名） */
    private String keyword;

    /** 状态过滤：ENABLED / DISABLED */
    private String status;
}
