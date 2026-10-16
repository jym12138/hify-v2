-- ============================================================
-- V12: MCP 客户端（接入外部 MCP 服务器）
--
-- 范围：只做客户端（消费外部服务器的工具）；只支持远程 HTTP 传输
-- （Streamable HTTP 2025-03-26+ / 老版 HTTP+SSE 2024-11-05）；不支持 stdio。
--
-- 不建 mcp_call_log：MCP 目前只在工作流里被调用，wf_node_exec 的
-- input_json / output_json 已把变量解析后的实际参数与结果落库，天然留痕。
-- ============================================================

CREATE TABLE mcp_server (
    id                bigint       NOT NULL,
    name              varchar(64)  NOT NULL,
    description       varchar(512),
    endpoint_url      varchar(512) NOT NULL,
    transport         varchar(32)  NOT NULL DEFAULT 'STREAMABLE_HTTP',
    protocol_version  varchar(32)  NOT NULL DEFAULT '2025-06-18',
    auth_type         varchar(32)  NOT NULL DEFAULT 'NONE',
    auth_header_name  varchar(128),
    auth_header_value varchar(1024),
    status            varchar(32)  NOT NULL DEFAULT 'ENABLED',
    last_sync_time    timestamp,
    last_sync_status  varchar(32),
    last_sync_error   varchar(1024),
    create_by         bigint,
    create_time       timestamp    NOT NULL DEFAULT now(),
    update_by         bigint,
    update_time       timestamp    NOT NULL DEFAULT now(),
    deleted           smallint     NOT NULL DEFAULT 0,
    CONSTRAINT pk_mcp_server PRIMARY KEY (id)
);
COMMENT ON TABLE  mcp_server                   IS 'MCP 服务器配置（hify 作为 MCP 客户端消费其工具）';
COMMENT ON COLUMN mcp_server.name              IS '服务器名称，展示用，逻辑删除下唯一';
COMMENT ON COLUMN mcp_server.endpoint_url      IS 'MCP 端点地址（Streamable HTTP 下 POST 与 GET 同址）';
COMMENT ON COLUMN mcp_server.transport         IS '传输方式（存枚举 name）：STREAMABLE_HTTP / HTTP_SSE';
COMMENT ON COLUMN mcp_server.protocol_version  IS 'initialize 时上报的协议版本';
COMMENT ON COLUMN mcp_server.auth_type         IS '认证方式（存枚举 name）：NONE / HEADER';
COMMENT ON COLUMN mcp_server.auth_header_name  IS '认证头名称，如 Authorization / X-Api-Key';
COMMENT ON COLUMN mcp_server.auth_header_value IS '认证头取值，AES-256-GCM 密文（AesSecretCipher），绝不回传前端';
COMMENT ON COLUMN mcp_server.status            IS '状态（存枚举 name）：ENABLED / DISABLED';
COMMENT ON COLUMN mcp_server.last_sync_time    IS '上次同步工具清单的时间';
COMMENT ON COLUMN mcp_server.last_sync_status  IS '上次同步结果（存枚举 name）：SUCCESS / FAILED';
COMMENT ON COLUMN mcp_server.last_sync_error   IS '上次同步失败的简短原因，便于页面直接展示';

-- 逻辑删除下唯一：部分索引只约束未删除行（db-standards §2）
CREATE UNIQUE INDEX uk_mcp_server_name ON mcp_server (name) WHERE deleted = 0;

CREATE TABLE mcp_tool (
    id            bigint       NOT NULL,
    server_id     bigint       NOT NULL,
    tool_name     varchar(128) NOT NULL,
    title         varchar(256),
    description   text,
    input_schema  jsonb,
    output_schema jsonb,
    status        varchar(32)  NOT NULL DEFAULT 'ENABLED',
    sync_time     timestamp    NOT NULL DEFAULT now(),
    create_by     bigint,
    create_time   timestamp    NOT NULL DEFAULT now(),
    update_by     bigint,
    update_time   timestamp    NOT NULL DEFAULT now(),
    deleted       smallint     NOT NULL DEFAULT 0,
    CONSTRAINT pk_mcp_tool PRIMARY KEY (id)
);
COMMENT ON TABLE  mcp_tool               IS 'MCP 工具清单缓存（由「同步工具」动作从服务器 tools/list 拉取）';
COMMENT ON COLUMN mcp_tool.server_id     IS '所属 MCP 服务器，弱关联 mcp_server.id（无物理外键）';
COMMENT ON COLUMN mcp_tool.tool_name     IS '工具名（MCP tools/call 的 name 参数）';
COMMENT ON COLUMN mcp_tool.title         IS '工具展示名，服务器可能不提供';
COMMENT ON COLUMN mcp_tool.input_schema  IS '入参 JSON Schema，画布参数表单按它渲染、调用前按它归一化参数类型';
COMMENT ON COLUMN mcp_tool.output_schema IS '出参 JSON Schema（2025-06-18 起可选），仅展示用';
COMMENT ON COLUMN mcp_tool.status        IS '状态（存枚举 name）：ENABLED / DISABLED（管理员可单独屏蔽某个工具）';
COMMENT ON COLUMN mcp_tool.sync_time     IS '本行最近一次从服务器同步的时间';

-- 逻辑删除下唯一；该索引已覆盖 server_id 前缀，故不再单建 server_id 索引
CREATE UNIQUE INDEX uk_mcp_tool_server_tool ON mcp_tool (server_id, tool_name) WHERE deleted = 0;
