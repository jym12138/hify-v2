package com.hify.framework.web;

import com.hify.common.result.Result;
import com.hify.framework.security.apikey.OpenApiContext;
import com.hify.framework.security.apikey.OpenApiPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 开放接口连通性检查：GET /v1/open/ping。
 *
 * <p>供接入方验证 API Key 是否有效（鉴权由 {@code OpenApiAuthInterceptor} 完成），
 * 返回当前调用方身份（keyId/keyName/appId）。后续 chat 开放接口（/v1/open/chat/completions）
 * 与本接口同处 /v1/open/** 链路，鉴权机制一致。</p>
 */
@RestController
@RequestMapping("/v1/open")
public class OpenApiPingController {

    @GetMapping("/ping")
    public Result<OpenApiPrincipal> ping() {
        return Result.ok(OpenApiContext.get());
    }
}
