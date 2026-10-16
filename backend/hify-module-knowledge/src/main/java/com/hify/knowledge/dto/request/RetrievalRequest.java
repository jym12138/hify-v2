package com.hify.knowledge.dto.request;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 检索入参（本轮用于验证；下一轮 chat 接入 RAG 时由 chat 侧直接调 RetrievalService）。
 *
 * <p>topK / threshold / perDocumentLimit 不传则用知识库配置的默认值。</p>
 */
@Data
public class RetrievalRequest {

    /** 检索问题 */
    @NotBlank(message = "检索内容不能为空")
    @Size(max = 2000, message = "检索内容最长 2000 字符")
    private String query;

    /** 检索范围（知识库 id 列表，非空） */
    @NotEmpty(message = "至少指定一个知识库")
    private List<Long> kbIds;

    /** 返回块数（1~20） */
    @Min(value = 1, message = "topK 最小 1")
    @Max(value = 20, message = "topK 最大 20")
    private Integer topK;

    /** 相似度阈值（0~1） */
    @Min(value = 0, message = "阈值不能为负")
    @Max(value = 1, message = "阈值不能大于 1")
    private Double threshold;

    /** 同一文档最多保留块数（默认 2，0 表示不去重） */
    @Min(value = 0, message = "同文档保留数不能为负")
    @Max(value = 20, message = "同文档保留数最大 20")
    private Integer perDocumentLimit;
}
