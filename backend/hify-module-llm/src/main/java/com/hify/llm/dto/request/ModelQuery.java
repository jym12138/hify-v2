package com.hify.llm.dto.request;

import lombok.Data;

/**
 * 模型分页查询入参。
 */
@Data
public class ModelQuery {

    /** 页码（从 1 起，默认 1） */
    private Integer page = 1;

    /** 每页条数（默认 20） */
    private Integer pageSize = 20;

    /** 按提供商过滤（必传：模型管理从属提供商维度打开） */
    private Long providerId;

    /** 关键字（模糊匹配展示名 / 调用名） */
    private String keyword;

    /** 类型过滤：CHAT / EMBEDDING */
    private String modelType;

    /** 状态过滤：ENABLED / DISABLED */
    private String status;
}
