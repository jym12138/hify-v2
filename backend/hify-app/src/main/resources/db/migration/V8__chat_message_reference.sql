-- =============================================================================
-- hify V8：对话引用溯源快照（chat_message_reference）
--
-- 为什么重建而不是沿用：V1__init.sql 里的同名表是 v1 遗留版本（带 create_by / update_by /
-- update_time / deleted 等 BaseEntity 字段 + 逻辑删除索引），而引用快照是「只增表」——
-- 按 docs/db-standards.md §只增日志表口径，写入后不 UPDATE、不做逻辑删除，故只需 id + create_time。
-- v2 代码从未写入过该表（v2 的会话/消息由 V6 重建），表内无业务数据。
--
-- 下方 DO 块是保险：一旦表非空就 RAISE EXCEPTION 中止迁移，绝不静默丢数据。
-- =============================================================================

DO $$
DECLARE
    cnt bigint;
BEGIN
    SELECT count(*) INTO cnt FROM chat_message_reference;
    IF cnt > 0 THEN
        RAISE EXCEPTION 'chat_message_reference 非空（% 行），拒绝重建，请人工确认后再执行', cnt;
    END IF;
EXCEPTION
    WHEN undefined_table THEN NULL;   -- 表不存在（全新库），直接往下建
END $$;

DROP TABLE IF EXISTS chat_message_reference;

-- 引用溯源快照（只增）：回答落库时把「当时的引用」存下，避免文档后续更新/删除影响历史回答的引用展示
CREATE TABLE chat_message_reference (
    id                     bigint PRIMARY KEY,
    message_id             bigint        NOT NULL,  -- chat_message.id（assistant 消息）
    ref_index              smallint      NOT NULL,  -- 引用编号 [n]，与 prompt 中的编号一致
    segment_id             bigint        NOT NULL,  -- kb_segment.id（弱关联，分段可能已被重解析替换）
    kb_id                  bigint,
    document_id            bigint,
    document_name          varchar(512),             -- 文档名快照
    title_path             varchar(512),             -- 标题路径快照
    chunk_index            integer,
    score                  double precision,         -- 检索相似度快照
    chunk_content_snapshot text,                     -- 块正文快照（前端展开引用时展示）
    create_time            timestamp     NOT NULL
);
COMMENT ON TABLE  chat_message_reference IS '对话引用溯源快照（只增；回答落库时快照当时的检索命中）';
COMMENT ON COLUMN chat_message_reference.ref_index IS '引用编号 [n]，与 prompt 中资料块的编号一一对应';
COMMENT ON COLUMN chat_message_reference.chunk_content_snapshot IS '块正文快照，避免文档更新后历史回答的引用内容变化';

-- 按消息批量取引用（历史消息回显）；message_id 等值 + ref_index 排序，覆盖索引避免回表
CREATE INDEX idx_chat_message_reference_message ON chat_message_reference (message_id, ref_index);
