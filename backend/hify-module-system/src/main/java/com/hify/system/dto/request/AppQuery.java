package com.hify.system.dto.request;

import lombok.Data;

/**
 * 应用分页查询入参。
 */
@Data
public class AppQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20） */
    private Integer pageSize = 20;

    /** 关键字（模糊匹配名称 / 应用编码） */
    private String keyword;

    /** 状态过滤：ENABLED / DISABLED */
    private String status;
}
