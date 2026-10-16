package com.hify.mcp.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.hify.mcp.enums.McpAuthTypeEnum;
import com.hify.mcp.enums.McpTransportEnum;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpSession;
import com.hify.mcp.service.McpToolCallResult;
import com.hify.mcp.service.McpToolDefinition;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.assertj.core.api.InstanceOfAssertFactories;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * MCP 客户端的契约测试：对着真 HTTP 服务器桩跑，验证我们按规范说话。
 *
 * <p>这是本次改动风险最集中的地方——协议细节（会话头、SSE 分帧、404 重建、翻页）错一点，
 * 表现为「连不上某个 MCP 服务器」而不是编译失败，所以先在这里锁住行为。</p>
 */
@DisplayName("MCP 协议客户端")
class McpProtocolClientTest {

    private static final int DEFAULT_MAX_BYTES = 1024 * 1024;

    private StubMcpServer server;
    private McpProtocolClient client;

    @BeforeEach
    void setUp() throws IOException {
        server = new StubMcpServer();
        client = newClient(DEFAULT_MAX_BYTES);
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.close();
        }
    }

    private McpProtocolClient newClient(int maxResponseBytes) {
        McpHttpClient http = new McpHttpClient(2_000, 5_000, maxResponseBytes);
        return new McpProtocolClient(http, 1800);
    }

    private McpServerEndpoint endpoint() {
        return new McpServerEndpoint(1L, "桩服务器", server.url(), McpTransportEnum.STREAMABLE_HTTP,
                "2025-06-18", McpAuthTypeEnum.NONE, null, null);
    }

    // ---------- 握手 ----------

    @Test
    @DisplayName("握手：取到会话 id 与 serverInfo，并发出 notifications/initialized")
    void handshakeNegotiatesSessionAndNotifies() {
        McpSession session = client.handshake(endpoint());

        assertThat(session.sessionId()).startsWith("sess-");
        assertThat(session.protocolVersion()).isEqualTo("2025-06-18");
        assertThat(session.serverName()).isEqualTo("stub-server");
        assertThat(session.serverVersion()).isEqualTo("9.9.9");
        assertThat(server.initializedNotificationCount()).isEqualTo(1);

        JsonNode initialize = server.lastMessageOfMethod("initialize");
        assertThat(initialize.path("params").path("protocolVersion").asText()).isEqualTo("2025-06-18");
        assertThat(initialize.path("params").path("clientInfo").path("name").asText()).isEqualTo("hify");
        // 声明「不需要任何能力」，避免服务器反向推通知
        assertThat(initialize.path("params").path("capabilities").isObject()).isTrue();
    }

    @Test
    @DisplayName("握手：MCP-Protocol-Version 头只在握手之后带，initialize 本身不带")
    void protocolVersionHeaderOnlyAfterHandshake() {
        client.handshake(endpoint());

        // 整轮只有 notifications/initialized 带了协议版本头（initialize 不能带）
        assertThat(server.receivedProtocolVersions()).containsExactly("2025-06-18");
    }

    @Test
    @DisplayName("握手：服务器连不上时报 9003 而不是 9004")
    void unreachableServerMapsTo9003() {
        StubMcpServer dead = null;
        String deadUrl;
        try {
            dead = new StubMcpServer();
            deadUrl = dead.url();
        } catch (IOException e) {
            throw new IllegalStateException(e);
        } finally {
            if (dead != null) {
                dead.close();
            }
        }
        McpServerEndpoint endpoint = new McpServerEndpoint(9L, "已关闭", deadUrl,
                McpTransportEnum.STREAMABLE_HTTP, "2025-06-18", McpAuthTypeEnum.NONE, null, null);

        assertThatThrownBy(() -> client.handshake(endpoint))
                .isInstanceOf(McpException.class)
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9003);
    }

    // ---------- tools/list ----------

    @Test
    @DisplayName("tools/list：解析 application/json 响应")
    void listToolsOverJson() {
        List<McpToolDefinition> tools = client.listTools(endpoint());

        assertThat(tools).hasSize(2);
        McpToolDefinition first = tools.get(0);
        assertThat(first.name()).isEqualTo("tool_p0_0");
        assertThat(first.title()).isEqualTo("工具 tool_p0_0");
        assertThat(first.inputSchema()).containsEntry("type", "object");
        assertThat(first.inputSchema()).containsKey("properties");
        assertThat(first.outputSchema()).isNull();
    }

    @Test
    @DisplayName("tools/list：解析 SSE 响应，跳过注释行与服务器主动推的通知")
    void listToolsOverSse() {
        server.setMode(StubMcpServer.Mode.SSE);

        List<McpToolDefinition> tools = client.listTools(endpoint());

        assertThat(tools).extracting(McpToolDefinition::name)
                .containsExactly("tool_p0_0", "tool_p0_1");
    }

    @Test
    @DisplayName("tools/list：跟 nextCursor 翻页到最后一页（无 nextCursor 即停）")
    void listToolsFollowsCursor() {
        server.setListPages(3);
        server.setToolsPerPage(2);

        List<McpToolDefinition> tools = client.listTools(endpoint());

        assertThat(tools).hasSize(6);
        assertThat(tools).extracting(McpToolDefinition::name).contains("tool_p2_1");
        // 最后一次 tools/list 带的是最后一页的游标，而不是再翻一页
        assertThat(server.lastMessageOfMethod("tools/list").path("params").path("cursor").asText())
                .isEqualTo("2");
    }

    @Test
    @DisplayName("会话缓存：连续两次调用只握手一次")
    void sessionIsCachedAcrossCalls() {
        client.listTools(endpoint());
        client.listTools(endpoint());

        assertThat(server.initializeCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("会话缓存：invalidate 之后重新握手")
    void invalidateDropsCachedSession() {
        client.listTools(endpoint());
        client.invalidate(1L);
        client.listTools(endpoint());

        assertThat(server.initializeCount()).isEqualTo(2);
    }

    // ---------- tools/call ----------

    @Test
    @DisplayName("tools/call：拼接文本块，非文本块只计数，structuredContent 原样带出")
    void callToolFlattensContent() {
        McpToolCallResult result = client.callTool(endpoint(), "weather", Map.of("city", "北京"));

        assertThat(result.text()).contains("北京今天晴，18℃");
        assertThat(result.text()).contains("（另有 1 个非文本内容块未展开）");
        assertThat(result.isError()).isFalse();
        assertThat(result.structured()).asInstanceOf(InstanceOfAssertFactories.MAP)
                .containsEntry("city", "北京")
                .containsEntry("temperature", 18);
    }

    @Test
    @DisplayName("tools/call：isError 是正常输出，不抛异常（交给条件分支路由）")
    void toolLevelErrorIsNotAnException() {
        server.setToolIsError(true);

        McpToolCallResult result = client.callTool(endpoint(), "weather", Map.of());

        assertThat(result.isError()).isTrue();
    }

    @Test
    @DisplayName("tools/call：参数原样送达服务器")
    void callToolSendsArguments() {
        client.callTool(endpoint(), "weather", Map.of("city", "上海", "days", 3L));

        JsonNode call = server.lastMessageOfMethod("tools/call");
        assertThat(call.path("params").path("name").asText()).isEqualTo("weather");
        assertThat(call.path("params").path("arguments").path("city").asText()).isEqualTo("上海");
        assertThat(call.path("params").path("arguments").path("days").isIntegralNumber()).isTrue();
    }

    @Test
    @DisplayName("tools/call：数字参数必须以 JSON 数字上线，不能被全局 ObjectMapper 写成字符串")
    void longArgumentsStayNumericOnTheWire() {
        client.callTool(endpoint(), "weather", Map.of("days", 2L, "ratio", 0.5d, "verbose", true));

        JsonNode arguments = server.lastMessageOfMethod("tools/call").path("params").path("arguments");
        // 全局 ObjectMapper（JacksonConfig）给 Long 注册了 ToStringSerializer，好让雪花 ID 在前端不丢精度；
        // 协议层一旦复用它，days 就会变成 TextNode("2")，服务器按 JSON Schema 校验直接报类型错。
        // 断言必须用 isIntegralNumber 而不是 asInt —— 后者会把 "2" 也解析成 2，看不出问题。
        assertThat(arguments.path("days").isIntegralNumber()).isTrue();
        assertThat(arguments.path("ratio").isDouble()).isTrue();
        assertThat(arguments.path("verbose").isBoolean()).isTrue();
    }

    @Test
    @DisplayName("tools/call：服务器回 JSON-RPC error 映射成 9006（工具调用失败），不是 9004")
    void jsonRpcErrorOnCallToolMapsTo9006() {
        server.setFailToolsCallWithRpcError(true);

        assertThatThrownBy(() -> client.callTool(endpoint(), "weather", Map.of()))
                .isInstanceOf(McpException.class)
                .hasMessageContaining("Invalid params")
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9006);
    }

    @Test
    @DisplayName("tools/call：非 2xx 状态映射成 9004")
    void nonSuccessStatusMapsTo9004() {
        server.setToolsCallStatus(500);

        assertThatThrownBy(() -> client.callTool(endpoint(), "weather", Map.of()))
                .isInstanceOf(McpException.class)
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9004);
    }

    @Test
    @DisplayName("会话失效：带会话的请求收到 404 后重新握手并重试一次，且工具最终只被执行一次")
    void callToolRehandshakesOn404() {
        server.expireSessionOnceBeforeToolCall();

        McpToolCallResult result = client.callTool(endpoint(), "weather", Map.of("city", "北京"));

        assertThat(result.text()).contains("北京今天晴");
        // 重建过一次会话
        assertThat(server.initializeCount()).isEqualTo(2);
        // 关键安全属性：被 404 拒绝的那次没有真的执行工具，所以「重试」不会造成重复副作用
        assertThat(server.toolsCallCount()).isEqualTo(1);
    }

    @Test
    @DisplayName("响应体上限：超限报 9007，且不是在读完整个响应之后才判断")
    void oversizedResponseIsRejected() {
        McpProtocolClient tinyLimitClient = newClient(1024);
        server.setHugeTextChars(50_000);

        assertThatThrownBy(() -> tinyLimitClient.callTool(endpoint(), "weather", Map.of()))
                .isInstanceOf(McpException.class)
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9007);
    }

    // ---------- 认证头 ----------

    @Test
    @DisplayName("认证头：按配置发出，值取解密后的明文")
    void authHeaderIsSent() {
        McpServerEndpoint withAuth = new McpServerEndpoint(2L, "带认证", server.url(),
                McpTransportEnum.STREAMABLE_HTTP, "2025-06-18", McpAuthTypeEnum.HEADER,
                "X-Api-Key", "secret-123");

        client.callTool(withAuth, "weather", Map.of());

        assertThat(server.receivedAuthHeaders()).isNotEmpty().containsOnly("secret-123");
    }

    @Test
    @DisplayName("认证头：authType=NONE 时不发任何自定义头")
    void noAuthHeaderWhenNone() {
        client.callTool(endpoint(), "weather", Map.of());

        assertThat(server.receivedAuthHeaders()).isEmpty();
    }

    // ---------- 端点校验 ----------

    @Test
    @DisplayName("端点校验：非 http/https 与带 userinfo 的地址都报 9009")
    void invalidEndpointsAreRejected() {
        McpServerEndpoint ftp = new McpServerEndpoint(3L, "ftp", "ftp://example.com/mcp",
                McpTransportEnum.STREAMABLE_HTTP, "2025-06-18", McpAuthTypeEnum.NONE, null, null);
        assertThatThrownBy(() -> client.handshake(ftp))
                .isInstanceOf(McpException.class)
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9009);

        McpServerEndpoint userInfo = new McpServerEndpoint(4L, "userinfo",
                "http://user:pass@example.com/mcp", McpTransportEnum.STREAMABLE_HTTP,
                "2025-06-18", McpAuthTypeEnum.NONE, null, null);
        assertThatThrownBy(() -> client.handshake(userInfo))
                .isInstanceOf(McpException.class)
                .extracting(e -> ((McpException) e).getErrorCode())
                .isEqualTo(9009);
    }
}
