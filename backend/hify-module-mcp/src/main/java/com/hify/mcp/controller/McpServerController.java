package com.hify.mcp.controller;

import com.hify.common.result.PageResult;
import com.hify.common.result.Result;
import com.hify.framework.log.Log;
import com.hify.mcp.dto.request.McpServerCreateRequest;
import com.hify.mcp.dto.request.McpServerQuery;
import com.hify.mcp.dto.request.McpServerTestRequest;
import com.hify.mcp.dto.request.McpServerUpdateRequest;
import com.hify.mcp.dto.response.McpServerVO;
import com.hify.mcp.dto.response.McpSyncResultVO;
import com.hify.mcp.dto.response.McpTestResultVO;
import com.hify.mcp.dto.response.McpToolVO;
import com.hify.mcp.service.McpServerService;
import com.hify.mcp.service.McpToolService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * MCP 服务器管理接口：/api/v1/mcp/servers。
 */
@RestController
@RequestMapping("/api/v1/mcp/servers")
@RequiredArgsConstructor
public class McpServerController {

    private final McpServerService serverService;
    private final McpToolService toolService;

    @GetMapping
    public Result<PageResult<McpServerVO>> page(McpServerQuery query) {
        return Result.ok(serverService.pageServers(query));
    }

    @GetMapping("/{id}")
    public Result<McpServerVO> get(@PathVariable Long id) {
        return Result.ok(serverService.get(id));
    }

    @PostMapping
    @Log("mcp.server.create")
    public Result<McpServerVO> create(@Valid @RequestBody McpServerCreateRequest request) {
        return Result.ok(serverService.create(request));
    }

    @PutMapping("/{id}")
    @Log("mcp.server.update")
    public Result<McpServerVO> update(@PathVariable Long id, @Valid @RequestBody McpServerUpdateRequest request) {
        return Result.ok(serverService.update(id, request));
    }

    @DeleteMapping("/{id}")
    @Log("mcp.server.delete")
    public Result<Void> delete(@PathVariable Long id) {
        serverService.delete(id);
        return Result.ok();
    }

    /**
     * 试连未保存的配置；带上 id 且认证值留空时复用已存的认证值。
     *
     * <p>不加 {@code @Log}：这是一个可能被频繁点击的只读探测，每次都写一条审计记录没有意义。</p>
     */
    @PostMapping("/test")
    public Result<McpTestResultVO> test(@RequestBody McpServerTestRequest request) {
        return Result.ok(serverService.testConnection(request));
    }

    /** 试连已保存的服务器 */
    @PostMapping("/{id}/test")
    public Result<McpTestResultVO> test(@PathVariable Long id) {
        return Result.ok(serverService.testConnection(id));
    }

    /** 从服务器拉取工具清单并落库（新增 / 刷新 / 逻辑删除消失的） */
    @PostMapping("/{id}/sync")
    @Log("mcp.server.sync")
    public Result<McpSyncResultVO> sync(@PathVariable Long id) {
        return Result.ok(serverService.syncTools(id));
    }

    /** 查已缓存的工具清单（不打网络） */
    @GetMapping("/{id}/tools")
    public Result<List<McpToolVO>> tools(@PathVariable Long id) {
        return Result.ok(toolService.listTools(id));
    }
}
