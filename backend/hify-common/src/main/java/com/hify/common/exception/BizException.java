package com.hify.common.exception;

import com.hify.common.enums.ErrorCode;
import lombok.Getter;

/**
 * 业务异常。controller 不 try-catch，由 {@code com.hify.framework.web.GlobalExceptionHandler} 统一转 Result。
 *
 * <p>错误码为四位数字、按模块分段（code-organization §8.5）。本异常同时支持：
 * <ul>
 *   <li>通用段：{@code throw new BizException(ErrorCode.NOT_FOUND, "文档不存在: id=" + id);}</li>
 *   <li>模块自定义段（2000-9999）：{@code throw new BizException(4001, "文档不存在: id=" + id);}</li>
 * </ul>
 * 各业务模块的错误码在各自模块内自行定义，本异常只负责携带 Integer 错误码。</p>
 */
@Getter
public class BizException extends RuntimeException {

    /** 错误码（四位数字） */
    private final Integer errorCode;

    /** 使用 ErrorCode 自带 message */
    public BizException(ErrorCode errorCode) {
        this(errorCode.getCode(), errorCode.getMessage());
    }

    /** 自定义 message 覆盖 ErrorCode 默认值 */
    public BizException(ErrorCode errorCode, String message) {
        this(errorCode.getCode(), message);
    }

    /** 模块自定义错误码 + message */
    public BizException(Integer errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** 模块自定义错误码 + message + 原因（保留堆栈） */
    public BizException(Integer errorCode, String message, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode;
    }
}
