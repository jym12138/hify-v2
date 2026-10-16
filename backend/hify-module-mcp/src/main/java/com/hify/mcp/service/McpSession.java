package com.hify.mcp.service;

/**
 * 一次 MCP 会话的握手结果。
 *
 * <p>会话由服务器在下发 {@code initialize} 响应时通过 {@code Mcp-Session-Id} 响应头分配，
 * 后续每个请求都要把它回带。服务器若工作在<b>无状态模式</b>（Streamable HTTP 允许），
 * 则不给 id，此时 {@code sessionId} 为 null，但仍然要缓存协商出的协议版本。</p>
 *
 * @param sessionId       服务器下发的会话 id，无状态模式为 null
 * @param protocolVersion 双方协商出的协议版本（后续请求通过 {@code MCP-Protocol-Version} 头回带）
 * @param serverName      {@code initialize} 结果里 serverInfo.name，仅用于日志与「测试连接」回显
 * @param serverVersion   serverInfo.version，同上
 */
public record McpSession(String sessionId, String protocolVersion, String serverName, String serverVersion) {
}
