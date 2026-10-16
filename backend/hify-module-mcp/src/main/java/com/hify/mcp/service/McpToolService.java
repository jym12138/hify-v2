package com.hify.mcp.service;

import com.hify.mcp.dto.response.McpToolVO;

import java.util.List;
import java.util.Map;

/**
 * MCP 工具业务。<b>这是 workflow 模块唯一的入口</b>（跨模块只允许 import 对方的 service 接口与 dto）。
 *
 * <p>调用方是 {@code McpNodeHandler}：它只做「取配置 → 调 {@link #callTool} → 把结果交给下游」，
 * 所有校验与参数归一化都在这里完成，让工作流节点保持很薄。</p>
 */
public interface McpToolService {

    /**
     * 列出一个服务器下<b>已缓存</b>的工具（含被屏蔽的，由前端标注状态）。
     *
     * <p>不打网络：清单是同步动作落库的，画布渲染参数表单不该依赖服务器此刻是否可达。</p>
     */
    List<McpToolVO> listTools(Long serverId);

    /**
     * 调用工具。
     *
     * <p>顺序：服务器存在且启用（9001/9002）→ 工具存在且启用（9005/9010）→ 按 inputSchema
     * 归一化参数类型 → 发起调用。传输层/协议层故障才抛异常；工具自己报的 {@code isError}
     * 作为正常输出返回（见 {@link McpToolCallResult}）。</p>
     *
     * @param arguments 已经过变量解析的实际参数，值可能是 String / Number / Boolean / List / Map
     */
    McpToolCallResult callTool(Long serverId, String toolName, Map<String, Object> arguments);

    /** 单独启停一个工具（按工具行 id）。被屏蔽的工具调用时报 9010 */
    McpToolVO updateStatus(Long toolId, String status);
}
