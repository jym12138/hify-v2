package com.hify.mcp.service.impl;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.Map;

/**
 * MCP 协议编解码的共用件：一个专用 {@link ObjectMapper} 加读 {@link JsonNode} 的小工具。
 * 包级私有，只有 MCP 客户端实现用。
 *
 * <p>工具部分存在的唯一理由：{@code JsonNode.asText()} 家族对「字段不存在」「字段是 null」
 * 「字段是空串」三种情况给出的是同一个结果，直接写会让「服务器没给 title」和「服务器给了空 title」
 * 混为一谈，而我们要区分它们来决定是回退到 name 还是保留空串。所以统一走 {@link #textOrNull}。</p>
 */
final class McpJson {

    /**
     * MCP 协议专用 {@link ObjectMapper}，<b>不要换成注入的全局实例</b>。
     *
     * <p>全局那个在 {@code JacksonConfig} 里给 {@code Long}/{@code long} 注册了
     * {@code ToStringSerializer}，好让 19 位雪花 ID 在响应里以字符串给前端（避免 JS 丢精度）——
     * 那是「对前端的响应」的约定，管不到「对第三方 MCP 服务器的请求」。一旦复用，
     * JSON-RPC 里的数字参数会被写成字符串（{@code "days": 2} → {@code "days": "2"}），
     * 服务器按 JSON Schema 严格校验时直接报类型错，而单测只断言参数 Map 是看不出来的
     * （见 {@code McpProtocolClientTest#longArgumentsStayNumericOnTheWire}）。</p>
     */
    static final ObjectMapper PROTOCOL_MAPPER = new ObjectMapper();

    private McpJson() {
    }

    /** 取字符串字段；节点为 null / 字段缺失 / 字段为 JSON null 都返回 null（而非 "null" 或 ""） */
    static String textOrNull(JsonNode node, String field) {
        if (node == null) {
            return null;
        }
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    /**
     * 把 jsonb 风格的对象节点转成 {@code Map}（供落库与跨模块传递）。
     *
     * <p>非对象节点（缺失 / null / 数组 / 标量）一律返回 null，而不是空 Map——调用方要能区分
     * 「服务器没给 inputSchema」与「给了个空 schema」，前者该提示配置有问题，后者是合法的无参工具。</p>
     */
    static Map<String, Object> toMap(JsonNode node) {
        if (node == null || !node.isObject()) {
            return null;
        }
        return PROTOCOL_MAPPER.convertValue(node, new TypeReference<Map<String, Object>>() {
        });
    }
}
