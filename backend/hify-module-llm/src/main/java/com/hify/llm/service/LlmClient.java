package com.hify.llm.service;

import com.hify.llm.dto.request.LlmChatRequest;
import com.hify.llm.dto.request.LlmEmbeddingRequest;
import com.hify.llm.dto.response.LlmChatResponse;
import com.hify.llm.dto.response.LlmEmbeddingResponse;

import java.util.List;

/**
 * LLM 调用入口（OpenAI 兼容协议，模型层唯一适配接口）。
 *
 * <p>其他模块（chat / workflow / knowledge）一律通过本接口调用模型，不得自建 HTTP 调用。</p>
 *
 * <p>线程约定：{@link #streamChat} 为阻塞读，必须在专用线程池（llmExecutor）上执行，
 * 不得占用 Tomcat 工作线程（见 tech-solutions 1.6）。</p>
 */
public interface LlmClient {

    /**
     * 流式对话：逐 token 回调，结束时回调 onComplete（携带用量），异常回调 onError。
     *
     * @param request  调用参数（baseUrl / apiKey / model / messages）
     * @param callback 流式回调
     */
    void streamChat(LlmChatRequest request, StreamCallback callback);

    /**
     * 非流式对话：返回完整结果。
     */
    LlmChatResponse chat(LlmChatRequest request);

    /**
     * 向量化：批量输入返回对应向量列表。
     */
    LlmEmbeddingResponse embed(LlmEmbeddingRequest request);

    /**
     * 列举模型（GET /models）：仅供 Provider 连通性测试在「名下无模型」时兜底。
     *
     * <p>该端点不是 OpenAI 兼容协议的强制项——火山方舟、阿里百炼兼容模式等只实现推理端点，
     * 调用会 404，因此不得用它作为可用性的判定依据。</p>
     *
     * @param baseUrl Provider 地址（须含 /v1，如 https://api.deepseek.com/v1）
     * @param apiKey  明文 Key
     * @return 模型 id 列表
     */
    List<String> listModels(String baseUrl, String apiKey);
}
