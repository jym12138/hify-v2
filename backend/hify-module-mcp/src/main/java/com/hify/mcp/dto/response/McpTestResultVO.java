package com.hify.mcp.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * MCP 服务器连通性测试结果（对齐 llm 模块的 {@code ConnectionTestVO} 契约）。
 *
 * <p>失败不抛异常而是回 {@code success=false}：试连失败是<b>测试这个动作的正常结果</b>，
 * 管理页要把原因显示在弹窗里，而不是弹一个红色错误提示。</p>
 */
@Data
@AllArgsConstructor
public class McpTestResultVO {

    /** 是否连通（握手成功即算连通） */
    private Boolean success;

    /** 耗时毫秒 */
    private Long latencyMs;

    /** 失败时的业务错误码（成功为 null） */
    private Integer errorCode;

    /** 失败时的错误描述（成功为 null；不含认证值） */
    private String errorMessage;

    /** 服务器自报名称（serverInfo.name，成功时才有） */
    private String serverName;

    /** 服务器自报版本（serverInfo.version） */
    private String serverVersion;

    /** 协商出的协议版本 */
    private String protocolVersion;

    /** 工具数量：顺带把 tools/list 也跑一遍，一次点击就能确认「连得上且能拿到工具」 */
    private Integer toolCount;
}
