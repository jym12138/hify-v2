package com.hify.mcp.service;

/**
 * 一次 {@code tools/call} 的结果，也是 mcp 模块给 workflow 的跨模块契约。
 *
 * <h3>{@code isError} 是正常输出，不是节点失败</h3>
 * MCP 的 {@code tools/call} 在「协议层成功、工具层失败」时返回 {@code isError: true} 而<b>不是</b>
 * JSON-RPC error。这里照 {@code HttpNodeHandler} 的既有哲学处理：把它当作节点的正常输出字段透传给下游，
 * 工作流作者可以用条件分支节点读 {@code {{outputs['mcp_1'].isError}}} 自己路由。
 * 节点只在传输层/协议层故障（连不上、非法 JSON-RPC、工具不存在）时才失败。
 *
 * @param text        {@code content} 里 text 段按序拼接；非文本段（image / resource）不展开，只在末尾计数
 * @param structured  {@code structuredContent}（服务器声明了 outputSchema 时才有），原样交给下游，可能为 null
 * @param isError     工具自己报告的失败
 */
public record McpToolCallResult(String text, Object structured, boolean isError) {
}
