package com.hify.mcp.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.hify.mcp.enums.McpErrorCode;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.exception.McpJsonRpcException;
import com.hify.mcp.exception.McpSessionExpiredException;
import com.hify.mcp.service.McpClient;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpSession;
import com.hify.mcp.service.McpToolCallResult;
import com.hify.mcp.service.McpToolDefinition;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * MCP 协议层：在 {@link McpHttpClient} 之上实现 initialize 握手、tools/list、tools/call，
 * 并负责会话的获取、缓存与失效重建。
 *
 * <h3>会话管理</h3>
 * <p>按 serverId 缓存握手结果。三个设计点：</p>
 * <ul>
 *   <li><b>初始化不在锁内做网络调用</b>：用「查 map → 未命中则握手 → put」而不是给握手加锁。
 *       加锁会让并发的工具调用串行等一次网络往返，而重复握手是无害的（服务器多建一个会话，
 *       旧的自然过期）。</li>
 *   <li><b>404 触发重建</b>：服务器销毁会话后必须回 404，捕获 {@link McpSessionExpiredException}
 *       后丢弃缓存、重新握手、重试一次。重试安全，因为 404 表示工具没被执行。</li>
 *   <li><b>TTL 兜底</b>：服务器可能在不通知的情况下清理空闲会话，本地设一个 TTL 主动过期，
 *       避免每次调用都先吃一个 404 再重建。</li>
 * </ul>
 * <p>共享会话对并发是安全的：每次调用都是独立的 HTTP 请求，JSON-RPC id 由 {@code McpHttpClient} 递增分配。</p>
 */
@Slf4j
@Component
public class McpProtocolClient implements McpClient {

    /** 本客户端能说清楚的协议版本。不在其中的版本只告警不失败——多数字段是向后兼容的 */
    private static final Set<String> SUPPORTED_VERSIONS = Set.of("2024-11-05", "2025-03-26", "2025-06-18");
    private static final String LATEST_VERSION = "2025-06-18";

    /** tools/list 翻页上限：防止服务器返回环状游标时无限翻下去 */
    private static final int MAX_LIST_PAGES = 10;

    private static final int DEFAULT_SESSION_TTL_SECONDS = 1800;
    private static final String CLIENT_NAME = "hify";
    private static final String CLIENT_VERSION = "0.1.0";

    private final McpHttpClient httpClient;
    private final Map<Long, CachedSession> sessions = new ConcurrentHashMap<>();
    private final long sessionTtlMs;

    public McpProtocolClient(McpHttpClient httpClient,
                             @Value("${hify.mcp.session-ttl-seconds:" + DEFAULT_SESSION_TTL_SECONDS + "}")
                             long sessionTtlSeconds) {
        this.httpClient = httpClient;
        this.sessionTtlMs = sessionTtlSeconds * 1000L;
    }

    private record CachedSession(McpSession session, long expiresAt) {
        boolean isExpired(long now) {
            return now > expiresAt;
        }
    }

    @Override
    public McpSession handshake(McpServerEndpoint endpoint) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("protocolVersion", protocolVersionOf(endpoint));
        // 声明「什么能力都不需要」：我们只调工具，不订阅通知、不做采样、不做 roots。
        // 声明了却不去处理，反而是给服务器一个推消息给我们的理由。
        params.put("capabilities", Map.of());
        params.put("clientInfo", Map.of("name", CLIENT_NAME, "version", CLIENT_VERSION));

        McpHttpClient.McpResponse response = httpClient.request(endpoint, null, "initialize", params);
        JsonNode result = response.result();
        if (result == null || !result.isObject()) {
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP initialize 响应缺少 result（server=" + endpoint.label() + "）");
        }

        String negotiated = McpJson.textOrNull(result, "protocolVersion");
        if (!StringUtils.hasText(negotiated)) {
            negotiated = protocolVersionOf(endpoint);
        } else if (!SUPPORTED_VERSIONS.contains(negotiated)) {
            log.warn("MCP 服务器协商出的协议版本 {} 不在已知版本 {} 内，仍按已知语义调用: server={}",
                    negotiated, SUPPORTED_VERSIONS, endpoint.label());
        }

        JsonNode serverInfo = result.get("serverInfo");
        McpSession session = new McpSession(
                response.sessionId(),
                negotiated,
                McpJson.textOrNull(serverInfo, "name"),
                McpJson.textOrNull(serverInfo, "version"));

