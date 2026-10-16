package com.hify.mcp.service.impl;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.hify.mcp.domain.McpServer;
import com.hify.mcp.domain.McpTool;
import com.hify.mcp.enums.McpAuthTypeEnum;
import com.hify.mcp.enums.McpTransportEnum;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.mapper.McpToolMapper;
import com.hify.mcp.service.McpClient;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpServerService;
import com.hify.mcp.service.McpToolCallResult;
import com.hify.mcp.enums.McpErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.io.IOException;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link McpToolServiceImpl#callTool} 的参数归一化与前置校验。
 *
 * <p>归一化是画布与服务器之间的类型契约：前端表单里每个值都是字符串，
 * 而服务器的 JSON Schema 多半会严格校验类型。这里逐类型钉住转换结果，
 * 避免「服务器报 integer 收到 string」这类只有联调时才暴露的问题。</p>
 */
@ExtendWith(MockitoExtension.class)
class McpToolServiceImplTest {

    @Mock
    private McpToolMapper toolMapper;

    @Mock
    private McpServerService serverService;

    @Mock
    private McpClient mcpClient;

    private McpToolServiceImpl service;

    @BeforeEach
    void setUp() {
        service = new McpToolServiceImpl(toolMapper, serverService, mcpClient);
    }

    private McpTool stubTool(Map<String, Object> properties) {
        return stubToolWith(schemaOf(properties));
    }

