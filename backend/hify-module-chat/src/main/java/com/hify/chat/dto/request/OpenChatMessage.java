package com.hify.chat.dto.request;

import jakarta.validation.constraints.NotBlank;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

/**
 * 开放接口消息（OpenAI 兼容 messages 数组元素）。
 *
 * <p>与 {@code com.hify.llm.dto.request.LlmMessage} 的分工：那个是「对内协议」的 record，
 * 这个是「对外入参」的 POJO——需要反序列化与校验，并在非流式出参里复用（assistant 消息）。</p>
 */
@Data
@NoArgsConstructor
@AllArgsConstructor
public class OpenChatMessage {

    /** 角色：system / user / assistant */
    @NotBlank(message = "消息角色不能为空")
    private String role;

    /** 内容（本平台不支持多模态数组形式，只接受字符串） */
    @NotBlank(message = "消息内容不能为空")
    private String content;
}
