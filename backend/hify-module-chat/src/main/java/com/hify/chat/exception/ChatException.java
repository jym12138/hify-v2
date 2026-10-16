package com.hify.chat.exception;

import com.hify.chat.enums.ChatErrorCode;
import com.hify.common.exception.BizException;

/**
 * 对话模块业务异常，携带 6000-6999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result
 * （流式接口 mid-stream 错误则由 error 事件下发，见 tech-solutions 1.4）。</p>
 */
public class ChatException extends BizException {

    public ChatException(ChatErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMessage());
    }

    public ChatException(ChatErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }
}
