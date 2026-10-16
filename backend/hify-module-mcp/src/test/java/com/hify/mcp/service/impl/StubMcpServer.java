package com.hify.mcp.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 用 JDK 自带的 {@link HttpServer} 起的最小 MCP 服务器桩。
 *
 * <p>刻意<b>不引任何测试依赖</b>（WireMock / MockWebServer）：我们要验证的是「我们自己的客户端
 * 是否按 MCP 规范说话」，用真 HTTP 服务器能覆盖到请求头、状态码、SSE 分帧这些真实行为，
 * 而依赖一个第三方模拟器反而要多维护一层它的行为差异。</p>
 *
 * <p>可模拟：JSON / SSE 两种响应形态、tools/list 翻页、会话 404 失效、超大响应、
 * 工具返回 {@code isError}、JSON-RPC error。</p>
 */
final class StubMcpServer implements AutoCloseable {

    enum Mode {
        /** 整体一个 application/json 文档 */
        JSON,
        /** text/event-stream，且故意在真响应前塞一条通知与一行注释 */
        SSE
    }

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpServer server;
    private final Set<String> issuedSessions = ConcurrentHashMap.newKeySet();
    private final List<JsonNode> receivedMessages = new CopyOnWriteArrayList<>();
    private final List<String> receivedProtocolVersions = new CopyOnWriteArrayList<>();
    private final List<String> receivedAuthHeaders = new CopyOnWriteArrayList<>();
    private final AtomicInteger initializeCount = new AtomicInteger();
    private final AtomicInteger toolsCallCount = new AtomicInteger();

    private volatile Mode mode = Mode.JSON;
    private volatile int listPages = 1;
    private volatile int toolsPerPage = 2;
    private volatile boolean toolIsError = false;
    private volatile int hugeTextChars = 0;
    private volatile boolean failToolsCallWithRpcError = false;
    private volatile boolean rejectSessionOnce = false;
    private volatile int toolsCallStatus = 200;

    StubMcpServer() throws IOException {
        this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        this.server.setExecutor(Executors.newCachedThreadPool(runnable -> {
            Thread thread = new Thread(runnable, "stub-mcp");
            thread.setDaemon(true);
            return thread;
        }));
        this.server.createContext("/mcp", this::handle);
        this.server.start();
    }

    String url() {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/mcp";
    }

    // ---------- 测试可读的观测点 ----------

    int initializeCount() {
        return initializeCount.get();
    }

    int toolsCallCount() {
        return toolsCallCount.get();
    }

    /** 收到的所有 JSON-RPC 消息（按到达顺序），用于断言通知是否发出、参数是否原样送达 */
    List<JsonNode> receivedMessages() {
        return receivedMessages;
    }

    JsonNode lastMessageOfMethod(String method) {
        return receivedMessages.stream()
                .filter(node -> method.equals(node.path("method").asText()))
                .reduce((first, second) -> second)
                .orElse(null);
    }

    int initializedNotificationCount() {
        return (int) receivedMessages.stream()
                .filter(node -> "notifications/initialized".equals(node.path("method").asText()))
                .count();
    }

    List<String> receivedProtocolVersions() {
        return receivedProtocolVersions;
    }

    List<String> receivedAuthHeaders() {
        return receivedAuthHeaders;
    }

    // ---------- 测试用的行为开关 ----------

    void setMode(Mode mode) {
        this.mode = mode;
    }

    /** tools/list 返回多少页（每页 {@code toolsPerPage} 个，最后一页 nextCursor 为空） */
    void setListPages(int listPages) {
        this.listPages = listPages;
    }

    void setToolsPerPage(int toolsPerPage) {
        this.toolsPerPage = toolsPerPage;
    }

    void setToolIsError(boolean toolIsError) {
        this.toolIsError = toolIsError;
    }

    /** 让 tools/call 的文本内容长到这个字符数，用于验证响应体上限 */
    void setHugeTextChars(int hugeTextChars) {
        this.hugeTextChars = hugeTextChars;
    }

    /** 让 tools/call 回 JSON-RPC error（-32602 Invalid params）而不是 result */
    void setFailToolsCallWithRpcError(boolean fail) {
        this.failToolsCallWithRpcError = fail;
    }

    /**
     * 下一次 {@code tools/call} 回 404 并销毁该会话，模拟服务器提前清理了会话。
     *
     * <p>刻意只在 tools/call 上触发：这样 404 发生在工具被真正执行<b>之前</b>，
     * 才能验证「重试不会把有副作用的工具跑两次」。</p>
     */
    void expireSessionOnceBeforeToolCall() {
        this.rejectSessionOnce = true;
    }

    void setToolsCallStatus(int status) {
        this.toolsCallStatus = status;
    }

    @Override
    public void close() {
        server.stop(0);
    }

    // ---------- 请求处理 ----------

