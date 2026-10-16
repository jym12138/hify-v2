package com.hify.mcp.service;

import java.util.Map;

/**
 * 从服务器 {@code tools/list} 拉到的一个工具定义。
 *
 * <p>{@code inputSchema} 是原样的 JSON Schema，两个地方要用：同步时落库到 {@code mcp_tool.input_schema}，
 * 以及前端画布按它渲染参数表单。这里保持 {@code Map} 不做任何结构建模——Schema 是开放结构
 * （{@code oneOf} / {@code $ref} / 嵌套 object 都可能出现），建模型只会立刻不够用。</p>
 */
public record McpToolDefinition(String name,
                                String title,
                                String description,
                                Map<String, Object> inputSchema,
                                Map<String, Object> outputSchema) {
}
