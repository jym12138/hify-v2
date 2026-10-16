package com.hify.workflow.exception;

import com.hify.common.exception.BizException;
import com.hify.workflow.enums.WorkflowErrorCode;

/**
 * 工作流模块业务异常，携带 5000-5999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
public class WorkflowException extends BizException {

    public WorkflowException(WorkflowErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMessage());
    }

    public WorkflowException(WorkflowErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }

    public WorkflowException(WorkflowErrorCode errorCode, String message, Throwable cause) {
        super(errorCode.getCode(), message, cause);
    }

    /**
     * 按已有异常携带的数字错误码转包（{@code BizException#getErrorCode()} 返回的是 Integer，
     * 拿不到枚举）。供「保留错误码、只改写 message」的子类使用。
     */
    protected WorkflowException(Integer errorCode, String message, Throwable cause) {
        super(errorCode, message, cause);
    }
}
