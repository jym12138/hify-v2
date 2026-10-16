package com.hify.chat.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.hify.chat.dto.request.OpenChatMessage;
import lombok.Data;

/**
 * 开放接口补全候选（OpenAI 兼容 choices 数组元素）。
 */
@Data
public class OpenChatChoiceVO {

    /** 候选序号（本平台恒为 0，不支持 n&gt;1） */
    private Integer index;

    /** 完整回答（非流式） */
    private OpenChatMessage message;

    /** 结束原因：stop / length（协议字段名 snake_case） */
    @JsonProperty("finish_reason")
    private String finishReason;
}
