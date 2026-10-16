package com.hify.mcp.service.impl;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

/**
 * 从 SSE 流里挑出「本次请求的响应」。
 *
 * <p>Streamable HTTP 传输下，服务器可以把响应写成 {@code text/event-stream}（一个 POST 对应一条流）。
 * 这条流里除了我们的响应，还可能有服务器主动推的通知（无 id）和服务器反向请求（有 method），
 * 所以必须按 JSON-RPC id 认领，不能「读第一条就返回」。</p>
 *
 * <p>SSE 的格式规则（只实现我们用得到的部分）：</p>
 * <ul>
 *   <li>以 {@code :} 开头的是注释（常用作心跳），整行丢弃；</li>
 *   <li>{@code 字段名: 值}，冒号后的<b>一个</b>前导空格要去掉，但后面的空格要保留；</li>
 *   <li>{@code data} 字段可重复出现，同一条消息的多个 {@code data} 用 {@code \n} 拼接；</li>
 *   <li>空行表示一条消息结束；{@code event} / {@code id} / {@code retry} 字段与我们无关，忽略。</li>
 * </ul>
 */
@Slf4j
final class McpSseParser {

    private McpSseParser() {
    }

    /**
     * 读到 id 匹配的 JSON-RPC 响应为止；流结束仍未出现则返回 null。
     *
     * <p>返回的是<b>整个 JSON-RPC 消息对象</b>（含 result / error），由调用方决定怎么解读——
     * 这样「服务器返回了 error」和「流里根本没有我们的响应」两种失败能被区分开。</p>
     *
     * @param maxBytes 流式响应同样要卡上限，否则一个不断心跳的服务器能把内存耗光
     */
    static JsonNode readResponse(InputStream raw, ObjectMapper mapper, int requestId, int maxBytes, String label)
            throws IOException {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                new BoundedInputStream(raw, maxBytes, label), StandardCharsets.UTF_8))) {
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    JsonNode matched = takeMessage(mapper, data, requestId);
                    if (matched != null) {
                        return matched;
                    }
                    continue;
                }
                if (line.charAt(0) == ':') {
                    continue;
                }
                int colon = line.indexOf(':');
                if (colon < 0) {
                    continue;
                }
                if (!"data".equals(line.substring(0, colon))) {
                    continue;
                }
                String value = line.substring(colon + 1);
                if (value.startsWith(" ")) {
                    value = value.substring(1);
                }
                if (data.length() > 0) {
                    data.append('\n');
                }
                data.append(value);
            }
            // 流在最后一条消息之后直接结束（没有收尾空行）也是合法的，补一次
            return takeMessage(mapper, data, requestId);
        }
    }

    /** 把攒下的 data 载荷解析成 JSON-RPC 消息；不是我们要的那条就返回 null 并清空 */
    private static JsonNode takeMessage(ObjectMapper mapper, StringBuilder data, int requestId) {
        if (data.length() == 0) {
            return null;
        }
        String payload = data.toString();
        data.setLength(0);

        JsonNode node;
        try {
            node = mapper.readTree(payload);
        } catch (JsonProcessingException e) {
            // 服务器推了个不合法的载荷：跳过，继续等我们的响应，而不是整体失败
            log.debug("跳过无法解析的 MCP SSE 载荷: {}", payload);
            return null;
        }
        if (node == null || !node.isObject() || !idMatches(node.get("id"), requestId)) {
            return null;
        }
        return node;
    }

    /**
     * 认领 id。规范要求原样回带，但实测有服务器把数字 id 回成字符串，所以两种都认。
     *
     * <p>没有 id 的是通知、带 method 的是服务器反向请求，一律不算命中。</p>
     */
    private static boolean idMatches(JsonNode id, int requestId) {
        if (id == null || id.isNull()) {
            return false;
        }
        if (id.isNumber()) {
            return id.asInt() == requestId;
        }
        return id.isTextual() && id.asText().equals(String.valueOf(requestId));
    }
}
