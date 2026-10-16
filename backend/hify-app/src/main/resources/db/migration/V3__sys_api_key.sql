-- =============================================================================
-- hify V3：API Key 表（对外开放接口鉴权，外部系统凭 Key 调用平台能力）
--
-- 背景：P0「API Key 嵌入」。Key 归属于 system 模块，明文只在创建响应中出现一次，
-- 落库仅存 SHA-256 哈希；key_prefix/key_suffix 仅用于掩码展示（如 hify_ab12****wxyz），
-- 明文严禁入库、严禁入日志（见 docs/code-organization.md §9.3.4）。
--
-- app_id 预留：弱关联 sys_app.id（V1 已建应用表，应用管理功能落地后启用绑定），
-- 本期允许为空 = Key 全局通用；无物理外键，靠字段 + 索引 + 应用层一致性。
-- =============================================================================

CREATE TABLE sys_api_key (
    id          bigint PRIMARY KEY,
    app_id      bigint,                              -- 预留：归属应用（sys_app.id 弱关联），可空 = 全局通用
    name        varchar(64)  NOT NULL,               -- Key 备注名（如「IM机器人用」）
    key_hash    varchar(64)  NOT NULL,               -- SHA-256 hex（明文不可逆）
    key_prefix  varchar(16)  NOT NULL,               -- 明文前 10 字符（掩码展示）
    key_suffix  varchar(4)   NOT NULL,               -- 明文后 4 字符（掩码展示）
    status      varchar(32)  NOT NULL DEFAULT 'ENABLED', -- ENABLED / DISABLED
    expires_at  timestamp,                           -- 过期时间（可空 = 永不过期）
    last_used_at timestamp,                          -- 最近一次认证成功时间
    create_by   bigint,
    create_time timestamp  NOT NULL,
    update_by   bigint,
    update_time timestamp  NOT NULL,
    deleted     smallint   NOT NULL DEFAULT 0,
    CONSTRAINT uk_sys_api_key_hash UNIQUE (key_hash),
    CONSTRAINT ck_sys_api_key_status CHECK (status IN ('ENABLED', 'DISABLED'))
);
COMMENT ON TABLE  sys_api_key IS 'API Key 表（对外开放接口鉴权；仅存哈希，明文只展示一次）';
COMMENT ON COLUMN sys_api_key.app_id      IS '预留：归属应用 id（sys_app.id 弱关联），可空 = 全局通用';
COMMENT ON COLUMN sys_api_key.name        IS 'Key 备注名';
COMMENT ON COLUMN sys_api_key.key_hash    IS '明文 SHA-256 哈希（64 字符 hex，唯一）';
COMMENT ON COLUMN sys_api_key.key_prefix  IS '明文前 10 字符（掩码展示用）';
COMMENT ON COLUMN sys_api_key.key_suffix  IS '明文后 4 字符（掩码展示用）';
COMMENT ON COLUMN sys_api_key.status      IS '状态：ENABLED/DISABLED';
COMMENT ON COLUMN sys_api_key.expires_at  IS '过期时间（可空 = 永不过期）';
COMMENT ON COLUMN sys_api_key.last_used_at IS '最近一次认证成功时间';

-- 逻辑删除表部分索引；app_id 为可空预留字段，绑定应用后按应用过滤使用
CREATE INDEX idx_sys_api_key_app_id ON sys_api_key (app_id) WHERE deleted = 0;
