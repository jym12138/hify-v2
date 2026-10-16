package com.hify.system.dto.response;

import lombok.Data;

import java.time.LocalDateTime;

/**
 * API Key 出参（列表/详情/更新）。
 *
 * <p>只含掩码 keyHint（如 hify_ab12****wxyz），明文永不回显。</p>
 */
@Data
public class ApiKeyVO {

    /** Key id */
    private Long id;

    /** 备注名 */
    private String name;

    /** 归属应用 id（可空 = 未绑定，此时只能调 /v1/open/ping） */
    private Long appId;

    /** 掩码展示（keyPrefix + **** + keySuffix） */
    private String keyHint;

    /** 状态：ENABLED / DISABLED */
    private String status;

    /** 过期时间（可空 = 永不过期） */
    private LocalDateTime expiresAt;

    /** 最近一次认证成功时间 */
    private LocalDateTime lastUsedAt;

    /** 创建时间 */
    private LocalDateTime createTime;
}
