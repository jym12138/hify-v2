package com.hify.llm.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 提供商连通性测试结果（见 code-organization §8.6 契约）。
 */
@Data
@AllArgsConstructor
public class ConnectionTestVO {

    /** 是否连通 */
    private Boolean success;

    /** 耗时毫秒（失败时为探测阶段的耗时） */
    private Long latencyMs;

    /** 失败时的业务错误码（成功为 null） */
    private Integer errorCode;

    /** 失败时的错误描述（成功为 null；不得含 API Key 明文） */
    private String errorMessage;

    /**
     * 本次实际探测方式的可读描述，前端回显用：
     * 提供商下有模型时形如「实测模型 doubao-embedding-vision（EMBEDDING），返回 2048 维」，
     * 无可用模型时退回列表接口，为「GET /models」。
     */
    private String probeTarget;
}
