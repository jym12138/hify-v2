package com.hify.mcp.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.hify.mcp.enums.McpErrorCode;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.exception.McpJsonRpcException;
import com.hify.mcp.exception.McpSessionExpiredException;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * MCP 的 Streamable HTTP 传输层：把「一个 JSON-RPC 请求」发出去，把「一个 JSON-RPC 消息」收回来。
 *
 * <p>这一层只认 JSON-RPC 信封（jsonrpc / id / method / params / result / error），不懂 initialize、
 * tools/list 这些方法的语义——那些在 {@link McpProtocolClient}。</p>
 *
 * <h3>请求头</h3>
 * <ul>
 *   <li>{@code Content-Type: application/json}（Streamable HTTP 规定请求体必须是单个 JSON-RPC 消息）</li>
 *   <li>{@code Accept: application/json, text/event-stream}：<b>两个都要列</b>，服务器据此决定用哪种方式回。
 *       只写 application/json 会让部分服务器直接 406。</li>
 *   <li>{@code Mcp-Session-Id}：握手后回带，服务器靠它认会话</li>
 *   <li>{@code MCP-Protocol-Version}：仅握手<b>之后</b>的请求需要；initialize 本身不能带</li>
 * </ul>
 *
 * <h3>响应分流</h3>
 * <p>按 {@code Content-Type} 决定是整体解析 JSON，还是当 SSE 流逐事件解析（见 {@link McpSseParser}）。
 * 用 {@code BodyHandlers.ofInputStream()} 而不是 {@code ofString()}：一来响应头在读到响应体之前就可用
 * （握手要靠响应头拿 {@code Mcp-Session-Id}），二来可以在读的过程中卡大小上限。</p>
 *
 * <h3>安全</h3>
 * <p>{@code Redirect.NEVER} 是这里唯一的、也是最关键的一道防护：默认跟随 302 时，攻击者只要有一台
 * 公网机器跳转到内网地址，就能绕开所有地址校验。其余为仅允许 http/https、拒绝带 userinfo 的 URL、
 * 连接/读取超时、响应体上限。</p>
 *
 * <p><b>刻意不套 {@code SsrfGuard}</b>：它的语义是无条件拒绝内网/环回地址、白名单只能进一步收紧
 * （见 {@code SsrfGuard.java}），而 MCP 服务器绝大多数就部署在内网私有 IP 上，套上会开箱即用不可用。
 * 这与 {@code llm_provider.base_url} 由用户在页面自由填写的现状一致（全平台只做 {@code StpUtil.checkLogin()}，
 * 无接口级角色校验）。<b>若将来把「MCP 服务管理」收敛为管理员专属，应同时补回 {@code SsrfGuard}。</b></p>
 */
@Slf4j
@Component
public class McpHttpClient {

    private static final int DEFAULT_CONNECT_TIMEOUT_MS = 10_000;
    private static final int DEFAULT_READ_TIMEOUT_MS = 60_000;
    private static final int DEFAULT_MAX_RESPONSE_BYTES = 1024 * 1024;

    private static final String SESSION_HEADER = "Mcp-Session-Id";
    private static final String PROTOCOL_VERSION_HEADER = "MCP-Protocol-Version";
    private static final String JSONRPC_VERSION = "2.0";

    /** 错误信息里附带的响应体片段长度：够定位问题，又不会把整页 HTML 灌进日志 */
    private static final int ERROR_SNIPPET_BYTES = 512;

    private final int maxResponseBytes;
    private final Duration readTimeout;
    private final HttpClient httpClient;
    private final AtomicInteger idSequence = new AtomicInteger(1);

    public McpHttpClient(
            @Value("${hify.mcp.connect-timeout-ms:" + DEFAULT_CONNECT_TIMEOUT_MS + "}") int connectTimeoutMs,
            @Value("${hify.mcp.read-timeout-ms:" + DEFAULT_READ_TIMEOUT_MS + "}") int readTimeoutMs,
            @Value("${hify.mcp.max-response-bytes:" + DEFAULT_MAX_RESPONSE_BYTES + "}") int maxResponseBytes) {
        this.maxResponseBytes = maxResponseBytes;
        this.readTimeout = Duration.ofMillis(readTimeoutMs);
        // 连接池由 JDK HttpClient 自己管，全应用复用一个实例即可（每个实例各自持有一份线程池与连接池）
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(connectTimeoutMs))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    /** 一次 JSON-RPC 往返的结果 */
    public record McpResponse(String sessionId, JsonNode result) {
    }

