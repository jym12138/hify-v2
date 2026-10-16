package com.hify.knowledge.exception;

import com.hify.common.exception.BizException;
import com.hify.knowledge.enums.KnowledgeErrorCode;

/**
 * 知识库模块业务异常，携带 4000-4999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result。</p>
 */
public class KnowledgeException extends BizException {

    public KnowledgeException(KnowledgeErrorCode errorCode) {
        super(errorCode.getCode(), errorCode.getMessage());
    }

    public KnowledgeException(KnowledgeErrorCode errorCode, String message) {
        super(errorCode.getCode(), message);
    }

    public KnowledgeException(KnowledgeErrorCode errorCode, String message, Throwable cause) {
        super(errorCode.getCode(), message, cause);
    }
}
