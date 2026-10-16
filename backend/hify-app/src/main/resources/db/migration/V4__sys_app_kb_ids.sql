-- =============================================================================
-- hify V4：应用表补充 kb_ids 列（应用绑定的知识库集合，RAG 编排检索范围）
--
-- 设计：jsonb 数组存知识库 id 列表，弱关联（不建物理外键、不做服务端存在性校验），
-- 与 sys_app.model_id 的弱关联精神一致。知识库模块落地后，前端在应用编辑页提供
-- 绑定选择器；chat 编排按此字段圈定检索范围。
-- 注：MyBatis-Plus JacksonTypeHandler 读写 jsonb 依赖 JDBC URL 的
-- stringtype=unspecified（PG 驱动将字符串参数按 unknown 类型发送，由 PG 推断为 jsonb）。
-- =============================================================================

ALTER TABLE sys_app ADD COLUMN IF NOT EXISTS kb_ids jsonb;
COMMENT ON COLUMN sys_app.kb_ids IS '绑定的知识库 id 数组（jsonb，弱关联不校验；空 = 未绑定，对话不走 RAG）';
