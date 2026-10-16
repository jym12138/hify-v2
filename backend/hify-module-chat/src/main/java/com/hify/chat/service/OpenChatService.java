package com.hify.chat.service;

import com.hify.chat.dto.request.OpenChatCompletionRequest;
import com.hify.chat.dto.response.OpenChatCompletionVO;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

/**
 * 开放对话接口业务（OpenAI 兼容，供 API Key 调用方把平台嵌进自己的系统）。
 *
 * <p>与内部对话（{@link ChatService}）的关键差异：<b>无会话状态</b>——历史由调用方在 messages 里自带，
 * 服务端不落 chat_conversation / chat_message，也不落引用快照；用哪个应用（模型 / 提示词 / 知识库）
 * 由 API Key 归属决定。成本仍按该应用写 llm_call_log，故成本页能看到这部分用量。</p>
 */
public interface OpenChatService {

    /**
     * 流式对话（SSE）：OpenAI 分片协议（{@code data: {...}} 帧 + {@code data: [DONE]} 收尾），
     * 不走 Result 包装。
     *
     * <p>与内部 /api/v1/chat/stream 相同的线程约定：应用/模型校验在 Tomcat 线程同步做完
     * （错误能作为正常 Result 返回），检索与上游读取丢进 llmExecutor，不占 Tomcat 线程。</p>
     */
    SseEmitter stream(OpenChatCompletionRequest request);

    /**
     * 非流式对话：一次性返回完整结果。
     *
     * <p>阻塞式（要在响应体里给结果），会占用 Tomcat 线程直到上游返回——这是非流式接口的固有代价，
     * 内部工具量级可接受；上游读超时由适配器的 HttpClient 控制。</p>
     */
    OpenChatCompletionVO complete(OpenChatCompletionRequest request);
}
