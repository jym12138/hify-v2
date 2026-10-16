package com.hify.llm.dto.request;

/**
 * 对话消息（OpenAI 兼容 messages 数组元素）。
 *
 * @param role    角色：system / user / assistant
 * @param content 内容
 */
public record LlmMessage(String role, String content) {

    public static LlmMessage system(String content) {
        return new LlmMessage("system", content);
    }

    public static LlmMessage user(String content) {
        return new LlmMessage("user", content);
    }

    public static LlmMessage assistant(String content) {
        return new LlmMessage("assistant", content);
    }
}
