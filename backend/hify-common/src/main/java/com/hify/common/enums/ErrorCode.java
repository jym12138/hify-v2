package com.hify.common.enums;

import lombok.Getter;

/**
 * 通用错误码枚举。
 *
 * <p>四位数字，按模块分段（见 code-organization §8.5）。本枚举只覆盖通用段 1000-1999，
 * 各业务模块的错误码在各自模块内自行定义：</p>
 * <ul>
 *   <li>1000-1999 通用</li>
 *   <li>2000-2999 系统（system）</li>
 *   <li>3000-3999 模型接入（llm）</li>
 *   <li>4000-4999 知识库（knowledge）</li>
 *   <li>5000-5999 工作流（workflow）</li>
 *   <li>6000-6999 对话（chat）</li>
 *   <li>7000-7999 成本（cost）</li>
 *   <li>8000-8999 审计（audit）</li>
 *   <li>9000-9999 MCP 工具接入（mcp）</li>
 * </ul>
 */
@Getter
public enum ErrorCode {

    /** 系统内部错误 */
    SYSTEM_ERROR(1000, "系统内部错误"),

    /** 参数错误（校验失败统一返回 1001） */
    PARAM_ERROR(1001, "参数错误"),

    /** 未登录或登录已失效 */
    UNAUTHORIZED(1002, "未登录或登录已失效"),

    /** 无权限访问 */
    FORBIDDEN(1003, "无权限访问"),

    /** 资源不存在 */
    NOT_FOUND(1004, "资源不存在"),

    /** 开放接口（/v1/open/**）API Key 无效、已停用或已过期 */
    OPEN_API_UNAUTHORIZED(1005, "API Key 无效、已停用或已过期"),

    /** 请求过于频繁（限流） */
    RATE_LIMITED(1006, "请求过于频繁，请稍后再试");

    private final Integer code;
    private final String message;

    ErrorCode(Integer code, String message) {
        this.code = code;
        this.message = message;
    }
}
