package com.hify.system.exception;

import com.hify.common.exception.BizException;
import com.hify.system.enums.SystemErrorCode;

/**
 * 系统模块业务异常，携带 2000-2999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
public class SystemException extends BizException {

    public SystemException(SystemErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMessage());
    }

    public SystemException(SystemErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }
}
