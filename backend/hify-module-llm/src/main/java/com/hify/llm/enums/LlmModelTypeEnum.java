package com.hify.llm.enums;

/**
 * 模型类型枚举（存 name() 字符串）。
 *
 * <p>EMBEDDING 模型用于知识库向量化（kb_segment.embedding）；CHAT 用于对话。
 * 注意向量维度随模型不同（text-embedding-v3=1024、OpenAI 3-small=1536），
 * 更换向量模型需重建 kb_segment 索引并重嵌入（见 V1 注释）。</p>
 */
public enum LlmModelTypeEnum {

    /** 对话/补全模型 */
    CHAT,

    /** 向量化模型 */
    EMBEDDING
}
