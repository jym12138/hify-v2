package com.hify.mcp.service;

import java.util.List;
import java.util.Map;

/**
 * MCP 协议客户端：只会 initialize / tools/list / tools/call 三个方法。
 *
 * <p>刻意不引官方 {@code io.modelcontextprotocol.sdk}：它会带入 reactor-core 3.7.0 与
 * jackson-annotations 2.21，与项目的「唯一权威技术栈清单」冲突；而我们需要的只是 4 个 JSON-RPC
 * 方法（含 notifications/initialized），自己写反而更可控。</p>
 *
 * <p>接口放在 service 包、实现在 service.impl（与 llm 模块的 {@code LlmClient} /
 * {@code OpenAiCompatibleClient} 同构），因为「模块内分层固定 6 层，不得新增层」。</p>
 *
 * <p>会话由实现自己缓存，调用方只给 endpoint：多节点并发用同一服务器时共享一个会话是安全的
 * ——每次调用都是独立的 HTTP 请求，JSON-RPC id 各不相同。</p>
 */
public interface McpClient {

    /**
     * 强制走一次完整的 initialize 握手（不使用缓存）。
     *
     * <p>给「测试连接」用：它要的就是「现在这一刻能不能通」，命中缓存会给出假阳性。</p>
     */
    McpSession handshake(McpServerEndpoint endpoint);

    /**
     * 拉取工具清单，自动跟 {@code nextCursor} 翻页（上限 10 页，防服务器返回环状游标时死循环）。
     */
    List<McpToolDefinition> listTools(McpServerEndpoint endpoint);

    /**
     * 调用工具。{@code arguments} 是已经解析好的实际参数。
     *
     * <p>会话失效（HTTP 404）时会自动重新握手并重试<b>一次</b>；重试是安全的，因为 404 表示
     * 服务器在会话校验阶段就拒绝了请求，工具没有被执行。</p>
     */
    McpToolCallResult callTool(McpServerEndpoint endpoint, String toolName, Map<String, Object> arguments);

    /**
     * 丢弃某个服务器缓存的会话。服务器配置被修改或删除后必须调用，否则会拿着旧端点/旧认证头继续用。
     */
    void invalidate(Long serverId);
}
