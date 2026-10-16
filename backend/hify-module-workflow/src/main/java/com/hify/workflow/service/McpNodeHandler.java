package com.hify.workflow.service;

import com.hify.mcp.service.McpToolCallResult;
import com.hify.mcp.service.McpToolService;
import com.hify.workflow.enums.WorkflowErrorCode;
import com.hify.workflow.enums.WorkflowNodeTypeEnum;
import com.hify.workflow.exception.WorkflowException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * MCP 工具节点：调用已接入的外部 MCP 服务器上的工具，把结果交给下游。
 *
 * <p>配置（画布 {@code properties.config}）：{@code serverId}（前端 Long 一律字符串）、
 * {@code toolName}、{@code arguments}（对象，各值可含 {@code {{ }}}）。</p>
 *
 * <p>{@code arguments} 里的变量不需要声明 {@code rawConfigKeys()}：引擎的
 * {@code VariableResolver.resolveValue} 会递归下钻 Map 与 List，对象里的每个 {@code {{ }}}
 * 都会被解析；且「整串恰好是一个表达式」时保留原始类型（数字仍是数字，不会被内插成字符串）。</p>
 *
 * <p>输出：{@code {text, structured, isError}}。</p>
 *
 * <h3>失败与重试</h3>
 * <p>{@code isError} 是<b>正常输出</b>，不是节点失败——照 {@code HttpNodeHandler} 的既有哲学，
 * 工具自己报的失败属于调用方可能想判断的正常结果，工作流作者可以用条件分支节点读
 * {@code {{outputs['mcp_1'].isError}}} 自己路由；若这里直接抛异常，就只能整条流程失败，反而更差。</p>
 *
 * <p>节点<b>只</b>在传输层/协议层故障时失败（连不上、非法 JSON-RPC、工具不存在、被屏蔽），
 * 此时让 {@code McpException} 原样冒出去——引擎取 {@code getMessage()} 作为失败原因，
 * 而它的消息本来就是给人看的中文描述，不需要再包一层。</p>
 *
 * <p><b>刻意不包 {@code WorkflowNodeRetryableException}</b>：本节点只做 {@code tools/call}，
 * 而工具调用的副作用未知（可能是「建工单」「扣款」），重试可能造成重复副作用。
 * 这与 HTTP 节点「只重试幂等方法」是同一个取舍。会话失效的自动重试不在此列——那是客户端内部行为，
 * 且 HTTP 404 表示工具没被执行过，重试是安全的。</p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class McpNodeHandler implements WorkflowNodeHandler {

    private final McpToolService mcpToolService;

    @Override
    public String type() {
        return WorkflowNodeTypeEnum.MCP.type();
    }

    @Override
    public Map<String, Object> execute(NodeExecutionContext context) {
        Long serverId = parseServerId(context);
        String toolName = asText(context.config().get("toolName"));
        if (!StringUtils.hasText(toolName)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "MCP 工具节点 " + context.nodeId() + " 未选择工具");
        }

        Map<String, Object> arguments = asMap(context.config().get("arguments"));
        McpToolCallResult result = mcpToolService.callTool(serverId, toolName.trim(), arguments);
        log.info("工作流 MCP 工具调用: nodeId={}, serverId={}, tool={}, isError={}, 文本长度={}",
                context.nodeId(), serverId, toolName, result.isError(),
                result.text() == null ? 0 : result.text().length());

        Map<String, Object> output = new LinkedHashMap<>();
        output.put("text", result.text());
        output.put("structured", result.structured());
        output.put("isError", result.isError());
        return output;
    }

    /** 服务器 id：前端 Long 一律以字符串传输，这里统一按字符串解析 */
    private Long parseServerId(NodeExecutionContext context) {
        String raw = asText(context.config().get("serverId"));
        if (!StringUtils.hasText(raw)) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "MCP 工具节点 " + context.nodeId() + " 未选择 MCP 服务器");
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException e) {
            throw new WorkflowException(WorkflowErrorCode.GRAPH_NOT_RUNNABLE,
                    "MCP 工具节点 " + context.nodeId() + " 的服务器 id 非法: " + raw);
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object raw) {
        return raw instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
    }

    private String asText(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
