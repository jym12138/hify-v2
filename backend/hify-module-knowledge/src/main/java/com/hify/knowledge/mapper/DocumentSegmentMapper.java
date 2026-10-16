package com.hify.knowledge.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.knowledge.domain.DocumentSegment;
import org.apache.ibatis.annotations.Param;

import java.util.List;

/**
 * 分段 Mapper。
 *
 * <p>向量列的读写无法走 MyBatis-Plus（无 pgvector Java 类型与 TypeHandler），
 * 统一在本 Mapper 的原生 SQL 中完成：写入用 {@code #{vec}::vector}，检索用余弦距离
 * {@code embedding::halfvec(2048) <=> #{vec}::halfvec(2048)}（相似度 = 1 - 距离）。
 * 检索走 halfvec 表达式是为了命中 V7 建的表达式索引（vector 类型 HNSW 上限 2000 维）。</p>
 */
public interface DocumentSegmentMapper extends BaseMapper<DocumentSegment> {

    /**
     * 批量插入分段（含向量，一次 100 行多值 INSERT）。
     *
     * <p>自定义 XML 不走 MyBatis-Plus 的主键分配与公共字段自动填充，
     * 调用方必须显式赋好 id / createTime / updateTime / deleted。</p>
     */
    int insertBatchWithEmbedding(@Param("list") List<DocumentSegment> list);

    /** 物理删除某文档的全部分段（重新解析前清理，绕过逻辑删，避免表与 HNSW 索引膨胀） */
    int physicalDeleteByDocumentId(@Param("documentId") Long documentId);

    /** 物理删除某知识库的全部分段（删除知识库时清理派生数据） */
    int physicalDeleteByKbId(@Param("kbId") Long kbId);

    /**
     * 向量检索（余弦距离升序 = 相似度降序）。
     *
     * @param kbIds  知识库范围（非空）
     * @param vector 查询向量文本形式 '[0.1,0.2,...]'
     * @param limit  召回条数（调用方按 2 * topK 计算，上限 100）
     */
    List<DocumentSegment> selectByVector(@Param("kbIds") List<Long> kbIds,
                                         @Param("vector") String vector,
                                         @Param("limit") int limit);
}
