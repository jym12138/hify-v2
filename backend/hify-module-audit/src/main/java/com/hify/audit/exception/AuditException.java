package com.hify.audit.exception;

import com.hify.common.exception.BizException;
import com.hify.audit.enums.AuditErrorCode;
import lombok.Getter;

/**
 * 审计模块异常，携带 8000-8999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
@Getter
public class AuditException extends BizException {

    public AuditException(AuditErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    /** 自定义 message 覆盖枚举默认值（带上具体参数，便于定位） */
    public AuditException(AuditErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }
}
