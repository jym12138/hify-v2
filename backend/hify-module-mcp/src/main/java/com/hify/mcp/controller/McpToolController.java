package com.hify.mcp.controller;

import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.mcp.dto.request.McpToolStatusRequest;
import com.hify.mcp.dto.response.McpToolVO;
import com.hify.mcp.service.McpToolService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * MCP 工具接口：/api/v1/mcp/tools。
 *
 * <p>工具清单本身由 {@code /api/v1/mcp/servers/{id}/tools} 提供（清单是服务器的从属数据），
 * 这里只放「针对单个工具行的操作」。</p>
 */
@RestController
@RequestMapping("/api/v1/mcp/tools")
@RequiredArgsConstructor
public class McpToolController {

    private final McpToolService toolService;

    /** 启停单个工具：屏蔽后该工具无法被工作流调用（报 9010），且同步动作不会把它自动打开 */
    @PutMapping("/{id}/status")
    @Log("mcp.tool.status")
    public Result<McpToolVO> updateStatus(@PathVariable Long id, @Valid @RequestBody McpToolStatusRequest request) {
        return Result.ok(toolService.updateStatus(id, request.getStatus()));
    }
}
