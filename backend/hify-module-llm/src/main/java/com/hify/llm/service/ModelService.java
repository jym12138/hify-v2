package com.hify.llm.service;

import com.hify.common.result.PageResult;
import com.hify.llm.dto.request.ModelCreateRequest;
import com.hify.llm.dto.request.ModelQuery;
import com.hify.llm.dto.request.ModelUpdateRequest;
import com.hify.llm.dto.response.ModelVO;

/**
 * 模型管理业务（挂在提供商下，区分 CHAT / EMBEDDING）。
 */
public interface ModelService {

    /** 分页查询（按提供商维度） */
    PageResult<ModelVO> pageModels(ModelQuery query);

    /** 按 id 查询（跨模块弱关联校验/展示用；不存在返回 null，不抛异常） */
    ModelVO getById(Long id);

    /**
     * 解析对话调用端点（chat/workflow 发起流式/非流式调用前使用）。
     * 校验模型与提供商存在且 ENABLED、模型为 CHAT 类型；apiKey 解密为明文。
     * 不满足抛 {@link com.hify.llm.exception.LlmException}（MODEL_NOT_FOUND / PROVIDER_NOT_FOUND / MODEL_TYPE_INVALID）。
     */
    LlmChatEndpoint resolveChatEndpoint(Long modelId);

    /**
     * 解析向量化调用端点（knowledge 模块文档入库/检索前使用）。
     * 校验模型与提供商存在且 ENABLED、模型为 EMBEDDING 类型；apiKey 解密为明文。
     * 不满足抛 {@link com.hify.llm.exception.LlmException}（MODEL_NOT_FOUND / PROVIDER_NOT_FOUND / MODEL_TYPE_INVALID）。
     */
    LlmEmbeddingEndpoint resolveEmbeddingEndpoint(Long modelId);

    /** 创建（校验提供商存在） */
    ModelVO create(ModelCreateRequest request);

    /** 更新 */
    ModelVO update(Long id, ModelUpdateRequest request);

    /** 删除 */
    void delete(Long id);
}
