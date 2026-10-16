package com.hify.mcp.dto.response;

import lombok.Data;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * MCP 工具出参。
 *
 * <p>{@code inputSchema} 是画布参数表单的渲染依据，必须带上；{@code outputSchema} 只用于
 * 在管理页展示「这个工具会返回什么」，可以为 null。</p>
 */
@Data
public class McpToolVO {

    /** 工具行 id（用于启停接口） */
    private Long id;

    /** 所属服务器 id */
    private Long serverId;

    /** 工具名（调用时用它） */
    private String toolName;

    /** 展示名 */
    private String title;

    /** 用途描述 */
    private String description;

    /** 入参 JSON Schema */
    private Map<String, Object> inputSchema;

    /** 出参 JSON Schema */
    private Map<String, Object> outputSchema;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 本行最后一次同步时间 */
    private LocalDateTime syncTime;
}
