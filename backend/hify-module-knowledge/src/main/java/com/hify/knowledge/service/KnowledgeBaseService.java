package com.hify.knowledge.service;

import com.hify.common.result.PageResult;
import com.hify.knowledge.dto.request.KnowledgeBaseCreateRequest;
import com.hify.knowledge.dto.request.KnowledgeBaseQuery;
import com.hify.knowledge.dto.request.KnowledgeBaseUpdateRequest;
import com.hify.knowledge.dto.response.KnowledgeBaseVO;

/**
 * 知识库管理业务。
 */
public interface KnowledgeBaseService {

    /** 分页查询 */
    PageResult<KnowledgeBaseVO> pageKnowledgeBases(KnowledgeBaseQuery query);

    /** 创建（校验向量化模型存在且为 EMBEDDING 类型） */
    KnowledgeBaseVO create(KnowledgeBaseCreateRequest request);

    /** 更新（全量更新语义） */
    KnowledgeBaseVO update(Long id, KnowledgeBaseUpdateRequest request);

    /** 详情 */
    KnowledgeBaseVO getDetail(Long id);

    /** 删除（逻辑删知识库与文档，物理删其下全部分段） */
    void delete(Long id);
}
