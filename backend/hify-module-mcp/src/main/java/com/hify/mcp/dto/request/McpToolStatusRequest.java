package com.hify.mcp.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

/**
 * 单独启停一个 MCP 工具入参。
 *
 * <p>服务器可能暴露几十个工具，其中一部分（删库、发通知之类）不该出现在画布上。
 * 屏蔽是「本地开关」，不会去改动 MCP 服务器本身。</p>
 */
@Data
public class McpToolStatusRequest {

    /** 目标状态：ENABLED / DISABLED */
    @NotBlank(message = "状态不能为空")
    @Pattern(regexp = "ENABLED|DISABLED", message = "状态只能是 ENABLED 或 DISABLED")
    private String status;
}
