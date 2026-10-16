package com.hify.knowledge.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

/**
 * 文档分段实体（表 kb_segment，含 pgvector 向量列）。
 *
 * <p><b>刻意不声明 embedding 字段</b>：向量列无 Java 类型与 TypeHandler，读写一律走
 * {@code DocumentSegmentMapper} 的原生 SQL（{@code ?::vector}），这样 BaseMapper 的
 * insert / select 都不会误带出这个最大字段（db-standards：列表禁止 SELECT *）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("kb_segment")
public class DocumentSegment extends BaseEntity {

    /** 所属知识库（冗余自文档，便于按库过滤检索） */
    private Long kbId;

    /** 所属文档（kb_document.id） */
    private Long documentId;

    /** 块在文档中的序号（0 起，连续） */
    private Integer chunkIndex;

    /** 块内容（大字段：列表查询不带，详情/检索才取） */
    private String content;

    /** 标题路径（如 "报销制度/差旅费"，引用溯源定位） */
    private String titlePath;

    /** 块 token 数（TokenEstimator 粗估） */
    private Integer tokenCount;

    /** 块首字符在「清洗后全文」中的偏移（溯源定位） */
    private Integer charOffset;

    /** 向量文本形式 '[0.1,0.2,...]'，仅供自定义 XML 插入使用；不是表字段 */
    @TableField(exist = false)
    private String embeddingVector;

    /** 检索相似度（1 - 余弦距离），仅向量检索查询回填；不是表字段 */
    @TableField(exist = false)
    private Double score;
}
