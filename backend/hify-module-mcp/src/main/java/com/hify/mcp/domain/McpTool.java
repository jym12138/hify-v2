package com.hify.mcp.domain;

import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableName;
import com.baomidou.mybatisplus.extension.handlers.JacksonTypeHandler;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;
import java.util.Map;

/**
 * MCP 工具清单缓存实体（表 mcp_tool）。
 *
 * <p><b>为什么要落库缓存</b>：画布上的参数表单要按工具的 {@code inputSchema} 渲染，
 * 缓存后打开画布不再打网络（MCP 服务器可能在内网、可能很慢、也可能刚好不可用）；
 * 顺带给管理员一个「单独屏蔽某个工具」的开关位。</p>
 *
 * <p>jsonb 字段必须配 {@code JacksonTypeHandler} 且实体上带 {@code autoResultMap = true}，
 * 否则查询结果里这两个字段恒为 null（见 db-standards）。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName(value = "mcp_tool", autoResultMap = true)
public class McpTool extends BaseEntity {

    /** 所属 MCP 服务器（弱关联 mcp_server.id，无外键） */
    private Long serverId;

    /** 工具名（服务器上的唯一标识，调用时用它） */
    private String toolName;

    /** 展示名（服务器没给 title 时前端回退显示 toolName） */
    private String title;

    /** 工具用途描述（会展示在画布配置面板，帮作者选对工具） */
    private String description;

    /** 入参 JSON Schema，前端参数表单按它渲染 */
    @TableField(value = "input_schema", typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> inputSchema;

    /** 出参 JSON Schema（服务器可能不给） */
    @TableField(value = "output_schema", typeHandler = JacksonTypeHandler.class)
    private Map<String, Object> outputSchema;

    /** 状态（存枚举 name）：ENABLED / DISABLED。同步动作不会覆盖它，管理员屏蔽的不会被自动打开 */
    private String status;

    /** 本行最后一次从服务器同步的时间 */
    private LocalDateTime syncTime;
}
