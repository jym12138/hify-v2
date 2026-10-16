package com.hify.mcp.mapper;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.hify.mcp.domain.McpTool;

/**
 * MCP 工具清单 Mapper（表 mcp_tool）。查询都带 serverId 条件，唯一索引
 * {@code (server_id, tool_name)} 正好覆盖这个前缀。
 */
public interface McpToolMapper extends BaseMapper<McpTool> {
}
