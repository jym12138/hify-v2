-- V6：对话模块（chat_）
-- 会话 + 消息。消息只增不改（对话历史），暂由 DB 持久化 + 分页读取；
-- Redis 缓存近期历史做 prompt 拼装为后续优化（量级上来再加，避免双写复杂度）。

-- 会话（按应用 + 用户维度）
CREATE TABLE chat_conversation (
    id          bigint PRIMARY KEY,
    app_id      bigint       NOT NULL,              -- 归属应用（sys_app.id，弱关联无物理外键）
    user_id     bigint       NOT NULL,              -- 会话归属用户（sys_user.id）
    title       varchar(128) NOT NULL,              -- 会话标题（首条用户消息截断生成）
    create_by   bigint,
    create_time timestamp    NOT NULL,
    update_by   bigint,
    update_time timestamp    NOT NULL,
    deleted     smallint     NOT NULL DEFAULT 0
);
COMMENT ON TABLE chat_conversation IS '对话会话表';
CREATE INDEX idx_chat_conv_user_app ON chat_conversation (user_id, app_id) WHERE deleted = 0;

-- 消息（只增：不更新、不逻辑删除）
CREATE TABLE chat_message (
    id                bigint PRIMARY KEY,
    conversation_id   bigint    NOT NULL,
    role              varchar(16)  NOT NULL,        -- system / user / assistant
    content           text      NOT NULL,
    prompt_tokens     bigint    NOT NULL DEFAULT 0, -- assistant 消息填：本次调用用量快照
    completion_tokens bigint    NOT NULL DEFAULT 0,
    create_time       timestamp NOT NULL
);
COMMENT ON TABLE chat_message IS '对话消息表（只增）';
CREATE INDEX idx_chat_msg_conv ON chat_message (conversation_id, id);
