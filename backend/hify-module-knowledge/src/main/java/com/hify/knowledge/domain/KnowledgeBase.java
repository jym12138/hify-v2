package com.hify.knowledge.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 知识库实体（表 kb_knowledge_base）。
 *
 * <p>检索与分段参数挂在知识库维度（chunk_size / chunk_overlap / top_k / threshold），
 * 文档处理与检索时读取本行配置作为默认值。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kb_knowledge_base")
public class KnowledgeBase extends BaseEntity {

    /** 知识库名称 */
    private String name;

    /** 描述 */
    private String description;

    /** 向量化模型（llm_model.id 弱关联，须为 EMBEDDING 类型） */
    private Long embeddingModelId;

    /** 分段目标 token 数（默认 500，范围 200~1000） */
    private Integer chunkSize;

    /** 相邻分段重叠 token 数（默认 100，范围 0~300） */
    private Integer chunkOverlap;

    /** 检索返回块数（默认 5，范围 1~20） */
    private Integer topK;

    /** 检索相似度阈值（默认 0.5，范围 0~1） */
    private Double threshold;

    /** 状态：ENABLED / DISABLED */
    private String status;
}
