package com.hify.mcp.service;

import com.hify.mcp.enums.McpAuthTypeEnum;
import com.hify.mcp.enums.McpTransportEnum;

/**
 * 一个 MCP 服务器的连接参数（已从 {@code mcp_server} 行解出，可直接发起调用）。
 *
 * <p>客户端内部全程用这个 record，而不是直接传 {@code McpServer} 实体：一是让客户端不必依赖 domain，
 * 二是「测试连接」场景下配置还没落库、没有 id 与实体，但一样能构出 endpoint 试连。</p>
 *
 * @param id              服务器主键；未保存的配置为 null（此时不会被会话缓存）
 * @param authHeaderValue <b>解密后的明文</b>认证头取值。只在模块内流转，绝不进任何 VO / 日志
 */
public record McpServerEndpoint(Long id,
                                String name,
                                String endpointUrl,
                                McpTransportEnum transport,
                                String protocolVersion,
                                McpAuthTypeEnum authType,
                                String authHeaderName,
                                String authHeaderValue) {

    /** 日志/报错里用的可读标识（绝不包含认证值） */
    public String label() {
        return name == null ? String.valueOf(id) : name;
    }

    /** 是否配了认证头（值非空且方式为 HEADER） */
    public boolean hasAuth() {
        return authType == McpAuthTypeEnum.HEADER && authHeaderName != null && !authHeaderName.isBlank()
                && authHeaderValue != null && !authHeaderValue.isEmpty();
    }
}
