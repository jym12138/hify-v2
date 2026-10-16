package com.hify.mcp.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.baomidou.mybatisplus.extension.service.impl.ServiceImpl;
import com.hify.common.result.PageResult;
import com.hify.framework.security.crypto.AesSecretCipher;
import com.hify.mcp.domain.McpServer;
import com.hify.mcp.domain.McpTool;
import com.hify.mcp.dto.request.McpServerCreateRequest;
import com.hify.mcp.dto.request.McpServerQuery;
import com.hify.mcp.dto.request.McpServerTestRequest;
import com.hify.mcp.dto.request.McpServerUpdateRequest;
import com.hify.mcp.dto.response.McpServerVO;
import com.hify.mcp.dto.response.McpSyncResultVO;
import com.hify.mcp.dto.response.McpTestResultVO;
import com.hify.mcp.enums.McpAuthTypeEnum;
import com.hify.mcp.enums.McpErrorCode;
import com.hify.mcp.enums.McpServerStatusEnum;
import com.hify.mcp.enums.McpSyncStatusEnum;
import com.hify.mcp.enums.McpToolStatusEnum;
import com.hify.mcp.enums.McpTransportEnum;
import com.hify.mcp.exception.McpException;
import com.hify.mcp.mapper.McpServerMapper;
import com.hify.mcp.mapper.McpToolMapper;
import com.hify.mcp.service.McpClient;
import com.hify.mcp.service.McpServerEndpoint;
import com.hify.mcp.service.McpServerService;
import com.hify.mcp.service.McpSession;
import com.hify.mcp.service.McpToolDefinition;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * MCP 服务器管理业务实现。
 *
 * <p>安全约定：{@code authHeaderValue} 经 {@link AesSecretCipher} 加密落库，发起调用时才解密；
 * 出参只回 {@code hasAuth} 布尔，日志只打印服务器 id 与名称，严禁认证值明文。</p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class McpServerServiceImpl extends ServiceImpl<McpServerMapper, McpServer> implements McpServerService {

    /** 失败时回显给前端的错误描述上限（防超大 body 灌进弹窗） */
    private static final int MAX_ERROR_MESSAGE_LENGTH = 500;

    private static final McpTransportEnum DEFAULT_TRANSPORT = McpTransportEnum.STREAMABLE_HTTP;
    private static final McpAuthTypeEnum DEFAULT_AUTH_TYPE = McpAuthTypeEnum.NONE;
    private static final McpServerStatusEnum DEFAULT_STATUS = McpServerStatusEnum.ENABLED;
    private static final String DEFAULT_PROTOCOL_VERSION = "2025-06-18";

    private final AesSecretCipher secretCipher;
    private final McpClient mcpClient;
    private final McpToolMapper toolMapper;

    // ---------- 查询 ----------

    @Override
    public PageResult<McpServerVO> pageServers(McpServerQuery query) {
        int page = (query.getPage() == null || query.getPage() < 1) ? 1 : query.getPage();
        int pageSize = (query.getPageSize() == null || query.getPageSize() < 1) ? 20 : query.getPageSize();

        LambdaQueryWrapper<McpServer> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(query.getKeyword())) {
            wrapper.like(McpServer::getName, query.getKeyword());
        }
        if (StringUtils.hasText(query.getStatus())) {
            wrapper.eq(McpServer::getStatus, query.getStatus());
        }
        wrapper.orderByDesc(McpServer::getCreateTime);

        Page<McpServer> result = page(new Page<>(page, pageSize), wrapper);
        List<McpServerVO> list = result.getRecords().stream().map(this::toVO).toList();
        return PageResult.of(list, result.getTotal(), result.getCurrent(), result.getSize());
    }

    @Override
    public McpServerVO get(Long id) {
        return toVO(getExisting(id));
    }

    // ---------- 增删改 ----------

    @Override
    @Transactional(rollbackFor = Exception.class)
    public McpServerVO create(McpServerCreateRequest request) {
        ensureNameAvailable(request.getName(), null);

        McpServer server = new McpServer();
        server.setName(request.getName().trim());
        server.setDescription(request.getDescription());
        server.setEndpointUrl(request.getEndpointUrl().trim());
        server.setTransport(parseTransport(request.getTransport()).name());
        server.setProtocolVersion(parseProtocolVersion(request.getProtocolVersion()));
        server.setAuthType(parseAuthType(request.getAuthType()).name());
        server.setAuthHeaderName(trimToNull(request.getAuthHeaderName()));
        server.setAuthHeaderValue(encryptOrNull(request.getAuthHeaderValue()));
        server.setStatus(parseStatus(request.getStatus()).name());
        save(server);

        log.info("创建 MCP 服务器: id={}, name={}", server.getId(), server.getName());
        return toVO(server);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public McpServerVO update(Long id, McpServerUpdateRequest request) {
        McpServer server = getExisting(id);
        ensureNameAvailable(request.getName(), id);

        server.setName(request.getName().trim());
        server.setDescription(request.getDescription());
        server.setEndpointUrl(request.getEndpointUrl().trim());
        server.setTransport(parseTransport(request.getTransport()).name());
        server.setProtocolVersion(parseProtocolVersion(request.getProtocolVersion()));
        server.setAuthType(parseAuthType(request.getAuthType()).name());
        server.setAuthHeaderName(trimToNull(request.getAuthHeaderName()));
        // 留空 = 不修改：出参从不回传该值，编辑表单里这个框永远是空的
        if (StringUtils.hasText(request.getAuthHeaderValue())) {
            server.setAuthHeaderValue(encryptOrNull(request.getAuthHeaderValue()));
        }
        server.setStatus(parseStatus(request.getStatus()).name());
        updateById(server);

        // 端点或认证头可能变了，缓存的会话必须丢弃，否则会拿着旧配置继续用
        mcpClient.invalidate(id);
        log.info("更新 MCP 服务器: id={}, name={}", server.getId(), server.getName());
        return toVO(server);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        McpServer server = getExisting(id);
        // 工具清单是这张表的从属数据，服务器没了就没有意义；用逻辑删保留历史（wf_node_exec 里可能还引用着工具名）
        int removedTools = toolMapper.delete(new LambdaQueryWrapper<McpTool>().eq(McpTool::getServerId, id));
        removeById(id);
        mcpClient.invalidate(id);
        log.info("删除 MCP 服务器: id={}, name={}, 连带删除工具 {} 个", server.getId(), server.getName(), removedTools);
    }

    // ---------- 试连 ----------

    @Override
    public McpTestResultVO testConnection(Long id) {
        McpServer server = getExisting(id);
        return probe(toEndpoint(server));
    }

    @Override
    public McpTestResultVO testConnection(McpServerTestRequest request) {
        if (!StringUtils.hasText(request.getEndpointUrl())) {
            throw new McpException(McpErrorCode.MCP_ENDPOINT_INVALID, "请先填写端点地址");
        }
        McpServer stored = request.getId() == null ? null : getById(request.getId());
        McpAuthTypeEnum authType = parseAuthType(
                StringUtils.hasText(request.getAuthType()) ? request.getAuthType()
                        : stored == null ? null : stored.getAuthType());

        // 认证值有两个来源，处理方式相反，别混：
        //   表单手填的 → 明文，原样发出去；
        //   库里取出的 → AES 密文，要解密（我们从不回传明文，所以编辑态这个框是空的）。
        // 早先两种情况都按密文解密，于是「试连一个填了认证头、但还没保存的配置」必然抛异常，
        // 前端只看到「系统内部错误」，而看不出是填错了什么。
        String authValue = trimToNull(request.getAuthHeaderValue());
        if (authValue == null) {
            authValue = decryptOrNull(stored == null ? null : stored.getAuthHeaderValue());
        }

        // id 传 null：这是一次未落库配置的试连，不该污染该服务器的会话缓存
        McpServerEndpoint endpoint = new McpServerEndpoint(
                null,
                stored == null ? "未保存的配置" : stored.getName(),
                request.getEndpointUrl().trim(),
                parseTransport(StringUtils.hasText(request.getTransport()) ? request.getTransport()
                        : stored == null ? null : stored.getTransport()),
                parseProtocolVersion(StringUtils.hasText(request.getProtocolVersion()) ? request.getProtocolVersion()
                        : stored == null ? null : stored.getProtocolVersion()),
                authType,
                trimToNull(StringUtils.hasText(request.getAuthHeaderName()) ? request.getAuthHeaderName()
                        : stored == null ? null : stored.getAuthHeaderName()),
                authType == McpAuthTypeEnum.HEADER ? authValue : null);
        return probe(endpoint);
    }

    /**
     * 试连：握手 + 拉一次工具清单。
     *
     * <p>把 tools/list 也跑一遍是有意的——「握手成功但 tools/list 报错」是很常见的半通状态
     * （服务器没实现 tools 能力），只验握手会给出「可用」的假象。一次点击就能确认「连得上且拿得到工具」。</p>
     */
    private McpTestResultVO probe(McpServerEndpoint endpoint) {
        long start = System.currentTimeMillis();
        try {
            McpSession session = mcpClient.handshake(endpoint);
            int toolCount = mcpClient.listTools(endpoint).size();
            long latency = System.currentTimeMillis() - start;
            log.info("MCP 测试连接成功: endpoint={}, protocolVersion={}, 工具数={}, 耗时={}ms",
                    endpoint.label(), session.protocolVersion(), toolCount, latency);
            return new McpTestResultVO(true, latency, null, null,
                    session.serverName(), session.serverVersion(), session.protocolVersion(), toolCount);
        } catch (McpException e) {
            long latency = System.currentTimeMillis() - start;
            log.warn("MCP 测试连接失败: endpoint={}, code={}, message={}",
                    endpoint.label(), e.getErrorCode(), e.getMessage());
            return new McpTestResultVO(false, latency, e.getErrorCode(), truncate(e.getMessage()),
                    null, null, null, null);
        }
    }

    // ---------- 同步工具清单 ----------

    @Override
    public McpSyncResultVO syncTools(Long id) {
        McpServer server = getExisting(id);
        List<McpToolDefinition> definitions;
        try {
            definitions = mcpClient.listTools(toEndpoint(server));
        } catch (McpException e) {
            String message = truncate(e.getMessage());
            recordSyncFailure(server, message);
            // 不抛异常：失败原因必须留在 last_sync_error 里，抛出去会被事务回滚掉
            return new McpSyncResultVO(false, 0, 0, 0, 0,
                    McpErrorCode.MCP_TOOL_SYNC_FAILED.getCode(), message);
        }

        SyncCounts counts = applySync(server, definitions);
        recordSyncSuccess(server, counts.total());
        log.info("同步 MCP 工具清单: serverId={}, name={}, 新增={}, 刷新={}, 移除={}, 合计={}",
                server.getId(), server.getName(), counts.added(), counts.updated(), counts.removed(), counts.total());
        return new McpSyncResultVO(true, counts.added(), counts.updated(), counts.removed(), counts.total(),
                null, null);
    }

    private record SyncCounts(int added, int updated, int removed, int total) {
    }

    /**
     * 落库差异：按 {@code tool_name} 匹配，新增的插入、匹配上的刷新 schema、消失的逻辑删除。
     *
     * <p><b>刻意不覆盖 {@code status}</b>：管理员手工屏蔽的工具不能被一次同步重新打开，
     * 否则「屏蔽删库工具」这个动作会在下次同步时悄悄失效。</p>
     *
     * <p>不用 {@code ON CONFLICT} 写原生 SQL：冲突目标是部分唯一索引（{@code WHERE deleted = 0}），
     * 写起来反而更绕，而且拿不到「新增/刷新/移除」的分项计数给前端展示。</p>
     *
     * <p><b>刻意不加 {@code @Transactional}</b>：同步是一个「以服务器为准做全量对账」的幂等操作，
     * 中途失败留下的半成品在下一次同步会被自动纠正；而 {@code syncTools} 又必须在失败时
     * 把 {@code last_sync_error} 落库，若整段包在一个事务里，异常回滚会把这条留痕一起抹掉。</p>
     */
    private SyncCounts applySync(McpServer server, List<McpToolDefinition> definitions) {
        List<McpTool> existing = toolMapper.selectList(
                new LambdaQueryWrapper<McpTool>().eq(McpTool::getServerId, server.getId()));
        Map<String, McpTool> byName = new HashMap<>();
        for (McpTool tool : existing) {
            byName.put(tool.getToolName(), tool);
        }

        LocalDateTime now = LocalDateTime.now();
        Set<String> seen = new HashSet<>();
        int added = 0;
        int updated = 0;
        for (McpToolDefinition definition : definitions) {
            // 服务器理论上不该重复报同一个工具名；真出现时只处理第一个，否则会撞唯一索引
            if (!seen.add(definition.name())) {
                log.warn("MCP 服务器重复返回了同名工具，已忽略后一个: serverId={}, tool={}",
                        server.getId(), definition.name());
                continue;
            }
            McpTool row = byName.get(definition.name());
            if (row == null) {
                row = new McpTool();
                row.setServerId(server.getId());
                row.setToolName(definition.name());
                row.setStatus(McpToolStatusEnum.ENABLED.name());
                applyDefinition(row, definition, now);
                toolMapper.insert(row);
                added++;
            } else {
                applyDefinition(row, definition, now);
                toolMapper.updateById(row);
                updated++;
            }
        }

        int removed = 0;
        for (McpTool tool : existing) {
            if (!seen.contains(tool.getToolName())) {
                toolMapper.deleteById(tool.getId());
                removed++;
            }
        }
        return new SyncCounts(added, updated, removed, definitions.size());
    }

    private void applyDefinition(McpTool row, McpToolDefinition definition, LocalDateTime now) {
        row.setTitle(definition.title());
        row.setDescription(definition.description());
        row.setInputSchema(definition.inputSchema());
        row.setOutputSchema(definition.outputSchema());
        row.setSyncTime(now);
    }

    /** 同步结果留痕。单独事务不必要：它要么跟着主流程提交，要么本来就该失败 */
    private void recordSyncSuccess(McpServer server, int total) {
        server.setLastSyncTime(LocalDateTime.now());
        server.setLastSyncStatus(McpSyncStatusEnum.SUCCESS.name());
        server.setLastSyncError(null);
        updateById(server);
    }

    private void recordSyncFailure(McpServer server, String message) {
        server.setLastSyncTime(LocalDateTime.now());
        server.setLastSyncStatus(McpSyncStatusEnum.FAILED.name());
        server.setLastSyncError(message);
        updateById(server);
    }

    // ---------- 实体 ↔ 连接参数 ----------

    @Override
    public McpServer getExisting(Long id) {
        McpServer server = getById(id);
        if (server == null) {
            throw new McpException(McpErrorCode.MCP_SERVER_NOT_FOUND, "MCP 服务器不存在: id=" + id);
        }
        return server;
    }

    @Override
    public McpServerEndpoint toEndpoint(Long id) {
        return toEndpoint(getExisting(id));
    }

    @Override
    public McpServerEndpoint toEndpoint(McpServer server) {
        McpAuthTypeEnum authType = parseAuthType(server.getAuthType());
        return new McpServerEndpoint(
                server.getId(),
                server.getName(),
                server.getEndpointUrl(),
                parseTransport(server.getTransport()),
                server.getProtocolVersion(),
                authType,
                server.getAuthHeaderName(),
                // 只有真的要用才解密：NONE 时保持 null，避免明文在内存里多待一份
                authType == McpAuthTypeEnum.HEADER ? decryptOrNull(server.getAuthHeaderValue()) : null);
    }

    // ---------- 转换与解析 ----------

    private McpServerVO toVO(McpServer server) {
        McpServerVO vo = new McpServerVO();
        vo.setId(server.getId());
        vo.setName(server.getName());
        vo.setDescription(server.getDescription());
        vo.setEndpointUrl(server.getEndpointUrl());
        vo.setTransport(server.getTransport());
        vo.setProtocolVersion(server.getProtocolVersion());
        vo.setAuthType(server.getAuthType());
        vo.setAuthHeaderName(server.getAuthHeaderName());
        vo.setHasAuth(StringUtils.hasText(server.getAuthHeaderValue()));
        vo.setStatus(server.getStatus());
        vo.setLastSyncTime(server.getLastSyncTime());
        vo.setLastSyncStatus(server.getLastSyncStatus());
        vo.setLastSyncError(server.getLastSyncError());
        vo.setToolCount(toolMapper.selectCount(
                new LambdaQueryWrapper<McpTool>().eq(McpTool::getServerId, server.getId())));
        vo.setEnabledToolCount(toolMapper.selectCount(new LambdaQueryWrapper<McpTool>()
                .eq(McpTool::getServerId, server.getId())
                .eq(McpTool::getStatus, McpToolStatusEnum.ENABLED.name())));
        vo.setCreateTime(server.getCreateTime());
        return vo;
    }

    /** 名称唯一性：DB 有部分唯一索引兜底，这里先查一次是为了给出可读的 9011 而不是唯一约束异常 */
    private void ensureNameAvailable(String name, Long excludeId) {
        LambdaQueryWrapper<McpServer> wrapper = new LambdaQueryWrapper<McpServer>()
                .eq(McpServer::getName, name.trim());
        if (excludeId != null) {
            wrapper.ne(McpServer::getId, excludeId);
        }
        if (count(wrapper) > 0) {
            throw new McpException(McpErrorCode.MCP_SERVER_NAME_EXISTS,
                    McpErrorCode.MCP_SERVER_NAME_EXISTS.getMessage() + "：" + name.trim());
        }
    }

    /**
     * 解析传输方式。识别不了的按 {@link #DEFAULT_TRANSPORT} 兜底；识别出来但<b>尚未实现</b>的直接拒绝。
     *
     * <p>为什么要拒绝而不是放行：客户端目前只实现 Streamable HTTP（POST 到端点）。老版 HTTP+SSE
     * 的握手是「GET 建流 → 读 endpoint 事件拿 POST 地址 → 响应从流上回来」，若把 HTTP_SSE 当
     * Streamable HTTP 发出去，对真正的老版服务器只会得到一个看不懂的协议错误。宁可在这里明确拒绝，
     * 也不要让一个选得出来的选项静默失效。</p>
     */
    private McpTransportEnum parseTransport(String raw) {
        McpTransportEnum parsed = McpTransportEnum.of(raw);
        if (parsed == null && StringUtils.hasText(raw)) {
            log.warn("无法识别的 MCP 传输方式 {}，回退为 {}", raw, DEFAULT_TRANSPORT);
        }
        McpTransportEnum transport = parsed == null ? DEFAULT_TRANSPORT : parsed;
        if (transport != McpTransportEnum.STREAMABLE_HTTP) {
            throw new McpException(McpErrorCode.MCP_TRANSPORT_UNSUPPORTED,
                    McpErrorCode.MCP_TRANSPORT_UNSUPPORTED.getMessage() + "：" + transport
                            + "（当前只支持 STREAMABLE_HTTP，即协议 2025-03-26 起的 POST 方式）");
        }
        return transport;
    }

    private McpAuthTypeEnum parseAuthType(String raw) {
        McpAuthTypeEnum parsed = McpAuthTypeEnum.of(raw);
        if (parsed == null && StringUtils.hasText(raw)) {
            log.warn("无法识别的 MCP 认证方式 {}，回退为 {}", raw, DEFAULT_AUTH_TYPE);
        }
        return parsed == null ? DEFAULT_AUTH_TYPE : parsed;
    }

    private McpServerStatusEnum parseStatus(String raw) {
        McpServerStatusEnum parsed = McpServerStatusEnum.of(raw);
        if (parsed == null && StringUtils.hasText(raw)) {
            log.warn("无法识别的 MCP 服务器状态 {}，回退为 {}", raw, DEFAULT_STATUS);
        }
        return parsed == null ? DEFAULT_STATUS : parsed;
    }

    private String parseProtocolVersion(String raw) {
        return StringUtils.hasText(raw) ? raw.trim() : DEFAULT_PROTOCOL_VERSION;
    }

    private String encryptOrNull(String plaintext) {
        return StringUtils.hasText(plaintext) ? secretCipher.encrypt(plaintext) : null;
    }

    /** 解密；空值返回 null（decrypt 对 null 会 NPE，必须在这里挡掉） */
    private String decryptOrNull(String stored) {
        return StringUtils.hasText(stored) ? secretCipher.decrypt(stored) : null;
    }

    private String trimToNull(String value) {
        return StringUtils.hasText(value) ? value.trim() : null;
    }

    private String truncate(String message) {
        if (message == null || message.length() <= MAX_ERROR_MESSAGE_LENGTH) {
            return message;
        }
        return message.substring(0, MAX_ERROR_MESSAGE_LENGTH) + "...";
    }
}
