package com.hify.system.service.impl;

import com.hify.framework.security.apikey.ApiKeyAuthenticator;
import com.hify.framework.security.apikey.OpenApiPrincipal;
import com.hify.system.service.ApiKeyService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * framework {@link ApiKeyAuthenticator} SPI 的 system 侧实现：
 * 委托 {@link ApiKeyService#authenticate} 完成哈希比对、状态/过期校验与缓存。
 *
 * <p>framework 不依赖本类（Optional 注入），保持 framework ← system 单向依赖、无环。</p>
 */
@Component
@RequiredArgsConstructor
public class ApiKeyAuthenticatorImpl implements ApiKeyAuthenticator {

    private final ApiKeyService apiKeyService;

    @Override
    public OpenApiPrincipal authenticate(String plaintextKey) {
        return apiKeyService.authenticate(plaintextKey);
    }
}