    /**
     * 发一个 JSON-RPC 请求并等它的响应。
     *
     * @param session 握手前传 null（只有 initialize 是这样）；之后传缓存的会话
     * @return 响应头里可能带着服务器新分配的 session id，以及 JSON-RPC 的 {@code result}
     * @throws McpSessionExpiredException 带了 session id 却收到 404：服务器已销毁该会话，需重新握手
     * @throws McpJsonRpcException        服务器回了 JSON-RPC {@code error} 对象
     */
    public McpResponse request(McpServerEndpoint endpoint, McpSession session, String method,
                               Map<String, Object> params) {
        int id = idSequence.getAndIncrement();
        HttpRequest request = buildRequest(endpoint, session, method, params, id);
        HttpResponse<InputStream> response = send(endpoint, request, method);
        int status = response.statusCode();
        String newSessionId = response.headers().firstValue(SESSION_HEADER).orElse(null);

        // 202 Accepted：服务器接受了通知类消息但不回内容（规范允许对任何请求都这么答）
        if (status == 202 || status == 204) {
            closeQuietly(response);
            return new McpResponse(newSessionId, null);
        }
        // 404 + 带过会话 id ⇒ 会话已失效（规范 2025-06-18 §Session Management 明确要求回 404）。
        // 只有「带了会话」才这么解读：无状态服务器回 404 只是普通的路径不存在。
        if (status == 404 && session != null && session.sessionId() != null) {
            closeQuietly(response);
            throw new McpSessionExpiredException(
                    "MCP 会话已失效（HTTP 404），需重新握手: server=" + endpoint.label());
        }
        if (status < 200 || status >= 300) {
            String snippet = BoundedInputStream.readSnippet(response.body(), ERROR_SNIPPET_BYTES);
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP 请求 " + method + " 失败：HTTP " + status + " " + compact(snippet)
                            + "（server=" + endpoint.label() + "）");
        }
        return new McpResponse(newSessionId, readResult(response, endpoint, method, id));
    }

    /**
     * 发一个 JSON-RPC 通知（无 id，服务器不回内容）。
     *
     * <p>目前只有 {@code notifications/initialized} 用得到。规范对通知的应答是 202，但也有实现回
     * 200 + 空体，所以这里只要求 2xx，且不解析响应体。</p>
     */
    public void notify(McpServerEndpoint endpoint, McpSession session, String method,
                       Map<String, Object> params) {
        HttpRequest request = buildRequest(endpoint, session, method, params, null);
        HttpResponse<InputStream> response = send(endpoint, request, method);
        int status = response.statusCode();
        // 与 request 同一条规则：带过会话 id 却收到 404，就是会话没了，而不是「通知格式不对」
        if (status == 404 && session != null && session.sessionId() != null) {
            closeQuietly(response);
            throw new McpSessionExpiredException(
                    "MCP 会话已失效（HTTP 404），需重新握手: server=" + endpoint.label());
        }
        if (status < 200 || status >= 300) {
            String snippet = BoundedInputStream.readSnippet(response.body(), ERROR_SNIPPET_BYTES);
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP 通知 " + method + " 失败：HTTP " + status + " " + compact(snippet)
                            + "（server=" + endpoint.label() + "）");
        }
        closeQuietly(response);
    }

    private HttpRequest buildRequest(McpServerEndpoint endpoint, McpSession session, String method,
                                     Map<String, Object> params, Integer id) {
        URI uri = parseUri(endpoint);

        ObjectNode body = McpJson.PROTOCOL_MAPPER.createObjectNode();
        body.put("jsonrpc", JSONRPC_VERSION);
        if (id != null) {
            body.put("id", id);
        }
        body.put("method", method);
        if (params != null) {
            // 用协议专用 mapper：全局那个会把 Long 写成字符串（防雪花 ID 丢精度的前端约定），
            // 数字参数一变字符串，服务器按 JSON Schema 校验就报类型错（见 McpJson.PROTOCOL_MAPPER）
            body.set("params", McpJson.PROTOCOL_MAPPER.valueToTree(params));
        }

        HttpRequest.Builder builder = HttpRequest.newBuilder(uri)
                .timeout(readTimeout)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body.toString(), StandardCharsets.UTF_8));

        if (session != null && session.sessionId() != null) {
            builder.header(SESSION_HEADER, session.sessionId());
        }
        if (session != null && session.protocolVersion() != null) {
            builder.header(PROTOCOL_VERSION_HEADER, session.protocolVersion());
        }
        if (endpoint.hasAuth()) {
            builder.header(endpoint.authHeaderName(), endpoint.authHeaderValue());
        }
        return builder.build();
    }

    private HttpResponse<InputStream> send(McpServerEndpoint endpoint, HttpRequest request, String method) {
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new McpException(McpErrorCode.MCP_SERVER_UNREACHABLE,
                    "调用 MCP 服务器被中断: server=" + endpoint.label() + ", method=" + method, e);
        } catch (IOException e) {
            // 连不上 / DNS 失败 / 读超时（HttpTimeoutException 也在这里）
            throw new McpException(McpErrorCode.MCP_SERVER_UNREACHABLE,
                    "无法连接 MCP 服务器 " + endpoint.label() + "：" + describe(e), e);
        }
    }

    /**
     * IOException 的 {@code getMessage()} 可能是 null（连接被拒的 {@code ConnectException} 就是，
     * JDK 只在有 cause 时才带描述）。直接拼会把「连不上」这条本来最需要看清的错误，变成用户看到的
     * 「无法连接 MCP 服务器 xxx：null」，所以兜底成异常类名。
     */
    private static String describe(IOException e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }

    private JsonNode readResult(HttpResponse<InputStream> response, McpServerEndpoint endpoint,
                                String method, int id) {
        String label = endpoint.label() + " " + method;
        JsonNode message = readMessage(response, label, id);
        if (message == null) {
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP 响应不是合法的 JSON-RPC 消息（" + label + "）");
        }
        JsonNode error = message.get("error");
        if (error != null && !error.isNull()) {
            int code = error.path("code").asInt(-32603);
            String text = error.path("message").asText("未提供错误描述");
            throw new McpJsonRpcException(code, text + "（" + label + "）");
        }
        if (!message.has("result")) {
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP 响应既没有 result 也没有 error（" + label + "）");
        }
        return message.get("result");
    }

    /** 按 Content-Type 分流：SSE 流逐事件找 id 匹配的那条，否则整体当一个 JSON 文档解析 */
    private JsonNode readMessage(HttpResponse<InputStream> response, String label, int id) {
        String contentType = response.headers().firstValue("Content-Type").orElse("");
        try (InputStream stream = response.body()) {
            if (contentType.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
                JsonNode matched = McpSseParser.readResponse(stream, McpJson.PROTOCOL_MAPPER, id,
                        maxResponseBytes, label);
                if (matched == null) {
                    throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                            "MCP 的 SSE 流已结束，但始终没收到 id=" + id + " 的响应（" + label + "）");
                }
                return matched;
            }
            byte[] payload = BoundedInputStream.readAll(stream, maxResponseBytes, label);
            return McpJson.PROTOCOL_MAPPER.readTree(payload);
        } catch (JsonProcessingException e) {
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "MCP 响应不是合法 JSON（" + label + "）：" + e.getOriginalMessage(), e);
        } catch (IOException e) {
            throw new McpException(McpErrorCode.MCP_PROTOCOL_ERROR,
                    "读取 MCP 响应失败（" + label + "）：" + describe(e), e);
        }
    }

    private URI parseUri(McpServerEndpoint endpoint) {
        String raw = endpoint.endpointUrl() == null ? "" : endpoint.endpointUrl().trim();
        URI uri;
        try {
            uri = URI.create(raw);
        } catch (IllegalArgumentException e) {
            throw new McpException(McpErrorCode.MCP_ENDPOINT_INVALID,
                    "MCP 端点地址不是合法 URL: " + raw);
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"http".equals(scheme) && !"https".equals(scheme)) {
            throw new McpException(McpErrorCode.MCP_ENDPOINT_INVALID,
                    "MCP 端点只支持 http/https，当前为: " + raw);
        }
        if (uri.getHost() == null || uri.getHost().isBlank()) {
            throw new McpException(McpErrorCode.MCP_ENDPOINT_INVALID,
                    "MCP 端点缺少主机名: " + raw);
        }
        // 带 userinfo 的 URL 会把凭据写进日志/异常信息，而且 JDK HttpClient 也不会当成认证头发出去
        if (uri.getUserInfo() != null) {
            throw new McpException(McpErrorCode.MCP_ENDPOINT_INVALID,
                    "MCP 端点不能携带 user:pass@，请改用认证头: " + uri.getHost());
        }
        return uri;
    }

    /** 错误响应体折成一行，避免把服务器返回的整页 HTML 塞进日志 */
    private static String compact(String snippet) {
        if (snippet == null || snippet.isBlank()) {
            return "";
        }
        String compacted = snippet.replaceAll("\\s+", " ").trim();
        return compacted.length() > 200 ? compacted.substring(0, 200) + "..." : compacted;
    }

    private static void closeQuietly(HttpResponse<InputStream> response) {
        try {
            response.body().close();
        } catch (IOException e) {
            log.debug("关闭 MCP 响应流失败: {}", e.getMessage());
        }
    }
}
