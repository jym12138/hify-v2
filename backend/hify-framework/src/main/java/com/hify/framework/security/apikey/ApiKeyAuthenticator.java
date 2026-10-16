package com.hify.framework.security.apikey;

/**
 * API Key 认证 SPI：framework 定义，业务模块实现（system 模块），framework 不依赖任何业务模块。
 *
 * <p>由 {@link OpenApiAuthInterceptor} 在 /v1/open/** 请求进入时调用；实现类负责：
 * 哈希比对、状态/过期校验、认证结果缓存、last_used_at 维护等。认证失败一律抛
 * {@link ApiKeyAuthException}，不得抛模块私有异常（framework 无法感知）。</p>
 *
 * <p>容器中无本接口的实现 Bean 时（如只引 framework 的精简部署），开放接口全部拒绝访问。</p>
 */
public interface ApiKeyAuthenticator {

    /**
     * 认证 API Key 明文。
     *
     * @param plaintextKey 请求头 Bearer 后的明文 Key
     * @return 认证主体（不可为 null）
     * @throws ApiKeyAuthException 认证失败（无效/停用/过期等，message 不得含明文）
     */
    OpenApiPrincipal authenticate(String plaintextKey);
}
