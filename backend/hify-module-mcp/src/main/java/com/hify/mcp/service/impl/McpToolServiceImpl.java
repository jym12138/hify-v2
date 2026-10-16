package com.hify.mcp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.hify.common.enums.ErrorCode;
import com.hify.common.exception.BizException;
import com.hify.mcp.domain.McpServer;
import com.hify.mcp.domain.McpTool;
import com.hify.mcp.dto.response.McpToolVO;
import com.hify.mcp.enums.McpErrorCode;
import com.hify.mcp.enums.McpServerStatusEnum;
import com.hify.mcp.enums.McpToolStatusEnum;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.mapper.McpToolMapper;
import com.hify.mcp.service.McpClient;
import com.hify.mcp.service.McpServerService;
import com.hify.mcp.service.McpToolCallResult;
import com.hify.mcp.service.McpToolService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * MCP 工具业务实现。跨模块入口，所有校验与参数归一化都收在这里，让工作流节点保持很薄。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpToolServiceImpl implements McpToolService {

    private final McpToolMapper toolMapper;
    private final McpServerService serverService;
    private final McpClient mcpClient;

    @Override
    public List<McpToolVO> listTools(Long serverId) {
        // 顺带校验服务器存在，避免前端拿一个已删 id 查出空列表、误以为「服务器没工具」
        serverService.getExisting(serverId);
        return toolMapper.selectList(new LambdaQueryWrapper<McpTool>()
                        .eq(McpTool::getServerId, serverId)
                        .orderByAsc(McpTool::getToolName))
                .stream().map(this::toVO).toList();
    }

    @Override
    public McpToolCallResult callTool(Long serverId, String toolName, Map<String, Object> arguments) {
        McpServer server = serverService.getExisting(serverId);
        if (!McpServerStatusEnum.ENABLED.name().equals(server.getStatus())) {
            throw new McpException(McpErrorCode.MCP_SERVER_DISABLED,
                    McpErrorCode.MCP_SERVER_DISABLED.getMessage() + "：" + server.getName());
        }

        McpTool tool = toolMapper.selectOne(new LambdaQueryWrapper<McpTool>()
                .eq(McpTool::getServerId, serverId)
                .eq(McpTool::getToolName, toolName));
        if (tool == null) {
            throw new McpException(McpErrorCode.MCP_TOOL_NOT_FOUND,
                    "MCP 服务器「" + server.getName() + "」上没有工具 " + toolName
                            + "（可能工具已被服务器删除或改名，请重新同步工具清单）");
        }
        if (!McpToolStatusEnum.ENABLED.name().equals(tool.getStatus())) {
            throw new McpException(McpErrorCode.MCP_TOOL_DISABLED,
                    "MCP 工具 " + toolName + " 已被禁用，不允许调用");
        }

        Map<String, Object> normalized = normalizeArguments(tool.getInputSchema(), arguments);
        log.info("调用 MCP 工具: server={}, tool={}, 参数键={}",
                server.getName(), toolName, normalized.keySet());
        return mcpClient.callTool(serverService.toEndpoint(server), toolName, normalized);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public McpToolVO updateStatus(Long toolId, String status) {
        McpToolStatusEnum parsed = McpToolStatusEnum.of(status);
        if (parsed == null) {
            // 走到这里说明 DTO 上的 @Pattern 没拦住（比如内部调用），用通用参数错误码而不是 MCP 段的码
            throw new BizException(ErrorCode.PARAM_ERROR,
                    "未知的工具状态: " + status + "（应为 ENABLED / DISABLED）");
        }
        McpTool tool = toolMapper.selectById(toolId);
        if (tool == null) {
            throw new McpException(McpErrorCode.MCP_TOOL_NOT_FOUND, "MCP 工具不存在: id=" + toolId);
        }
        tool.setStatus(parsed.name());
        toolMapper.updateById(tool);
        log.info("调整 MCP 工具状态: id={}, tool={}, status={}", toolId, tool.getToolName(), parsed);
        return toVO(tool);
    }

    // ---------- 参数归一化 ----------

    /**
     * 按 {@code inputSchema} 对参数做一次轻量类型归一化。
     *
     * <p><b>为什么需要</b>：画布参数表单里每个值都是字符串（{@code "5"}、{@code "true"}），
     * 而 {@code VariableResolver} 只在「整串恰好是一个 {@code {{ }}}」时才保留原始类型，
     * 所以「直接输入 5」和「{{inputs.count}} 解析出 5」到达这里时都是 String。
     * 服务器多半会做严格类型校验（JSON Schema 的 integer 收到 "5" 直接报错），
     * 在这里统一转一次比让每个工作流作者自己写 {@code {{ }}` 表达式靠谱。</p>
     *
     * <p><b>保守原则</b>：只处理顶层 {@code properties} 里声明了简单 {@code type} 的字段，
     * 且只在当前值是 String 时动手；转不了就原样透传，绝不猜——猜错会把一个可读的服务器报错
     * 变成「参数莫名变成 null」。{@code oneOf} / {@code $ref} / 嵌套结构一律不动。</p>
     */
    private Map<String, Object> normalizeArguments(Map<String, Object> schema, Map<String, Object> arguments) {
        if (arguments == null || arguments.isEmpty()) {
            return Map.of();
        }
        Object rawProperties = schema == null ? null : schema.get("properties");
        if (!(rawProperties instanceof Map<?, ?> properties)) {
            return arguments;
        }
        Map<String, Object> normalized = new LinkedHashMap<>(arguments);
        normalized.replaceAll((key, value) -> coerce(properties.get(key), value));
        return normalized;
    }

    private Object coerce(Object rawPropertySchema, Object value) {
        if (!(value instanceof String text) || !(rawPropertySchema instanceof Map<?, ?> propertySchema)) {
            // 已经是真类型（变量表达式解析出来的 List/Map/数字），或 schema 里没这个字段
            return value;
        }
        String type = resolveType(propertySchema.get("type"));
        if (type == null) {
            return value;
        }
        return switch (type) {
            case "integer" -> parseInteger(text);
            case "number" -> parseNumber(text);
            case "boolean" -> parseBoolean(text);
            // 复杂结构在前端退化成 JSON 文本域，这里把文本解析回真结构；解析不了就原样交给服务器报错
            case "array", "object" -> parseJson(text);
            default -> value;
        };
    }

    /**
     * 取 type 声明。
     *
     * <p>JSON Schema 允许 {@code "type": ["string", "null"]} 这种写法（可空字段），
     * 此时取第一个非 null 的具体类型。</p>
     */
    private String resolveType(Object rawType) {
        if (rawType instanceof String type) {
            return type;
        }
        if (rawType instanceof List<?> types) {
            for (Object candidate : types) {
                if (candidate instanceof String type && !"null".equals(type)) {
                    return type;
                }
            }
        }
        return null;
    }

    private Object parseInteger(String text) {
        String trimmed = text.trim();
        if (!trimmed.matches("[+-]?\\d+")) {
            return text;
        }
        try {
            return Long.valueOf(trimmed);
        } catch (NumberFormatException e) {
            return text;
        }
    }

    private Object parseNumber(String text) {
        String trimmed = text.trim();
        try {
            return Double.valueOf(trimmed);
        } catch (NumberFormatException e) {
            return text;
        }
    }

    private Object parseBoolean(String text) {
        String trimmed = text.trim();
        if ("true".equalsIgnoreCase(trimmed)) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(trimmed)) {
            return Boolean.FALSE;
        }
        return text;
    }

    private Object parseJson(String text) {
        String trimmed = text.trim();
        char first = trimmed.isEmpty() ? 0 : trimmed.charAt(0);
        if (first != '[' && first != '{') {
            return text;
        }
        try {
            return McpJson.PROTOCOL_MAPPER.readValue(trimmed, Object.class);
        } catch (Exception e) {
            return text;
        }
    }

    private McpToolVO toVO(McpTool tool) {
        McpToolVO vo = new McpToolVO();
        vo.setId(tool.getId());
        vo.setServerId(tool.getServerId());
        vo.setToolName(tool.getToolName());
        vo.setTitle(tool.getTitle());
        vo.setDescription(tool.getDescription());
        vo.setInputSchema(tool.getInputSchema());
        vo.setOutputSchema(tool.getOutputSchema());
        vo.setStatus(tool.getStatus());
        vo.setSyncTime(tool.getSyncTime());
        return vo;
    }
}