        // 握手第三步：告诉服务器「初始化完成」。规范要求必须发，且必须发生在任何其他请求之前。
        httpClient.notify(endpoint, session, "notifications/initialized", null);
        log.info("MCP 握手完成: server={}, protocolVersion={}, serverInfo={}/{}",
                endpoint.label(), negotiated, session.serverName(), session.serverVersion());
        return session;
    }

    @Override
    public List<McpToolDefinition> listTools(McpServerEndpoint endpoint) {
        return withSession(endpoint, session -> doListTools(endpoint, session));
    }

    @Override
    public McpToolCallResult callTool(McpServerEndpoint endpoint, String toolName,
                                      Map<String, Object> arguments) {
        return withSession(endpoint, session -> doCallTool(endpoint, session, toolName, arguments));
    }

    @Override
    public void invalidate(Long serverId) {
        if (serverId != null && sessions.remove(serverId) != null) {
            log.debug("已丢弃 MCP 会话缓存: serverId={}", serverId);
        }
    }

    /**
     * 取会话执行动作，会话失效时重建并重试一次。
     *
     * <p>{@code acquire} 刻意放在 try <b>外面</b>：它自己内部的握手失败应该直接冒出去，
     * 而不是被当成「会话失效」再触发一轮重建（那会变成无限递归的起点）。</p>
     */
    private <T> T withSession(McpServerEndpoint endpoint, Function<McpSession, T> action) {
        McpSession session = acquire(endpoint);
        try {
            return action.apply(session);
        } catch (McpSessionExpiredException e) {
            log.info("MCP 会话已失效，重新握手后重试一次: server={}", endpoint.label());
            invalidate(endpoint.id());
            McpSession fresh = handshake(endpoint);
            cache(endpoint, fresh);
            // 这里若再抛 McpSessionExpiredException 就直接冒出去——只重试一次，不做循环
            return action.apply(fresh);
        }
    }

    private McpSession acquire(McpServerEndpoint endpoint) {
        CachedSession cached = endpoint.id() == null ? null : sessions.get(endpoint.id());
        long now = System.currentTimeMillis();
        if (cached != null && !cached.isExpired(now)) {
            return cached.session();
        }
        McpSession fresh = handshake(endpoint);
        cache(endpoint, fresh);
        return fresh;
    }

    private void cache(McpServerEndpoint endpoint, McpSession session) {
        if (endpoint.id() == null) {
            // 「测试连接」场景配置还没落库，没有 id 可做键；这次握手结果用完即弃
            return;
        }
        sessions.put(endpoint.id(), new CachedSession(session, System.currentTimeMillis() + sessionTtlMs));
    }

    private List<McpToolDefinition> doListTools(McpServerEndpoint endpoint, McpSession session) {
        List<McpToolDefinition> tools = new ArrayList<>();
        String cursor = null;
        for (int page = 0; page < MAX_LIST_PAGES; page++) {
            Map<String, Object> params = cursor == null ? Map.of() : Map.of("cursor", cursor);
            JsonNode result = httpClient.request(endpoint, session, "tools/list", params).result();
            if (result == null || !result.isObject()) {
                throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                        "MCP tools/list 响应缺少 result（server=" + endpoint.label() + "）");
            }
            JsonNode array = result.get("tools");
            if (array != null && array.isArray()) {
                for (JsonNode item : array) {
                    McpToolDefinition definition = toDefinition(item);
                    if (definition != null) {
                        tools.add(definition);
                    }
                }
            }
            cursor = McpJson.textOrNull(result, "nextCursor");
            if (!StringUtils.hasText(cursor)) {
                return tools;
            }
            if (page == MAX_LIST_PAGES - 1) {
                log.warn("MCP 工具清单超过 {} 页，已截断: server={}", MAX_LIST_PAGES, endpoint.label());
            }
        }
        return tools;
    }

    private McpToolDefinition toDefinition(JsonNode item) {
        String name = McpJson.textOrNull(item, "name");
        if (!StringUtils.hasText(name)) {
            log.warn("跳过没有 name 的 MCP 工具定义: {}", item);
            return null;
        }
        return new McpToolDefinition(
                name,
                McpJson.textOrNull(item, "title"),
                McpJson.textOrNull(item, "description"),
                McpJson.toMap(item.get("inputSchema")),
                McpJson.toMap(item.get("outputSchema")));
    }

    private McpToolCallResult doCallTool(McpServerEndpoint endpoint, McpSession session,
                                         String toolName, Map<String, Object> arguments) {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", toolName);
        // arguments 必须是对象；工具无参时给空对象而不是省略，部分服务器对缺字段会报 Invalid params
        params.put("arguments", arguments == null ? Map.of() : arguments);

        JsonNode result;
        try {
            result = httpClient.request(endpoint, session, "tools/call", params).result();
        } catch (McpJsonRpcException e) {
            // 同一个 JSON-RPC error，对不同方法含义不同：tools/call 上它是「工具调用失败」
            // （工具不存在、参数不合法），不是「协议错误」。
            throw new McpException(McpErrorCode.MCP_TOOL_CALL_FAILED,
                    "调用 MCP 工具 " + toolName + " 失败：" + e.getMessage(), e);
        }
        if (result == null || !result.isObject()) {
            throw new McpException(McpErrorCode.MCP_TOOL_CALL_FAILED,
                    "MCP 工具 " + toolName + " 的响应缺少 result（server=" + endpoint.label() + "）");
        }
        return flatten(result);
    }

    /** 把 {@code content[]} 摊平成一段文本；非文本块不展开，只在末尾计数 */
    private McpToolCallResult flatten(JsonNode result) {
        StringBuilder text = new StringBuilder();
        int nonTextBlocks = 0;
        JsonNode content = result.get("content");
        if (content != null && content.isArray()) {
            for (JsonNode block : content) {
                String type = McpJson.textOrNull(block, "type");
                if ("text".equals(type)) {
                    String value = McpJson.textOrNull(block, "text");
                    if (value != null) {
                        if (text.length() > 0) {
                            text.append('\n');
                        }
                        text.append(value);
                    }
                } else if (type != null) {
                    // image / resource / audio：内容可能是 base64，展开只会撑爆下游 prompt
                    nonTextBlocks++;
                }
            }
        }
        if (nonTextBlocks > 0) {
            if (text.length() > 0) {
                text.append('\n');
            }
            text.append("（另有 ").append(nonTextBlocks).append(" 个非文本内容块未展开）");
        }
        JsonNode structured = result.get("structuredContent");
        return new McpToolCallResult(
                text.toString(),
                structured == null || structured.isNull()
                        ? null : McpJson.PROTOCOL_MAPPER.convertValue(structured, Object.class),
                result.path("isError").asBoolean(false));
    }

    private static String protocolVersionOf(McpServerEndpoint endpoint) {
        return StringUtils.hasText(endpoint.protocolVersion()) ? endpoint.protocolVersion() : LATEST_VERSION;
    }
}
