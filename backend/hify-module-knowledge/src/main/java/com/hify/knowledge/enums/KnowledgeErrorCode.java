package com.hify.knowledge.enums;

import lombok.Getter;

/**
 * 知识库模块错误码（4000-4999 段，见 code-organization §8.5）。
 */
@Getter
public enum KnowledgeErrorCode {

    /** 知识库不存在 */
    KNOWLEDGE_BASE_NOT_FOUND(4001, "知识库不存在"),

    /** 知识库已停用 */
    KNOWLEDGE_BASE_DISABLED(4002, "知识库已停用"),

    /** 知识库未配置向量化模型 */
    EMBEDDING_MODEL_NOT_CONFIGURED(4003, "知识库未配置向量化模型，请先绑定 EMBEDDING 类型模型"),

    /** 向量化模型不可用（模型/提供商不存在、停用或类型不符） */
    EMBEDDING_MODEL_UNAVAILABLE(4004, "向量化模型不可用"),

    /** 文档不存在 */
    DOCUMENT_NOT_FOUND(4005, "文档不存在"),

    /** 不支持的文档格式 */
    FILE_TYPE_UNSUPPORTED(4006, "不支持的文档格式，仅支持 docx / pdf / md / txt"),

    /** 上传文件为空 */
    FILE_EMPTY(4007, "上传文件为空"),

    /** 上传文件超出大小限制 */
    FILE_TOO_LARGE(4008, "文件超出大小限制"),

    /** 文件存储失败 */
    FILE_STORE_FAILED(4009, "文件存储失败"),

    /** 文档解析失败 */
    DOCUMENT_PARSE_FAILED(4010, "文档解析失败"),

    /** PDF 无文本层（疑似扫描件） */
    PDF_NO_TEXT_LAYER(4011, "PDF 无可提取文本（疑似扫描件），暂不支持"),

    /** 文档未提取到有效文本 */
    DOCUMENT_NO_TEXT(4012, "未从文档中提取到有效文本"),

    /** 文档状态不允许当前操作（如解析中删除/重试） */
    DOCUMENT_STATUS_INVALID(4013, "文档当前状态不允许该操作"),

    /** 向量化失败 */
    EMBEDDING_FAILED(4014, "文本向量化失败"),

    /** 向量维度与库表不符 */
    EMBEDDING_DIMENSION_MISMATCH(4015, "向量维度与库表不符"),

    /** 分段不存在 */
    SEGMENT_NOT_FOUND(4016, "分段不存在"),

    /** 检索参数非法（知识库列表为空、query 为空等） */
    RETRIEVAL_PARAM_INVALID(4017, "检索参数非法");

    private final int code;
    private final String message;

    KnowledgeErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
