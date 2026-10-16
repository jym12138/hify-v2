package com.hify.mcp.exception;

import com.hify.mcp.enums.McpErrorCode;

/**
 * 会话已失效：带着 {@code Mcp-Session-Id} 的请求收到了 HTTP 404。
 *
 * <p>MCP 规范（2025-06-18 §Session Management）规定：服务器销毁会话后必须对携带该会话 id 的请求回 404，
 * 客户端<b>必须</b>重新 initialize 并重发。所以这个异常是<b>控制流信号</b>而非终态错误——
 * {@code McpProtocolClient} 会捕获它、丢弃缓存的会话、重新握手后重试一次；只有重试再失败才会冒到上层。</p>
 *
 * <p>重试是安全的：404 表示服务器在会话校验阶段就拒绝了请求，工具<b>没有</b>被执行。</p>
 */
public class McpSessionExpiredException extends McpException {

    public McpSessionExpiredException(String message) {
        super(McpErrorCode.MCP_PROTOCOL_ERROR, message);
    }
}
