package com.hify.llm.dto.request;

import lombok.Data;

/**
 * 模型提供商分页查询入参。
 */
@Data
public class ProviderQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，上限 100 由分页插件 maxLimit 兜底） */
    private Integer pageSize = 20;

    /** 关键字（模糊匹配名称） */
    private String keyword;

    /** 状态过滤：ENABLED / DISABLED */
    private String status;
}
