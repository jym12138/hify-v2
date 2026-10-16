package com.hify.chat.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

import java.util.List;
import java.util.Map;

/**
 * 开放对话接口出参（OpenAI 兼容 chat.completion，非流式）。
 *
 * <p>字段名与类型严格贴 OpenAI 协议（snake_case / 数值），这样 openai-python 之类的
 * 现成客户端能直接解析。{@code references} 及 rag 降级两字段是非标准扩展
 * （OpenAI 客户端忽略未知字段），与内部对话的 reference 事件同构；
 * 扩展字段也走 snake_case，与流式分片的 {@code rag_degraded} 保持同名同形。</p>
 */
@Data
public class OpenChatCompletionVO {

    /** 本次补全 id（chatcmpl-{雪花 id}） */
    private String id;

    /** 固定 chat.completion */
    private String object;

    /** 创建时间（Unix 秒） */
    private Integer created;

    /** 实际调用的模型名（应用绑定的模型，不是入参里的 model） */
    private String model;

    private List<OpenChatChoiceVO> choices;

    private OpenChatUsageVO usage;

    /** 扩展：RAG 引用来源（顺序即 prompt 里的 [n] 编号）；未命中为空列表 */
    private List<Map<String, Object>> references;

    /** 扩展：是否发生了 RAG 降级（绑了知识库但检索失败，本轮按无 RAG 作答） */
    @JsonProperty("rag_degraded")
    private Boolean ragDegraded;

    /** 扩展：降级原因（未降级为 null） */
    @JsonProperty("rag_degrade_reason")
    private String ragDegradeReason;
}
