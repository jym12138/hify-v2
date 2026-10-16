package com.hify.system.domain;

import com.baomidou.mybatisplus.annotation.TableName;
import com.hify.common.domain.BaseEntity;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.time.LocalDateTime;

/**
 * API Key 实体（表 sys_api_key，对外开放接口鉴权）。
 *
 * <p>安全约定：仅存 SHA-256 哈希（key_hash），明文不落库；
 * key_prefix/key_suffix 仅为掩码展示（如 hify_ab12****wxyz），严禁入日志。</p>
 */
@Data
@EqualsAndHashCode(callSuper = true)
@TableName("sys_api_key")
public class ApiKey extends BaseEntity {

    /** 归属应用 id（sys_app.id 弱关联，不建外键）；可空 = 未绑定，此时只能调 /v1/open/ping */
    private Long appId;

    /** Key 备注名 */
    private String name;

    /** 明文 SHA-256 哈希（64 字符 hex，唯一） */
    private String keyHash;

    /** 明文前 10 字符（掩码展示用） */
    private String keyPrefix;

    /** 明文后 4 字符（掩码展示用） */
    private String keySuffix;

    /** 状态（存枚举 name）：ENABLED / DISABLED */
    private String status;

    /** 过期时间（可空 = 永不过期） */
    private LocalDateTime expiresAt;

    /** 最近一次认证成功时间 */
    private LocalDateTime lastUsedAt;
}
