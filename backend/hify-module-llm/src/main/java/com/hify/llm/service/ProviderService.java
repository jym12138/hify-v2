package com.hify.llm.service;

import com.hify.common.result.PageResult;
import com.hify.llm.dto.request.ProviderCreateRequest;
import com.hify.llm.dto.request.ProviderQuery;
import com.hify.llm.dto.request.ProviderUpdateRequest;
import com.hify.llm.dto.response.ConnectionTestVO;
import com.hify.llm.dto.response.ProviderVO;

/**
 * 模型提供商管理业务（OpenAI 兼容协议，一个适配器覆盖 DeepSeek/通义/Moonshot/内部网关）。
 */
public interface ProviderService {

    /** 分页查询 */
    PageResult<ProviderVO> pageProviders(ProviderQuery query);

    /** 创建：apiKey 服务端加密落库，返回只含掩码 */
    ProviderVO create(ProviderCreateRequest request);

    /** 更新（apiKey 留空 = 不修改） */
    ProviderVO update(Long id, ProviderUpdateRequest request);

    /** 删除（名下有模型时拒绝，需先删模型） */
    void delete(Long id);

    /**
     * 连通性测试：优先用名下模型实打实发一次最小请求（EMBEDDING 优先，其次 CHAT），
     * 名下无模型时退回 GET /models（部分网关无此端点）。
     */
    ConnectionTestVO testConnection(Long id);
}
