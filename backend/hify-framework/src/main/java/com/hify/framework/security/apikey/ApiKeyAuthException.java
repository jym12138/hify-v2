package com.hify.framework.security.apikey;

import com.hify.common.enums.ErrorCode;
import lombok.Getter;

/**
 * 开放接口 API Key 认证异常：Key 缺失/无效/已停用/已过期、未启用开放接口、触发限流等。
 *
 * <p>由框架 GlobalExceptionHandler 统一转 {@code Result}（默认 1005，限流 1006）。
 * message 不得包含 API Key 明文（掩码规范见 code-organization §9.3.4）。</p>
 */
@Getter
public class ApiKeyAuthException extends RuntimeException {

    private final ErrorCode errorCode;

    public ApiKeyAuthException(ErrorCode errorCode, String message) {
        super(message);
        this.errorCode = errorCode;
    }

    /** Key 缺失或无效（不区分「不存在」与「已停用/过期」，防枚举探测） */
    public static ApiKeyAuthException invalid() {
        return new ApiKeyAuthException(ErrorCode.OPEN_API_UNAUTHORIZED, ErrorCode.OPEN_API_UNAUTHORIZED.getMessage());
    }

    /** 触发限流 */
    public static ApiKeyAuthException rateLimited() {
        return new ApiKeyAuthException(ErrorCode.RATE_LIMITED, ErrorCode.RATE_LIMITED.getMessage());
    }
}
