package com.hify.mcp.exception;

import com.hify.mcp.enums.McpErrorCode;
import lombok.Getter;

/**
 * 服务器返回了 JSON-RPC 的 {@code error} 对象（协议层成功、请求层失败）。
 *
 * <p>单独成类是因为同一个错误对不同方法含义不同：{@code tools/call} 拿到 error 属于「工具调用失败」（9006），
 * 而 {@code initialize} / {@code tools/list} 拿到 error 属于「协议错误」（9004）。所以这里只携带原始
 * JSON-RPC 错误码与消息，由调用方决定映射成哪个业务错误码。</p>
 */
@Getter
public class McpJsonRpcException extends McpException {

    /** JSON-RPC 标准错误码（如 -32601 Method not found、-32602 Invalid params） */
    private final int rpcCode;

    public McpJsonRpcException(int rpcCode, String rpcMessage) {
        super(McpErrorCode.MCP_PROTOCOL_ERROR, "MCP 服务器返回错误 " + rpcCode + "：" + rpcMessage);
        this.rpcCode = rpcCode;
    }
}
