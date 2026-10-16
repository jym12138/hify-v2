package com.hify.mcp.service;

import com.hify.common.result.PageResult;
import com.hify.mcp.domain.McpServer;
import com.hify.mcp.dto.request.McpServerCreateRequest;
import com.hify.mcp.dto.request.McpServerQuery;
import com.hify.mcp.dto.request.McpServerTestRequest;
import com.hify.mcp.dto.request.McpServerUpdateRequest;
import com.hify.mcp.dto.response.McpServerVO;
import com.hify.mcp.dto.response.McpSyncResultVO;
import com.hify.mcp.dto.response.McpTestResultVO;

/**
 * MCP 服务器管理业务：配置 CRUD + 试连 + 同步工具清单。
 */
public interface McpServerService {

    /** 分页查询（带工具数统计） */
    PageResult<McpServerVO> pageServers(McpServerQuery query);

    /** 查详情 */
    McpServerVO get(Long id);

    /** 创建（认证值加密落库） */
    McpServerVO create(McpServerCreateRequest request);

    /** 更新（认证值留空 = 不修改）；会丢弃该服务器的会话缓存，避免继续用旧端点/旧认证头 */
    McpServerVO update(Long id, McpServerUpdateRequest request);

    /** 删除：连带逻辑删除其工具清单，并丢弃会话缓存 */
    void delete(Long id);

    /** 试连未保存的配置，或复用已存认证值试连已有服务器（见 {@link McpServerTestRequest}） */
    McpTestResultVO testConnection(McpServerTestRequest request);

    /** 试连已保存的服务器 */
    McpTestResultVO testConnection(Long id);

    /** 从服务器拉取工具清单并落库：新增 / 刷新 / 逻辑删除消失的 */
    McpSyncResultVO syncTools(Long id);

    /** 查服务器（不存在抛 9001） */
    McpServer getExisting(Long id);

    /** 实体转连接参数（解密认证头）。这是模块内唯一的「密文 → 明文」出口 */
    McpServerEndpoint toEndpoint(McpServer server);

    /** 按 id 取连接参数 */
    McpServerEndpoint toEndpoint(Long id);
}