    private static Map<String, Object> schemaOf(Map<String, Object> properties) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        return schema;
    }

    private McpTool stubToolWith(Map<String, Object> schema) {
        McpServer server = new McpServer();
        server.setId(1L);
        server.setName("桩服务器");
        server.setStatus("ENABLED");
        when(serverService.getExisting(1L)).thenReturn(server);

        McpTool tool = new McpTool();
        tool.setServerId(1L);
        tool.setToolName("t");
        tool.setStatus("ENABLED");
        tool.setInputSchema(schema);
        when(toolMapper.selectOne(any())).thenReturn(tool);
        when(serverService.toEndpoint(server)).thenReturn(new McpServerEndpoint(
                1L, "桩服务器", "http://127.0.0.1:9000/mcp", null, "2025-06-18", null, null, null));
        return tool;
    }

    /** 抓取真正发给 MCP 服务器的入参 */
    private Map<String, Object> capturedArguments(Map<String, Object> arguments) {
        when(mcpClient.callTool(any(), eq("t"), any()))
                .thenReturn(new McpToolCallResult("ok", null, false));
        service.callTool(1L, "t", arguments);

        @SuppressWarnings("unchecked")
        ArgumentCaptor<Map<String, Object>> captor = ArgumentCaptor.forClass(Map.class);
        verify(mcpClient).callTool(any(), eq("t"), captor.capture());
        return captor.getValue();
    }

    @Test
    @DisplayName("按 inputSchema 把字符串参数转成 integer / number / boolean")
    void normalizesScalarTypes() {
        stubTool(Map.of(
                "days", Map.of("type", "integer"),
                "ratio", Map.of("type", "number"),
                "verbose", Map.of("type", "boolean")));

        Map<String, Object> sent = capturedArguments(Map.of(
                "days", "2", "ratio", "0.5", "verbose", "true"));

        assertThat(sent)
                .containsEntry("days", 2L)
                .containsEntry("ratio", 0.5d)
                .containsEntry("verbose", Boolean.TRUE);
    }

    @Test
    @DisplayName("object / array 的 JSON 文本解析回真结构")
    void normalizesComplexTypes() {
        stubTool(Map.of(
                "filters", Map.of("type", "object"),
                "tags", Map.of("type", "array")));

        Map<String, Object> sent = capturedArguments(Map.of(
                "filters", "{\"status\":\"open\",\"limit\":5}",
                "tags", "[\"a\",\"b\"]"));

        assertThat(sent.get("filters")).isInstanceOf(Map.class)
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.MAP)
                .containsEntry("status", "open");
        assertThat(sent.get("tags")).isEqualTo(java.util.List.of("a", "b"));
    }

    @Test
    @DisplayName("string 原样透传，已解析出的真类型不被再动一遍")
    void keepsStringsAndResolvedValues() {
        stubTool(Map.of(
                "city", Map.of("type", "string"),
                "days", Map.of("type", "integer")));

        Map<String, Object> arguments = new HashMap<>();
        arguments.put("city", "北京");
        arguments.put("days", 7L); // 变量表达式解析出来的真数字

        Map<String, Object> sent = capturedArguments(arguments);

        assertThat(sent).containsEntry("city", "北京").containsEntry("days", 7L);
    }

    @Test
    @DisplayName("转不了的值原样透传，不猜")
    void leavesUnconvertibleValuesAlone() {
        stubTool(Map.of("days", Map.of("type", "integer")));

        Map<String, Object> sent = capturedArguments(Map.of("days", "{{inputs.count}}"));

        // 服务器会给出可读的报错，比在这里猜成 null 好
        assertThat(sent).containsEntry("days", "{{inputs.count}}");
    }

    @Test
    @DisplayName("可空类型取第一个非 null 的 type")
    void resolvesNullableTypeUnion() {
        stubTool(Map.of("days", Map.of("type", java.util.List.of("integer", "null"))));

        assertThat(capturedArguments(Map.of("days", "3"))).containsEntry("days", 3L);
    }

    @Test
    @DisplayName("用真实落库的 schema（Jackson 反序列化产物）归一化同样生效")
    void normalizesAgainstDeserializedSchema() throws Exception {
        String json = """
                {"type":"object","required":["city"],"properties":{
                  "city":{"type":"string","description":"城市名，如 北京"},
                  "days":{"type":"integer","description":"预报天数"},
                  "unit":{"enum":["c","f"],"type":"string","description":"温度单位"},
                  "verbose":{"type":"boolean","description":"是否返回详细说明"}}}
                """;
        @SuppressWarnings("unchecked")
        Map<String, Object> schema = new ObjectMapper().readValue(json, Map.class);
        stubToolWith(schema);

        Map<String, Object> sent = capturedArguments(Map.of(
                "city", "北京", "days", "2", "unit", "c", "verbose", "true"));

        assertThat(sent)
                .containsEntry("days", 2L)
                .containsEntry("verbose", Boolean.TRUE)
                .containsEntry("unit", "c");
    }

    @Test
    @DisplayName("归一化出的数字要以数字形式真上线（端到端：归一化 → 序列化 → 桩服务器）")
    void normalizedNumbersReachTheServerAsNumbers() throws IOException {
        // 这个用例存在的理由：只断言「传给 McpClient 的 Map 里是 2L」是看不出问题的——
        // 报文序列化那一步复用了全局 ObjectMapper（Long → String），会把 2L 写成 "2"。
        // 所以这里换成真协议客户端 + 真 HTTP 桩服务器，把整条链路钉住。
        try (StubMcpServer stub = new StubMcpServer()) {
            McpServer server = new McpServer();
            server.setId(1L);
            server.setName("桩服务器");
            server.setStatus("ENABLED");
            when(serverService.getExisting(1L)).thenReturn(server);
            when(serverService.toEndpoint(server)).thenReturn(new McpServerEndpoint(
                    1L, "桩服务器", stub.url(), McpTransportEnum.STREAMABLE_HTTP,
                    "2025-06-18", McpAuthTypeEnum.NONE, null, null));

            McpTool tool = new McpTool();
            tool.setServerId(1L);
            tool.setToolName("t");
            tool.setStatus("ENABLED");
            tool.setInputSchema(schemaOf(Map.of(
                    "days", Map.of("type", "integer"),
                    "verbose", Map.of("type", "boolean"))));
            when(toolMapper.selectOne(any())).thenReturn(tool);

            McpProtocolClient realClient = new McpProtocolClient(
                    new McpHttpClient(2_000, 5_000, 1024 * 1024), 1800);
            McpToolServiceImpl wireService = new McpToolServiceImpl(toolMapper, serverService, realClient);

            wireService.callTool(1L, "t", Map.of("days", "2", "verbose", "true"));

            JsonNode arguments = stub.lastMessageOfMethod("tools/call").path("params").path("arguments");
            assertThat(arguments.path("days").isIntegralNumber()).isTrue();
            assertThat(arguments.path("verbose").isBoolean()).isTrue();
        }
    }

    @Test
    @DisplayName("服务器已停用 / 工具已屏蔽时不发请求")
    void rejectsDisabledServerAndTool() {
        McpServer server = new McpServer();
        server.setId(1L);
        server.setName("桩服务器");
        server.setStatus("DISABLED");
        when(serverService.getExisting(1L)).thenReturn(server);

        assertThatThrownBy(() -> service.callTool(1L, "t", Map.of()))
                .isInstanceOf(McpException.class)
                .satisfies(e -> assertThat(((McpException) e).getErrorCode())
                        .isEqualTo(McpErrorCode.MCP_SERVER_DISABLED.getCode()));

        verify(mcpClient, never()).callTool(any(), any(), any());
    }
}
