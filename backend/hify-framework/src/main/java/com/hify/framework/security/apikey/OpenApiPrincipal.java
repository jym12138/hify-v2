package com.hify.framework.security.apikey;

import lombok.Data;

import java.io.Serializable;

/**
 * 开放接口（/v1/open/**）认证主体：一次 API Key 认证成功后得到的调用方身份。
 *
 * <p>由 {@link ApiKeyAuthenticator} 实现返回，经 {@link OpenApiContext} 在请求线程内传递；
 * 业务侧（如后续 chat 开放接口）从 {@code OpenApiContext.get()} 取，不读 HTTP 请求头。</p>
 *
 * <p>注意：本类会被认证缓存序列化进 Redis（@class JSON），修改字段需考虑旧缓存兼容。</p>
 */
@Data
public class OpenApiPrincipal implements Serializable {

    private static final long serialVersionUID = 1L;

    /** API Key 记录 id（sys_api_key.id） */
    private Long keyId;

    /** Key 备注名 */
    private String keyName;

    /** 归属应用 id（sys_api_key.app_id，可空 = 未绑定；未绑定时对话接口报 6005） */
    private Long appId;

    public OpenApiPrincipal() {
    }

    public OpenApiPrincipal(Long keyId, String keyName, Long appId) {
        this.keyId = keyId;
        this.keyName = keyName;
        this.appId = appId;
    }
}
