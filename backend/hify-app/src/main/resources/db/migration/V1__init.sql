-- =============================================================================
-- hify V1 初始化建表脚本（Flyway）
--
-- 约定（见 docs/db-standards.md，冲突以该文档为准）：
--   1. 主键统一雪花 bigint（无自增/序列），无物理外键，跨表一致靠「字段 + 索引 + 应用层」。
--   2. 业务表必备 BaseEntity 字段：id / create_time / update_time / deleted，建议加 create_by / update_by。
--   3. 只增日志表（llm_call_log、audit_*、wf_node_exec）不建逻辑删除、不建 update_time。
--   4. 金额一律 numeric；状态/枚举存 name() 字符串 varchar(32)；向量用 vector(dim)。
--   5. 逻辑删除表的索引用部分索引 WHERE deleted = 0。
--   6. 大表分区/归档（llm_call_log、audit_* 按月 RANGE 分区 + 保留策略）待量级确认后以 V2 迁移落地，
--      本脚本先按普通表建，列与索引已按大表口径预留（单时间列、限时间范围查询）。
--
-- 前置要求：数据库已存在，且执行账号有创建扩展的权限（CREATE EXTENSION 需要数据库 owner 或 superuser）。
-- =============================================================================

-- -----------------------------------------------------------------------------
-- pgvector 扩展（向量检索内置，不单独部署向量库）
-- -----------------------------------------------------------------------------
CREATE EXTENSION IF NOT EXISTS vector;

-- =============================================================================
-- system 模块（sys_）
-- =============================================================================

-- 用户表
CREATE TABLE sys_user (
    id          bigint PRIMARY KEY,
    username    varchar(64)  NOT NULL,
    password    varchar(128) NOT NULL,
    nickname    varchar(64),
    role        varchar(32)  NOT NULL,               -- ADMIN / MEMBER / READONLY（简单角色，不做复杂 RBAC）
    status      varchar(32)  NOT NULL DEFAULT 'ENABLED', -- ENABLED / DISABLED
    create_by   bigint,
    create_time timestamp    NOT NULL,
    update_by   bigint,
    update_time timestamp    NOT NULL,
    deleted     smallint     NOT NULL DEFAULT 0,
    CONSTRAINT uk_sys_user_username UNIQUE (username)
);
COMMENT ON TABLE  sys_user IS '用户表';
COMMENT ON COLUMN sys_user.username IS '登录名（唯一）';
COMMENT ON COLUMN sys_user.password IS '密码（BCrypt 哈希）';
COMMENT ON COLUMN sys_user.role     IS '角色：ADMIN/MEMBER/READONLY';
COMMENT ON COLUMN sys_user.status   IS '状态：ENABLED/DISABLED';

-- 应用表（对话型应用）
CREATE TABLE sys_app (
    id           bigint PRIMARY KEY,
    app_code     varchar(64)  NOT NULL,              -- 应用唯一编码（API Key 嵌入用）
    name         varchar(128) NOT NULL,
    description  varchar(512),
    app_type     varchar(32)  NOT NULL DEFAULT 'CHAT', -- CHAT / WORKFLOW（工作流型 P0 后扩展）
    model_id     varchar(64),                        -- 存 model_id 字符串（跨模块弱关联，不做服务端联表校验）
    prompt_template text,                            -- 系统提示词模板（RAG 拼 prompt 用）
    status       varchar(32)  NOT NULL DEFAULT 'ENABLED',
    create_by    bigint,
    create_time  timestamp    NOT NULL,
    update_by    bigint,
    update_time  timestamp    NOT NULL,
    deleted      smallint     NOT NULL DEFAULT 0,
    CONSTRAINT uk_sys_app_app_code UNIQUE (app_code)
);
COMMENT ON TABLE  sys_app IS '应用表（对话型应用）';
COMMENT ON COLUMN sys_app.app_code  IS '应用唯一编码（唯一）';
COMMENT ON COLUMN sys_app.model_id  IS '绑定模型 id 字符串（弱关联，不跨模块校验）';

