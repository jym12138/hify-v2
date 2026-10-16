package com.hify.cost.exception;

import com.hify.common.exception.BizException;
import com.hify.cost.enums.CostErrorCode;
import lombok.Getter;

/**
 * 成本模块异常，携带 7000-7999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
@Getter
public class CostException extends BizException {

    public CostException(CostErrorCode errorCode) {
        this(errorCode, errorCode.getMessage());
    }

    /** 自定义 message 覆盖枚举默认值（带上具体参数，便于定位） */
    public CostException(CostErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }
}
