package com.hify.chat.controller;

import com.hify.chat.dto.request.OpenChatCompletionRequest;
import com.hify.chat.service.OpenChatService;
import com.hify.common.result.Result;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 开放对话接口：POST /v1/open/chat/completions（OpenAI 兼容，供 API Key 调用方嵌入自己的系统）。
 *
 * <p>鉴权：/v1/open/** 不走 sa-token，由 {@code OpenApiAuthInterceptor} 用
 * {@code Authorization: Bearer hify_xxx} 认证 + 按 Key 限流，身份（keyId / 归属应用）经
 * {@code OpenApiContext} 在请求线程内传递——所以这里没有登录态，也没有 appId 入参。</p>
 *
 * <p>两种返回形态由请求体的 {@code stream} 决定（缺省 false，同 OpenAI 语义）：
 * 流式返回 {@link org.springframework.web.servlet.mvc.method.annotation.SseEmitter}（不包装），
 * 非流式返回 {@link Result} 包装的完整 JSON。注意本项目「永远 HTTP 200」，错误码在 body；
 * 流式一旦开始只能发 error 帧。</p>
 */
@RestController
@RequestMapping("/v1/open/chat")
@RequiredArgsConstructor
public class OpenChatController {

    private final OpenChatService openChatService;

    @PostMapping("/completions")
    public Object completions(@Valid @RequestBody OpenChatCompletionRequest request) {
        if (Boolean.TRUE.equals(request.getStream())) {
            return openChatService.stream(request);
        }
        return Result.ok(openChatService.complete(request));
    }
}