-- =============================================================================
-- llm 模块（llm_）
-- =============================================================================

-- 模型提供商
CREATE TABLE llm_provider (
    id            bigint PRIMARY KEY,
    name          varchar(128) NOT NULL,
    provider_type varchar(32)  NOT NULL DEFAULT 'OPENAI_COMPATIBLE', -- 只做 OpenAI 兼容协议
    base_url      varchar(512) NOT NULL,
    api_key       text         NOT NULL,             -- 敏感：仅服务端使用，严禁入日志
    status        varchar(32)  NOT NULL DEFAULT 'ENABLED',
    create_by     bigint,
    create_time   timestamp    NOT NULL,
    update_by     bigint,
    update_time   timestamp    NOT NULL,
    deleted       smallint     NOT NULL DEFAULT 0
);
COMMENT ON TABLE  llm_provider IS '模型提供商（OpenAI 兼容，覆盖 DeepSeek/通义/Moonshot/内部网关）';
COMMENT ON COLUMN llm_provider.api_key IS 'API Key（敏感，勿入日志）';

-- 模型（某提供商下的具体模型）
CREATE TABLE llm_model (
    id                  bigint PRIMARY KEY,
    provider_id         bigint        NOT NULL,
    name                varchar(128)  NOT NULL,      -- 展示名
    model_name          varchar(128)  NOT NULL,      -- 实际调用名（如 deepseek-chat）
    model_type          varchar(32)   NOT NULL,      -- CHAT / EMBEDDING
    context_window      integer,                     -- 上下文窗口 token 数
    input_unit_price    numeric(12,6),               -- 输入单价（元/token，价格快照来源）
    output_unit_price   numeric(12,6),               -- 输出单价（元/token）
    status              varchar(32)   NOT NULL DEFAULT 'ENABLED',
    create_by           bigint,
    create_time         timestamp     NOT NULL,
    update_by           bigint,
    update_time         timestamp     NOT NULL,
    deleted             smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  llm_model IS '模型表（某提供商下的具体模型）';
COMMENT ON COLUMN llm_model.model_name IS '实际调用名';
COMMENT ON COLUMN llm_model.input_unit_price  IS '输入单价，金额必须 numeric';
COMMENT ON COLUMN llm_model.output_unit_price IS '输出单价，金额必须 numeric';
CREATE INDEX idx_llm_model_provider_id ON llm_model (provider_id) WHERE deleted = 0;

-- LLM 调用日志（只增：不更新、不逻辑删除；调用当下写入价格快照，cost 只读本表聚合）
CREATE TABLE llm_call_log (
    id                   bigint PRIMARY KEY,
    app_id               bigint,                     -- 归属应用（可空：工作流/后台调用）
    provider_id          bigint,
    model_id             bigint,
    model_name           varchar(128),               -- 调用时模型名快照
    prompt_tokens        bigint        NOT NULL DEFAULT 0,
    completion_tokens    bigint        NOT NULL DEFAULT 0,
    total_tokens         bigint        NOT NULL DEFAULT 0,
    input_unit_price     numeric(12,6),              -- 价格快照（单价 × token 数算成本，避免 cost→llm 反向依赖）
    output_unit_price    numeric(12,6),
    total_cost           numeric(16,6),              -- 本次调用总成本
    status               varchar(32)   NOT NULL DEFAULT 'SUCCESS', -- SUCCESS / FAILED / TIMEOUT
    error_msg            text,
    latency_ms           integer,                    -- 耗时毫秒
    trace_id             varchar(64),                -- 全链路 trace_id
    create_time          timestamp     NOT NULL
);
COMMENT ON TABLE  llm_call_log IS 'LLM 调用日志（只增，价格快照；cost 模块只读聚合）';
COMMENT ON COLUMN llm_call_log.total_cost IS '本次调用总成本，金额必须 numeric';
COMMENT ON COLUMN llm_call_log.trace_id   IS '全链路 trace_id，关联日志/审计';
CREATE INDEX idx_llm_call_log_create_time ON llm_call_log (create_time);
CREATE INDEX idx_llm_call_log_app_id       ON llm_call_log (app_id);

-- =============================================================================
-- knowledge 模块（kb_）
-- =============================================================================

-- 知识库
CREATE TABLE kb_knowledge_base (
    id                 bigint PRIMARY KEY,
    name               varchar(128) NOT NULL,
    description        varchar(512),
    embedding_model_id bigint,                      -- 向量化模型（llm_model.id 弱关联）
    chunk_size         integer      NOT NULL DEFAULT 500,  -- 分段目标 token 数（200~1000）
    chunk_overlap      integer      NOT NULL DEFAULT 100,  -- 重叠窗口 token 数（0~300）
    top_k              integer      NOT NULL DEFAULT 5,    -- 检索返回块数（1~20）
    threshold          double precision NOT NULL DEFAULT 0.5, -- 相似度阈值（0~1，按模型调）
    status             varchar(32)  NOT NULL DEFAULT 'ENABLED',
    create_by          bigint,
    create_time        timestamp    NOT NULL,
    update_by          bigint,
    update_time        timestamp    NOT NULL,
    deleted            smallint     NOT NULL DEFAULT 0
);
COMMENT ON TABLE  kb_knowledge_base IS '知识库';
COMMENT ON COLUMN kb_knowledge_base.threshold IS '检索相似度阈值（0~1）';

-- 知识库文档
CREATE TABLE kb_document (
    id          bigint PRIMARY KEY,
    kb_id       bigint        NOT NULL,
    name        varchar(256)  NOT NULL,             -- 文档名
    file_path   varchar(512),                       -- 本地磁盘存储路径
    file_type   varchar(32),                        -- docx / pdf / md
    file_size   bigint,
    status      varchar(32)   NOT NULL DEFAULT 'PENDING', -- PENDING/PROCESSING/SUCCESS/FAILED（异步解析状态）
    error_msg   text,
    create_by   bigint,
    create_time timestamp     NOT NULL,
    update_by   bigint,
    update_time timestamp     NOT NULL,
    deleted     smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  kb_document IS '知识库文档';
COMMENT ON COLUMN kb_document.status IS '解析状态：PENDING/PROCESSING/SUCCESS/FAILED';
CREATE INDEX idx_kb_document_kb_id ON kb_document (kb_id) WHERE deleted = 0;

-- 文档分段（embedding 大字段，列表禁止 SELECT * 带出）
CREATE TABLE kb_segment (
    id          bigint PRIMARY KEY,
    kb_id       bigint        NOT NULL,
    document_id bigint        NOT NULL,
    chunk_index integer       NOT NULL,             -- 块在文档中的序号
    content     text          NOT NULL,             -- 块内容（大字段，详情单独取）
    title_path  text,                               -- 标题路径（如 "第二章/2.1 概述"，引用定位）
    token_count integer,
    char_offset integer,                            -- 原文字符偏移（溯源定位）
    embedding   vector(1536),                       -- 维度随 embedding 模型（OpenAI text-embedding-3: 1536）
    create_by   bigint,
    create_time timestamp     NOT NULL,
    update_by   bigint,
    update_time timestamp     NOT NULL,
    deleted     smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  kb_segment IS '文档分段（含向量，pgvector 检索）';
COMMENT ON COLUMN kb_segment.embedding IS '向量（维度随 embedding 模型，建表按 1536，换模型需重建并重嵌入）';
-- 普通查询索引（按知识库+文档过滤，逻辑删除表用部分索引）
CREATE INDEX idx_kb_segment_kb_id_document_id ON kb_segment (kb_id, document_id) WHERE deleted = 0;
-- 向量检索索引：HNSW（查询快）+ 余弦相似度；只建向量索引，不建普通 B-tree
CREATE INDEX idx_kb_segment_embedding ON kb_segment USING hnsw (embedding vector_cosine_ops) WHERE deleted = 0;

-- =============================================================================
-- workflow 模块（wf_）
-- =============================================================================

-- 工作流定义
CREATE TABLE wf_definition (
    id          bigint PRIMARY KEY,
    app_id      bigint        NOT NULL,
    name        varchar(128)  NOT NULL,
    graph_json  jsonb,                              -- LogicFlow 图（nodes + edges，大字段）
    version     integer       NOT NULL DEFAULT 1,
    status      varchar(32)   NOT NULL DEFAULT 'DRAFT', -- DRAFT / PUBLISHED
    create_by   bigint,
    create_time timestamp     NOT NULL,
    update_by   bigint,
    update_time timestamp     NOT NULL,
    deleted     smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  wf_definition IS '工作流定义';
COMMENT ON COLUMN wf_definition.graph_json IS 'LogicFlow 图定义（jsonb，大字段，列表不取）';
CREATE INDEX idx_wf_definition_app_id ON wf_definition (app_id) WHERE deleted = 0;

-- 工作流运行实例
CREATE TABLE wf_instance (
    id            bigint PRIMARY KEY,
    definition_id bigint        NOT NULL,
    status        varchar(32)   NOT NULL DEFAULT 'RUNNING', -- RUNNING/SUCCESS/FAILED
    input_json    jsonb,                              -- 运行入参
    output_json   jsonb,                              -- 运行输出
    error_msg     text,
    start_time    timestamp,
    end_time      timestamp,
    create_by     bigint,
    create_time   timestamp     NOT NULL,
    update_by     bigint,
    update_time   timestamp     NOT NULL,
    deleted       smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  wf_instance IS '工作流运行实例';
CREATE INDEX idx_wf_instance_definition_id ON wf_instance (definition_id) WHERE deleted = 0;

-- 工作流节点执行记录（只增日志表：不逻辑删除）
CREATE TABLE wf_node_exec (
    id          bigint PRIMARY KEY,
    instance_id bigint        NOT NULL,
    node_id     varchar(64)   NOT NULL,              -- 图内节点 id
    node_type   varchar(32)   NOT NULL,              -- start/end/llm/knowledge_retrieval/branch/aggregate/http/code
    status      varchar(32)   NOT NULL DEFAULT 'RUNNING', -- RUNNING/SUCCESS/FAILED/CANCELLED
    input_json  jsonb,
    output_json jsonb,
    error_msg   text,
    start_time  timestamp,
    end_time    timestamp,
    create_time timestamp     NOT NULL
);
COMMENT ON TABLE  wf_node_exec IS '工作流节点执行记录（只增）';
CREATE INDEX idx_wf_node_exec_instance_id ON wf_node_exec (instance_id);

-- =============================================================================
-- chat 模块（chat_）
-- =============================================================================

-- 会话
CREATE TABLE chat_conversation (
    id          bigint PRIMARY KEY,
    app_id      bigint        NOT NULL,
    user_id     bigint,
    title       varchar(256),
    create_by   bigint,
    create_time timestamp     NOT NULL,
    update_by   bigint,
    update_time timestamp     NOT NULL,
    deleted     smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_conversation IS '会话';
CREATE INDEX idx_chat_conversation_app_id ON chat_conversation (app_id) WHERE deleted = 0;
CREATE INDEX idx_chat_conversation_user_id ON chat_conversation (user_id) WHERE deleted = 0;

-- 消息（content 大字段，列表不取）
CREATE TABLE chat_message (
    id                bigint PRIMARY KEY,
    conversation_id   bigint        NOT NULL,
    role              varchar(32)   NOT NULL,        -- user / assistant
    content           text          NOT NULL,        -- 消息内容（大字段）
    model             varchar(128),                  -- 生成回答所用模型（assistant 消息）
    prompt_tokens     bigint,
    completion_tokens bigint,
    create_by         bigint,
    create_time       timestamp     NOT NULL,
    update_by         bigint,
    update_time       timestamp     NOT NULL,
    deleted           smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_message IS '消息（content 大字段，列表不取）';
-- 联合索引：等值(conversation_id)在前、排序(create_time)在后；覆盖索引避免回表（content 不进 INCLUDE）
CREATE INDEX idx_chat_message_conversation_time ON chat_message (conversation_id, create_time) WHERE deleted = 0;

-- 引用溯源快照（回答落库时把当时引用快照存下，避免文档后续更新影响历史回答展示）
CREATE TABLE chat_message_reference (
    id                      bigint PRIMARY KEY,
    message_id              bigint        NOT NULL,
    segment_id              bigint        NOT NULL,
    document_id             bigint        NOT NULL,
    score                   double precision,        -- 检索相似度
    chunk_content_snapshot  text,                    -- 块内容快照
    create_by               bigint,
    create_time             timestamp     NOT NULL,
    update_by               bigint,
    update_time             timestamp     NOT NULL,
    deleted                 smallint      NOT NULL DEFAULT 0
);
COMMENT ON TABLE  chat_message_reference IS '引用溯源快照';
CREATE INDEX idx_chat_message_reference_message_id ON chat_message_reference (message_id) WHERE deleted = 0;

-- =============================================================================
-- cost 模块（cost_）
-- =============================================================================

-- 用量/成本日聚合（按天预聚合 llm_call_log，成本查询永远走本表，不实时扫明细）
CREATE TABLE cost_usage_stat (
    id                bigint PRIMARY KEY,
    stat_date         date           NOT NULL,       -- 统计日
    app_id            bigint         NOT NULL,
    model_id          bigint         NOT NULL,
    prompt_tokens     bigint         NOT NULL DEFAULT 0,
    completion_tokens bigint         NOT NULL DEFAULT 0,
    total_tokens      bigint         NOT NULL DEFAULT 0,
    total_cost        numeric(16,6)  NOT NULL DEFAULT 0,
    call_count        integer        NOT NULL DEFAULT 0,
    create_by         bigint,
    create_time       timestamp      NOT NULL,
    update_by         bigint,
    update_time       timestamp      NOT NULL,
    deleted           smallint       NOT NULL DEFAULT 0,
    CONSTRAINT uk_cost_usage_stat UNIQUE (stat_date, app_id, model_id)
);
COMMENT ON TABLE  cost_usage_stat IS '用量/成本日聚合（预聚合 llm_call_log）';
COMMENT ON COLUMN cost_usage_stat.total_cost IS '当日总成本，金额必须 numeric';
CREATE INDEX idx_cost_usage_stat_date ON cost_usage_stat (stat_date) WHERE deleted = 0;

-- =============================================================================
-- audit 模块（audit_，只增日志表：不更新、不逻辑删除）
-- =============================================================================

-- 操作审计日志
CREATE TABLE audit_operation_log (
    id          bigint PRIMARY KEY,
    user_id     bigint,
    username    varchar(64),
    module      varchar(32),                        -- 模块名（system/llm/knowledge/...）
    action      varchar(64),                        -- 动作（如 document.create）
    method      varchar(16),                        -- HTTP 方法
    path        varchar(256),                       -- 请求路径
    params      text,                               -- 请求参数（脱敏后）
    result      text,                               -- 结果摘要
    status      varchar(32) NOT NULL DEFAULT 'SUCCESS', -- SUCCESS / FAILED
    ip          varchar(64),
    user_agent  varchar(512),
    latency_ms  integer,
    trace_id    varchar(64),
    create_time timestamp   NOT NULL
);
COMMENT ON TABLE  audit_operation_log IS '操作审计日志（只增）';
CREATE INDEX idx_audit_operation_log_create_time ON audit_operation_log (create_time);
CREATE INDEX idx_audit_operation_log_user_id    ON audit_operation_log (user_id);

-- 登录日志
CREATE TABLE audit_login_log (
    id          bigint PRIMARY KEY,
    user_id     bigint,
    username    varchar(64),
    login_type  varchar(32),                        -- PASSWORD / SSO（P1）
    status      varchar(32) NOT NULL DEFAULT 'SUCCESS', -- SUCCESS / FAILED
    ip          varchar(64),
    user_agent  varchar(512),
    message     text,
    create_time timestamp   NOT NULL
);
COMMENT ON TABLE  audit_login_log IS '登录日志（只增）';
CREATE INDEX idx_audit_login_log_create_time ON audit_login_log (create_time);
