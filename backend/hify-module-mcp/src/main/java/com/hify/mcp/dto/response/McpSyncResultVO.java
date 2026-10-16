package com.hify.mcp.dto.response;

import lombok.AllArgsConstructor;
import lombok.Data;

/**
 * 同步工具清单的结果。
 *
 * <p><b>同步失败不抛异常</b>（不抛 9008），而是回 {@code success=false} + {@code errorCode}，
 * 理由有两条：一是失败原因必须写进 {@code mcp_server.last_sync_status/last_sync_error} 留痕，
 * 而抛异常会让 {@code @Transactional} 把这次写入一起回滚掉；二是管理页要展示
 * 「新增/更新/移除各几个」的部分结果，异常体里塞不下这个结构。</p>
 *
 * <p>所以 9008 这个错误码由本 VO 携带，而不是由异常携带。</p>
 */
@Data
@AllArgsConstructor
public class McpSyncResultVO {

    /** 是否同步成功 */
    private Boolean success;

    /** 本次新增的工具数 */
    private Integer added;

    /** 本次匹配到并刷新了 schema 的已有工具数（不含被管理员屏蔽的，那些保留状态但一样刷新） */
    private Integer updated;

    /** 服务器上已消失、本次被逻辑删除的工具数 */
    private Integer removed;

    /** 同步后服务器上的工具总数 */
    private Integer total;

    /** 失败时的业务错误码（成功为 null） */
    private Integer errorCode;

    /** 失败原因（成功为 null） */
    private String errorMessage;
}
