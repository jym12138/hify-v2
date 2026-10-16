package com.hify.knowledge.enums;

/**
 * 知识库状态（存枚举 name 字符串，对应 kb_knowledge_base.status）。
 */
public enum KnowledgeBaseStatusEnum {

    /** 启用（可上传文档、可被检索） */
    ENABLED,

    /** 停用（不可上传，检索时跳过） */
    DISABLED
}