    private void handle(HttpExchange exchange) throws IOException {
        try {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            JsonNode request = MAPPER.readTree(body);
            receivedMessages.add(request);

            String method = request.path("method").asText("");
            JsonNode id = request.get("id");
            String sessionId = exchange.getRequestHeaders().getFirst("Mcp-Session-Id");
            String protocolVersion = exchange.getRequestHeaders().getFirst("MCP-Protocol-Version");
            String auth = exchange.getRequestHeaders().getFirst("X-Api-Key");
            if (protocolVersion != null) {
                receivedProtocolVersions.add(protocolVersion);
            }
            if (auth != null) {
                receivedAuthHeaders.add(auth);
            }

            if ("initialize".equals(method)) {
                initializeCount.incrementAndGet();
                String session = "sess-" + UUID.randomUUID();
                issuedSessions.add(session);
                exchange.getResponseHeaders().set("Mcp-Session-Id", session);
                ObjectNode result = MAPPER.createObjectNode();
                result.put("protocolVersion", request.path("params").path("protocolVersion")
                        .asText("2025-06-18"));
                result.putObject("capabilities").putObject("tools");
                result.putObject("serverInfo").put("name", "stub-server").put("version", "9.9.9");
                respond(exchange, id, result, 200);
                return;
            }

            // 除 initialize 外的请求都必须带一个我们发过的会话 id
            if (sessionId != null && !issuedSessions.contains(sessionId)) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }

            if ("notifications/initialized".equals(method)) {
                exchange.sendResponseHeaders(202, -1);
                exchange.close();
                return;
            }
            if ("tools/list".equals(method)) {
                respond(exchange, id, listResult(request.path("params").path("cursor").asText(null)), 200);
                return;
            }
            if ("tools/call".equals(method)) {
                // 会话失效模拟：在工具真正被执行之前就回 404，所以「重试」不会造成工具被跑两次
                if (rejectSessionOnce && sessionId != null) {
                    rejectSessionOnce = false;
                    issuedSessions.remove(sessionId);
                    exchange.sendResponseHeaders(404, -1);
                    exchange.close();
                    return;
                }
                toolsCallCount.incrementAndGet();
                if (toolsCallStatus != 200) {
                    byte[] payload = "{\"error\":\"boom\"}".getBytes(StandardCharsets.UTF_8);
                    exchange.sendResponseHeaders(toolsCallStatus, payload.length);
                    try (OutputStream out = exchange.getResponseBody()) {
                        out.write(payload);
                    }
                    return;
                }
                if (failToolsCallWithRpcError) {
                    respondError(exchange, id, -32602, "Invalid params: missing required 'city'");
                    return;
                }
                respond(exchange, id, callResult(), 200);
                return;
            }

            respondError(exchange, id, -32601, "Method not found: " + method);
        } catch (RuntimeException e) {
            // 桩服务器内部出错时不要让连接悬着，否则客户端会一直等到读超时
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        }
    }

    private ObjectNode listResult(String cursor) {
        int page = cursor == null || cursor.isBlank() ? 0 : Integer.parseInt(cursor);
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode tools = result.putArray("tools");
        for (int i = 0; i < toolsPerPage; i++) {
            String name = "tool_p" + page + "_" + i;
            ObjectNode tool = tools.addObject();
            tool.put("name", name);
            tool.put("title", "工具 " + name);
            tool.put("description", "第 " + page + " 页的第 " + i + " 个工具");
            ObjectNode schema = tool.putObject("inputSchema");
            schema.put("type", "object");
            schema.putObject("properties").putObject("city").put("type", "string");
            schema.putArray("required").add("city");
        }
        // 最后一页不带 nextCursor，客户端据此停下
        if (page < listPages - 1) {
            result.put("nextCursor", String.valueOf(page + 1));
        }
        return result;
    }

    private ObjectNode callResult() {
        ObjectNode result = MAPPER.createObjectNode();
        ArrayNode content = result.putArray("content");
        String text = hugeTextChars > 0 ? "x".repeat(hugeTextChars) : "北京今天晴，18℃";
        content.addObject().put("type", "text").put("text", text);
        // 一个非文本块：客户端应该只计数、不展开
        content.addObject().put("type", "image").put("data", "aGVsbG8=").put("mimeType", "image/png");
        result.putObject("structuredContent").put("temperature", 18).put("city", "北京");
        if (toolIsError) {
            result.put("isError", true);
        }
        return result;
    }

    private void respond(HttpExchange exchange, JsonNode id, JsonNode result, int status) throws IOException {
        ObjectNode message = MAPPER.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.set("id", id);
        message.set("result", result);
        write(exchange, message, status);
    }

    private void respondError(HttpExchange exchange, JsonNode id, int code, String text) throws IOException {
        ObjectNode message = MAPPER.createObjectNode();
        message.put("jsonrpc", "2.0");
        message.set("id", id);
        ObjectNode error = message.putObject("error");
        error.put("code", code);
        error.put("message", text);
        write(exchange, message, 200);
    }

    private void write(HttpExchange exchange, ObjectNode message, int status) throws IOException {
        byte[] payload;
        if (mode == Mode.SSE) {
            // 故意混入注释行与一条服务器主动通知：客户端必须按 id 认领，而不是读第一条就返回
            StringBuilder stream = new StringBuilder();
            stream.append(": keep-alive\n\n");
            stream.append("event: message\n");
            stream.append("data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/message\",\"params\":{}}\n\n");
            stream.append("event: message\n");
            stream.append("data: ").append(MAPPER.writeValueAsString(message)).append("\n\n");
            payload = stream.toString().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/event-stream");
        } else {
            payload = MAPPER.writeValueAsBytes(message);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
        }
        exchange.sendResponseHeaders(status, payload.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(payload);
        }
    }
}
