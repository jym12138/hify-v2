package com.hify.knowledge.enums;

/**
 * 文档解析状态（存枚举 name 字符串，对应 kb_document.status）。
 */
public enum DocumentStatusEnum {

    /** 待解析（上传后落库即此状态） */
    PENDING,

    /** 解析中（异步任务已抢占） */
    PROCESSING,

    /** 解析成功（分段与向量已入库） */
    SUCCESS,

    /** 解析失败（error_msg 记录原因） */
    FAILED
}
