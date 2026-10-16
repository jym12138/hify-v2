package com.hify.mcp.exception;

import com.hify.common.exception.BizException;
import com.hify.mcp.enums.McpErrorCode;

/**
 * MCP 模块业务异常，携带 9000-9999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
public class McpException extends BizException {

    public McpException(McpErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMessage());
    }

    public McpException(McpErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }

    public McpException(McpErrorCode errorCode, String message, Throwable cause) {
        super(errorCode.getCode(), message, cause);
    }
}
