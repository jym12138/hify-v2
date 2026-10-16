package com.hify.knowledge.dto.request;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import lombok.Data;

/**
 * 更新知识库入参（全量更新语义：未传的可选参数回落到表默认值）。
 *
 * <p>更换 {@code embeddingModelId} 会使已入库向量与新模型不同源，需要重新解析文档
 * （本轮仅记录告警日志，重嵌入流程留待后续）。</p>
 */
@Data
public class KnowledgeBaseUpdateRequest {

    /** 知识库名称 */
    @NotBlank(message = "知识库名称不能为空")
    @Size(max = 128, message = "知识库名称最长 128 字符")
    private String name;

    /** 描述 */
    @Size(max = 512, message = "描述最长 512 字符")
    private String description;

    /** 向量化模型（llm_model.id，须为 EMBEDDING 类型） */
    @NotNull(message = "向量化模型不能为空")
    private Long embeddingModelId;

    /** 分段目标 token 数（200~1000） */
    @Min(value = 200, message = "分段大小最小 200")
    @Max(value = 1000, message = "分段大小最大 1000")
    private Integer chunkSize;

    /** 重叠 token 数（0~300） */
    @Min(value = 0, message = "重叠大小不能为负")
    @Max(value = 300, message = "重叠大小最大 300")
    private Integer chunkOverlap;

    /** 检索返回块数（1~20） */
    @Min(value = 1, message = "topK 最小 1")
    @Max(value = 20, message = "topK 最大 20")
    private Integer topK;

    /** 相似度阈值（0~1） */
    @DecimalMin(value = "0", message = "阈值不能为负")
    @DecimalMax(value = "1", message = "阈值不能大于 1")
    private Double threshold;
}
