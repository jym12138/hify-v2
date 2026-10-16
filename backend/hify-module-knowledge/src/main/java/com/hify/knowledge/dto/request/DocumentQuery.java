package com.hify.knowledge.dto.request;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

/**
 * 文档分页查询入参（知识库维度）。
 */
@Data
public class DocumentQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20，最大 100） */
    private Integer pageSize = 20;

    /** 所属知识库 id */
    @NotNull(message = "知识库 id 不能为空")
    private Long kbId;

    /** 文档名模糊搜索 */
    private String keyword;

    /** 解析状态：PENDING / PROCESSING / SUCCESS / FAILED */
    private String status;
}
