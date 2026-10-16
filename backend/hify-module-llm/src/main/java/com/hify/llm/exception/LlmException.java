package com.hify.llm.exception;

import com.hify.common.exception.BizException;
import com.hify.llm.enums.LlmErrorCode;
import lombok.Getter;

/**
 * 模型接入异常（外部 LLM 调用失败），携带 3000-3999 错误码。
 *
 * <p>继承 {@link BizException}，由框架的 {@code GlobalExceptionHandler} 统一转 Result；
 * 流式场景（StreamCallback.onError）由调用方决定如何透传。</p>
 */
@Getter
public class LlmException extends BizException {

    /**
     * 触发本次失败的 HTTP 状态码；<b>0 表示这次失败不是「接口返回了非 200」造成的</b>。
     *
     * <p>为什么单独存一个字段：{@link LlmErrorCode#HTTP_ERROR} 把所有非 200 都归成一类，
     * 而 429（限流）与 5xx（服务端抖动）值得重试、400/401/403 重试一万次也一样失败。
     * 只靠 message 里的 {@code "HTTP 429: ..."} 去解析太脆，所以结构化出来。</p>
     */
    private final int httpStatus;

    public LlmException(LlmErrorCode errorCode) {
        this(errorCode, errorCode.getMessage(), null, 0);
    }

    public LlmException(LlmErrorCode errorCode, String message) {
        this(errorCode, message, null, 0);
    }

    public LlmException(LlmErrorCode errorCode, String message, Throwable cause) {
        this(errorCode, message, cause, 0);
    }

    /** 接口返回非 200：把状态码一起带上，供调用方判断是否值得重试 */
    public LlmException(LlmErrorCode errorCode, String message, int httpStatus) {
        this(errorCode, message, null, httpStatus);
    }

    private LlmException(LlmErrorCode errorCode, String message, Throwable cause, int httpStatus) {
        super(errorCode.getCode(), message, cause);
        this.httpStatus = httpStatus;
    }
}
