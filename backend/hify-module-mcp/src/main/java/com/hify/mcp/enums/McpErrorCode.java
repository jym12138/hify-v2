package com.hify.mcp.enums;

import lombok.Getter;

/**
 * MCP 模块错误码（9000-9999 段，见 code-organization §8.5）。
 *
 * <p>本段是新增的：1000-8000 已被通用段与 8 个既有业务模块占满，MCP 作为第 9 个业务模块另起一段。</p>
 */
@Getter
public enum McpErrorCode {

    /** MCP 服务器不存在（已删除或 id 非法） */
    MCP_SERVER_NOT_FOUND(9001, "MCP 服务器不存在"),

    /** MCP 服务器已停用，不允许调用 */
    MCP_SERVER_DISABLED(9002, "MCP 服务器已停用"),

    /** 连不上服务器：连接被拒、DNS 失败、读超时 */
    MCP_SERVER_UNREACHABLE(9003, "MCP 服务器连接失败"),

    /** 协议层错误：响应不是合法 JSON-RPC、initialize 失败、服务器不支持上报的协议版本 */
    MCP_PROTOCOL_ERROR(9004, "MCP 协议错误"),

    /** 工具在服务器上不存在（或尚未同步到本地清单） */
    MCP_TOOL_NOT_FOUND(9005, "MCP 工具不存在"),

    /** 工具调用失败：JSON-RPC 返回 error 对象 */
    MCP_TOOL_CALL_FAILED(9006, "MCP 工具调用失败"),

    /** 响应体超过 max-response-bytes 上限 */
    MCP_RESPONSE_TOO_LARGE(9007, "MCP 响应体超过上限"),

    /** 同步工具清单失败 */
    MCP_TOOL_SYNC_FAILED(9008, "同步 MCP 工具清单失败"),

    /** 端点地址非法：非 http/https、缺主机名、带 userinfo */
    MCP_ENDPOINT_INVALID(9009, "MCP 端点地址非法"),

    /** 工具已被管理员禁用 */
    MCP_TOOL_DISABLED(9010, "MCP 工具已被禁用"),

    /** 服务器名称重复 */
    MCP_SERVER_NAME_EXISTS(9011, "MCP 服务器名称已存在"),

    /** 传输方式已识别但尚未实现（当前只支持 Streamable HTTP） */
    MCP_TRANSPORT_UNSUPPORTED(9012, "暂不支持该 MCP 传输方式");

    private final int code;
    private final String message;

    McpErrorCode(int code, String message) {
        this.code = code;
        this.message = message;
    }
}
