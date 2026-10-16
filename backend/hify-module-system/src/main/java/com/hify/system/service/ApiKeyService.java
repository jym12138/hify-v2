package com.hify.system.service;

import com.hify.common.result.PageResult;
import com.hify.framework.security.apikey.OpenApiPrincipal;
import com.hify.system.dto.request.ApiKeyCreateRequest;
import com.hify.system.dto.request.ApiKeyQuery;
import com.hify.system.dto.request.ApiKeyStatusCommand;
import com.hify.system.dto.request.ApiKeyUpdateRequest;
import com.hify.system.dto.response.ApiKeyCreateVO;
import com.hify.system.dto.response.ApiKeyVO;

/**
 * API Key 管理业务。
 */
public interface ApiKeyService {

    /** 分页查询 */
    PageResult<ApiKeyVO> pageApiKeys(ApiKeyQuery query);

    /** 创建：返回一次性明文，此后任何接口只回掩码 */
    ApiKeyCreateVO create(ApiKeyCreateRequest request);

    /** 更新元信息（名称/归属 appId/过期时间） */
    ApiKeyVO update(Long id, ApiKeyUpdateRequest request);

    /** 启用/停用（停用立即失效：认证缓存同步清除） */
    ApiKeyVO changeStatus(Long id, ApiKeyStatusCommand command);

    /** 删除（吊销，认证缓存同步清除） */
    void delete(Long id);

    /**
     * 认证 API Key 明文（供 framework 开放接口拦截器调用）。
     *
     * @param plaintextKey 请求头 Bearer 后的明文
     * @return 认证主体
     * @throws com.hify.framework.security.apikey.ApiKeyAuthException 认证失败（统一 1005，不区分原因）
     */
    OpenApiPrincipal authenticate(String plaintextKey);
}
