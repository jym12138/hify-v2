package com.hify.knowledge.dto.request;

import lombok.Data;

/**
 * 知识库分页查询入参。
 */
@Data
public class KnowledgeBaseQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，最大 100） */
    private Integer pageSize = 20;

    /** 名称模糊搜索 */
    private String keyword;

    /** 状态：ENABLED / DISABLED */
    private String status;
}
